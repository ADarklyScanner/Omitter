# Omitter

An Android app that turns a phone into an instrument for things you can't see, hear or feel.

- It draws a 3D map as you walk: walls, magnetic fields, electrical hum, sound and radio signals.
- While you walk it also watches for changes, and pins each one to the spot where you were.
- When something changes, it can run a test to see whether your phone caused it.

No accounts, no ads, no tracking, and it doesn't upload your readings. It goes online only to look for a newer version, when you open it or tap **Check for updates**.

| All signals | From the top | Electrical hum |
|---|---|---|
| ![A house map at an angle, colored from quiet to busy](pictures/house-angle.png) | ![The same map from above, with rooms and hallway](pictures/house-top.png) | ![Hum is strongest beside the fridge](pictures/house-hum.png) |

*A simulated 3-bedroom house, drawn by the app's own map code, so nobody's real home is shown. Real walks come out rougher. See [known problems](#known-problems).*

**[Download the latest version](https://github.com/ADarklyScanner/Omitter/releases/latest)** (Android 8 or newer)

> **Not a safety tool.** It can't tell you that wiring is safe, that a microwave isn't leaking, or that no tracker is present. See [what it can and can't tell you](LIMITS.md).

## Finding your way around

The app opens on the map. Five buttons sit under every screen:

- **Map**: walk, look at what you've mapped, and open saved things.
- **Make**: what the phone puts out. Speaker, vibration, flashlight, screen flash, NFC, Bluetooth, Wi-Fi hotspot, a coil you make yourself, and presets.
- **Watch**: what the phone notices, the changes so far, and tests on them.
- **Devices**: what's nearby, a warmer/colder finder, a second phone and Close look.
- **More**: settings, backup, sharing and **Check for updates**.

## Walking

1. Tap **Start** and choose whether to use the camera for tracking. The first time, it shows how to hold the phone. The camera gives much better maps. No pictures are saved.
2. Walk around with the charging port facing what you want to map. The phone sends out short chirps, too high for most people to hear, and listens for the echoes.
3. Tap the phone on a wall to mark it exactly. Where you stop and hold still, the chirps are added up to pick up fainter, farther walls.
4. The little phone in the corner turns green when you're holding it well: charging end level, and with the camera on, rolled about halfway onto its side. Checked floor has been seen but not walked yet.
5. Stand still and it watches for changes: the phone's sensors, sound, Bluetooth, Wi-Fi, cell signal and more. Something that changes gets a teal dot. Tap the dot for what it was.
6. If you turned outputs on, they run while you stand still and pause while you walk. While they run, the map sends no chirps and ignores the compass, and what the phone caused itself isn't counted as a change.
7. Tap **Stop**. Switch layers along the bottom, look from the top, an angle or the side, and tap any spot to see everything known about it. Paler squares were only passed once.

The map starts with only the colours, thin wall outlines and a few labels. **Layers** adds the echo dots, the path walked, walls as panels and the fainter walls, or puts a second layer underneath to compare. Zoom in for more labels, and further for each tile's own number. Tap a tile to see what was heard there, and tap the colour scale to see how it is worked out. Yellow dots are where you tapped a wall and teal dots are where something changed.

On a saved map, **Name this** puts a name on the spot (fridge, bed, router). Under **Options**:

- **Chirps** can be silent only or allow ones you can hear. Each walk starts by trying them. **Test chirps at a wall** picks by the echo instead, from about 3 ft off a bare wall.
- **Share floor plan or 3D model** sends the walls and names as a picture, as a drawing to scale (SVG) or as a 3D model (OBJ) that other programs open. **Share everything** carries the drawing and the model too.

**Saved** lists your maps and recordings together. It also has two made up places to look around in without walking: a home, and a big box store from a simulated half hour walk, with price tags, Wi-Fi points and carts. In the store a few things are named, and **One device** lists everything heard by name. From **Saved** you can open a map file, merge several maps into one, and hold a save to pick several and delete them together. Merging lays the walks on the cleanest one. It leaves out repeats, walks that barely moved and any it can't be sure are the same place, and says which. With three or more walks, something the camera saw on only one of them is left out. If the camera loses its place during a walk, your steps carry the map until it finds it again, and afterwards you can split the walk into the parts that are good.

## Finding a cause

1. On **Watch**, tap **Start**, or just walk: watching runs either way.
2. Turn on outputs on **Make**.
3. When a reading jumps, Omitter notes what changed and what was running.
4. **Test a change** repeats it with the outputs on and off, in random order, and counts what happens. These timed tests wait until you're not walking.
5. The result reads *Linked*, *No link found*, *Unclear* or *Seen once*, with the counts.

## Reading a recording

**What stood out**, on **Watch**, boils a recording down to a few findings. Tapping a recording under **Saved** opens the same screen.

- At most five findings, best first. All the tests of one reading are counted together.
- What the phone probably did to itself, and what changed while it was being moved, is set aside and counted.
- A chart of one middle reading a minute, shaded where outputs were on, with a dot at each sudden change.
- What was missing, such as a permission you refused or a hotspot that wouldn't start.
- **Share summary** sends a small text file. The full record goes with **Share everything**.
- **Compare phones** opens a summary another phone shared, and counts what both noticed at the same moment against what luck alone would give.

A finding says what followed what, never what caused it. With many things tested, a weak result can turn up by luck.

## Around you

**Devices** has a full scan for nearby devices you haven't marked as known and a warmer/colder finder. **Name it** puts your own name on a device, and after a while Omitter lists the ones that turn up wherever you go, so you can mark them as yours or tap **Watch closer**. **Watched closely** then counts how many times each shows up, for how long and at which places, and only calls one worth a look once it has been with you for a while in places well apart. It counts only while Omitter is watching. It also says when something marked known looks wrongly marked. On **Make**, thrift store mode cycles through sounds and lights to see what answers.

## Two phones

Tap **Sync another device**, on **Devices**, on both phones. Pick **I walk with this one** on your phone and **This one stays put** on the other. They find each other over Bluetooth, chirp out loud until each has heard the other. Yours says **Ready** and the other says **Leave me here**, large enough to read without picking it up. Leave it where it is, screen on, and walk.

If both phones can also measure distance over Wi-Fi (many recent ones can, with Wi-Fi on), that is used as a rougher backup when chirps don't get through.

While you walk, the map keeps the distance between the two, marks where the other phone seems to be, uses that to hold the path together, and records the magnetic strength and sound level where it lies. It only works where the phones can hear each other. Nothing goes over the internet, and no sound is kept or sent.

While they are linked, each phone sends the other its recordings and maps, and new ones every few minutes when you aren't walking. Android may ask you to pair the phones first. What came from the other phone is marked *Other phone*, and **Compare phones** picks up its recording of the same time by itself. The switch is under **Sync another device**.

**Take turns testing**, on the walking phone, has one phone run its speaker, vibration, flashlight and hotspot one at a time while the other watches, then swaps them. It takes about six minutes and shows what each phone picked up from the other, including how often it caught the other's hotspot.

## Close look

Point the charging port at one thing and hold still. It adds up a few seconds of chirps and lists how far everything in that direction is, such as how deep a dark gap goes and whether something is partway in. It compares both microphones to tell what's ahead from what's beside or behind the phone. *Sharp* uses a wide sweep you can hear as ticking. *Silent* is too high for most people but blurrier.

## Keeping your data

While watching, the readings are also kept as one middle value a minute, and nearby devices are counted by the minute and listed once each. The phone keeps the newest 100 recordings whole, warns from 90, and cuts older ones down to their summaries.

On **More** there are two ways to take it with you:

- **Back up** saves everything to one file: sessions, summaries, readings, sound clips, finds, known devices, settings and maps. **Restore** puts it back after a reset or on another phone.
- **Share everything** makes one zip to send when something needs looking at: the phone report, the log, sessions, readings and every map. Sound clips and the list of devices ever heard stay out.

## What works so far

| | Tried on a real phone | Passes on virtual phones or in simulation, no confirmed real result yet | Built, not tried with the real thing |
|---|---|---|---|
| **Watching** | Watching for changes, logs | Cause test, sweep, recordings, device lists, changes pinned to the map | Outputs taking turns with walking, home-made coil, USB radio receiver, NFC, telling riding from walking, two phones taking turns |
| **Maps** | Sonar walls, camera tracking, magnetic layer | Lining up repeated laps, pocket mode, locating a device, merging separate maps, Close look, distance to a second phone, stacked chirps, both microphones, floor plan and 3D files | Sending recordings between phones, Wi-Fi layer, electrical hum checked against a known source |

"A real phone" means one Galaxy S25 Ultra.

## Known problems

- When the camera is lost, steps fill in. They can end up a few metres off.
- Walls have gaps. Narrow faces, curtains and stepped corners come out smeared.
- Without the camera, pointing the phone around while you walk throws the map off, and the map can't be merged.
- The camera can lose its place, mostly at the start, on quick turns, and close to plain walls. What comes after doesn't line up with what came before.
- Camera tracking needs light. Sonar doesn't work in a pocket.
- Android limits Wi-Fi scans to about one every 30 seconds.
- Pets, and some people, may hear the chirps.

## Getting it

Download `Omitter.apk` from the [latest release](https://github.com/ADarklyScanner/Omitter/releases/latest) and open it on your phone. Android will ask whether to allow apps from outside the Play Store. Newer versions install over older ones and keep your data.

To build it yourself you need JDK 17, Gradle 8.9 and the Android SDK (API 35).

```
gradle :app:assembleDebug
```

It needs Android 8 or newer. Camera tracking also needs a phone that supports Google Play Services for AR.

## Permissions

You can refuse any of these. That feature stops and the rest keeps working.

| Permission | Why |
|---|---|
| Location | Android requires it to scan for Wi-Fi and Bluetooth. Your location isn't saved. |
| Microphone | Sound level and pitch, and echoes for the map. Short sound clips are saved only if you turn that on. |
| Camera | Noticing movement, or tracking your position on a map. No pictures are saved. |
| Bluetooth, nearby devices | Listing devices, sending a beacon, and linking two phones. |
| Notifications | Showing that it's still running. |
| Internet | Checking for a newer version when you open the app or tap the button, and talking to a USB radio driver app on the same phone. |
| Install apps | Handing a downloaded update to Android, which asks you before installing it. |

What **Share everything** makes has device names and addresses swapped for numbers. The shape of rooms and any names you gave spots or devices are still in there. A **Back up** keeps the names, so that one is for you, not for posting.

Camera tracking runs on Google Play Services for AR (ARCore), which is provided by Google and governed by the [Google Privacy Policy](https://policies.google.com/privacy).
