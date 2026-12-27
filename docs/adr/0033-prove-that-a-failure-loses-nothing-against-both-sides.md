# 0033. Prove that a failure loses nothing by comparing the database with both sides

- Status: Accepted
- Date: 2026-12-27

## Context

The central system promises a few things that matter more than anything else it does: a session
that a charge point started is never lost, each session is billed once, and a card is charged at
most once. Phase 9 kills the application, restarts the database and cuts the network while charge
points are charging, and then has to show that these promises still hold.

Some of them are already enforced inside the database. A unique key allows one charge detail
record per session, and one payment row per session. But a constraint can only reject a row that
arrives. It cannot see a row that never arrived:

- If the central system answered a `StartTransaction` with an id and then lost the insert, the
  database has no trace of that session at all.
- If a capture reached the payment provider but the central system crashed before writing it down,
  the database still shows a hold, while the money has already been taken.

So a check that reads only the database misses exactly the failures we want to find.

## Considered options

1. **Check the database only.** Simple, but blind to the two cases above.
2. **Ask each side for its records through an API.** The charge point simulator and the payment
   provider simulator would each get an endpoint that lists what they saw. It is precise, but it
   adds code to both simulators only for the check, and the simulator of the provider would serve
   an endpoint that the real Stripe API does not have in that form.
3. **Read what each side saw from its log, and compare it with the database.** Chosen. Each
   simulator writes one stable line for each fact the check needs. The logs of a container
   survive a restart of that container, so they still tell the whole story after a failure.

## Decision

- `deploy/check-invariants.sh` compares the database with two outside records:
  - The charge point simulator logs `Charge point {id} got transaction {n}` when the central
    system answers a start, and `Charge point {id} ended transaction {n}` when it answers a stop,
    always with the real id, also for a transaction that started offline.
  - The payment provider simulator logs `Payment intent {id} is {state}, held {n}, received {n}`
    after every answer about an intent.
- The check fails, and names the rows, when:
  - a transaction a charge point got an id for is not stored, or one whose stop was answered is
    not stopped;
  - an accepted session that stopped has no charge detail record, or more than one;
  - an intent the provider holds or took belongs to no session payment, or the two sides disagree
    on whether it was captured or given back, or on the amount;
  - a hold is still on a card two minutes after its session stopped.
- Work that runs after an answer, on another thread, gets 30 seconds before the check counts it as
  missing. That is why the provider side is read as it was 30 seconds ago.
- The wording of these log lines is part of the check. Tests in both simulators assert it.
- CI runs the check after the demo checks on every pull request. Every failure scenario of
  Phase 9 ends with it.

## Consequences

- Good: a lost session or a second capture is found even when the database looks consistent.
- Good: no new endpoint, and no test-only code in the central system.
- Good: a second intent captured for one session shows up as an intent that belongs to no
  payment, so double captures need no rule of their own.
- Bad: the check depends on the wording of two log lines. A change to them breaks the check
  until the script follows. The tests in the simulators make that visible at once.
- Bad: the logs must cover the whole life of the database. The check needs a stack started from an
  empty volume, with simulators that were restarted, never recreated.
- Bad: it proves the promises against our simulators, not against real charge points or Stripe.
  A real deployment would compare with the reports of the provider instead.
