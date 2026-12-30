# ChargeHub CSMS

Charging Station Management System for [ChargeHub](https://github.com/MihaelaAghirculesei/ChargeHub): a Java / Spring Boot backend that talks to charge points over OCPP 1.6J and will replace the simulated data source of the ChargeHub dashboard.

[![CI](https://github.com/MihaelaAghirculesei/chargehub-csms/actions/workflows/ci.yml/badge.svg)](https://github.com/MihaelaAghirculesei/chargehub-csms/actions/workflows/ci.yml)
[![CodeQL](https://github.com/MihaelaAghirculesei/chargehub-csms/actions/workflows/codeql.yml/badge.svg)](https://github.com/MihaelaAghirculesei/chargehub-csms/actions/workflows/codeql.yml)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=MihaelaAghirculesei_chargehub-csms&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=MihaelaAghirculesei_chargehub-csms)

## Status

A charge point connects over OCPP 1.6J and is registered when it boots. The central system stores every charging station with its connectors, keeps their status up to date and marks a station offline when it goes silent. It authorizes id tags and records charging sessions with their meter values, also when they arrive late, twice or out of order. Each completed session is priced with a time-of-use tariff and gets one charge detail record with VAT, and is paid by card: an amount is held when it starts and the bill is captured when its record is issued. A versioned REST API, protected by Keycloak, reads all of this, streams connector status changes and sends remote start and stop commands to the charge points.

- **Done:**
  - Foundations: multi-module build, CI, quality gates, local infrastructure, database baseline, architecture tests.
  - OCPP 1.6J protocol layer: OCPP-J codec, validation against the official JSON schemas, the WebSocket endpoint, outbound calls matched with their answers, and an answer to every incoming call.
  - Charge point simulator: many charge points that boot, send heartbeats, report connector status and reconnect like real ones. On purpose they can drop connections, repeat calls, report `Faulted` connectors and run with a skewed clock. The central system's integration tests use it as a fixture.
  - Charging stations: registered on BootNotification and stored in PostgreSQL, with persistence kept apart from the domain model ([ADR 0014](docs/adr/0014-keep-jpa-entities-apart-from-the-domain.md)). Connector status follows the OCPP 1.6 transitions: a report that breaks them, or that is older than the last one, changes nothing and is counted and logged, while the charge point still gets its answer ([ADR 0013](docs/adr/0013-connector-status-never-refuses-a-report.md)). A station that stays silent for three heartbeat intervals is marked offline by a scheduled job that runs on one instance at a time ([ADR 0015](docs/adr/0015-postgresql-advisory-lock-for-scheduled-jobs.md)).
  - Authorization and charging sessions: id tags with their status, Authorize, StartTransaction, MeterValues and StopTransaction. Transaction ids come from the database, and a message sent again is recognised by its content and stored once ([ADR 0016](docs/adr/0016-transaction-identity-and-idempotency.md)). Each start, stop and reading keeps the time of the charge point and the time it was received, and a session whose clock drifts is flagged ([ADR 0017](docs/adr/0017-dual-timestamps-and-clock-gaps.md)). Energy registers that go backwards are found when the readings are read ([ADR 0018](docs/adr/0018-energy-registers-going-back.md)).
  - Offline transactions: a simulated charge point that loses its connection goes on charging and sends its transaction messages in order after the next boot. The compose demo charges with demo id tags that only a `demo` profile adds ([ADR 0019](docs/adr/0019-keep-demo-data-out-of-the-versioned-migrations.md)).
  - Tariffs and charge detail records: money is held as whole cents and rounded once ([ADR 0020](docs/adr/0020-represent-money-as-whole-cents-and-round-once.md)). A tariff modelled on OCPI 2.2.1 prices energy, time and a fee per session, with bands by time of day and day of week, and splits the energy of a session by its register readings ([ADR 0021](docs/adr/0021-price-sessions-with-an-ocpi-time-of-use-tariff.md)). Events between modules go through an outbox in PostgreSQL, so none is lost when the application stops ([ADR 0022](docs/adr/0022-deliver-module-events-through-the-event-publication-registry.md)). Every accepted session gets exactly one charge detail record, with VAT computed once on the total ([ADR 0023](docs/adr/0023-issue-one-charge-detail-record-per-completed-session.md)).
  - Payment: an orchestrated saga holds an amount on the card of the id tag when a session starts, captures the bill when its charge detail record is issued, gives back the rest of the hold, and releases holds that got no bill in time ([ADR 0025](docs/adr/0025-run-payments-as-an-orchestrated-saga.md)). Stripe webhooks are checked by their signature and applied once each, in any order, through an inbox ([ADR 0026](docs/adr/0026-receive-stripe-webhooks-through-an-inbox.md)). A payment provider simulator plays Stripe for the demo ([ADR 0027](docs/adr/0027-simulate-the-payment-provider-as-a-separate-service.md)).
  - API and security: a REST API under `/api/v1` with cursor pagination and errors as problem details ([ADR 0028](docs/adr/0028-version-the-api-in-the-path-and-page-it-with-cursors.md)), whose OpenAPI document is kept in the repository and checked for breaking changes on every pull request. Callers bring a Keycloak token with the role `viewer` or `operator` ([ADR 0029](docs/adr/0029-authenticate-api-callers-with-keycloak-tokens-and-two-roles.md)). Remote start and stop answer at once and are kept in the database until the charge point answers ([ADR 0030](docs/adr/0030-send-remote-commands-asynchronously-and-keep-them-in-the-database.md)); a session whose card is declined is stopped that way. Connector status changes are streamed as server-sent events ([ADR 0031](docs/adr/0031-stream-connector-status-changes-as-server-sent-events.md)). Charge points prove their id with HTTP Basic credentials, OCPP Security Profile 1 ([ADR 0032](docs/adr/0032-authenticate-charge-points-with-http-basic-credentials.md)).
- **Next:** reliability: a check that no session, record or capture is lost or doubled when the central system or the database fails, and a graceful shutdown.

## Planned scope

- OCPP 1.6J Core Profile and Remote Trigger
- Charge point registry, live connector status, offline detection
- idTag authorization, charging sessions and meter values, including offline transactions
- Tariffs (energy, time, fixed fee, time-of-day) and charge detail records with VAT
- Payment with pre-authorization and capture (Stripe test mode)
- Versioned REST API and server-sent events for the ChargeHub dashboard

## Architecture

A modular monolith on Spring Modulith ([ADR 0002](docs/adr/0002-modular-monolith-with-spring-modulith.md)), split into Gradle modules ([ADR 0004](docs/adr/0004-gradle-multi-module-layout.md)):

| Module | Purpose |
|---|---|
| `ocpp-protocol` | OCPP-J codec, official OCPP 1.6 JSON schemas and validation, outbound call matching, typed messages; free of Spring |
| `csms-app` | Spring Boot application. Spring Modulith modules: `ocpp` (WebSocket endpoint, connections, call routing), `station` (charging stations, connector status, offline detection), `authorization` (id tags, Authorize), `session` (transactions, meter values), `tariff` (tariffs, pricing of a session), `billing` (charge detail records), `payment` (holds, captures and webhooks through Stripe), `command` (remote start and stop) and `web` (what the API shares: pagination, errors, security) |
| `payment-provider-simulator` | Plays the parts of the Stripe API the central system uses: payment intents with manual capture, test cards, idempotency keys and signed webhooks, kept in memory ([ADR 0027](docs/adr/0027-simulate-the-payment-provider-as-a-separate-service.md)) |
| `charge-point-simulator` | Simulated charge points that speak OCPP only, through `ocpp-protocol` ([ADR 0010](docs/adr/0010-simulator-as-a-first-class-component.md)), one virtual thread each ([ADR 0011](docs/adr/0011-virtual-threads-for-simulated-charge-points.md)) |

Module boundaries are enforced by tests: Spring Modulith verification and ArchUnit rules fail the build when one module reaches into another's internals.

All decisions: [docs/adr](docs/adr/README.md).

## API

The contract is [docs/api/openapi.yaml](docs/api/openapi.yaml). A test writes it from the running application, the build fails when the file in the repository differs, and CI fails a pull request that breaks it for existing clients. With the application running, Swagger UI serves it at `http://localhost:8080/swagger-ui.html`.

| Path | Role |
|---|---|
| `GET /api/v1/stations`, `/stations/{id}` | `viewer` |
| `GET /api/v1/sessions`, `/sessions/{id}`, `/sessions/{id}/payment` | `viewer` |
| `GET /api/v1/charge-detail-records`, `/charge-detail-records/{id}` | `viewer` |
| `GET /api/v1/connector-status/stream` (server-sent events) | `viewer` |
| `GET /api/v1/commands/{id}` | `viewer` |
| `POST /api/v1/stations/{id}/remote-start`, `/sessions/{id}/remote-stop` | `operator` |

The role `operator` includes `viewer`. A request without a valid token gets 401, one with the wrong role 403, both as problem details.

A command answers 202 at once with its id and status `PENDING`. The charge point answers later, and `GET /api/v1/commands/{id}` then shows `ACCEPTED` or `REJECTED`, `TIMED_OUT` when no answer came in time, or `FAILED` when the connection was lost or the answer was an error. A station that is not connected or is still answering another command gets 409.

The demo realm has two clients, one for each role, that get a token with their secret from `deploy/.env`:

```bash
set -a && . deploy/.env && set +a
token=$(curl -s http://localhost:8180/realms/chargehub/protocol/openid-connect/token \
  -d grant_type=client_credentials -d client_id=demo-operator \
  -d client_secret="$DEMO_OPERATOR_SECRET" | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p')
curl -s -H "Authorization: Bearer $token" 'http://localhost:8080/api/v1/sessions?state=ACTIVE&limit=5'
curl -s -X POST -H "Authorization: Bearer $token" -H 'Content-Type: application/json' \
  -d '{"idTag":"DEMO-0001"}' http://localhost:8080/api/v1/stations/SIM-0001/remote-start
```

A token lives 5 minutes. The client `demo-viewer`, with `DEMO_VIEWER_SECRET`, gets 403 on the last call.

## Stack

Java 25 (virtual threads) · Spring Boot 4.1 · Spring Modulith 2.1 · PostgreSQL 18 with Flyway · Jackson 3 · Keycloak 26 · Gradle 9 (Kotlin DSL) · JUnit, AssertJ, Testcontainers, ArchUnit, jqwik

## Quality gates

Every pull request runs `./gradlew build` and starts the Docker Compose stack in CI. The build fails on:

- formatting drift (Spotless, google-java-format)
- Error Prone findings and nullness violations (NullAway with JSpecify `@NullMarked` packages)
- architecture violations (Spring Modulith, ArchUnit)
- Jackson version drift between modules ([ADR 0006](docs/adr/0006-align-jackson-on-the-spring-boot-version.md))
- coverage below 80% of lines or branches in `ocpp-protocol` and in domain packages (JaCoCo)
- a change to any of the official OCPP schemas, which are kept byte for byte as published

CodeQL scans the code and SonarQube Cloud analyses every pull request. Test and coverage (JaCoCo) reports are uploaded as CI artifacts on every run, including failed ones.

## Quick start

### Demo with Docker only

The central system, 100 simulated charge points and the payment provider simulator, built from the repository. The first build downloads every dependency and takes several minutes.

```bash
cp deploy/.env.example deploy/.env    # then set the passwords
docker compose -f deploy/docker-compose.yml --profile sim up -d --build
deploy/check-simulated-charge-points.sh    # all 100 accepted, none reconnecting for a minute
deploy/check-demo-sessions.sh              # every charge point charged, was billed and paid
deploy/check-api.sh                        # the viewer is refused a command, the operator starts and stops a charge
```

The charge points also charge: each one presents its own id tag, `DEMO-0001` for `SIM-0001`, and runs one short session after the other, sending meter values while it charges. The central system knows these tags because compose runs it with the `demo` profile, which adds them to the database. The normal migrations never do ([ADR 0019](docs/adr/0019-keep-demo-data-out-of-the-versioned-migrations.md)). CI runs these checks on every change.

`deploy/check-invariants.sh` compares the database with what the charge points and the payment provider saw: no transaction lost, one charge detail record per stopped session, and every payment in the same state on both sides ([ADR 0033](docs/adr/0033-prove-that-a-failure-loses-nothing-against-both-sides.md)). The failure scenarios in `deploy/scenarios` break the running demo on purpose and end with it; `kill-central-system.sh` kills the central system while sessions charge, and `restart-database.sh` stops the database for 30 seconds while the central system keeps running: it reports not ready, and work that failed meanwhile is delivered again without a restart ([ADR 0034](docs/adr/0034-deliver-a-failed-event-again-while-the-application-runs.md)). They run every night in the [Failure scenarios](.github/workflows/failure-scenarios.yml) workflow.

Every session is paid too. The demo tags `DEMO-0001` to `DEMO-0090` pay with the test card that is authorized (`pm_card_visa`), `DEMO-0091` to `DEMO-0100` with the one that is declined (`pm_card_chargeDeclined`). The central system talks to the payment provider simulator exactly as it talks to Stripe: when a session starts it holds 50.00 EUR on the card, and when the charge detail record is issued it captures the bill and gives back the rest. When the card is declined, the central system stops the session with a remote stop: the charge point has already started charging by then, because OCPP 1.6 answers a start before the payment is known. After each capture the simulator sends the signed `payment_intent.succeeded` webhook, and in the demo it sends each webhook twice: the second one is recognised by its event id and changes nothing. The check fails when a session with the authorized card was billed but not paid, when a session with the declined card has a payment in another state or was not stopped remotely, or when a capture got no webhook.

The same charge points can misbehave on purpose: with the `chaos` profile their connections drop at random, some calls arrive twice, connectors go to `Faulted` for a while and clocks run off by a few minutes (`charge-point-simulator/src/main/resources/application-chaos.yaml`). A charge point that loses its connection while charging goes on charging, keeps its transaction messages and sends them in order after the next boot (`chargehub.simulator.sessions.offline-transactions`, off by default).

```bash
docker compose -f deploy/docker-compose.yml --profile chaos up -d --build
```

### Development

Requirements: JDK 25, Docker.

```bash
cp deploy/.env.example deploy/.env    # then set the passwords
docker compose -f deploy/docker-compose.yml up -d
./gradlew build
```

PostgreSQL listens on `127.0.0.1:5432`, Keycloak on `127.0.0.1:8180`.

Run the application with readable logs (the database password comes from `deploy/.env`):

```bash
set -a && . deploy/.env && set +a
SPRING_PROFILES_ACTIVE=dev ./gradlew :csms-app:bootRun
```

Or run it as a container, built from the repository with Docker alone ([ADR 0012](docs/adr/0012-container-images-from-a-multi-stage-dockerfile.md)). The first build downloads every dependency and takes several minutes:

```bash
docker compose -f deploy/docker-compose.yml --profile app up -d --build
```

A charge point connects to `ws://localhost:8080/ocpp/{chargePointId}` with the WebSocket subprotocol `ocpp1.6`. The id may contain letters, digits and `._:-`, up to 48 characters.

With the application running, start 100 simulated charge points in a second terminal:

```bash
./gradlew :charge-point-simulator:bootRun --args="--chargehub.simulator.charge-points.count=100"
```

Their ids are `SIM-0001` to `SIM-0100` (`chargehub.simulator.charge-points.id-prefix`), and they connect over the first 5 seconds (`chargehub.simulator.charge-points.start-spread`). Each one connects to `ws://localhost:8080/ocpp` (`chargehub.simulator.central-system`), boots and sends heartbeats at the interval the central system answers with. When the connection is lost it connects again, waiting longer after each failed attempt (`chargehub.simulator.reconnect.*`).

Given id tags, the charge points also charge, one session after the other:

```bash
./gradlew :charge-point-simulator:bootRun --args="--chargehub.simulator.sessions.id-tags=TAG-A,TAG-B"
```

The tags go to the charge points in turn, and the central system accepts only the tags it knows. A tag cannot charge at two charge points at the same time, so for many charge points `--chargehub.simulator.sessions.id-tag-prefix=DEMO-` gives each one a tag of its own: `SIM-0001` presents `DEMO-0001`. Each session authorizes the tag, starts a transaction, charges at 11 kW for 5 minutes and stops, with a pause of 1 minute before the next one (`chargehub.simulator.sessions.power-watts`, `.duration`, `.idle-time`). While charging it sends its energy register every minute (`.meter-value-interval`). The status of the connector follows the session, and its energy register only goes up.

### Payments against a Stripe test account

The central system speaks the real Stripe API, so it runs against a Stripe account in test mode with configuration only:

```bash
export CHARGEHUB_PAYMENT_STRIPE_API_BASE=https://api.stripe.com
export CHARGEHUB_PAYMENT_STRIPE_API_KEY=sk_test_...          # the test key of the account
stripe listen --forward-to localhost:8080/webhooks/stripe     # prints the webhook signing secret
export CHARGEHUB_PAYMENT_STRIPE_WEBHOOK_SECRET=whsec_...
```

The demo customers `cus_demo0001` and so on do not exist in that account: create test customers and point the rows of the `payment_method` table at them. Without any of this, the `dev` profile uses stripe-mock from the compose stack, which checks each request against the Stripe API but always answers that the card needs another payment method, so every payment is declined.

## Known limitations

- Meter values are kept in one table with an index per session and time, not in monthly partitions. At the volume this project runs, the index is enough; partitions would add a job that creates them ahead of time, for a gain that shows only with years of readings.

- A failed event is delivered again only when the central system starts. A remote stop for a declined card that cannot reach its charge point waits until then, and the session goes on charging ([#275](https://github.com/MihaelaAghirculesei/chargehub-csms/issues/275)).
- The connector status stream sends the changes the instance it runs on applied itself. With one instance that is every change; with more, a client misses the stations connected to the others ([#270](https://github.com/MihaelaAghirculesei/chargehub-csms/issues/270)).
- A charge point gets its password from the database, not through the API ([#272](https://github.com/MihaelaAghirculesei/chargehub-csms/issues/272)), and failed password attempts are counted but not limited ([#273](https://github.com/MihaelaAghirculesei/chargehub-csms/issues/273)).
- Id tags and tariffs are read and changed in the database only; the API does not manage them ([#160](https://github.com/MihaelaAghirculesei/chargehub-csms/issues/160)).
- The demo clients get their tokens with a client secret. Users who sign in, as the ChargeHub dashboard will need, are not part of the demo realm.
- A tag without a card charges without a hold; whether to stop it is not decided yet ([#276](https://github.com/MihaelaAghirculesei/chargehub-csms/issues/276)).
- The hold is a fixed amount (`chargehub.payment.pre-authorization.amount`, 50.00 EUR). A bill above it is captured up to the hold and the difference is recorded, not charged.
- The payment provider simulator keeps its state in memory: payment intents and webhooks waiting for a retry are lost when it restarts. It knows three test cards and no 3-D Secure.

## Out of scope

- OCPP 2.0.1: the protocol sits behind its own module, so it can be added later ([ADR 0003](docs/adr/0003-ocpp-1-6j-as-first-protocol-version.md))
- Full OCPI roaming
- Calibration law (Eichrecht): signed meter values are stored unchanged but not verified, and prices use only plain readings ([ADR 0024](docs/adr/0024-leave-calibration-law-out-of-scope.md))
- Kubernetes and Kafka

## License

[Apache License 2.0](LICENSE).

The OCPP 1.6 JSON schemas in `ocpp-protocol` are published by the Open Charge Alliance under [CC BY-ND 4.0](https://creativecommons.org/licenses/by-nd/4.0/legalcode) and are included unchanged; see their [NOTICE](ocpp-protocol/src/main/resources/ocpp16/schemas/NOTICE).
