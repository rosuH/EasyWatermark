#!/bin/bash
# Foreground testmap runner. Informational only. Never a CI gate.
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
exec python3 "$ROOT/scripts/testmap_run.py" "$@"
