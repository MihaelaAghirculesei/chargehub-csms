#!/usr/bin/env bash
# Checks that the central system lost and doubled nothing, on a running `sim` or `chaos` profile
# (docs/adr/0033). It compares the database with what the two sides saw, as their logs say:
#
#   - every transaction a charge point got an id for is stored, and every one whose stop the
#     central system answered is stopped
#   - every accepted session that stopped has exactly one charge detail record
#   - every payment intent the provider holds or took belongs to one session payment, in the same
#     state and for the same amount: a second capture for a session would be an intent of none
#   - no hold is left on a card well after its session stopped
#
# Run it after a failure scenario, once the central system is up again. The logs must cover the
# whole life of the database: on a stack started from an empty volume, and with simulators that
# were restarted, never recreated.
#
#   deploy/check-invariants.sh
set -euo pipefail

# What happens on another thread after an answer, a record after its stop and a capture after its
# record, has this long to happen.
settle=30
compose=(docker compose -f "$(dirname "$0")/docker-compose.yml" --profile sim --profile chaos)

query() {
  "${compose[@]}" exec -T postgres psql -U csms -d csms -tA -v ON_ERROR_STOP=1 -c "$1"
}

# The logs of the charge point simulators that run, `simulator` or `simulator-chaos`.
charge_point_logs() {
  local services
  services=$("${compose[@]}" ps --services | grep '^simulator' || true)
  if [ -z "$services" ]; then
    echo "No charge point simulator is running" >&2
    exit 1
  fi
  # shellcheck disable=SC2086 # one word per service
  "${compose[@]}" logs --no-log-prefix "$@" $services
}

# Comma separated, for an SQL array; 0 stands for none, as no transaction has that id.
transactions() {
  charge_point_logs | grep -oE "$1 transaction [0-9]+" | grep -oE '[0-9]+$' | sort -un |
    paste -sd, - | sed 's/^$/0/'
}

# The last state of each intent the provider answered for, as SQL rows, up to the given time.
intents() {
  "${compose[@]}" logs --no-log-prefix "$@" payment-simulator |
    grep -oE 'Payment intent pi_[A-Za-z0-9]+ is [A-Z_]+, held [0-9]+, received [0-9]+' |
    awk '{ sub(/,$/, "", $5); state[$3] = $5; received[$3] = $9 }
         END { for (id in state) printf "(%s%s%s,%s%s%s,%s),", q, id, q, q, state[id], q, received[id] }' \
      q="'" | sed 's/,$//'
}

failed=0
check() {
  local found
  found=$(query "$2")
  if [ -n "$found" ]; then
    echo "$1: $found" >&2
    failed=1
  fi
}

got=$(transactions got)
ended=$(transactions ended)
now=$(intents)
# A log line that changed its wording would make every check below pass on nothing.
if [ "$got" = 0 ] || [ "$ended" = 0 ] || [ -z "$now" ]; then
  echo "Read no transaction or no payment intent from the logs of the simulators" >&2
  exit 1
fi
check "Transactions a charge point got an id for, not stored" "
  select string_agg(t::text, ' ' order by t)
  from unnest(array[$got]) t
  where t <> 0 and not exists (select from charging_session s where s.transaction_id = t)"
check "Transactions whose stop was answered, not stopped" "
  select string_agg(s.transaction_id::text, ' ' order by s.transaction_id)
  from charging_session s
  where s.transaction_id = any (array[$ended]) and s.stopped_at is null"

check "Accepted sessions stopped over $settle s ago without a charge detail record" "
  select string_agg(s.transaction_id::text, ' ' order by s.transaction_id)
  from charging_session s
  where s.tag_status = 'ACCEPTED'
    and s.stop_received_at < now() - interval '$settle seconds'
    and not exists (select from charge_detail_record r where r.transaction_id = s.transaction_id)"
check "Sessions with more than one charge detail record" "
  select string_agg(transaction_id::text, ' ' order by transaction_id)
  from (select transaction_id from charge_detail_record group by transaction_id
        having count(*) > 1) doubled"

# The state of each intent $settle seconds ago: the central system has written it down by now.
settled=$(intents --until "${settle}s")
if [ -n "$settled" ]; then
  check "Payment intents of no session payment" "
    select string_agg(i.id, ' ' order by i.id)
    from (values $settled) i (id, state, received)
    where not exists (select from session_payment p where p.payment_id = i.id)"
  check "Payment intents taken or given back that the central system does not know of" "
    select string_agg(i.id || ' ' || i.state || ' ' || coalesce(p.status, 'none'), ', ' order by i.id)
    from (values $settled) i (id, state, received)
    left join session_payment p on p.payment_id = i.id
    where (i.state = 'SUCCEEDED'
           and (p.status is distinct from 'CAPTURED' or p.captured_cents <> i.received))
       or (i.state = 'CANCELED' and p.status is distinct from 'RELEASED')"
fi

# The other way round, every payment the central system wrote down as taken or given back over
# $settle seconds ago must be so at the provider now.
check "Session payments the provider did not take or give back" "
  select string_agg(p.transaction_id::text || ' ' || p.status, ', ' order by p.transaction_id)
  from session_payment p
  left join (values $now) i (id, state, received) on i.id = p.payment_id
  where p.updated_at < now() - interval '$settle seconds'
    and ((p.status = 'CAPTURED'
          and (i.state is distinct from 'SUCCEEDED' or i.received <> p.captured_cents))
         or (p.status = 'RELEASED' and i.state is distinct from 'CANCELED'))"

check "Holds left on a card over $((settle * 4)) s after their session stopped" "
  select string_agg(p.transaction_id::text, ' ' order by p.transaction_id)
  from session_payment p
  join charging_session s on s.transaction_id = p.transaction_id
  where p.status = 'AUTHORIZED'
    and s.stop_received_at < now() - interval '$((settle * 4)) seconds'"

if [ "$failed" -ne 0 ]; then
  exit 1
fi
echo "No transaction lost, one record for each stopped session, every payment the same on both sides"
