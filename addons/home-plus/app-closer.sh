#!/system/bin/sh
# Runs on the TV as the shell user (start-app-closer.sh starts it). This TV's Android lets an ordinary app end only
# itself, so Home Plus (AppCloser.java) decides which apps to close and writes them to LIST; this ends them.
# "activity kill" ends background processes only: the app on screen and music with a playback service are safe.
LIST=/sdcard/Android/data/com.gathin.homeplus/files/close.txt
PIDFILE=/data/local/tmp/app-closer.pid
old=$(cat $PIDFILE 2>/dev/null)
if [ -n "$old" ] && [ "$old" != $$ ] && grep -q app-closer "/proc/$old/cmdline" 2>/dev/null; then kill "$old"; fi
echo $$ > $PIDFILE
seen=
while :; do
  now=$(stat -c '%Y %i' $LIST 2>/dev/null)
  if [ -n "$now" ] && [ "$now" != "$seen" ]; then
    seen=$now
    while read -r pkg; do
      case "$pkg" in ''|*[!A-Za-z0-9._]*|com.gathin.*) continue ;; esac
      [ -n "$(pidof "$pkg")" ] && cmd activity kill "$pkg" </dev/null
    done < $LIST
  fi
  sleep 5
done
