package io.github.mihaelaaghirculesei.ocpp.message;

import org.jspecify.annotations.Nullable;

/**
 * RemoteStartTransaction.req: the central system asks a charge point to start charging for an id
 * tag. The charging profile the request may carry is not modelled and is ignored when read.
 *
 * @param connectorId where to charge; when absent the charge point chooses
 */
public record RemoteStartTransactionRequest(@Nullable Integer connectorId, String idTag) {}
