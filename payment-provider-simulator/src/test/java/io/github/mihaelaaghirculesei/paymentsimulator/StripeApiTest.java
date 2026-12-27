package io.github.mihaelaaghirculesei.paymentsimulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stripe.StripeClient;
import com.stripe.exception.AuthenticationException;
import com.stripe.exception.CardException;
import com.stripe.exception.IdempotencyException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCaptureParams;
import com.stripe.param.PaymentIntentCreateParams;
import io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * The simulator through the official Stripe SDK, called as the Stripe adapter of the central system
 * calls Stripe: an answer the SDK cannot read fails here (docs/adr/0027).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class StripeApiTest {

  private static final long HOLD = 5_000;

  @LocalServerPort private int port;

  private StripeClient stripe;

  @BeforeEach
  void connect() {
    stripe = client("sk_test_simulator");
  }

  @Test
  void holdsTheAmountOnACardThatIsAuthorized() throws StripeException {
    PaymentIntent intent = authorize(PaymentProvider.CARD_VISA, "authorize-visa");

    assertThat(intent.getStatus()).isEqualTo("requires_capture");
    assertThat(intent.getAmountCapturable()).isEqualTo(HOLD);
    assertThat(intent.getCurrency()).isEqualTo("eur");
  }

  @Test
  void declinesACardWithTheIntentItLeftBehind() {
    assertThatThrownBy(() -> authorize(PaymentProvider.CARD_DECLINED, "authorize-declined"))
        .isInstanceOfSatisfying(
            CardException.class,
            declined -> {
              assertThat(declined.getDeclineCode()).isEqualTo("generic_decline");
              assertThat(declined.getStripeError().getPaymentIntent().getId()).startsWith("pi_");
            });
  }

  @Test
  void capturesTheBillAndGivesBackTheRest() throws StripeException {
    PaymentIntent intent = authorize(PaymentProvider.CARD_VISA, "authorize-capture");

    PaymentIntent captured = capture(intent.getId(), 490, "capture");

    assertThat(captured.getStatus()).isEqualTo("succeeded");
    assertThat(captured.getAmountReceived()).isEqualTo(490);
  }

  // deploy/check-invariants.sh reads these lines as what the provider holds and took.
  @Test
  @ExtendWith(OutputCaptureExtension.class)
  void logsTheStateOfAnIntentAfterEachAnswer(CapturedOutput output) throws StripeException {
    PaymentIntent intent = authorize(PaymentProvider.CARD_VISA, "authorize-log");
    capture(intent.getId(), 490, "capture-log");

    assertThat(output)
        .contains(
            "Payment intent " + intent.getId() + " is REQUIRES_CAPTURE, held 5000, received 0",
            "Payment intent " + intent.getId() + " is SUCCEEDED, held 0, received 490");
  }

  @Test
  void cancelsAHold() throws StripeException {
    PaymentIntent intent = authorize(PaymentProvider.CARD_VISA, "authorize-cancel");

    PaymentIntent canceled =
        stripe.v1().paymentIntents().cancel(intent.getId(), key("cancel-" + intent.getId()));

    assertThat(canceled.getStatus()).isEqualTo("canceled");
  }

  @Test
  void answersARequestSentAgainWithTheFirstAnswer() throws StripeException {
    PaymentIntent first = authorize(PaymentProvider.CARD_VISA, "authorize-twice");

    PaymentIntent again = authorize(PaymentProvider.CARD_VISA, "authorize-twice");

    assertThat(again.getId()).isEqualTo(first.getId());
  }

  @Test
  void refusesAKeySentAgainWithOtherParameters() throws StripeException {
    authorize(PaymentProvider.CARD_VISA, "authorize-reused");

    assertThatThrownBy(() -> authorize(PaymentProvider.CARD_INSUFFICIENT_FUNDS, "authorize-reused"))
        .isInstanceOf(IdempotencyException.class);
  }

  @Test
  void refusesToCaptureACanceledHold() throws StripeException {
    PaymentIntent intent = authorize(PaymentProvider.CARD_VISA, "authorize-late-capture");
    stripe.v1().paymentIntents().cancel(intent.getId(), key("cancel-late-capture"));

    assertThatThrownBy(() -> capture(intent.getId(), 490, "late-capture"))
        .isInstanceOfSatisfying(
            InvalidRequestException.class,
            refused -> assertThat(refused.getCode()).isEqualTo("payment_intent_unexpected_state"));
  }

  @Test
  void refusesAClientWithoutATestKey() {
    stripe = client("sk_live_not_a_test_key");

    assertThatThrownBy(() -> authorize(PaymentProvider.CARD_VISA, "authorize-live"))
        .isInstanceOf(AuthenticationException.class);
  }

  // The same parameters as the Stripe adapter of the central system.
  private PaymentIntent authorize(String paymentMethod, String idempotencyKey)
      throws StripeException {
    PaymentIntentCreateParams params =
        PaymentIntentCreateParams.builder()
            .setAmount(HOLD)
            .setCurrency("eur")
            .setCustomer("cus_demo0001")
            .setPaymentMethod(paymentMethod)
            .setCaptureMethod(PaymentIntentCreateParams.CaptureMethod.MANUAL)
            .setConfirm(true)
            .setOffSession(true)
            .build();
    return stripe.v1().paymentIntents().create(params, key(idempotencyKey));
  }

  private PaymentIntent capture(String id, long amount, String idempotencyKey)
      throws StripeException {
    PaymentIntentCaptureParams params =
        PaymentIntentCaptureParams.builder().setAmountToCapture(amount).build();
    return stripe.v1().paymentIntents().capture(id, params, key(idempotencyKey));
  }

  private StripeClient client(String apiKey) {
    return StripeClient.builder()
        .setApiKey(apiKey)
        .setApiBase("http://localhost:" + port)
        // Retries would hide an answer the SDK cannot read behind a second request.
        .setMaxNetworkRetries(0)
        .build();
  }

  private static RequestOptions key(String idempotencyKey) {
    return RequestOptions.builder().setIdempotencyKey(idempotencyKey).build();
  }
}
