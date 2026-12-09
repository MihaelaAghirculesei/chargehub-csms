package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.net.Webhook;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where Stripe sends its webhooks, see docs/adr/0026. Outside /api, because Stripe proves who it is
 * with a signature, not with the token of a user.
 */
@RestController
class StripeWebhookController {

  private static final Logger log = LoggerFactory.getLogger(StripeWebhookController.class);

  private final Clock clock;
  private final String secret;
  private final StripeWebhooks webhooks;

  StripeWebhookController(Clock clock, StripeProperties properties, StripeWebhooks webhooks) {
    this.clock = clock;
    this.secret = properties.webhookSecret();
    this.webhooks = webhooks;
  }

  // The body stays a string: the signature covers its exact bytes, which a parsed and written
  // again body would not keep.
  @PostMapping(path = "/webhooks/stripe", consumes = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<?> receive(
      @RequestBody String payload, @RequestHeader("Stripe-Signature") String signature) {
    Event event;
    try {
      // The tolerance also refuses a signed request recorded and sent again later.
      event = Webhook.constructEvent(payload, signature, secret, Webhook.DEFAULT_TOLERANCE, clock);
    } catch (SignatureVerificationException e) {
      log.atWarn().log("Refused a Stripe webhook: {}", e.getMessage());
      return problem(HttpStatus.BAD_REQUEST, "The signature of the webhook does not verify");
    }
    return switch (webhooks.receive(event)) {
      case HANDLED, DUPLICATE -> ResponseEntity.ok().build();
      case UNKNOWN_PAYMENT ->
          problem(HttpStatus.SERVICE_UNAVAILABLE, "The payment of the event is not stored yet");
    };
  }

  private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
    return ResponseEntity.of(ProblemDetail.forStatusAndDetail(status, detail)).build();
  }
}
