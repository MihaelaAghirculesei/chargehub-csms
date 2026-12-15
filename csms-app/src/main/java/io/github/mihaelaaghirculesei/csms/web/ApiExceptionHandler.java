package io.github.mihaelaaghirculesei.csms.web;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every failed request into a problem detail, see docs/adr/0028. The parent writes the errors
 * Spring knows, such as a missing resource or a parameter of the wrong type, and any {@link
 * org.springframework.web.server.ResponseStatusException} a controller throws.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  static final String FORBIDDEN_DETAIL = "The roles of the access token do not allow this request";

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  // A role checked on a controller method is refused inside Spring MVC, where the security filters
  // no longer see it. Without this the handler below would answer it as a failure of ours.
  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<ProblemDetail> handleAccessDenied() {
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, FORBIDDEN_DETAIL));
  }

  // Without it an unexpected failure would get the error body of Spring Boot instead.
  @ExceptionHandler(Exception.class)
  @Nullable ResponseEntity<Object> handleUnexpected(Exception e, WebRequest request) {
    // The path is left out: the client chose it, so it could forge lines of the log.
    log.atError().setCause(e).log("A request failed");
    HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
    // The cause stays in the log: the client cannot act on it, and it may show internals.
    ProblemDetail body = ProblemDetail.forStatusAndDetail(status, "The request failed on our side");
    return handleExceptionInternal(e, body, new HttpHeaders(), status, request);
  }
}
