-- Demo data for the compose stack, read only with the demo profile (ADR 0019).
-- Each demo tag pays for a customer of its own. Tags 1 to 90 use the test card that is authorized,
-- tags 91 to 100 the one that is declined, so the demo shows both outcomes. The names are those of
-- the Stripe test cards, which the payment provider simulator of the compose stack plays.
-- A tag moved to another customer keeps its card. A tag still on its demo customer follows this
-- file, so a database from an older demo gets today's cards without being reset.
insert into payment_method (id_tag, customer_id, payment_method_id)
select format('DEMO-%s', lpad(n::text, 4, '0')), format('cus_demo%s', lpad(n::text, 4, '0')),
       case when n <= 90 then 'pm_card_visa' else 'pm_card_chargeDeclined' end
from generate_series(1, 100) as n
on conflict (id_tag) do update set payment_method_id = excluded.payment_method_id
where payment_method.customer_id = excluded.customer_id
  and payment_method.payment_method_id <> excluded.payment_method_id;
