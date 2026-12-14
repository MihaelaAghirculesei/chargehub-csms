package io.github.mihaelaaghirculesei.paymentsimulator.provider;

import java.time.Instant;

/**
 * Something that happened to a payment intent, as Stripe reports it in a webhook.
 *
 * @param intent the payment intent as it is right after the change
 */
public record ProviderEvent(String id, Type type, PaymentIntent intent, Instant created) {

  public enum Type {
    PAYMENT_INTENT_SUCCEEDED("payment_intent.succeeded"),
    PAYMENT_INTENT_CANCELED("payment_intent.canceled");

    private final String wireName;

    Type(String wireName) {
      this.wireName = wireName;
    }

    /** The name Stripe gives the event type. */
    public String wireName() {
      return wireName;
    }
  }
}
