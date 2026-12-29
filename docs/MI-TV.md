# Installing on a Xiaomi Mi TV

The same code runs on a Mi TV. Nothing in it is tied to the Hisense TV it was first built on: the apps only need
Android TV or Google TV on Android 8 or newer (SDK 26+). A Mi remote has no Peacock button, so the Spotify and
"hold for Ask AI" shortcut simply isn't there; open Ask AI from its app tile instead.

## 1. Check the TV

- Settings > Device Preferences > About: note the model and the Android TV version.
- **Android 9 or newer with Google Play** (Mi TV 4A/4X/5X, Mi TV 5A, Xiaomi TV A/X series, Redmi Smart TV): good.
- **Android 6 or 7, or PatchWall without Google Play** (some 2017-2018 models): the apps can't run. `install.sh`
  stops with a message. Do only the debloat, or add a Mi TV Stick or Mi Box S and install there.

## 2. Turn on debugging

1. Settings > Device Preferences > About > press OK on **Build** seven times.
2. Settings > Device Preferences > Developer options: turn on **USB debugging** and, if offered, **Network debugging**.
3. Find the TV's IP address (Settings > Network). The computer and TV must be on the same Wi-Fi.
4. The first connection shows "Allow USB debugging?" on the TV: tick **Always allow** and press OK.

## 3. Debloat (optional)

`examples/` keeps only the Xiaomi and Redmi lists. Find the folder matching `ro.product.device`
(`TV_HOST=<ip> tools/venv/bin/python -I tools/tv.py 'getprop ro.product.device'`), read its notes, and follow
`PROMPT.md`: back up first, disable in small batches with `tools/disable.sh`, never uninstall. `tools/restore.sh`
undoes it. Model notes are in `docs/devices/xiaomi-*`.

## 4. Settings for the new home

- Location: the TV asks **Where are you?** the first time; type the city. Check the TV's own time zone.
- `addons/home-info/app/src/main/res/values/theme_settings.xml`: `temperature_unit` (`celsius` in India).
- `addons/home-plus/app/src/main/res/values/theme_settings.xml`: `hijri_adjust` (-1 where the month usually starts a
  day after Saudi Arabia).
- Optional, in the git-ignored `addons/home-plus/local.properties`: `user.name=...` for the greeting.

## 5. Install

```sh
TV_HOST=<tv ip> themes/sarfaraz/install.sh
```

It installs the launcher, Now Playing, Today, Home Plus and Ask AI and sets the prayer calendar screensaver. On some
Mi TVs PatchWall takes Home back after a reboot; the launcher step checks this and says what to do (see the notes for
your model in `examples/`). `themes/sarfaraz/PROMPT-SISTER.md` is a ready prompt for Claude Code that walks a Mi TV
through all of this step by step.

To go back to the TV's own home screen: `TV_HOST=<tv ip> addons/home-plus/build-and-install.sh --back`.
