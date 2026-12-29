# TVHomeSkill: the TV code

Exactly what runs on the TV: a calm home screen built around prayer times and the adhan, on top of the open-source
[CleanYourTV](https://github.com/Gathin23/cleanyourtv) launcher. The docs, screenshots and the Claude Code skills are
on the [`main`](https://github.com/masarfaraz03/TVHomeSkill) branch.

| Folder | What |
|---|---|
| `addons/home-plus` | Home: greeting, clock, Gregorian and Hijri dates, prayer times, cricket, suggestion card, apps; the prayer calendar screensaver |
| `addons/home-info` | Today: prayer times for your place or IACC Plano, the adhan, headlines, weather, Arabic and Quran words |
| `addons/now-playing` | What is playing, with lyrics, for Home's player card |
| `addons/ask-ai` | Ask by voice, keyboard or phone |
| `launcher` | The CleanYourTV launcher: hands the stock launcher over safely and serves the remote's buttons |
| `themes/sarfaraz` | `install.sh` installs everything in order |
| `tools` | `tv.py` (ADB over the network), install helpers, debloat and restore |
| `examples`, `docs/devices` | Debloat lists and notes for Xiaomi and Redmi TVs |

Install: `TV_HOST=<tv ip> themes/sarfaraz/install.sh` (needs JDK 17, Android SDK 34 and `tools/venv`, see `main`'s
`docs/SETUP.md`). For a Xiaomi Mi TV, read [docs/MI-TV.md](docs/MI-TV.md).

Everything else from CleanYourTV (other add-ons, themes, device lists, tests) was taken out on 29 December 2026 because
it isn't on the TV. It is still in the upstream project and in this branch's history.

Licence: see `LICENSE` (CleanYourTV's).
