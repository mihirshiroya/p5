#!/bin/sh
# Invoke inside an isolated TimescaleDB test container as the postgres user.
# The source database must be the populated postgres test database.
set -eu
export PGUSER=postgres
dump=$(mktemp)
trap 'rm -f "$dump"' EXIT
dest="cloudscale_restore_$$"
pg_dump --format=custom --file="$dump" postgres
createdb "$dest"
psql -Xv ON_ERROR_STOP=1 "$dest" -c 'CREATE EXTENSION IF NOT EXISTS timescaledb; SELECT timescaledb_pre_restore();'
pg_restore --exit-on-error -d "$dest" "$dump"
psql -Xv ON_ERROR_STOP=1 "$dest" -c 'SELECT timescaledb_post_restore();'
for table in organization workload telemetry audit recommendation; do
  query="SELECT count(*) FROM $table"
  expected=$(psql -XAt postgres -c "$query")
  actual=$(psql -XAt "$dest" -c "$query")
  [ "$expected" -gt 0 ] && [ "$expected" = "$actual" ] || exit 1
  echo "$table matched $actual rows"
done
echo "Restored test database $dest"
