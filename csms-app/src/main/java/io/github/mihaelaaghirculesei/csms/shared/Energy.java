package io.github.mihaelaaghirculesei.csms.shared;

import java.math.BigDecimal;

/**
 * Energy delivered, in whole watt-hours, the unit OCPP 1.6 gives meter start and meter stop in.
 *
 * @param wattHours never negative
 */
public record Energy(long wattHours) {

  public static final Energy ZERO = new Energy(0);

  private static final int KILO_DECIMALS = 3;

  public Energy {
    if (wattHours < 0) {
      throw new IllegalArgumentException("Energy cannot be negative, got " + wattHours + " Wh");
    }
  }

  /** The exact amount in kWh, the unit prices are given in. */
  public BigDecimal kilowattHours() {
    return BigDecimal.valueOf(wattHours, KILO_DECIMALS);
  }

  /**
   * The sum of both.
   *
   * @throws ArithmeticException on overflow
   */
  public Energy plus(Energy other) {
    return new Energy(Math.addExact(wattHours, other.wattHours));
  }

  /**
   * The energy left after taking the other away.
   *
   * @throws IllegalArgumentException when the other is larger
   */
  public Energy minus(Energy other) {
    return new Energy(wattHours - other.wattHours);
  }

  @Override
  public String toString() {
    return wattHours + " Wh";
  }
}
