#!/usr/bin/env bash
# Boots a throwaway Memos 26.11.0 and runs the client contract tests against it.
# The binary is cached in .build-env so repeat runs are instant.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$PWD
ENV=$ROOT/.build-env
VERSION=${MEMOS_E2E_VERSION:-26.11.0}
PORT=${MEMOS_E2E_PORT:-18091}
USER=${MEMOS_E2E_USER:-e2e}
PASSWORD=${MEMOS_E2E_PASSWORD:-e2e-password}

mkdir -p "$ENV"
if [ ! -x "$ENV/memos" ]; then
  echo "== fetching memos $VERSION"
  curl -sSL -o "$ENV/memos.tgz" \
    "https://github.com/usememos/memos/releases/download/$VERSION/memos_${VERSION}_linux_amd64.tar.gz"
  tar -xzf "$ENV/memos.tgz" -C "$ENV" memos
  rm -f "$ENV/memos.tgz"
fi

DATA="$ENV/e2e-data"
rm -rf "$DATA" && mkdir -p "$DATA"

"$ENV/memos" --data "$DATA" --port "$PORT" --log-level warn >"$ENV/e2e-server.log" 2>&1 &
SERVER_PID=$!
trap 'kill $SERVER_PID 2>/dev/null || true' EXIT

for _ in $(seq 1 80); do
  if curl -sf "http://127.0.0.1:$PORT/healthz" >/dev/null 2>&1; then break; fi
  sleep 0.25
done
curl -sf "http://127.0.0.1:$PORT/healthz" >/dev/null || {
  echo "memos did not start; see $ENV/e2e-server.log" >&2
  tail -5 "$ENV/e2e-server.log" >&2
  exit 1
}

# First user creation is the setup flow: the server makes it an admin.
curl -sf -X POST "http://127.0.0.1:$PORT/api/users" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"$USER\",\"password\":\"$PASSWORD\",\"role\":\"ADMIN\"}" >/dev/null || {
  echo "could not create the bootstrap admin; see $ENV/e2e-server.log" >&2
  exit 1
}

MYMEMOS_E2E_SERVER="http://127.0.0.1:$PORT" \
MYMEMOS_E2E_USER="$USER" \
MYMEMOS_E2E_PASSWORD="$PASSWORD" \
  "$ROOT/build.sh" :app:testDebugUnitTest --rerun --tests 'net.reddec.mymemos.MemosApiE2ETest' "$@"
