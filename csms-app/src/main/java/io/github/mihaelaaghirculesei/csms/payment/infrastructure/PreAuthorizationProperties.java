package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Currency;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The amount held on the card when a session starts, and how long it may wait for its bill.
 *
 * @param amount in units of the currency, such as 50.00; whole cents only. It caps what a session
 *     can cost without a second authorization, so it is set above the price of a long session.
 * @param releaseAfter a hold with no bill after this long is given back to the card. Longer than
 *     the longest session, and shorter than the 7 days after which a card gives back the hold by
 *     itself.
 * @param releaseCheckInterval how often holds waiting too long are looked for
 */
@ConfigurationProperties("chargehub.payment.pre-authorization")
record PreAuthorizationProperties(
    @DefaultValue("50.00") BigDecimal amount,
    @DefaultValue("EUR") Currency currency,
    @DefaultValue("48h") Duration releaseAfter,
    @DefaultValue("15m") Duration releaseCheckInterval) {

  PreAuthorizationProperties {
    if (amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
      throw new IllegalArgumentException(
          "chargehub.payment.pre-authorization.amount must be positive, in whole cents, got "
              + amount);
    }
    if (!releaseAfter.isPositive() || !releaseCheckInterval.isPositive()) {
      throw new IllegalArgumentException(
          "chargehub.payment.pre-authorization release durations must be positive");
    }
  }

  Money hold() {
    return Money.round(amount, currency);
  }
}
