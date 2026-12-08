package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How to reach Stripe. There is no default key: like the database, every environment says which
 * Stripe it uses, and the dev profile and the compose stack use stripe-mock.
 *
 * @param apiBase another server that speaks the Stripe API, such as stripe-mock
 */
@ConfigurationProperties("chargehub.payment.stripe")
record StripeProperties(String apiKey, @DefaultValue("https://api.stripe.com") URI apiBase) {

  StripeProperties {
    if (apiKey.isBlank()) {
      throw new IllegalArgumentException("chargehub.payment.stripe.api-key is not set");
    }
  }
}
