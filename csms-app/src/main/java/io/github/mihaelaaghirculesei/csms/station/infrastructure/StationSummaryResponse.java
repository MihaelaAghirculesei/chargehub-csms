package io.github.mihaelaaghirculesei.csms.station.infrastructure;

import java.time.Instant;

/**
 * A charging station in a list. Also the result of the list query, so a page is read without its
 * connectors.
 */
public record StationSummaryResponse(
    String id, String vendor, String model, boolean online, Instant lastSeenAt) {}
