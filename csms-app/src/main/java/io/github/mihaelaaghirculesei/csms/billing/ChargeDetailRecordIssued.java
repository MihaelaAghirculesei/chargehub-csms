package io.github.mihaelaaghirculesei.csms.billing;

import io.github.mihaelaaghirculesei.csms.shared.Money;
import java.time.Instant;

/**
 * The charge detail record of a session was issued. Published once per record, in the transaction
 * that stores it.
 *
 * @param totalInclVat what the driver owes for the session
 */
public record ChargeDetailRecordIssued(int transactionId, Money totalInclVat, Instant issuedAt) {}
