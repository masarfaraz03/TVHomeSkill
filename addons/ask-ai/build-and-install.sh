#!/usr/bin/env bash
# Build Ask AI (voice, keyboard or phone; opens apps and titles, changes Home) and install it on the TV.
# Build it on the same computer as Home Plus, so both share the debug signing key.
#
# Usage: TV_HOST=192.168.1.50 addons/ask-ai/build-and-install.sh
#        TV_HOST=192.168.1.50 addons/ask-ai/build-and-install.sh --uninstall
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TOOLS="$HERE/../../tools"
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.1.50 $0}"
PY="$TOOLS/venv/bin/python"; [ -x "$PY" ] || PY="$TOOLS/venv/Scripts/python.exe"
[ -x "$PY" ] || { echo "run: python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt" >&2; exit 1; }
PKG=com.askai.tv
tv() { "$PY" -I "$TOOLS/tv.py" "$@"; }

if [ "${1:-}" = --uninstall ]; then
  tv "pm uninstall $PKG"
  exit 0
fi

(cd "$HERE" && ./gradlew assembleRelease -q) || { echo "build failed (JDK 17 and Android SDK 34 needed)" >&2; exit 1; }
"$PY" -I "$TOOLS/b64push.py" "$HERE/app/build/outputs/apk/release/app-release.apk" /data/local/tmp/askai.apk >/dev/null
tv "pm install -r /data/local/tmp/askai.apk; rm -f /data/local/tmp/askai.apk"
echo "Installed $PKG."
