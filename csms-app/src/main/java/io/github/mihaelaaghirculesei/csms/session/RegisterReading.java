package io.github.mihaelaaghirculesei.csms.session;

import java.time.Instant;

/**
 * A reading of the energy register of the whole connector during a session, the register that meter
 * start and meter stop come from.
 *
 * @param sampledAt by the clock of the charge point
 * @param wattHours rounded down to the Wh when the charge point sent a fraction
 */
public record RegisterReading(Instant sampledAt, long wattHours) {}
