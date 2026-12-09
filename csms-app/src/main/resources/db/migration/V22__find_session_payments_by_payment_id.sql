-- Stripe names a payment by its payment intent, so webhooks look it up by that id. One intent
-- belongs to one session; rows without an intent stay out of the index.
create unique index session_payment_payment_id_key on session_payment (payment_id)
    where payment_id is not null;
