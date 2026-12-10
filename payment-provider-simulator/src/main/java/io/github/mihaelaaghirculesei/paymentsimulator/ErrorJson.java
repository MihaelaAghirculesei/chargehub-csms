package io.github.mihaelaaghirculesei.paymentsimulator;

import io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentIntent;
import io.github.mihaelaaghirculesei.paymentsimulator.provider.ProviderError;
import org.jspecify.annotations.Nullable;

/** An error in the shape of the Stripe API: the details sit under one "error" field. */
record ErrorJson(Detail error) {

  record Detail(
      String type,
      @Nullable String code,
      @Nullable String declineCode,
      @Nullable String param,
      @Nullable String message,
      @Nullable PaymentIntentJson paymentIntent) {}

  static ErrorJson of(ProviderError error) {
    PaymentIntent intent = error.paymentIntent();
    return new ErrorJson(
        new Detail(
            error.type(),
            error.code(),
            error.declineCode(),
            error.param(),
            error.getMessage(),
            intent == null ? null : PaymentIntentJson.of(intent)));
  }
}
