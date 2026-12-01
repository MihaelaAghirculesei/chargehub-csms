# 0021. Price sessions with a time-of-use tariff modelled on OCPI 2.2.1

- Status: Accepted
- Date: 2026-12-01

## Context

A session is billed by the energy it delivered, by the time it took and by a fixed fee, and
each of these prices can depend on the time of day and the day of the week. Night energy is
often cheaper, and some operators charge per minute to keep cars from blocking a charger.

Three things make this harder than it looks:

- A session can cross from one band into another. The power is not constant, so splitting the
  energy by time puts energy in the wrong band.
- Bands are written in local time, and local time jumps. On the last Sunday of March an hour
  does not exist; on the last Sunday of October an hour happens twice.
- Roaming partners exchange tariffs in OCPI. A model of our own would need a translation later,
  with room for prices that do not survive it.

## Considered options

1. **A model of our own**, such as a price per kWh with a night discount. Simple, but every new
   kind of price changes the model, and OCPI needs a translation.
2. **The Tariff module of OCPI 2.2.1, all of it.** Step sizes, power and energy limits, parking
   time and reservations: much more than this project bills.
3. **A subset of OCPI 2.2.1, with the same names and the same rules.** Chosen.

## Decision

- A tariff has a currency, a time zone, a validity period and an ordered list of elements. An
  element has price components (`ENERGY` per kWh, `TIME` per hour of charging, `FLAT` per
  session) and restrictions (`start_time`, `end_time`, `day_of_week`). Prices are without VAT
  and exact, as ADR 0020 asks.
- For each moment, each kind of price comes from the first element that matches the moment and
  has a price of that kind, as OCPI reads a tariff. The flat fee comes from the start.
- An `end_time` before the `start_time` means the band goes on past midnight. The day of the
  week is the day of the moment itself.
- The session is cut wherever the applying element may change: each start and end time and
  each midnight, in the zone of the tariff, with both offsets where a time happens twice, and
  each change of offset itself, where the local time jumps over or back across a band. Each
  part gets the price of the element that applies at its beginning.
- The energy of each part comes from the energy curve of the session, built from its register
  readings (#196). Its time is the time that really passed between two instants, so a session
  from 01:30 to 03:30 on the night of the change to summer time is billed one hour.
- The parts are added up per kind and price, and each line is rounded to the cent once.
- Not supported, and documented as such: step sizes (every Wh and every moment is billed),
  limits on power, energy or duration, parking time and reservations.

## Consequences

- Good: the model maps one to one onto OCPI 2.2.1, so publishing tariffs to roaming partners
  later is a matter of serialization.
- Good: summer time and bands past midnight are handled by `java.time` and checked by tests on
  both changes of the clock, not by arithmetic on hours.
- Good: a session is billed for where its energy really went.
- Bad: `TIME` is the whole session, from start to stop. OCPI means time spent charging, and a
  car that is full keeps the session open. Telling the two apart needs the power readings.
- Bad: a tariff with step sizes from a partner cannot be applied as it is.
