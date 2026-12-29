# Home Info ("Today")

Feeds Home's info band (the launcher's `info_package`): a scrolling NEWS ticker, and under it the day's USD/INR rate
and an Arabic word of the day with its English and Urdu meaning. The **Today** tile shows all of it on one page.

- **News**, refreshed every 30 minutes while Home is used, 3 headlines from each Google News RSS feed: wars and
  strikes (World), India top stories, US top stories, technology, and geopolitics (diplomacy, sanctions, foreign
  policy, G20, UN Security Council). Edit `FEEDS` in `Fetch.java` to change topics.
- **USD/INR** from open.er-api.com (no key), refreshed every 6 hours.
- **Arabic words**: 45 everyday words and 32 words from the Quran with surah:ayah (`Words.java`), one of each per
  day, offline.
- **Stocks**: USD/INR (INR=X), IOC.NS, SANOFI.NS, SUZLON.NS, NMDC.NS from Yahoo Finance's chart endpoint (no key),
  latest price against the previous trading day's close, every 15 minutes.

Package `com.gathin.homeinfo`, permission `INTERNET` only. No background job: it fetches when Home asks and the data is
stale. The launcher itself stays offline and only reads `content://com.gathin.homeinfo/items`.

```sh
TV_HOST=192.168.1.50 TV_ADB_BINARY=~/platform-tools/adb addons/home-info/build-and-install.sh
TV_HOST=192.168.1.50 TV_ADB_BINARY=~/platform-tools/adb addons/home-info/build-and-install.sh --uninstall
```

## Where the prayer times are for

The first time Home opens, the TV asks **Where are you?** It fills in the town of the internet connection, you correct it
if needed, choose the calculation method and the Asr school, look at today's times, and press **Use these times**. It
warns if the TV's time zone does not match the place. Change it later in the **Today** app ("change location").
The calendar screensaver and Home follow the same choice. Calculated times come from api.aladhan.com (no key) and have
no iqamah or Jumu'ah times.

To build your own copy that never asks, add `prayer.source=iacc` (or `aladhan`, with `prayer_city` and
`prayer_country` in `theme_settings.xml`) to `local.properties`. The sections below about IACC apply to `iacc` only.

## IACC prayer times and the adhan

- Times come from the IACC (Islamic Association of Collin County, Plano) website's monthly table,
  `planomasjid.org/monthly-prayer-schedule-<year>/` (this month and next, refreshed daily). Begins and iqamah times
  for Fajr, Dhuhr, Asr, Maghrib and Isha, plus Sunrise.
- The adhan plays at each prayer's **start (Begins) time**, all five prayers, from exact alarms for today and the next
  two days, set again after every adhan, after a reboot and whenever Home reads the times. A TV switched off with
  the power button cannot start the app, so an adhan in that time is not played; the later ones still are. Nothing else plays until it ends: whatever was playing is paused first (media
  PAUSE key plus exclusive audio focus) and resumed after, and anything started during the adhan (a shortcut
  button, the remote's Play) is paused again within about a second. A small panel shows Stop, the only way to cut
  it short; Back just hides the panel. An alarm more than 10 minutes late (TV was off) is skipped.
- The IACC site shows the new year's months on an older year's page, so older pages are tried until one's heading matches.
  A failed try waits an hour and the stored times stay. One day's stored times:
  `adb shell content query --uri content://com.gathin.homeinfo/prayers/2027-01-15`.
- `network_security_config.xml` trusts one more public root, for planomasjid.org only: Android 11 does not carry it.
- Test it now: `adb shell "am broadcast -n 'com.gathin.homeinfo/.AdhanService\$TestReceiver'"` (adb only).
  Add `--ez silent true` to see the panel without sound, `--es prayer Fajr` for the Fajr recording.
- Learning guide: the panel follows the recording: the phrase being called, a line for how high the voice is (high,
  normal, low) and a boy whose mouth opens with it. The line is that muezzin's melody, measured from the recording into
  `app/src/main/assets/guide_<recording>.json`; a recording without such a file gets the plain small panel. The rules
  shown come from the sources named in `AdhanGuide.java`. Size: `adhan_panel_percent` in `theme_settings.xml`. The boy is
  drawn by `tools/adhan_boy.py` (needs Chrome): `uv run --with pillow python tools/adhan_boy.py app/src/main/res/drawable-nodpi 660`.
- Volume: a TV turned down low is raised for the adhan only, to `adhan_min_volume` (`adhan_min_volume_fajr` for Fajr) in
  `theme_settings.xml`, and put back after.
- Sound: `app/src/main/res/raw/adhan.ogg`, "Beautiful adhan.ogg" from Wikimedia Commons, CC0. To use your own, add
  `adhan_voice.ogg` (all prayers) and optionally `adhan_voice_fajr.ogg` (Fajr, with its extra line) next to it and
  reinstall. Those two are git-ignored, so a recording without a free licence stays on your machine.
- Weather: the town from the internet connection (ipwho.is, once a day), then Open-Meteo every 30 minutes, °F.
