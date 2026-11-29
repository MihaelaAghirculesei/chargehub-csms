-- Demo data for the compose stack, read only with the demo profile (ADR 0019). A callback runs
-- after every migrate and leaves no row in the migration history, so the history of a database is
-- the same with and without the demo.
-- One tag for each of the 100 simulated charge points of compose: SIM-0001 presents DEMO-0001.
-- A tag that is already there, blocked by hand for example, stays as it is.
insert into id_tag (id_tag, status)
select format('DEMO-%s', lpad(n::text, 4, '0')), 'ACCEPTED'
from generate_series(1, 100) as n
on conflict (id_tag) do nothing;
