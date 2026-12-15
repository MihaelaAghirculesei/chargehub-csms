# 0029. Authenticate callers of the API with Keycloak access tokens, and give them one of two roles

- Status: Accepted
- Date: 2026-12-15

## Context

The API shows the stations, the sessions, the bills and the payments of the operator, and soon it
will start and stop charges. Only people and scripts of the operator may use it, and not all of
them may do the same things: someone who watches the network must not be able to stop a charge.

The project already runs Keycloak in the compose stack. The other entry points of the central
system prove who is calling in their own way: Stripe signs its webhooks (ADR 0026), and charging
stations will authenticate on their WebSocket (#254).

## Considered options

1. **Sessions and a login page in the central system.** Rejected: the central system would have
   to store passwords, and every script would have to handle cookies and CSRF.
2. **Opaque tokens, checked by asking Keycloak on each request.** Rejected: one network call per
   request, and the API stops when Keycloak does.
3. **Signed JWT access tokens, checked by the central system itself.** Chosen: the central system
   fetches the public keys of Keycloak once and checks each token alone.

## Decision

- Every request to `/api/**` needs an access token of the `chargehub` realm. The central system
  checks its signature, its issuer and its expiry, and that its audience is `chargehub-api`, so a
  token made for another application of the realm is refused.
- There are two roles. `viewer` reads. `operator` reads and sends commands to charging stations;
  in the realm it is a composite role that includes `viewer`.
- The realm puts the roles in a flat `roles` claim of the token. The central system reads that
  claim with one property, so no code depends on the token format of Keycloak.
- Each endpoint states the role it needs with `@PreAuthorize`, next to its code. The filters only
  ask for a valid token. A test fails the build when an endpoint of the API states no role.
- No token, or a token that is not valid, gets `401`; a token without the role gets `403`. Both
  are `application/problem+json`, like every other error of the API (ADR 0028). The `401` keeps
  the `WWW-Authenticate` header, and `/.well-known/oauth-protected-resource` names the issuer of
  the tokens (RFC 9728).
- The API keeps no session and sets no cookie. CSRF protection is skipped for the API only: CSRF
  abuses cookies a browser sends by itself, and a bearer token is never sent that way.
- Outside the API nothing needs a token: the Stripe webhook, the OCPP endpoint, the health probes
  and the API documentation.
- The realm is a file in the repository, `deploy/keycloak/chargehub-realm.json`, imported at each
  start of the compose stack. Its demo clients use the client credentials grant, with secrets
  taken from `deploy/.env`, so the file holds none.
- The central system does not wait for Keycloak to start. It fetches the keys on the first
  request, and serves charging stations even while Keycloak is down.

## Consequences

- Good: a role is checked where the endpoint is written, and no endpoint can be added without one.
- Good: a token is checked without a network call, so Keycloak is not on the path of each request.
- Bad: a token stays valid until it expires, even when its client is disabled in Keycloak. Tokens
  live five minutes to keep that window short.
- Bad: tests sign their own tokens with a key made for each run. They check everything but where
  the keys come from; the compose stack checks that with the real Keycloak (#255).
- Bad: requiring a token is a breaking change of the API. It had no clients yet, so the change
  stays in `v1` as an exception the contract check was told about, in `.github/oasdiff/`.
