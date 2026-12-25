#!/usr/bin/env bash
# Runs ws-load.mjs against a separate copy of the app and records the server's CPU and memory and the database's work.
# Usage: loadtest/measure.sh [clients] [seconds] [drop chance per fan per second]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CLIENTS=${1:-50} SECONDS_=${2:-60} DROP=${3:-0.01}
DB=krikbuzz_load PORT_=8095 REDIS_=6395
set -a; . "$ROOT/.env"; set +a
"$ROOT/dev.sh" db-start
PGBIN="$(ls -d /usr/lib/postgresql/*/bin | sort -V | tail -1)"
sql() { PGPASSWORD="$DB_PASSWORD" "$PGBIN/$1" -h localhost -p 5433 -U "$DB_USER" "${@:2}"; }
pids=()
cleanup() { kill "${pids[@]}" 2>/dev/null || true; wait 2>/dev/null || true; sql dropdb --if-exists $DB; }
trap cleanup EXIT
sql dropdb --if-exists $DB; sql createdb $DB
redis-server --port $REDIS_ --bind 127.0.0.1 --save '' --appendonly no >/dev/null & pids+=($!)
JAVA="$ROOT/.tools/jdk/bin/java"; [ -x "$JAVA" ] || JAVA=java
DB_URL="jdbc:postgresql://localhost:5433/$DB" REDIS_PORT=$REDIS_ PORT=$PORT_ AI_API_KEY='' \
  "$JAVA" -jar "$ROOT/backend/target/krikbuzz-backend.jar" > "$ROOT/.tools/load.log" & APP=$!; pids+=($APP)
for _ in $(seq 120); do curl -sf localhost:$PORT_/api/health >/dev/null && break; sleep 0.5; done
sleep 5 # past the start-up work

ticks() { awk '{print $14 + $15}' "/proc/$APP/stat"; }
work() { sql psql -d $DB -tAc "SELECT xact_commit || ' ' || tup_returned || ' ' || tup_inserted + tup_updated FROM pg_stat_database WHERE datname='$DB'"; }
read -r c0 r0 w0 <<< "$(work)"; t0=$(ticks); start=$(date +%s.%N)
node "$ROOT/loadtest/ws-load.mjs" --urls "ws://localhost:$PORT_" --clients "$CLIENTS" --seconds "$SECONDS_" --drop "$DROP" & LOAD=$!
peak=0 conns=0
while kill -0 $LOAD 2>/dev/null; do
  rss=$(awk '/VmRSS/ {print int($2 / 1024)}' "/proc/$APP/status"); [ "$rss" -gt "$peak" ] && peak=$rss
  n=$(sql psql -d $DB -tAc "SELECT count(*) FROM pg_stat_activity WHERE datname='$DB' AND pid <> pg_backend_pid() AND state = 'active'"); [ "$n" -gt "$conns" ] && conns=$n
  sleep 1
done
wait $LOAD && result=0 || result=$?
t1=$(ticks); end=$(date +%s.%N); sleep 1; read -r c1 r1 w1 <<< "$(work)"
awk -v t="$((t1 - t0))" -v hz="$(getconf CLK_TCK)" -v s="$start" -v e="$end" -v p="$peak" -v q="$conns" \
  -v c="$((c1 - c0))" -v r="$((r1 - r0))" -v w="$((w1 - w0))" 'BEGIN { d = e - s
  printf "server: CPU %.1f%% of one core, peak memory %d MB\n", t / hz / d * 100, p
  printf "database: %.1f transactions/s, %.0f rows read/s, %.1f rows written/s, at most %d busy connections\n", c / d, r / d, w / d, q }'
exit $result
