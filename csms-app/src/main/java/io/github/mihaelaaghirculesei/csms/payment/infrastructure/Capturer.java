package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.billing.ChargeDetailRecordIssued;
import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGateway;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import java.time.Clock;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/** Takes the bill of each session from the card it was held on, see docs/adr/0025. */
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
      case AUTHORIZED -> capture(payment, record);
      case CAPTURED ->
          log.atInfo()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log("Transaction {} is already captured", transactionId);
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

  private void capture(SessionPayment payment, ChargeDetailRecordIssued record) {
    int transactionId = payment.transactionId();
    // Built before the call, so a bill the payment cannot take fails without reaching Stripe.
    SessionPayment captured = payment.capture(record.totalInclVat(), clock.instant());
    gateway.capture(
        Objects.requireNonNull(payment.paymentId()),
        record.totalInclVat(),
        IdempotencyKey.of(transactionId, IdempotencyKey.Step.CAPTURE));
    if (payments.replace(payment, captured)) {
      log.atInfo()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log("Captured {} for transaction {}", record.totalInclVat(), transactionId);
    }
  }
}
