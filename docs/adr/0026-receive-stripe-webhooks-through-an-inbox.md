# 0026. Receive Stripe webhooks through an inbox, and let them only move a payment forward

- Status: Accepted
- Date: 2026-12-09

## Context

Stripe tells the central system what happened to a payment by calling a webhook. Stripe sends
each event at least once: when the answer is slow or not a success, it sends the event again,
for up to three days. It does not promise any order, so a `canceled` event can arrive after a
newer one, or before the central system has stored the payment it refers to.

The payment saga of ADR 0025 is driven by our own calls to Stripe. Each call returns its answer,
and the answer is stored. So most webhooks tell the central system something it already knows.
There is one exception: Stripe can end a hold that we did not ask to end. A card gives back an
uncaptured hold after seven days, and an operator can cancel a payment in the Stripe dashboard.

Anyone can send a request to a public endpoint, so the endpoint must also prove that a request
comes from Stripe.

## Considered options

1. **Trust every request and apply it as it comes.** Rejected: anyone could release a hold, a
   repeated event would be applied twice, and an old event could undo a newer state.
2. **Order events by their creation time and apply them in that order.** Rejected: Stripe gives
   the time in whole seconds, so two events can have the same time. It would also mean holding
   events back and waiting for missing ones.
3. **An inbox on the event id, and a state that only moves forward.** Chosen.

## Decision

- The endpoint is `POST /webhooks/stripe`, outside `/api/**`. Stripe proves who it is with a
  signature, not with a user token, so the security rules of the API do not apply to it.
- The signature is checked with the Stripe SDK and the secret of the endpoint
  (`chargehub.payment.stripe.webhook-secret`). A request older than five minutes is refused too,
  so a recorded request cannot be sent again later. A request that fails the check gets `400`.
- Every accepted event is written to the table `stripe_webhook_event`, keyed by the Stripe event
  id. The insert and the change it causes commit in one transaction. An event whose id is already
  there is answered `200` and does nothing more. This is the inbox pattern, the mirror of the
  outbox of ADR 0022.
- A webhook can only move a payment forward. Only `payment_intent.canceled` changes a state: it
  moves an authorized payment to released. On a payment that is already released, it confirms
  what we know. On a captured payment it is out of order or a mistake, so it is logged and
  ignored. A state never goes back.
- `payment_intent.succeeded` changes nothing. When the payment is captured, it confirms the
  capture. When it is still authorized, our own capture is in flight and will store the bill,
  which the event does not know. The event is logged in both cases.
- Other event types are recorded in the inbox and ignored.
- When a `canceled` or `succeeded` event names a payment we do not have yet, the endpoint answers
  `503` and records nothing. Stripe sends the event again later, when the payment is stored.

## Consequences

- Good: a repeated event, an old event and a forged request do no harm.
- Good: the saga keeps one source of truth, its own table. Webhooks only fill the gap our calls
  cannot see, a hold that Stripe ended.
- Bad: the inbox grows by one row per event. It is small, but it needs cleaning one day; the
  idempotency only needs rows younger than the three days of Stripe retries (#237).
- Bad: a payment canceled in Stripe that this system never stored is retried by Stripe for three
  days and then dropped. The Stripe account is meant for this system only, so this should not
  happen.
- Bad: `stripe-mock` does not send webhooks. The tests sign their own events with the same secret
  as the application.
