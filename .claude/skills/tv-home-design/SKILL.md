---
name: tv-home-design
description: The owner's design system and standing decisions for the Home Plus TV home screen and its screensaver (addons/home-plus). Use before changing anything a person sees on the TV — layout, rows, tiles, glass, motion, header, markets strip, apps grid, Cast, screensaver — so the change keeps every rule the owner has already set.
---

# Home Plus design system

Home Plus (`addons/home-plus`) is the TV's home screen; HomeDream is its screensaver. Data comes from Home Info
(`addons/home-info`, see the `tv-home-data` skill). Build and check with `tv-deploy` and `tv-verify`.

What is on screen today is described in `docs/UI.md`; later decisions there and in the last sections here replace earlier ones.

Every rule below came from the owner. Do not undo one without being asked.

## Screen and space

- The TV is 1920×1080 at 320 dpi: **960 × 540 dp**. Everything on the first screen must fit in that, with no
  vertical scrolling needed to see it.
- The first screen, top to bottom (measured budget, dp):

| Part | Height | Notes |
|---|---|---|
| Top padding | 10 | |
| Header line 1 | 34 | Greeting + next adhan · **words-of-the-day pane** · buttons |
| Header line 2 | ~40 | Clock 34sp · PM · date · Hijri date · next Islamic day, **one line** |
| Top stories row | ~81 | Picture tiles 160×56, gliding **left to right** |
| Netflix India Top 10 | ~75 | Tiles 92×52 |
| Indian series (Prime Video + YouTube) | ~75 | Tiles 92×52 |
| Hollywood greats | ~75 | Tiles 92×52 |
| Spotify | ~75 | Cover + name tiles 150×52 |
| Spare | — | Goes **above** the markets (`pinAppsHint()`), never below |
| Markets strip | ~34 | Scrolling right to left, stock news after each stock |
| Gap | 5 | |
| "▼ Scroll down for apps ▼" capsule | 22 | Glossy glass, **exactly on the bottom edge** |

- Below the fold: the player card (only while something plays or a video can be resumed), then **Apps**: a grid of
  banners, six per line, with the "APPS · Hold OK…" title. The title must not show on the first screen.
- Adding a row means taking height from the others. Re-measure with a screenshot; never let the capsule leave the
  edge or the markets lift off it.

## Header

- Line 1: greeting with the next adhan time, then the words-of-the-day pane (Quran word + everyday Arabic word,
  gliding right to left inside a clipped glass capsule; `setClipToOutline(true)` or the text spills over the
  buttons), then round buttons ☰ 🎙 🕌 🌙, pills 📲 Cast and Inputs, round 📶 and ⚙.
- Wi-Fi is an icon only (the name goes in its content description) — the words pane needs the width.
- 🎙 opens the TV's **Google Assistant** (`Intent.ACTION_ASSIST`, handled by `com.google.android.katniss`); TV Agent
  only as a fallback.
- 📲 Cast explains mirroring: iPhone/iPad and Mac over the TV's built-in **AirPlay** (the receiver is always on and
  advertises the TV's device name); Windows (Win+K) and Android over **Miracast**, opening `com.vt.miracast`.
  FaceTime/WhatsApp calls are mirrored from the phone; the TV has no camera and no such apps.

## Media rows

- Rows are built in code (`makeLane`) inside `mediaRows`. Each row **drifts by itself**: speed eases toward a new
  random target every 5–11 s; about one change in six turns it back for a few seconds, then it carries on. Stories
  run left to right, picks right to left. Tiles leaving one end go round to the other.
- **The app rail must stay reachable from the rows.** Rows go round without end, so there is always a tile further
  left; Left on the **leftmost visible tile** of a row opens the rail (`atLeftEdgeOfRow`). Inside the rail, Left
  is swallowed and Up/Down stop at its ends — otherwise focus jumps to a tile scrolled off the left edge and the
  rail closes at once. The edge marker reads ◀ A P P S. (Bug the owner hit, fixed 2026-11-14.)
- A row **stops while the remote is in it**. Default focus on Home is the ☰ button, so every row keeps moving and
  the page stays at the top.
- Picks are **small**: 92×52 (stories 160×56). Focused tiles grow 1.10–1.12× with a white rim.
- **Hold OK on a pick**: "✓ Already watched — hide it" (kept in prefs `watched`, gone for good), "▶ Open in …",
  and "↺ Show hidden titles again (N)" once anything is hidden. A focused pick shows "HOLD OK · WATCHED?".
- OK opens: Netflix title page (`https://www.netflix.com/title/<id>`), Prime Video search
  (`https://app.primevideo.com/search?phrase=`), YouTube search, Spotify playlist (`spotify:playlist:<id>`), a
  story in the browser.
- The old big "LIVE · TOP STORIES" text board is **hidden** (`leftColumn` gone). The Top stories **picture row**
  stays. When the owner says "remove the bottom story board" they mean the old text board, not the row.

## Glass — glossy but sober

- Panes (`card.xml`, `glass.xml`, pills, round buttons, capsules): a deep smoky translucent body, a **faint** sheen
  only along the top edge (white at most `#1F`–`#20`), a quiet hairline (`#2E`–`#38`). Focused: a clean white edge.
- **Nothing is laid over a picture.** Tiles get only a hairline edge (`pick_tile.xml`), white rim when focused. The
  owner rejected a glass sheen across posters.
- No corner brackets. The faint cyan grid behind everything (`HudView`) and the slow scan line may stay.
- Accent colours: cyan `#67E8F9` for section titles, gold `#E9C46A` for Islamic dates, Netflix red, Prime blue,
  YouTube red, Spotify green on badges only.
- Android 11 has no live blur; do not fake it with heavy overlays.

## Markets strip

- Switched off since 26 December 2026: the owner wants no market or stock information on the TV, and `stocks` in
  theme_settings.xml is empty. Do not bring it back unless the owner asks.
- When on, items came from `home-info` `stocks`, in ₹ or **$** by Yahoo's `meta.currency`.
- Runs right to left without end; each stock followed by "◆ headline" when there is real news (see `tv-home-data`).

## Apps grid

- Hold OK on an app: **Move** (arrows carry it, OK/Back drops it; order saved in prefs `app_order`, the rail
  follows), Keep at / Remove from the top (★), **Uninstall** (system dialog via `ACTION_DELETE`; built-in apps open
  App info instead), App info. Needs `REQUEST_DELETE_PACKAGES` in the manifest.

## Screensaver (HomeDream)

- Background: 17 credited Wikimedia Commons photos (`assets/photos`, `CREDITS.txt`) plus 5 drawn holy places,
  shuffled. Each drifts (Ken Burns: zoom in or out with a small random pan) for 20 s, then crossfades. Use
  `ViewFade` for the alpha so it does not cancel the drift.
- The current photo's place, author and licence show in a small capsule (CC BY-SA requires it).
- Glossy sober glass, more translucent so the photo shows. Shows clock, date, **time zone** (name · abbreviation ·
  UTC offset · town), Hijri date, next Islamic day, **weather with the condition beside the temperature**, Wi-Fi,
  prayer times, headlines, what is playing, scrolling markets.

## Adhan

- While the adhan plays nothing else may sound until it ends (see `addons/home-info` AdhanService and the
  `tv-verify` skill). Back only hides the adhan panel; Stop is the only way to cut it short.

## Before you finish a design change

1. Screenshot the first screen and check the budget above (capsule on the edge, markets just above it).
2. Move the remote into a row and confirm it stops; out again and it moves.
3. Update `addons/home-plus/README.md` in the same words the owner would use.

## Android 14 restyle (owner asked 2026-12-13) — supersedes the glass rules above where they differ

- The TV itself is Android 11 (Hisense); only Home Plus can look like Android 14 / Google TV.
- Surfaces are solid tonal greys (`#262830`/`#2B2D35`), radius 28dp panes, 20dp pills, 16dp tiles; no sheen, no hairline.
  Focus is white: white fill + dark text on pills/buttons, a 3dp white rim on tiles and cards.
- Background is a near-black neutral with one soft blue-violet glow (`bg.xml`); HudView grid and scan line are hidden.
- Row titles are sentence case, white, 11sp, no cyan dot. The 960×540 budget above is unchanged.

### Google TV layout (owner chose "remove them from Home", 2026-12-13) — supersedes the first-screen budget and rows above

- Home is now: slim header (greeting, clock, dates, buttons) → **hero card** (150dp, follows the focused pick: platform,
  title, tag, picture fading in from the right; `showHero`) → rows Netflix / Indian series / Hollywood / Spotify with
  larger tiles (picks 132×74, Spotify 200×74, titles 15sp) → Apps below. The page scrolls.
- **Top stories, Markets and the words pane are no longer on Home** (stories lane never fills, markets forced GONE,
  words pane INVISIBLE to keep the header spacing). They still show in the screensaver (stories, markets).

### Later Google TV refinements (2026-12-13)

- **Apps row** (first 14 apps, favourites first) sits under the hero; the full grid stays at the bottom of the page.
- **The left apps rail, its ◀ APPS edge marker, the ☰ button and the 🌙 screensaver button are removed** (`openRail()` is a
  no-op; default focus is the 🎙 button). The earlier "Left opens the rail" rule no longer applies.
- **Billboard hero**: on each pick the details slide in, then the picture zooms and drifts for 14 s (`showHero`). No video,
  no sound — Netflix trailers are not available, and nothing may sound during the Adhan.

### Closing changes (2026-12-13)

- The **"Scroll down for apps" capsule is removed** (`appsHint` GONE). Every app is listed as a normal **All apps** section
  at the end of the page, under the Apps row and the picks rows.
- **TV Agent was uninstalled** at the owner's request (APK backup: `~/Personal/AndriodTV/backups/tvagent-base.apk`). The 🎙 button and a
  **Google Assistant tile** (first in the Apps row) open the TV's default assistant; there is no TV Agent fallback.

### Hero trailer (2026-12-13)

- Resting ~1.8 s on a pick looks up "<title> official trailer" with the YouTube Data API (cached in prefs `trailer:<title>`; a failed
  call backs off for an hour) and plays it **muted** in a WebView behind the hero text, on the right. Never any sound (Adhan rule).
- Needs `youtube.api.key=...` in `addons/home-plus/local.properties` (git-ignored, becomes `BuildConfig.YOUTUBE_API_KEY`). Without a
  key the WebView is not created and the animated billboard is all you get. Trailers may show YouTube ads without Premium.
