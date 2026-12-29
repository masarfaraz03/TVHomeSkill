#!/usr/bin/env bash
# Build Home Plus, install it, grant what it needs, and make it the TV's Home. The old launcher (com.gathin.tvhome)
# stays installed as the way back; the remote's app buttons are KeyService here now, not its InputKeyService.
#
# Usage: TV_HOST=192.168.1.50 addons/home-plus/build-and-install.sh
#        TV_HOST=192.168.1.50 addons/home-plus/build-and-install.sh --back   # the old launcher as Home again
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TOOLS="$HERE/../../tools"
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.1.50 $0}"
PY="$TOOLS/venv/bin/python"
[ -x "$PY" ] || { echo "run: python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt" >&2; exit 1; }
PKG=com.gathin.homeplus
tv() { "$PY" -I "$TOOLS/tv.py" "$@"; }

if [ "${1:-}" = --back ]; then
  tv "cmd package set-home-activity --user 0 com.gathin.tvhome/.MainActivity"
  tv "am start -a android.intent.action.MAIN -c android.intent.category.HOME"
  exit 0
fi

# A synced Documents folder (iCloud) leaves "name 2.class" copies in build/ that break R8; start clean.
rm -rf "$HERE/app/build"
(cd "$HERE" && ./gradlew assembleRelease -q) || { echo "build failed (JDK 17 and Android SDK 34 needed)" >&2; exit 1; }
"$PY" -I "$TOOLS/b64push.py" "$HERE/app/build/outputs/apk/release/app-release.apk" /data/local/tmp/homeplus.apk >/dev/null
OUT=$(tv "pm install -r /data/local/tmp/homeplus.apk; rm -f /data/local/tmp/homeplus.apk")
echo "$OUT"
case "$OUT" in *Success*) ;; *) echo "install failed; Home was not changed" >&2; exit 1 ;; esac
tv "pm grant $PKG android.permission.ACCESS_FINE_LOCATION; pm grant $PKG android.permission.WRITE_SECURE_SETTINGS; echo granted"
tv "cmd package set-home-activity --user 0 $PKG/.HomeActivity"
tv "am start -W -a android.intent.action.MAIN -c android.intent.category.HOME" >/dev/null
sleep 2
FOCUS=$(tv "dumpsys activity activities | grep mFocusedApp")
echo "$FOCUS"
case "$FOCUS" in
  *"$PKG/"*) echo "Home Plus is Home." ;;
  *) echo "Home did not switch to Home Plus; putting the old launcher back." >&2
     tv "cmd package set-home-activity --user 0 com.gathin.tvhome/.MainActivity"; exit 1 ;;
esac
