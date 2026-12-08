package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import com.stripe.StripeClient;
import com.stripe.exception.CardException;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCaptureParams;
import com.stripe.param.PaymentIntentCreateParams;
import io.github.mihaelaaghirculesei.csms.payment.domain.Authorization;
import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGateway;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGatewayException;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentMethod;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** Payments as Stripe payment intents with manual capture. */
@Component
class StripePaymentGateway implements PaymentGateway {

  // The state of an intent whose amount is held and waits for its capture.
  private static final String REQUIRES_CAPTURE = "requires_capture";

  private final StripeClient stripe;

  StripePaymentGateway(StripeClient stripe) {
    this.stripe = stripe;
  }

  @Override
  public Authorization authorize(PaymentMethod method, Money amount, IdempotencyKey key) {
    // Confirmed at once and off session: the driver is at the charge point, not in a browser, so
    // a card that asks for the driver is declined.
    PaymentIntentCreateParams params =
        PaymentIntentCreateParams.builder()
            .setAmount(amount.cents())
            .setCurrency(amount.currency().getCurrencyCode().toLowerCase(Locale.ROOT))
            .setCustomer(method.customerId())
            .setPaymentMethod(method.paymentMethodId())
            .setCaptureMethod(PaymentIntentCreateParams.CaptureMethod.MANUAL)
            .setConfirm(true)
            .setOffSession(true)
            .build();
    try {
      return authorization(stripe.v1().paymentIntents().create(params, options(key)));
    } catch (CardException declined) {
      return declined(declined);
    } catch (StripeException e) {
      throw failed("authorize", key, e);
    }
  }

  @Override
  public void capture(String paymentId, Money amount, IdempotencyKey key) {
    PaymentIntentCaptureParams params =
        PaymentIntentCaptureParams.builder().setAmountToCapture(amount.cents()).build();
    try {
      stripe.v1().paymentIntents().capture(paymentId, params, options(key));
    } catch (StripeException e) {
      throw failed("capture", key, e);
    }
  }

  @Override
  public void cancel(String paymentId, IdempotencyKey key) {
    try {
      stripe.v1().paymentIntents().cancel(paymentId, options(key));
    } catch (StripeException e) {
      throw failed("cancel", key, e);
    }
  }

  static Authorization authorization(PaymentIntent intent) {
    if (REQUIRES_CAPTURE.equals(intent.getStatus())) {
      return new Authorization.Authorized(intent.getId());
    }
    return new Authorization.Declined(intent.getId(), String.valueOf(intent.getStatus()));
  }

  static Authorization declined(CardException declined) {
    @Nullable PaymentIntent intent =
        declined.getStripeError() == null ? null : declined.getStripeError().getPaymentIntent();
    String reason =
        declined.getDeclineCode() != null ? declined.getDeclineCode() : declined.getCode();
    return new Authorization.Declined(
        intent == null ? null : intent.getId(), reason == null ? "card_declined" : reason);
  }

  private static RequestOptions options(IdempotencyKey key) {
    return RequestOptions.builder().setIdempotencyKey(key.value()).build();
  }

  private static PaymentGatewayException failed(
      String step, IdempotencyKey key, StripeException cause) {
    return new PaymentGatewayException(
        "Stripe could not " + step + " " + key.value() + ": " + cause.getMessage(), cause);
  }
}
