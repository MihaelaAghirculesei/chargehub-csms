-- The inbox of Stripe webhooks (ADR 0026): an event whose id is here was handled already.
create table stripe_webhook_event (
    event_id    text primary key,
    type        text        not null,
    payment_id  text,
    created_at  timestamptz not null,
    received_at timestamptz not null
);
