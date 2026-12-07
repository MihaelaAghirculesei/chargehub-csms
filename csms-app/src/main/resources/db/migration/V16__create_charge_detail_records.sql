-- Charge detail records after the CDR module of OCPI 2.2.1, see docs/adr/0023.

-- The transaction id is the key: one record per session, whatever delivers the event twice.
-- There is no foreign key to charging_session: that table belongs to the session module.
-- Amounts are whole cents of the currency (ADR 0020); a record is never updated.
create table charge_detail_record (
    transaction_id        integer     primary key,
    station_id            varchar(48) not null,
    connector_id          integer     not null check (connector_id > 0),
    id_tag                varchar(20) not null,
    started_at            timestamptz not null,
    stopped_at            timestamptz not null,
    energy_wh             bigint      not null check (energy_wh >= 0),
    tariff_id             varchar(36) not null,
    currency              char(3)     not null check (currency ~ '^[A-Z]{3}$'),
    total_excl_vat_cents  bigint      not null,
    vat_rate              numeric     not null check (vat_rate >= 0),
    vat_cents             bigint      not null,
    total_incl_vat_cents  bigint      not null,
    issued_at             timestamptz not null,
    check (total_incl_vat_cents = total_excl_vat_cents + vat_cents)
);

-- In the currency of their record. The price is exact; only the amount is rounded to the cent.
create table cdr_cost_line (
    transaction_id integer    not null references charge_detail_record on delete cascade,
    position       smallint   not null check (position >= 0),
    type           varchar(6) not null check (type in ('ENERGY', 'TIME', 'FLAT')),
    price          numeric    not null check (price >= 0),
    quantity       numeric    not null check (quantity >= 0),
    amount_cents   bigint     not null,
    primary key (transaction_id, position)
);
