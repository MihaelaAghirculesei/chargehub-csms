package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.TestAccessTokens;
import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.payment.domain.Authorization;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Instant;
import java.util.Currency;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

// Tests share one database with the other test classes, so payments here get ids of their own.
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@AutoConfigureRestTestClient
class SessionPaymentApiTest {

  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Money HOLD = new Money(5_000, EUR);
  private static final Instant AT = Instant.parse("2026-12-15T10:00:00Z");

  private RestTestClient client;

  @BeforeEach
  void signInAsViewer(@Autowired RestTestClient anonymous) {
    client =
        anonymous
            .mutate()
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + TestAccessTokens.viewer())
            .build();
  }

  @Autowired private SessionPaymentRepository payments;

  @Test
  void showsACapturedPaymentAndThePartOfTheBillAboveTheHold() {
    SessionPayment authorized =
        SessionPayment.preAuthorized(
            1_960_001, "PAY-API", HOLD, new Authorization.Authorized("pi_api_1"), AT);
    payments.add(authorized);
    payments.replace(authorized, authorized.settle(new Money(6_200, EUR), AT.plusSeconds(3600)));

    client
        .get()
        .uri("/api/v1/sessions/1960001/payment")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.sessionId")
        .isEqualTo(1_960_001)
        .jsonPath("$.status")
        .isEqualTo("CAPTURED")
        .jsonPath("$.holdAmount.amount")
        .isEqualTo(5000)
        .jsonPath("$.holdAmount.currency")
        .isEqualTo("EUR")
        .jsonPath("$.billed.amount")
        .isEqualTo(6200)
        .jsonPath("$.captured.amount")
        .isEqualTo(5000)
        .jsonPath("$.uncovered.amount")
        .isEqualTo(1200)
        .jsonPath("$.declineReason")
        .isEmpty()
        .jsonPath("$.providerPaymentId")
        .isEqualTo("pi_api_1")
        .jsonPath("$.updatedAt")
        .isEqualTo("2026-12-15T11:00:00Z");
  }

  @Test
  void showsWhyACardWasDeclined() {
    payments.add(
        SessionPayment.preAuthorized(
            1_960_002,
            "PAY-API",
            HOLD,
            new Authorization.Declined(null, "insufficient_funds"),
            AT));

    client
        .get()
        .uri("/api/v1/sessions/1960002/payment")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.status")
        .isEqualTo("DECLINED")
        .jsonPath("$.declineReason")
        .isEqualTo("insufficient_funds")
        .jsonPath("$.billed")
        .isEmpty()
        .jsonPath("$.captured")
        .isEmpty()
        .jsonPath("$.uncovered")
        .isEmpty()
        .jsonPath("$.providerPaymentId")
        .isEmpty();
  }

  @Test
  void answersASessionWithoutAPaymentWithAProblem() {
    client
        .get()
        .uri("/api/v1/sessions/-1/payment")
        .exchange()
        .expectStatus()
        .isNotFound()
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.detail")
        .isEqualTo("No payment for charging session -1");
  }

  @Test
  void answersASessionIdThatIsNotANumberWithAProblem() {
    client
        .get()
        .uri("/api/v1/sessions/not-a-number/payment")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON);
  }
}
