package io.github.mihaelaaghirculesei.csms.billing.domain;

import java.util.Optional;

/** Where charge detail records are kept. Records are only ever added. */
public interface ChargeDetailRecordRepository {

  /**
   * Stores a record with its lines, unless the transaction already has one.
   *
   * @return whether the record was stored; false when one was already there
   */
  boolean add(ChargeDetailRecord record);

  /** The record of a transaction, with its lines in order. */
  Optional<ChargeDetailRecord> find(int transactionId);
}
