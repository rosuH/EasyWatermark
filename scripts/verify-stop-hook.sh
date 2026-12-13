#!/usr/bin/env bash
# Agent-harness "stop" hook: refuse to stop while product changes are unverified.
# Silent exit 0 when the diff needs no checks (docs/assets only) or scripts/verify.sh --status says
# a PASS run covers this tree; otherwise one line on stderr and exit 2. Runs no builds (< 2 s).
# Not wired anywhere by this file; the harness config decides whether to call it.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
input=""
[ -t 0 ] || input="$(cat || true)"
# Claude Code sets stop_hook_active on the stop that follows a blocked one: never block twice in a row.
case "$input" in *'"stop_hook_active": true'* | *'"stop_hook_active":true'*) exit 0 ;; esac
rc=0
(cd "$ROOT" && python3 -I e2e/verify.py --status >/dev/null 2>&1) || rc=$?
[ "$rc" -eq 3 ] || exit 0  # 0 = verified; anything else is a gate problem, not the agent's to fix here
echo "product files changed since the last verified run: run scripts/verify.sh" >&2
exit 2
