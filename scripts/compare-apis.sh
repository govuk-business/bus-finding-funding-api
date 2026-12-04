#!/usr/bin/env bash
#
# Checks that this API publishes exactly what the TypeScript API it replaces
# publishes. It asks both for the list of schemes, the list with each filter,
# and every scheme by its identifier, and reports any difference in the JSON.
#
#   CURRENT_API_URL=https://current.example NEW_API_URL=https://new.example \
#   CURRENT_API_TOKEN=... NEW_API_TOKEN=... scripts/compare-apis.sh
#
# Leave a token out if that API needs none, as when it runs locally. Both
# must hold the same schemes. Exits with status 1 if anything differs.
#
# Uses curl, jq and diff.

set -euo pipefail

: "${CURRENT_API_URL:?CURRENT_API_URL is not set}"
: "${NEW_API_URL:?NEW_API_URL is not set}"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# Fetches a path from one API, with its token if it has one, and writes the
# JSON with its properties in a fixed order, so only real differences show.
fetch() {
  local base="$1" token="$2" path="$3" out="$4"
  local -a options=(--silent --show-error --max-time 30 --header "Accept: application/json")
  [ -n "$token" ] && options+=(--header "Authorization: Bearer $token")

  curl "${options[@]}" "$base$path" | jq --sort-keys . >"$out"
}

checked=0
different=0

compare() {
  local path="$1"
  fetch "$CURRENT_API_URL" "${CURRENT_API_TOKEN:-}" "$path" "$work/current.json"
  fetch "$NEW_API_URL" "${NEW_API_TOKEN:-}" "$path" "$work/new.json"
  checked=$((checked + 1))

  if ! diff "$work/current.json" "$work/new.json" >"$work/diff.txt"; then
    different=$((different + 1))
    echo "DIFFERENT: $path"
    # The first 40 lines of the difference, indented.
    sed -n '1,40s/^/    /p' "$work/diff.txt"
  fi
}

# Both must send a list of schemes before anything is compared. Two refusals
# would otherwise look like two APIs that agree.
for api in current new; do
  if [ "$api" = current ]; then
    fetch "$CURRENT_API_URL" "${CURRENT_API_TOKEN:-}" "/v1/schemes" "$work/$api-list.json"
  else
    fetch "$NEW_API_URL" "${NEW_API_TOKEN:-}" "/v1/schemes" "$work/$api-list.json"
  fi
  if [ -z "$(jq -r '.count // empty' "$work/$api-list.json")" ]; then
    echo "The $api API did not send a list of schemes. Check its address and token. It sent:"
    cat "$work/$api-list.json"
    exit 1
  fi
done

count="$(jq -r '.count' "$work/current-list.json")"
jq -r '.schemes[].id' "$work/current-list.json" >"$work/ids.txt"

compare "/v1/schemes"

for query in "type=loan" "type=grant" "type=equity" "type=loan&type=grant" \
  "sector=manufacturing" "sector=retail&sector=hospitality" "purpose=equipment" "purpose=premises" \
  "type=grant&sector=manufacturing&purpose=equipment" "type=mortgage" "colour=blue"; do
  compare "/v1/schemes?$query"
done

while read -r id; do
  compare "/v1/schemes/$id"
done <"$work/ids.txt"

compare "/v1/schemes/no-such-scheme"

echo "Compared $checked responses for $count schemes: $different different"
[ "$different" -eq 0 ]
