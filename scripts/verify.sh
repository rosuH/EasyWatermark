#!/usr/bin/env bash
# One command, one verdict: PASS (exit 0) / FAIL (1) / UNCOVERED (2).
# usage: scripts/verify.sh [--all] [--platform android,ios] [--skip-device] [--skip-build] [--reuse-device] [--base <ref>]
# Contract, selection rules and the journey manifest schema: e2e/verify.py.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export MAESTRO_CLI_NO_ANALYTICS=1 MAESTRO_DISABLE_UPDATE_CHECK=1 MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=1
cd "$ROOT"
exec python3 -I "$ROOT/e2e/verify.py" "$@"
