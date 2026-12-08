package io.github.mihaelaaghirculesei.csms.payment.domain;

import java.util.Locale;

/**
 * Makes a call to the payment provider safe to send again: the provider answers a key it has seen
 * with its first answer instead of doing the work twice (docs/adr/0025).
 */
public record IdempotencyKey(String value) {

  /** The steps of the payment of a session; each one is sent at most once. */
  public enum Step {
    AUTHORIZE,
    CAPTURE,
    CANCEL
  }

  public IdempotencyKey {
    if (value.isBlank()) {
      throw new IllegalArgumentException("An idempotency key cannot be blank");
    }
  }

  /** The same session and step always give the same key, whatever delivers the event again. */
  public static IdempotencyKey of(int transactionId, Step step) {
    return new IdempotencyKey(
        "charging-session-" + transactionId + "-" + step.name().toLowerCase(Locale.ROOT));
  }
}
