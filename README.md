# Minimal TV Launcher

A home screen for Android TV / Xiaomi TV with five looks. Switch between them from the settings menu in any of them, or from your phone; Autopilot can also switch for you by the time of day.

## Rīts (the morning launcher)

The home screen until 11:00. It's set like the front page of a paper about your own day:

- **Across the top:** the date in Latvian, today's name days and the time.
- **The headline:** today's weather, with what to wear, when rain or snow starts or stops ("Rain in about 20 min"), an ice warning, and the next twelve hours drawn as a strip (temperature line, rain or snow bars). Only today: no week ahead.
- **Three short columns:** *Today* (your people's days and notes), *Tomorrow* (the 08:00 weather and high, name days, tomorrow's reminders) and *Sun & moon* (sunrise, sunset, day length and tomorrow's change, light gained since midwinter, the moon's phase).
- **Latest news:** the four newest headlines from LSM's English service, [eng.lsm.lv](https://eng.lsm.lv/), with their times, from its public RSS feed, refreshed every 20 minutes.
- **The apps** as a quiet row of links along the bottom.

Warm paper by day and dark paper after sunset. If the forecast couldn't be updated, the weather dims and says how old it is; empty sections step aside.

## Apartment

Slow drifts at eye level through the apartment's living room, alternating between two views, with a live picture of the sky over Brīvības iela 95 in the windows: the real sun, clouds, rain, snow, fog and stars from the current weather, and a cozy evening look with the flat's orange lamps from just before sunset. Under the clock: the weather, the first lines of today's (or tomorrow's) forecast, and your people's days and notes. The app strip has a gear for **TV settings**, **Edit apps**, **Screensaver** and **Change launcher**.

The room videos (75 MB) aren't in the app: the TV downloads them from this repository's `scenes/` folder the first time, showing a still and "Fetching the room video" until then. The phone page can download them ahead of time or delete them. They're rendered from a three.js model by `web/build.sh` (headless Chromium, ffmpeg).

### Screensaver

The launcher also gives the TV a screensaver called **Apartment**: the room with the live sky and a large, dim clock that drifts so nothing burns in. Choose it under **Settings → Device Preferences → Screen saver** (the gear menu's **Screensaver** item goes there), or with adb:

```sh
adb shell settings put secure screensaver_components com.minimal.tvlauncher/.ApartmentDream
```

## Fireplace

Your own videos, filling the screen and looping: a fire, rain on a window, an aquarium, whatever you like. Upload them on the phone page (**Fireplace videos**) and pick the one to play there; on the TV, **Left/Right** switch between them while the app strip is hidden (the name shows for a moment), and the gear menu has **Video** too. The choice is remembered. The clock sits dim in the corner; any other button brings up the app strip, which fades after 10 seconds.

The first and last 10 minutes of each video are skipped, since long recordings usually start and end with setting up; a video under 25 minutes plays whole. The phone page shows which part plays (e.g. "plays 10:00–1:20:00 of 1:30:00"). Videos play silently, through Android's own media player. If the TV can't decode one, the screen says why instead of staying black, and the phone page shows each video's format (e.g. "HEVC (H.265) · 3840×2160") with a warning when this TV has no decoder for it. MP4 (H.264) at 1080p or less plays on almost every TV; a clip that starts and ends on the same frame loops without a visible jump. Until there's a video, the screen says how to add one, and Autopilot uses Apartment instead.

## Monkey Island

Looks like the VGA interface of the classic adventure game: the scene fills the top of the screen with the clock in the corner, and below it a verb panel and an inventory of your apps. When it's really raining or snowing in Riga, pixel rain or snow falls over the scene. Upload your own background images on the phone page (they change every 5 minutes); otherwise it shows its built-in pixel-art scene.

## Vinyl

A launcher just for listening to Spotify: a record turning at 33⅓ rpm with the album cover as its label, the background drifting through the cover's colours, and a tonearm that behaves like a real one. **OK** plays or pauses, **Left/Right** skip, and the remote's media buttons work too. **Stop playing** (30/60/90 minutes) fades the music out and pauses it. After sunset the cover's colour glows in from the edges.

Over the other launchers, when Spotify plays the record is shown on top; over **Fireplace** and **Apartment** it's a small record in the corner instead (switchable on the phone page). Back hides it until the music next starts.

## HDMI 1 button

Every launcher's app bar ends with an **HDMI 1** button (in Monkey Island it's the last item in the inventory). It asks the TV to switch to its HDMI 1 input, using the input list Android TV keeps: an input labelled "HDMI 1" if there is one, otherwise the first HDMI port. If the TV's own player won't switch from another app, it opens the TV's input picker instead and says "Choose HDMI 1 here". Press **Home** to come back.

## Automatic

- **Autopilot** picks the launcher: Rīts until 11:00, then Monkey Island by day and Fireplace after sunset, and optionally another on rainy or snowy evenings (all changeable on the phone page). It switches only when the home screen comes back, or after 10 minutes without the remote, never while you're using it. Choosing a launcher yourself holds until the next part of the day; choosing the same one in the same part of the day twice teaches it.
- **Evening light** follows the real sun over Riga: after sunset a warm, dim veil settles over the launcher, deeper after 23:00, lifting at dawn.
- **Kitchen timers**: start one on the phone page; it counts down at the top of the screen over any launcher and chimes when done. Any button stops the chime.

## Phone page

While the launcher is running, it serves a small page on your home Wi-Fi at **http://&lt;TV's IP address&gt;:8765** (every settings menu shows the address). On it you can switch launcher, start timers, set up Autopilot and the evening light, add people (name days, birthdays) and notes, show, hide, reorder and rename apps, upload and choose Fireplace videos, upload Monkey Island backgrounds, download or delete the Apartment videos, and update the launcher. It's only reachable on your local network, without a password.

### Updating from your phone

1. Download the new `MinimalTVLauncher.apk` to your phone.
2. On the phone page, under **Update the launcher**, choose the file. The first time, allow installs: press **Open the setting on the TV** and turn on *Allow from this source* for the launcher.
3. The TV asks to install the update: press **Install**.

The TV only accepts an update signed with the same key as the installed launcher. **Version 10.0 is signed with a new key** (the old one was lost with the build machine), so it can't update an older version in place: uninstall the old launcher first, then install 10.0 with adb (below). After that, phone updates work again. Keep `release.keystore` safe; it's deliberately not in this repository.

## Install (from a computer on the same Wi-Fi as the TV)

This is needed for the first install, and whenever the signing key changes (see *Updating* above). Later updates can come from your phone.

1. On the TV, go to **Settings → Device Preferences → About** and click **Build** 7 times. Then, under **Developer options**, turn on **USB debugging** (on some models it's also called *Network/ADB debugging*). Write down the TV's IP address from **Network & Internet**.
2. On your computer, install `adb` (Android platform-tools) and run:

```sh
adb connect <TV_IP>:5555          # accept the prompt that appears on the TV
adb install -r MinimalTVLauncher.apk
```

3. Make it the default home screen:

```sh
# See which launcher handles Home right now
adb shell cmd package resolve-activity -a android.intent.action.MAIN -c android.intent.category.HOME

# Try to set ours as the default (works on many Android 9+ TVs)
adb shell cmd package set-home-activity com.minimal.tvlauncher/.MainActivity
```

Press **Home** on the remote. If the TV shows a chooser, pick **Minimal Launcher → Always**.

### If the stock launcher still takes over

On Xiaomi and Google TV the stock launcher is usually given priority. You can disable it for the current user. This doesn't uninstall anything and can be undone:

| TV software | Launcher package |
|---|---|
| Xiaomi PatchWall | `com.mitv.tvhome` |
| Android TV (stock) | `com.google.android.tvlauncher` |
| Google TV | `com.google.android.apps.tv.launcherx` (and `com.google.android.tungsten.setupwraith`) |

```sh
adb shell pm disable-user --user 0 com.mitv.tvhome   # replace with your package from the table
```

**To undo this:** `adb shell pm enable com.mitv.tvhome`. You can also uninstall this launcher: `adb uninstall com.minimal.tvlauncher`. Re-enable the stock launcher *before* you uninstall this one, otherwise the TV has no home screen.

## Building from source

The APK is built without Gradle, using the Debian/Ubuntu Android tools:

```sh
sudo apt install aapt dalvik-exchange apksigner zipalign android-sdk-platform-23 openjdk-17-jdk python3-pil
python3 make_icons.py res/drawable-xhdpi   # only needed if you change the icons
python3 make_background.py res/drawable-nodpi/bg_default.png   # built-in Monkey Island scene
python3 make_verb_font.py src/com/minimal/tvlauncher/VerbFont.java   # verb font
web/build.sh                               # 3D apartment -> scenes/apartment/room_*.mp4 (needs Node.js, ffmpeg)
./build.sh                                 # -> MinimalTVLauncher.apk
```

`build.sh` signs with `release.keystore`, creating one if it's missing. Put your saved copy back in the project folder before building, or updates won't install over the existing launcher.

Name days come from the State Language Centre's calendar list via the [lv-namedays](https://pypi.org/project/lv-namedays/) package (MIT); weather from [Open-Meteo](https://open-meteo.com/); text in Hanken Grotesk (SIL OFL).
