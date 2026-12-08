package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.math.BigDecimal;
import java.util.Currency;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The amount held on the card when a session starts. It caps what a session can cost without a
 * second authorization, so it is set above the price of a long session.
 *
 * @param amount in units of the currency, such as 50.00; whole cents only
 */
@ConfigurationProperties("chargehub.payment.pre-authorization")
record PreAuthorizationProperties(
    @DefaultValue("50.00") BigDecimal amount, @DefaultValue("EUR") Currency currency) {

  PreAuthorizationProperties {
    if (amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
      throw new IllegalArgumentException(
          "chargehub.payment.pre-authorization.amount must be positive, in whole cents, got "
              + amount);
    }
  }

  Money hold() {
    return Money.round(amount, currency);
  }
}
