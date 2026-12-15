#!/usr/bin/env bash
#
# Gives you a token for calling the API yourself, in one step:
#
#   scripts/local-token.sh                  # for the API on this laptop
#   scripts/local-token.sh --env heroku     # for the API on Heroku, with your own key
#
# It prints the token, and also saves it where the requests in http/ read it
# (http/http-client.private.env.json, which git ignores), so IntelliJ's HTTP
# Client sends it with every request.
#
# Options:
#   --env local|heroku  which API the token is for. local unless given
#   --days N            how many days it lasts, 1 unless given. Keep it short
#   --client NAME       who the token says it is for. Your user name unless given
#   --key FILE          the private key to sign with. For local, local/token-private.pem;
#                       for heroku, ~/.funding-api-key/token-private.pem
#   --copy              also copy the token to the clipboard
#   --write             give the token the role that changes schemes. For the API
#                       on this laptop only, started with your key on its list of
#                       write keys:
#                       export TOKEN_WRITE_KEYS="$(scripts/public-keys.sh fingerprint local/token-public.pem)"
#
# For local, it makes the key pair first if there is none. The API on this
# laptop must be started with the matching public key, as docs/getting-started.md
# shows. For heroku, your public key must already be on the API: see "Call the
# API on Heroku from the command line" in README.md.
#
# A token is only signed by a key on this laptop. The keys that sign tokens for
# Find funding and for the staff website are never needed. On Heroku your own
# key can read and cannot change anything, so --write is refused for heroku.
#
# Uses openssl and jq.

set -euo pipefail

cd "$(dirname "$0")/.."

env="local"
days=1
client="$(id -un | tr -c 'A-Za-z0-9_.\n-' '-')"
key=""
copy=false
role="FUNDING_DATA__RO"

fail() {
  echo "$1" >&2
  exit 1
}

while [ $# -gt 0 ]; do
  case "$1" in
    --copy) copy=true; shift; continue ;;
    --write) role="FUNDING_DATA__RW"; shift; continue ;;
    --env | --days | --client | --key) [ $# -ge 2 ] || fail "$1 needs a value" ;;
    *) fail "Unknown option: $1. See the top of scripts/local-token.sh" ;;
  esac
  case "$1" in
    --env) env="$2" ;;
    --days) days="$2" ;;
    --client) client="$2" ;;
    --key) key="$2" ;;
  esac
  shift 2
done

case "$env" in
  local)
    key="${key:-local/token-private.pem}"
    if [ ! -e "$key" ] && [ "$key" = local/token-private.pem ]; then
      echo "There is no key pair on this laptop yet, so making one." >&2
      scripts/create-key.sh >&2
      echo "Start the API with this key: export TOKEN_PUBLIC_KEY=\"\$(cat local/token-public.pem)\" before ./gradlew bootRun. An API already running has the old key and will refuse the token." >&2
    fi
    ;;
  heroku)
    [ "$role" = FUNDING_DATA__RO ] || fail "A developer's key cannot change schemes on Heroku, so --write is for the API on this laptop only"
    key="${key:-$HOME/.funding-api-key/token-private.pem}"
    [ -e "$key" ] || fail "There is no key at $key. To get one, see \"Call the API on Heroku from the command line\" in README.md"
    ;;
  *) fail "--env must be local or heroku" ;;
esac

token="$(scripts/issue-token.sh --client "$client" --days "$days" --key "$key" --role "$role")"

# Saved for IntelliJ's HTTP Client, beside the values in http/http-client.env.json.
# Only this user can read the file, and git ignores it.
saved="http/http-client.private.env.json"
umask 077
[ -s "$saved" ] || echo '{}' > "$saved"
jq --arg env "$env" --arg token "$token" '.[$env].token = $token' "$saved" > "$saved.new"
mv "$saved.new" "$saved"
chmod 600 "$saved"

if [ "$copy" = true ]; then
  if command -v pbcopy >/dev/null; then
    printf '%s' "$token" | pbcopy
  elif command -v wl-copy >/dev/null; then
    printf '%s' "$token" | wl-copy
  elif command -v xclip >/dev/null; then
    printf '%s' "$token" | xclip -selection clipboard
  else
    echo "No clipboard tool found, so the token was not copied." >&2
  fi
fi

echo "Token for the $env API saved in $saved, for the requests in http/. It lasts $days day(s)." >&2
echo "$token"
