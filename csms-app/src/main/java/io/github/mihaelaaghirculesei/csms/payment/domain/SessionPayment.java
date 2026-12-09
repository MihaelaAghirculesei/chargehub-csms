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
 * @param captured what was taken from the card at the end of the session
 */
public record SessionPayment(
    int transactionId,
    String idTag,
    Status status,
    Money amount,
    @Nullable String paymentId,
    @Nullable String reason,
    @Nullable Money captured,
    Instant updatedAt) {

  public enum Status {
    /** The amount is held on the card, to be captured or released. */
    AUTHORIZED,
    /** The card was declined: nothing is held, and the session is not paid by card. */
    DECLINED,
    /** The tag has no card linked to it. */
    NO_PAYMENT_METHOD,
    /** The bill of the session was taken from the card. */
    CAPTURED
  }

  public SessionPayment {
    if (amount.cents() <= 0) {
      throw new IllegalArgumentException("A payment holds a positive amount, got " + amount);
    }
    if ((status == Status.AUTHORIZED || status == Status.CAPTURED) && paymentId == null) {
      throw new IllegalArgumentException("An authorized or captured payment has a payment id");
    }
    if (status == Status.DECLINED && reason == null) {
      throw new IllegalArgumentException("A declined payment has a reason");
    }
    if ((status == Status.CAPTURED) != (captured != null)) {
      throw new IllegalArgumentException("Only a captured payment has a captured amount");
    }
    if (captured != null
        && (captured.cents() <= 0 || !captured.currency().equals(amount.currency()))) {
      throw new IllegalArgumentException(
          "A capture is positive and in the currency of the hold, got " + captured);
    }
  }

  /** The payment after the provider answered the pre-authorization of the amount. */
  public static SessionPayment preAuthorized(
      int transactionId, String idTag, Money amount, Authorization answer, Instant at) {
    return switch (answer) {
      case Authorization.Authorized authorized ->
          new SessionPayment(
              transactionId,
              idTag,
              Status.AUTHORIZED,
              amount,
              authorized.paymentId(),
              null,
              null,
              at);
      case Authorization.Declined declined ->
          new SessionPayment(
              transactionId,
              idTag,
              Status.DECLINED,
              amount,
              declined.paymentId(),
              declined.reason(),
              null,
              at);
    };
  }

  /** The payment of a tag that has no card to hold the amount on. */
  public static SessionPayment withoutPaymentMethod(
      int transactionId, String idTag, Money amount, Instant at) {
    return new SessionPayment(
        transactionId, idTag, Status.NO_PAYMENT_METHOD, amount, null, null, null, at);
  }

  /**
   * The payment once the bill is taken from the card.
   *
   * @throws IllegalStateException when the payment is not authorized
   * @throws IllegalArgumentException when the bill is not positive or not in the currency of the
   *     hold
   */
  public SessionPayment capture(Money bill, Instant at) {
    if (status != Status.AUTHORIZED) {
      throw new IllegalStateException(
          "Only an authorized payment is captured; transaction " + transactionId + " is " + status);
    }
    return new SessionPayment(
        transactionId, idTag, Status.CAPTURED, amount, paymentId, reason, bill, at);
  }
}
