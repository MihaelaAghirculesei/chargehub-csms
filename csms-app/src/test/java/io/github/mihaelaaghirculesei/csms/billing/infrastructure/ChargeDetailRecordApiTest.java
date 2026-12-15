package io.github.mihaelaaghirculesei.csms.billing.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mihaelaaghirculesei.csms.TestAccessTokens;
import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecord;
import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecordRepository;
import io.github.mihaelaaghirculesei.csms.shared.Energy;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession;
import io.github.mihaelaaghirculesei.csms.web.CursorPage;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Currency;
import java.util.List;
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

// Tests share one database with the other test classes. Records here get ids of their own, far
// above the others, and the list is read from a cursor just above them.
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@AutoConfigureRestTestClient
class ChargeDetailRecordApiTest {

  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Instant STARTED_AT = Instant.parse("2026-12-15T10:00:00Z");

  private RestTestClient client;

  @BeforeEach
  void signInAsViewer(@Autowired RestTestClient anonymous) {
    client =
        anonymous
            .mutate()
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TestAccessTokens.viewer())
            .build();
  }

  @Autowired private ChargeDetailRecordRepository records;

  @Test
  void listsTheRecordsNewestFirst() {
    List.of(1_950_001, 1_950_002, 1_950_003).forEach(id -> records.add(record(id)));

    CursorPage<ChargeDetailRecordSummaryResponse> page =
        client
            .get()
            .uri("/api/v1/charge-detail-records?limit=2&cursor={cursor}", cursorBefore(1_950_004))
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(
                new ParameterizedTypeReference<CursorPage<ChargeDetailRecordSummaryResponse>>() {})
            .returnResult()
            .getResponseBody();

    assertThat(page).isNotNull();
    assertThat(page.items())
        .extracting(ChargeDetailRecordSummaryResponse::id)
        .containsExactly(1_950_003, 1_950_002);
    assertThat(page.items().getFirst().totalInclVat().amount()).isEqualTo(490);
    assertThat(page.nextCursor()).isNotNull();
  }

  @Test
  void showsARecordWithItsLinesAndExactDecimals() {
    records.add(record(1_950_100));

    client
        .get()
        .uri("/api/v1/charge-detail-records/1950100")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.id")
        .isEqualTo(1_950_100)
        .jsonPath("$.stationId")
        .isEqualTo("CP-CDR-API")
        .jsonPath("$.idTag")
        .isEqualTo("CDR-API-TAG")
        .jsonPath("$.energyWh")
        .isEqualTo(8000)
        .jsonPath("$.tariffId")
        .isEqualTo("DAY-NIGHT")
        .jsonPath("$.lines[0].type")
        .isEqualTo("ENERGY")
        .jsonPath("$.lines[0].price")
        .isEqualTo("0.39")
        .jsonPath("$.lines[0].quantity")
        .isEqualTo("8")
        .jsonPath("$.lines[0].amount.amount")
        .isEqualTo(312)
        .jsonPath("$.lines[0].amount.currency")
        .isEqualTo("EUR")
        .jsonPath("$.lines[1].type")
        .isEqualTo("FLAT")
        .jsonPath("$.lines[1].price")
        .isEqualTo("1.00")
        .jsonPath("$.totalExclVat.amount")
        .isEqualTo(412)
        .jsonPath("$.vatRate")
        .isEqualTo("0.19")
        .jsonPath("$.vat.amount")
        .isEqualTo(78)
        .jsonPath("$.totalInclVat.amount")
        .isEqualTo(490)
        .jsonPath("$.issuedAt")
        .isEqualTo("2026-12-15T11:00:01Z");
  }

  @Test
  void answersARecordItDoesNotHaveWithAProblem() {
    client
        .get()
        .uri("/api/v1/charge-detail-records/-1")
        .exchange()
        .expectStatus()
        .isNotFound()
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.detail")
        .isEqualTo("No charge detail record -1");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/v1/charge-detail-records?limit=101",
        // A cursor that decodes, to "not-a-number", but holds no transaction id.
        "/api/v1/charge-detail-records?cursor=bm90LWEtbnVtYmVy",
        "/api/v1/charge-detail-records/not-a-number"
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

  // A cursor is opaque to clients, but this test knows what is inside to start above its records.
  private static String cursorBefore(int transactionId) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(String.valueOf(transactionId).getBytes(StandardCharsets.UTF_8));
  }

  private static ChargeDetailRecord record(int transactionId) {
    return new ChargeDetailRecord(
        transactionId,
        "CP-CDR-API",
        1,
        "CDR-API-TAG",
        STARTED_AT,
        STARTED_AT.plusSeconds(3600),
        new Energy(8_000),
        "DAY-NIGHT",
        List.of(
            new PricedSession.Line(
                PricedSession.Type.ENERGY, new BigDecimal("0.39"), new BigDecimal("8"), euros(312)),
            new PricedSession.Line(
                PricedSession.Type.FLAT, new BigDecimal("1.00"), BigDecimal.ONE, euros(100))),
        euros(412),
        ChargeDetailRecord.GERMAN_VAT,
        euros(78),
        euros(490),
        STARTED_AT.plusSeconds(3601));
  }

  private static Money euros(long cents) {
    return new Money(cents, EUR);
  }
}
