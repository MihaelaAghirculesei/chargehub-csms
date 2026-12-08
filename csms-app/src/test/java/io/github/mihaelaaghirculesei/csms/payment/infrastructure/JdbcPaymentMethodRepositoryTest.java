package io.github.mihaelaaghirculesei.csms.payment.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mihaelaaghirculesei.csms.TestcontainersConfiguration;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentMethod;
import io.github.mihaelaaghirculesei.csms.payment.domain.PaymentMethodRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JdbcPaymentMethodRepositoryTest {

  @Autowired private PaymentMethodRepository methods;
  @Autowired private JdbcClient jdbc;

  @Test
  void findsTheCardOfATagInAnyCase() {
    link("PM-TAG-CASE", "cus_case", "pm_case");

    assertThat(methods.findByIdTag("pm-tag-case"))
        .contains(new PaymentMethod("cus_case", "pm_case"));
  }

  @Test
  void findsNothingForATagWithoutACard() {
    assertThat(methods.findByIdTag("PM-TAG-NONE")).isEmpty();
  }

  @Test
  void keepsOneCardPerTag() {
    link("PM-TAG-ONE", "cus_one", "pm_one");

    assertThatThrownBy(() -> link("PM-TAG-ONE", "cus_two", "pm_two"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  private void link(String idTag, String customerId, String paymentMethodId) {
    jdbc.sql("insert into payment_method (id_tag, customer_id, payment_method_id) values (?, ?, ?)")
        .params(idTag, customerId, paymentMethodId)
        .update();
  }
}
