package io.github.mihaelaaghirculesei.csms.payment;

/**
 * The card of a session was declined when the central system tried to hold an amount on it: the
 * session charges without anyone paying for it.
 *
 * @param reason the reason the payment provider gave
 */
public record PaymentDeclined(int transactionId, String idTag, String reason) {}
