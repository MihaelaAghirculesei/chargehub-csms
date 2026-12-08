#!/usr/bin/env bash
# Checks the charging demo on a running `sim` profile: every simulated charge point has charged,
# that is the central system recorded an accepted session of it that stopped and has readings,
# and every accepted session that stopped got its charge detail record (docs/adr/0023).
#
#   docker compose -f deploy/docker-compose.yml --profile sim up --detach --wait
#   deploy/check-demo-sessions.sh [expected charge points] [seconds to wait]
set -euo pipefail

expected=${1:-100}
wait_seconds=${2:-300}
# The record is issued after the stop commits, on another thread: a stop younger than this may
# still be on its way.
billing_delay='30 seconds'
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
      and exists (select from meter_value m where m.transaction_id = s.transaction_id)"
}

billed() {
  query "select count(distinct station_id) from charge_detail_record"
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
echo "All $expected charge points recorded a charging session with meter values"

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
