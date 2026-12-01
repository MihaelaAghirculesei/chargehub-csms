package io.github.mihaelaaghirculesei.csms.tariff.domain;

import java.util.List;
import java.util.Optional;

/** Prices that apply together under the same restrictions, as in OCPI 2.2.1. */
public record TariffElement(List<PriceComponent> priceComponents, Restrictions restrictions) {

  public TariffElement {
    priceComponents = List.copyOf(priceComponents);
    if (priceComponents.isEmpty()) {
      throw new IllegalArgumentException("A tariff element needs at least one price");
    }
  }

  Optional<PriceComponent> component(PriceComponent.Type type) {
    return priceComponents.stream().filter(component -> component.type() == type).findFirst();
  }
}
