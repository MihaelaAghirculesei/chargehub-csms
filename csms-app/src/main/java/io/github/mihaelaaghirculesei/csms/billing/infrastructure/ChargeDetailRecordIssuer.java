package io.github.mihaelaaghirculesei.csms.billing.infrastructure;

import io.github.mihaelaaghirculesei.csms.billing.ChargeDetailRecordIssued;
import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecord;
import io.github.mihaelaaghirculesei.csms.billing.domain.ChargeDetailRecordRepository;
import io.github.mihaelaaghirculesei.csms.session.RegisterReading;
import io.github.mihaelaaghirculesei.csms.session.SessionCompleted;
import io.github.mihaelaaghirculesei.csms.tariff.ChargedSession;
import io.github.mihaelaaghirculesei.csms.tariff.PricedSession;
import io.github.mihaelaaghirculesei.csms.tariff.SessionPricing;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Issues the charge detail record of each completed session, see docs/adr/0023. */
@Component
class ChargeDetailRecordIssuer {

  private static final String TRANSACTION_ID = "transactionId";

  private static final Logger log = LoggerFactory.getLogger(ChargeDetailRecordIssuer.class);

  private final Clock clock;
  private final SessionPricing pricing;
  private final ChargeDetailRecordRepository records;
  private final ApplicationEventPublisher events;

  ChargeDetailRecordIssuer(
      Clock clock,
      SessionPricing pricing,
      ChargeDetailRecordRepository records,
      ApplicationEventPublisher events) {
    this.clock = clock;
    this.pricing = pricing;
    this.records = records;
    this.events = events;
  }

  /**
   * Fails when no tariff was in force at the start: the event then stays outstanding and is
   * delivered again at the next start, instead of a session left unbilled or billed at zero.
   */
  @ApplicationModuleListener
  void on(SessionCompleted session) {
    int transactionId = session.transactionId();
    if (!session.authorized()) {
      log.atInfo()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log("No charge detail record for transaction {}: its tag was refused", transactionId);
      return;
    }
    PricedSession price =
        pricing
            .price(toPricing(session))
            .orElseThrow(() ->
                new IllegalStateException(
                    "No tariff in force for "
                        + session.stationId()
                        + " at "
                        + session.startedAt()
                        + ": transaction "
                        + transactionId
                        + " stays unbilled until one is"));
    ChargeDetailRecord record =
        ChargeDetailRecord.issue(session, price, ChargeDetailRecord.GERMAN_VAT, clock.instant());
    if (records.add(record)) {
      // In the transaction of the listener: the record and the publication of its event commit
      // together, so a crash cannot leave a record that nobody is told about.
      events.publishEvent(
          new ChargeDetailRecordIssued(transactionId, record.totalInclVat(), record.issuedAt()));
      log.atInfo()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log(
              "Issued the charge detail record of transaction {}: {}",
              transactionId,
              record.totalInclVat());
    } else {
      log.atInfo()
          .addKeyValue(TRANSACTION_ID, transactionId)
          .log("Transaction {} already has its charge detail record", transactionId);
    }
  }

  private static ChargedSession toPricing(SessionCompleted session) {
    return new ChargedSession(
        session.stationId(),
        session.startedAt(),
        session.meterStart(),
        session.stoppedAt(),
        session.meterStop(),
        session.readings().stream().map(ChargeDetailRecordIssuer::toPricing).toList());
  }

  private static ChargedSession.Reading toPricing(RegisterReading reading) {
    return new ChargedSession.Reading(reading.sampledAt(), reading.wattHours());
  }
}
