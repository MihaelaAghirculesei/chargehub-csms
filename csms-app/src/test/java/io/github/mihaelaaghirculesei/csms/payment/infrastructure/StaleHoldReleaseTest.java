package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.payment.domain.Authorization;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment.Status;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** The holds of sessions that got no bill in time are given back. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, FakePaymentGateway.class})
class StaleHoldReleaseTest {

  private static final Money HOLD = new Money(5_000, Currency.getInstance("EUR"));
  // Far from the ids the database gives to sessions of other tests in the shared context.
  private static final AtomicInteger TRANSACTION_IDS = new AtomicInteger(950_000);

  @Autowired private StaleHoldRelease release;
  @Autowired private SessionPaymentRepository payments;
  @Autowired private Clock clock;

  @Test
  void releasesAHoldThatWaitedLongerThanTheLimit() {
    SessionPayment stale = authorized(clock.instant().minus(Duration.ofDays(3)));

    release.run();

    assertThat(status(stale)).isEqualTo(Status.RELEASED);
    assertThat(FakePaymentGateway.cancels(paymentId(stale))).isOne();
  }

  @Test
  void keepsAHoldWithinTheLimit() {
    SessionPayment recent = authorized(clock.instant().minus(Duration.ofHours(1)));

    release.run();

    assertThat(status(recent)).isEqualTo(Status.AUTHORIZED);
    assertThat(FakePaymentGateway.cancels(paymentId(recent))).isZero();
  }

  @Test
  void triesAgainNextTimeWhenStripeCannotBeReached() {
    SessionPayment stale = authorized(clock.instant().minus(Duration.ofDays(3)));
    SessionPayment other = authorized(clock.instant().minus(Duration.ofDays(3)));
    FakePaymentGateway.OFFLINE.add(paymentId(stale));

    release.run();

    assertThat(status(stale)).isEqualTo(Status.AUTHORIZED);
    assertThat(status(other)).isEqualTo(Status.RELEASED);

    FakePaymentGateway.OFFLINE.remove(paymentId(stale));
    release.run();

    assertThat(status(stale)).isEqualTo(Status.RELEASED);
    assertThat(FakePaymentGateway.cancels(paymentId(stale))).isOne();
  }

  private SessionPayment authorized(Instant at) {
    int transactionId = TRANSACTION_IDS.incrementAndGet();
    SessionPayment payment =
        SessionPayment.preAuthorized(
            transactionId,
            "TAG",
            HOLD,
            new Authorization.Authorized("pi_stale_" + transactionId),
            at);
    payments.add(payment);
    return payment;
  }

  private static String paymentId(SessionPayment payment) {
    return "pi_stale_" + payment.transactionId();
  }

  private Status status(SessionPayment payment) {
    return payments.find(payment.transactionId()).orElseThrow().status();
  }
}
