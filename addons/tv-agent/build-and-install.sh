#!/usr/bin/env bash
# Build TV Agent, install it on the TV, let it use the microphone and switch its accessibility service on
# (kept alongside any helper already enabled, such as the launcher's InputKeyService).
#
# Usage: TV_HOST=192.168.1.50 addons/tv-agent/build-and-install.sh
#        TV_HOST=192.168.1.50 addons/tv-agent/build-and-install.sh --uninstall
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TOOLS="$HERE/../../tools"
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.1.50 $0}"
PY="$TOOLS/venv/bin/python"
[ -x "$PY" ] || { echo "run: python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt" >&2; exit 1; }
PKG=com.gathin.tvagent
SVC=$PKG/$PKG.AgentService
tv() { "$PY" -I "$TOOLS/tv.py" "$@"; }

# Drop our service from the enabled list, leaving every other entry as it was.
disable_service() {
  tv "s=\$(settings get secure enabled_accessibility_services); n=\$(printf '%s' \"\$s\" | tr ':' '\n' | grep -vx '$SVC' | paste -sd: -); settings put secure enabled_accessibility_services \"\$n\""
}

if [ "${1:-}" = --uninstall ]; then
  disable_service
  tv "pm uninstall $PKG"
  exit 0
fi

(cd "$HERE" && ./gradlew assembleRelease -q) || { echo "build failed (JDK 17 and Android SDK 34 needed)" >&2; exit 1; }
"$PY" -I "$TOOLS/b64push.py" "$HERE/app/build/outputs/apk/release/app-release.apk" /data/local/tmp/tvagent.apk >/dev/null
tv "pm install -r /data/local/tmp/tvagent.apk; rm -f /data/local/tmp/tvagent.apk"
tv "pm grant $PKG android.permission.RECORD_AUDIO"
tv "s=\$(settings get secure enabled_accessibility_services); case \"\$s\" in *$SVC*) ;; ''|null) settings put secure enabled_accessibility_services '$SVC' ;; *) settings put secure enabled_accessibility_services \"\$s:$SVC\" ;; esac; settings put secure accessibility_enabled 1"
tv "settings get secure enabled_accessibility_services"
echo "Installed. Next: addons/tv-agent/set-key.sh (you type your Claude API key; it is not shown or saved on this computer)."
