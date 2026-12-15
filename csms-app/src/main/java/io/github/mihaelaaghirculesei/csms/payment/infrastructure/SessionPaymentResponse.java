package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.web.MoneyResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** The payment of a charging session, the state of the saga of docs/adr/0025. */
public record SessionPaymentResponse(
    int sessionId,
    SessionPayment.Status status,
    @Schema(description = "Held on the card, or meant to be when no card was charged")
        MoneyResponse holdAmount,
    @Schema(description = "The total of the charge detail record, once it is known")
        @Nullable MoneyResponse billed,
    @Schema(description = "What was taken from the card: the bill, up to the hold")
        @Nullable MoneyResponse captured,
    @Schema(description = "The part of the bill above the hold, which the card did not pay")
        @Nullable MoneyResponse uncovered,
    @Schema(description = "Why the card was declined") @Nullable String declineReason,
    @Schema(description = "The payment at the payment provider, to look it up there")
        @Nullable String providerPaymentId,
    Instant updatedAt) {

  static SessionPaymentResponse of(SessionPayment payment) {
    return new SessionPaymentResponse(
        payment.transactionId(),
        payment.status(),
        MoneyResponse.of(payment.amount()),
        payment.billed() == null ? null : MoneyResponse.of(payment.billed()),
        payment.captured() == null ? null : MoneyResponse.of(payment.captured()),
        payment.uncovered().map(MoneyResponse::of).orElse(null),
        payment.reason(),
        payment.paymentId(),
        payment.updatedAt());
  }
}
