package io.github.mihaelaaghirculesei.paymentsimulator;

import io.github.mihaelaaghirculesei.paymentsimulator.provider.ProviderEvent;

/**
 * An event in the shape Stripe posts it to a webhook endpoint. Names turn into snake case on the
 * way out, see application.yaml.
 */
record WebhookEventJson(
    String id,
    String object,
    String apiVersion,
    long created,
    Data data,
    boolean livemode,
    int pendingWebhooks,
    String type) {

  // The version of the Stripe SDK the central system uses, so it reads the event as its own.
  static final String API_VERSION = "2026-11-18.endive";

  record Data(PaymentIntentJson object) {}

  static WebhookEventJson of(ProviderEvent event) {
    return new WebhookEventJson(
        event.id(),
        "event",
        API_VERSION,
        event.created().getEpochSecond(),
        new Data(PaymentIntentJson.of(event.intent())),
        false,
        1,
        event.type().wireName());
  }
}
