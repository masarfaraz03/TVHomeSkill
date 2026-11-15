# Prompt for Claude Code: Sarfaraz Theme on a Mi TV (India)

Paste everything below the line into Claude Code, started inside the `cleanyourtv` folder of the Sarfaraz Theme
package. Fill in the three values in angle brackets first.

---

I want my Xiaomi Mi TV set up with the **Sarfaraz Theme** that is in this folder (read `themes/sarfaraz/README.md`
first). The TV was bought in India from Flipkart in 2017 and is on my home Wi-Fi. I am on a Windows laptop.

My details:
- My city for prayer times and weather: **<city, e.g. Hyderabad>**, India
- The stocks I want on the markets strip (or "none"): **<e.g. IOC, NMDC>**
- What is plugged into the TV's USB ports: **<e.g. nothing / pen drive / USB Ethernet>**

Follow `AGENTS.md` and `PROMPT.md` in this folder exactly: they are the safety rules (disable, never uninstall; back
up first; ask me before anything the family uses; one `pm` command per call; never open factory/test apps; close ADB at
the end). Work on the real TV, step by step, and check each step with a screenshot from the TV. Ask me before every
choice that depends on me, and stop and tell me if anything is refused or unclear.

1. **Laptop tools.** Check and, with my OK, install what is missing using `winget`: Git for Windows (you run in Git
   Bash), Python 3, Eclipse Temurin JDK 17, Android SDK Platform-Tools (adb). For building, the Android command-line
   tools with `platforms;android-34` and `build-tools;34.0.0`; the SDK licence must be accepted by me, so show me the
   licence prompt instead of accepting it yourself. Set `JAVA_HOME` and `ANDROID_HOME`. Create `tools/venv` as the
   README says.
2. **Connect.** Tell me exactly how to turn on Developer options and USB/Network debugging on this Mi TV
   (Settings > Device Preferences > About > press OK on Build 7 times). Find the TV's IP (or ask me), run
   `adb connect <ip>:5555`, and tell me when to accept "Allow USB debugging?" on the TV (tick Always allow).
3. **Identify.** Read the model (`ro.product.model`, `ro.product.device`), Android version and SDK, and whether Google
   Play (`com.android.vending`) is installed. Find the matching folder in `examples/` (Xiaomi India models are
   `xiaomi-mitv-axso0/1/2`, `xiaomi-mitv-mssp0..3`, `xiaomi-mitv4i-magnolia`, `xiaomi-mi-tv-4a`, and others) and read
   its notes. Tell me what you found in plain words.
   - **If the SDK is below 26 (Android 7 or older, PatchWall without Google Play):** tell me the theme's apps cannot
     run on this TV. Do only the safe debloat, then recommend a Xiaomi TV Stick 4K (Google Play, Netflix-certified)
     and stop.
4. **Back up** everything into `backup/` before changing anything (PROMPT.md, "Back up first").
5. **Ask me** with one checklist which apps and features my family uses (streaming apps, Google Assistant, Chromecast,
   Miracast/Mi Cast, firmware updates, PatchWall extras). Then **debloat** with the matching `examples/` list plus my
   answers, in small batches with `tools/disable.sh`, a screenshot after each, and a reboot check.
6. **Apps from Google Play only**, each after I say yes, opening the Play Store page on the TV
   (`am start -a android.intent.action.VIEW -d market://details?id=<package>`) or searching by name:
   - Netflix (`com.netflix.ninja`): install only if the TV's Play Store offers it. If it says "not compatible", tell
     me; do not sideload an APK.
   - BrowseHere web browser (`com.tcl.browser`)
   - Screen mirroring: check Chromecast built-in first (Android TV has it); for iPhone mirroring, AirScreen
     (`com.ionitech.airscreen`)
   - Suggest and, if I agree, install from the TV's Play Store: YouTube, Prime Video, **JioHotstar** (Hotstar and
     JioCinema are now one app), SonyLIV, ZEE5, Amazon MX Player, JioSaavn, Spotify, YouTube Music, Waves (Prasar
     Bharati), and a regional one I name (Aha, Sun NXT, Hoichoi). Skip any the Play Store does not offer for this TV.
7. **Theme settings.** Edit `addons/home-info/app/src/main/res/values/theme_settings.xml`: `prayer_source=aladhan`,
   `prayer_label` = my city, `prayer_city`/`prayer_country` = my city and India, `prayer_method=1` (Karachi),
   `prayer_school=1` (Hanafi; ask me if my masjid uses Shafi'i), `temperature_unit=celsius`, and `stocks` with
   `INR=X|USD/INR` first and my stocks as `.NS` symbols (check each symbol exists on Yahoo Finance). In
   `addons/home-plus/app/src/main/res/values/theme_settings.xml` set `hijri_adjust` to -1 unless I say my area follows
   Saudi dates. Show me the changes.
8. **Install the theme**: `TV_HOST=<ip> TV_ADB_BINARY=<path to adb.exe> themes/sarfaraz/install.sh` (ask me whether
   I also want the voice assistant: then `WITH_AGENT=1`). If the launcher step says the stock launcher could not be
   handed over safely, follow its message and the `examples/` notes for my model; do not force it without my OK.
   **Voice assistant and its Claude API key (only if I chose it).** The assistant works without a key for opening
   apps, searching, selecting, volume and turning the TV off; the key is only for "Ask Claude …" requests. Never ask
   me to paste the key into this chat and never type it yourself. Instead: tell me to create one at
   console.anthropic.com > Settings > API Keys (it starts with `sk-ant-api`; the API needs its own prepaid credits
   under Settings > Billing, separate from a Claude Pro plan), then give me this command to run myself in a separate
   Git Bash window from the `cleanyourtv` folder, where I paste the key at a hidden prompt:
   `TV_HOST=<ip> TV_ADB_BINARY=<path to adb.exe> addons/tv-agent/set-key.sh`
   It must print "Key saved on the TV". On a Mi remote there is no button mapped to the assistant: I start it with the
   🎙 button on the home screen (or map a spare remote button in the launcher's `app_keys` if I ask). Afterwards check
   the TV's log for `TvAgent` errors only (never print the key) and tell me if the account needs credits.
9. **Check, with screenshots**, and tell me what works: Home shows the clock, both dates and the next Islamic day, the
   next adhan in the greeting, Top stories gliding, the Arabic and Quran words, the markets strip and the Makkah /
   Madinah / Al-Aqsa background; Left opens the app rail; 🌙 starts the screensaver with all its tiles; play a song
   and see the player card; `content query --uri content://com.gathin.homeinfo/items` shows my city's prayer times
   and the next adhan; ask me to press the remote's Netflix/Prime/YouTube buttons and Home/Back/Input.
10. **Close ADB** as PROMPT.md says (revoke authorisations, debugging off, reboot, `tools/adb-closed.py <ip>` must say
    closed) and give me a short README of what was changed and how to undo it.
