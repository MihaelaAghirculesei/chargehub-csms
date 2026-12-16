package io.github.mihaelaaghirculesei.csms.session;

import java.util.Optional;

/** What other modules may ask about the charging sessions. */
public interface Sessions {

  /** The session with this OCPP transaction id, if one was ever started. */
  Optional<SessionSnapshot> find(int transactionId);
}
