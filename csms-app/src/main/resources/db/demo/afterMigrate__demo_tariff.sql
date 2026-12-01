-- Demo data for the compose stack, read only with the demo profile (ADR 0019).
-- A default tariff for every simulated charge point: cheaper energy at night and a fee per session.
-- One statement, so the elements and prices are added only when the tariff itself is: a demo tariff
-- that is already there, or another default tariff in force, leaves everything as it is.
with demo_tariff as (
    insert into tariff (id, currency, time_zone, valid_from)
    values ('DEMO-DEFAULT', 'EUR', 'Europe/Berlin', '2026-01-01T00:00:00+01:00')
    on conflict do nothing
    returning id
),
demo_element as (
    insert into tariff_element (tariff_id, position, start_time, end_time)
    select demo_tariff.id, e.position, e.start_time, e.end_time
    from demo_tariff,
         (values (0, time '22:00', time '06:00'),
                 (1, null, null)) as e (position, start_time, end_time)
    returning tariff_id, position
)
insert into price_component (tariff_id, element_position, type, price)
select demo_element.tariff_id, demo_element.position, p.type, p.price
from demo_element
join (values (0, 'ENERGY', 0.29),
             (1, 'ENERGY', 0.39),
             (1, 'FLAT', 1.00)) as p (position, type, price)
    on p.position = demo_element.position;
