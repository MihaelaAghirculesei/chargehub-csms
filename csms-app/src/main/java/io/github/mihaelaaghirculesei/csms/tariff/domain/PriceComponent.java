package io.github.mihaelaaghirculesei.csms.tariff.domain;

import java.math.BigDecimal;

/**
 * One price of a tariff element, as in the PriceComponent of OCPI 2.2.1. The step size of OCPI is
 * not supported: every Wh and every moment is billed.
 *
 * @param price per kWh, per hour of charging or per session, without VAT; exact, not rounded to the
 *     cent (docs/adr/0020)
 */
public record PriceComponent(Type type, BigDecimal price) {

  /** What the price is for. */
  public enum Type {
    /** Per kWh delivered. */
    ENERGY,
    /** Per hour of charging, from the start to the stop of the session. */
    TIME,
    /** Once per session. */
    FLAT
  }

  public PriceComponent {
    if (price.signum() < 0) {
      throw new IllegalArgumentException("A price cannot be negative, got " + price);
    }
  }
}
