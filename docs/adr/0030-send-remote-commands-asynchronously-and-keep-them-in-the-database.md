# 0030. Send remote commands asynchronously, and keep them in the database

- Status: Accepted
- Date: 2026-12-15

## Context

An operator can ask a charge point to start a charge, and later to stop one (#265). The central
system sends the request over the OCPP connection of the charge point and waits for its answer.
The answer can take up to the call timeout, 30 seconds. It can also never come: the connection
drops, or the central system restarts while it waits.

The operator must know what happened to each request. And because stopping a customer's charge
is a serious action, it must be possible to see later who asked for it.

## Considered options

1. **Answer the HTTP request only when the charge point has answered.** Rejected: an HTTP request
   could hang for 30 seconds, longer than proxies and clients wait. A failed request would not say
   whether the command reached the charge point.
2. **Answer at once, and keep the commands in memory.** Rejected: a restart loses every command
   and the record of who sent it.
3. **Answer at once with a command resource, kept in the database.** Chosen.

## Decision

- `POST /api/v1/stations/{id}/remote-start` answers `202 Accepted` at once, with the command and
  its address in `Location`. The client reads `GET /api/v1/commands/{id}` until the command has a
  final state. A stream of updates replaces the polling in #253.
- A command has one of these states:
  - `PENDING`: sent, no answer yet.
  - `ACCEPTED` or `REJECTED`: what the charge point answered. `ACCEPTED` means the charge point
    will try; the charge itself shows up as a session.
  - `TIMED_OUT`: no answer within the call timeout.
  - `FAILED`: the charge point answered with an error, or the connection was lost.
- The command is saved as `PENDING` before it is sent. Done the other way round, the answer could
  arrive before the command exists, and it would be lost. If sending fails at once, the command
  becomes `FAILED` and the client gets `409`, so the attempt stays on record.
- Each command keeps the client of the access token that sent it (ADR 0029) and when it was sent
  and answered.
- An answer moves the command only from `PENDING`, so a late answer never overwrites a timeout.
- A command still `PENDING` well after the call timeout is shown as `TIMED_OUT`. That only
  happens when the central system restarted while it waited, since then nothing is left to write
  the outcome.
- Sending a command needs the `operator` role; reading one needs `viewer`.
- No idempotency key. Sent twice, a remote start is refused by the charge point, because it is
  already charging, and a remote stop of a stopped transaction is refused too. Neither can do harm.

## Consequences

- Good: the API stays fast, and the state of every command is clear even after a restart.
- Good: there is a record of who started and stopped each charge.
- Bad: clients must poll, or wait for the stream of #253.
- Bad: one more table, which grows with every command. It is small, and old rows can be deleted
  with a scheduled job once that matters.
