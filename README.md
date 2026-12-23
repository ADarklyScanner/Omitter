# Omitter

Two Android apps that turn a phone into an instrument for things you can't see, hear or feel.

- **Liminal** finds out what your phone can detect and set off around you. When something changes, it can run a test to see whether your phone caused it.
- **Liminal Map** draws a 3D map of a room as you walk through it: walls, magnetic fields, electrical hum, sound and radio signals.

They install side by side. Neither has accounts, ads or tracking, and neither uploads your readings.

> **Not a safety tool.** Neither app can tell you that wiring is safe, that a microwave isn't leaking, or that no tracker is present. See [what they can and can't tell you](LIMITS.md).

## Liminal

1. Tap **Start watching**. It follows the phone's sensors, sound, Bluetooth, Wi-Fi, cell signal and more.
2. Turn on outputs, or pick a preset: speaker, vibration, flashlight, screen flash, NFC, Bluetooth, Wi-Fi hotspot, or a coil you make yourself.
3. When a reading jumps, Liminal notes what changed and what was running.
4. **Test a change** repeats it with the outputs on and off, in random order, and counts what happens.
5. The result reads *Linked*, *No link found*, *Unclear* or *Seen once*, with the counts.

It also has a full scan for nearby devices you haven't marked as known, a warmer/colder finder, and a thrift store mode that cycles through sounds and lights to see what answers.

**Export all** (under More) saves everything to one file: sessions, readings, sound clips, finds, known devices and settings. **Import** puts it back after a reset or on another phone. Like the log, that file holds nearby device names and addresses.

## Liminal Map

1. Tap **Start walking** and choose whether to use the camera for tracking. The camera gives much better maps. No pictures are saved.
2. Walk around the room with the charging port facing what you want to map. The phone sends out short chirps, too high for most people to hear, and listens for the echoes.
3. Tap the phone on a wall to mark it exactly.
4. Tap **Stop**, then spin the map and switch between layers.
5. **Share** makes a zip with a picture and the readings. Wi-Fi and Bluetooth names and addresses are replaced with numbers. The shape of the room is still in there.

## What works so far

| | Tried on a real phone | Passes on virtual phones or in simulation, no confirmed real result yet | Built, not tried with the real thing |
|---|---|---|---|
| **Liminal** | Watching for changes, logs | Cause test, sweep, sessions, device lists | Home-made coil, USB radio receiver, NFC |
| **Liminal Map** | Sonar walls, camera tracking, magnetic layer | Lining up repeated laps, pocket mode, locating a device | Wi-Fi layer, electrical hum checked against a known source |

"A real phone" means one Galaxy S25 Ultra. All the mapping was in one room.

## Known problems

- Walls have gaps, corners smear, and stray dots show up outside the room.
- Without the camera, pointing the phone around while you walk throws the map off.
- Camera tracking needs light. Sonar doesn't work in a pocket.
- Android limits Wi-Fi scans to about one every 30 seconds.
- Pets, and some people, may hear the chirps.
- A shared map can't be opened in the app yet.

## Getting it

There is no release yet. To build it you need JDK 17, Gradle 8.9 and the Android SDK (API 35).

```
# Liminal
git checkout main
gradle :app:assembleDebug

# Liminal Map
git checkout map-app
gradle :map:assembleDebug
```

Both need Android 8 or newer. Camera tracking also needs a phone that supports Google Play Services for AR.

## Permissions

You can refuse any of these. That feature stops and the rest keeps working.

| Permission | Why |
|---|---|
| Location | Android requires it to scan for Wi-Fi and Bluetooth. Your location isn't saved. |
| Microphone | Sound level and pitch, and echoes for the map. Liminal saves short sound clips only if you turn that on. |
| Camera | Noticing movement (Liminal) or tracking your position (Map). No pictures are saved. |
| Bluetooth, nearby devices | Listing devices, and sending a beacon in Liminal. |
| Notifications | Showing that it's still running. |
| Internet (Liminal only) | Talking to a USB radio driver app on the same phone. Liminal Map has no internet permission. |

**Before you post a Liminal log or session:** it lists the names and hardware addresses of nearby devices and Wi-Fi routers. A router's address can be enough to look up where you live. Liminal Map takes these out for you; Liminal doesn't yet.

Camera tracking runs on Google Play Services for AR (ARCore), which is provided by Google and governed by the [Google Privacy Policy](https://policies.google.com/privacy).
