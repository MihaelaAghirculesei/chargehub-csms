package io.github.mihaelaaghirculesei.csms.payment.domain;

/**
 * A card a driver saved with the payment provider, to be charged while the driver is not there.
 *
 * @param customerId the customer at the payment provider
 * @param paymentMethodId the saved card of that customer
 */
public record PaymentMethod(String customerId, String paymentMethodId) {}
