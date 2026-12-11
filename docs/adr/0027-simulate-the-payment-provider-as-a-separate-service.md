# 0027. Simulate the payment provider as a separate service

- Status: Accepted
- Date: 2026-12-10

## Context

The demo should show a whole charging session, payment included: an amount held when the session
starts, the bill captured when its charge detail record is issued, a declined card, and the
webhooks that confirm what happened (ADR 0025, ADR 0026).

Tests and the compose stack use `stripe-mock` today. It checks that each request matches the
Stripe API, which is what the contract tests of the Stripe adapter need. But it keeps no state:
every payment intent comes back as `requires_payment_method`. So in the demo every card looks
declined, nothing is ever captured, and no webhook is ever sent.

The demo must also run with one command, for anyone who clones the repository, without an
account, a secret or a network connection to a third party.

## Considered options

1. **A Stripe test account, used by the demo and the CI.** The most real. Rejected: it needs an
   account and a secret key, so a stranger cannot run the demo, and the build depends on a
   service on the internet.
2. **Recorded answers in WireMock.** Rejected: fixed answers have no state either, so a payment
   cannot move from held to captured. It is `stripe-mock` again, with more work.
3. **A second adapter inside the central system, switched on for the demo.** Little work.
   Rejected: the demo would run code that production never runs, the Stripe adapter would not
   be used, and webhooks could not be shown at all.
4. **A separate service that answers like Stripe and keeps state.** Chosen. It is how the charge
   points are handled already (ADR 0010): the edges this project does not own are simulated as
   services that speak the real protocol.

## Decision

- The Gradle module `payment-provider-simulator` is a small Spring Boot web application with its
  own container image.
- It answers the part of the Stripe API the central system uses: create a payment intent with
  manual capture and confirm it, capture it, cancel it. Requests and answers have the shape of
  the Stripe API, errors included.
- Payment methods behave like the Stripe test cards of the same name: `pm_card_visa` is
  authorized, `pm_card_chargeDeclined` is declined. An unknown payment method is refused.
- An idempotency key sent again returns the first answer, and the same key with other
  parameters is refused, as Stripe does.
- The central system talks to it through its unchanged Stripe adapter. Only the address of the
  provider changes, through `chargehub.payment.stripe.api-base`.
- The code that plays the provider has no Spring dependency, like the code that plays a charge
  point.
- Its tests use the official Stripe Java SDK as the client. An answer the SDK cannot read fails
  the build.
- `stripe-mock` stays for the contract tests of the Stripe adapter, because it checks requests
  against the real API.

## Consequences

- Good: the demo runs the production code, from the session to the payment, and anyone can run
  it with one command.
- Good: the webhooks of ADR 0026 can be shown too, once the simulator sends them.
- Bad: the simulator can drift from the real API. Two things limit that: the Stripe SDK reads
  every answer in the tests, and `stripe-mock` checks every request of the adapter.
- Bad: the simulator keeps its state in memory. When it restarts, the payments it held are gone,
  which Stripe never does. This is acceptable for a demo, and the central system only fails the
  steps of those payments.
- Bad: only the parts of the API the central system uses exist. A new call to Stripe needs the
  simulator to learn it first.
