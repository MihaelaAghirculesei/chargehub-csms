-- The search for holds that waited too long for their bill.
create index session_payment_authorized_idx on session_payment (updated_at)
    where status = 'AUTHORIZED';
