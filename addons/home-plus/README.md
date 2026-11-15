# Home Plus

A calm home screen for the TV with no app grid:

- **Header:** greeting, clock, the day and date, the Hijri date and the next Islamic day (offline, Umm al-Qura; set
  `hijri_adjust` in the app's preferences code if your moon sighting differs), and round buttons: ☰ apps,
  🎙 TV Agent, Inputs (Live TV, HDMI, AV), the Wi-Fi network, ⚙ Settings.
- **Top stories:** four whole headlines with coloured topic tags (World, India, US, Tech, Geopolitics) that glide up
  one at a time every 7 seconds. OK opens every headline in the Today app. Data from `addons/home-info`.
- **Player card** (only when there is a player, playing or paused): app, title, artist, a one-line lyric that glides
  right to left (time-synced to the song when LRCLIB has synced lyrics, else the plain lyrics in a slow loop; hidden
  when there are none), ⏮ ⏯ ⏭ and Open. Data and
  controls from `addons/now-playing` (`content://com.gathin.nowplaying/now`, `call("toggle"|"next"|"previous")`).
- **Continue watching:** after you leave a video app (YouTube, Netflix…), the same place shows the video's still
  picture, title and ▶ Resume for up to 3 hours, silently. Music shows ⏮ ⏯ ⏭ and hides one minute after it stops.
- **Words of the day:** one word from the Quran (with surah:ayah) and one everyday Arabic word, each with English and
  Urdu; the card steps aside when the player card needs the room.
- **Markets ticker** along the bottom, running right to left without end: USD/INR, IOC, Sanofi India, Suzlon and NMDC
  and the US funds DFVX, FSPGX, VEXRX and VITAX (in $), against the previous close (▲ green, ▼ red), each followed by its latest headline when there is one (Google News,
  last three days; quote pages skipped). Prices every 15 minutes, news hourly, via Home Info. Change the list, and the
  words a headline must contain, in `stocks` in `home-info/app/src/main/res/values/theme_settings.xml`.
- **Media rows** under the header, the page scrolling down from there: **Top stories** with pictures (BBC World and
  Tech, NDTV, Times of India, NYT US; OK opens the story in the browser), then **Netflix India Top 10** (series and
  films, Netflix's public Top 10 page), **Indian series** on Prime Video and YouTube, and **Hollywood greats**
  (curated in `home-info/.../Picks.java`, posters from Wikipedia), and **Spotify** playlists (India's charts,
  Bollywood, Punjabi, Telugu and global hits; cover and name from Spotify's public oEmbed; OK plays in Spotify). Each row drifts by itself: its speed eases toward a
  new target every few seconds and now and then it slows, turns back and picks up again; stories run left to right,
  picks right to left. A row holds still while the remote is in it. OK opens the Netflix title page or a Prime Video /
  YouTube search. **Hold OK** on a pick: "Already watched — hide it" (gone for good), Open, and "Show hidden titles
  again" once something is hidden.
- **Words of the day** in a slim glass pane after the adhan time, gliding right to left.
- **Apps** below the markets (scroll down; a glass "scroll down for apps" capsule sits on the bottom edge of the
  first screen): every app as a banner, six to a line. Hold OK: **Move** (arrows carry it, OK puts it down; the order
  is saved and the rail follows), Keep at the top (★), **Uninstall** (the system asks to confirm; built-in apps open
  App info instead), App info.
- 🎙 opens the TV's Google Assistant. 📲 Cast explains AirPlay (iPhone FaceTime/WhatsApp, Mac) and Miracast
  (Windows Win+K, Android) to this TV and opens Screen Sharing.
  The app rail on the left edge is still there too.
- **Look:** neon glass cards (cyan to violet edge, lit when focused), a faint HUD grid with corner brackets, a band of
  light that sweeps down every few seconds, and a glow behind the clock. The header is two slim lines: the greeting
  with the buttons in a row at the top right, then the time, date, Hijri date and next Islamic day side by side.
  A headline keeps to one line when two would not fit whole; the video still picture hides when the column is short.
- The next Islamic day shows its calendar date too: "Next: Isra and Mi'raj · Tue 5th Jan (in 64 days)".
- **App rail:** every app, hidden at the left edge (marked ◀ A P P S). Left from the leftmost tile you can see in any
  row (or from the left of the header), Menu or ☰ slides it in; Left inside the rail does nothing, so it stays open; the
  focused app's art grows and its name lights up; a slim line with A P P S marks the edge; Right, Back or leaving it closes it. **Pin** keeps a slim icon
  column on screen that widens while you are in it, and the right-hand cards step down a size. Hold OK on an app to keep it at the top (★).

The old launcher (`com.gathin.tvhome`) stays installed: its InputKeyService still serves the remote's app buttons and
the Peacock hold for TV Agent. Home Plus switches that helper and TV Agent back on if standby turned them off
(`WRITE_SECURE_SETTINGS`, granted by the install script).

## Install / go back

```sh
TV_HOST=192.168.1.50 TV_ADB_BINARY=~/platform-tools/adb addons/home-plus/build-and-install.sh
TV_HOST=192.168.1.50 TV_ADB_BINARY=~/platform-tools/adb addons/home-plus/build-and-install.sh --back   # old launcher
```

## Picture-in-picture

Android lets only the playing app shrink itself into a corner window. YouTube, Netflix, Prime Video and Spotify on
Android TV don't offer it on this set, so Home cannot put their video in a corner. A Live TV / HDMI preview window
on Home (TvView) is possible as a later addition.

## Screensaver (HomeDream)

Home Plus is also the TV's screensaver (`screensaver_components = com.gathin.homeplus/.HomeDream`, after 10 minutes
idle). Behind it, 17 photos of mosques and holy places from Wikimedia Commons' Featured pictures (Masjid al-Haram,
Dome of the Rock, Al-Aqsa, the Blue and Süleymaniye mosques, Taj Mahal, Alhambra, Córdoba, Shah and Nasir al-Mulk
mosques, Imam Reza shrine, Kairouan, Bibi-Khanym and more; `app/src/main/assets/photos/`, authors and licences in
`CREDITS.txt`) and the five drawn holy places, shuffled each time. Every picture drifts while it is on screen, a slow
zoom in or out with a small pan in a random direction, then crossfades to the next every 20 seconds; the place, author
and licence show in a small capsule in the corner (CC BY-SA requires it). Over them, sober glossy glass: the clock,
date, **time zone** (name, abbreviation, UTC offset, town), Hijri date and next Islamic day; the **weather**
(temperature with the condition beside it, high, low, town), Wi-Fi and IACC prayer times; headlines; what is playing;
and the markets along the bottom, running right to left when they do not fit. Tiles drift a little each minute. Any
key wakes the TV.

## Background and adhan switch

- Home's background is the same picture set as the screensaver (Makkah, Madinah, Al-Aqsa, geometry, crescent),
  crossfading every minute under a dark tint so the cards stay readable.
- 🕌 in the top bar turns the adhan on or off (🔕 when off). It calls the Today app
  (`content://com.gathin.homeinfo`, `call("set_adhan", "1"|"0")`), which cancels or schedules the alarm; the greeting
  line shows "Adhan Isha 6:45 PM" or "Adhan off".
- 🌙 in the top bar starts the screensaver now (the system starter, so it shows the chosen screensaver, HomeDream); any key returns to Home.
