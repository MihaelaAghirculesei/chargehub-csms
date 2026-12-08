package io.github.mihaelaaghirculesei.csms.tariff;

import java.util.Optional;

/** Prices charging sessions for the other modules of the central system. */
public interface SessionPricing {

  /**
   * The price of a session without VAT, under the tariff in force for its station when it started.
   * Empty when no tariff was in force then.
   */
  Optional<PricedSession> price(ChargedSession session);
}
