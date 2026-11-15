---
name: tv-verify
description: Check on the real TV that a Home Plus / Home Info change works and broke nothing — first-screen layout budget, moving rows that stop under the remote, pick and app hold-OK menus, Cast, Google Assistant, screensaver photos and credits, markets, and the adhan rule that nothing plays until it ends. Use after every install and before telling the owner a change is done.
---

# Verify on the TV

Use the commands from `tv-deploy`. Report what you saw, with the screenshot; say plainly what you did not test.

## 1. First screen (always)

Screenshot Home after ~9 s (pictures load). Check against `tv-home-design`:

- Header on two lines; the words pane clipped inside its capsule; buttons in one row.
- Five rows with pictures: Top stories, Netflix India Top 10, Indian series, Hollywood greats, Spotify.
- Markets just above the "scroll down for apps" capsule; the capsule on the bottom edge; no apps title visible.
- No corner brackets; nothing drawn over posters.
- `logcat -d -b crash` empty.

## 2. Rows move, and stop under the remote

Press Down/Right into a row, take two screenshots 4 s apart and compare **only that row's strip** (the scan line
and ticker change the rest). Compare by eye; a byte diff of the strip also changes when the scan line passes
behind tile gaps. Then Home, and two screenshots: the row has moved.

## 3. Menus (uiautomator works over dialogs)

```bash
ui(){ $ADB -s $S shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; \
      $ADB -s $S shell cat /data/local/tmp/ui.xml | grep -o 'text="[^"]\{3,\}"'; }
$ADB -s $S shell input keyevent --longpress DPAD_CENTER; sleep 1.5; ui
```

- Pick: Already watched / Open / (Show hidden again). If you hide a title to test, restore it with "Show hidden
  titles again" — the owner's list must be as you found it.
- App: Move / Keep at the top / Uninstall / App info. **Never press Uninstall** and do not leave an app moved.
- Cast: four devices; the iPhone guide names the TV.
- 🎙: `dumpsys window | grep mCurrentFocus` shows the Assistant overlay; `dumpsys voiceinteraction` shows the
  Katniss session.
- Remove `/data/local/tmp/ui.xml` afterwards.

## 4. Screensaver

Start it (`Somnambulator`), screenshot at ~12 s and ~35 s: a different photo, moved/zoomed; the credit capsule shows
place · author · licence; time zone line; weather condition beside the temperature; markets scrolling. Any key
returns to Home.

## 5. Adhan rule (when touching home-info audio or AdhanService)

1. Play something (VLC with a short tone, or what the owner has playing) and confirm it is playing.
2. `$ADB -s $S shell "am broadcast -n 'com.gathin.homeinfo/.AdhanService\$TestReceiver'"`.
3. `logcat -d | grep -i adhan` shows "(paused other audio)"; `dumpsys audio` focus stack shows
   `GAIN_TRANSIENT_EXCLUSIVE` for `com.gathin.homeinfo`.
4. Press MEDIA_PLAY: the other player starts and is paused again within about a second ("other player(s) active").
5. Stop: the other player resumes. Then stop the test playback and delete pushed files.
6. Confirm the next real adhan alarm is still scheduled.

## 6. Data

`$ADB -s $S shell content query --uri content://com.gathin.homeinfo/items | grep kind=<kind>` to see exactly what
Home receives (picks, stories, stock, stock_news, weather).
