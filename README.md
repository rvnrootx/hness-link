# HnessLink

A phone app for your Honda CB350 H'ness and other HSVCS bikes. It connects to your bike over Bluetooth and replaces Honda RoadSync with a clean, simple look of its own.

## Screenshots

<table>
  <tr>
    <td align="center" width="190">
      <a href="docs/screenshots/home.png"><img src="docs/screenshots/home.png" width="180" height="400" alt="HnessLink Home screen"></a><br>
      <b>Home</b>
    </td>
    <td align="center" width="190">
      <a href="docs/screenshots/navigation.png"><img src="docs/screenshots/navigation.png" width="180" height="400" alt="HnessLink Navigation screen"></a><br>
      <b>Navigation</b>
    </td>
    <td align="center" width="190">
      <a href="docs/screenshots/trips.png"><img src="docs/screenshots/trips.png" width="180" height="400" alt="HnessLink Trip History screen"></a><br>
      <b>Trip History</b>
    </td>
    <td align="center" width="190">
      <a href="docs/screenshots/settings.png"><img src="docs/screenshots/settings.png" width="180" height="400" alt="HnessLink Settings screen"></a><br>
      <b>Settings</b>
    </td>
  </tr>
</table>

Real phone screenshots will replace these files with the same names.

## Features

- Connect to your bike. After the first pairing, HnessLink connects by itself when the bike powers on.
- A clear home screen with a large clock and the bike connection state.
- Google Maps turn guidance on the bike screen.
- Calls, Messages, Music and Volume control from the bike keys.
- Trip tracking with start and end places, plus GPX and CSV export.
- A battery hint to help keep trip recording alive.

## Which phones

Android 9 to 14. Tested on Galaxy A12, and works on Realme C11 2021 and LG W30 Pro.

## Download

Get the APK from the [Releases page](https://github.com/rvnrootx/hness-link/releases). Version 1.0.3 is the latest. Older versions 1.0.0 and 1.0.1 stay there for anyone who needs them.

## Setup

1. Install the APK.
2. Give Location permission "Allow all the time".
3. Allow Nearby devices and Notifications.
4. Turn off battery optimization for HnessLink.
5. Open the app.
6. Pair with your bike once. After that, it connects by itself.

## Privacy

Your trip and user data stay on your phone. There are no accounts, no analytics and no crash reporting.

The **Network access** switch in Settings turns off all outside network use, including map tiles, weather and place names. When it is off, trips show coordinates.

## Independent project

HnessLink is an independent project. It is not made by Honda and has no connection to Honda. Honda RoadSync is a trademark of its owner.

## Creator and license

Created by **rvnrootx**. License: MIT.

## Build from source

```sh
git clone https://github.com/rvnrootx/hness-link.git
```
Open the folder in Android Studio with JDK 17.
Or run `./gradlew :app:assembleDebug`.
