package io.github.mihaelaaghirculesei.csms.ocpp.infrastructure;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcChargePointCredentials implements ChargePointCredentials {

  private final JdbcClient jdbc;

  JdbcChargePointCredentials(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<String> passwordHash(String chargePointId) {
    return jdbc.sql("select password_hash from charge_point_credential where charge_point_id = ?")
        .param(chargePointId)
        .query(String.class)
        .optional();
  }
}
