# 0031. Stream connector status changes as server-sent events

- Status: Accepted
- Date: 2026-12-16

## Context

A dashboard shows the status of every connector: available, charging, faulted. Today it can only
ask `GET /api/v1/stations` again and again. Asking often loads the database for nothing most of
the time; asking rarely shows a faulted connector late.

The central system already knows the moment a status changes: the station module publishes
`ConnectorStatusChanged` when a StatusNotification is applied. What is missing is a way to push
that change to the dashboard.

## Considered options

1. **Polling.** Rejected: late or wasteful, as above.
2. **WebSocket.** Two-way, but the dashboard never needs to send anything. It brings its own
   protocol, a different security setup from the rest of the API, and more code on both sides.
3. **Server-sent events (SSE).** One HTTP response that stays open and carries one event after
   the other. It goes through the same security filters as every other endpoint, and proxies and
   browsers handle it as plain HTTP. Chosen.

## Decision

- `GET /api/v1/connector-status/stream` answers with `text/event-stream`. Each event is named
  `connector-status` and carries the station, the connector, the status, the error code and when
  the station says the status was reached.
- A new subscriber first gets the current status of every connector, then each change. The
  subscriber is registered before the current statuses are read, and changes wait in its queue
  meanwhile, so a change that happens in between is never lost. It may come twice, which does no
  harm: each event carries the whole status, not a difference.
- A change is sent only after the transaction that made it has committed, so a client never sees a
  status that was rolled back.
- Each subscriber has its own bounded queue and its own virtual thread that writes to it. A slow
  client never holds up the handling of OCPP messages. A client so slow that its queue fills up is
  disconnected; it reconnects and starts again from the current statuses.
- A comment line goes out every 15 seconds when there is nothing else to send, so proxies do not
  close an idle connection.
- A connection lasts at most 30 minutes, and at most 100 subscribers are served at once; one more
  gets `503`. A client reconnects after either. There is no replay of missed events with
  `Last-Event-ID`: the current statuses that open every connection make it unnecessary.
- The endpoint needs the `viewer` role, and the token goes in the `Authorization` header like for
  any other endpoint (ADR 0029). The browser `EventSource` cannot set headers, so a browser client
  reads the stream with `fetch`. A token in the URL is not accepted: it would end up in the logs
  of every proxy on the way.

## Consequences

- Good: a dashboard sees a change within moments, and the database is read once per connection,
  not once per poll.
- Good: no new protocol and no new security setup.
- Bad: changes are kept in the memory of the instance that applied them. With more than one
  instance, a client sees only the changes of the stations connected to its own instance. That is
  fine for the single instance of today; more instances will need the changes shared between them,
  for example with PostgreSQL `LISTEN`/`NOTIFY`.
- Bad: each open stream holds a connection and a virtual thread. The limit of subscribers keeps
  that bounded.
