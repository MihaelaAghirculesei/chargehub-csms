package io.github.mihaelaaghirculesei.paymentsimulator;

import io.github.mihaelaaghirculesei.paymentsimulator.provider.ProviderEvent;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * Posts events to the webhook endpoint as Stripe does: signed with the shared secret, and sent
 * again with the same event id until the endpoint answers 2xx or the retries run out.
 *
 * <p>Pending retries live in memory only and are lost when the simulator stops: Stripe keeps trying
 * for days, a simulator for a demo does not need to.
 */
final class WebhookSender implements AutoCloseable {

  private static final Duration TIMEOUT = Duration.ofSeconds(5);
  private static final String HMAC = "HmacSHA256";
  private static final Logger log = LoggerFactory.getLogger(WebhookSender.class);

  private final WebhookProperties properties;
  private final JsonMapper json;
  private final Clock clock;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
  // A slow endpoint holds up only its own webhook.
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

  WebhookSender(WebhookProperties properties, JsonMapper json, Clock clock) {
    this.properties = properties;
    this.json = json;
    this.clock = clock;
  }

  void send(ProviderEvent event) {
    URI url = properties.url();
    if (url == null) {
      return;
    }
    String body = json.writeValueAsString(WebhookEventJson.of(event));
    int copies = properties.duplicate() ? 2 : 1;
    for (int copy = 0; copy < copies; copy++) {
      executor.execute(() -> deliver(url, event.id(), body, 0));
    }
  }

  private void deliver(URI url, String eventId, String body, int retry) {
    try {
      if (delivered(url, body)) {
        log.atInfo().log("Webhook {} delivered", eventId);
        return;
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return;
    }
    List<Duration> delays = properties.retryDelays();
    if (retry >= delays.size()) {
      log.atWarn().log("Webhook {} not delivered after {} attempts", eventId, retry + 1);
      return;
    }
    Duration delay = delays.get(retry);
    log.atInfo().log("Webhook {} not delivered, sending it again in {}", eventId, delay);
    CompletableFuture.delayedExecutor(delay.toNanos(), TimeUnit.NANOSECONDS, executor)
        .execute(() -> deliver(url, eventId, body, retry + 1));
  }

  private boolean delivered(URI url, String body) throws InterruptedException {
    // Signed again at each attempt, as Stripe does: an old timestamp would be refused as a replay.
    long timestamp = clock.instant().getEpochSecond();
    HttpRequest request =
        HttpRequest.newBuilder(url)
            .timeout(TIMEOUT)
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Stripe-Signature", "t=" + timestamp + ",v1=" + sign(timestamp + "." + body))
            .POST(BodyPublishers.ofString(body))
            .build();
    try {
      int status = http.send(request, BodyHandlers.discarding()).statusCode();
      return status >= 200 && status < 300;
    } catch (IOException e) {
      log.atInfo().log("Webhook endpoint {} unreachable: {}", url, e.toString());
      return false;
    }
  }

  private String sign(String signedPayload) {
    try {
      Mac mac = Mac.getInstance(HMAC);
      mac.init(
          new SecretKeySpec(
              Objects.requireNonNull(properties.secret()).getBytes(StandardCharsets.UTF_8), HMAC));
      return HexFormat.of().formatHex(mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Every JDK has " + HMAC, e);
    }
  }

  @Override
  public void close() {
    executor.shutdownNow();
    http.close();
  }
}
