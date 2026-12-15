package io.github.mihaelaaghirculesei.csms;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Who may call the API, see docs/adr/0029. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@AutoConfigureRestTestClient
class ApiSecurityTest {

  @Autowired private RestTestClient client;

  // The controllers of the application; the other mapping holds those of Actuator.
  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping mappings;

  @Test
  void refusesARequestWithoutATokenWithAProblem() {
    client
        .get()
        .uri("/api/v1/stations")
        .exchange()
        .expectStatus()
        .isUnauthorized()
        // Also names where a client finds how to get a token (RFC 9728).
        .expectHeader()
        .value(HttpHeaders.WWW_AUTHENTICATE, value -> assertThat(value).startsWith("Bearer"))
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.status")
        .isEqualTo(401)
        .jsonPath("$.detail")
        .isEqualTo("A valid access token is required");
  }

  @Test
  void tellsAClientWhereItsTokensComeFrom() {
    client
        .get()
        .uri("/.well-known/oauth-protected-resource")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.authorization_servers[0]")
        .isEqualTo(TestAccessTokens.ISSUER);
  }

  static List<Named<String>> tokensThatAreNotValid() {
    Instant longAgo = Instant.now().minusSeconds(3600);
    return List.of(
        Named.of(
            "another realm",
            TestAccessTokens.token(claims -> claims.issuer("http://localhost:8180/realms/other"))),
        Named.of(
            "another application",
            TestAccessTokens.token(claims -> claims.audience("another-application"))),
        Named.of(
            "expired",
            TestAccessTokens.token(claims ->
                claims
                    .issueTime(Date.from(longAgo))
                    .expirationTime(Date.from(longAgo.plusSeconds(300))))),
        Named.of("not a token", "not.a.token"));
  }

  @ParameterizedTest
  @MethodSource("tokensThatAreNotValid")
  void refusesATokenOfAnotherRealmOrApplicationOrThatExpired(String token) {
    client
        .get()
        .uri("/api/v1/stations")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .exchange()
        .expectStatus()
        .isUnauthorized()
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON);
  }

  @Test
  void letsAViewerAndAnOperatorRead() {
    for (String token : List.of(TestAccessTokens.viewer(), TestAccessTokens.operator())) {
      client
          .get()
          .uri("/api/v1/stations")
          .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
          .exchange()
          .expectStatus()
          .isOk();
    }
  }

  /** The role is checked on the controller method, inside Spring MVC and not in the filters. */
  @Test
  void refusesATokenWithoutTheRoleWithAProblem() {
    client
        .get()
        .uri("/api/v1/stations")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestAccessTokens.withRoles())
        .exchange()
        .expectStatus()
        .isForbidden()
        .expectHeader()
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .expectBody()
        .jsonPath("$.status")
        .isEqualTo(403)
        .jsonPath("$.detail")
        .isEqualTo("The roles of the access token do not allow this request");
  }

  @Test
  void leavesTheHealthProbesAndTheApiDocumentationOpen() {
    client.get().uri("/actuator/health/readiness").exchange().expectStatus().isOk();
    client.get().uri("/v3/api-docs").exchange().expectStatus().isOk();
  }

  /** Stripe signs its webhooks instead: a request without a signature is refused, not a token. */
  @Test
  void leavesTheStripeWebhookToItsSignature() {
    client
        .post()
        .uri("/webhooks/stripe")
        .contentType(MediaType.APPLICATION_JSON)
        .header("Stripe-Signature", "t=1,v1=forged")
        .body("{}")
        .exchange()
        .expectStatus()
        .isBadRequest();
  }

  /**
   * Every endpoint of the API states the role it needs. An endpoint that forgot would let any
   * authenticated caller in, so the build fails instead.
   */
  @Test
  void everyEndpointOfTheApiStatesTheRoleItNeeds() {
    Map<RequestMappingInfo, HandlerMethod> handlers = mappings.getHandlerMethods();
    List<String> withoutRole =
        handlers.entrySet().stream()
            .filter(entry ->
                entry.getKey().getPatternValues().stream()
                    .anyMatch(path -> path.startsWith("/api/")))
            .filter(entry -> !statesRole(entry.getValue()))
            .map(entry -> entry.getValue().toString())
            .toList();

    assertThat(handlers).isNotEmpty();
    assertThat(withoutRole).isEmpty();
  }

  private static boolean statesRole(HandlerMethod handler) {
    return AnnotatedElementUtils.hasAnnotation(handler.getMethod(), PreAuthorize.class)
        || AnnotatedElementUtils.hasAnnotation(handler.getBeanType(), PreAuthorize.class);
  }
}
