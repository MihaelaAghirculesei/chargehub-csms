#!/usr/bin/env bash
# Kills the central system while charge points are charging, starts it again, and checks that
# nothing was lost or doubled (docs/adr/0033). SIGKILL, not a stop: no shutdown hook runs, so
# whatever was in flight is cut where it was.
#
#   docker compose -f deploy/docker-compose.yml --profile sim up --detach --wait
#   deploy/scenarios/kill-central-system.sh [sessions charging before the kill] [seconds down]
set -euo pipefail

charging=${1:-20}
down_seconds=${2:-10}
deploy=$(dirname "$0")/..
compose=(docker compose -f "$deploy/docker-compose.yml" --profile sim)
# Longer than a demo session, so every session cut by the kill has time to stop.
settle_seconds=300

query() {
  "${compose[@]}" exec -T postgres psql -U csms -d csms -tA -v ON_ERROR_STOP=1 -c "$1"
}

active() {
  query "
    select coalesce(string_agg(transaction_id::text, ',' order by transaction_id), '')
    from charging_session
    where tag_status = 'ACCEPTED' and stopped_at is null"
}

wait_until() {
  local what=$1 seconds=$2
  shift 2
  local deadline=$((SECONDS + seconds))
  until "$@"; do
    if [ "$SECONDS" -ge "$deadline" ]; then
      echo "Not $what after $seconds seconds" >&2
      exit 1
    fi
    sleep 2
  done
}

enough_charging() {
  local ids
  ids=$(active)
  [ -n "$ids" ] && [ "$(tr ',' '\n' <<<"$ids" | wc -l)" -ge "$charging" ]
}

healthy() {
  [ "$("${compose[@]}" ps --format '{{.Health}}' csms)" = healthy ]
}

# None of the sessions cut by the kill is still active.
cut_sessions_stopped() {
  [ "$(query "
    select count(*) from charging_session
    where transaction_id = any (array[$cut]::integer[]) and stopped_at is null")" -eq 0 ]
}

wait_until "$charging sessions charging" 300 enough_charging
cut=$(active)
echo "Killing the central system while $(tr ',' '\n' <<<"$cut" | wc -l) sessions charge"
"${compose[@]}" kill csms
sleep "$down_seconds"
"${compose[@]}" start csms
wait_until "healthy again" 180 healthy
echo "The central system is up again"

wait_until "every session cut by the kill stopped" "$settle_seconds" cut_sessions_stopped
echo "Every session cut by the kill has stopped"
# Its record and its capture follow the stop, and the check looks only at what is old enough.
sleep 150

"$deploy/check-invariants.sh"
