package io.github.mihaelaaghirculesei.csms.payment.domain;

import io.github.mihaelaaghirculesei.csms.shared.Money;

/**
 * The payment provider. Every call is safe to send again with the same key. Every method throws
 * {@link PaymentGatewayException} when the outcome is not known.
 */
public interface PaymentGateway {

  /** Holds an amount on a saved card, to be captured later. */
  Authorization authorize(PaymentMethod method, Money amount, IdempotencyKey key);

  /** Takes an amount, at most the one held, from an authorized payment. */
  void capture(String paymentId, Money amount, IdempotencyKey key);

  /** Releases the amount held by an authorized payment. */
  void cancel(String paymentId, IdempotencyKey key);
}
