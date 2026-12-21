#!/usr/bin/env bash
# Starts a fresh, throwaway PostgreSQL on localhost:5432 using the Postgres binaries already installed
# (no Docker). Data lives in ./.pgdata (git-ignored). Usage: scripts/dev-db.sh [start|stop|reset]
set -euo pipefail
cd "$(dirname "$0")/.."
BIN="$(dirname "$(readlink -f "$(command -v psql)")")"
DATA="$PWD/.pgdata"
case "${1:-start}" in
  start)
    if [ ! -d "$DATA" ]; then "$BIN/initdb" -D "$DATA" -U krikbuzz --auth=trust >/dev/null; fi
    "$BIN/pg_ctl" -D "$DATA" -o "-p 5432 -k /tmp" -l "$DATA/pg.log" -w start >/dev/null
    "$BIN/createdb" -h localhost -p 5432 -U krikbuzz krikbuzz 2>/dev/null || true
    echo "Postgres ready on localhost:5432 (db/user krikbuzz). Stop with: scripts/dev-db.sh stop" ;;
  stop)  "$BIN/pg_ctl" -D "$DATA" stop ;;
  reset) "$BIN/pg_ctl" -D "$DATA" stop 2>/dev/null || true; rm -rf "$DATA"; echo "Data removed." ;;
esac
