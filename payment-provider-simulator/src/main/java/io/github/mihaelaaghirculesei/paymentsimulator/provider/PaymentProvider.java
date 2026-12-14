package io.github.mihaelaaghirculesei.paymentsimulator.provider;

import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/**
 * Keeps payment intents in memory and answers each request as Stripe would, see docs/adr/0027.
 *
 * <p>Every operation takes an idempotency key, or null for none, and a fingerprint of the request.
 * A key sent again with the same fingerprint gets the first answer, an error included, and the work
 * is not done twice. The same key with another fingerprint is refused.
 *
 * <p>A capture or a cancel raises an event, once: a request answered from its idempotency key
 * raises none, as Stripe sends no second webhook for it.
 */
public final class PaymentProvider {

  /** Like the Stripe test cards of the same name. */
  public static final String CARD_VISA = "pm_card_visa";

  public static final String CARD_DECLINED = "pm_card_chargeDeclined";
  public static final String CARD_INSUFFICIENT_FUNDS =
      "pm_card_visa_chargeDeclinedInsufficientFunds";

  private final Clock clock;
  private final Consumer<ProviderEvent> events;
  private final Map<String, PaymentIntent> intents = new ConcurrentHashMap<>();
  private final Map<String, Remembered> answers = new ConcurrentHashMap<>();

  public PaymentProvider(Clock clock, Consumer<ProviderEvent> events) {
    this.clock = clock;
    this.events = events;
  }

  public PaymentIntent create(
      CreatePaymentIntent request, @Nullable String idempotencyKey, String fingerprint) {
    return once(idempotencyKey, fingerprint, () -> create(request));
  }

  public PaymentIntent capture(
      String id,
      @Nullable Long amountToCapture,
      @Nullable String idempotencyKey,
      String fingerprint) {
    return once(
        idempotencyKey,
        fingerprint,
        () ->
            raise(
                ProviderEvent.Type.PAYMENT_INTENT_SUCCEEDED,
                move(id, intent -> intent.capture(amountToCapture))));
  }

  public PaymentIntent cancel(String id, @Nullable String idempotencyKey, String fingerprint) {
    return once(
        idempotencyKey,
        fingerprint,
        () -> raise(ProviderEvent.Type.PAYMENT_INTENT_CANCELED, move(id, PaymentIntent::cancel)));
  }

  private PaymentIntent create(CreatePaymentIntent request) {
    String id = newId("pi_");
    return switch (request.paymentMethod()) {
      case CARD_VISA -> store(PaymentIntent.authorized(id, request, clock.instant()));
      case CARD_DECLINED -> declined(id, request, "generic_decline", "Your card was declined.");
      case CARD_INSUFFICIENT_FUNDS ->
          declined(id, request, "insufficient_funds", "Your card has insufficient funds.");
      default -> throw ProviderError.noSuchPaymentMethod(request.paymentMethod());
    };
  }

  // Stripe keeps a declined intent, waiting for another card, and names it in the error.
  private PaymentIntent declined(
      String id, CreatePaymentIntent request, String declineCode, String message) {
    PaymentIntent intent = store(PaymentIntent.declined(id, request, declineCode, clock.instant()));
    throw ProviderError.declined(intent, declineCode, message);
  }

  private PaymentIntent raise(ProviderEvent.Type type, PaymentIntent intent) {
    events.accept(new ProviderEvent(newId("evt_"), type, intent, clock.instant()));
    return intent;
  }

  private static String newId(String prefix) {
    return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
  }

  private PaymentIntent store(PaymentIntent intent) {
    intents.put(intent.id(), intent);
    return intent;
  }

  // One move at a time, so two moves of the same intent cannot both start from the same state.
  private synchronized PaymentIntent move(String id, UnaryOperator<PaymentIntent> transition) {
    PaymentIntent current = intents.get(id);
    if (current == null) {
      throw ProviderError.noSuchPaymentIntent(id);
    }
    return store(transition.apply(current));
  }

  private PaymentIntent once(
      @Nullable String idempotencyKey, String fingerprint, Supplier<PaymentIntent> work) {
    if (idempotencyKey == null) {
      return work.get();
    }
    // compute runs the work at most once per key, even for two requests at the same moment.
    Remembered remembered =
        answers.compute(
            idempotencyKey,
            (key, first) -> first != null ? first : Remembered.of(fingerprint, work));
    if (!remembered.fingerprint().equals(fingerprint)) {
      throw ProviderError.idempotencyKeyReused(idempotencyKey);
    }
    return remembered.replay();
  }

  private record Remembered(
      String fingerprint, @Nullable PaymentIntent intent, @Nullable ProviderError error) {

    static Remembered of(String fingerprint, Supplier<PaymentIntent> work) {
      try {
        return new Remembered(fingerprint, work.get(), null);
      } catch (ProviderError e) {
        return new Remembered(fingerprint, null, e);
      }
    }

    PaymentIntent replay() {
      if (error != null) {
        throw error;
      }
      return Objects.requireNonNull(intent);
    }
  }
}
