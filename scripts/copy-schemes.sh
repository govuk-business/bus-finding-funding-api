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
# which the migrations fill.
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

{
  # One transaction, so the target is never left half copied.
  echo "begin;"
  echo "delete from schemes;"
  postgres sh -c 'pg_dump --data-only --column-inserts "$@" "$SOURCE_DATABASE_URL"' sh "${table_args[@]}" |
    grep '^INSERT INTO'
  echo "commit;"
} | postgres sh -c 'psql --quiet --set ON_ERROR_STOP=1 "$TARGET_DATABASE_URL"'

postgres sh -c 'psql --tuples-only --command "select count(*) || '"' schemes copied'"' from schemes" "$TARGET_DATABASE_URL"'
