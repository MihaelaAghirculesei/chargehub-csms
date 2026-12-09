package io.github.mihaelaaghirculesei.csms.payment.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Where the payment of each session is kept, one per transaction. */
public interface SessionPaymentRepository {

  /**
   * Stores a payment, unless the transaction already has one.
   *
   * @return whether the payment was stored; false when one was already there
   */
  boolean add(SessionPayment payment);

  Optional<SessionPayment> find(int transactionId);

  /** The payment the provider knows by this id. */
  Optional<SessionPayment> findByPaymentId(String paymentId);

  /**
   * Moves a payment to its next state, only if it is still in the state it was read in.
   *
   * @return whether the payment moved; false when another delivery moved it first
   */
  boolean replace(SessionPayment current, SessionPayment next);

  /** Authorized payments that have not moved since before the cutoff, the oldest first. */
  List<SessionPayment> authorizedBefore(Instant cutoff, int limit);
}
