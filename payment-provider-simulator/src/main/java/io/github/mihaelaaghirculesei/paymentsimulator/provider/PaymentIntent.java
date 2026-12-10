package io.github.mihaelaaghirculesei.paymentsimulator.provider;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A payment intent with manual capture, as Stripe keeps it. Amounts are in the smallest unit of the
 * currency.
 *
 * @param amountCapturable what is held on the card and can still be captured
 * @param amountReceived what was captured
 * @param declineCode why the card was declined, while the intent waits for another card
 */
public record PaymentIntent(
    String id,
    long amount,
    String currency,
    String customer,
    String paymentMethod,
    Status status,
    long amountCapturable,
    long amountReceived,
    @Nullable String declineCode,
    Instant created) {

  public enum Status {
    REQUIRES_PAYMENT_METHOD,
    REQUIRES_CAPTURE,
    SUCCEEDED,
    CANCELED
  }

  static PaymentIntent authorized(String id, CreatePaymentIntent request, Instant created) {
    return new PaymentIntent(
        id,
        request.amount(),
        request.currency(),
        request.customer(),
        request.paymentMethod(),
        Status.REQUIRES_CAPTURE,
        request.amount(),
        0,
        null,
        created);
  }

  static PaymentIntent declined(
      String id, CreatePaymentIntent request, String declineCode, Instant created) {
    return new PaymentIntent(
        id,
        request.amount(),
        request.currency(),
        request.customer(),
        request.paymentMethod(),
        Status.REQUIRES_PAYMENT_METHOD,
        0,
        0,
        declineCode,
        created);
  }

  /**
   * Takes part or all of the held amount; the rest goes back to the card, as with Stripe.
   *
   * @param amountToCapture null for the whole held amount
   */
  PaymentIntent capture(@Nullable Long amountToCapture) {
    if (status != Status.REQUIRES_CAPTURE) {
      throw ProviderError.unexpectedState(this, "capture");
    }
    long captured = amountToCapture == null ? amountCapturable : amountToCapture;
    if (captured <= 0 || captured > amountCapturable) {
      throw ProviderError.amountToCapture(captured, amountCapturable);
    }
    return new PaymentIntent(
        id,
        amount,
        currency,
        customer,
        paymentMethod,
        Status.SUCCEEDED,
        0,
        captured,
        declineCode,
        created);
  }

  PaymentIntent cancel() {
    if (status == Status.SUCCEEDED || status == Status.CANCELED) {
      throw ProviderError.unexpectedState(this, "cancel");
    }
    return new PaymentIntent(
        id, amount, currency, customer, paymentMethod, Status.CANCELED, 0, 0, declineCode, created);
  }
}
