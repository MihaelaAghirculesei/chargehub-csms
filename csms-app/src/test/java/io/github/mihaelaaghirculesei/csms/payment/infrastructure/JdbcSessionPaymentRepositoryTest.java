package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.payment.domain.Authorization;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Instant;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JdbcSessionPaymentRepositoryTest {

  private static final Money HOLD = new Money(5_000, Currency.getInstance("EUR"));
  private static final Instant AT = Instant.parse("2026-12-08T10:00:00Z");
  // Far from the ids the database gives to sessions of other tests in the shared context.
  private static final AtomicInteger TRANSACTION_IDS = new AtomicInteger(920_000);

  @Autowired private SessionPaymentRepository payments;
  @Autowired private JdbcClient jdbc;

  @Test
  void storesAnAuthorizedPayment() {
    int transactionId = TRANSACTION_IDS.incrementAndGet();

    assertThat(payments.add(authorized(transactionId, "pi_stored"))).isTrue();

    assertThat(row(transactionId))
        .isEqualTo(
            Map.of(
                "status", "AUTHORIZED",
                "currency", "EUR",
                "amount_cents", 5_000L,
                "payment_id", "pi_stored"));
  }

  @Test
  void storesATagWithoutACard() {
    int transactionId = TRANSACTION_IDS.incrementAndGet();

    payments.add(SessionPayment.withoutPaymentMethod(transactionId, "TAG", HOLD, AT));

    Map<String, Object> expected = new HashMap<>();
    expected.put("status", "NO_PAYMENT_METHOD");
    expected.put("currency", "EUR");
    expected.put("amount_cents", 5_000L);
    expected.put("payment_id", null);
    assertThat(row(transactionId)).isEqualTo(expected);
  }

  @Test
  void keepsTheFirstPaymentOfATransaction() {
    int transactionId = TRANSACTION_IDS.incrementAndGet();
    payments.add(authorized(transactionId, "pi_first"));

    assertThat(payments.add(authorized(transactionId, "pi_second"))).isFalse();

    assertThat(row(transactionId)).containsEntry("payment_id", "pi_first");
  }

  @Test
  void findsAPaymentAsItWasStored() {
    SessionPayment payment =
        SessionPayment.preAuthorized(
            TRANSACTION_IDS.incrementAndGet(),
            "TAG",
            HOLD,
            new Authorization.Declined(null, "insufficient_funds"),
            AT);
    payments.add(payment);

    assertThat(payments.find(payment.transactionId())).contains(payment);
  }

  @Test
  void findsNoPaymentOfAnotherTransaction() {
    assertThat(payments.find(TRANSACTION_IDS.incrementAndGet())).isEmpty();
  }

  @Test
  void findsAPaymentByTheIdOfItsProvider() {
    SessionPayment payment = authorized(TRANSACTION_IDS.incrementAndGet(), "pi_known");
    payments.add(payment);

    assertThat(payments.findByPaymentId("pi_known")).contains(payment);
    assertThat(payments.findByPaymentId("pi_unknown")).isEmpty();
  }

  @Test
  void movesAPaymentOnlyFromTheStateItWasReadIn() {
    SessionPayment authorized = authorized(TRANSACTION_IDS.incrementAndGet(), "pi_capture");
    payments.add(authorized);
    SessionPayment captured =
        authorized.settle(new Money(6_250, HOLD.currency()), AT.plusSeconds(3_600));

    assertThat(payments.replace(authorized, captured)).isTrue();
    assertThat(payments.replace(authorized, captured)).isFalse();

    assertThat(payments.find(authorized.transactionId())).contains(captured);
  }

  @Test
  void findsTheHoldsThatWaitedLongestFirst() {
    // Before any other payment of the shared database, so the limit cannot leave them out.
    Instant longAgo = Instant.parse("2000-01-01T00:00:00Z");
    SessionPayment older = authorized(TRANSACTION_IDS.incrementAndGet(), "pi_older", longAgo);
    SessionPayment newer =
        authorized(TRANSACTION_IDS.incrementAndGet(), "pi_newer", longAgo.plusSeconds(60));
    SessionPayment recent =
        authorized(TRANSACTION_IDS.incrementAndGet(), "pi_recent", longAgo.plusSeconds(120));
    SessionPayment declined =
        SessionPayment.preAuthorized(
            TRANSACTION_IDS.incrementAndGet(),
            "TAG",
            HOLD,
            new Authorization.Declined(null, "insufficient_funds"),
            longAgo);
    List.of(newer, recent, older, declined).forEach(payments::add);

    assertThat(payments.authorizedBefore(longAgo.plusSeconds(90), 2)).containsExactly(older, newer);
  }

  private static SessionPayment authorized(int transactionId, String paymentId, Instant at) {
    return SessionPayment.preAuthorized(
        transactionId, "TAG", HOLD, new Authorization.Authorized(paymentId), at);
  }

  private static SessionPayment authorized(int transactionId, String paymentId) {
    return SessionPayment.preAuthorized(
        transactionId, "TAG", HOLD, new Authorization.Authorized(paymentId), AT);
  }

  private Map<String, Object> row(int transactionId) {
    return jdbc.sql(
            "select status, currency, amount_cents, payment_id from session_payment"
                + " where transaction_id = ?")
        .param(transactionId)
        .query()
        .singleRow();
  }
}
