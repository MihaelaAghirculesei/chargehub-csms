-- A captured payment keeps what it captured, which can be less than the amount held.
alter table session_payment drop constraint session_payment_status_check;
alter table session_payment add constraint session_payment_status_check
    check (status in ('AUTHORIZED', 'DECLINED', 'NO_PAYMENT_METHOD', 'CAPTURED'));

alter table session_payment add column captured_cents bigint check (captured_cents > 0);
alter table session_payment add constraint session_payment_captured_check
    check ((status = 'CAPTURED') = (captured_cents is not null));
alter table session_payment add constraint session_payment_captured_payment_check
    check (status <> 'CAPTURED' or payment_id is not null);
