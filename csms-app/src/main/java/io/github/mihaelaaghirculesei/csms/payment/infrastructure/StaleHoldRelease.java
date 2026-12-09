package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGateway;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGatewayException;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Gives back the holds that waited too long for their bill, such as the hold of a session that
 * never stopped. Without it, the amount stays blocked on the card of the driver for days.
 *
 * <p>Safe on several instances at once: both send the same idempotency key to Stripe, and only one
 * moves the row from authorized to released.
 */
@Component
class StaleHoldRelease {

  // Enough for one run on a normal day; a larger backlog is worked off over the next runs.
  private static final int BATCH = 100;
  private static final String TRANSACTION_ID = "transactionId";

  private static final Logger log = LoggerFactory.getLogger(StaleHoldRelease.class);

  private final Clock clock;
  private final PaymentGateway gateway;
  private final SessionPaymentRepository payments;
  private final Duration releaseAfter;

  StaleHoldRelease(
      Clock clock,
      PaymentGateway gateway,
      SessionPaymentRepository payments,
      PreAuthorizationProperties properties) {
    this.clock = clock;
    this.gateway = gateway;
    this.payments = payments;
    this.releaseAfter = properties.releaseAfter();
  }

  void run() {
    Instant now = clock.instant();
    List<SessionPayment> stale = payments.authorizedBefore(now.minus(releaseAfter), BATCH);
    for (SessionPayment payment : stale) {
      release(payment, now);
    }
  }

  // One failing payment must not keep the others on the card: it is logged and tried next run.
  private void release(SessionPayment payment, Instant now) {
    int transactionId = payment.transactionId();
    try {
      gateway.cancel(
          Objects.requireNonNull(payment.paymentId()),
          IdempotencyKey.of(transactionId, IdempotencyKey.Step.CANCEL));
    } catch (PaymentGatewayException e) {
      log.atWarn()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .setCause(e)
          .log("Could not release the hold of transaction {}; trying again later", transactionId);
      return;
    }
    if (payments.replace(payment, payment.release(now))) {
      log.atWarn()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log(
              "Released the hold of transaction {}: no bill after {}", transactionId, releaseAfter);
    }
  }
}
