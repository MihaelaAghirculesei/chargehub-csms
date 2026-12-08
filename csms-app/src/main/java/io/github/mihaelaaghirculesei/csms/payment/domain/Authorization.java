package io.github.mihaelaaghirculesei.csms.payment.domain;

import org.jspecify.annotations.Nullable;

/** The answer to a request to hold an amount on a card. */
public sealed interface Authorization {

  /** The amount is held and can be captured. */
  record Authorized(String paymentId) implements Authorization {}

  /**
   * The amount is not held. An answer, not an error: asking again gives the same answer.
   *
   * @param paymentId null when the provider created no payment
   * @param reason as the provider gives it, such as {@code insufficient_funds}
   */
  record Declined(@Nullable String paymentId, String reason) implements Authorization {}
}
