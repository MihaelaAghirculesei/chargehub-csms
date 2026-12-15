package io.github.mihaelaaghirculesei.csms.web;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An amount of money as the API shows it, see docs/adr/0028: whole minor units, so no client has to
 * round a decimal.
 */
@Schema(name = "Money")
public record MoneyResponse(
    @Schema(description = "In the minor unit of the currency, such as cents", example = "1234")
        long amount,
    @Schema(description = "ISO 4217 code", example = "EUR") String currency) {

  public static MoneyResponse of(Money money) {
    return new MoneyResponse(money.cents(), money.currency().getCurrencyCode());
  }
}
