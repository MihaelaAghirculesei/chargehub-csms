package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPayment;
import io.github.mihaelaaghirculesei.csms.payment.domain.SessionPaymentRepository;
import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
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
          (transaction_id, id_tag, status, currency, amount_cents, payment_id, reason,
           billed_cents, captured_cents, updated_at)
      values (:transactionId, :idTag, :status, :currency, :amountCents, :paymentId, :reason,
              :billedCents, :capturedCents, :updatedAt)
      on conflict (transaction_id) do nothing
      """;

  // The status in the condition makes the move a compare and set: of two deliveries that read the
  // same state, only the first moves the row.
  private static final String REPLACE =
      """
      update session_payment
      set status = :status, payment_id = :paymentId, reason = :reason,
          billed_cents = :billedCents, captured_cents = :capturedCents, updated_at = :updatedAt
      where transaction_id = :transactionId and status = :currentStatus
      """;

  private static final String COLUMNS =
      """
      select transaction_id, id_tag, status, currency, amount_cents, payment_id, reason,
             billed_cents, captured_cents, updated_at
      from session_payment
      """;

  // The oldest first, so a backlog is worked off in the order it built up.
  private static final String AUTHORIZED_BEFORE =
      COLUMNS
          + """
          where status = 'AUTHORIZED' and updated_at < ?
          order by updated_at limit ?
          """;

  private final JdbcClient jdbc;

  JdbcSessionPaymentRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean add(SessionPayment payment) {
    return withValuesOf(payment, jdbc.sql(INSERT)).update() == 1;
  }

  @Override
  public Optional<SessionPayment> find(int transactionId) {
    return jdbc.sql(COLUMNS + "where transaction_id = ?")
        .param(transactionId)
        .query((row, number) -> payment(row))
        .optional();
  }

  @Override
  public Optional<SessionPayment> findByPaymentId(String paymentId) {
    return jdbc.sql(COLUMNS + "where payment_id = ?")
        .param(paymentId)
        .query((row, number) -> payment(row))
        .optional();
  }

  @Override
  public List<SessionPayment> authorizedBefore(Instant cutoff, int limit) {
    return jdbc.sql(AUTHORIZED_BEFORE)
        .params(cutoff.atOffset(ZoneOffset.UTC), limit)
        .query((row, number) -> payment(row))
        .list();
  }

  @Override
  public boolean replace(SessionPayment current, SessionPayment next) {
    if (current.transactionId() != next.transactionId()) {
      throw new IllegalArgumentException("A payment moves within its own transaction");
    }
    return withValuesOf(next, jdbc.sql(REPLACE))
            .param("currentStatus", current.status().name())
            .update()
        == 1;
  }

  private static JdbcClient.StatementSpec withValuesOf(
      SessionPayment payment, JdbcClient.StatementSpec statement) {
    Money billed = payment.billed();
    Money captured = payment.captured();
    return statement
        .param("transactionId", payment.transactionId())
        .param("idTag", payment.idTag())
        .param("status", payment.status().name())
        .param("currency", payment.amount().currency().getCurrencyCode())
        .param("amountCents", payment.amount().cents())
        .param("paymentId", payment.paymentId())
        .param("reason", payment.reason())
        .param("billedCents", billed == null ? null : billed.cents())
        .param("capturedCents", captured == null ? null : captured.cents())
        .param("updatedAt", payment.updatedAt().atOffset(ZoneOffset.UTC));
  }

  private static SessionPayment payment(ResultSet row) throws SQLException {
    Currency currency = Currency.getInstance(row.getString("currency"));
    @Nullable Money billed = money(row, "billed_cents", currency);
    @Nullable Money captured = money(row, "captured_cents", currency);
    return new SessionPayment(
        row.getInt("transaction_id"),
        row.getString("id_tag"),
        SessionPayment.Status.valueOf(row.getString("status")),
        new Money(row.getLong("amount_cents"), currency),
        row.getString("payment_id"),
        row.getString("reason"),
        billed,
        captured,
        row.getObject("updated_at", OffsetDateTime.class).toInstant());
  }

  private static @Nullable Money money(ResultSet row, String column, Currency currency)
      throws SQLException {
    long cents = row.getLong(column);
    return row.wasNull() ? null : new Money(cents, currency);
  }
}
