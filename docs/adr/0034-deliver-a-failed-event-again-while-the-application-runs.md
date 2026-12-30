# 0034. Deliver a failed event again while the application runs

- Status: Accepted
- Date: 2026-12-30

## Context

Modules talk through events kept in the event publication registry (ADR 0022). When a listener
fails, its event stays in the table and is delivered again at the next start of the application.
ADR 0022 accepted that a listener failing while the application runs waits for that start.

A test that stopped PostgreSQL for about 90 seconds while 91 sessions were charging showed what
that costs. After the database came back, 93 events were still waiting. 90 of them were captures:
the sessions had stopped and were billed, but the hold of 50 EUR stayed on each card, and nothing
would take the money until someone restarted the application. Killing the application does not
show the problem, because the restart delivers everything again.

The same happens to every listener that depends on something outside: a hold that Stripe could
not answer, or the remote stop of a session whose card was declined, which fails while its charge
point is not connected.

## Considered options

1. **Keep waiting for a restart.** Simple, but a short outage of the database leaves money on
   cards, and sessions with a declined card go on charging, until a person notices.
2. **Retry inside each listener.** Each listener would need its own loop, and a retry that waits
   holds a thread while the database or Stripe is away. The registry already knows which events
   failed, so this would do its work a second time.
3. **Deliver failed events again from a scheduled job, through the registry.** Chosen. Spring
   Modulith 2.1 already marks a failed publication, counts its attempts and claims it with a
   conditional update before it delivers it again. We only decide when.

## Decision

- Every 10 seconds, each instance asks the registry for the outstanding publications and
  delivers again those that failed and are due (`FailedEventRedelivery`).
- A failed event is due 10 seconds after its last delivery. The wait doubles after each attempt,
  up to 10 minutes. After 10 attempts, about 50 minutes, it waits for the next start, as before,
  and the last attempt is logged as an error so that someone looks at it.
- Only publications with the status `FAILED` are delivered again. One that is still being
  delivered, or that another instance has just claimed, is left alone.
- Two instances never deliver the same attempt: the registry moves a publication to
  `RESUBMITTED` with an update that succeeds for one of them only.
- The job reads every outstanding publication, not a batch of failed ones. A batch filled with
  events that used up their attempts would hide the ones still due. The table holds only
  outstanding work, so it stays small.
- A listener that fails while the database is away often cannot record its failure either: the
  same outage that broke the listener breaks the update. Its publication then looks in flight
  forever. The staleness monitor of Spring Modulith marks a publication failed when it has been
  published for over a minute, or processing or claimed for over five minutes, without an end.
  From there it is delivered again like any failed one. The database restart scenario found this
  case: one charge detail record was missing after the database came back.
- The waits and the limit are settings under `chargehub.events.redelivery`, the ages under
  `spring.modulith.events.staleness`.

## Consequences

- Good: after an outage of the database or of Stripe, captures, holds and remote stops finish on
  their own within minutes, without a restart.
- Good: no new library and no new table; the registry already had the state.
- Good: a listener that keeps failing does not hammer what it depends on, and it ends as an error
  in the log.
- Bad: a listener can now run again while the application runs, not only after a start. Every
  listener must stay safe to repeat, as ADR 0022 already requires.
- Good: a publication claimed by an instance that then died is marked failed after five minutes
  and delivered by another one.
- Bad: a listener that runs for longer than these ages is delivered a second time while it still
  runs. Ours take seconds, and every listener is safe to repeat.
- Bad: after the last attempt an event still needs a restart. A real deployment would alert on
  the error and on the number of failed publications.
