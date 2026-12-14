# 0028. Version the API in the path, report errors as problem details, and page with cursors

- Status: Accepted
- Date: 2026-12-14

## Context

The central system gets its first REST API: stations now, then sessions, charge detail records
and remote commands. Each endpoint will need the same three things: a way to change the API
without breaking the clients that use it, one shape for errors, and a way to return long lists a
page at a time. If each endpoint decides these on its own, a client has to learn every endpoint
on its own too.

Lists here grow while they are read. Stations boot, sessions start and records are issued all
the time.

## Considered options

For versioning:

1. **A version in a header or in the media type.** Rejected: it cannot be tried in a browser or
   with a plain `curl`, and caches and logs do not show it.
2. **A version in the path, `/api/v1`.** Chosen: easy to see, to route and to try.

For errors:

1. **Our own error body.** Rejected: every client would have to learn it.
2. **Problem details, RFC 9457.** Chosen: a standard that Spring already writes, with a media
   type, `application/problem+json`, that tells a client it is reading an error.

For pages:

1. **Offset and page number** (`?page=3&size=20`). Rejected: a deep page makes the database read
   and skip every row before it, and a row added or removed while a client pages through shifts
   the rest, so the client misses a row or sees one twice.
2. **A cursor on a sort key** (keyset pagination). Chosen: each page starts right after the last
   key of the previous one. A page costs the same however deep it is, and rows added between two
   requests do not shift the others.

## Decision

- Every endpoint of the API is under `/api/v1`. A change that adds something (a new endpoint, a
  new optional parameter, a new field in a response) stays in `v1`. Only a change that would
  break an existing client gets a new version, and then both versions run for a while.
- Resources are plural nouns that use the names of the domain: `stations`, not `charge-points`.
- JSON fields are camelCase. Times are ISO-8601 in UTC, such as `2026-12-14T10:15:30Z`. Enum
  values are the names of the domain, such as `SUSPENDED_EV`, not the spelling of OCPP, so a
  later protocol version does not change the API.
- Every error of the API is `application/problem+json`, with `status`, `title` and `detail`.
  This includes a bad parameter (`400`), something that does not exist (`404`) and an
  unexpected failure (`500`). The `detail` of a `500` never shows what went wrong inside, which
  only goes to the log.
- A list takes `limit`, from 1 to 100 and 20 when left out, and `cursor`. It answers
  `{"items": [...], "nextCursor": "..."}`. On the last page `nextCursor` is `null`.
- The cursor is the sort key of the last item, in URL-safe Base64. Clients treat it as opaque:
  they pass back what they got and never build one, so we can change what is inside. A cursor
  that does not decode is a `400`.
- To know whether another page follows, the query asks for one row more than the page. So no
  client ever gets an empty last page.
- Each list has one fixed order, the one its cursor follows. Stations are ordered by id.
- A list item carries only what a table of results needs. The full resource, with its parts such
  as the connectors of a station, comes from its own endpoint. A list is read with a query shaped
  for the page, not by loading whole aggregates.

## Consequences

- Good: a client learns paging and errors once, for every endpoint.
- Good: a page is one index range scan on the primary key, so paging stays fast as tables grow.
- Bad: there is no total count and no jump to page N. A dashboard that needs counts gets a
  dedicated endpoint later.
- Bad: a list cannot be sorted on any field the client chooses. Each new order needs its own
  cursor and an index behind it.
- Bad: enum values of the domain are part of the contract, so renaming one is a breaking change.
  The OpenAPI check of the build catches it (#248).
