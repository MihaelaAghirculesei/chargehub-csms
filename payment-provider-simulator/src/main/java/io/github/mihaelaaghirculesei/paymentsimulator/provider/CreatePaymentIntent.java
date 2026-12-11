package io.github.mihaelaaghirculesei.paymentsimulator.provider;

/** A payment intent to create and confirm at once, with manual capture. */
public record CreatePaymentIntent(
    long amount, String currency, String customer, String paymentMethod) {}
