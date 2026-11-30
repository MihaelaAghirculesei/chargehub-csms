package io.github.mihaelaaghirculesei.csms.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

/**
 * An amount of money in whole cents, with its currency (docs/adr/0020). Prices per unit need more
 * decimals and stay {@link BigDecimal}; an exact amount becomes money only through {@link #round}.
 *
 * @param cents may be negative, for a discount or a refund
 * @param currency one with two decimals, such as the euro
 */
public record Money(long cents, Currency currency) {

  private static final int DECIMALS = 2;

  public Money {
    if (currency.getDefaultFractionDigits() != DECIMALS) {
      throw new IllegalArgumentException(
          "Only currencies with cents are supported, got " + currency);
    }
  }

  public static Money zero(Currency currency) {
    return new Money(0, currency);
  }

  /**
   * Rounds an exact amount to the cent, half up and symmetric around zero: 4.815 becomes 4.82 and
   * -4.815 becomes -4.82.
   *
   * @throws ArithmeticException when the amount does not fit in a {@code long} of cents
   */
  public static Money round(BigDecimal amount, Currency currency) {
    BigDecimal cents = amount.setScale(DECIMALS, RoundingMode.HALF_UP).movePointRight(DECIMALS);
    return new Money(cents.longValueExact(), currency);
  }

  /** The amount in units of the currency, with two decimals. */
  public BigDecimal amount() {
    return BigDecimal.valueOf(cents, DECIMALS);
  }

  /**
   * The sum of both.
   *
   * @throws IllegalArgumentException when the currencies differ
   * @throws ArithmeticException on overflow
   */
  public Money plus(Money other) {
    return new Money(Math.addExact(cents, sameCurrency(other).cents), currency);
  }

  /**
   * The difference, negative when the other is larger.
   *
   * @throws IllegalArgumentException when the currencies differ
   * @throws ArithmeticException on overflow
   */
  public Money minus(Money other) {
    return new Money(Math.subtractExact(cents, sameCurrency(other).cents), currency);
  }

  private Money sameCurrency(Money other) {
    if (!currency.equals(other.currency)) {
      throw new IllegalArgumentException("Cannot add " + other + " to " + this);
    }
    return other;
  }

  @Override
  public String toString() {
    return amount().toPlainString() + " " + currency.getCurrencyCode();
  }
}
