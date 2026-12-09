package io.github.mihaelaaghirculesei.csms.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment.Status;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Instant;
import java.util.Currency;
import org.junit.jupiter.api.Test;

class SessionPaymentTest {

  private static final Money HOLD = new Money(5_000, Currency.getInstance("EUR"));
  private static final Instant AT = Instant.parse("2026-12-08T10:00:00Z");

  @Test
  void holdsTheAmountOfAnAuthorizedCard() {
    SessionPayment payment =
        SessionPayment.preAuthorized(42, "TAG", HOLD, new Authorization.Authorized("pi_1"), AT);

    assertThat(payment)
        .isEqualTo(
            new SessionPayment(42, "TAG", Status.AUTHORIZED, HOLD, "pi_1", null, null, null, AT));
  }

  @Test
  void keepsWhyACardWasDeclined() {
    SessionPayment payment =
        SessionPayment.preAuthorized(
            42, "TAG", HOLD, new Authorization.Declined("pi_1", "insufficient_funds"), AT);

    assertThat(payment.status()).isEqualTo(Status.DECLINED);
    assertThat(payment.reason()).isEqualTo("insufficient_funds");
    assertThat(payment.paymentId()).isEqualTo("pi_1");
  }

  @Test
  void recordsATagWithoutACard() {
    SessionPayment payment = SessionPayment.withoutPaymentMethod(42, "TAG", HOLD, AT);

    assertThat(payment.status()).isEqualTo(Status.NO_PAYMENT_METHOD);
    assertThat(payment.paymentId()).isNull();
  }

  @Test
  void capturesTheBillOfAnAuthorizedPayment() {
    Money bill = eur(490);
    Instant later = AT.plusSeconds(3_600);

    SessionPayment settled = authorized().settle(bill, later);

    assertThat(settled)
        .isEqualTo(
            new SessionPayment(42, "TAG", Status.CAPTURED, HOLD, "pi_1", null, bill, bill, later));
    assertThat(settled.uncovered()).isEmpty();
  }

  @Test
  void capturesTheHoldOfABillAboveIt() {
    SessionPayment settled = authorized().settle(eur(6_250), AT);

    assertThat(settled.captured()).isEqualTo(HOLD);
    assertThat(settled.billed()).isEqualTo(eur(6_250));
    assertThat(settled.uncovered()).contains(eur(1_250));
  }

  @Test
  void releasesTheHoldOfABillOfZero() {
    SessionPayment settled = authorized().settle(eur(0), AT);

    assertThat(settled.status()).isEqualTo(Status.RELEASED);
    assertThat(settled.captured()).isNull();
    assertThat(settled.billed()).isEqualTo(eur(0));
  }

  @Test
  void releasesAHoldThatGotNoBill() {
    SessionPayment released = authorized().release(AT);

    assertThat(released.status()).isEqualTo(Status.RELEASED);
    assertThat(released.billed()).isNull();
    assertThat(released.paymentId()).isEqualTo("pi_1");
  }

  @Test
  void settlesOnlyAnAuthorizedPayment() {
    SessionPayment declined =
        SessionPayment.preAuthorized(
            42, "TAG", HOLD, new Authorization.Declined(null, "insufficient_funds"), AT);
    SessionPayment captured = authorized().settle(eur(490), AT);

    assertThatThrownBy(() -> declined.settle(HOLD, AT)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> captured.release(AT)).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void rejectsANegativeBill() {
    SessionPayment payment = authorized();
    Money refund = eur(-100);

    assertThatThrownBy(() -> payment.settle(refund, AT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void rejectsAnAuthorizationWithoutAPaymentId() {
    assertThatThrownBy(() ->
            new SessionPayment(42, "TAG", Status.AUTHORIZED, HOLD, null, null, null, null, AT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void rejectsAnAmountThatIsNotPositive() {
    Money zero = Money.zero(HOLD.currency());

    assertThatThrownBy(() -> SessionPayment.withoutPaymentMethod(42, "TAG", zero, AT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static Money eur(long cents) {
    return new Money(cents, HOLD.currency());
  }

  private static SessionPayment authorized() {
    return SessionPayment.preAuthorized(42, "TAG", HOLD, new Authorization.Authorized("pi_1"), AT);
  }
}
