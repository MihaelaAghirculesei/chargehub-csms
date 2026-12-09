-- A hold can be given back, and a payment keeps its bill next to what the card paid, so a bill
-- above the hold shows as the difference of the two.
alter table session_payment drop constraint session_payment_status_check;
alter table session_payment add constraint session_payment_status_check
    check (status in ('AUTHORIZED', 'DECLINED', 'NO_PAYMENT_METHOD', 'CAPTURED', 'RELEASED'));

alter table session_payment add column billed_cents bigint check (billed_cents >= 0);
-- Until now a payment captured its whole bill.
update session_payment set billed_cents = captured_cents where status = 'CAPTURED';

alter table session_payment add constraint session_payment_billed_check
    check (status <> 'CAPTURED' or (billed_cents is not null and billed_cents >= captured_cents));
alter table session_payment add constraint session_payment_within_hold_check
    check (captured_cents <= amount_cents);
alter table session_payment add constraint session_payment_released_payment_check
    check (status <> 'RELEASED' or payment_id is not null);
