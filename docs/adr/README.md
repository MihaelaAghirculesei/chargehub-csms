# Architecture decision records

Why the project looks the way it does. How these records work is described in
[0001](0001-record-architecture-decisions.md); new records start from [the template](template.md).

| Number | Decision | Status |
|---|---|---|
| [0001](0001-record-architecture-decisions.md) | Record architecture decisions | Accepted |
| [0002](0002-modular-monolith-with-spring-modulith.md) | Modular monolith with Spring Modulith | Accepted |
| [0003](0003-ocpp-1-6j-as-first-protocol-version.md) | OCPP 1.6J as the first protocol version | Accepted |
| [0004](0004-gradle-multi-module-layout.md) | Gradle multi-module layout | Accepted |
| [0005](0005-jackson-2-only-inside-springdoc.md) | Allow Jackson 2 only inside springdoc | Accepted |
| [0006](0006-align-jackson-on-the-spring-boot-version.md) | Align Jackson across modules on the Spring Boot version | Accepted |
| [0007](0007-plain-websocket-for-ocpp.md) | Use plain WebSocket for OCPP, not STOMP | Accepted |
| [0008](0008-validate-payloads-at-the-protocol-edge.md) | Validate OCPP payloads at the protocol edge | Accepted |
| [0009](0009-one-outstanding-call-per-charge-point.md) | Refuse a second call while one is outstanding | Accepted |
| [0010](0010-simulator-as-a-first-class-component.md) | Build the charge point simulator as a first-class component | Accepted |
| [0011](0011-virtual-threads-for-simulated-charge-points.md) | Run each simulated charge point on its own virtual thread | Accepted |
| [0012](0012-container-images-from-a-multi-stage-dockerfile.md) | Build container images with one multi-stage Dockerfile | Accepted |
| [0013](0013-connector-status-never-refuses-a-report.md) | Model connector status as a state machine that never refuses a report | Accepted |
| [0014](0014-keep-jpa-entities-apart-from-the-domain.md) | Keep JPA entities apart from the domain model | Accepted |
| [0015](0015-postgresql-advisory-lock-for-scheduled-jobs.md) | Use a PostgreSQL advisory lock so only one instance runs a scheduled job | Accepted |
| [0016](0016-transaction-identity-and-idempotency.md) | Give transactions their id in the database and recognise repeated messages by content | Accepted |
| [0017](0017-dual-timestamps-and-clock-gaps.md) | Keep the station time and the receive time, and flag sessions where they drift apart | Accepted |
| [0018](0018-energy-registers-going-back.md) | Find energy registers that go backwards when they are read, not when they are stored | Accepted |
| [0019](0019-keep-demo-data-out-of-the-versioned-migrations.md) | Keep demo data out of the versioned migrations | Accepted |
| [0020](0020-represent-money-as-whole-cents-and-round-once.md) | Represent money as whole cents and round once | Accepted |
| [0021](0021-price-sessions-with-an-ocpi-time-of-use-tariff.md) | Price sessions with a time-of-use tariff modelled on OCPI 2.2.1 | Accepted |
| [0022](0022-deliver-module-events-through-the-event-publication-registry.md) | Deliver events between modules through the event publication registry | Accepted |
| [0023](0023-issue-one-charge-detail-record-per-completed-session.md) | Issue one charge detail record per completed session | Accepted |
| [0024](0024-leave-calibration-law-out-of-scope.md) | Leave calibration law out of scope, and keep signed meter values | Accepted |
| [0025](0025-run-payments-as-an-orchestrated-saga.md) | Run payments as an orchestrated saga, with an idempotency key per step | Accepted |
| [0026](0026-receive-stripe-webhooks-through-an-inbox.md) | Receive Stripe webhooks through an inbox, and let them only move a payment forward | Accepted |
| [0027](0027-simulate-the-payment-provider-as-a-separate-service.md) | Simulate the payment provider as a separate service | Accepted |
| [0028](0028-version-the-api-in-the-path-and-page-it-with-cursors.md) | Version the API in the path, report errors as problem details, and page with cursors | Accepted |
| [0029](0029-authenticate-api-callers-with-keycloak-tokens-and-two-roles.md) | Authenticate callers of the API with Keycloak access tokens, and give them one of two roles | Accepted |
| [0030](0030-send-remote-commands-asynchronously-and-keep-them-in-the-database.md) | Send remote commands asynchronously, and keep them in the database | Accepted |
| [0031](0031-stream-connector-status-changes-as-server-sent-events.md) | Stream connector status changes as server-sent events | Accepted |
| [0032](0032-authenticate-charge-points-with-http-basic-credentials.md) | Authenticate charge points with HTTP Basic credentials | Accepted |
| [0033](0033-prove-that-a-failure-loses-nothing-against-both-sides.md) | Prove that a failure loses nothing by comparing the database with both sides | Accepted |
| [0034](0034-deliver-a-failed-event-again-while-the-application-runs.md) | Deliver a failed event again while the application runs | Accepted |
