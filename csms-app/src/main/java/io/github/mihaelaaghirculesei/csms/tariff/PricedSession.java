package io.github.mihaelaaghirculesei.csms.tariff;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.math.BigDecimal;
import java.util.List;

/**
 * The price of a session without VAT.
 *
 * @param tariffId the tariff the session was priced with
 * @param total the sum of the lines
 */
public record PricedSession(String tariffId, List<Line> lines, Money total) {

  public PricedSession {
    lines = List.copyOf(lines);
  }

  /**
   * All the session got at one price.
   *
   * @param price per kWh, per hour or per session, exact
   * @param quantity kWh for energy, hours for time, 1 for a flat fee
   * @param amount the price times the quantity, rounded to the cent once
   */
  public record Line(Type type, BigDecimal price, BigDecimal quantity, Money amount) {}

  /** What a line is paid for, as the dimensions of a charge detail record in OCPI 2.2.1. */
  public enum Type {
    ENERGY,
    TIME,
    FLAT
  }
}
