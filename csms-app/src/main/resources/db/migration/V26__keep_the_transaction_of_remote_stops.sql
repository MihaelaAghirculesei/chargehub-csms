-- A remote stop names the transaction it ends (ADR 0030).
alter table remote_command add column transaction_id integer;
