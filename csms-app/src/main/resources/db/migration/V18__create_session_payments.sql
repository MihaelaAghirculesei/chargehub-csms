-- The payment of each charging session, the state of the saga of docs/adr/0025.
-- The transaction id is the key: one payment per session, whatever delivers the event twice.
-- There is no foreign key to charging_session: that table belongs to the session module.
create table session_payment (
    transaction_id integer      primary key,
    id_tag         varchar(20)  not null,
    status         varchar(20)  not null
        check (status in ('AUTHORIZED', 'DECLINED', 'NO_PAYMENT_METHOD')),
    currency       char(3)      not null check (currency ~ '^[A-Z]{3}$'),
    amount_cents   bigint       not null check (amount_cents > 0),
    -- The payment intent at Stripe; a declined card may or may not have one.
    payment_id     varchar(255),
    reason         varchar(255),
    updated_at     timestamptz  not null,
    check (status <> 'AUTHORIZED' or payment_id is not null),
    check (status <> 'DECLINED' or reason is not null)
);
