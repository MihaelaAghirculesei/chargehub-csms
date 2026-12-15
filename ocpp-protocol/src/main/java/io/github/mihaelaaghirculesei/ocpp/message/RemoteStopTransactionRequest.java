package io.github.mihaelaaghirculesei.ocpp.message;

/** RemoteStopTransaction.req: the central system asks a charge point to stop a transaction. */
public record RemoteStopTransactionRequest(int transactionId) {}
