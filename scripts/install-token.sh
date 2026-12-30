#!/usr/bin/env bash
#
# Issues a token for a client of the API and puts it straight into the
# client's Heroku settings, so that nobody sees it. The client is given the
# API's address in the same change, so it never has a token for one API and
# the address of another. It is run by the "Issue a token" workflow
# (.github/workflows/issue-token.yml), which gives it:
#
#   CLIENT             the client, which must be on the list below
#   DAYS               how many days the token lasts
#   TOKEN_PRIVATE_KEY  the private key that tokens are signed with
#   HEROKU_API_KEY     a Heroku key that can change the client's settings
#   FUNDING_API_URL    where the API runs, for example https://example.herokuapp.com
#   FUNDING_ADMIN_APP  the staff website's Heroku app, when it is the client
#
# The token is checked against the API before the client is given it. A token
# signed with the wrong key would stop the client reading schemes.
#
# The client decides the role. The staff website is given the role that
# changes schemes, and the funding validator one that records that a page has
# not changed. The workflow signs their tokens with a key of its own: the API
# accepts those roles from no other key.
#
# Uses openssl, curl and jq.

set -euo pipefail

fail() {
  echo "$1" >&2
  exit 1
}

for name in CLIENT DAYS TOKEN_PRIVATE_KEY HEROKU_API_KEY FUNDING_API_URL; do
  [ -n "${!name:-}" ] || fail "$name is not set"
done

# Where each client keeps its token: its Heroku app, the name of the setting
# that holds the token, and the name of the setting that holds the API's
# address. Also the role its token carries. Add a client here, by pull
# request, before it is given a token.
case "$CLIENT" in
  find-funding)
    heroku_app="govuk-business-finding-funding"
    token_setting="FUNDING_API_TOKEN"
    url_setting="FUNDING_API_URL"
    role="FUNDING_DATA__RO"
    ;;
  funding-validator)
    # It reads what a scheme is, the allowed values and the published schemes,
    # and records which of their pages have not changed. It can change nothing
    # else.
    heroku_app="bus-find-funding-validator"
    token_setting="FUNDING_DATA_API_TOKEN"
    url_setting="FUNDING_DATA_API_ADDRESS"
    role="FUNDING_DATA__PAGE_UNCHANGED__RW"
    ;;
  funding-admin)
    # The staff website. Its app's name is a variable of the "write-tokens"
    # environment in GitHub, so that renaming the app needs no change here.
    [ -n "${FUNDING_ADMIN_APP:-}" ] || fail "FUNDING_ADMIN_APP is not set. It is the name of the staff website's Heroku app"
    [[ "$FUNDING_ADMIN_APP" =~ ^[a-z][a-z0-9-]{1,28}[a-z0-9]$ ]] || fail "FUNDING_ADMIN_APP is not the name of a Heroku app"
    heroku_app="$FUNDING_ADMIN_APP"
    token_setting="FUNDING_API_TOKEN"
    url_setting="FUNDING_API_URL"
    role="FUNDING_DATA__RW"
    ;;
  *) fail "There is no client called $CLIENT. The clients are listed in scripts/install-token.sh" ;;
esac

# The token and the Heroku key are only sent over HTTPS. This computer's own
# address is allowed as well, for testing this script.
api="${FUNDING_API_URL%/}"
heroku_api="${HEROKU_API_URL:-https://api.heroku.com}"
heroku_api="${heroku_api%/}"
secure='^(https://|http://(localhost|127\.0\.0\.1)(:|/|$))'
[[ "$api" =~ $secure ]] || fail "FUNDING_API_URL must start with https://"
[[ "$heroku_api" =~ $secure ]] || fail "HEROKU_API_URL must start with https://"

# The key and the token are held in files only this user can read, which are
# removed when the script ends. They are never put on a command line, which
# other users of a computer can see.
umask 077
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

printf '%s\n' "$TOKEN_PRIVATE_KEY" > "$work/private.pem"
token="$("$(dirname "$0")/issue-token.sh" --client "$CLIENT" --key "$work/private.pem" --days "$DAYS" --role "$role")"

# Tells GitHub Actions to hide the token, should anything print it.
[ -z "${GITHUB_ACTIONS:-}" ] || echo "::add-mask::$token"

printf 'Authorization: Bearer %s\n' "$token" > "$work/token-header"
printf 'Authorization: Bearer %s\n' "$HEROKU_API_KEY" > "$work/heroku-header"

status="$(curl --silent --output /dev/null --write-out '%{http_code}' --max-time 30 \
  --header @"$work/token-header" "$api/v1/schemes")" ||
  fail "Could not reach the API at $api, so the client has not been given the token"
if [ "$status" != 200 ] && [ "$role" != FUNDING_DATA__RO ]; then
  fail "The API at $api answered the new token with status $status, so the client has not been given it. Check that the private key matches one of the API's public keys, and that TOKEN_WRITE_KEYS allows the key: scripts/public-keys.sh list"
fi
[ "$status" = 200 ] ||
  fail "The API at $api answered the new token with status $status, so the client has not been given it. Check that TOKEN_PRIVATE_KEY matches the API's TOKEN_PUBLIC_KEY"

# Both settings change in one request, so the client restarts once, with a
# token and an address that belong together. Heroku's answer lists every
# setting of the app, so it is thrown away.
printf '%s' "$token" | jq --raw-input --slurp \
  --arg token_name "$token_setting" --arg url_name "$url_setting" --arg url "$api" \
  '{($token_name): ., ($url_name): $url}' > "$work/settings.json"
status="$(curl --silent --output /dev/null --write-out '%{http_code}' --max-time 30 --request PATCH \
  --header 'Accept: application/vnd.heroku+json; version=3' \
  --header 'Content-Type: application/json' \
  --header @"$work/heroku-header" \
  --data-binary @"$work/settings.json" \
  "$heroku_api/apps/$heroku_app/config-vars")" ||
  fail "Could not reach Heroku, so the client has not been given the token"
[ "$status" = 200 ] ||
  fail "Heroku answered with status $status, so the client has not been given the token. Check that HEROKU_API_KEY can change the settings of $heroku_app"

# When the token expires and its identifier, read from the token itself.
# Neither is secret.
claims="$(printf '%s' "$token" | cut -d . -f 2 | tr '_-' '/+')"
while [ $((${#claims} % 4)) -ne 0 ]; do claims="$claims="; done
claims="$(printf '%s' "$claims" | openssl base64 -d -A)"
expires="$(printf '%s' "$claims" | jq --raw-output '.exp | todate | .[0:10]')"
token_id="$(printf '%s' "$claims" | jq --raw-output '.jti')"

summary="A token for $CLIENT with the role $role is now in $token_setting on $heroku_app, and $url_setting is $api. Heroku restarts $heroku_app to pick them up. The token expires on $expires, so issue the next one before then. The token it replaced still works until its own expiry. Token identifier: $token_id"
echo "$summary"
[ -z "${GITHUB_STEP_SUMMARY:-}" ] || echo "$summary" >> "$GITHUB_STEP_SUMMARY"
