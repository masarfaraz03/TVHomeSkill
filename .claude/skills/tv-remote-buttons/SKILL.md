---
name: tv-remote-buttons
description: Optional. Make the app buttons on the TV remote (Prime Video, YouTube, Disney+, Tubi, Peacock, Input) open the apps the person wants, through Home Plus. Use only when they ask to change what a remote button does or to turn on the remote mapping. It is off by default, so importing this project never changes anyone's remote.
---

# Remote buttons (opt-in)

Off unless a build asks for it. Ask the person before turning it on: a remote's buttons are their choice, and the codes
and apps in the code belong to one Hisense remote and one household.

## Turn it on

1. Check out `tv-code`.
2. Add this line to `addons/home-plus/local.properties` (git-ignored, so it stays on this Mac):

   ```properties
   remote.buttons=on
   ```

3. Find the codes of their remote. Press each button while this runs, then stop it with Ctrl+C:

   ```bash
   adb shell getevent
   ```

   In a line `... 0001 01d4 00000001`, `0001` is a key and `01d4` its scancode in hex (468).
4. Set the codes and apps in `app()` in `addons/home-plus/app/src/main/java/com/gathin/homeplus/KeyService.java`.
   `adb shell pm list packages` gives the package names.
5. Build and install with `addons/home-plus/build-and-install.sh` (see the `tv-deploy` skill). It grants
   `WRITE_SECURE_SETTINGS`, which Home needs to switch its button service on.
6. Press Home, wait 10 seconds, then have the person press each button on the real remote. A key sent with
   `adb shell input keyevent` does not prove anything.

Keep the line in `local.properties` for every later build of that TV. A build without it leaves the buttons alone.

## The mapping in the code

| Button | Scancode | Opens |
|---|---|---|
| Prime Video | 468 | Prime Video |
| YouTube | 469 | YouTube |
| Disney+ | 418 | YouTube Music |
| Tubi | 419 | StarShare |
| Peacock | 421 | Spotify; held, Ask AI already listening |
| Input | (keycode `TV` or `TV_INPUT`) | The input list |

The Netflix button belongs to the firmware and is not changed.

## Turn it off

Remove the line, build and install again.
