# TVHomeSkill

A custom home screen for a Hisense Android TV — and the Claude Code skills and agent that design, build, install and
check it. Built on the open-source [CleanYourTV](https://github.com/Gathin23/cleanyourtv) launcher add-ons.

![Home screen, with the new parts numbered](docs/screenshots/1-home.png)

## What the TV does

- **Home screen (Home Plus)** — a two-line header with the time, Gregorian and Hijri dates, the next Islamic day and
  next adhan, a gliding *words of the day* pane, and buttons for apps, Google Assistant, adhan on/off, screensaver,
  Cast, inputs, Wi-Fi and settings. Five rows that drift on their own and stop while the remote is in them:
  - Top stories with pictures (BBC, NDTV, Times of India, NYT)
  - Netflix India Top 10, live every week
  - Indian series on Prime Video and YouTube
  - Hollywood greats
  - Spotify playlists (India's charts, Bollywood, Punjabi, Telugu, global)
- Hold OK on a pick to mark it **already watched**; hold OK on an app to **move, keep at the top or uninstall** it.
- Left on the leftmost tile of any row (or ☰, or Menu) opens the **app rail** on the left edge.
- A **markets ticker** with each stock's latest news and US funds in dollars; every app in a grid below.
- **Cast** guide for mirroring an iPhone (FaceTime, WhatsApp video), Mac, Windows PC or Android phone over the TV's
  built-in AirPlay and Miracast.
- **Screensaver** — credited photos of mosques and holy places drifting behind glossy glass, with time zone,
  weather, prayer times, headlines and markets.
- **Adhan** at each prayer time; nothing else plays until it finishes, then what was playing resumes.

Every screen, annotated: [docs/SCREENSHOTS.md](docs/SCREENSHOTS.md).

## What's in this repository

| Branch / folder | What it is |
|---|---|
| `main` → `.claude/skills/tv-home-design` | The design rules: one-screen layout, sober glossy glass, drifting rows, menus, screensaver, adhan |
| `main` → `.claude/skills/tv-home-data` | Every data source (Netflix Top 10, picks, Spotify, news with pictures, stocks, photos) and how to add one |
| `main` → `.claude/skills/tv-deploy` | Build, install and screenshot on the TV, with the gotchas |
| `main` → `.claude/skills/tv-verify` | The checklist to run on the TV before calling a change done |
| `main` → `.claude/agents/tv-home-orchestrator.md` | Runs a request end to end: design → build → install → verify → docs → commit |
| `main` → `docs/` | Annotated screenshots of every screen |
| **`tv-code`** branch | The TV code itself: `addons/home-plus` (home screen + screensaver), `addons/home-info` (data, prayer times, adhan), `addons/now-playing`, `addons/tv-agent`, launcher changes and the personal theme, on top of CleanYourTV |

`skills/` and `agents/` at the top of `main` are shortcuts into `.claude/`, where Claude Code loads them from.

## Using it

1. Clone `main` and open the folder in Claude Code; the skills and the agent load automatically.
2. Check out the `tv-code` branch somewhere (locally it lives in `~/Personal/AndriodTV/cleanyourtv`, branch
   `sarfaraz/tv-home`) — the agent works there.
3. Ask for a change, for example: *"Use the tv-home-orchestrator agent to add a cricket scores row."* The agent
   applies the design rules, builds the add-on, installs it on the TV over ADB (`TV_HOST` = the TV's address),
   checks it with screenshots and commits.

Building needs JDK 17 and the Android SDK (platform 34); installing needs ADB debugging enabled on the TV. See the
`tv-deploy` skill for the exact commands.

## Credits

Screensaver photos: Wikimedia Commons Featured pictures, credited on screen and in
`addons/home-plus/app/src/main/assets/photos/CREDITS.txt` on the `tv-code` branch (CC BY / CC BY-SA / public domain).
Launcher base: CleanYourTV by Gathin23.
