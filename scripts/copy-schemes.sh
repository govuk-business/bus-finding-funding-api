#!/usr/bin/env bash
#
# Copies the funding schemes from one database to another, replacing the
# schemes in the target. For giving this API the same schemes as the
# TypeScript API while both exist:
#
#   SOURCE_DATABASE_URL=postgres://... TARGET_DATABASE_URL=postgres://... scripts/copy-schemes.sh
#
# The target must already have its tables: run the release step first. Only
# the schemes and their details and lists are copied, not the fixed lists,
# which the migrations fill. Each scheme that is new or has changed is recorded
# in the target's history as loaded.
#
# Uses Docker, for the same version of the Postgres tools as the database.
# For a database on this computer, use host.docker.internal as its host.

set -euo pipefail

: "${SOURCE_DATABASE_URL:?SOURCE_DATABASE_URL is not set}"
: "${TARGET_DATABASE_URL:?TARGET_DATABASE_URL is not set}"

tables=(schemes loan_details grant_details equity_details scheme_sectors scheme_purposes scheme_areas
  scheme_business_stages scheme_legal_structures scheme_spend_types scheme_eligibility)

table_args=()
for table in "${tables[@]}"; do table_args+=(--table "$table"); done

postgres() {
  docker run --rm --interactive --env SOURCE_DATABASE_URL --env TARGET_DATABASE_URL postgres:18 "$@"
}

# Takes the name of the setting that holds the address, not the address itself. An address has a password
# in it, and anything on a command line can be seen by other users of this computer.
count_schemes() {
  postgres sh -c 'psql --no-psqlrc --tuples-only --no-align --command "select count(*) from schemes" "$(printenv "$1")"' sh "$1"
}

source_count="$(count_schemes SOURCE_DATABASE_URL)"
if [ "$source_count" -eq 0 ]; then
  echo "The source has no schemes, so nothing was copied and the target is unchanged" >&2
  exit 1
fi

# The schemes are public, but the files are still removed when the script ends.
dump="$(mktemp)"
trap 'rm -f "$dump" "$dump.log"' EXIT

# Postgres's own copy format. Each table arrives as one statement, so text with line breaks is kept, and a
# scheme can be replaced by one that comes later in the table.
#
# pg_dump always warns that the schemes table refers to itself, and that the copy might not load. It does
# load, for the reason above, so what pg_dump says is only shown if it fails.
if ! postgres sh -c 'pg_dump --data-only "$@" "$SOURCE_DATABASE_URL"' sh "${table_args[@]}" > "$dump" 2> "$dump.log"; then
  cat "$dump.log" >&2
  exit 1
fi

# One transaction, so the target is never left half copied.
{
  echo "begin;"
  # Nothing else can change a scheme until the copy is done. Schemes can still be read. The function below
  # takes the same lock, but too late to stop a scheme being added while the copy deletes and loads.
  echo "lock table public.schemes in exclusive mode;"
  echo "delete from schemes;"
  cat "$dump"
  # The copy clears the search path, so the schema is named.
  echo "select public.record_loaded_schemes();"
  echo "commit;"
} | postgres sh -c 'psql --no-psqlrc --quiet --output /dev/null --set ON_ERROR_STOP=1 "$TARGET_DATABASE_URL"'

target_count="$(count_schemes TARGET_DATABASE_URL)"
if [ "$target_count" -ne "$source_count" ]; then
  echo "The source has $source_count schemes but the target now has $target_count. Check both databases" >&2
  exit 1
fi
echo "$target_count schemes copied"
