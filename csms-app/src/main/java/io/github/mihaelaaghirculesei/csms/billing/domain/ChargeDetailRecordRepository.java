package io.github.mihaelaaghirculesei.csms.billing.domain;

/** Where charge detail records are kept. Records are only ever added. */
public interface ChargeDetailRecordRepository {

  /**
   * Stores a record with its lines, unless the transaction already has one.
   *
   * @return whether the record was stored; false when one was already there
   */
  boolean add(ChargeDetailRecord record);
}
