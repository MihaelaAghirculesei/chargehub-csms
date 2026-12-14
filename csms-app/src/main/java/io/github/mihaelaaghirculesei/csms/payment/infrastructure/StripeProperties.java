package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How to reach Stripe. There is no default key: like the database, every environment says which
 * Stripe it uses: the dev profile uses stripe-mock, the compose stack the payment provider
 * simulator (docs/adr/0027).
 *
 * @param apiBase another server that speaks the Stripe API, such as stripe-mock or the simulator
 * @param webhookSecret signs the webhooks Stripe sends to this system, see docs/adr/0026
 */
@ConfigurationProperties("chargehub.payment.stripe")
record StripeProperties(
    String apiKey, @DefaultValue("https://api.stripe.com") URI apiBase, String webhookSecret) {

  StripeProperties {
    if (apiKey.isBlank()) {
      throw new IllegalArgumentException("chargehub.payment.stripe.api-key is not set");
    }
    if (webhookSecret.isBlank()) {
      throw new IllegalArgumentException("chargehub.payment.stripe.webhook-secret is not set");
    }
  }
}
