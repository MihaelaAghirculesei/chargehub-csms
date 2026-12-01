package io.github.mihaelaaghirculesei.csms.tariff.domain;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.math.BigDecimal;

/**
 * One line of the price of a session: all it got at one price.
 *
 * @param quantity kWh for energy, hours for time, 1 for a flat fee
 * @param amount the price times the quantity, rounded to the cent once
 */
public record CostLine(
    PriceComponent.Type type, BigDecimal price, BigDecimal quantity, Money amount) {}
