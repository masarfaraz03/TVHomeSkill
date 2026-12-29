# TVHomeSkill

A calm home screen for an Android TV, built around prayer times and the adhan, plus the Claude Code skills and agent
that design, build, install and check it. Built on the open-source [CleanYourTV](https://github.com/Gathin23/cleanyourtv)
launcher add-ons and first set up on a Hisense TV (Android 11).

![Home screen](docs/screenshots/home.png)

## It asks where you are

On a new TV the first thing Home does is ask **Where are you?** Type your city and country, choose the calculation
method and the Asr school, check today's times, and press **Use these times**. Prayer chips, the adhan, the weather and
the prayer calendar all follow that place. Change it later in the **Today** app ("change location"). Set the TV's own
time zone to match; the screen warns you if it does not.

![Where are you?](docs/screenshots/location.png)

## What you get

| Part | In short |
|---|---|
| **Home** (Home Plus) | Clock, Gregorian and Hijri dates, next Islamic day, the five prayer times, cricket scores, a large suggestion card, your apps |
| **Prayer calendar** screensaver | Photos of mosques, a month calendar with adhan times, short surahs; closes itself before each adhan |
| **Today** (Home Info) | Prayer times, adhan, headlines, weather, Arabic and Quran word of the day |
| **Now Playing** | What is playing, with lyrics and controls on Home |
| **Ask AI** | Ask by voice, keyboard or phone; opens apps and titles, changes Home |

- [Features](docs/FEATURES.md): everything that was added, part by part
- [Screens and controls](docs/UI.md): what is on each screen, the remote, the design rules
- [Setup](docs/SETUP.md): install it on your own TV
- Xiaomi Mi TV: `docs/MI-TV.md` on `tv-code`; the same code works there

## Where things are

| Where | What |
|---|---|
| `main` (this branch) | These docs, and `.claude/` with the design, data, deploy, verify and (optional) remote-button skills and the orchestrator agent |
| [`tv-code`](https://github.com/masarfaraz03/TVHomeSkill/tree/tv-code) branch | The TV code and nothing else: `addons/home-plus`, `addons/home-info`, `addons/now-playing`, `addons/ask-ai`, `launcher/`, `themes/sarfaraz/`, plus Xiaomi and Redmi debloat lists for a Mi TV |
| [`azaan-starshare-fix`](https://github.com/masarfaraz03/TVHomeSkill/tree/azaan-starshare-fix) branch | The adhan fix on its own; now part of `tv-code` |

`skills/` and `agents/` are shortcuts into `.claude/`, where Claude Code loads them from. To change the TV with Claude
Code, open this branch, check out `tv-code` next to it, and ask, for example: *"Use the tv-home-orchestrator agent to
add a football scores card."*

## Not in the repository

Kept out on purpose, so a fresh clone differs from the original TV:

- Adhan voice recordings without a free licence (a CC0 adhan is included and used instead)
- Recitation audio (the prayer calendar streams it from Quran.com and QuranicAudio)
- API keys, the owner's name and picture (`local.properties`, git-ignored)

## Credits

CleanYourTV by Gathin23. Mosque photos: authors and licences in `PHOTOS.txt` and `CREDITS.txt` next to the pictures on
`tv-code`. Quran text: Tanzil. English: Talal Itani (ClearQuran). Word timings: quran-align by Collin Fair (CC BY 4.0).
Cricket scores: SportScore.
