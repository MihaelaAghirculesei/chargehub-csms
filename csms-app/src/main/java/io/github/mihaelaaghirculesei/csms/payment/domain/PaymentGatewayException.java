package io.github.mihaelaaghirculesei.csms.payment.domain;

/**
 * The payment provider could not be reached or gave an answer that is not a decision about the
 * card. The step may or may not have happened, so it is sent again with the same idempotency key.
 */
public class PaymentGatewayException extends RuntimeException {

  public PaymentGatewayException(String message, Throwable cause) {
    super(message, cause);
  }
}
