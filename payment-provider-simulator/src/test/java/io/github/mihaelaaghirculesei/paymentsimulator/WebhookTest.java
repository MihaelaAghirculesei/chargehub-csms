package io.github.mihaelaaghirculesei.paymentsimulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.stripe.Stripe;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.net.Webhook;
import com.sun.net.httpserver.HttpServer;
import io.github.mihaelaaghirculesei.paymentsimulator.provider.CreatePaymentIntent;
import io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentProvider;
import io.github.mihaelaaghirculesei.paymentsimulator.provider.ProviderEvent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/** The webhooks of the simulator, judged by the Stripe SDK as the central system judges them. */
@SpringBootTest
class WebhookTest {

  private static final String SECRET = "whsec_simulator";
  private static final Endpoint ENDPOINT = Endpoint.start();

  @Autowired private PaymentProvider provider;
  @Autowired private JsonMapper json;

  @DynamicPropertySource
  static void webhooks(DynamicPropertyRegistry registry) {
    registry.add("simulator.webhooks.url", ENDPOINT::url);
    registry.add("simulator.webhooks.secret", () -> SECRET);
    registry.add("simulator.webhooks.retry-delays", () -> "50ms,50ms");
  }

  @BeforeEach
  void reset() {
    ENDPOINT.received.clear();
    ENDPOINT.answers.clear();
  }

  @AfterAll
  static void stopEndpoint() {
    ENDPOINT.server.stop(0);
  }

  @Test
  void sendsASignedEventTheStripeSdkAccepts() throws Exception {
    String id = authorize().id();

    provider.capture(id, null, null, "capture");

    Event event = verified(awaitDeliveries(1).getFirst());
    assertThat(event.getType()).isEqualTo("payment_intent.succeeded");
    assertThat(event.getApiVersion()).isEqualTo(Stripe.API_VERSION);
    PaymentIntent intent = (PaymentIntent) event.getDataObjectDeserializer().deserializeUnsafe();
    assertThat(intent.getId()).isEqualTo(id);
    assertThat(intent.getStatus()).isEqualTo("succeeded");
  }

  @Test
  void sendsAnEventAgainWithTheSameIdUntilTheEndpointTakesIt() throws Exception {
    ENDPOINT.answers.addAll(List.of(500, 503));

    provider.cancel(authorize().id(), null, "cancel");

    List<Delivery> deliveries = awaitDeliveries(3);
    for (Delivery delivery : deliveries) {
      assertThat(verified(delivery).getId()).isEqualTo(verified(deliveries.getFirst()).getId());
    }
  }

  @Test
  void stopsAfterTheLastRetry() {
    ENDPOINT.answers.addAll(List.of(500, 500, 500, 500));

    provider.cancel(authorize().id(), null, "cancel");

    awaitDeliveries(3);
    await().during(Duration.ofMillis(300)).until(() -> ENDPOINT.received.size() == 3);
  }

  @Test
  void sendsEachEventTwiceWhenAskedTo() throws Exception {
    WebhookProperties twice =
        new WebhookProperties(URI.create(ENDPOINT.url()), SECRET, true, List.of());
    ProviderEvent event =
        new ProviderEvent(
            "evt_twice",
            ProviderEvent.Type.PAYMENT_INTENT_CANCELED,
            authorize(),
            Clock.systemUTC().instant());

    try (WebhookSender sender = new WebhookSender(twice, json, Clock.systemUTC())) {
      sender.send(event);

      List<Delivery> deliveries = awaitDeliveries(2);
      assertThat(verified(deliveries.get(0)).getId()).isEqualTo("evt_twice");
      assertThat(verified(deliveries.get(1)).getId()).isEqualTo("evt_twice");
    }
  }

  @Test
  void needsASecretToSignWith() {
    assertThatThrownBy(
            () -> new WebhookProperties(URI.create(ENDPOINT.url()), " ", false, List.of()))
        .hasMessageContaining("simulator.webhooks.secret");
  }

  private io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentIntent authorize() {
    return provider.create(
        new CreatePaymentIntent(5_000, "eur", "cus_test", PaymentProvider.CARD_VISA),
        null,
        "create");
  }

  private static List<Delivery> awaitDeliveries(int count) {
    await().atMost(Duration.ofSeconds(5)).until(() -> ENDPOINT.received.size() >= count);
    return List.copyOf(ENDPOINT.received);
  }

  private static Event verified(Delivery delivery) throws SignatureVerificationException {
    return Webhook.constructEvent(delivery.body(), delivery.signature(), SECRET);
  }

  private record Delivery(String body, String signature) {}

  /** Records what it receives and answers with the queued statuses, then with 200. */
  private record Endpoint(HttpServer server, Queue<Delivery> received, Queue<Integer> answers) {

    static Endpoint start() {
      try {
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        Endpoint endpoint =
            new Endpoint(server, new ConcurrentLinkedQueue<>(), new ConcurrentLinkedQueue<>());
        server.createContext(
            "/webhooks/stripe",
            exchange -> {
              String body =
                  new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
              endpoint.received.add(
                  new Delivery(
                      body,
                      Objects.requireNonNull(
                          exchange.getRequestHeaders().getFirst("Stripe-Signature"))));
              Integer status = endpoint.answers.poll();
              exchange.sendResponseHeaders(status == null ? 200 : status, -1);
              exchange.close();
            });
        server.start();
        return endpoint;
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    String url() {
      return "http://localhost:" + server.getAddress().getPort() + "/webhooks/stripe";
    }
  }
}
