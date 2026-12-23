# HnessLink

HnessLink is a RoadSync-style companion app for the Honda CB350 H'ness. It links
to the bike over Bluetooth Low Energy (BLE), uses the bike's handlebar keys to
control the phone screens, and records every ride automatically from the phone
GPS.

HnessLink is not made by Honda. It is an independent project.

## Bike

- Honda CB350 H'ness with the Honda BLE unit (`HONDA BTU`).
- The app speaks the Honda SAB protocol and uses the bike's GATT services.
- The handlebar keys work like this: Up, Down, Back and Enter. Two quick Up
  presses raise the media volume. Two quick Down presses lower it. On the
  Volume screen, one Up or Down press moves the slider. On the Music screen,
  Enter plays or pauses, and Up or Down changes the track.

## Supported Android versions and phones

- Android 9 (Pie) to Android 14.
- The app is built for phones with 2 GB or more RAM. It keeps memory and
  battery use small: GPS runs only while a trip records or a map is visible,
  and track points are saved in small batches.
- Phones need Bluetooth LE, GPS and Android's notification listener support.

## Supported map and music apps

- **Map apps:** Google Maps and Organic Maps work out of the box. You can also
  choose "Any app". HnessLink reads turn guidance from the status bar
  notification of the map app, so any map app that shows navigation
  notifications can work.
- **Music apps:** any app that shows a media session works, for example
  Spotify and YouTube Music. Set the active player in Settings, or let
  HnessLink follow the app that is playing.
- **Google Assistant:** the Assistant tile opens Google Assistant voice input
  when it is installed on the phone.

## Install

Build the debug APK:

```sh
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug
```

Install it on a connected phone with adb:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

For a release build, create `keystore.properties` in the project root. This
file is ignored by git:

```properties
storeFile=keystore/hnesslink-release.jks
storePassword=your-password
keyAlias=hnesslink
keyPassword=your-password
```

Then run `./gradlew assembleRelease`. The signed APK is written to
`app/build/outputs/apk/release/app-release.apk`.

`keystore.properties` and the `keystore/` folder are ignored by git and are
not tracked in the repository. Never commit them.

Keep the release signing key the same for every release. Never change or
replace `keystore/hnesslink-release.jks`. A different key or a lower or
equal versionCode makes Android refuse the update.

## Release steps

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts` (for
example `6` and `1.0.3`). Also update the version and "What's new" text in
`app/src/main/res/values/strings.xml`.
2. Keep `keystore.properties` and the `keystore/` folder in place. They are
not tracked in git.
3. Run a clean release build and the unit tests with JDK 17:

```sh
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
./gradlew clean :app:assembleRelease :app:testDebugUnitTest
```

4. Print the APK SHA-256:

```sh
sha256sum app/build/outputs/apk/release/app-release.apk
```

5. Keep the previous APK. Copy the new APK to a safe place with the version
in its name, for example `hnesslink-1.0.3.apk`, and keep the old one.
6. Install the new APK on the phone.
7. Tag the version in git, for example `git tag v1.0.3`. Push only when you
want the tag on GitHub.

## How to connect

1. Switch the bike on and keep the phone near the bike.
2. Open HnessLink and grant the permissions.
3. Tap **Scan for Bike**. HnessLink finds the bike, sets up the BLE link and
   opens the main menu when the link is ready.
4. When the bike turns off or moves out of range, HnessLink tries to reconnect
   for a short time. The trip ends by itself when the link drops.
5. After the first connection, HnessLink saves the bike. When the bike powers
   on again, the app scans and connects by itself. Use **Forget saved bike**
on the Connection screen to stop automatic connect.

## Permissions

- **Bluetooth / Nearby devices:** scan and connect to the bike. Android 11 and
  lower also need location for BLE scanning.
- **Location (while in use):** GPS trip recording, live map, weather and
  reverse geocoding.
- **Background location (Android 10+):** keeps trip recording alive with the
  screen off. On Android 11+ the system asks you to choose "Allow all the
  time" in the app settings page.
- **Notifications (Android 13+):** shows the small trip recording notification.
- **Notification access:** reads map guidance, music and call/message alerts.
- **Calls and SMS:** only for the Call and Message screens (recent calls,
  incoming call alerts and quick replies).
- **Internet:** OpenStreetMap map tiles, weather and place names.

## Automatic trip tracking

- A trip starts by itself when the bike connects over BLE. No taps are needed.
- HnessLink records the whole ride from the phone GPS: route points (time,
  latitude, longitude, speed), distance, ride time, maximum speed and average
  speed.
- A trip ends by itself when the bike turns off or disconnects. Trips that end
  when the bike closes the link by itself are marked "Ended by bike power off".
- The start and end points are saved for each trip. HnessLink tries to turn
  them into short place names with the Android geocoder or OpenStreetMap
  Nominatim. With no network, it keeps the coordinates only.
- All trips and track points stay in a local SQLite database on the phone. No
  server, no cloud and no upload.
- A foreground service with a small notification keeps recording while the
  screen is off. If the app process is killed, the trip row and saved points
  stay in the database, and the next app start closes the trip with the data
  saved so far.
- Very short links (under 10 seconds or 10 metres) are not saved as trips.

## Trip History and export

- Trip History lists every trip with date, start to end places, kilometres,
  ride time and average speed.
- Open a trip to see its route on the map, the start and end places, and the
  trip stats: distance, time, average speed and maximum speed.
- Each trip can be exported as GPX or CSV. **Export all trips** creates one
  GPX or one CSV file for all trips.
- Exports use the Android share sheet, so you can save the file to any folder
  or send it to any app. HnessLink does not pick a fixed folder for you.
- The bike keys work inside Trip History too: Up/Down moves the selection,
  Enter opens a trip or runs the selected action, and Back returns.

All menus work with the bike keys. After you open a menu, Up and Down move
inside the screen or dialog, Enter selects, and Back returns.

## Known limits

- The bike does not send fuel level, odometer or engine RPM data over BLE.
  HnessLink cannot show those values.
- Long press Enter is handled by the bike itself. The phone does not receive
  it, so HnessLink cannot use it.
- The Hness CB350 LCD has no navigation display area. Sending turn text to the
  dash is experimental, off by default, and may be ignored by the bike.
- The bike has no battery voltage, coolant temperature or lean angle data over
  BLE. The Navigation screen shows live GPS speed and compass heading instead.
- Trip recording needs phone GPS and, for screen-off recording, background
  location. GPS accuracy depends on the phone and the sky view.
- Place names need a network or an Android geocoder service. Without one, the
  start and end show coordinates.

## Open-source libraries and data

HnessLink uses these libraries and services with their own licenses:

- AndroidX Core, Activity, Lifecycle and Compose (Apache License 2.0)
- Kotlin, kotlinx.coroutines and kotlinx.serialization (Apache License 2.0)
- osmdroid (Apache License 2.0)
- OpenStreetMap map tiles and Nominatim place search (OpenStreetMap data is
  © OpenStreetMap contributors, ODbL)

The HnessLink app code is under the MIT License. See `LICENSE`.
