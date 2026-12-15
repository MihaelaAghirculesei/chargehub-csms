package io.github.mihaelaaghirculesei.csms.session.domain;

import io.github.mihaelaaghirculesei.csms.shared.Energy;
import java.time.Instant;

/**
 * The energy a session has used so far.
 *
 * @param measuredAt by the clock of the charge point, when the register was read
 */
public record EnergyUsed(Energy energy, Instant measuredAt) {}
