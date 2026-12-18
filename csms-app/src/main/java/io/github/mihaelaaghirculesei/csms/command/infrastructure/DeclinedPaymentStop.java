package io.github.mihaelaaghirculesei.csms.command.infrastructure;

import io.github.mihaelaaghirculesei.csms.command.domain.RemoteCommand;
import io.github.mihaelaaghirculesei.csms.payment.PaymentDeclined;
import io.github.mihaelaaghirculesei.csms.session.SessionSnapshot;
import io.github.mihaelaaghirculesei.csms.session.Sessions;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Stops a session whose card was declined: in OCPP 1.6 the charge point starts charging before the
 * payment is known, and a remote stop is the only way to end it.
 */
@Component
class DeclinedPaymentStop {

  /** Who asked for the stop, as the command records it: no operator did. */
  static final String REQUESTED_BY = "system:payment";

  private static final String TRANSACTION_ID = "transactionId";

  private static final Logger log = LoggerFactory.getLogger(DeclinedPaymentStop.class);

  private final Sessions sessions;
  private final RemoteCommands commands;

  DeclinedPaymentStop(Sessions sessions, RemoteCommands commands) {
    this.sessions = sessions;
    this.commands = commands;
  }

  /**
   * Fails when the station is not connected or still answering another call: the event then stays
   * outstanding and is delivered again at the next start, when the session may still be open.
   */
  // Without a transaction: the command must be committed before it is sent, or an answer that came
  // first would find no command to finish.
  @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
  void on(PaymentDeclined declined) {
    int transactionId = declined.transactionId();
    Optional<SessionSnapshot> session = sessions.find(transactionId);
    if (session.isEmpty()) {
      log.atWarn()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log(
              "The card of transaction {} was declined, but no such session exists", transactionId);
      return;
    }
    if (!session.get().open()) {
      log.atInfo()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log("Transaction {} had already stopped when its card was declined", transactionId);
      return;
    }
    RemoteCommand command = commands.remoteStop(session.get(), REQUESTED_BY);
    log.atInfo()
        .addKeyValue(TRANSACTION_ID, transactionId)
        .log(
            "Sent remote stop {} to {}: the card of transaction {} was declined",
            command.id(),
            command.stationId(),
            transactionId);
  }
}
