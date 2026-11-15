#!/usr/bin/env bash
# Build Now Playing, install it on the TV and give it notification access (the permission Android asks for to see
# which media app is playing; it reads no notifications). Then set game_day to com.gathin.nowplaying in the
# launcher's config.xml (or a theme) so Home shows the line under the clock.
#
# Usage: TV_HOST=192.168.1.50 addons/now-playing/build-and-install.sh
#        TV_HOST=192.168.1.50 addons/now-playing/build-and-install.sh --uninstall
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TOOLS="$HERE/../../tools"
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.1.50 $0}"
PY="$TOOLS/venv/bin/python"
[ -x "$PY" ] || { echo "run: python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt" >&2; exit 1; }
PKG=com.gathin.nowplaying
tv() { "$PY" -I "$TOOLS/tv.py" "$@"; }

if [ "${1:-}" = --uninstall ]; then
  tv "cmd notification disallow_listener $PKG/$PKG.Listener"
  tv "pm uninstall $PKG"
  exit 0
fi

(cd "$HERE" && ./gradlew assembleRelease -q) || { echo "build failed (JDK 17 and Android SDK 34 needed)" >&2; exit 1; }
"$PY" -I "$TOOLS/b64push.py" "$HERE/app/build/outputs/apk/release/app-release.apk" /data/local/tmp/nowplaying.apk >/dev/null
tv "pm install -r /data/local/tmp/nowplaying.apk; rm -f /data/local/tmp/nowplaying.apk"
tv "cmd notification allow_listener $PKG/$PKG.Listener"
echo "Installed. Notification access granted to $PKG/.Listener."
