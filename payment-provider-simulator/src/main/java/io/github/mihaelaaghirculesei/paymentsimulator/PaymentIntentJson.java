package io.github.mihaelaaghirculesei.paymentsimulator;

import io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentIntent;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * A payment intent in the shape of the Stripe API. Names turn into snake case on the way out, see
 * application.yaml.
 */
record PaymentIntentJson(
    String id,
    String object,
    long amount,
    long amountCapturable,
    long amountReceived,
    String captureMethod,
    String currency,
    String customer,
    String paymentMethod,
    String status,
    long created,
    boolean livemode,
    @Nullable LastPaymentError lastPaymentError) {

  /** Why the last card was declined. */
  record LastPaymentError(String type, String code, String declineCode) {}

  static PaymentIntentJson of(PaymentIntent intent) {
    String declineCode = intent.declineCode();
    return new PaymentIntentJson(
        intent.id(),
        "payment_intent",
        intent.amount(),
        intent.amountCapturable(),
        intent.amountReceived(),
        "manual",
        intent.currency(),
        intent.customer(),
        intent.paymentMethod(),
        intent.status().name().toLowerCase(Locale.ROOT),
        intent.created().getEpochSecond(),
        false,
        declineCode == null
            ? null
            : new LastPaymentError("card_error", "card_declined", declineCode));
  }
}
