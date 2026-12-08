#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
DESKTOP_DIR="$ROOT_DIR/SnapbugDesktop"
ANDROID_DIR="$ROOT_DIR/SnapbugAndroid"

free_port() {
  local port="$1"
  local pids
  pids="$(lsof -tiTCP:"$port" -sTCP:LISTEN || true)"
  if [[ -n "$pids" ]]; then
    kill $pids >/dev/null 2>&1 || true
    sleep 1
  fi
}

cleanup() {
  if [[ -n "${CLI_PID:-}" ]]; then
    kill "$CLI_PID" >/dev/null 2>&1 || true
    wait "$CLI_PID" 2>/dev/null || true
  fi
}

trap cleanup EXIT

free_port 9090
free_port 9023
free_port 9024

cd "$DESKTOP_DIR"
./gradlew :cli:installDist
./cli/build/install/snapbug/bin/snapbug serve &
CLI_PID=$!

# Every daemon /api route needs the Bearer the daemon writes on start.
auth() { echo "Authorization: Bearer $(cat "$HOME/.snapbug/api-token" 2>/dev/null)"; }
until curl -sf -H "$(auth)" http://127.0.0.1:9090/api/test/health >/dev/null; do
  sleep 1
done

adb reverse tcp:9023 tcp:9023
adb reverse tcp:9024 tcp:9024
curl -sf -H "$(auth)" -X POST http://127.0.0.1:9090/api/test/reset >/dev/null

cd "$ANDROID_DIR/../samples/android"
./gradlew connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.snapbugApiToken="$(cat "$HOME/.snapbug/api-token")"
