-- Demo data for the compose stack, read only with the demo profile (ADR 0019).
-- Each demo tag pays with the test Visa card of Stripe, for a customer of its own. The compose
-- stack sends payments to stripe-mock, which accepts any customer id.
-- A tag that already has a card keeps it.
insert into payment_method (id_tag, customer_id, payment_method_id)
select format('DEMO-%s', lpad(n::text, 4, '0')), format('cus_demo%s', lpad(n::text, 4, '0')),
       'pm_card_visa'
from generate_series(1, 100) as n
on conflict (id_tag) do nothing;
