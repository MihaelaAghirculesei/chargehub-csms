#!/usr/bin/env bash
# Checks the charging demo on a running `sim` profile: every simulated charge point has charged,
# that is the central system recorded an accepted session of it that stopped and has readings.
#
#   docker compose -f deploy/docker-compose.yml --profile sim up --detach --wait
#   deploy/check-demo-sessions.sh [expected charge points] [seconds to wait]
set -euo pipefail

expected=${1:-100}
wait_seconds=${2:-300}
compose=(docker compose -f "$(dirname "$0")/docker-compose.yml" --profile sim)

charged() {
  "${compose[@]}" exec -T postgres psql -U csms -d csms -tA -c "
    select count(distinct s.station_id)
    from charging_session s
    where s.tag_status = 'ACCEPTED'
      and s.stopped_at is not null
      and exists (select from meter_value m where m.transaction_id = s.transaction_id)"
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
