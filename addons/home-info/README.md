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

## IACC prayer times and the adhan

- Times come from the IACC (Islamic Association of Collin County, Plano) website's monthly table,
  `planomasjid.org/monthly-prayer-schedule-<year>/` (this month and next, refreshed daily). Begins and iqamah times
  for Fajr, Dhuhr, Asr, Maghrib and Isha, plus Sunrise.
- The adhan plays at each prayer's **start (Begins) time**, all five prayers, from one exact alarm that is set again
  after every adhan and after a reboot. Nothing else plays until it ends: whatever was playing is paused first (media
  PAUSE key plus exclusive audio focus) and resumed after, and anything started during the adhan (a shortcut
  button, the remote's Play) is paused again within about a second. A small panel shows Stop, the only way to cut
  it short; Back just hides the panel. An alarm more than 10 minutes late (TV was off) is skipped.
- Test it now: `adb shell "am broadcast -n 'com.gathin.homeinfo/.AdhanService\$TestReceiver'"` (adb only).
- Volume: a TV turned down low is raised for the adhan only, to `adhan_min_volume` (`adhan_min_volume_fajr` for Fajr) in
  `theme_settings.xml`, and put back after.
- Sound: `app/src/main/res/raw/adhan.ogg`, "Beautiful adhan.ogg" from Wikimedia Commons, CC0. To use your own, add
  `adhan_voice.ogg` (all prayers) and optionally `adhan_voice_fajr.ogg` (Fajr, with its extra line) next to it and
  reinstall. Those two are git-ignored, so a recording without a free licence stays on your machine.
- Weather: the town from the internet connection (ipwho.is, once a day), then Open-Meteo every 30 minutes, °F.
