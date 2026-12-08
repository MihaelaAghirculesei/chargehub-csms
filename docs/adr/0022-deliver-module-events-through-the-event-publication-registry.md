# 0022. Deliver events between modules through the event publication registry

- Status: Accepted
- Date: 2026-12-03

## Context

Modules talk to each other through events (ADR 0002). Until now these were plain Spring events,
kept in memory. That is fine for a log line, but not for a bill.

When a session stops, the session module stores the stop and publishes `SessionCompleted`. The
billing module will issue the charge detail record from that event. If the application stops
between the commit of the stop and the end of the listener, the event is gone: the session is
stored, the record is never issued, and nothing shows that it is missing. The same happens when
the listener fails, for example because the database is briefly unreachable.

Two writes, the stop and the record, have to end up both done or the second one retried. They
belong to different modules, so they should not share one transaction: a failing record would
then roll back a stop that the charge point already has an answer for.

## Considered options

1. **Plain in-memory events.** Simple, and what we had. Loses events on a crash or a failing
   listener, as described above.
2. **A message broker such as Kafka or RabbitMQ.** Survives crashes, but the commit of the stop
   and the send to the broker are still two writes that can be split by a crash, so an outbox in
   the database would be needed anyway. It also adds a system to run and monitor. Not needed at
   the volume of this project; a later ADR will record the measured point where it would be.
3. **A transactional outbox in PostgreSQL, through the event publication registry of Spring
   Modulith.** Chosen.

## Decision

- Spring Modulith's event publication registry stores, for each transactional event listener,
  one row in `event_publication`, in the same transaction as the change that publishes the
  event. If that transaction rolls back, there is no row and no delivery.
- After the commit the listener runs. When it completes, its row is deleted
  (`completion-mode: delete`): the table holds only the work that is still outstanding.
- If the listener fails, or the application stops before it completes, the row stays. At the
  next start every outstanding publication is delivered again
  (`republish-outstanding-events-on-restart: true`).
- Delivery is therefore at least once. Every listener that writes must be idempotent, and the
  database enforces it: for the charge detail record, a unique key on the transaction id and an
  insert that does nothing on a conflict. At least once plus an idempotent write gives a result
  that happens exactly once.
- Flyway creates `event_publication` with the schema Spring Modulith ships for PostgreSQL. The
  registry does not create its own table, so every table has a migration.

## Consequences

- Good: no completed session can be left without its record, whatever stops in between.
- Good: no new system to run; the outbox is one table in the database we already back up.
- Good: an outstanding publication is a row that can be counted, which gives an alarm for stuck
  work later.
- Bad: with several instances, the one that restarts also delivers again the publications that
  another instance is still working on. A listener can run twice at the same time, which is
  why idempotency must be in the database and not in a check in the code.
- Bad: an event is delivered again only at a restart. A listener that keeps failing while the
  application runs waits for the next start; a scheduled retry can be added if that becomes a
  problem.
- Bad: an event is stored as JSON, so changing its fields must keep the outstanding ones
  readable.
