# 0019. Keep demo data out of the versioned migrations

- Status: Accepted
- Date: 2026-11-29

## Context

The compose demo starts 100 simulated charge points that charge. The central system accepts
only id tags it knows, and a fresh database knows none, so the demo needs id tags in the
database. A tag cannot charge at two charge points at the same time, so each charge point
needs a tag of its own: `DEMO-0001` for `SIM-0001`, up to `DEMO-0100`.

These tags are test data. If they reached a production database, anyone holding a card with
the number `DEMO-0001` could charge for free. They must exist only where the demo runs.

## Considered options

1. **A versioned migration, `V14__demo_id_tags.sql`.** Every database would get the tags,
   production too, and they would stay in its migration history for ever. Rejected.
2. **Java code that adds the tags at startup.** It would need a setting of its own, and the
   code would write into the `id_tag` table, which belongs to the `authorization` module.
   Either the module grows an API that only the demo needs, or the module boundary is broken.
3. **A Flyway callback in a separate folder, read only with the `demo` Spring profile.**
   Chosen.

## Decision

- `db/demo/afterMigrate__demo_id_tags.sql` adds the 100 tags. Flyway runs an `afterMigrate`
  callback at the end of every migrate, and a callback leaves no row in
  `flyway_schema_history`.
- `application-demo.yaml` adds `classpath:db/demo` to `spring.flyway.locations`. Without the
  `demo` profile, Flyway never sees the folder.
- The insert uses `on conflict do nothing`. Running it again on every start changes nothing,
  and a tag someone changed by hand, for example blocked, stays as it is.
- Compose runs the central system with the `demo` profile. The simulator in compose uses
  `id-tag-prefix=DEMO-`, so the tags of the charge points match the tags in the database.
- A test runs the callback on a database of its own and runs it twice. Another test checks
  that the shared test database, which has no `demo` profile, has no demo tags.

## Consequences

- Good: the demo data is plain SQL next to the schema, and it is off unless someone turns it on.
- Good: a database has the same migration history with or without the demo, so turning the
  profile on or off never breaks Flyway validation.
- Bad: the number 100 is written in two places, the callback and the compose file. A compose
  demo with more charge points needs more tags, or the extra charge points are refused and log
  it.
- Bad: the callback runs on every start of a demo instance. For 100 rows this costs nothing.
