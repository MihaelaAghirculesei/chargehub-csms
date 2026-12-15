package io.github.mihaelaaghirculesei.csms.session.infrastructure;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** A charging session in a list. */
public record SessionSummaryResponse(
    int id,
    String stationId,
    int connectorId,
    String idTag,
    SessionState state,
    Instant startedAt,
    @Nullable Instant stoppedAt) {}
