package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The payment of a session, under the session in the API but served by this module: the payment
 * module owns the data, so the session module never reads it.
 */
@RestController
@Tag(name = "Payments", description = "The card payment of each charging session")
// Reading needs the viewer role, which an operator has too (docs/adr/0029).
@PreAuthorize("hasRole('viewer')")
class SessionPaymentController {

  private final SessionPaymentRepository payments;

  SessionPaymentController(SessionPaymentRepository payments) {
    this.payments = payments;
  }

  @GetMapping("/api/v1/sessions/{id}/payment")
  @Operation(operationId = "getSessionPayment", summary = "Get the payment of a charging session")
  @ApiResponse(responseCode = "200")
  @ApiResponse(
      responseCode = "400",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  @ApiResponse(
      responseCode = "404",
      description = "No such session, or no payment for it yet",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
              schema = @Schema(implementation = ProblemDetail.class)))
  SessionPaymentResponse get(@PathVariable int id) {
    return payments
        .find(id)
        .map(SessionPaymentResponse::of)
        .orElseThrow(() ->
            new ResponseStatusException(
                HttpStatus.NOT_FOUND, "No payment for charging session " + id));
  }
}
