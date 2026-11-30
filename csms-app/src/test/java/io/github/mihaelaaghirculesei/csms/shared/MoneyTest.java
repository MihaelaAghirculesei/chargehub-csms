package io.github.mihaelaaghirculesei.csms.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MoneyTest {

  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Currency USD = Currency.getInstance("USD");

  @ParameterizedTest(name = "{0} rounds to {1} cents")
  @CsvSource({
    "4.81455, 481",
    "4.815, 482",
    "4.814999999, 481",
    "0.005, 1",
    "0.004, 0",
    "12, 1200",
    "-0.005, -1",
    "-4.815, -482",
    "-4.814, -481"
  })
  void roundsHalfUpAndSymmetricAroundZero(BigDecimal amount, long cents) {
    assertThat(Money.round(amount, EUR)).isEqualTo(new Money(cents, EUR));
  }

  @Test
  void roundsAPriceTimesAQuantityOnce() {
    // 0.39 EUR per kWh for 12.345 kWh is 4.81455 EUR.
    BigDecimal exact = new BigDecimal("0.39").multiply(new BigDecimal("12.345"));

    assertThat(Money.round(exact, EUR)).hasToString("4.81 EUR");
  }

  @Test
  void refusesAnAmountTooLargeForCents() {
    BigDecimal tooLarge = BigDecimal.valueOf(Long.MAX_VALUE);

    assertThatThrownBy(() -> Money.round(tooLarge, EUR)).isInstanceOf(ArithmeticException.class);
  }

  @ParameterizedTest(name = "{0} + {1} = {2}, {0} - {1} = {3}")
  @CsvSource({"481, 19, 500, 462", "0, 0, 0, 0", "100, -250, -150, 350", "-1, -1, -2, 0"})
  void addsAndSubtractsInCents(long left, long right, long sum, long difference) {
    Money a = new Money(left, EUR);
    Money b = new Money(right, EUR);

    assertThat(a.plus(b)).isEqualTo(new Money(sum, EUR));
    assertThat(a.minus(b)).isEqualTo(new Money(difference, EUR));
  }

  @Test
  void failsInsteadOfWrappingAround() {
    Money most = new Money(Long.MAX_VALUE, EUR);
    Money least = new Money(Long.MIN_VALUE, EUR);
    Money cent = new Money(1, EUR);

    assertThatThrownBy(() -> most.plus(cent)).isInstanceOf(ArithmeticException.class);
    assertThatThrownBy(() -> least.minus(cent)).isInstanceOf(ArithmeticException.class);
  }

  @Test
  void neverAddsDifferentCurrencies() {
    Money euros = new Money(100, EUR);
    Money dollars = new Money(100, USD);

    assertThatThrownBy(() -> euros.plus(dollars)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> euros.minus(dollars)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void acceptsOnlyCurrenciesWithCents() {
    Currency yen = Currency.getInstance("JPY");

    assertThatThrownBy(() -> Money.zero(yen)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void showsTheAmountWithTwoDecimals() {
    assertThat(new Money(-5, EUR).amount()).isEqualByComparingTo("-0.05");
    assertThat(new Money(-5, EUR).amount().scale()).isEqualTo(2);
    assertThat(Money.zero(EUR)).hasToString("0.00 EUR");
  }
}
