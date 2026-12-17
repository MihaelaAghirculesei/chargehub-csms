package io.github.mihaelaaghirculesei.csms.ocpp.infrastructure;

import java.util.Optional;

/** Where the passwords of the charge points are kept, as hashes only (docs/adr/0032). */
interface ChargePointCredentials {

  /** The hash of the password, prefixed with the id of its algorithm, such as {bcrypt}. */
  Optional<String> passwordHash(String chargePointId);
}
