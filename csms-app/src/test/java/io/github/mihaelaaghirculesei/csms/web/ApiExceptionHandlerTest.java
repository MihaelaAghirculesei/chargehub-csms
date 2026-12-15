package io.github.mihaelaaghirculesei.csms.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

class ApiExceptionHandlerTest {

  @Test
  void answersAnUnexpectedFailureWithAProblemThatHidesTheCause() {
    ResponseEntity<Object> response =
        new ApiExceptionHandler()
            .handleUnexpected(
                new IllegalStateException("password=secret"),
                new ServletWebRequest(new MockHttpServletRequest("GET", "/api/v1/stations")));

    assertThat(response).isNotNull();
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(response.getBody())
        .isInstanceOfSatisfying(
            ProblemDetail.class,
            problem -> {
              assertThat(problem.getStatus()).isEqualTo(500);
              assertThat(problem.getDetail()).doesNotContain("secret");
            });
  }

  @Test
  void answersARoleRefusedInsideSpringMvcWithForbiddenAndNotWithAFailure() {
    ResponseEntity<ProblemDetail> response = new ApiExceptionHandler().handleAccessDenied();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().getStatus()).isEqualTo(403);
  }
}
