package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.mihaelaaghirculesei.csms.TestAccessTokens;
import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.ocpp.infrastructure.TestChargePoint;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** The stream of connector statuses over real HTTP, from a StatusNotification to the client. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "chargehub.station.status-stream.keep-alive=200ms",
      "chargehub.station.status-stream.max-subscribers=2"
    })
@Import(TestcontainersConfiguration.class)
class ConnectorStatusStreamTest {

  private static final Duration WAIT = Duration.ofSeconds(5);
  private static final String STREAM = "/api/v1/connector-status/stream";

  @LocalServerPort private int port;
  @Autowired private ConnectorStatusBroadcaster broadcaster;

  private final HttpClient http = HttpClient.newHttpClient();
  private final List<Subscription> open = new ArrayList<>();

  @AfterEach
  void closeEverySubscription() {
    open.forEach(Subscription::close);
    // A closed client is noticed at the next keep-alive, which frees its place.
    await().atMost(WAIT).until(() -> broadcaster.subscriberCount() == 0);
  }

  @Test
  void sendsTheCurrentStatusFirstThenEachChange() throws Exception {
    Instant now = Instant.now();
    try (TestChargePoint station = booted("CP-STREAM-1")) {
      report(station, 1, "Available", now);

      Subscription subscription = subscribe(TestAccessTokens.viewer());
      assertThat(subscription.status()).isEqualTo(200);
      assertThat(subscription.nextEventOf("CP-STREAM-1"))
          .contains("\"connectorId\":1")
          .contains("\"status\":\"AVAILABLE\"")
          .contains("\"errorCode\":null");

      report(station, 1, "Preparing", now.plusSeconds(1));
      assertThat(subscription.nextEventOf("CP-STREAM-1")).contains("\"status\":\"PREPARING\"");
    }
  }

  @Test
  void keepsAnIdleConnectionOpenWithComments() throws Exception {
    Subscription subscription = subscribe(TestAccessTokens.operator());

    assertThat(subscription.nextLineStartingWith(":")).isEqualTo(":keep-alive");
  }

  @Test
  void refusesASubscriberBeyondTheLimit() throws Exception {
    subscribe(TestAccessTokens.viewer());
    subscribe(TestAccessTokens.viewer());

    Subscription refused = subscribe(TestAccessTokens.viewer());

    assertThat(refused.status()).isEqualTo(503);
    assertThat(refused.contentType()).isEqualTo("application/problem+json");
  }

  @Test
  void refusesARequestWithoutAToken() throws Exception {
    HttpResponse<Void> response =
        http.send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + STREAM)).build(),
            HttpResponse.BodyHandlers.discarding());

    assertThat(response.statusCode()).isEqualTo(401);
  }

  private Subscription subscribe(String token) throws Exception {
    HttpResponse<Stream<String>> response =
        http.send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + STREAM))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "text/event-stream")
                .build(),
            HttpResponse.BodyHandlers.ofLines());
    Subscription subscription = new Subscription(response);
    open.add(subscription);
    return subscription;
  }

  private TestChargePoint booted(String stationId) throws Exception {
    TestChargePoint station = new TestChargePoint(port, stationId);
    station.send(
        "[2,\"boot\",\"BootNotification\","
            + "{\"chargePointVendor\":\"VendorX\",\"chargePointModel\":\"ModelY\"}]");
    assertThat(station.nextFrame(WAIT)).contains("Accepted");
    return station;
  }

  private static void report(TestChargePoint station, int connectorId, String status, Instant at)
      throws Exception {
    station.send(
        "[2,\"status-"
            + at.toEpochMilli()
            + "\",\"StatusNotification\",{\"connectorId\":"
            + connectorId
            + ",\"errorCode\":\"NoError\",\"status\":\""
            + status
            + "\",\"timestamp\":\""
            + at
            + "\"}]");
    assertThat(station.nextFrame(WAIT)).startsWith("[3,");
  }

  /** The lines of one open stream, read on a thread of their own. */
  private static final class Subscription {

    private final HttpResponse<Stream<String>> response;
    private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
    private final Thread reader;

    Subscription(HttpResponse<Stream<String>> response) {
      this.response = response;
      this.reader =
          Thread.ofVirtual()
              .start(() -> {
                try (Stream<String> body = response.body()) {
                  body.forEach(lines::add);
                } catch (RuntimeException e) {
                  // Closed by the test.
                }
              });
    }

    int status() {
      return response.statusCode();
    }

    String contentType() {
      return response.headers().firstValue("Content-Type").orElse("");
    }

    /** The data of the next connector-status event of the station. */
    String nextEventOf(String stationId) throws InterruptedException {
      boolean named = false;
      while (true) {
        String line = nextLine();
        if (line.equals("event:connector-status")) {
          named = true;
        } else if (named && line.startsWith("data:") && line.contains(stationId)) {
          return line;
        } else if (line.isEmpty()) {
          named = false;
        }
      }
    }

    String nextLineStartingWith(String prefix) throws InterruptedException {
      while (true) {
        String line = nextLine();
        if (line.startsWith(prefix)) {
          return line;
        }
      }
    }

    private String nextLine() throws InterruptedException {
      @Nullable String line = lines.poll(WAIT.toMillis(), TimeUnit.MILLISECONDS);
      assertThat(line).as("a line within %s", WAIT).isNotNull();
      return line;
    }

    void close() {
      reader.interrupt();
      response.body().close();
    }
  }
}
