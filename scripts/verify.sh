#!/usr/bin/env bash
# One command, one verdict: PASS (exit 0) / FAIL (1) / UNCOVERED (2).
# usage: scripts/verify.sh [--tier quick|change|merge|release] [--all] [--platform android,ios,desktop]
#                          [--skip-device] [--skip-build] [--reuse-device] [--rerun] [--serial] [--base <ref>]
#        scripts/verify.sh --status [--tier merge]   verified tree (merge: device timings too)? exit 0 yes / 3 no; no builds
#        scripts/verify.sh --perf-record [--platform ..] [--metrics a,b]
# Contract, tiers, layers, selection rules and the journey manifest schema: e2e/verify.py.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export MAESTRO_CLI_NO_ANALYTICS=1 MAESTRO_DISABLE_UPDATE_CHECK=1 MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=1
# The project builds on JDK 17. With a newer default `java`, Gradle test tasks fail as "No tests found".
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
  if jdk17="$(/usr/libexec/java_home -F -v 17 2>/dev/null)"; then export JAVA_HOME="$jdk17"; fi
fi
cd "$ROOT"
exec python3 -I "$ROOT/e2e/verify.py" "$@"
