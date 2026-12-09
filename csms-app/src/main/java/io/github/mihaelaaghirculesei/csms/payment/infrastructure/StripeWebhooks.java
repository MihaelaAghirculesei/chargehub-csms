package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import com.stripe.exception.EventDataObjectDeserializationException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.StripeObject;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment.Status;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies the webhooks of Stripe once each, and only forward, see docs/adr/0026. The signature is
 * checked before an event gets here.
 */
@Component
class StripeWebhooks {

  static final String CANCELED = "payment_intent.canceled";
  static final String SUCCEEDED = "payment_intent.succeeded";

  private static final String TRANSACTION_ID = "transactionId";

  private static final String RECORD =
      """
      insert into stripe_webhook_event (event_id, type, payment_id, created_at, received_at)
      values (:eventId, :type, :paymentId, :createdAt, :receivedAt)
      on conflict (event_id) do nothing
      """;

  private static final Logger log = LoggerFactory.getLogger(StripeWebhooks.class);

  enum Outcome {
    HANDLED,
    /** The event was handled before: Stripe sent it again. */
    DUPLICATE,
    /** The event names a payment that is not stored yet; Stripe is to send it again later. */
    UNKNOWN_PAYMENT
  }

  private final Clock clock;
  private final JdbcClient jdbc;
  private final SessionPaymentRepository payments;

  StripeWebhooks(Clock clock, JdbcClient jdbc, SessionPaymentRepository payments) {
    this.clock = clock;
    this.jdbc = jdbc;
    this.payments = payments;
  }

  // The record of the event and the change it makes commit together: an event is either fully
  // handled or not at all, and then Stripe sends it again.
  @Transactional
  public Outcome receive(Event event) {
    String type = event.getType();
    boolean handled = CANCELED.equals(type) || SUCCEEDED.equals(type);
    @Nullable String paymentId = handled ? paymentIntentId(event) : null;
    Optional<SessionPayment> payment =
        paymentId == null ? Optional.empty() : payments.findByPaymentId(paymentId);
    if (handled && payment.isEmpty()) {
      log.atInfo().log("Event {} names the unknown payment {}", event.getId(), paymentId);
      return Outcome.UNKNOWN_PAYMENT;
    }
    if (!record(event, paymentId)) {
      log.atInfo().log("Event {} was handled already", event.getId());
      return Outcome.DUPLICATE;
    }
    payment.ifPresent(stored -> apply(type, stored));
    return Outcome.HANDLED;
  }

  private void apply(String type, SessionPayment payment) {
    if (CANCELED.equals(type)) {
      canceled(payment);
    } else {
      succeeded(payment);
    }
  }

  private void canceled(SessionPayment payment) {
    int transactionId = payment.transactionId();
    switch (payment.status()) {
      case AUTHORIZED -> {
        if (payments.replace(payment, payment.release(clock.instant()))) {
          log.atWarn()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log("Stripe released the hold of transaction {}", transactionId);
        } else {
          log.atInfo()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log("Transaction {} moved on before Stripe released its hold", transactionId);
        }
      }
      case RELEASED, DECLINED ->
          log.atInfo()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log("Stripe confirms the end of the hold of transaction {}", transactionId);
      case CAPTURED, NO_PAYMENT_METHOD ->
          log.atWarn()
              .addKeyValue(TRANSACTION_ID, transactionId)
              .log(
                  "Ignored a cancel of transaction {}, which is {}",
                  transactionId,
                  payment.status());
    }
  }

  // The event does not know the bill, so it never captures: a payment still authorized here has
  // its own capture under way, which stores the bill.
  private static void succeeded(SessionPayment payment) {
    int transactionId = payment.transactionId();
    if (payment.status() == Status.CAPTURED || payment.status() == Status.AUTHORIZED) {
      log.atInfo()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log("Stripe confirms the capture of transaction {}", transactionId);
    } else {
      log.atWarn()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log("Ignored a capture of transaction {}, which is {}", transactionId, payment.status());
    }
  }

  private boolean record(Event event, @Nullable String paymentId) {
    return jdbc.sql(RECORD)
            .param("eventId", event.getId())
            .param("type", event.getType())
            .param("paymentId", paymentId)
            .param("createdAt", Instant.ofEpochSecond(event.getCreated()).atOffset(ZoneOffset.UTC))
            .param("receivedAt", clock.instant().atOffset(ZoneOffset.UTC))
            .update()
        == 1;
  }

  // Read without the check of the API version: only the id of the intent is needed, and it does
  // not change between versions.
  private static String paymentIntentId(Event event) {
    try {
      StripeObject object = event.getDataObjectDeserializer().deserializeUnsafe();
      if (object instanceof PaymentIntent intent && intent.getId() != null) {
        return intent.getId();
      }
      throw new IllegalArgumentException("Event " + event.getId() + " carries no payment intent");
    } catch (EventDataObjectDeserializationException e) {
      throw new IllegalArgumentException("Event " + event.getId() + " cannot be read", e);
    }
  }
}
