-- The card each id tag pays with, see docs/adr/0025. Tags are in upper case, as in id_tag, so the
-- case-insensitive match of OCPP 1.6 stays a key lookup.
-- There is no foreign key to id_tag: that table belongs to the authorization module. A tag can be
-- linked before it is known, and blocking a tag does not touch its card.
create table payment_method (
    id_tag            varchar(20)  primary key check (id_tag = upper(id_tag)),
    customer_id       varchar(255) not null,
    payment_method_id varchar(255) not null
);
