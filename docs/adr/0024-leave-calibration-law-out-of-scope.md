# 0024. Leave calibration law out of scope, and keep signed meter values

- Status: Accepted
- Date: 2026-12-08

## Context

In Germany, a public charging station that bills by the kWh falls under calibration law
(Eichrecht: the Mess- und Eichgesetz and the Mess- und Eichverordnung). The driver must be able
to check that the energy on the bill is the energy the meter measured. In practice the meter in
the station signs its readings, often in the Open Charge Metering Format (OCMF). OCPP 1.6 carries
such a reading as a sampled value with the format `SignedData`. The driver checks the signature
with transparency software and the public key of the meter.

This touches the central system in three ways. It must keep the signed values exactly as it got
them. It should bill from the signed values. And it must hand them to the driver, for example
in the `signed_data` field of an OCPI 2.2.1 charge detail record.

Most of the work is not software. It needs certified meters, a conformity assessment of the
station, and a legal review. This project has a simulator, not certified hardware, and the
simulator cannot produce real signatures.

## Considered options

1. **Implement calibration law now.** Verify signatures, bill only from signed values, and send
   them with each record. Rejected: without real meters and keys, nothing could prove that it
   works, and the result would look compliant when it is not.
2. **Ignore it.** Rejected: a later step would have to change the schema, and readings received
   before that change would be lost.
3. **Leave it out of scope, but keep the data it needs.** Chosen.

## Decision

- The central system makes no claim of compliance with calibration law.
- Readings in `SignedData` format are stored as they arrive: the value is a text column without
  a length limit, and the format is stored next to it. Nothing parses or changes them.
- Prices use only readings in `Raw` format (ADR 0018, ADR 0021). A signed value is never read as
  a plain number by mistake.
- A charge detail record is keyed by its transaction id (ADR 0023). The signed readings of a
  session can be found through that key and added to a record later, without a schema change to
  the readings.

What a later step would add:

- Parse OCMF and verify each signature with the public key of the meter.
- Bill from the signed start and stop values, and refuse to bill when they are missing or wrong.
- Add the signed values to each record and give them to the driver.

## Consequences

- Good: no reading needed for compliance is thrown away, so the step can be added later.
- Good: the project does not claim more than it does.
- Bad: records issued today are not suitable for billing drivers at a real public station in
  Germany.
- Bad: signed values are stored but not checked, so a broken signature is noticed only when
  someone verifies it.
