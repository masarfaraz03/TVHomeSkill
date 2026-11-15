#!/usr/bin/env bash
# Hand your Claude API key to TV Agent on the TV. You type it at the prompt; it is not echoed, not written to disk
# here, and only the adb shell can deliver it to the app (KeyReceiver requires WRITE_SECURE_SETTINGS).
# Do not paste the key into this file: run the script and paste it at the prompt.
#
# Usage: TV_HOST=192.168.1.50 addons/tv-agent/set-key.sh
#        TV_HOST=192.168.1.50 MODEL=claude-haiku-5-5 addons/tv-agent/set-key.sh   # also change the model
set -euo pipefail
: "${TV_HOST:?set TV_HOST to the TV IP address}"
ADB="${TV_ADB_BINARY:-adb}"
SERIAL="$TV_HOST"; case "$SERIAL" in *:*) ;; *) SERIAL="$SERIAL:5555" ;; esac
read -r -s -p "Claude API key (input hidden): " KEY; echo
# A pasted key often carries spaces, a line break or the quotes it was copied with.
KEY=$(printf '%s' "$KEY" | tr -d " \t\r\n\"'")
case "$KEY" in
  sk-ant-*) ;;
  "") echo "Nothing was pasted. Run it again, paste the key (Cmd+V) at the prompt and press Return." >&2; exit 1 ;;
  *) echo "That doesn't start with sk-ant- (it starts with '${KEY:0:4}', ${#KEY} characters). Nothing was sent." >&2; exit 1 ;;
esac
EXTRA=()
[ -n "${MODEL:-}" ] && EXTRA=(--es model "$MODEL")
# ${EXTRA[@]+...}: macOS bash 3.2 treats an empty array as unbound under set -u.
OUT=$("$ADB" -s "$SERIAL" shell am broadcast -n com.gathin.tvagent/.KeyReceiver --es key "$KEY" ${EXTRA[@]+"${EXTRA[@]}"} 2>&1)
unset KEY
case "$OUT" in *"result=1"*) echo "Key saved on the TV." ;; *) echo "The TV did not confirm: $OUT" >&2; exit 1 ;; esac
