package io.github.mihaelaaghirculesei.csms.session.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.mihaelaaghirculesei.csms.TestAccessTokens;
import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.authorization.Authorization.Status;
import io.github.mihaelaaghirculesei.csms.session.StopReason;
import io.github.mihaelaaghirculesei.csms.session.domain.ClockGap;
import io.github.mihaelaaghirculesei.csms.session.domain.MeterReading;
import io.github.mihaelaaghirculesei.csms.session.domain.MeterReadingRepository;
import io.github.mihaelaaghirculesei.csms.session.domain.Session;
import io.github.mihaelaaghirculesei.csms.session.domain.SessionRepository;
import io.github.mihaelaaghirculesei.csms.session.domain.SessionStart;
import io.github.mihaelaaghirculesei.csms.session.domain.SessionStop;
import io.github.mihaelaaghirculesei.csms.web.CursorPage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

// Tests share one database with the other test classes, so each one filters by a station of its
// own, or reads a session it created.
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@AutoConfigureRestTestClient
class SessionApiTest {

  private static final Instant T0 = Instant.parse("2026-12-15T09:00:00.123456Z");

  private RestTestClient client;

  @BeforeEach
  void signInAsViewer(@Autowired RestTestClient anonymous) {
    client =
        anonymous
            .mutate()
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TestAccessTokens.viewer())
            .build();
  }

  @Autowired private SessionRepository sessions;
  @Autowired private MeterReadingRepository readings;

  @Test
  void pagesThroughTheSessionsOfAStationNewestFirst() {
    int first = open("API-SES-PAGE", "PAGE-1");
    int second = open("API-SES-PAGE", "PAGE-2");
    int third = open("API-SES-PAGE", "PAGE-3");
    open("API-SES-OTHER", "PAGE-4");

    List<Integer> seen = new ArrayList<>();
    List<Integer> pageSizes = new ArrayList<>();
    @Nullable String cursor = null;
    do {
      CursorPage<SessionSummaryResponse> page =
          page("stationId=API-SES-PAGE&limit=2" + (cursor == null ? "" : "&cursor=" + cursor));
      page.items().forEach(session -> seen.add(session.id()));
      pageSizes.add(page.items().size());
      cursor = page.nextCursor();
    } while (cursor != null);

    assertThat(seen).containsExactly(third, second, first);
    assertThat(pageSizes).containsExactly(2, 1);
  }

  @Test
  void filtersTheSessionsByState() {
    int active = open("API-SES-STATE", "STATE-1");
    int completed = stop(open("API-SES-STATE", "STATE-2"));

    assertThat(page("stationId=API-SES-STATE&state=ACTIVE").items())
        .extracting(SessionSummaryResponse::id, SessionSummaryResponse::state)
        .containsExactly(tuple(active, SessionState.ACTIVE));
    assertThat(page("stationId=API-SES-STATE&state=COMPLETED").items())
        .singleElement()
        .satisfies(session -> {
          assertThat(session.id()).isEqualTo(completed);
          assertThat(session.state()).isEqualTo(SessionState.COMPLETED);
          assertThat(session.stoppedAt()).isEqualTo(T0.plusSeconds(3600));
        });
  }

  @Test
  void showsAnActiveSessionWithTheEnergyOfItsLatestReading() {
    int id = open("API-SES-ACTIVE", "ACTIVE-1");
    readings.addAll(id, List.of(energy(600, "1800"), energy(1200, "2500")));

    client
        .get()
        .uri("/api/v1/sessions/{id}", id)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.id")
        .isEqualTo(id)
        .jsonPath("$.stationId")
        .isEqualTo("API-SES-ACTIVE")
        .jsonPath("$.connectorId")
        .isEqualTo(1)
        .jsonPath("$.idTag")
        .isEqualTo("ACTIVE-1")
        .jsonPath("$.tagStatus")
        .isEqualTo("ACCEPTED")
        .jsonPath("$.state")
        .isEqualTo("ACTIVE")
        .jsonPath("$.startedAt")
        .isEqualTo("2026-12-15T09:00:00.123456Z")
        .jsonPath("$.meterStartWh")
        .isEqualTo(1000)
        .jsonPath("$.stop")
        .isEmpty()
        .jsonPath("$.energyUsed.wattHours")
        .isEqualTo(1500)
        .jsonPath("$.energyUsed.measuredAt")
        .isEqualTo("2026-12-15T09:20:00.123456Z")
        .jsonPath("$.clockGapFlagged")
        .isEqualTo(false);
  }

  @Test
  void showsACompletedSessionWithItsStop() {
    int id = stop(open("API-SES-DONE", "DONE-1"));

    client
        .get()
        .uri("/api/v1/sessions/{id}", id)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.state")
        .isEqualTo("COMPLETED")
        .jsonPath("$.stop.stoppedAt")
        .isEqualTo("2026-12-15T10:00:00.123456Z")
        .jsonPath("$.stop.meterStopWh")
        .isEqualTo(9000)
        .jsonPath("$.stop.reason")
        .isEqualTo("LOCAL")
        .jsonPath("$.stop.idTag")
        .isEqualTo("DONE-1")
        .jsonPath("$.energyUsed.wattHours")
        .isEqualTo(8000)
        .jsonPath("$.energyUsed.measuredAt")
        .isEqualTo("2026-12-15T10:00:00.123456Z");
  }

  @Test
  void answersASessionItDoesNotKnowWithAProblem() {
    client
        .get()
        .uri("/api/v1/sessions/-1")
        .exchange()
        .expectStatus()
        .isNotFound()
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.detail")
        .isEqualTo("No charging session -1");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/v1/sessions?limit=0",
        "/api/v1/sessions?state=PAUSED",
        // A cursor that decodes, to "not-a-number", but holds no transaction id.
        "/api/v1/sessions?cursor=bm90LWEtbnVtYmVy",
        "/api/v1/sessions/not-a-number"
      })
  void answersABadRequestWithAProblem(String uri) {
    client
        .get()
        .uri(uri)
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON);
  }

  private CursorPage<SessionSummaryResponse> page(String query) {
    CursorPage<SessionSummaryResponse> page =
        client
            .get()
            .uri("/api/v1/sessions?" + query)
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(new ParameterizedTypeReference<CursorPage<SessionSummaryResponse>>() {})
            .returnResult()
            .getResponseBody();
    assertThat(page).isNotNull();
    return page;
  }

  private int open(String stationId, String idTag) {
    Session session =
        Session.open(
            sessions.nextTransactionId(),
            new SessionStart(stationId, 1, idTag, 1000, T0, T0),
            Status.ACCEPTED,
            false,
            ClockGap.ON_TIME);
    sessions.save(session);
    return session.transactionId();
  }

  private int stop(int transactionId) {
    Session session = sessions.findById(transactionId).orElseThrow();
    Instant stoppedAt = T0.plusSeconds(3600);
    sessions.save(
        session.close(
            new SessionStop(session.start().idTag(), 9000, stoppedAt, StopReason.LOCAL, stoppedAt),
            ClockGap.ON_TIME));
    return transactionId;
  }

  private static MeterReading energy(int seconds, String value) {
    Instant at = T0.plusSeconds(seconds);
    return MeterReading.of(at, at, value, null, null, null, null, null, null);
  }
}
