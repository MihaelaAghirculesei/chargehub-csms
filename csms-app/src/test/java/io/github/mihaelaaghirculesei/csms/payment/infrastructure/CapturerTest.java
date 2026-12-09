package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.mihaelaaghirculesei.csms.CsmsApplication;
import io.github.mihaelaaghirculesei.csms.StripeMock;
import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.billing.ChargeDetailRecordIssued;
import io.github.mihaelaaghirculesei.csms.payment.domain.Authorization;
import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment.Status;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * From an issued charge detail record, through the event publication registry, to its settlement.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, FakePaymentGateway.class})
class CapturerTest {

  private static final Duration WAIT = Duration.ofSeconds(10);
  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Money HOLD = new Money(5_000, EUR);
  private static final Money BILL = new Money(490, EUR);
  private static final Instant STARTED_AT = Instant.parse("2026-12-08T10:00:00Z");
  private static final Instant ISSUED_AT = Instant.parse("2026-12-08T11:00:00Z");
  // Far from the ids the database gives to sessions of other tests in the shared context.
  private static final AtomicInteger TRANSACTION_IDS = new AtomicInteger(940_000);

  @Autowired private ApplicationEventPublisher events;
  @Autowired private TransactionTemplate transactions;
  @Autowired private SessionPaymentRepository payments;
  @Autowired private JdbcClient jdbc;

  @Test
  void capturesTheBillOnTheAuthorizedPayment() {
    SessionPayment payment = authorized();

    publish(issued(payment));

    await().atMost(WAIT).until(() -> status(payment).equals(Optional.of(Status.CAPTURED)));
    assertThat(payments.find(payment.transactionId()).orElseThrow().captured()).isEqualTo(BILL);
    assertThat(FakePaymentGateway.captures(paymentId(payment))).containsExactly(BILL);
  }

  /** Delivered again after the first delivery completed, as after a restart. */
  @Test
  void capturesOnceForAnEventDeliveredTwice() {
    SessionPayment payment = authorized();

    publish(issued(payment));
    await().atMost(WAIT).until(() -> status(payment).equals(Optional.of(Status.CAPTURED)));
    publish(issued(payment));

    await().atMost(WAIT).until(() -> outstanding(payment) == 0);
    assertThat(FakePaymentGateway.calls(captureKey(payment))).isOne();
  }

  @Test
  void releasesTheHoldWhenNothingIsOwed() {
    SessionPayment payment = authorized();

    publish(new ChargeDetailRecordIssued(payment.transactionId(), Money.zero(EUR), ISSUED_AT));

    await().atMost(WAIT).until(() -> status(payment).equals(Optional.of(Status.RELEASED)));
    assertThat(FakePaymentGateway.cancels(paymentId(payment))).isOne();
    assertThat(FakePaymentGateway.captures(paymentId(payment))).isEmpty();
  }

  @Test
  void capturesTheHoldAndKeepsTheRestOfABillAboveIt() {
    SessionPayment payment = authorized();
    Money bill = new Money(6_250, EUR);

    publish(new ChargeDetailRecordIssued(payment.transactionId(), bill, ISSUED_AT));

    await().atMost(WAIT).until(() -> status(payment).equals(Optional.of(Status.CAPTURED)));
    assertThat(FakePaymentGateway.captures(paymentId(payment))).containsExactly(HOLD);
    assertThat(payments.find(payment.transactionId()).orElseThrow().uncovered())
        .contains(new Money(1_250, EUR));
  }

  @Test
  void capturesNothingForAHoldAlreadyReleased() {
    SessionPayment payment = authorized();
    payments.replace(payment, payment.release(ISSUED_AT));

    publish(issued(payment));

    await().atMost(WAIT).until(() -> outstanding(payment) == 0);
    assertThat(status(payment)).contains(Status.RELEASED);
    assertThat(FakePaymentGateway.calls(captureKey(payment))).isZero();
  }

  @Test
  void capturesNothingForACardThatWasDeclined() {
    SessionPayment payment =
        SessionPayment.preAuthorized(
            TRANSACTION_IDS.incrementAndGet(),
            "TAG",
            HOLD,
            new Authorization.Declined(null, "insufficient_funds"),
            STARTED_AT);
    payments.add(payment);

    publish(issued(payment));

    await().atMost(WAIT).until(() -> outstanding(payment) == 0);
    assertThat(status(payment)).contains(Status.DECLINED);
    assertThat(FakePaymentGateway.calls(captureKey(payment))).isZero();
  }

  @Test
  void waitsForThePreAuthorizationOfTheSession() {
    SessionPayment payment = authorized();
    jdbc.sql("delete from session_payment where transaction_id = ?")
        .param(payment.transactionId())
        .update();

    publish(issued(payment));

    await().atMost(WAIT).until(() -> failed(payment) == 1);
    assertThat(FakePaymentGateway.calls(captureKey(payment))).isZero();
  }

  /** The definition of done of the phase: the capture happens exactly once, after a crash. */
  @Test
  void capturesExactlyOnceAtTheNextStartAfterACrashBeforeTheCapture() {
    SessionPayment payment = authorized();
    FakePaymentGateway.OFFLINE.add(paymentId(payment));

    publish(issued(payment));

    await().atMost(WAIT).until(() -> failed(payment) == 1);
    assertThat(status(payment)).contains(Status.AUTHORIZED);

    FakePaymentGateway.OFFLINE.remove(paymentId(payment));
    try (ConfigurableApplicationContext restarted = restart()) {
      await().atMost(WAIT).until(() -> status(payment).equals(Optional.of(Status.CAPTURED)));
    }
    // Sent twice with the same key, taken once.
    assertThat(FakePaymentGateway.calls(captureKey(payment))).isEqualTo(2);
    assertThat(FakePaymentGateway.captures(paymentId(payment))).containsExactly(BILL);
    assertThat(outstanding(payment)).isZero();
  }

  private SessionPayment authorized() {
    int transactionId = TRANSACTION_IDS.incrementAndGet();
    SessionPayment payment =
        SessionPayment.preAuthorized(
            transactionId,
            "TAG",
            HOLD,
            new Authorization.Authorized("pi_capture_" + transactionId),
            STARTED_AT);
    payments.add(payment);
    return payment;
  }

  private static ChargeDetailRecordIssued issued(SessionPayment payment) {
    return new ChargeDetailRecordIssued(payment.transactionId(), BILL, ISSUED_AT);
  }

  private static String paymentId(SessionPayment payment) {
    return "pi_capture_" + payment.transactionId();
  }

  private static IdempotencyKey captureKey(SessionPayment payment) {
    return IdempotencyKey.of(payment.transactionId(), IdempotencyKey.Step.CAPTURE);
  }

  private void publish(ChargeDetailRecordIssued record) {
    transactions.executeWithoutResult(status -> events.publishEvent(record));
  }

  private Optional<Status> status(SessionPayment payment) {
    return payments.find(payment.transactionId()).map(SessionPayment::status);
  }

  private long outstanding(SessionPayment payment) {
    return publications(payment, "completion_date is null");
  }

  private long failed(SessionPayment payment) {
    return publications(payment, "status = 'FAILED'");
  }

  private long publications(SessionPayment payment, String condition) {
    return jdbc.sql(
            "select count(*) from event_publication where listener_id like '%Capturer%'"
                + " and serialized_event like ? and "
                + condition)
        .param("%\"transactionId\":" + payment.transactionId() + ",%")
        .query(Long.class)
        .single();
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
