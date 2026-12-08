package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.math.BigDecimal;
import java.util.Currency;
import org.junit.jupiter.api.Test;

class PreAuthorizationPropertiesTest {

  private static final Currency EUR = Currency.getInstance("EUR");

  @Test
  void holdsTheAmountInCents() {
    assertThat(new PreAuthorizationProperties(new BigDecimal("35.50"), EUR).hold())
        .isEqualTo(new Money(3_550, EUR));
  }

  @Test
  void rejectsAnAmountThatIsNotPositive() {
    assertThatThrownBy(() -> new PreAuthorizationProperties(BigDecimal.ZERO, EUR))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void rejectsAFractionOfACent() {
    assertThatThrownBy(() -> new PreAuthorizationProperties(new BigDecimal("50.005"), EUR))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
