# Features

State of the `tv-code` branch, December 2026.

## Home (Home Plus)

- Greeting with the next adhan, clock, date, Hijri date and the next Islamic day (worked out on the TV).
- The five prayer times, with the next one highlighted and counting down.
- Adhan on/off button, prayer calendar button, adhan test button.
- Cricket card with live and coming matches, hidden when there are none.
- Large card that goes through suggestions (Netflix India Top 10 and picks); OK opens the one shown.
- Apps row, then every app. Hold OK to move, keep at the top, uninstall or see app info. The last two tiles open
  **All apps** and **Continue watching**.
- Player card while music or video plays.
- Cast guide for mirroring an iPhone, Mac, Windows PC or Android phone.
- Morning greeting the first time Home shows between 5 AM and noon.
- After 10 idle minutes the prayer calendar opens. The TV stays on.
- Closes apps you are not using (keeps the four latest, closes any left for 15 minutes; never the one playing).
- Remote: Peacock button opens Spotify, holding it opens Ask AI listening.

## Prayer calendar (screensaver)

- 56 mosque photos, each with its name and place.
- Today's adhan and iqama times, month tiles, and a month calendar with Hijri dates.
- Short surahs, one ayah held still with its English; the word being recited turns gold. Sound is off until you choose it.
- Closes itself just before each adhan.
- Iqama and Jumu'ah times show only for the IACC (Plano) source. Other places get adhan times only.

## Today (Home Info)

- Prayer times for your place (api.aladhan.com), or the IACC Plano masjid's own table.
- Adhan at all five times. Other sound is paused and resumes afterwards; the panel has Stop.
- A small guide while the adhan plays: the phrase, how high the voice goes, and a cartoon boy whose mouth and head follow it.
- Turns a quiet TV up for the adhan and puts the volume back.
- Headlines (World, India, US, Tech, Geopolitics), weather, everyday Arabic word and Quran word.

## Now Playing

Reads what Spotify, YouTube Music or YouTube is playing, with synced lyrics where available.

## Ask AI

Speak with the remote, type, or send from a phone on the same Wi-Fi. Works with a free service by default, or your own
Gemini or Claude key entered on the TV. Opens apps, websites and titles, controls volume and playback, and can hide or
move parts of Home. Details in `addons/ask-ai/README.md` on `tv-code`.

## Switched off (code kept)

- Markets and stocks (`HomeOptions.MARKET`, `Fetch.MARKET`): nothing is fetched or shown, and no symbols are listed.
- Left app rail, and the separate Netflix, Indian series, Hollywood and Spotify rows.
- Standby after 10 idle minutes (`IDLE_OFF`).

## Known limits

- Some apps ignore the pause request (seen with one IPTV app). The adhan panel then covers the screen so the app
  stops, and Back goes Home. Installed on the TV on 28 December 2026; not yet seen working with that app.
- No adhan while the TV is switched off. After a TV restart, open Home once so the adhan is scheduled.
- The app closer has to be started again after a TV restart.
