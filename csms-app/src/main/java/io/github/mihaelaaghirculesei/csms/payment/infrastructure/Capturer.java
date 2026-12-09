package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.billing.ChargeDetailRecordIssued;
import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGateway;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Clock;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Settles the payment of each billed session, see docs/adr/0025: captures the bill on the card it
 * was held on, or gives the hold back when nothing is owed.
 */
@Component
class Capturer {

  private static final String TRANSACTION_ID = "transactionId";

  private static final Logger log = LoggerFactory.getLogger(Capturer.class);

  private final Clock clock;
  private final PaymentGateway gateway;
  private final SessionPaymentRepository payments;

  Capturer(Clock clock, PaymentGateway gateway, SessionPaymentRepository payments) {
    this.clock = clock;
    this.gateway = gateway;
    this.payments = payments;
  }

  /**
   * Fails when the session has no payment yet, because its pre-authorization is still outstanding,
   * or when Stripe cannot be reached: the event then stays outstanding and is delivered again, with
   * the same idempotency key.
   */
  // Without a transaction, for the same reason as the pre-authorization: no database connection
  // waits on Stripe.
  @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
  void on(ChargeDetailRecordIssued record) {
    int transactionId = record.transactionId();
    SessionPayment payment =
        payments
            .find(transactionId)
            .orElseThrow(() ->
                new IllegalStateException(
                    "Transaction "
                        + transactionId
                        + " has no payment yet: its capture waits for the pre-authorization"));
    switch (payment.status()) {
      case AUTHORIZED -> settle(payment, record);
      case CAPTURED ->
          log.atInfo()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log("Transaction {} is already captured", transactionId);
      case RELEASED ->
          log.atWarn()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log(
                  "Transaction {} owes {}, but its hold was already released",
                  transactionId,
                  record.totalInclVat());
      case DECLINED, NO_PAYMENT_METHOD ->
          log.atWarn()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log(
                  "Transaction {} owes {} and is not paid by card: {}",
                  transactionId,
                  record.totalInclVat(),
                  payment.status());
    }
  }

  private void settle(SessionPayment payment, ChargeDetailRecordIssued record) {
    int transactionId = payment.transactionId();
    // Decided before the call, so a bill the payment cannot take fails without reaching Stripe.
    SessionPayment settled = payment.settle(record.totalInclVat(), clock.instant());
    String paymentId = Objects.requireNonNull(payment.paymentId());
    Money captured = settled.captured();
    if (captured == null) {
      gateway.cancel(paymentId, IdempotencyKey.of(transactionId, IdempotencyKey.Step.CANCEL));
    } else {
      gateway.capture(
          paymentId, captured, IdempotencyKey.of(transactionId, IdempotencyKey.Step.CAPTURE));
    }
    if (payments.replace(payment, settled)) {
      logged(settled);
    }
  }

  private static void logged(SessionPayment settled) {
    int transactionId = settled.transactionId();
    Money captured = settled.captured();
    if (captured == null) {
      log.atInfo()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log("Released the hold of transaction {}: nothing is owed", transactionId);
      return;
    }
    log.atInfo()
        .addKeyValue(TRANSACTION_ID, transactionId)
        .log("Captured {} for transaction {}", captured, transactionId);
    settled
        .uncovered()
        .ifPresent(uncovered ->
            log.atWarn()
                .addKeyValue(TRANSACTION_ID, transactionId)
                .log(
                    "The bill of transaction {} is above its hold: {} is not paid",
                    transactionId,
                    uncovered));
  }
}
