# Screens and controls

The TV is 1920×1080 (960×540 dp). Screenshots were taken on an Android emulator set to Hyderabad, not on the TV, so
the profile picture is a placeholder.

## Home

![Home](screenshots/home.png)

From top to bottom:

| Area | What is in it |
|---|---|
| Header | Picture (OK changes the accent colour), greeting and next adhan; buttons 🎙 Assistant, 🕌 adhan on/off, 🗓 prayer calendar, 🔊 test adhan, Cast, Inputs, Wi-Fi, Settings |
| Clock line | Time, date, Hijri date, next Islamic day |
| Prayer chips | Fajr, Dhuhr, Asr, Maghrib, Isha; the next one in gold |
| Cricket | Up to three matches |
| Large card | One suggestion at a time; OK opens it |
| Apps | Google Assistant, your apps, All apps, Continue watching |

## Prayer calendar

![Month view](screenshots/calendar.png)

Opens on mosque photos with the day's times on top and month tiles on the right. **Up/Down** choose a tile, **OK**
opens a month (above) or turns the recitation on and off, **Back** returns to the photos, any other key leaves.
**Left** goes to the surah and reciter buttons; **OK** opens the list. In the surah list **OK** plays a surah and
**Right** adds it to the default list or removes it.

## Where are you?

![Location](screenshots/location.png)

City, country, calculation method, Asr school. **Show today's times** previews them; **Use these times** saves.

## Design rules

- Dark, near-black background; solid rounded cards; white marks the focused item; gold for Islamic dates and the next
  prayer.
- Large readable text, nothing scrolling sideways in the screensaver.
- Nothing else makes sound during the adhan.

The longer history of decisions is in `.claude/skills/tv-home-design`; where it differs from this page, this page
describes what is built.
