#!/usr/bin/env bash
# Sarfaraz Theme: install every piece, in the order it was built and tested on the original TV.
# Run from Git Bash (Windows) or a terminal (macOS/Linux), from the cleanyourtv folder:
#
#   TV_HOST=192.168.1.50 themes/sarfaraz/install.sh
#   TV_HOST=192.168.1.50 NO_ASK_AI=1 themes/sarfaraz/install.sh      # everything but Ask AI
#
# Works on any Android TV or Google TV on Android 8+ (Hisense, Xiaomi Mi TV, a Mi Box or TV Stick, ...):
# nothing here is tied to one TV model. For a Mi TV, read docs/MI-TV.md first.
#
# Before this: the debloat (PROMPT.md, tools/disable.sh, the list for your model in examples/) is done, the TV runs Android 8 or newer (SDK 26+), and the
# personal settings in addons/home-info/app/src/main/res/values/theme_settings.xml are filled in.
# Needs JDK 17 + Android SDK 34 (JAVA_HOME, ANDROID_HOME) and tools/venv, as the repo README says.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.1.50 $0}"
export TV_HOST
PY=tools/venv/bin/python; [ -x "$PY" ] || PY=tools/venv/Scripts/python.exe
tv() { "$PY" -I tools/tv.py "$@"; }

SDK=$(tv 'getprop ro.build.version.sdk' | tr -dc '0-9')
if [ -z "$SDK" ] || [ "$SDK" -lt 26 ]; then
  echo "This TV runs SDK ${SDK:-?} (Android 7 or older). The theme's apps need Android 8+ (SDK 26)." >&2
  echo "Do the debloat only, and use a streaming stick (e.g. Xiaomi TV Stick 4K) for the theme." >&2
  exit 1
fi

step() { echo; echo "=== $* ==="; }

step "1/6 CleanYourTV launcher (handles the stock launcher safely; its key helper serves remote buttons)"
INPUT_KEY_SERVICE=1 RESTORE_KEY_SERVICES=1 launcher/build-and-install.sh

step "2/6 Now Playing (player card, lyrics, Continue watching)"
addons/now-playing/build-and-install.sh

step "3/6 Today / Home Info (news, markets, Arabic words, weather, prayer times, adhan)"
addons/home-info/build-and-install.sh

step "4/6 Home Plus (the home screen and the screensaver)"
addons/home-plus/build-and-install.sh

step "5/6 Screensaver: the prayer calendar after 10 idle minutes"
tv "settings put secure screensaver_components com.gathin.homeplus/.CalendarDream; settings put secure screensaver_enabled 1; settings put secure screensaver_activate_on_sleep 1; settings put system screen_off_timeout 600000; echo screensaver-set"

if [ "${NO_ASK_AI:-0}" = 1 ]; then
  step "6/6 Ask AI skipped (NO_ASK_AI=1)"
else
  step "6/6 Ask AI (voice, keyboard or phone; a Gemini or Claude key is typed on the TV, never here)"
  addons/ask-ai/build-and-install.sh
fi

# Ask the Today app once so it fetches news, weather and prayer times and schedules the first adhan.
tv "content query --uri content://com.gathin.homeinfo/items >/dev/null; echo data-requested"
echo
echo "Done. Press Home on the remote. Check: tv.py 'dumpsys activity activities | grep mFocusedApp' shows com.gathin.homeplus."
