#!/usr/bin/env bash
# Start the TV-side half of AppCloser (app-closer.sh). Needed again each time the TV restarts.
# Usage: TV_HOST=192.168.1.50 addons/home-plus/start-app-closer.sh          # or --stop
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
: "${TV_HOST:?set TV_HOST to the TV IP address}"
ADB="${TV_ADB_BINARY:-$HOME/Library/Android/sdk/platform-tools/adb}"
S="$TV_HOST:5555"
"$ADB" connect "$S" >/dev/null
if [ "${1:-}" = --stop ]; then
  "$ADB" -s "$S" shell 'p=$(cat /data/local/tmp/app-closer.pid) && grep -q app-closer /proc/$p/cmdline && kill $p; rm -f /data/local/tmp/app-closer.pid'
  exit 0
fi
"$ADB" -s "$S" push "$HERE/app-closer.sh" /data/local/tmp/app-closer.sh >/dev/null
"$ADB" -s "$S" shell 'setsid nohup sh /data/local/tmp/app-closer.sh >/dev/null 2>&1 </dev/null & sleep 2; p=$(cat /data/local/tmp/app-closer.pid); grep -q app-closer /proc/$p/cmdline && echo "app closer running ($p)"'
