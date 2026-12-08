# 0023. Issue one charge detail record per completed session

- Status: Accepted
- Date: 2026-12-07

## Context

When a session stops, the driver has to pay for it. The charge detail record (CDR) is the bill
of one session: what was delivered, at which prices, and the total without and with VAT. Later
phases take the payment from it and send it to roaming partners, so it has to be right once,
and it must not change after it is issued.

The session module publishes `SessionCompleted` when it stores a stop. The tariff module prices
a session (ADR 0021). The billing module is the one that knows about both, so it issues the
record. ADR 0022 makes sure the event reaches it at least once, even across a crash.

Three questions are open: which sessions get a record, how VAT is computed, and what happens
when a session cannot be priced.

## Considered options

For a session that cannot be priced because no tariff was in force at its start:

1. **Issue a record with a price of zero.** Rejected: the session looks paid for and nothing
   shows that a price is missing.
2. **Skip it and log a warning.** Rejected: the log line scrolls away and the session is never
   billed.
3. **Fail the listener, so the event stays outstanding.** Chosen. The publication stays in
   `event_publication`, where it can be counted, and the record is issued at the next start
   once a tariff for that moment exists.

For VAT:

1. **VAT on each cost line, then summed.** Rejected: rounding each line can make the VAT of a
   bill differ by a cent from 19% of its total.
2. **VAT once on the total without VAT.** Chosen.

## Decision

- A record is issued only for a session whose tag was accepted at start. A refused session did
  not charge on our account, so there is nothing to bill.
- The record is issued by a module listener on its own thread, after the stop is committed.
  The charge point gets its answer without waiting for billing, and a failure in billing never
  rolls back a stop.
- The session is priced with the tariff in force for its station at its start (ADR 0021).
- VAT is computed once, on the total without VAT, and rounded half up to the cent (ADR 0020).
  The total with VAT is the total without VAT plus that amount. The rate, 19% in Germany, is
  stored in each record, so a change of rate does not change records already issued.
- The database allows at most one record per transaction id. The record and its lines are
  written in one transaction, with an insert that does nothing when the record already
  exists. An event delivered twice, or two deliveries running at the same moment, leave one
  record (ADR 0022).
- When no tariff is in force, the listener fails and the event stays outstanding, as above.
- The record follows the CDR of OCPI 2.2.1 where we have the data: start and stop time, the tag,
  the station and connector, total energy, total time, the tariff used, and the total cost with
  and without VAT. Instead of OCPI charging periods it stores one cost line per price, which is
  what the tariff module returns; periods can be built from the stored readings if a roaming
  partner needs them.
- A record is never updated. A correction would be a new record that cancels the old one.

## Consequences

- Good: every accepted session gets exactly one record, and the database proves it, not the code.
- Good: VAT always matches 19% of the total, which a driver can check by hand.
- Good: a missing tariff is visible as an outstanding publication, not as a wrong bill.
- Bad: a missing tariff blocks billing for that session until the application restarts with a
  tariff in place; there is no retry while it runs (ADR 0022).
- Bad: the record is not a complete OCPI CDR. Sending it to a roaming partner needs a mapping
  step, with charging periods built from the readings.
