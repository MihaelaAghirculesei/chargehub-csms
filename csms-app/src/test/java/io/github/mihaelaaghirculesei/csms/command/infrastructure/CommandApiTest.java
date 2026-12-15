package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.mihaelaaghirculesei.csms.TestAccessTokens;
import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.command.domain.CommandStatus;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommand;
import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommandRepository;
import io.github.mihaelaaghirculesei.csms.ocpp.infrastructure.TestChargePoint;
import io.github.mihaelaaghirculesei.ocpp.frame.Call;
import io.github.mihaelaaghirculesei.ocpp.frame.FrameCodec;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

// Each test uses its own station ids: the database is shared with the other test classes.
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@AutoConfigureRestTestClient
class CommandApiTest {

  private static final Duration WAIT = Duration.ofSeconds(5);
  private static final String START = "{\"connectorId\":1,\"idTag\":\"REMOTE-TAG\"}";

  @LocalServerPort private int port;
  @Autowired private RestTestClient client;
  @Autowired private FrameCodec codec;
  @Autowired private RemoteCommandRepository commands;

  @Test
  void startsAChargeAndShowsWhatTheStationAnswered() throws Exception {
    try (TestChargePoint station = booted("CMD-API-1")) {
      var started =
          client
              .post()
              .uri("/api/v1/stations/CMD-API-1/remote-start")
              .header(HttpHeaders.AUTHORIZATION, bearer(operatorOfTheDemoClient()))
              .contentType(MediaType.APPLICATION_JSON)
              .body(START)
              .exchange()
              .expectStatus()
              .isAccepted()
              .expectBody(CommandResponse.class)
              .returnResult();
      CommandResponse command = Objects.requireNonNull(started.getResponseBody());
      URI location = Objects.requireNonNull(started.getResponseHeaders().getLocation());
      assertThat(location.getPath()).isEqualTo("/api/v1/commands/" + command.id());
      assertThat(command.status()).isEqualTo(CommandStatus.PENDING);
      assertThat(command.requestedBy()).isEqualTo("demo-operator");

      Call call = (Call) codec.decode(Objects.requireNonNull(station.nextFrame(WAIT)));
      assertThat(call.action()).isEqualTo("RemoteStartTransaction");
      assertThat(call.payload().path("idTag").stringValue()).isEqualTo("REMOTE-TAG");
      station.send("[3,\"" + call.messageId() + "\",{\"status\":\"Accepted\"}]");

      await().atMost(WAIT).until(() -> read(command.id()).status() == CommandStatus.ACCEPTED);
      assertThat(read(command.id()).answeredAt()).isNotNull();
    }
  }

  @Test
  void refusesAStationThatIsNotConnectedWithAConflict() throws Exception {
    try (TestChargePoint _ = booted("CMD-API-2")) {
      // Booted once, so the station exists, then gone.
    }
    await()
        .atMost(WAIT)
        .untilAsserted(() -> remoteStart("CMD-API-2").expectStatus().isEqualTo(409));
    remoteStart("CMD-API-2")
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.detail")
        .isEqualTo("Charging station CMD-API-2 is not connected");
  }

  @Test
  void refusesAStationItDoesNotKnow() {
    remoteStart("CMD-API-UNKNOWN").expectStatus().isNotFound();
  }

  @Test
  void refusesARequestWithoutAValidTag() {
    client
        .post()
        .uri("/api/v1/stations/CMD-API-3/remote-start")
        .header(HttpHeaders.AUTHORIZATION, bearer(TestAccessTokens.operator()))
        .contentType(MediaType.APPLICATION_JSON)
        .body("{\"idTag\":\"MUCH-LONGER-THAN-TWENTY\"}")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.detail")
        .isEqualTo("idTag must have 1 to 20 characters");
  }

  @Test
  void letsOnlyAnOperatorSendACommand() {
    client
        .post()
        .uri("/api/v1/stations/CMD-API-4/remote-start")
        .header(HttpHeaders.AUTHORIZATION, bearer(TestAccessTokens.viewer()))
        .contentType(MediaType.APPLICATION_JSON)
        .body(START)
        .exchange()
        .expectStatus()
        .isForbidden();
  }

  @Test
  void showsACommandPendingSinceARestartAsTimedOut() {
    RemoteCommand lost =
        RemoteCommand.remoteStart(
            UUID.randomUUID(),
            "CMD-API-5",
            null,
            "TAG-1",
            "demo",
            Instant.now().minus(Duration.ofHours(1)));
    commands.add(lost);

    assertThat(read(lost.id()).status()).isEqualTo(CommandStatus.TIMED_OUT);
  }

  @Test
  void findsNoCommandThatDoesNotExist() {
    client
        .get()
        .uri("/api/v1/commands/" + UUID.randomUUID())
        .header(HttpHeaders.AUTHORIZATION, bearer(TestAccessTokens.viewer()))
        .exchange()
        .expectStatus()
        .isNotFound();
  }

  private TestChargePoint booted(String stationId) throws Exception {
    TestChargePoint station = new TestChargePoint(port, stationId);
    station.send(
        "[2,\"boot\",\"BootNotification\",{\"chargePointVendor\":\"VendorX\","
            + "\"chargePointModel\":\"ModelY\"}]");
    assertThat(station.nextFrame(WAIT)).contains("Accepted");
    return station;
  }

  private RestTestClient.ResponseSpec remoteStart(String stationId) {
    return client
        .post()
        .uri("/api/v1/stations/" + stationId + "/remote-start")
        .header(HttpHeaders.AUTHORIZATION, bearer(TestAccessTokens.operator()))
        .contentType(MediaType.APPLICATION_JSON)
        .body(START)
        .exchange();
  }

  // A viewer reads: the operator role is needed only to send.
  private CommandResponse read(UUID id) {
    return Objects.requireNonNull(
        client
            .get()
            .uri("/api/v1/commands/" + id)
            .header(HttpHeaders.AUTHORIZATION, bearer(TestAccessTokens.viewer()))
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(CommandResponse.class)
            .returnResult()
            .getResponseBody());
  }

  // As Keycloak issues it for a client credentials grant: the client id is in azp.
  private static String operatorOfTheDemoClient() {
    return TestAccessTokens.token(claims ->
        claims.claim("azp", "demo-operator").claim("roles", List.of("operator", "viewer")));
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }
}
