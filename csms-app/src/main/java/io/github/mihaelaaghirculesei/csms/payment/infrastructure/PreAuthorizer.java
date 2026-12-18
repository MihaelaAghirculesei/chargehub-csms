package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.payment.PaymentDeclined;
import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGateway;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentMethodRepository;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import io.github.mihaelaaghirculesei.csms.session.SessionStarted;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Clock;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionTemplate;

/** Holds an amount on the card of each accepted session when it starts, see docs/adr/0025. */
@Component
class PreAuthorizer {

  private static final String TRANSACTION_ID = "transactionId";

  private static final Logger log = LoggerFactory.getLogger(PreAuthorizer.class);

  private final Clock clock;
  private final PaymentMethodRepository methods;
  private final PaymentGateway gateway;
  private final SessionPaymentRepository payments;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transactions;
  private final Money hold;

  PreAuthorizer(
      Clock clock,
      PaymentMethodRepository methods,
      PaymentGateway gateway,
      SessionPaymentRepository payments,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactionManager,
      PreAuthorizationProperties properties) {
    this.clock = clock;
    this.methods = methods;
    this.gateway = gateway;
    this.payments = payments;
    this.events = events;
    this.transactions = new TransactionTemplate(transactionManager);
    this.hold = properties.hold();
  }

  /**
   * Fails when Stripe cannot be reached or gives an unexpected answer: the event then stays
   * outstanding and is delivered again, with the same idempotency key.
   */
  // Without a transaction: one around the call to Stripe would keep a database connection from the
  // pool for as long as Stripe takes to answer. The insert gets its own, after Stripe answered.
  @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
  void on(SessionStarted session) {
    int transactionId = session.transactionId();
    if (!session.authorized()) {
      log.atInfo()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log("Nothing to hold for transaction {}: its tag was refused", transactionId);
      return;
    }
    // Past the 24 hours Stripe keeps an idempotency key, only the stored row stops a second hold.
    if (payments.find(transactionId).isPresent()) {
      log.atInfo()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log("Transaction {} already has its payment", transactionId);
      return;
    }
    SessionPayment payment =
        methods
            .findByIdTag(session.idTag())
            .map(method ->
                SessionPayment.preAuthorized(
                    transactionId,
                    session.idTag(),
                    hold,
                    gateway.authorize(
                        method,
                        hold,
                        IdempotencyKey.of(transactionId, IdempotencyKey.Step.AUTHORIZE)),
                    clock.instant()))
            .orElseGet(() ->
                SessionPayment.withoutPaymentMethod(
                    transactionId, session.idTag(), hold, clock.instant()));
    if (Boolean.TRUE.equals(transactions.execute(_ -> stored(payment)))) {
      logged(payment);
    }
  }

  // The event is stored with the payment, so a declined card is never left without its event.
  private boolean stored(SessionPayment payment) {
    if (!payments.add(payment)) {
      return false;
    }
    if (payment.status() == SessionPayment.Status.DECLINED) {
      events.publishEvent(
          new PaymentDeclined(
              payment.transactionId(), payment.idTag(), Objects.requireNonNull(payment.reason())));
    }
    return true;
  }

  private static void logged(SessionPayment payment) {
    int transactionId = payment.transactionId();
    switch (payment.status()) {
      case AUTHORIZED ->
          log.atInfo()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log("Held {} for transaction {}", payment.amount(), transactionId);
      case DECLINED ->
          log.atWarn()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log("The card of transaction {} was declined: {}", transactionId, payment.reason());
      case NO_PAYMENT_METHOD ->
          log.atWarn()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log(
                  "Tag {} of transaction {} has no card: nothing is held",
                  payment.idTag(),
                  transactionId);
      case CAPTURED, RELEASED ->
          throw new IllegalStateException(
              "A payment is settled only after its pre-authorization: " + transactionId);
    }
  }
}
