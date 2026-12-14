package io.github.mihaelaaghirculesei.paymentsimulator;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Where and how the simulator sends its webhooks.
 *
 * @param url where to send them; none, no webhooks
 * @param secret the signing secret the receiver checks, required with a url
 * @param duplicate sends each webhook twice, to show that a repeated event does no harm
 * @param retryDelays the waits before each new attempt of a webhook that got no 2xx answer
 */
@ConfigurationProperties("simulator.webhooks")
record WebhookProperties(
    @Nullable URI url,
    @Nullable String secret,
    boolean duplicate,
    @DefaultValue({"1s", "2s", "4s", "8s", "16s"}) List<Duration> retryDelays) {

  WebhookProperties {
    if (url != null && (secret == null || secret.isBlank())) {
      throw new IllegalArgumentException(
          "simulator.webhooks.secret is required when simulator.webhooks.url is set");
    }
    retryDelays = List.copyOf(retryDelays);
  }
}
