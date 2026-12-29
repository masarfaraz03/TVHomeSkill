# Sarfaraz Theme

A complete, calm Islamic home setup for an Android TV, first built on a Hisense SmartTV 4K (Android 11) and packaged
so it can be repeated on another TV. It is more than a launcher theme: it is the debloat, five small apps (launcher, Now Playing, Today, Home Plus,
Ask AI) and their settings. Nothing is tied to one TV model; for a Xiaomi Mi TV see `docs/MI-TV.md`.

## What it gives

See the [features](https://github.com/masarfaraz03/TVHomeSkill/blob/main/docs/FEATURES.md),
[screens](https://github.com/masarfaraz03/TVHomeSkill/blob/main/docs/UI.md) and
[setup](https://github.com/masarfaraz03/TVHomeSkill/blob/main/docs/SETUP.md) pages on the `main` branch.

## The personal settings (change these for a new home)

`addons/home-info/app/src/main/res/values/theme_settings.xml`

| Setting | Original TV | For India, for example |
|---|---|---|
| location | asked on the TV the first time (see `addons/home-info/README.md`) | the same: type your city |
| `temperature_unit` | fahrenheit | celsius |

`addons/home-plus/app/src/main/res/values/theme_settings.xml`: `hijri_adjust` (0, or -1 where the Islamic month
usually starts a day later than in Saudi Arabia).

## Install

After the debloat and the settings: `TV_HOST=<tv ip> themes/sarfaraz/install.sh` (add `NO_ASK_AI=1` to leave out
Ask AI). It installs, in order: the CleanYourTV launcher (which disables the stock launcher safely and keeps the
remote's button helper), Now Playing, Today, Home Plus, the prayer calendar screensaver at 10 minutes, and Ask AI. Needs Android 8+
(SDK 26); it stops with a message on older TVs.

## Requirements and limits

- Android TV 8 or newer with Google Play. Old Xiaomi PatchWall TVs on Android 6 cannot run the apps: debloat only, or
  add a streaming stick.
- Apps that are not offered for the TV in its Play Store (often WhatsApp, Zoom, Meet, some Netflix builds) are not
  sideloaded.
- Android TV has no PIN lock screen: the screensaver at 10 minutes is the "lock".
- The adhan plays when the TV is on (or in screensaver); an adhan due while it was off is skipped.
- Pictures: original illustrations drawn in code (CC0, `wallpapers/holy_places.py` in the original setup). Adhan sound:
  "Beautiful adhan.ogg", Wikimedia Commons, CC0.
