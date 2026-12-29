# Setup on your own TV

For a Xiaomi Mi TV, also read `docs/MI-TV.md` on the `tv-code` branch.

## You need

- An Android TV on Android 8 or newer, with developer options and network (ADB) debugging on.
- A computer with JDK 17, the Android SDK (platform 34) and Python 3.
- The TV's IP address. The computer and TV on the same network.

## Install

```sh
git clone -b tv-code https://github.com/masarfaraz03/TVHomeSkill tv-code
cd tv-code
export JAVA_HOME=/path/to/jdk-17 ANDROID_HOME=/path/to/android-sdk
python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt
TV_HOST=<tv ip> themes/sarfaraz/install.sh
```

The TV asks to allow the computer the first time; say yes there. The script installs the launcher, Now Playing, Today
and Home Plus, makes Home Plus the home screen and picks the prayer calendar as screensaver.

Then, on the TV, answer **Where are you?** and check the TV's time zone.

To go back to the previous launcher: `TV_HOST=<tv ip> addons/home-plus/build-and-install.sh --back`.

## Optional

| What | How |
|---|---|
| Continue watching, app closer | `adb shell appops set com.gathin.homeplus GET_USAGE_STATS allow`, then `TV_HOST=<tv ip> addons/home-plus/start-app-closer.sh` (again after each TV restart) |
| Ask AI | After Home Plus: `cd addons/ask-ai && ./gradlew assembleRelease`, then `adb install -r app/build/outputs/apk/release/app-release.apk`. Build both on the same computer so they share a signing key |
| Your name in the greeting | `user.name=...` in `addons/home-plus/local.properties` |
| Never ask for location | `prayer.source=iacc` (or `aladhan` with city and country in `theme_settings.xml`) in `addons/home-info/local.properties` |
| Video behind the large card | `youtube.api.key=...` in `addons/home-plus/local.properties` |
| Your own adhan voice | `adhan_voice.ogg` and `adhan_voice_fajr.ogg` in `addons/home-info/app/src/main/res/raw/` |
| Recitation | Streams from Quran.com and QuranicAudio; nothing to add. Optional: your own Mishary Alafasy short surahs, one MP3 per ayah (`112001.mp3`), in `addons/home-plus/app/src/main/assets/calendar/audio/` |
| Remote buttons (off by default) | `remote.buttons=on` in `addons/home-plus/local.properties`; see the `tv-remote-buttons` skill |

`local.properties` and the recordings are git-ignored. Do not commit them.
