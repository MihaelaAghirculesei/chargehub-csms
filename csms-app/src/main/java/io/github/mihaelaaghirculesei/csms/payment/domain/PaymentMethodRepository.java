package io.github.mihaelaaghirculesei.csms.payment.domain;

import java.util.Optional;

/** The card linked to each id tag. */
public interface PaymentMethodRepository {

  /**
   * The card of a tag, in any case: OCPP 1.6 compares id tags without case.
   *
   * @return empty when the tag has no card
   */
  Optional<PaymentMethod> findByIdTag(String idTag);
}
