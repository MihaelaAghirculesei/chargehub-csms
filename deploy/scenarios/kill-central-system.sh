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
# shellcheck source=deploy/scenarios/lib.sh
source "$(dirname "$0")/lib.sh"

wait_until "$charging sessions charging" 300 charging_at_least "$charging"
cut=$(active)
echo "Killing the central system while $(count "$cut") sessions charge"
"${compose[@]}" kill csms
sleep "$down_seconds"
"${compose[@]}" start csms
wait_until "healthy again" 180 healthy csms
echo "The central system is up again"

settle_and_check "$cut"
