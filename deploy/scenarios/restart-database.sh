#!/usr/bin/env bash
# Stops the database while charge points are charging, starts it again, and checks that nothing
# was lost or doubled (docs/adr/0033). The central system keeps running: it must report not ready
# while the database is away, and finish on its own, without a restart, the work that failed
# meanwhile (docs/adr/0034).
#
#   docker compose -f deploy/docker-compose.yml --profile sim up --detach --wait
#   deploy/scenarios/restart-database.sh [sessions charging before the stop] [seconds down]
set -euo pipefail

charging=${1:-20}
down_seconds=${2:-30}
# shellcheck source=deploy/scenarios/lib.sh
source "$(dirname "$0")/lib.sh"

wait_until "$charging sessions charging" 300 charging_at_least "$charging"
cut=$(active)
echo "Stopping the database while $(count "$cut") sessions charge"
"${compose[@]}" stop postgres
wait_until "reported not ready without the database" 60 not_ready
echo "The central system reports not ready"
sleep "$down_seconds"
"${compose[@]}" start postgres
wait_until "the database healthy again" 120 healthy postgres
wait_until "ready again" 120 ready
echo "The database is back and the central system is ready again"

settle_and_check "$cut"
