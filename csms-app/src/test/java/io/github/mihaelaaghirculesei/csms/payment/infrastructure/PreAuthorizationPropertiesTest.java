package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Currency;
import org.junit.jupiter.api.Test;

class PreAuthorizationPropertiesTest {

  private static final Currency EUR = Currency.getInstance("EUR");

  @Test
  void holdsTheAmountInCents() {
    assertThat(properties(new BigDecimal("35.50")).hold()).isEqualTo(new Money(3_550, EUR));
  }

  @Test
  void rejectsAnAmountThatIsNotPositive() {
    assertThatThrownBy(() -> properties(BigDecimal.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void rejectsAFractionOfACent() {
    assertThatThrownBy(() -> properties(new BigDecimal("50.005")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void rejectsAReleaseThatIsNotInTheFuture() {
    BigDecimal amount = new BigDecimal("50.00");

    assertThatThrownBy(() ->
            new PreAuthorizationProperties(amount, EUR, Duration.ZERO, Duration.ofMinutes(15)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static PreAuthorizationProperties properties(BigDecimal amount) {
    return new PreAuthorizationProperties(amount, EUR, Duration.ofDays(2), Duration.ofMinutes(15));
  }
}
