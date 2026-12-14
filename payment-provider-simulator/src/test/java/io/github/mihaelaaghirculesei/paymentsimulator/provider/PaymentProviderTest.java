package io.github.mihaelaaghirculesei.paymentsimulator.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.paymentsimulator.provider.PaymentIntent.Status;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaymentProviderTest {

  private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");

  private final List<ProviderEvent> events = new ArrayList<>();
  private final PaymentProvider provider =
      new PaymentProvider(Clock.fixed(NOW, ZoneOffset.UTC), events::add);

  @Test
  void holdsTheAmountOnACardThatIsAuthorized() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);

    assertThat(intent.status()).isEqualTo(Status.REQUIRES_CAPTURE);
    assertThat(intent.amountCapturable()).isEqualTo(5_000);
    assertThat(intent.id()).startsWith("pi_");
    assertThat(intent.created()).isEqualTo(NOW);
  }

  @Test
  void declinesACardAndKeepsTheIntentForAnotherCard() {
    assertThatThrownBy(() -> create(PaymentProvider.CARD_DECLINED))
        .isInstanceOfSatisfying(
            ProviderError.class,
            error -> {
              assertThat(error.httpStatus()).isEqualTo(402);
              assertThat(error.code()).isEqualTo("card_declined");
              assertThat(error.declineCode()).isEqualTo("generic_decline");
              assertThat(error.paymentIntent())
                  .extracting(PaymentIntent::status)
                  .isEqualTo(Status.REQUIRES_PAYMENT_METHOD);
            });
  }

  @Test
  void declinesACardWithoutFunds() {
    assertThatThrownBy(() -> create(PaymentProvider.CARD_INSUFFICIENT_FUNDS))
        .isInstanceOfSatisfying(
            ProviderError.class,
            error -> assertThat(error.declineCode()).isEqualTo("insufficient_funds"));
  }

  @Test
  void refusesAPaymentMethodItDoesNotKnow() {
    assertThatThrownBy(() -> create("pm_unknown"))
        .isInstanceOfSatisfying(
            ProviderError.class,
            error -> {
              assertThat(error.httpStatus()).isEqualTo(400);
              assertThat(error.code()).isEqualTo("resource_missing");
              assertThat(error.param()).isEqualTo("payment_method");
            });
  }

  @Test
  void capturesPartOfTheHoldAndGivesBackTheRest() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);

    PaymentIntent captured = provider.capture(intent.id(), 490L, null, "capture");

    assertThat(captured.status()).isEqualTo(Status.SUCCEEDED);
    assertThat(captured.amountReceived()).isEqualTo(490);
    assertThat(captured.amountCapturable()).isZero();
  }

  @Test
  void capturesTheWholeHoldWithoutAnAmount() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);

    assertThat(provider.capture(intent.id(), null, null, "capture").amountReceived())
        .isEqualTo(5_000);
  }

  @Test
  void refusesToCaptureMoreThanTheHold() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);

    assertThatThrownBy(() -> provider.capture(intent.id(), 5_001L, null, "capture"))
        .isInstanceOfSatisfying(
            ProviderError.class, error -> assertThat(error.code()).isEqualTo("amount_too_large"));
  }

  @Test
  void refusesToCaptureNothing() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);

    assertThatThrownBy(() -> provider.capture(intent.id(), 0L, null, "capture"))
        .isInstanceOfSatisfying(
            ProviderError.class, error -> assertThat(error.code()).isEqualTo("amount_too_large"));
  }

  @Test
  void refusesToCancelTwice() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);
    provider.cancel(intent.id(), null, "cancel");

    assertThatThrownBy(() -> provider.cancel(intent.id(), null, "cancel"))
        .isInstanceOfSatisfying(ProviderError.class, PaymentProviderTest::isUnexpectedState);
  }

  @Test
  void cancelsAHold() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);

    PaymentIntent canceled = provider.cancel(intent.id(), null, "cancel");

    assertThat(canceled.status()).isEqualTo(Status.CANCELED);
    assertThat(canceled.amountCapturable()).isZero();
  }

  @Test
  void refusesToCaptureACanceledIntentOrToCancelACapturedOne() {
    PaymentIntent canceled = create(PaymentProvider.CARD_VISA);
    provider.cancel(canceled.id(), null, "cancel");
    PaymentIntent captured = create(PaymentProvider.CARD_VISA);
    provider.capture(captured.id(), null, null, "capture");

    assertThatThrownBy(() -> provider.capture(canceled.id(), null, null, "capture"))
        .isInstanceOfSatisfying(ProviderError.class, PaymentProviderTest::isUnexpectedState);
    assertThatThrownBy(() -> provider.cancel(captured.id(), null, "cancel"))
        .isInstanceOfSatisfying(ProviderError.class, PaymentProviderTest::isUnexpectedState);
  }

  @Test
  void answersAnIntentItDoesNotKnowWithNotFound() {
    assertThatThrownBy(() -> provider.cancel("pi_unknown", null, "cancel"))
        .isInstanceOfSatisfying(
            ProviderError.class, error -> assertThat(error.httpStatus()).isEqualTo(404));
  }

  @Test
  void answersAKeySentAgainWithTheFirstAnswer() {
    PaymentIntent first = provider.create(request(PaymentProvider.CARD_VISA), "key-1", "create");

    PaymentIntent again = provider.create(request(PaymentProvider.CARD_VISA), "key-1", "create");

    assertThat(again).isEqualTo(first);
  }

  @Test
  void answersAKeySentAgainWithTheFirstErrorToo() {
    ProviderError first = createFailing("key-3");

    assertThat(createFailing("key-3")).isSameAs(first);
  }

  @Test
  void answersACaptureSentAgainAsTheFirstTimeWithoutCapturingTwice() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);
    PaymentIntent first = provider.capture(intent.id(), 490L, "capture-key", "capture");

    // Without the key, a second capture would fail: the intent is no longer waiting for one.
    assertThat(provider.capture(intent.id(), 490L, "capture-key", "capture")).isEqualTo(first);
  }

  @Test
  void refusesAKeySentAgainWithOtherParameters() {
    provider.create(request(PaymentProvider.CARD_VISA), "key-2", "create amount=5000");

    assertThatThrownBy(
            () -> provider.create(request(PaymentProvider.CARD_VISA), "key-2", "create amount=1"))
        .isInstanceOfSatisfying(
            ProviderError.class, error -> assertThat(error.type()).isEqualTo("idempotency_error"));
  }

  @Test
  void raisesAnEventWithTheCapturedIntent() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);

    PaymentIntent captured = provider.capture(intent.id(), 490L, null, "capture");

    assertThat(events)
        .singleElement()
        .satisfies(event -> {
          assertThat(event.type()).isEqualTo(ProviderEvent.Type.PAYMENT_INTENT_SUCCEEDED);
          assertThat(event.intent()).isEqualTo(captured);
          assertThat(event.id()).startsWith("evt_");
          assertThat(event.created()).isEqualTo(NOW);
        });
  }

  @Test
  void raisesAnEventWithTheCanceledIntent() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);

    PaymentIntent canceled = provider.cancel(intent.id(), null, "cancel");

    assertThat(events)
        .singleElement()
        .satisfies(event -> {
          assertThat(event.type()).isEqualTo(ProviderEvent.Type.PAYMENT_INTENT_CANCELED);
          assertThat(event.intent()).isEqualTo(canceled);
        });
  }

  @Test
  void raisesNoEventForAKeySentAgain() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);
    provider.cancel(intent.id(), "cancel-key", "cancel");

    provider.cancel(intent.id(), "cancel-key", "cancel");

    assertThat(events).hasSize(1);
  }

  @Test
  void raisesNoEventForAHoldOrADeclineOrAMoveThatFails() {
    PaymentIntent intent = create(PaymentProvider.CARD_VISA);
    assertThatThrownBy(() -> create(PaymentProvider.CARD_DECLINED));
    assertThatThrownBy(() -> provider.capture(intent.id(), 9_999L, null, "capture"));

    assertThat(events).isEmpty();
  }

  private PaymentIntent create(String paymentMethod) {
    return provider.create(request(paymentMethod), null, "create");
  }

  private ProviderError createFailing(String key) {
    try {
      provider.create(request("pm_unknown"), key, "create");
    } catch (ProviderError error) {
      return error;
    }
    throw new AssertionError("The payment method is unknown, so the creation fails");
  }

  private static CreatePaymentIntent request(String paymentMethod) {
    return new CreatePaymentIntent(5_000, "eur", "cus_test", paymentMethod);
  }

  private static void isUnexpectedState(ProviderError error) {
    assertThat(error.code()).isEqualTo("payment_intent_unexpected_state");
  }
}
