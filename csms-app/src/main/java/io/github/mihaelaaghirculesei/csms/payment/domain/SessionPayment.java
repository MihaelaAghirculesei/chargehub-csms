package io.github.mihaelaaghirculesei.csms.payment.domain;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * The payment of one charging session, the state of the saga of docs/adr/0025.
 *
 * @param amount the amount held on the card, or meant to be held when there was none
 * @param paymentId the payment at the provider; null when no card was charged
 * @param reason why the card was declined
 */
public record SessionPayment(
    int transactionId,
    String idTag,
    Status status,
    Money amount,
    @Nullable String paymentId,
    @Nullable String reason,
    Instant updatedAt) {

  public enum Status {
    /** The amount is held on the card, to be captured or released. */
    AUTHORIZED,
    /** The card was declined: nothing is held, and the session is not paid by card. */
    DECLINED,
    /** The tag has no card linked to it. */
    NO_PAYMENT_METHOD
  }

  public SessionPayment {
    if (amount.cents() <= 0) {
      throw new IllegalArgumentException("A payment holds a positive amount, got " + amount);
    }
    if (status == Status.AUTHORIZED && paymentId == null) {
      throw new IllegalArgumentException("An authorized payment has a payment id");
    }
    if (status == Status.DECLINED && reason == null) {
      throw new IllegalArgumentException("A declined payment has a reason");
    }
  }

  /** The payment after the provider answered the pre-authorization of the amount. */
  public static SessionPayment preAuthorized(
      int transactionId, String idTag, Money amount, Authorization answer, Instant at) {
    return switch (answer) {
      case Authorization.Authorized authorized ->
          new SessionPayment(
              transactionId, idTag, Status.AUTHORIZED, amount, authorized.paymentId(), null, at);
      case Authorization.Declined declined ->
          new SessionPayment(
              transactionId,
              idTag,
              Status.DECLINED,
              amount,
              declined.paymentId(),
              declined.reason(),
              at);
    };
  }

  /** The payment of a tag that has no card to hold the amount on. */
  public static SessionPayment withoutPaymentMethod(
      int transactionId, String idTag, Money amount, Instant at) {
    return new SessionPayment(
        transactionId, idTag, Status.NO_PAYMENT_METHOD, amount, null, null, at);
  }
}
