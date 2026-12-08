package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSessionPaymentRepository implements SessionPaymentRepository {

  // Two deliveries of the same event at the same moment both reach this insert: the key lets one
  // through. Both carry the answer Stripe gave to the same idempotency key, so the row that stays
  // is right either way.
  private static final String INSERT =
      """
      insert into session_payment
          (transaction_id, id_tag, status, currency, amount_cents, payment_id, reason, updated_at)
      values (:transactionId, :idTag, :status, :currency, :amountCents, :paymentId, :reason,
              :updatedAt)
      on conflict (transaction_id) do nothing
      """;

  private final JdbcClient jdbc;

  JdbcSessionPaymentRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean add(SessionPayment payment) {
    return jdbc.sql(INSERT)
            .param("transactionId", payment.transactionId())
            .param("idTag", payment.idTag())
            .param("status", payment.status().name())
            .param("currency", payment.amount().currency().getCurrencyCode())
            .param("amountCents", payment.amount().cents())
            .param("paymentId", payment.paymentId())
            .param("reason", payment.reason())
            .param("updatedAt", payment.updatedAt().atOffset(ZoneOffset.UTC))
            .update()
        == 1;
  }

  @Override
  public boolean contains(int transactionId) {
    return jdbc.sql("select exists (select 1 from session_payment where transaction_id = ?)")
        .param(transactionId)
        .query(Boolean.class)
        .single();
  }
}
