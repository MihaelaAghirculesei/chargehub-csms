-- The commands sent to charge points through the API, who sent them and how they ended (ADR 0030).
create table remote_command (
    id           uuid primary key,
    type         text        not null,
    station_id   text        not null,
    connector_id integer,
    id_tag       text,
    status       text        not null,
    requested_by text        not null,
    requested_at timestamptz not null,
    answered_at  timestamptz
);
