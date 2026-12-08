package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import com.stripe.StripeClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({StripeProperties.class, PreAuthorizationProperties.class})
class PaymentConfiguration {

  // A client of its own instead of the static Stripe.apiKey, so nothing else in the JVM can change
  // where payments go.
  @Bean
  StripeClient stripeClient(StripeProperties properties) {
    return StripeClient.builder()
        .setApiKey(properties.apiKey())
        .setApiBase(properties.apiBase().toString())
        .build();
  }
}
