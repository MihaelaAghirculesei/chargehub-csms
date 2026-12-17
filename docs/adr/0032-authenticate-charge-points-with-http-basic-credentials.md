# 0032. Authenticate charge points with HTTP Basic credentials

- Status: Accepted
- Date: 2026-12-17

## Context

Until now any client could open a WebSocket to `/ocpp/{id}` and speak for the charge point with
that id. It could boot as a real station, report false statuses and meter values, and receive
remote commands meant for the real one.

OCPP 1.6 has three security profiles, defined in its security white paper:

1. **Profile 1**: the charge point sends HTTP Basic credentials when it opens the WebSocket.
   The user name is its id; the password belongs to that charge point only.
2. **Profile 2**: Profile 1 over TLS, so the central system proves who it is and the password is
   encrypted on the way.
3. **Profile 3**: TLS with a client certificate on each charge point instead of a password.

## Considered options

1. **Profile 3, client certificates.** The strongest, but it needs a certificate authority, a way
   to install and renew a certificate on each charge point, and TLS ending in the application.
   Too much for this project now.
2. **Profile 1 in the application, with TLS in front of it.** Chosen. The application checks the
   credentials. In production a reverse proxy ends TLS and clients connect with `wss://`, which
   makes it Profile 2 without a change in the code.

## Decision

- Every WebSocket upgrade on `/ocpp/{id}` needs HTTP Basic credentials. A missing or wrong
  password, or an unknown charge point, gets `401` with a `WWW-Authenticate: Basic` challenge.
  Valid credentials of another charge point than the one in the path get `403`.
- The check runs in a Spring Security filter chain of its own for `/ocpp/**`, with the standard
  Basic filter. It also answers an unknown charge point in the same time as a known one, so the
  time does not tell which ids exist.
- Each charge point has its own password. Only a bcrypt hash of it is stored, in
  `charge_point_credential`. A password has 16 to 40 characters, the limits OCPP sets for it.
- Each refused upgrade is logged with the charge point id and counted in
  `csms.ocpp.authentication.failures`, tagged with the reason. A charge point with a wrong
  password and someone trying passwords both show up there.
- The compose demo gives the simulated charge points a password from `deploy/.env`. PostgreSQL
  hashes it when the demo data is loaded, so no password and no hash is in the repository.
- Plain `ws://` is for development and the demo only. In production the password must only travel
  inside TLS: `wss://` through a reverse proxy, or a private network.

## Consequences

- Good: only charge points that know their password can connect, and a stolen database does not
  give their passwords away.
- Good: Profile 2 needs only a proxy in front of the application; Profile 3 can be added later in
  the same filter chain.
- Bad: bcrypt is slow on purpose. Each connection costs one hash check, so 1,000 charge points
  reconnecting at once cost some seconds of CPU. It is paid once per connection, not per message.
- Bad: nothing limits how many passwords a client may try. The metric makes an attack visible; a
  limit per charge point id is a follow-up.
- Bad: a charge point needs a password before its first connection. Passwords are set in the
  database for now; an API for operators to issue them is a follow-up. An installation that turns
  the check on must give every station its password first, or the stations stay offline.
