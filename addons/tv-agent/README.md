# TV Agent

A voice assistant for the TV that talks back. Hold the remote button mapped to it (or open its tile) and speak.

**Works on the TV, no API key, nothing sent anywhere** (LocalCommands.java):

| Say | Does |
|---|---|
| "Open Netflix", "launch the Quran app", or just "YouTube" | opens the app (also "prime", "music", "store", "screen share", "files") |
| "Search Surah Rahman on YouTube", "play Mishary on Spotify", "find naats in YouTube Music" | searches in that app |
| "Search ..." / "Play ..." with no app | searches YouTube |
| "Select the second one", "click number 3", "select Al-Baqarah" | selects an item on screen by position or name |
| "Scroll down" / "scroll up", "go back", "go home" | as said |
| "Volume up/down", "mute", "unmute" | as said |
| "Turn off the TV", "sleep" | standby |
| "Stop", "bye" (or silence, or Back) | ends the session |

**Claude, only with your permission, for one request at a time:** start with "Ask Claude ..." / "Hey Claude ...",
or answer "yes" when TV Agent says it can't do something on its own and offers Claude. Claude then reads the screen,
acts with the same tools, and can ask you questions. Model `claude-opus-5-5` at low effort, refusal fallbacks on.

## Install

```sh
TV_HOST=192.168.1.50 TV_ADB_BINARY=~/platform-tools/adb addons/tv-agent/build-and-install.sh
TV_HOST=192.168.1.50 TV_ADB_BINARY=~/platform-tools/adb addons/tv-agent/set-key.sh      # you type the key; hidden
TV_HOST=192.168.1.50 TV_ADB_BINARY=~/platform-tools/adb MODEL=claude-haiku-5-5 addons/tv-agent/set-key.sh  # faster, cheaper
```

Remote button: in `launcher/app/src/main/res/values/config.xml`, `app_keys` has
`hold:scan:421:com.gathin.tvagent/.ListenActivity` (hold Peacock); rebuild the launcher with
`INPUT_KEY_SERVICE=1 RESTORE_KEY_SERVICES=1`.

## Privacy and cost

While a session runs, what you say and the text on screen (password fields excepted) go to Anthropic's API with
your key. Nothing is sent between sessions. Each request is billed to your API account.

## Limits

- No always-on listening: this TV has no built-in microphone, so the remote's mic is the only input.
- Video players, Live TV and some apps hide their screen content from accessibility; there it can still open apps,
  go Back/Home, change volume and turn the TV off.
- Android 11 lets an accessibility service select items but not press D-pad keys, so a few TV apps whose rows
  only react to the D-pad may not respond to "select".

## Undo

`addons/tv-agent/build-and-install.sh --uninstall` turns the service off and removes the app.
