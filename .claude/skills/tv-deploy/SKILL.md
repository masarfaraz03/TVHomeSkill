---
name: tv-deploy
description: Build the TV add-ons (home-plus, home-info, now-playing, tv-agent) on this Mac and install them on the Android TV over ADB, then take screenshots of what the TV shows. Use whenever a change to an add-on has to reach the TV, or when ADB will not connect, a build fails for want of Java, a broadcast to the TV does nothing, or screencap returns a file that is not a PNG.
---

# Build, install and look

The TV's address is in `TV_HOST` (ask the owner, or read the project memory; never write it into the repo). ADB
listens on `$TV_HOST:5555`.

```bash
ADB=~/Library/Android/sdk/platform-tools/adb          # not on PATH
S=$TV_HOST:5555
export JAVA_HOME=~/cleanyourtv-buildtools/jdk-17.0.21+9/Contents/Home   # no system Java on this Mac
```

## Connect

```bash
$ADB connect $S && $ADB devices -l
```

- "No route to host" while `ping` works: macOS **Local Network** permission is blocking the terminal or app. Ask
  the owner to allow it (System Settings › Privacy & Security › Local Network). Until then a relay works:
  `nc -l 5556 | nc $TV_HOST 5555` style forwarding to `localhost:5556`, then `adb connect localhost:5556`.
- Not authorised: the owner accepts the prompt on the TV.

## Build

```bash
cd addons/<addon> && rm -rf app/build && ./gradlew assembleRelease -q
```

- Always `rm -rf app/build` for home-plus (a synced folder can leave stray class copies that break R8).
- Grep the output for `error` only; javac warnings are noise.
- APK: `app/build/outputs/apk/release/app-release.apk` (debug-signed, sideload only).

## Install

```bash
$ADB -s $S install -r addons/home-info/app/build/outputs/apk/release/app-release.apk
$ADB -s $S shell appops set com.gathin.homeinfo SYSTEM_ALERT_WINDOW allow     # adhan panel over other apps

$ADB -s $S install -r addons/home-plus/app/build/outputs/apk/release/app-release.apk
$ADB -s $S shell "pm grant com.gathin.homeplus android.permission.ACCESS_FINE_LOCATION; \
  pm grant com.gathin.homeplus android.permission.WRITE_SECURE_SETTINGS; \
  am start -W -a android.intent.action.MAIN -c android.intent.category.HOME"
```

The add-ons' own `build-and-install.sh` scripts do the same through `tools/tv.py` (needs `tools/venv`).

After installing home-info, confirm the next adhan alarm survived:
`$ADB -s $S shell dumpsys alarm | grep -A2 AdhanReceiver | grep -o "when=2[^ ]* [0-9:]*"`.

## Gotchas

- **`$` in component names**: `adb shell` runs the string through the TV's shell, which eats `$Inner`. Quote it:
  `$ADB -s $S shell "am broadcast -n 'com.gathin.homeinfo/.AdhanService\$TestReceiver'"`.
- **Screenshots**: this TV prints driver noise before the PNG. Strip it:

  ```bash
  $ADB -s $S exec-out screencap -p > raw && python3 -I -c "
  d=open('raw','rb').read(); open('shot.png','wb').write(d[d.find(b'\x89PNG'):])"
  sips -Z 1400 shot.png --out shot_small.png
  ```
- **uiautomator dump** fails while Home animates (never idle). It works over dialogs (pick menu, app menu, Cast).
  For layout numbers, log from the app with `Log.e` (the TV only keeps E-level logs) and read `logcat -d`.
- **Logs**: `logcat -d -b crash` for crashes; `dumpsys audio` keeps player and focus histories with timestamps.
- **Screensaver now**: `$ADB -s $S shell am start -n com.android.systemui/.Somnambulator`; any key wakes it.
- **Home Info refetch**: bump the fetcher's prefs key (see `tv-home-data`); the app cannot be cleared from adb.
- The TV is a family TV: playing sound for a test is audible in the room. Keep tests short, stop what you started,
  delete pushed test files.
