#!/usr/bin/env bash
# Checks the API on a running `sim` profile with the tokens of the two demo clients of Keycloak
# (docs/adr/0029): the viewer reads the stations but may not send a command, and the operator
# starts a charge on a simulated charge point and stops it again (docs/adr/0030).
#
#   docker compose -f deploy/docker-compose.yml --profile sim up --detach --wait
#   deploy/check-api.sh [seconds to find a charge point that takes the start]
set -euo pipefail

wait_seconds=${1:-180}
api=http://localhost:8080/api/v1
token_url=http://localhost:8180/realms/chargehub/protocol/openid-connect/token
# Longer than the OCPP call timeout, so a command is never given up while the station may still
# answer.
answer_seconds=45

# The client secrets come from the environment or, like docker compose does, from deploy/.env.
env_file="$(dirname "$0")/.env"
secret() {
  local value=${!1:-}
  if [ -z "$value" ] && [ -f "$env_file" ]; then
    value=$(sed -n "s/^$1=//p" "$env_file" | tr -d '\r')
  fi
  if [ -z "$value" ]; then
    echo "$1 is neither in the environment nor in $env_file" >&2
    exit 1
  fi
  printf '%s' "$value"
}

token() {
  curl -sSf "$token_url" \
    -d grant_type=client_credentials -d "client_id=$1" --data-urlencode "client_secret=$2" |
    sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

# The answers are small and flat enough to read one field without a JSON tool, which keeps the
# check runnable in Git Bash on Windows.
field() {
  sed -n "s/.*\"$1\":\"\\{0,1\\}\\([^\",}]*\\).*/\\1/p" | head -n 1
}

# Prints the HTTP status, and the body to the file of the third argument.
call() {
  curl -sS -o "$3" -w '%{http_code}' -X "$1" "$api$2" \
    -H "Authorization: Bearer $access" -H 'Content-Type: application/json' "${@:4}"
}

# Prints how the command ended, or PENDING when the station did not answer in time.
command_outcome() {
  local deadline=$((SECONDS + answer_seconds)) status
  while :; do
    status=$(curl -sSf "$api/commands/$1" -H "Authorization: Bearer $access" | field status)
    if [ "$status" != PENDING ] || [ "$SECONDS" -ge "$deadline" ]; then
      echo "$status"
      return
    fi
    sleep 1
  done
}

body=$(mktemp)
trap 'rm -f "$body"' EXIT

access=$(token demo-viewer "$(secret DEMO_VIEWER_SECRET)")
status=$(call GET '/stations?limit=1' "$body")
if [ "$status" != 200 ]; then
  echo "The viewer got $status reading the stations, not 200" >&2
  exit 1
fi
status=$(call POST /stations/SIM-0001/remote-start "$body" -d '{"idTag":"DEMO-0001"}')
if [ "$status" != 403 ]; then
  echo "The viewer got $status asking for a remote start, not 403" >&2
  exit 1
fi
echo "The viewer reads the stations and is refused a remote start with 403"

access=$(token demo-operator "$(secret DEMO_OPERATOR_SECRET)")

# A simulated charge point takes a remote start only between two of its own sessions, so the
# operator asks one after the other until one of them takes it. Only the tags with the card that
# is authorized are used, or the declined card would stop the charge before the operator does.
started=''
deadline=$((SECONDS + wait_seconds))
while [ -z "$started" ] && [ "$SECONDS" -lt "$deadline" ]; do
  for n in $(seq -w 1 90); do
    # A station that is still answering another command is refused with 409: try the next.
    status=$(call POST "/stations/SIM-00$n/remote-start" "$body" -d "{\"idTag\":\"DEMO-00$n\"}")
    [ "$status" = 202 ] || continue
    if [ "$(command_outcome "$(field id <"$body")")" = ACCEPTED ]; then
      started=SIM-00$n
      break
    fi
    [ "$SECONDS" -lt "$deadline" ] || break
  done
done
if [ -z "$started" ]; then
  echo "No charge point accepted a remote start in $wait_seconds seconds" >&2
  exit 1
fi
echo "Charge point $started accepted a remote start"

session=''
for _ in $(seq 1 30); do
  call GET "/sessions?stationId=$started&state=ACTIVE&limit=1" "$body" >/dev/null
  session=$(grep -o '"id":[0-9]*' "$body" | head -n 1 | cut -d: -f2 || true)
  [ -z "$session" ] || break
  sleep 1
done
if [ -z "$session" ]; then
  echo "Charge point $started accepted the start but reported no active session" >&2
  exit 1
fi

status=$(call POST "/sessions/$session/remote-stop" "$body")
if [ "$status" != 202 ]; then
  echo "The operator got $status asking to stop session $session, not 202" >&2
  exit 1
fi
outcome=$(command_outcome "$(field id <"$body")")
if [ "$outcome" != ACCEPTED ]; then
  echo "The remote stop of session $session ended $outcome, not ACCEPTED" >&2
  exit 1
fi

for _ in $(seq 1 30); do
  call GET "/sessions/$session" "$body" >/dev/null
  [ "$(field state <"$body")" = COMPLETED ] && break
  sleep 1
done
if [ "$(field state <"$body")" != COMPLETED ] || [ "$(field reason <"$body")" != REMOTE ]; then
  echo "Session $session did not complete with the reason REMOTE after the remote stop" >&2
  exit 1
fi
echo "The operator stopped session $session remotely, and it completed with the reason REMOTE"
