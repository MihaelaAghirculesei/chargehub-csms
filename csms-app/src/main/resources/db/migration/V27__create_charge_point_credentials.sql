-- The password of each charge point, as a hash only (ADR 0032). The id has the limit the WebSocket
-- endpoint enforces, and need not belong to a station yet: a charge point gets its password before
-- it first boots.
create table charge_point_credential (
    charge_point_id varchar(48) primary key,
    password_hash   text        not null,
    created_at      timestamptz not null default now()
);
