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
        .isEqualTo(new SessionPayment(42, "TAG", Status.AUTHORIZED, HOLD, "pi_1", null, null, AT));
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
    Money bill = new Money(490, HOLD.currency());
    Instant later = AT.plusSeconds(3_600);

    SessionPayment captured = authorized().capture(bill, later);

    assertThat(captured)
        .isEqualTo(new SessionPayment(42, "TAG", Status.CAPTURED, HOLD, "pi_1", null, bill, later));
  }

  @Test
  void capturesOnlyAnAuthorizedPayment() {
    SessionPayment declined =
        SessionPayment.preAuthorized(
            42, "TAG", HOLD, new Authorization.Declined(null, "insufficient_funds"), AT);

    assertThatThrownBy(() -> declined.capture(HOLD, AT)).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void rejectsABillOfZero() {
    Money zero = Money.zero(HOLD.currency());

    assertThatThrownBy(() -> authorized().capture(zero, AT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void rejectsAnAuthorizationWithoutAPaymentId() {
    assertThatThrownBy(
            () -> new SessionPayment(42, "TAG", Status.AUTHORIZED, HOLD, null, null, null, AT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void rejectsAnAmountThatIsNotPositive() {
    Money zero = Money.zero(HOLD.currency());

    assertThatThrownBy(() -> SessionPayment.withoutPaymentMethod(42, "TAG", zero, AT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static SessionPayment authorized() {
    return SessionPayment.preAuthorized(42, "TAG", HOLD, new Authorization.Authorized("pi_1"), AT);
  }
}
