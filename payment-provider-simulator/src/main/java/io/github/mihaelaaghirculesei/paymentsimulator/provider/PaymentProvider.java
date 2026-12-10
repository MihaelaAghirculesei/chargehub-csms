package io.github.mihaelaaghirculesei.paymentsimulator.provider;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/** Keeps payment intents in memory and answers each request as Stripe would, see docs/adr/0027. */
public final class PaymentProvider {

  /** Like the Stripe test cards of the same name. */
  public static final String CARD_VISA = "pm_card_visa";

  public static final String CARD_DECLINED = "pm_card_chargeDeclined";
  public static final String CARD_INSUFFICIENT_FUNDS =
      "pm_card_visa_chargeDeclinedInsufficientFunds";

  private final Clock clock;
  private final Map<String, PaymentIntent> intents = new ConcurrentHashMap<>();

  public PaymentProvider(Clock clock) {
    this.clock = clock;
  }

  public PaymentIntent create(CreatePaymentIntent request) {
    String id = "pi_" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
    return switch (request.paymentMethod()) {
      case CARD_VISA -> store(PaymentIntent.authorized(id, request, clock.instant()));
      case CARD_DECLINED -> declined(id, request, "generic_decline", "Your card was declined.");
      case CARD_INSUFFICIENT_FUNDS ->
          declined(id, request, "insufficient_funds", "Your card has insufficient funds.");
      default -> throw ProviderError.noSuchPaymentMethod(request.paymentMethod());
    };
  }

  public PaymentIntent capture(String id, @Nullable Long amountToCapture) {
    return move(id, intent -> intent.capture(amountToCapture));
  }

  public PaymentIntent cancel(String id) {
    return move(id, PaymentIntent::cancel);
  }

  // Stripe keeps a declined intent, waiting for another card, and names it in the error.
  private PaymentIntent declined(
      String id, CreatePaymentIntent request, String declineCode, String message) {
    PaymentIntent intent = store(PaymentIntent.declined(id, request, declineCode, clock.instant()));
    throw ProviderError.declined(intent, declineCode, message);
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
}
