-- Tariffs after the Tariff module of OCPI 2.2.1, see docs/adr/0021.

-- Lets the exclusion constraint below compare a text column with = inside a GiST index.
create extension if not exists btree_gist;

-- A tariff with no station is the default one, for every station without a tariff of its own.
-- There is no foreign key to charging_station: that table belongs to the station module, and a
-- station can get its tariff before it first connects.
-- A change of prices is a new tariff from a later moment, so a session keeps the tariff that was in
-- force when it started.
create table tariff (
    id          varchar(36) primary key,
    station_id  varchar(48) check (station_id <> ''),
    currency    char(3)     not null check (currency ~ '^[A-Z]{3}$'),
    time_zone   text        not null,
    valid_from  timestamptz not null,
    valid_until timestamptz check (valid_until > valid_from),
    -- One tariff in force per station at any moment, and one default one: the choice of a tariff
    -- never depends on the order of the rows.
    exclude using gist (
        coalesce(station_id, '') with =,
        tstzrange(valid_from, valid_until) with &&)
);

-- Elements apply in the order of their position: the first one that matches a moment wins.
create table tariff_element (
    tariff_id    varchar(36) not null references tariff (id) on delete cascade,
    position     smallint    not null check (position >= 0),
    start_time   time,
    end_time     time,
    days_of_week text[]      not null default '{}' check (days_of_week <@ array[
                     'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']),
    primary key (tariff_id, position)
);

-- Prices without VAT, exact: they are rounded to the cent only on the total of a line (ADR 0020).
create table price_component (
    tariff_id        varchar(36) not null,
    element_position smallint    not null,
    type             varchar(6)  not null check (type in ('ENERGY', 'TIME', 'FLAT')),
    price            numeric     not null check (price >= 0),
    primary key (tariff_id, element_position, type),
    foreign key (tariff_id, element_position)
        references tariff_element (tariff_id, position) on delete cascade
);
