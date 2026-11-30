# 0020. Represent money as whole cents and round once

- Status: Accepted
- Date: 2026-11-30

## Context

From this phase on the central system computes with money: the cost of a session, its VAT, and
later the amount to capture from a card. A bill that is one cent off is a real error, and a
driver or an auditor can find it.

Two things go wrong easily. A `double` cannot hold 0.1 exactly, so sums drift. And when every
place rounds on its own, two parts of the system compute two different totals for the same
session.

Not every amount is a whole number of cents. A tariff of 0.39 € per kWh times 12.345 kWh is
4.81455 €, and a price per minute is often below one cent.

## Considered options

1. **`double`.** Rejected: binary floating point cannot hold most decimal amounts.
2. **`BigDecimal` everywhere.** Exact, but nothing says when an amount is final. Each caller
   picks a scale and a rounding mode, and they drift apart.
3. **Whole cents in a `long`, inside a `Money` type, with one way in from an exact amount.**
   Chosen.

## Decision

- `Money` holds an amount in cents as a `long` and its currency. Only currencies with two
  decimals, such as the euro, are accepted. Adding amounts of different currencies is an error.
  An amount may be negative, for a discount or a refund.
- Prices per unit, such as € per kWh or per minute, are not `Money`: they need more decimals
  than a cent. They stay exact `BigDecimal` values, and so do the products computed from them.
- An exact amount becomes `Money` in one place only, `Money.round`, once per cost line. Totals
  are sums of rounded lines, so a bill always adds up.
- `Money.round` rounds half up, the commercial rounding used on consumer bills in Germany:
  4.815 € becomes 4.82 €. It is symmetric around zero, so a refund is rounded like the charge
  it refunds. Banker's rounding (half even) was not chosen: it is fairer over millions of
  amounts, but a driver checking one bill by hand expects half up.
- Sums use exact `long` arithmetic and fail on overflow instead of wrapping around.
- `Energy` holds watt-hours as a `long` and is never negative, because it is energy delivered.

## Consequences

- Good: the compiler keeps money, prices and energy apart, and there is one rounding rule to
  explain and to test.
- Good: `long` cents are fast, exact and map to a `bigint` column without conversion.
- Bad: a currency with no or three decimals needs a change to `Money`. None is planned.
- Bad: rounding each line and summing can differ by a cent from rounding the exact sum of all
  lines. This is the usual practice on itemized bills, and each line stays checkable.
