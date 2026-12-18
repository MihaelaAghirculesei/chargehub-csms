#!/usr/bin/env bash
# Checks the charging demo on a running `sim` profile: every simulated charge point has charged,
# that is the central system recorded an accepted session of it that stopped and has readings, or
# that it stopped because the card was declined, before any reading came,
# every accepted session that stopped got its charge detail record (docs/adr/0023), and its payment
# went the way of its card: settled for the card that is authorized, declined for the other one,
# with a webhook for each capture (docs/adr/0025, 0026, 0027). A session whose card was declined
# is stopped by a remote stop.
#
#   docker compose -f deploy/docker-compose.yml --profile sim up --detach --wait
#   deploy/check-demo-sessions.sh [expected charge points] [seconds to wait]
set -euo pipefail

expected=${1:-100}
wait_seconds=${2:-300}
# The record is issued after the stop commits, on another thread: a stop younger than this may
# still be on its way.
billing_delay='30 seconds'
# The capture follows the record on another thread, and its webhook follows the capture.
payment_delay='30 seconds'
compose=(docker compose -f "$(dirname "$0")/docker-compose.yml" --profile sim)

query() {
  "${compose[@]}" exec -T postgres psql -U csms -d csms -tA -c "$1"
}

charged() {
  query "
    select count(distinct s.station_id)
    from charging_session s
    where s.tag_status = 'ACCEPTED'
      and s.stopped_at is not null
      and (exists (select from meter_value m where m.transaction_id = s.transaction_id)
           or exists (
               select from session_payment p
               where p.transaction_id = s.transaction_id and p.status = 'DECLINED'))"
}

billed() {
  query "select count(distinct station_id) from charge_detail_record"
}

# Transaction ids, or nothing when every payment is as it should be.
unsettled() {
  query "
    select coalesce(string_agg(r.transaction_id::text, ' ' order by r.transaction_id), '')
    from charge_detail_record r
    join payment_method m on m.id_tag = r.id_tag
    left join session_payment p on p.transaction_id = r.transaction_id
    where m.payment_method_id = 'pm_card_visa'
      and r.issued_at < now() - interval '$payment_delay'
      and (p.status is null or p.status not in ('CAPTURED', 'RELEASED'))"
}

not_declined() {
  query "
    select coalesce(string_agg(s.transaction_id::text, ' ' order by s.transaction_id), '')
    from charging_session s
    join payment_method m on m.id_tag = s.id_tag
    left join session_payment p on p.transaction_id = s.transaction_id
    where m.payment_method_id = 'pm_card_chargeDeclined'
      and s.tag_status = 'ACCEPTED'
      and s.start_received_at < now() - interval '$payment_delay'
      and p.status is distinct from 'DECLINED'"
}

not_stopped_remotely() {
  query "
    select coalesce(string_agg(s.transaction_id::text, ' ' order by s.transaction_id), '')
    from charging_session s
    join session_payment p on p.transaction_id = s.transaction_id
    where p.status = 'DECLINED'
      and p.updated_at < now() - interval '$payment_delay'
      and s.stop_reason is distinct from 'REMOTE'"
}

without_webhook() {
  query "
    select coalesce(string_agg(p.transaction_id::text, ' ' order by p.transaction_id), '')
    from session_payment p
    where p.status = 'CAPTURED'
      and p.updated_at < now() - interval '$payment_delay'
      and not exists (
          select from stripe_webhook_event e
          where e.payment_id = p.payment_id and e.type = 'payment_intent.succeeded')"
}

payments() {
  query "select count(*) from session_payment where status = '$1'"
}

unbilled() {
  query "
    select coalesce(string_agg(s.transaction_id::text, ' ' order by s.transaction_id), '')
    from charging_session s
    where s.tag_status = 'ACCEPTED'
      and s.stop_received_at < now() - interval '$billing_delay'
      and not exists (
          select from charge_detail_record r where r.transaction_id = s.transaction_id)"
}

deadline=$((SECONDS + wait_seconds))
until [ "$(charged)" -ge "$expected" ] || [ "$SECONDS" -ge "$deadline" ]; do
  sleep 5
done
if [ "$(charged)" -lt "$expected" ]; then
  echo "Only $(charged) of $expected charge points recorded a session in $wait_seconds seconds" >&2
  exit 1
fi
echo "All $expected charge points recorded a charging session, with meter values or stopped for a declined card"

deadline=$((SECONDS + 30))
until [ "$(billed)" -ge "$expected" ] || [ "$SECONDS" -ge "$deadline" ]; do
  sleep 2
done
if [ "$(billed)" -lt "$expected" ]; then
  echo "Only $(billed) of $expected charge points have a charge detail record" >&2
  exit 1
fi
missing=$(unbilled)
if [ -n "$missing" ]; then
  echo "Accepted sessions stopped over $billing_delay ago without a record: $missing" >&2
  exit 1
fi
echo "Every accepted session that stopped has its charge detail record"

# Both cards must have been used, or the checks below would pass on nothing.
deadline=$((SECONDS + 60))
until { [ "$(payments CAPTURED)" -gt 0 ] && [ "$(payments DECLINED)" -gt 0 ]; } \
  || [ "$SECONDS" -ge "$deadline" ]; do
  sleep 2
done
if [ "$(payments CAPTURED)" -eq 0 ] || [ "$(payments DECLINED)" -eq 0 ]; then
  echo "Payments captured: $(payments CAPTURED), declined: $(payments DECLINED); both must be above 0" >&2
  exit 1
fi
for check in unsettled not_declined not_stopped_remotely without_webhook; do
  failing=$($check)
  if [ -n "$failing" ]; then
    echo "Payments failing the check $check: $failing" >&2
    exit 1
  fi
done
echo "Every payment went the way of its card, every declined card stopped its session, and every capture got its webhook"
