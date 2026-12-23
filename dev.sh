#!/usr/bin/env bash
# Local development without Docker. Usage: ./dev.sh setup | db-start | db-stop | run | test
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
PGDATA="$ROOT/.tools/pgdata"
PGPORT=5433
[ -d "$ROOT/.tools/jdk" ] && export JAVA_HOME="$ROOT/.tools/jdk"
PGBIN="$(ls -d /usr/lib/postgresql/*/bin 2>/dev/null | sort -V | tail -1 || true)"

load_env() {
  [ -f "$ROOT/.env" ] || { echo "No .env yet. Run ./dev.sh setup first." >&2; exit 1; }
  set -a; . "$ROOT/.env"; set +a
}

db_start() {
  load_env
  if [ ! -d "$PGDATA" ]; then
    mkdir -p "$ROOT/.tools"
    "$PGBIN/initdb" -D "$PGDATA" -U "$DB_USER" -E UTF8 --auth=scram-sha-256 --pwfile=<(printf '%s\n' "$DB_PASSWORD") >/dev/null
  fi
  "$PGBIN/pg_ctl" -D "$PGDATA" status >/dev/null 2>&1 ||
    "$PGBIN/pg_ctl" -D "$PGDATA" -w -l "$ROOT/.tools/postgres.log" \
      -o "-p $PGPORT -c listen_addresses=localhost -c unix_socket_directories=''" start >/dev/null
  for db in krikbuzz krikbuzz_test; do
    PGPASSWORD="$DB_PASSWORD" "$PGBIN/psql" -h localhost -p $PGPORT -U "$DB_USER" -d postgres -tAc \
      "SELECT 1 FROM pg_database WHERE datname='$db'" | grep -q 1 ||
      PGPASSWORD="$DB_PASSWORD" "$PGBIN/createdb" -h localhost -p $PGPORT -U "$DB_USER" "$db"
  done
  echo "PostgreSQL is ready on localhost:$PGPORT"
}

case "${1:-}" in
  setup)
    [ -f "$ROOT/.env" ] && { echo ".env already exists; leaving it alone."; exit 0; }
    umask 077
    sed -e "s|^DB_PASSWORD=.*|DB_PASSWORD=$(openssl rand -hex 16)|" \
        -e "s|^JWT_SECRET=.*|JWT_SECRET=$(openssl rand -hex 32)|" \
        -e "s|^ADMIN_EMAIL=.*|ADMIN_EMAIL=admin@krikbuzz.local|" \
        -e "s|^ADMIN_PASSWORD=.*|ADMIN_PASSWORD=$(openssl rand -hex 12)|" "$ROOT/.env.example" > "$ROOT/.env"
    echo "Created .env with random secrets." ;;
  db-start) db_start ;;
  db-stop)  "$PGBIN/pg_ctl" -D "$PGDATA" -w stop ;;
  run)      db_start; cd "$ROOT/backend"; exec ./mvnw -q spring-boot:run ;;
  test)     db_start
            # Recreated every time, so migrations are tested from an empty database.
            PGPASSWORD="$DB_PASSWORD" "$PGBIN/dropdb" -h localhost -p $PGPORT -U "$DB_USER" krikbuzz_test
            PGPASSWORD="$DB_PASSWORD" "$PGBIN/createdb" -h localhost -p $PGPORT -U "$DB_USER" krikbuzz_test
            export TEST_DB_URL="jdbc:postgresql://localhost:$PGPORT/krikbuzz_test"; cd "$ROOT/backend"; exec ./mvnw verify ;;
  *) echo "Usage: ./dev.sh setup | db-start | db-stop | run | test"; exit 1 ;;
esac
