package io.github.mihaelaaghirculesei.csms.payment.domain;

/** Where the payment of each session is kept, one per transaction. */
public interface SessionPaymentRepository {

  /**
   * Stores a payment, unless the transaction already has one.
   *
   * @return whether the payment was stored; false when one was already there
   */
  boolean add(SessionPayment payment);

  boolean contains(int transactionId);
}
