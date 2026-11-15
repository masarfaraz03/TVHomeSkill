#!/usr/bin/env bash
# Build Home Info (the "Today" app: headlines, the USD/INR rate, an Arabic word of the day) and install it on the
# TV. Home shows it when info_package in launcher/app/src/main/res/values/config.xml is com.gathin.homeinfo.
#
# Usage: TV_HOST=192.168.1.50 addons/home-info/build-and-install.sh
#        TV_HOST=192.168.1.50 addons/home-info/build-and-install.sh --uninstall
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TOOLS="$HERE/../../tools"
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.1.50 $0}"
PY="$TOOLS/venv/bin/python"
[ -x "$PY" ] || { echo "run: python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt" >&2; exit 1; }
PKG=com.gathin.homeinfo
tv() { "$PY" -I "$TOOLS/tv.py" "$@"; }

if [ "${1:-}" = --uninstall ]; then
  tv "pm uninstall $PKG"
  exit 0
fi

(cd "$HERE" && ./gradlew assembleRelease -q) || { echo "build failed (JDK 17 and Android SDK 34 needed)" >&2; exit 1; }
"$PY" -I "$TOOLS/b64push.py" "$HERE/app/build/outputs/apk/release/app-release.apk" /data/local/tmp/homeinfo.apk >/dev/null
tv "pm install -r /data/local/tmp/homeinfo.apk; rm -f /data/local/tmp/homeinfo.apk"
# The adhan panel opens over whatever is on screen: allow that (the adhan itself plays without it).
tv "appops set $PKG SYSTEM_ALERT_WINDOW allow; echo overlay-allowed"
echo "Installed $PKG."
