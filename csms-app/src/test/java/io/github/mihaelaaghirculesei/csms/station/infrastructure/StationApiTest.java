package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import static io.github.mihaelaaghirculesei.csms.station.domain.ConnectorStatus.AVAILABLE;
import static io.github.mihaelaaghirculesei.csms.station.domain.ConnectorStatus.CHARGING;
import static io.github.mihaelaaghirculesei.csms.station.domain.ConnectorStatus.FAULTED;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.mihaelaaghirculesei.csms.TestAccessTokens;
import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.station.domain.ChargingStation;
import io.github.mihaelaaghirculesei.csms.station.domain.ChargingStationRepository;
import io.github.mihaelaaghirculesei.csms.station.domain.Connector;
import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorError;
import io.github.mihaelaaghirculesei.csms.station.domain.ConnectorErrorCode;
import io.github.mihaelaaghirculesei.csms.station.domain.StationDetails;
import io.github.mihaelaaghirculesei.csms.web.CursorPage;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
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

// Tests share one database with the other test classes, so each one uses its own station ids and
// looks only at those.
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@AutoConfigureRestTestClient
class StationApiTest {

  private static final Instant T0 = Instant.parse("2026-12-14T10:00:00.123456Z");
  private static final Instant T1 = T0.plusSeconds(30);
  private static final StationDetails DETAILS =
      new StationDetails("VendorX", "DualSocketCharger", "SN-7", "2.1.0");

  private RestTestClient client;

  @BeforeEach
  void signInAsViewer(@Autowired RestTestClient anonymous) {
    client =
        anonymous
            .mutate()
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TestAccessTokens.viewer())
            .build();
  }

  @Autowired private ChargingStationRepository stations;

  @Test
  void pagesThroughEveryStationInIdOrderWithoutSkippingOrRepeatingOne() {
    List<String> ours = List.of("API-PAGE-A", "API-PAGE-B", "API-PAGE-C");
    ours.reversed().forEach(id -> stations.save(ChargingStation.register(id, DETAILS, T0)));

    List<String> seen = new ArrayList<>();
    @Nullable String cursor = null;
    do {
      CursorPage<StationSummaryResponse> page = page(cursor);
      assertThat(page.items()).hasSizeLessThanOrEqualTo(2);
      page.items().forEach(station -> seen.add(station.id()));
      cursor = page.nextCursor();
    } while (cursor != null);

    assertThat(seen).doesNotHaveDuplicates();
    assertThat(seen.stream().filter(ours::contains)).containsExactlyElementsOf(ours);
  }

  @Test
  void showsAStationInAListWithoutItsConnectors() {
    ChargingStation station = ChargingStation.register("API-SUMMARY", DETAILS, T0);
    station.report(1, CHARGING, ConnectorError.NONE, T1);
    stations.save(station);

    client
        .get()
        .uri("/api/v1/stations?limit=1&cursor={cursor}", cursorAfter("API-SUMMAR"))
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.items[0].id")
        .isEqualTo("API-SUMMARY")
        .jsonPath("$.items[0].vendor")
        .isEqualTo("VendorX")
        .jsonPath("$.items[0].model")
        .isEqualTo("DualSocketCharger")
        .jsonPath("$.items[0].online")
        .isEqualTo(true)
        .jsonPath("$.items[0].lastSeenAt")
        .isEqualTo("2026-12-14T10:00:00.123456Z")
        .jsonPath("$.items[0].connectors")
        .doesNotExist();
  }

  @Test
  void showsAStationWithEachConnectorInOrderAndWhatIsWrongWithIt() {
    ChargingStation station = ChargingStation.register("API-DETAIL", DETAILS, T0);
    station.report(
        2, FAULTED, new ConnectorError(ConnectorErrorCode.GROUND_FAILURE, "RCD", "E-4"), T1);
    station.report(Connector.WHOLE_STATION, AVAILABLE, ConnectorError.NONE, T0);
    station.report(1, CHARGING, ConnectorError.NONE, T1);
    stations.save(station);

    client
        .get()
        .uri("/api/v1/stations/API-DETAIL")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.id")
        .isEqualTo("API-DETAIL")
        .jsonPath("$.serialNumber")
        .isEqualTo("SN-7")
        .jsonPath("$.firmwareVersion")
        .isEqualTo("2.1.0")
        .jsonPath("$.online")
        .isEqualTo(true)
        .jsonPath("$.lastBootAt")
        .isEqualTo("2026-12-14T10:00:00.123456Z")
        .jsonPath("$.connectors[*].id")
        .isEqualTo(List.of(0, 1, 2))
        .jsonPath("$.connectors[1].status")
        .isEqualTo("CHARGING")
        .jsonPath("$.connectors[1].error")
        .isEmpty()
        .jsonPath("$.connectors[1].reportedAt")
        .isEqualTo("2026-12-14T10:00:30.123456Z")
        .jsonPath("$.connectors[2].status")
        .isEqualTo("FAULTED")
        .jsonPath("$.connectors[2].error.code")
        .isEqualTo("GROUND_FAILURE")
        .jsonPath("$.connectors[2].error.info")
        .isEqualTo("RCD")
        .jsonPath("$.connectors[2].error.vendorErrorCode")
        .isEqualTo("E-4");
  }

  @Test
  void answersAStationItDoesNotKnowWithAProblem() {
    client
        .get()
        .uri("/api/v1/stations/API-UNKNOWN")
        .exchange()
        .expectStatus()
        .isNotFound()
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.status")
        .isEqualTo(404)
        .jsonPath("$.detail")
        .isEqualTo("No charging station API-UNKNOWN");
  }

  @ParameterizedTest
  @ValueSource(strings = {"limit=0", "limit=101", "limit=many", "cursor=not-a-cursor!"})
  void answersABadPageWithAProblem(String query) {
    client
        .get()
        .uri("/api/v1/stations?" + query)
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.status")
        .isEqualTo(400);
  }

  @Test
  void answersAPathTheApiDoesNotHaveWithAProblem() {
    client
        .get()
        .uri("/api/v1/no-such-resource")
        .exchange()
        .expectStatus()
        .isNotFound()
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON);
  }

  private CursorPage<StationSummaryResponse> page(@Nullable String cursor) {
    String uri =
        cursor == null ? "/api/v1/stations?limit=2" : "/api/v1/stations?limit=2&cursor=" + cursor;
    CursorPage<StationSummaryResponse> page =
        client
            .get()
            .uri(uri)
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(new ParameterizedTypeReference<CursorPage<StationSummaryResponse>>() {})
            .returnResult()
            .getResponseBody();
    assertThat(page).isNotNull();
    return page;
  }

  // A cursor is opaque to clients, but this test knows what is inside to start at its own station.
  private static String cursorAfter(String id) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(id.getBytes(StandardCharsets.UTF_8));
  }
}
