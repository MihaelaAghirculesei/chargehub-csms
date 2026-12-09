package io.github.mihaelaaghirculesei.csms.payment.domain;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * The payment of one charging session, the state of the saga of docs/adr/0025.
 *
 * @param amount the amount held on the card, or meant to be held when there was none
 * @param paymentId the payment at the provider; null when no card was charged
 * @param reason why the card was declined
 * @param billed the total of the charge detail record, once it is known
 * @param captured what was taken from the card: the bill, up to the amount held
 */
public record SessionPayment(
    int transactionId,
    String idTag,
    Status status,
    Money amount,
    @Nullable String paymentId,
    @Nullable String reason,
    @Nullable Money billed,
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
    CAPTURED,
    /** The hold was given back to the card: nothing was owed, or no bill came in time. */
    RELEASED
  }

  public SessionPayment {
    if (amount.cents() <= 0) {
      throw new IllegalArgumentException("A payment holds a positive amount, got " + amount);
    }
    if (holdsOrHeld(status) && paymentId == null) {
      throw new IllegalArgumentException("A payment that held an amount has a payment id");
    }
    if (status == Status.DECLINED && reason == null) {
      throw new IllegalArgumentException("A declined payment has a reason");
    }
    if ((status == Status.CAPTURED) != (captured != null)) {
      throw new IllegalArgumentException("Only a captured payment has a captured amount");
    }
    if (status == Status.CAPTURED && billed == null) {
      throw new IllegalArgumentException("A captured payment knows its bill");
    }
    if (billed != null && (billed.cents() < 0 || !billed.currency().equals(amount.currency()))) {
      throw new IllegalArgumentException(
          "A bill is not negative and in the currency of the hold, got " + billed);
    }
    if (captured != null
        && (captured.cents() <= 0
            || !captured.currency().equals(amount.currency())
            || captured.cents() > amount.cents())) {
      throw new IllegalArgumentException(
          "A capture is positive, in the currency of the hold and within it, got " + captured);
    }
  }

  private static boolean holdsOrHeld(Status status) {
    return status == Status.AUTHORIZED || status == Status.CAPTURED || status == Status.RELEASED;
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
              null,
              at);
    };
  }

  /** The payment of a tag that has no card to hold the amount on. */
  public static SessionPayment withoutPaymentMethod(
      int transactionId, String idTag, Money amount, Instant at) {
    return new SessionPayment(
        transactionId, idTag, Status.NO_PAYMENT_METHOD, amount, null, null, null, null, at);
  }

  /**
   * The payment once its bill is known. A bill of zero releases the hold, because there is nothing
   * to capture. A bill above the hold captures the hold: a card gives no more than was authorized,
   * and the rest is left {@link #uncovered}.
   *
   * @throws IllegalStateException when the payment is not authorized
   * @throws IllegalArgumentException when the bill is negative or not in the currency of the hold
   */
  public SessionPayment settle(Money bill, Instant at) {
    requireAuthorized();
    if (bill.cents() == 0) {
      return new SessionPayment(
          transactionId, idTag, Status.RELEASED, amount, paymentId, reason, bill, null, at);
    }
    Money captured = bill.cents() > amount.cents() ? amount : bill;
    return new SessionPayment(
        transactionId, idTag, Status.CAPTURED, amount, paymentId, reason, bill, captured, at);
  }

  /**
   * The payment once its hold is given back without a bill.
   *
   * @throws IllegalStateException when the payment is not authorized
   */
  public SessionPayment release(Instant at) {
    requireAuthorized();
    return new SessionPayment(
        transactionId, idTag, Status.RELEASED, amount, paymentId, reason, null, null, at);
  }

  /** The part of the bill the card did not pay, when the bill was above the hold. */
  public Optional<Money> uncovered() {
    if (billed == null || captured == null || billed.cents() == captured.cents()) {
      return Optional.empty();
    }
    return Optional.of(billed.minus(captured));
  }

  private void requireAuthorized() {
    if (status != Status.AUTHORIZED) {
      throw new IllegalStateException(
          "Only an authorized payment is settled or released; transaction "
              + transactionId
              + " is "
              + status);
    }
  }
}
