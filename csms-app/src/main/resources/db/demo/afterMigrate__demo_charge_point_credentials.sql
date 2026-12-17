-- One password for the 100 simulated charge points of compose, SIM-0001 to SIM-0100 (ADR 0032).
-- It comes from deploy/.env and PostgreSQL hashes it here, so neither the password nor a hash is in
-- the repository. bcrypt is slow on purpose, so only charge points without credentials get them: a
-- restart does not hash again, and a new password needs a new database.
create extension if not exists pgcrypto;

do $check$
begin
    -- 16 to 40 characters, the limits OCPP sets. Only characters that cannot end the quotes
    -- around the password in this script.
    if '${demo_charge_point_password}' !~ '^[A-Za-z0-9._-]{16,40}$' then
        raise exception 'The demo charge point password needs 16 to 40 letters, digits, dots, '
            'underscores or hyphens';
    end if;
end
$check$;

insert into charge_point_credential (charge_point_id, password_hash)
select simulated.id, '{bcrypt}' || crypt('${demo_charge_point_password}', gen_salt('bf', 10))
from (select format('SIM-%s', lpad(n::text, 4, '0')) as id from generate_series(1, 100) as n)
         as simulated
where not exists (
    select 1 from charge_point_credential stored where stored.charge_point_id = simulated.id);
