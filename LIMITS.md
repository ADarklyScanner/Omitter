# What Omitter can and can't tell you

## Don't use it for

- **Electrical safety.** A quiet reading doesn't mean a wire is dead or a wall is safe to drill.
- **Microwave leaks.** The phone has nothing that can measure them.
- **Health or exposure limits.** The readings aren't calibrated.
- **Proving nobody is tracking you.** A tracker that is off, quiet or using another kind of radio won't show up.
- **Paranormal evidence.** An unexplained change is only unexplained.

## The cause test

**What it does.** Six tries with the outputs on and six with everything off, shuffled. To pass, the change has to happen in at least 4 of the 6 "on" tries and at least 3 more times than in the "off" tries. Then it has to pass a second time. Only then does it say *Linked*. The two rounds take about four minutes.

**What *Linked* means.** The change followed the outputs far more often than chance. It doesn't say how, and the phone may have affected its own sensor: the speaker and vibration motor both contain magnets.

**How often it's fooled.** If something unrelated keeps happening at random, a false *Linked* comes up less than 1 time in 200, even at the worst rate.

**What it misses.** It is strict, so it misses causes that only work some of the time:

| The cause really works | Chance of *Linked* |
|---|---|
| Every time | 100% |
| 9 times in 10 | 97% |
| 7 times in 10 | 55% |
| Half the time | 12% |

So *No link found* and *Unclear* don't rule a cause out. These figures are calculated from the rules above. They assume each try is independent, and the table assumes nothing else sets off the reading.

**The smallest set.** After *Linked*, a longer search can drop outputs one at a time to find the fewest that still do it. Each of those steps is checked once, not twice, so treat it as a good lead.

**Too slow to test.** Some readings change too slowly to be tested this way. The app says so.

## The map

**Accuracy so far.** One phone, one room, with the camera on:

- One wall measured 144 inches. The map put it at 144 to 147.
- 13 of 15 taps on real walls landed within 6 inches of a wall the sonar had already found. About 5 would by chance.

Other rooms and phones may do worse. Don't use it for measurements you're going to cut or build from.

**Walls.** Sonar reaches about 5 meters and mostly sees hard surfaces that face the phone, around hand height. Curtains, sofas and open doorways leave gaps. A gap doesn't mean there's no wall.

**When the camera gets lost.** It can come back turned, moved and at the wrong height, and it doesn't say so. The app watches for gaps and impossible speeds and offers to split the walk there. A slow slip can still get past it.

**Without the camera.** Position is worked out from your steps, the motion sensors and the echoes, and the error grows as you walk. Repeated laps should pull it back. So far that has only been shown in simulation.

**Corners.** A stepped corner or a slanted wall between narrow faces bounces sound away from the phone, and curtains soak it up. Expect one straight line where there are several short ones, or nothing.

**Merging.** Two maps are merged only when their walls fit one way clearly better than any other. It needs the camera on and about 100 feet of walking in each. Rooms built exactly alike, such as two hotel rooms, can be taken for the same one if the map has no Wi-Fi readings to tell them apart. The maps you started with are kept.

**Paler squares** were passed once. Treat them as a first guess.

## Close look

- It gives distances, not shapes. Side by side things at the same distance show as one.
- In simulation, two things show as two when one is at least 0.8 inch further away (*Sharp*) or 1.2 inches (*Silent*). Not yet measured on a real phone.
- Nothing nearer than about 7 inches is listed.
- It can't see through walls, doors, glass or lids. The sound bounces off. Thin cloth and gaps let some through.
- Soft things such as clothes and cushions may not answer at all, so silence doesn't mean empty.

## What each layer means

| Layer | What it shows | What it doesn't |
|---|---|---|
| Magnetic field | Where the field is stronger or weaker: steel, magnets, speakers, some motors | A calibrated value, or what the source is |
| Electric hum | Magnetic flicker from current that is flowing nearby. It uses the magnetic sensor, not the microphone. | Wires with no current flowing, faults, or danger |
| Sound, and sound too high to hear | How loud it was where you stood | What made it. Phone microphones differ at high pitches. |
| Wi-Fi, Bluetooth, cell | Signal strength at your phone | Any other kind of radio |
| One device | A rough guess at where it is | An exact spot. Walls and your own body change the strength. |

**"Quietest" means quietest for Wi-Fi, Bluetooth and cell.** A phone can't hear most other radio.

## Finding devices

- Only devices that are transmitting show up.
- Many change their Bluetooth address to protect privacy, so one device can look like several.
- Warmer/colder follows signal strength, which jumps around. Move slowly and trust the trend.

## Different phones

Sensors, speakers and microphones vary, so two phones won't give the same numbers. Compare readings from the same phone, in the same case.
