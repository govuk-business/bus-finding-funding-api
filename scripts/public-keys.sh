#!/usr/bin/env bash
#
# Lists, adds or removes the public keys the API on Heroku accepts tokens
# from, and says which of them can carry the role that changes schemes. The
# keys are held one after another in its TOKEN_PUBLIC_KEY setting.
#
#   scripts/public-keys.sh list
#   scripts/public-keys.sh add ~/funding-api-key/token-public.pem
#   scripts/public-keys.sh remove <fingerprint>
#   scripts/public-keys.sh allow-write <fingerprint>
#   scripts/public-keys.sh stop-write <fingerprint>
#   scripts/public-keys.sh fingerprint local/token-public.pem
#
# Each key is shown by its fingerprint: the first 16 characters of the
# SHA-256 of the key. scripts/create-key.sh prints the fingerprint of a new
# key, "list" prints those of the keys the API has now, and "fingerprint"
# prints that of a public key in a file, without calling Heroku.
#
# A wrong TOKEN_PUBLIC_KEY stops the API starting when Heroku restarts it,
# so every key is checked before the setting is changed, and the last key
# can never be removed. Removing a key stops every token signed with its
# private key at once.
#
# A token with the write role (FUNDING_DATA__RW) is accepted only from a
# key whose fingerprint is in the API's TOKEN_WRITE_KEYS setting. "list"
# marks those keys. Only the key that signs the staff website's token
# belongs there: never a developer's. "allow-write" and "stop-write" change
# the setting. A fingerprint there that is none of the API's keys also
# stops the API starting, so "remove" takes a key off that list first.
#
# Set HEROKU_APP_NAME for an app other than govuk-business-funding-data.
#
# Uses the Heroku CLI, signed in as someone who can change the app's
# settings, and openssl.

set -euo pipefail

# Text is read as plain bytes. Otherwise sed on macOS stops at a character it
# cannot read, and a key could not be removed while one was in the setting.
export LC_ALL=C

app="${HEROKU_APP_NAME:-govuk-business-funding-data}"

fail() {
  echo "$1" >&2
  exit 1
}

usage() {
  fail "Usage: scripts/public-keys.sh list | add <public key file> | remove <fingerprint> | allow-write <fingerprint> | stop-write <fingerprint> | fingerprint <public key file>"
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

# The whole SHA-256 of a key, to tell two keys with one fingerprint apart.
whole_hash() {
  openssl pkey -pubin -in "$1" -outform DER | openssl dgst -sha256 -r | cut -d' ' -f1
}

# Reads the app's keys into $work/keys. A line break written out as \n is
# turned back into a real one.
read_current_keys() {
  heroku config:get TOKEN_PUBLIC_KEY -a "$app" | sed 's/\\n/\n/g' > "$work/current.pem"
  split_keys "$work/current.pem"
  [ "$key_count" -gt 0 ] || fail "TOKEN_PUBLIC_KEY on $app has no keys in PEM format, so it has not been changed"
}

# Reads the fingerprints in the app's TOKEN_WRITE_KEYS into write_keys, one
# to a line. They can have commas, spaces, tabs or line breaks between them
# in the setting, as the API allows. Any other kind of space is taken as a
# value that is not a fingerprint, as the API takes it.
read_write_keys() {
  local setting
  setting="$(heroku config:get TOKEN_WRITE_KEYS -a "$app")"
  write_keys="$(printf '%s\n' "$setting" | tr ', \t\r\v\f' '\n\n\n\n\n\n' | lower_case | sed '/^$/d')"
  # Only commas, for example. The API does not take that to mean "none".
  only_separators=false
  if [ -z "$write_keys" ] && [[ "$setting" == *,* ]]; then
    only_separators=true
  fi
}

# The setting is read in lower case, as the API reads it, so a fingerprint
# given to this script is compared in lower case too.
lower_case() {
  tr 'A-Z' 'a-z'
}

# Nothing can write when the list is empty, and an empty name is never on it.
can_write() {
  [ -n "$1" ] && [ -n "$write_keys" ] && grep -qxF -- "$1" <<< "$write_keys"
}

has_key() {
  local key
  for key in "$work"/keys/*.pem; do
    [ "$(fingerprint "$key")" != "$1" ] || return 0
  done
  return 1
}

SOMETHING_ELSE="TOKEN_WRITE_KEYS on $app has something in it that is not a fingerprint. It is not shown here, in case it is secret. The API will not start until it is taken out. Empty the setting with: heroku config:unset TOKEN_WRITE_KEYS -a $app. Then run scripts/public-keys.sh allow-write <fingerprint> for each key that should carry the write role"

# Whether TOKEN_WRITE_KEYS has anything in it that is not a fingerprint.
holds_something_else() {
  local print
  [ "$only_separators" = false ] || return 0
  while IFS= read -r print; do
    [ -z "$print" ] || is_fingerprint "$print" || return 0
  done <<< "$write_keys"
  return 1
}

# Each key in $work/keys, with a note beside those that can carry the write
# role. Says so if TOKEN_WRITE_KEYS has anything that stops the API starting.
# A value there that is not a fingerprint is never shown, in case something
# secret was put in the wrong setting.
list_keys() {
  local key print
  for key in "$work"/keys/*.pem; do
    print="$(fingerprint "$key")"
    if can_write "$print"; then
      echo "$print  can carry the write role"
    else
      echo "$print"
    fi
  done
  # Read a line at a time, so that nothing in the setting is taken as a
  # pattern for file names.
  while IFS= read -r print; do
    [ -n "$print" ] || continue
    is_fingerprint "$print" || continue
    has_key "$print" || echo "TOKEN_WRITE_KEYS on $app names $print, which is none of these keys. The API will not start until it is taken out: scripts/public-keys.sh stop-write $print" >&2
  done <<< "$write_keys"
  if holds_something_else; then
    echo "$SOMETHING_ELSE" >&2
  fi
}

# Writes write_keys back to the app. With none left the setting is removed,
# and then no token can change a scheme.
save_write_keys() {
  local value
  value="$(printf '%s\n' "$write_keys" | sed '/^$/d' | paste -sd, -)"
  if [ -n "$value" ]; then
    heroku config:set TOKEN_WRITE_KEYS="$value" -a "$app" >/dev/null
  else
    heroku config:unset TOKEN_WRITE_KEYS -a "$app" >/dev/null
  fi
  only_separators=false
}

is_fingerprint() {
  [[ "$1" =~ ^[0-9a-f]{16}$ ]]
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
    read_write_keys
    list_keys
    ;;

  fingerprint)
    [ $# -eq 2 ] || usage
    [ -f "$2" ] || fail "There is no file called $2"
    ! grep -q "PRIVATE KEY" "$2" || fail "$2 is a private key. Give the public key, token-public.pem"
    split_keys "$2"
    [ "$key_count" -eq 1 ] || fail "$2 must hold exactly one public key"
    fingerprint "$work/keys/001.pem"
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
      [ "$(fingerprint "$key")" = "$added" ] || continue
      [ "$(whole_hash "$key")" != "$(whole_hash "$work/added.pem")" ] || fail "$app already has the key $added"
      # A fingerprint is short enough to be matched on purpose. The API
      # refuses to start with two such keys, because the list of write keys
      # names keys by fingerprint.
      fail "$2 is a different key with the same fingerprint, $added, as a key $app already has. It has not been added. Do not add it: find out where it came from"
    done
    cp "$work/added.pem" "$work/keys/999.pem"
    read_write_keys
    save_keys
    ;;

  remove)
    [ $# -eq 2 ] || usage
    wanted="$(printf '%s' "$2" | lower_case)"
    is_fingerprint "$wanted" || fail "That is not a fingerprint. Run: scripts/public-keys.sh list"
    read_current_keys
    found=false
    for key in "$work"/keys/*.pem; do
      if [ "$(fingerprint "$key")" = "$wanted" ]; then
        rm "$key"
        found=true
      fi
    done
    [ "$found" = true ] || fail "$app has no key with the fingerprint $wanted. Run: scripts/public-keys.sh list"
    compgen -G "$work/keys/*.pem" >/dev/null || fail "That is the only key, so it cannot be removed. Add another first"
    # Off the list of write keys first. The API does not start while that
    # list names a key it does not have.
    read_write_keys
    if can_write "$wanted"; then
      write_keys="$(printf '%s\n' "$write_keys" | grep -vxF -- "$wanted" || true)"
      save_write_keys
      echo "$wanted could carry the write role, so it has been taken off TOKEN_WRITE_KEYS as well."
    fi
    save_keys
    ;;

  allow-write)
    [ $# -eq 2 ] || usage
    wanted="$(printf '%s' "$2" | lower_case)"
    is_fingerprint "$wanted" || fail "That is not a fingerprint. Run: scripts/public-keys.sh list"
    read_current_keys
    has_key "$wanted" || fail "$app has no key with the fingerprint $wanted. Add the key first: scripts/public-keys.sh add <public key file>"
    read_write_keys
    ! holds_something_else || fail "$SOMETHING_ELSE"
    ! can_write "$wanted" || fail "The key $wanted can already carry the write role on $app"
    write_keys="$(printf '%s\n%s\n' "$write_keys" "$wanted")"
    save_write_keys
    echo "A token signed with the key $wanted can now change schemes on $app. Heroku restarts the API to pick this up. The keys are now:"
    list_keys
    ;;

  # The fingerprint need not be that of a key the API has.
  stop-write)
    [ $# -eq 2 ] || usage
    wanted="$(printf '%s' "$2" | lower_case)"
    is_fingerprint "$wanted" || fail "That is not a fingerprint. Run: scripts/public-keys.sh list"
    read_current_keys
    read_write_keys
    if ! can_write "$wanted"; then
      ! holds_something_else || echo "$SOMETHING_ELSE" >&2
      fail "$wanted is not on TOKEN_WRITE_KEYS on $app, so nothing has been changed. Run: scripts/public-keys.sh list"
    fi
    write_keys="$(printf '%s\n' "$write_keys" | grep -vxF -- "$wanted" || true)"
    save_write_keys
    echo "A token signed with the key $wanted can no longer change schemes on $app. Heroku restarts the API to pick this up. The keys are now:"
    list_keys
    ;;

  *) usage ;;
esac
