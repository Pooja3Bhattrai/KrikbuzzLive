#!/usr/bin/env bash
# Local development without Docker. Usage: ./dev.sh setup | run | web | test | e2e | stop | db-start | db-stop | redis-start | redis-stop
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
PGDATA="$ROOT/.tools/pgdata"
PGPORT=5433
REDISPORT=6380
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

redis_start() {
  mkdir -p "$ROOT/.tools"
  # Local only, and nothing is saved to disk: it carries signals, not data.
  redis-cli -p $REDISPORT ping >/dev/null 2>&1 ||
    redis-server --port $REDISPORT --bind 127.0.0.1 --save '' --appendonly no --daemonize yes \
      --dir "$ROOT/.tools" --logfile "$ROOT/.tools/redis.log" >/dev/null
  for _ in $(seq 50); do redis-cli -p $REDISPORT ping >/dev/null 2>&1 && break; sleep 0.1; done
  redis-cli -p $REDISPORT ping >/dev/null
  echo "Redis is ready on localhost:$REDISPORT"
}

db_stop() { "$PGBIN/pg_ctl" -D "$PGDATA" -w stop; }
redis_stop() { redis-cli -p $REDISPORT shutdown nosave && echo "Redis stopped"; }

# Browser tests against a complete second copy: own database, own Redis, own ports. A running app is not touched.
e2e() {
  db_start
  db=krikbuzz_e2e pids=() # global: the exit trap runs after this function has ended
  sql() { PGPASSWORD="$DB_PASSWORD" "$PGBIN/$1" -h localhost -p $PGPORT -U "$DB_USER" "${@:2}"; }
  cleanup() { kill "${pids[@]}" 2>/dev/null || true; wait 2>/dev/null || true; sql dropdb --if-exists $db; }
  trap cleanup EXIT
  (cd "$ROOT/backend" && ./mvnw -q package -DskipTests)
  sql dropdb --if-exists $db; sql createdb $db
  redis-server --port 6390 --bind 127.0.0.1 --save '' --appendonly no >/dev/null & pids+=($!)
  DB_URL="jdbc:postgresql://localhost:$PGPORT/$db" REDIS_PORT=6390 PORT=8090 AI_API_KEY='' SIMULATOR_INTERVAL=700ms \
    "${JAVA_HOME:+$JAVA_HOME/bin/}java" -jar "$ROOT/backend/target/krikbuzz-backend.jar" > "$ROOT/.tools/e2e.log" & pids+=($!)
  for _ in $(seq 120); do curl -sf localhost:8090/api/health >/dev/null && break; sleep 0.5; done
  curl -sf localhost:8090/api/health >/dev/null || { tail -5 "$ROOT/.tools/e2e.log"; return 1; }
  cd "$ROOT/frontend"
  API_TARGET=http://localhost:8090 WEB_PORT=5174 npx playwright test "$@"
}

web_deps() { [ -d "$ROOT/frontend/node_modules" ] || (cd "$ROOT/frontend" && npm ci); }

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
  db-stop)  db_stop ;;
  redis-start) redis_start ;;
  redis-stop)  redis_stop ;;
  stop)     db_stop || true; redis_stop || true ;;
  run)      db_start; redis_start; cd "$ROOT/backend"; exec ./mvnw -q spring-boot:run ;;
  web)      web_deps; cd "$ROOT/frontend"; exec npm run dev ;;
  e2e)      web_deps; e2e "${@:2}" ;;
  test)     db_start; redis_start
            # Recreated every time, so migrations are tested from an empty database.
            PGPASSWORD="$DB_PASSWORD" "$PGBIN/dropdb" -h localhost -p $PGPORT -U "$DB_USER" krikbuzz_test
            PGPASSWORD="$DB_PASSWORD" "$PGBIN/createdb" -h localhost -p $PGPORT -U "$DB_USER" krikbuzz_test
            export TEST_DB_URL="jdbc:postgresql://localhost:$PGPORT/krikbuzz_test" TEST_REDIS_PORT=$REDISPORT; cd "$ROOT/backend"; exec ./mvnw verify ;;
  *) echo "Usage: ./dev.sh setup | run | web | test | e2e | stop | db-start | db-stop | redis-start | redis-stop"; exit 1 ;;
esac
