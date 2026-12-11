package io.github.mihaelaaghirculesei.paymentsimulator;

import io.github.mihaelaaghirculesei.paymentsimulator.provider.ProviderError;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Answers an error the way Stripe does, which is what the Stripe SDK turns into its exceptions. */
@RestControllerAdvice
class ProviderErrorHandler {

  @ExceptionHandler
  ResponseEntity<ErrorJson> handle(ProviderError error) {
    return ResponseEntity.status(error.httpStatus()).body(ErrorJson.of(error));
  }
}
