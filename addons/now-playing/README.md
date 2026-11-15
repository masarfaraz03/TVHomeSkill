# Now Playing

Shows what is playing (Spotify, YouTube Music, YouTube, any app with a media session) on Home and on the Photos
screensaver: "NOW PLAYING ON SPOTIFY" with "● Song · Artist" under the clock, and the same line in the screensaver's
top-right corner. Nothing playing, nothing shown. Its **Now Playing** tile jumps back to the player.

Package `com.gathin.nowplaying`. Network only for lyrics: when a track starts, its title, artist and length go to
lrclib.net (free community lyrics database, no key); lyrics are kept in memory only. No background work of its own: Android calls it when a player starts,
changes track or stops.

## How it plugs in

- Home: the launcher's `game_day` panel (docs/modules.md). `game_day` in `launcher/.../values/config.xml` is set to
  `com.gathin.nowplaying`; the launcher shows a live row's `word` (the song) in place of "Live now".
- Screensaver: `addons/photo-screensaver` reads `content://com.gathin.nowplaying/turns` every 10 seconds.

## Permissions

- **Notification access** (`cmd notification allow_listener`, done by `build-and-install.sh`): the only way Android
  lets an app see other apps' media sessions. It reads no notifications.
- The provider is exported without a permission, as the game_day contract requires; it holds only the line Home shows.

## Install / undo

```sh
TV_HOST=192.168.1.50 TV_ADB_BINARY=~/platform-tools/adb addons/now-playing/build-and-install.sh
TV_HOST=192.168.1.50 TV_ADB_BINARY=~/platform-tools/adb addons/now-playing/build-and-install.sh --uninstall
```
