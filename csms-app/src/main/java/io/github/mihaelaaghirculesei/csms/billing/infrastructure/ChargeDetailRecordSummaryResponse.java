package io.github.mihaelaaghirculesei.csms.billing.infrastructure;

import io.github.mihaelaaghirculesei.csms.web.MoneyResponse;
import java.time.Instant;

/** A charge detail record in a list; its id is the transaction id of its session. */
public record ChargeDetailRecordSummaryResponse(
    int id,
    String stationId,
    int connectorId,
    Instant startedAt,
    Instant stoppedAt,
    long energyWh,
    MoneyResponse totalInclVat,
    Instant issuedAt) {}
