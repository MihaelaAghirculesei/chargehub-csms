package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stripe.StripeClient;
import com.stripe.exception.CardException;
import com.stripe.model.PaymentIntent;
import com.sun.net.httpserver.HttpServer;
import io.github.mihaelaaghirculesei.csms.StripeMock;
import io.github.mihaelaaghirculesei.csms.payment.domain.Authorization;
import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey;
import io.github.mihaelaaghirculesei.csms.payment.domain.IdempotencyKey.Step;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentGatewayException;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentMethod;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Currency;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Requests against stripe-mock, which checks them against the Stripe API. It keeps no state, so
 * what it answers says nothing about the state of a payment (docs/adr/0025).
 */
class StripePaymentGatewayTest {

  private static final PaymentMethod CARD = new PaymentMethod("cus_demo", "pm_card_visa");
  private static final Money AMOUNT = new Money(5_000, Currency.getInstance("EUR"));

  private RecordingProxy proxy;
  private StripePaymentGateway gateway;

  @BeforeEach
  void startProxy() throws IOException {
    proxy = new RecordingProxy(StripeMock.baseUrl());
    gateway = new StripePaymentGateway(client(proxy.url()));
  }

  @AfterEach
  void stopProxy() {
    proxy.close();
  }

  @Test
  void authorizesWithTheKeyOfTheStep() {
    Authorization authorization =
        gateway.authorize(CARD, AMOUNT, IdempotencyKey.of(42, Step.AUTHORIZE));

    // stripe-mock never holds an amount, so its answer always reads as declined.
    assertThat(authorization)
        .isInstanceOfSatisfying(
            Authorization.Declined.class,
            declined -> assertThat(declined.paymentId()).startsWith("pi_"));
    assertThat(proxy.calls())
        .containsExactly("POST /v1/payment_intents charging-session-42-authorize");
  }

  @Test
  void capturesWithTheKeyOfTheStep() {
    gateway.capture("pi_42", AMOUNT, IdempotencyKey.of(42, Step.CAPTURE));

    assertThat(proxy.calls())
        .containsExactly("POST /v1/payment_intents/pi_42/capture charging-session-42-capture");
  }

  @Test
  void cancelsWithTheKeyOfTheStep() {
    gateway.cancel("pi_42", IdempotencyKey.of(42, Step.CANCEL));

    assertThat(proxy.calls())
        .containsExactly("POST /v1/payment_intents/pi_42/cancel charging-session-42-cancel");
  }

  @Test
  void failsWhenStripeCannotBeReached() {
    StripePaymentGateway unreachable = new StripePaymentGateway(client("http://127.0.0.1:1"));

    assertThatThrownBy(() -> unreachable.cancel("pi_42", IdempotencyKey.of(42, Step.CANCEL)))
        .isInstanceOf(PaymentGatewayException.class)
        .hasMessageContaining("charging-session-42-cancel");
  }

  @Test
  void readsAnIntentWaitingForItsCaptureAsAuthorized() {
    PaymentIntent intent = new PaymentIntent();
    intent.setId("pi_42");
    intent.setStatus("requires_capture");

    assertThat(StripePaymentGateway.authorization(intent))
        .isEqualTo(new Authorization.Authorized("pi_42"));
  }

  @Test
  void readsAnIntentThatNeedsTheDriverAsDeclined() {
    PaymentIntent intent = new PaymentIntent();
    intent.setId("pi_42");
    intent.setStatus("requires_action");

    assertThat(StripePaymentGateway.authorization(intent))
        .isEqualTo(new Authorization.Declined("pi_42", "requires_action"));
  }

  @Test
  void readsACardErrorAsDeclinedWithItsReason() {
    CardException error =
        new CardException(
            "Your card has insufficient funds.",
            "req_1",
            "card_declined",
            null,
            "insufficient_funds",
            null,
            402,
            null);

    assertThat(StripePaymentGateway.declined(error))
        .isEqualTo(new Authorization.Declined(null, "insufficient_funds"));
  }

  private static StripeClient client(String apiBase) {
    return StripeClient.builder()
        .setApiKey(StripeMock.apiKey())
        .setApiBase(apiBase)
        .setMaxNetworkRetries(0)
        .build();
  }

  /** Forwards requests to stripe-mock and records the idempotency key of each one. */
  private static final class RecordingProxy implements AutoCloseable {

    private static final List<String> FORWARDED_HEADERS =
        List.of("Authorization", "Content-Type", "Stripe-Version", "Idempotency-Key");

    private final HttpServer server;
    private final HttpClient http = HttpClient.newHttpClient();
    private final List<String> calls = new CopyOnWriteArrayList<>();

    RecordingProxy(String target) throws IOException {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext(
          "/",
          exchange -> {
            String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
            calls.add(
                exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " " + key);
            HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create(target + exchange.getRequestURI()))
                    .method(
                        exchange.getRequestMethod(),
                        HttpRequest.BodyPublishers.ofByteArray(
                            exchange.getRequestBody().readAllBytes()));
            for (String header : FORWARDED_HEADERS) {
              String value = exchange.getRequestHeaders().getFirst(header);
              if (value != null) {
                request.header(header, value);
              }
            }
            HttpResponse<byte[]> response;
            try {
              response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
              throw new InterruptedIOException("Interrupted while forwarding to stripe-mock");
            }
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(response.statusCode(), response.body().length);
            try (OutputStream body = exchange.getResponseBody()) {
              body.write(response.body());
            }
          });
      server.start();
    }

    String url() {
      return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
    }

    List<String> calls() {
      return calls;
    }

    @Override
    public void close() {
      server.stop(0);
      http.close();
    }
  }
}
