package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.mihaelaaghirculesei.csms.CsmsApplication;
import io.github.mihaelaaghirculesei.csms.StripeMock;
import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.payment.PaymentDeclined;
import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey;
import io.github.mihaelaaghirculesei.csms.session.SessionStarted;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** From a started session, through the event publication registry, to its payment. */
@SpringBootTest
@Import({
  TestcontainersConfiguration.class,
  FakePaymentGateway.class,
  PreAuthorizerTest.DeclinedPayments.class
})
class PreAuthorizerTest {

  private static final Duration WAIT = Duration.ofSeconds(10);
  private static final Instant STARTED_AT = Instant.parse("2026-12-08T10:00:00Z");
  // Far from the ids the database gives to sessions of other tests in the shared context.
  private static final AtomicInteger TRANSACTION_IDS = new AtomicInteger(930_000);

  @Autowired private ApplicationEventPublisher events;
  @Autowired private TransactionTemplate transactions;
  @Autowired private JdbcClient jdbc;

  @Test
  void holdsTheDefaultAmountOnTheCardOfTheTagInAnyCase() {
    link("PA-OK", "cus_ok");
    SessionStarted session = started("pa-ok", true);

    publish(session);

    await().atMost(WAIT).until(() -> status(session).isPresent());
    assertThat(
            jdbc.sql(
                    "select status, amount_cents, currency, payment_id from session_payment"
                        + " where transaction_id = ?")
                .param(session.transactionId())
                .query()
                .singleRow())
        .isEqualTo(
            Map.of(
                "status",
                "AUTHORIZED",
                "amount_cents",
                5_000L,
                "currency",
                "EUR",
                "payment_id",
                "pi_" + authorizeKey(session).value()));
  }

  @Test
  void storesADeclinedCard() {
    link("PA-DECLINED", FakePaymentGateway.DECLINED);
    SessionStarted session = started("PA-DECLINED", true);

    publish(session);

    await().atMost(WAIT).until(() -> status(session).isPresent());
    assertThat(status(session)).contains("DECLINED");
    assertThat(DeclinedPayments.EVENTS)
        .contains(
            new PaymentDeclined(session.transactionId(), "PA-DECLINED", "insufficient_funds"));
  }

  @Test
  void announcesNoCardThatWasNotDeclined() {
    link("PA-NOT-DECLINED", "cus_not_declined");
    SessionStarted held = started("PA-NOT-DECLINED", true);
    SessionStarted withoutCard = started("PA-NO-CARD-EITHER", true);

    publish(held);
    publish(withoutCard);

    await().atMost(WAIT).until(() -> status(held).isPresent() && status(withoutCard).isPresent());
    assertThat(DeclinedPayments.EVENTS)
        .extracting(PaymentDeclined::transactionId)
        .doesNotContain(held.transactionId(), withoutCard.transactionId());
  }

  @Test
  void storesATagWithoutACard() {
    SessionStarted session = started("PA-NO-CARD", true);

    publish(session);

    await().atMost(WAIT).until(() -> status(session).isPresent());
    assertThat(status(session)).contains("NO_PAYMENT_METHOD");
  }

  @Test
  void holdsNothingForARefusedTag() {
    link("PA-REFUSED", "cus_refused");
    SessionStarted session = started("PA-REFUSED", false);

    publish(session);

    await().atMost(WAIT).until(() -> outstanding(session) == 0);
    assertThat(status(session)).isEmpty();
    assertThat(FakePaymentGateway.calls(authorizeKey(session))).isZero();
  }

  /** Delivered again after the first delivery completed, as after a restart. */
  @Test
  void asksForOneHoldForAnEventDeliveredTwice() {
    link("PA-TWICE", "cus_twice");
    SessionStarted session = started("PA-TWICE", true);

    publish(session);
    await().atMost(WAIT).until(() -> status(session).isPresent());
    publish(session);

    await().atMost(WAIT).until(() -> outstanding(session) == 0);
    assertThat(FakePaymentGateway.calls(authorizeKey(session))).isOne();
  }

  @Test
  void holdsTheAmountAtTheNextStartOnceStripeAnswers() {
    link("PA-OFFLINE", "cus_offline");
    FakePaymentGateway.OFFLINE.add("cus_offline");
    SessionStarted session = started("PA-OFFLINE", true);

    publish(session);

    await().atMost(WAIT).until(() -> failed(session) == 1);
    assertThat(status(session)).isEmpty();

    FakePaymentGateway.OFFLINE.remove("cus_offline");
    try (ConfigurableApplicationContext restarted = restart()) {
      await().atMost(WAIT).until(() -> status(session).isPresent());
    }
    assertThat(status(session)).contains("AUTHORIZED");
    // The same key both times: had Stripe held the amount before the error, it holds it once.
    assertThat(FakePaymentGateway.calls(authorizeKey(session))).isEqualTo(2);
    assertThat(outstanding(session)).isZero();
  }

  private void publish(SessionStarted session) {
    transactions.executeWithoutResult(status -> events.publishEvent(session));
  }

  private static SessionStarted started(String idTag, boolean authorized) {
    return new SessionStarted(
        TRANSACTION_IDS.incrementAndGet(), "CP-PAY", 1, idTag, authorized, STARTED_AT);
  }

  private static IdempotencyKey authorizeKey(SessionStarted session) {
    return IdempotencyKey.of(session.transactionId(), IdempotencyKey.Step.AUTHORIZE);
  }

  private void link(String idTag, String customerId) {
    jdbc.sql(
            "insert into payment_method (id_tag, customer_id, payment_method_id)"
                + " values (?, ?, 'pm_card_visa')")
        .params(idTag, customerId)
        .update();
  }

  private Optional<String> status(SessionStarted session) {
    return jdbc.sql("select status from session_payment where transaction_id = ?")
        .param(session.transactionId())
        .query(String.class)
        .optional();
  }

  private long outstanding(SessionStarted session) {
    return publications(session, "completion_date is null");
  }

  private long failed(SessionStarted session) {
    return publications(session, "status = 'FAILED'");
  }

  private long publications(SessionStarted session, String condition) {
    return jdbc.sql(
            "select count(*) from event_publication where listener_id like '%PreAuthorizer%'"
                + " and serialized_event like ? and "
                + condition)
        .param("%\"transactionId\":" + session.transactionId() + ",%")
        .query(Long.class)
        .single();
  }

  /**
   * Hears the event in the transaction that publishes it, before any listener of another module.
   */
  @TestConfiguration(proxyBeanMethods = false)
  static class DeclinedPayments {

    static final Queue<PaymentDeclined> EVENTS = new ConcurrentLinkedQueue<>();

    @EventListener
    void on(PaymentDeclined declined) {
      EVENTS.add(declined);
    }
  }

  /** A second instance of the application on the same database, as after a crash. */
  private static ConfigurableApplicationContext restart() {
    PostgreSQLContainer postgres = TestcontainersConfiguration.postgres();
    return new SpringApplicationBuilder(CsmsApplication.class, FakePaymentGateway.class)
        .properties(
            "spring.datasource.url=" + postgres.getJdbcUrl(),
            "spring.datasource.username=" + postgres.getUsername(),
            "spring.datasource.password=" + postgres.getPassword(),
            "server.port=0")
        .properties(StripeMock.properties())
        .run();
  }
}
