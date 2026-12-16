package io.github.mihaelaaghirculesei.csms.session;

/**
 * A session as other modules may see it, read at one moment.
 *
 * @param open whether the charge point has not reported the stop yet
 */
public record SessionSnapshot(int transactionId, String stationId, int connectorId, boolean open) {}
