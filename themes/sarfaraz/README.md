# Sarfaraz Theme

A complete, calm Islamic home setup for an Android TV, first built on a Hisense SmartTV 4K (Android 11) and packaged
so it can be repeated on another TV. It is more than a launcher theme: it is the debloat, five small apps and their
settings.

## What it gives

| Part | App / file | What you see |
|---|---|---|
| Debloat | `PROMPT.md`, `tools/disable.sh`, the TV's `examples/<model>/debloat.txt` | Ads, tracking and unused apps disabled (never uninstalled), reversible with `tools/restore.sh` |
| Home screen | `addons/home-plus` (Home Plus) | No app grid. Clock, Gregorian + Hijri date and the next Islamic day with its calendar date, greeting with the next adhan; round buttons ☰ Apps, 🎙 Assistant, 🕌 Adhan on/off, 🌙 Screensaver, Inputs, Wi-Fi, ⚙ Settings; Top stories (4 at a time, gliding); player card; two Arabic words (one from the Quran); markets strip; Makkah / Madinah / Al-Aqsa pictures crossfading behind it all; apps in a left rail (Left or ☰, Pin, hold OK to keep an app on top) |
| Screensaver | Home Plus `HomeDream` | After 10 idle minutes (or 🌙): the holy-place pictures behind tiles: date and Hijri calendar, weather + Wi-Fi + prayer times, what is playing, and a large Top stories tile with every headline in full; markets along the bottom |
| Now playing | `addons/now-playing` | What plays in Spotify/YouTube Music/YouTube: card with ⏮ ⏯ ⏭, a scrolling synced lyric line (LRCLIB), Continue watching with the video's picture; hides one minute after music stops |
| Today | `addons/home-info` | News (World, India, US, Tech, Geopolitics), USD/INR and chosen stocks, Arabic word of the day and Quran word of the day, weather, prayer times and the adhan at each prayer's start time |
| Voice (optional) | `addons/tv-agent` | Hold a remote button and speak: opens apps, searches, selects, volume, turns the TV off; works offline, uses Claude only when asked ("Ask Claude …") |

## The personal settings (change these for a new home)

`addons/home-info/app/src/main/res/values/theme_settings.xml`

| Setting | Original TV | For India, for example |
|---|---|---|
| `prayer_source` | `iacc` (IACC Plano mosque table) | `aladhan` (calculated for any city) |
| `prayer_label` | `IACC Plano` | `Hyderabad` (any short name) |
| `prayer_city`, `prayer_country` | Plano, United States | Hyderabad, India |
| `prayer_method` | 2 (ISNA) | 1 (Karachi, usual in India) |
| `prayer_school` | 0 | 1 (Hanafi Asr) |
| `temperature_unit` | fahrenheit | celsius |
| `stocks` | INR=X, IOC.NS, SANOFI.NS, SUZLON.NS, NMDC.NS | any Yahoo symbols (`.NS` NSE, `.BO` BSE) |

`addons/home-plus/app/src/main/res/values/theme_settings.xml`: `hijri_adjust` (0, or -1 where the Islamic month
usually starts a day later than in Saudi Arabia).

## Install

After the debloat and the settings: `TV_HOST=<tv ip> themes/sarfaraz/install.sh` (add `WITH_AGENT=1` for the voice
assistant). It installs, in order: the CleanYourTV launcher (which disables the stock launcher safely and keeps the
remote's button helper), Now Playing, Today, Home Plus, and sets the screensaver to 10 minutes. Needs Android 8+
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
