package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentMethod;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentMethodRepository;
import java.util.Locale;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcPaymentMethodRepository implements PaymentMethodRepository {

  private final JdbcClient jdbc;

  JdbcPaymentMethodRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<PaymentMethod> findByIdTag(String idTag) {
    return jdbc.sql("select customer_id, payment_method_id from payment_method where id_tag = ?")
        .param(idTag.toUpperCase(Locale.ROOT))
        .query((row, number) ->
            new PaymentMethod(row.getString("customer_id"), row.getString("payment_method_id")))
        .optional();
  }
}
