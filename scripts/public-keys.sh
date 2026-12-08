#!/usr/bin/env bash
#
# Lists, adds or removes the public keys the API on Heroku accepts tokens
# from. They are held one after another in its TOKEN_PUBLIC_KEY setting.
#
#   scripts/public-keys.sh list
#   scripts/public-keys.sh add ~/funding-api-key/token-public.pem
#   scripts/public-keys.sh remove <fingerprint>
#
# Each key is shown by its fingerprint: the first 16 characters of the
# SHA-256 of the key. scripts/create-key.sh prints the fingerprint of a new
# key, and "list" prints those of the keys the API has now.
#
# A wrong TOKEN_PUBLIC_KEY stops the API starting when Heroku restarts it,
# so every key is checked before the setting is changed, and the last key
# can never be removed. Removing a key stops every token signed with its
# private key at once.
#
# Set HEROKU_APP_NAME for an app other than govuk-business-funding-data.
#
# Uses the Heroku CLI, signed in as someone who can change the app's
# settings, and openssl.

set -euo pipefail

app="${HEROKU_APP_NAME:-govuk-business-funding-data}"

fail() {
  echo "$1" >&2
  exit 1
}

usage() {
  fail "Usage: scripts/public-keys.sh list | add <public key file> | remove <fingerprint>"
}

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# Splits the PEM file given into one file per key in $work/keys, checks each
# is an RSA public key, and sets key_count.
split_keys() {
  rm -rf "$work/keys"
  mkdir "$work/keys"
  awk -v dir="$work/keys" '
    /-----BEGIN PUBLIC KEY-----/ { n++; file = sprintf("%s/%03d.pem", dir, n) }
    file { print > file }
    /-----END PUBLIC KEY-----/ { close(file); file = "" }
  ' "$1"
  key_count=0
  for key in "$work"/keys/*.pem; do
    [ -e "$key" ] || continue
    openssl rsa -pubin -in "$key" -noout 2>/dev/null || fail "Key $((key_count + 1)) is not an RSA public key in PEM format"
    key_count=$((key_count + 1))
  done
}

fingerprint() {
  openssl pkey -pubin -in "$1" -outform DER | openssl dgst -sha256 -r | cut -c1-16
}

# Reads the app's keys into $work/keys. A line break written out as \n is
# turned back into a real one.
read_current_keys() {
  heroku config:get TOKEN_PUBLIC_KEY -a "$app" | sed 's/\\n/\n/g' > "$work/current.pem"
  split_keys "$work/current.pem"
  [ "$key_count" -gt 0 ] || fail "TOKEN_PUBLIC_KEY on $app has no keys in PEM format, so it has not been changed"
}

list_keys() {
  for key in "$work"/keys/*.pem; do
    fingerprint "$key"
  done
}

# Writes the keys in $work/keys back to the app as one setting, after
# checking them again as a whole.
save_keys() {
  cat "$work"/keys/*.pem > "$work/new-value.pem"
  split_keys "$work/new-value.pem"
  [ "$key_count" -gt 0 ] || fail "There must be at least one key"
  heroku config:set TOKEN_PUBLIC_KEY="$(cat "$work/new-value.pem")" -a "$app" >/dev/null
  echo "TOKEN_PUBLIC_KEY on $app now has these keys. Heroku restarts the API to pick them up:"
  list_keys
}

case "${1:-}" in
  list)
    [ $# -eq 1 ] || usage
    read_current_keys
    list_keys
    ;;

  add)
    [ $# -eq 2 ] || usage
    [ -f "$2" ] || fail "There is no file called $2"
    ! grep -q "PRIVATE KEY" "$2" || fail "$2 is a private key. Give the public key, token-public.pem"
    split_keys "$2"
    [ "$key_count" -eq 1 ] || fail "$2 must hold exactly one public key"
    cp "$work/keys/001.pem" "$work/added.pem"
    added="$(fingerprint "$work/added.pem")"

    read_current_keys
    for key in "$work"/keys/*.pem; do
      [ "$(fingerprint "$key")" != "$added" ] || fail "$app already has the key $added"
    done
    cp "$work/added.pem" "$work/keys/999.pem"
    save_keys
    ;;

  remove)
    [ $# -eq 2 ] || usage
    read_current_keys
    found=false
    for key in "$work"/keys/*.pem; do
      if [ "$(fingerprint "$key")" = "$2" ]; then
        rm "$key"
        found=true
      fi
    done
    [ "$found" = true ] || fail "$app has no key with the fingerprint $2. Run: scripts/public-keys.sh list"
    compgen -G "$work/keys/*.pem" >/dev/null || fail "That is the only key, so it cannot be removed. Add another first"
    save_keys
    ;;

  *) usage ;;
esac
