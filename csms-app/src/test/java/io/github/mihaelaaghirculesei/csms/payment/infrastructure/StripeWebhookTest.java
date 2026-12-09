package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.stripe.net.Webhook;
import io.github.mihaelaaghirculesei.csms.StripeMock;
import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.payment.domain.Authorization;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment.Status;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.test.web.servlet.client.StatusAssertions;

/** Stripe webhooks, signed as Stripe signs them, from the endpoint to the stored payment. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@AutoConfigureRestTestClient
class StripeWebhookTest {

  private static final Money HOLD = new Money(5_000, Currency.getInstance("EUR"));
  // Far from the ids the database gives to sessions of other tests in the shared context.
  private static final AtomicInteger TRANSACTION_IDS = new AtomicInteger(960_000);

  @Autowired private RestTestClient client;
  @Autowired private SessionPaymentRepository payments;
  @Autowired private JdbcClient jdbc;
  @Autowired private Clock clock;

  @Test
  void releasesAHoldThatStripeCanceled() {
    SessionPayment payment = authorized();
    String event = event(StripeWebhooks.CANCELED, payment);

    send(event, signed(event)).isOk();

    assertThat(status(payment)).isEqualTo(Status.RELEASED);
  }

  @Test
  void handlesAnEventSentTwiceOnce() {
    SessionPayment payment = authorized();
    String event = event(StripeWebhooks.CANCELED, payment);
    send(event, signed(event)).isOk();
    Instant releasedAt = updatedAt(payment);

    send(event, signed(event)).isOk();

    assertThat(recorded(payment)).isOne();
    assertThat(updatedAt(payment)).isEqualTo(releasedAt);
  }

  @Test
  void keepsACapturedPaymentWhenACancelArrivesLate() {
    SessionPayment authorized = authorized();
    payments.replace(
        authorized, authorized.settle(new Money(490, HOLD.currency()), clock.instant()));
    String event = event(StripeWebhooks.CANCELED, authorized);

    send(event, signed(event)).isOk();

    assertThat(status(authorized)).isEqualTo(Status.CAPTURED);
  }

  @Test
  void leavesTheCaptureToTheSagaWhenStripeReportsItFirst() {
    SessionPayment payment = authorized();
    String event = event(StripeWebhooks.SUCCEEDED, payment);

    send(event, signed(event)).isOk();

    assertThat(status(payment)).isEqualTo(Status.AUTHORIZED);
    assertThat(recorded(payment)).isOne();
  }

  @Test
  void asksStripeToSendAgainAnEventOfAPaymentNotStoredYet() {
    SessionPayment payment = authorizedLater();
    String event = event(StripeWebhooks.CANCELED, payment);

    send(event, signed(event)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(recorded(payment)).isZero();

    payments.add(payment);
    send(event, signed(event)).isOk();

    assertThat(status(payment)).isEqualTo(Status.RELEASED);
  }

  @Test
  void recordsAndIgnoresAnEventOfAnotherType() {
    SessionPayment payment = authorized();
    String event = event("payment_intent.created", payment);

    send(event, signed(event)).isOk();

    assertThat(status(payment)).isEqualTo(Status.AUTHORIZED);
    assertThat(
            jdbc.sql("select count(*) from stripe_webhook_event where event_id = ?")
                .param(eventId(payment, "payment_intent.created"))
                .query(Integer.class)
                .single())
        .isOne();
  }

  @Test
  void refusesAnEventSignedWithAnotherSecret() throws GeneralSecurityException {
    SessionPayment payment = authorized();
    String event = event(StripeWebhooks.CANCELED, payment);

    send(event, Webhook.Signature.generateSignatureHeader(event, "whsec_other"))
        .isEqualTo(HttpStatus.BAD_REQUEST);

    assertThat(status(payment)).isEqualTo(Status.AUTHORIZED);
    assertThat(recorded(payment)).isZero();
  }

  @Test
  void refusesASignedEventSentAgainLongAfter() throws GeneralSecurityException {
    SessionPayment payment = authorized();
    String event = event(StripeWebhooks.CANCELED, payment);
    long tenMinutesAgo = clock.instant().minus(Duration.ofMinutes(10)).getEpochSecond();

    send(
            event,
            Webhook.Signature.generateSignatureHeader(
                event, StripeMock.webhookSecret(), tenMinutesAgo))
        .isEqualTo(HttpStatus.BAD_REQUEST);

    assertThat(status(payment)).isEqualTo(Status.AUTHORIZED);
  }

  @Test
  void refusesABodyThatIsNotJsonWithABadSignature() {
    send("not json", "t=1,v1=0").isEqualTo(HttpStatus.BAD_REQUEST);
  }

  private SessionPayment authorized() {
    SessionPayment payment = authorizedLater();
    payments.add(payment);
    return payment;
  }

  private SessionPayment authorizedLater() {
    int transactionId = TRANSACTION_IDS.incrementAndGet();
    return SessionPayment.preAuthorized(
        transactionId,
        "TAG",
        HOLD,
        new Authorization.Authorized("pi_webhook_" + transactionId),
        clock.instant());
  }

  private String event(String type, SessionPayment payment) {
    return """
    {"id": "%s", "object": "event", "api_version": "2020-08-27", "created": %d,
     "livemode": false, "type": "%s",
     "data": {"object": {"id": "%s", "object": "payment_intent"}}}
    """
        .formatted(
            eventId(payment, type), clock.instant().getEpochSecond(), type, payment.paymentId());
  }

  private static String eventId(SessionPayment payment, String type) {
    return "evt_" + type + "_" + payment.transactionId();
  }

  private static String signed(String event) {
    try {
      return Webhook.Signature.generateSignatureHeader(event, StripeMock.webhookSecret());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  private StatusAssertions send(String event, String signature) {
    return client
        .post()
        .uri("/webhooks/stripe")
        .contentType(MediaType.APPLICATION_JSON)
        .header("Stripe-Signature", signature)
        .body(event)
        .exchange()
        .expectStatus();
  }

  private Status status(SessionPayment payment) {
    return payments.find(payment.transactionId()).orElseThrow().status();
  }

  private Instant updatedAt(SessionPayment payment) {
    return payments.find(payment.transactionId()).orElseThrow().updatedAt();
  }

  private int recorded(SessionPayment payment) {
    return jdbc.sql("select count(*) from stripe_webhook_event where payment_id = ?")
        .param(payment.paymentId())
        .query(Integer.class)
        .single();
  }
}
