package io.github.mihaelaaghirculesei.csms.tariff.domain;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.util.List;

/**
 * The price of a session without VAT: its cost lines and their sum.
 *
 * @param total the sum of the rounded lines, so the lines always add up to it
 */
public record SessionPrice(List<CostLine> lines, Money total) {

  public SessionPrice {
    lines = List.copyOf(lines);
  }
}
