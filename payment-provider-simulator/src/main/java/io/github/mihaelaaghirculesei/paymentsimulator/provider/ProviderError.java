package io.github.mihaelaaghirculesei.paymentsimulator.provider;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * An error as Stripe reports it: an HTTP status, a type and a code. A declined card is one of them,
 * and carries the payment intent it left behind.
 */
public final class ProviderError extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final int httpStatus;
  private final String type;
  private final @Nullable String code;
  private final @Nullable String declineCode;
  private final @Nullable String param;
  // Not serialized: the error lives only for the answer it becomes.
  private final transient @Nullable PaymentIntent paymentIntent;

  private ProviderError(
      int httpStatus,
      String type,
      @Nullable String code,
      @Nullable String declineCode,
      @Nullable String param,
      String message,
      @Nullable PaymentIntent paymentIntent) {
    super(message);
    this.httpStatus = httpStatus;
    this.type = type;
    this.code = code;
    this.declineCode = declineCode;
    this.param = param;
    this.paymentIntent = paymentIntent;
  }

  static ProviderError declined(PaymentIntent intent, String declineCode, String message) {
    return new ProviderError(
        402, "card_error", "card_declined", declineCode, null, message, intent);
  }

  static ProviderError noSuchPaymentMethod(String paymentMethod) {
    return new ProviderError(
        400,
        "invalid_request_error",
        "resource_missing",
        null,
        "payment_method",
        "No such PaymentMethod: '" + paymentMethod + "'",
        null);
  }

  static ProviderError noSuchPaymentIntent(String id) {
    return new ProviderError(
        404,
        "invalid_request_error",
        "resource_missing",
        null,
        "intent",
        "No such payment_intent: '" + id + "'",
        null);
  }

  static ProviderError unexpectedState(PaymentIntent intent, String action) {
    return new ProviderError(
        400,
        "invalid_request_error",
        "payment_intent_unexpected_state",
        null,
        null,
        "You cannot "
            + action
            + " this PaymentIntent because it has a status of "
            + intent.status().name().toLowerCase(Locale.ROOT)
            + ".",
        intent);
  }

  static ProviderError amountToCapture(long requested, long capturable) {
    return new ProviderError(
        400,
        "invalid_request_error",
        "amount_too_large",
        null,
        "amount_to_capture",
        "The amount to capture " + requested + " is not between 1 and " + capturable + ".",
        null);
  }

  static ProviderError idempotencyKeyReused(String key) {
    return new ProviderError(
        400,
        "idempotency_error",
        null,
        null,
        null,
        "Keys for idempotent requests can only be used with the same parameters they were first"
            + " used with: "
            + key,
        null);
  }

  /** A request the simulator does not support, such as a payment intent captured automatically. */
  public static ProviderError invalidRequest(String param, String message) {
    return new ProviderError(
        400, "invalid_request_error", "parameter_invalid", null, param, message, null);
  }

  public static ProviderError invalidApiKey() {
    return new ProviderError(
        401, "invalid_request_error", null, null, null, "Invalid API Key provided", null);
  }

  public int httpStatus() {
    return httpStatus;
  }

  public String type() {
    return type;
  }

  public @Nullable String code() {
    return code;
  }

  public @Nullable String declineCode() {
    return declineCode;
  }

  public @Nullable String param() {
    return param;
  }

  public @Nullable PaymentIntent paymentIntent() {
    return paymentIntent;
  }
}
