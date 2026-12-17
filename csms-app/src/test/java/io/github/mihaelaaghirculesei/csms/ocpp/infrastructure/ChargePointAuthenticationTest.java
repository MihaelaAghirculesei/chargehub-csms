package io.github.mihaelaaghirculesei.csms.ocpp.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** The WebSocket upgrade of a charge point over real HTTP, with and without its credentials. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class ChargePointAuthenticationTest {

  private static final String STATION = "CP-AUTH-1";
  private static final String PASSWORD = "the-password-of-cp-auth-1";
  private static final HttpClient CLIENT = HttpClient.newHttpClient();

  @LocalServerPort private int port;
  @Autowired private JdbcClient jdbc;
  @Autowired private MeterRegistry meters;

  @BeforeEach
  void storeTheCredentialsOfTheStation() {
    jdbc.sql(
            """
            insert into charge_point_credential (charge_point_id, password_hash) values (?, ?)
            on conflict (charge_point_id) do nothing
            """)
        .params(STATION, "{bcrypt}" + new BCryptPasswordEncoder(4).encode(PASSWORD))
        .update();
  }

  @AfterAll
  static void closeClient() {
    CLIENT.close();
  }

  @Test
  void acceptsAChargePointWithItsOwnPassword() {
    WebSocket webSocket = connect(STATION, basic(STATION, PASSWORD));

    assertThat(webSocket.getSubprotocol()).isEqualTo("ocpp1.6");
    webSocket.abort();
  }

  @Test
  void challengesAChargePointWithoutCredentials() {
    double before = failures("missing_credentials");

    HttpResponse<?> refused = refusal(STATION, null);

    assertThat(refused.statusCode()).isEqualTo(401);
    // RFC 7617 adds the charset the credentials are to be encoded in.
    assertThat(refused.headers().firstValue("WWW-Authenticate"))
        .contains("Basic realm=\"OCPP\", charset=\"UTF-8\"");
    assertThat(failures("missing_credentials")).isEqualTo(before + 1);
  }

  @Test
  void refusesAWrongPassword() {
    double before = failures("bad_credentials");

    assertThat(refusal(STATION, basic(STATION, "not-the-password-at-all")).statusCode())
        .isEqualTo(401);
    assertThat(failures("bad_credentials")).isEqualTo(before + 1);
  }

  @Test
  void refusesTheCredentialsOfAnotherChargePoint() {
    double before = failures("other_charge_point");

    assertThat(refusal("CP-AUTH-2", basic(STATION, PASSWORD)).statusCode()).isEqualTo(403);
    assertThat(failures("other_charge_point")).isEqualTo(before + 1);
  }

  /** Spring Security names an anonymous caller anonymousUser, which is also a valid id. */
  @Test
  void refusesAnAnonymousCallerWhateverTheId() {
    assertThat(refusal("anonymousUser", null).statusCode()).isEqualTo(401);
  }

  /** The id comes from the client, so what an id may not hold never reaches the log as it is. */
  @Test
  void logsAMalformedIdWithItsForeignCharactersReplaced(CapturedOutput output) {
    assertThat(refusal("CP%0AFORGED", null).statusCode()).isIn(400, 401);
    assertThat(refusal("CP%3CFORGED%3E", null).statusCode()).isEqualTo(401);

    assertThat(output.getOut()).contains("CP?3CFORGED?3E").doesNotContain("CP%3CFORGED");
  }

  /** The test credentials know every id, so the store that knows none stands in for them here. */
  @Test
  void refusesAChargePointWithoutCredentialsLikeAWrongPassword() {
    var manager = OcppSecurityConfiguration.authenticationManager(id -> Optional.empty());
    var attempt = UsernamePasswordAuthenticationToken.unauthenticated("CP-UNKNOWN", PASSWORD);

    assertThatThrownBy(() -> manager.authenticate(attempt))
        .isInstanceOf(BadCredentialsException.class);
  }

  private WebSocket connect(String chargePointId, @Nullable String authorization) {
    WebSocket.Builder builder = CLIENT.newWebSocketBuilder().subprotocols("ocpp1.6");
    if (authorization != null) {
      builder.header("Authorization", authorization);
    }
    return builder
        .buildAsync(
            URI.create("ws://localhost:" + port + "/ocpp/" + chargePointId),
            new WebSocket.Listener() {})
        .orTimeout(5, TimeUnit.SECONDS)
        .join();
  }

  /** The response the upgrade was refused with. */
  private HttpResponse<?> refusal(String chargePointId, @Nullable String authorization) {
    try {
      connect(chargePointId, authorization).abort();
    } catch (CompletionException e) {
      if (e.getCause() instanceof WebSocketHandshakeException refused) {
        return refused.getResponse();
      }
      throw e;
    }
    throw new AssertionError("The upgrade of " + chargePointId + " was accepted");
  }

  private double failures(String reason) {
    var counter = meters.find(OcppAuthenticationFailures.METRIC).tag("reason", reason).counter();
    return counter == null ? 0 : counter.count();
  }

  private static String basic(String user, String password) {
    byte[] credentials = (user + ":" + password).getBytes(StandardCharsets.UTF_8);
    return "Basic " + Base64.getEncoder().encodeToString(credentials);
  }
}
