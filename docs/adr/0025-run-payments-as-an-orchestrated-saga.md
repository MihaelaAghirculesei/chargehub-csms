# 0025. Run payments as an orchestrated saga, with an idempotency key per step

- Status: Accepted
- Date: 2026-12-08

## Context

A driver pays for a session in three steps that happen at different times. When the session
starts, an amount is held on the card (a pre-authorization). When the charge detail record is
issued, the real amount is captured. When nothing is owed, the hold is released.

Each step is a call to Stripe, over a network that can fail. A call can time out after Stripe
has already done the work, and the event that triggers a step is delivered at least once
(ADR 0022). Without care, a driver is charged twice, or a hold stays on a card for days. A
double charge is the most expensive bug a charge point operator can have.

## Considered options

1. **Choreography.** Each module reacts to the events of the others, and no one owns the whole
   flow. Rejected: the state of a payment would be spread over several modules, and nobody could
   answer "where is the payment of session 42?".
2. **An orchestrated saga.** Chosen. The payment module owns the flow: it reacts to the events
   of the session and billing modules, keeps the state of each payment in its own table, and
   decides the next step.
3. **A workflow engine such as Temporal.** Rejected: one more system to run, for a flow of three
   steps.

## Decision

- The payment module keeps one row per session with the state of its payment, such as
  authorized, captured or released. The database allows one row per transaction id.
- The module talks to Stripe through a gateway port. Its domain knows nothing about Stripe.
- Every call to Stripe carries an idempotency key made of the transaction id and the step, for
  example `charging-session-42-capture`. If a call is sent again, because it timed out or because
  its event was delivered again, Stripe returns the first answer instead of doing the work twice.
- Stripe keeps an idempotency key for at least 24 hours. A retry later than that relies on the
  stored state: a step that the row says is done is not sent again.
- A declined card is an answer, not an error: it is stored in the state. A network error or an
  unexpected answer is an error: the listener fails and its event is delivered again (ADR 0022).
- The version of the Stripe API is fixed by the version of the Stripe Java SDK. Upgrading the SDK
  is upgrading the API, and gets its own pull request.
- Tests and the compose stack use `stripe-mock`, the mock server Stripe publishes. No Stripe
  account is needed to build or run the project.

## Consequences

- Good: a payment can be followed in one table, and every step can be retried safely.
- Good: the payment module can be tested with a fake gateway, without Stripe.
- Bad: `stripe-mock` checks that requests match the Stripe API, but it keeps no state and never
  declines. A payment intent created there is never ready to be captured. The behaviour of the
  saga is tested with a fake gateway instead, and the mapping of Stripe answers with unit tests.
- Bad: in OCPP 1.6 the charge point starts charging before the central system can pre-authorize
  the payment. When the pre-authorization fails, the session can only be stopped remotely, which
  comes with the remote commands (#232).
