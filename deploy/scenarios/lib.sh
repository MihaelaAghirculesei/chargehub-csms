# Shared by the failure scenarios: each one breaks a part of the running demo, then waits for the
# sessions it cut to end and runs the invariant checker (docs/adr/0033). Sourced, not run.

deploy=$(dirname "${BASH_SOURCE[0]}")/..
compose=(docker compose -f "$deploy/docker-compose.yml" --profile sim)
# Longer than a demo session, so every session cut by the failure has time to stop.
settle_seconds=300

query() {
  "${compose[@]}" exec -T postgres psql -U csms -d csms -tA -v ON_ERROR_STOP=1 -c "$1"
}

# The transactions of the sessions charging now, as a comma separated list.
active() {
  query "
    select coalesce(string_agg(transaction_id::text, ',' order by transaction_id), '')
    from charging_session
    where tag_status = 'ACCEPTED' and stopped_at is null"
}

count() {
  tr ',' '\n' <<<"$1" | wc -l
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

charging_at_least() {
  local ids
  ids=$(active)
  [ -n "$ids" ] && [ "$(count "$ids")" -ge "$1" ]
}

healthy() {
  [ "$("${compose[@]}" ps --format '{{.Health}}' "$1")" = healthy ]
}

# Asks the readiness probe of the central system directly: the health of the container changes
# only after many failed checks.
ready() {
  "${compose[@]}" exec -T csms bash -c '
    exec 3<>/dev/tcp/127.0.0.1/8080 &&
    printf "GET /actuator/health/readiness HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n" >&3 &&
    read -r status_line <&3 &&
    [[ $status_line == *" 200 "* ]]'
}

not_ready() {
  ! ready
}

# None of the given sessions is still active.
all_stopped() {
  [ "$(query "
    select count(*) from charging_session
    where transaction_id = any (array[$1]::integer[]) and stopped_at is null")" -eq 0 ]
}

# Waits for the sessions cut by the failure to stop, then for their record and capture, which
# follow the stop, and runs the check, which looks only at what is old enough.
settle_and_check() {
  wait_until "every session cut by the failure stopped" "$settle_seconds" all_stopped "$1"
  echo "Every session cut by the failure has stopped"
  sleep 150
  "$deploy/check-invariants.sh"
}
