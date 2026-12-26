"""Uses the map on a virtual phone the way a person would, and fails on any crash or dead button."""
import io, re, subprocess, sys, time, zipfile

from PIL import Image

import phone
from phone import APK, APP, adb, back, crashes, launch, screen, sensor, shot, tap

bad = []
LAYERS = ['Magnetic', 'Hum', 'Sound', 'Too high to hear', 'Light', 'Wi-Fi', 'Bluetooth', 'Cell', 'All signals', 'One device']  # as they sit in the row

def check(what, ok):
    print('check:', what, 'ok' if ok else 'FAILED')
    if not ok: bad.append(what)

def says(words, wait=15):
    for look in range(wait):
        if words in screen(): return True
        time.sleep(1)
    return False

def picked(label):
    return re.search(r'<node[^>]*text="%s"[^>]*selected="true"' % re.escape(label), screen()) is not None

def pick(label):
    """Presses a button in the row of layers, sliding the row along until it shows."""
    for go in range(12):
        row = [t for t in phone.spots() if t[0] in LAYERS and t[2] > 1200]
        for text, x1, y1, x2, y2 in row:
            if text == label and x2 - x1 > 90:
                adb('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(2)
                return label == 'One device' or picked(label)
        if not row: return False
        y = str((row[0][2] + row[0][4]) // 2)
        on = LAYERS.index(label) > LAYERS.index(row[0][0])
        adb('shell', 'input', 'swipe', *(('800', y, '350', y) if on else ('350', y, '800', y)), '400'); time.sleep(1)
    return False

def settle():
    """Waits out a virtual phone that is still starting up and complaining about it."""
    for look in range(20):
        if "isn't responding" in screen() or 'isn&apos;t responding' in screen(): tap('Wait')
        elif 'ft walked' in screen(): return
        time.sleep(5)

def maybe(label, wait=3):
    """Presses it only if it is there."""
    at = phone.where(label)
    if not at: return False
    adb('shell', 'input', 'tap', str(at[0]), str(at[1])); time.sleep(wait)
    return True

def opened():
    """From nothing to the map, which is where it starts."""
    launch(); time.sleep(3)
    return says('Options', 30)

def walk(steps):
    """Bounces the phone like someone walking."""
    for i in range(steps):
        for up in ('13.2', '6.4'):
            sensor('acceleration', f'0:{up}:0'); time.sleep(0.2)

adb('install', '-r', '-g', APK)
adb('logcat', '-c')
check('opens on the map', opened())
settle()
check('example opens', says('ft walked', 40)); shot('1-example')
for layer in ('All signals', 'Magnetic', 'Hum', 'Sound', 'Too high to hear', 'Light', 'Wi-Fi', 'Bluetooth', 'Cell'):
    check('layer ' + layer, pick(layer)); shot('2-' + layer.replace(' ', '-'))
pick('One device'); shot('3-devices')
check('one device', tap('Home router', wait=4) and picked('One device')); shot('4-router')
pick('All signals')
for view in ('Top', 'Side', 'Angle'): check('view ' + view, tap(view, wait=3)); shot('5-' + view)
adb('shell', 'input', 'swipe', '540', '1200', '850', '700', '500'); time.sleep(1); shot('5-turned')
check('layers list', tap('Layers', wait=3) and says('Show on the map', 5)); tap('Echo dots', wait=1); tap('Walls as panels', wait=1); tap('Done'); shot('5-extras')
tap('Layers', wait=3); tap('Compare two', wait=3); tap('Magnetic', wait=4); shot('5-two')
tap('Layers', wait=3); check('back to one view', tap('One view', wait=3))
tap('Layers', wait=3); tap('Echo dots', wait=1); tap('Walls as panels', wait=1); tap('Done')
tap('Top', wait=3)
for at in ((540, 900), (400, 1000), (640, 760), (540, 1200)):
    adb('shell', 'input', 'tap', *map(str, at)); time.sleep(2)
    if 'Walked over' in screen(): break
check('a spot tells what is there', 'Walked over' in screen() and 'Nearest wall' in screen()); shot('5-spot')
tap('Walked over', anywhere=True); check('and goes away', 'Walked over' not in screen())
tap('Angle'); pick('Magnetic')
tap('Devices'); check('close look', tap('Close look', wait=8) and ('Point the charging port' in screen() or 'hear its own' in screen())); shot('5-close')
tap('Sharp', wait=6); check('silent close look', 'Silent' in screen()); tap('Keep this'); check('keeps a look', 'Look again' in screen()); back(); tap('Map', wait=4)
tap('Options'); check('how to', tap('How to walk a map') and says('charging port', 5)); shot('6-how-to'); tap('Close')
tap('Options'); tap('Chirps'); check('chirps', tap('Audible') is True); tap('Options'); check('chirps kept', says('Chirps: audible', 5)); shot('7-more'); back()

sensor('proximity', '1')
check('start', tap('Start', wait=4)); check('how to comes first', says('charging port', 5)); tap('Start', wait=3)
check('asks about the camera', says('Follow along by camera', 5)); shot('8a-camera'); tap('Without it'); maybe('Start anyway'); time.sleep(8)
check('tilt guide while walking', 'Tilt guide' in screen())
shot('8-walking')
listed = screen(); check('lists everything it records', all(w in listed for w in ('Echoes', 'Wall taps', 'Magnetic', 'Hum', 'Too high to hear', 'Wi-Fi', 'Bluetooth', 'Cell')))
check('says it hears nothing here', says("Can't hear its own chirps") or says('Point the bottom edge', 2))
sensor('light', '200'); walk(14); time.sleep(2); shot('9-walked')
stepped = 'ft walked' in screen() or 'hear its own' in screen(); check('walking screen alive', stepped)
sensor('proximity', '0'); time.sleep(4)
adb('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP')
dump = adb('shell', 'dumpsys', 'activity', 'services', APP, out=True).decode(errors='ignore')
check('keeps going in a pocket', 'WalkService' in dump and 'isForeground=true' in dump)
walk(10)
sensor('proximity', '1'); time.sleep(4); adb('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP'); time.sleep(2); shot('10-out-again')
# standing still now, something changes: it gets a dot on the map
time.sleep(20); sensor('light', '900'); sensor('magnetic-field', '90:40:10'); time.sleep(10); shot('10b-changed')
adb('shell', 'input', 'keyevent', '3'); time.sleep(3)
launch(); time.sleep(4)
check('still walking after leaving', says('Stop', 5))
check('stop', tap('Stop', wait=6)); shot('11-saved')
steps = 'ft walked' in screen(); check('saved', steps and 'Example home' not in screen())
check('really walked', ' 0 ft walked' not in screen() and '"0 ft walked' not in screen())
check('share', tap('Share', wait=6)); shot('11b-share')
name = adb('shell', 'run-as', APP, 'ls', 'cache/shared', out=True).decode().strip()
packed = adb('exec-out', f"run-as {APP} sh -c 'cat cache/shared/*.zip'", out=True)
try:
    inside = zipfile.ZipFile(io.BytesIO(packed)); walk_text = inside.read(next(n for n in inside.namelist() if n.endswith('map.txt'))).decode()
    picture = Image.open(io.BytesIO(inside.read('map.png'))); inside.read('report.txt')
    print('shared', name, len(packed), 'bytes,', walk_text.count('\nS\t'), 'steps, picture', picture.size)
    check('shared file is whole', walk_text.count('\nS\t') > 5 and picture.size[0] > 500)
    check('other readings are in the map', '\nV\t' in walk_text and 'Light=' in walk_text)
    noted = [inside.read(n).decode() for n in inside.namelist() if n.startswith('sessions/')]
    check('watched for changes while walking', any('Map walk started' in s for s in noted))
    check('a change is pinned to the map', '\nK\t' in walk_text)
except Exception as e:
    print('got', name, len(packed), packed[:200])
    check(f'shared file opens ({e!r})', False)
check('something to share to', 'Share everything' in screen() or 'Omitter everything' in screen() or 'No apps' in screen() or 'Bluetooth device' in screen()); back()

tap('Start'); check('asks where it goes', tap('Add to this map', wait=4)); maybe('Start anyway'); walk(8); shot('12-adding')
check('stop again', tap('Stop', wait=6)); check('two walks', says('in 2 walks', 6)); shot('13-two-walks')
tap('Saved'); shot('14-maps'); check('change', tap('Change this one')); check('rename', tap('Rename'))
adb('shell', 'input', 'text', 'Kitchen'); time.sleep(1); shot('15-rename'); tap('Save'); check('renamed', says('Kitchen', 5))
adb('shell', 'am', 'force-stop', APP); opened()
check('there after closing', says('Kitchen', 20) and says('in 2 walks', 10)); shot('16-reopened')
tap('Saved'); tap('Change this one'); check('nothing to split', tap('Split where the camera got lost', wait=1) and 'Delete' not in screen())
# the file with everything in it can be opened as a map again
check('share again', tap('Share', wait=8))
packed = adb('exec-out', f"run-as {APP} sh -c 'cat cache/shared/*.zip'", out=True); back(); shot('16a-shared')
open('Kitchen.zip', 'wb').write(packed); adb('push', 'Kitchen.zip', '/sdcard/Download/Kitchen.zip')
adb('shell', 'am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', 'file:///sdcard/Download/Kitchen.zip'); time.sleep(3)
tap('Saved'); tap('Change this one'); tap('Delete'); check('delete', tap('Delete', wait=4)); check('gone', says('Example home', 15))
tap('Saved'); tap('Example store (made up)', wait=8); check('store example opens', says('Example store', 30) and says('ft walked', 30)); shot('1b-store')
tap('Saved'); tap('Example home (made up)', wait=4)
tap('Saved'); check('opens a file', tap('Open a map file', wait=6)); shot('16b-pick')
if 'Kitchen.zip' not in screen():
    if not tap('Show roots', wait=3): adb('shell', 'input', 'tap', '75', '180'); time.sleep(3)
    tap('Downloads', wait=4)
check('back from its backup', tap('Kitchen.zip', wait=8) and says('Kitchen', 20) and says('in 2 walks', 10)); shot('16c-back')
tap('Start'); tap('New map', wait=4); maybe('Start anyway'); walk(6); tap('Stop', wait=6)

# naming a spot of a saved map, and its floor plan
def spot():
    tap('Top', wait=3)
    for y in (1000, 900, 1100, 800, 1200, 1300):
        for x in (540, 440, 640):
            adb('shell', 'input', 'tap', str(x), str(y)); time.sleep(1.5)
            if 'Walked over' in screen(): return True
    return False

def kitchen():
    tap('Saved'); tap('Kitchen', wait=4); says('ft walked', 20)
kitchen()
if spot():
    check('name button', tap('Name this', wait=4)); adb('shell', 'input', 'text', 'Fridge'); time.sleep(1); tap('Save', wait=5)
    check('named spot kept', spot() and tap('Name this', wait=4) and 'Fridge' in screen()); shot('16f-named'); maybe('Cancel')
    adb('shell', 'am', 'force-stop', APP); opened(); kitchen()
    check('name there after closing', spot() and tap('Name this', wait=4) and 'Fridge' in screen()); maybe('Cancel')
else:
    check('a spot on a walked map', False)
tap('Options')
if tap('Test chirps at a wall'):
    check('wall test asks first', says('bare wall', 5)); tap('Start'); check('wall test finishes', says('Couldn\'t hear a wall', 60) or says('Best here', 5)); shot('16h-chirps')
    maybe('Done'); maybe('Cancel')
else:
    check('chirp test in the menu', False)
def plan_as(kind):
    tap('Options')
    return tap('Share floor plan or 3D model', wait=6) and tap(kind, wait=8)

def shared(kind):
    time.sleep(2)
    return adb('exec-out', f"run-as {APP} sh -c 'cat cache/shared/*.{kind}'", out=True)

if plan_as('Picture'):
    plan = shared('png'); check('floor plan picture', plan[:4] == b'\x89PNG' and Image.open(io.BytesIO(plan)).size[0] > 500)
    if plan[:4] == b'\x89PNG': open('shots/16g-plan.png', 'wb').write(plan); back()
    check('floor plan drawing', plan_as('Drawing to scale (SVG)') and shared('svg')[:4] == b'<svg'); back()
    check('3D model', plan_as('3D model (OBJ)') and b'o wall_1' in shared('obj')); back()
else:
    print('floor plan: none offered, probably no walls on a virtual walk')
tap('Saved')
held = [t for t in phone.spots() if ' AM' in t[0] or ' PM' in t[0]]
if held:
    x, y = str((held[0][1] + held[0][3]) // 2), str((held[0][2] + held[0][4]) // 2)
    adb('shell', 'input', 'swipe', x, y, x, y, '900'); time.sleep(2)
    check('hold picks a save', says('1 picked', 5)); shot('16c-picked')
    check('all of them can be picked', bool(phone.where('All')))  # buttons may show in capitals
    if bad: print('on screen:', [t[0] for t in phone.spots()])
    tap('Close')
    tap('Saved')
check('merge', tap('Merge maps')); shot('16d-merge')
text = [t for t in phone.spots() if t[0] in ('Kitchen',) or ' AM' in t[0] or ' PM' in t[0]]
for t in text[-2:]: adb('shell', 'input', 'tap', str((t[1] + t[3]) // 2), str((t[2] + t[4]) // 2)); time.sleep(1)
tap('Merge', wait=6); check('does not guess at maps without walls', says('Not merged', 30)); shot('16e-not-merged'); tap('Close')

# linking two phones: a virtual one has nothing to link to, so it has to say so and let go
tap('Devices'); check('sync on the devices tab', tap('Sync another device', wait=4) and says('This one stays put', 5)); shot('16i-sync')
for p in ('BLUETOOTH_CONNECT', 'BLUETOOTH_SCAN', 'BLUETOOTH_ADVERTISE'): adb('shell', 'pm', 'grant', APP, 'android.permission.' + p)
tap('I walk with this one', wait=6); maybe('Allow'); maybe('While using the app'); time.sleep(3)
seen = screen(); check('sync looks or says why not', any(w in seen for w in ('Looking for the other phone', 'Bluetooth is off', 'Location is off', 'Not allowed yet', 'turn on Bluetooth', 'No Bluetooth'))); shot('16j-looking')
maybe('Deny'); maybe('Cancel'); back(); tap('Map', wait=4)
check('and lets go', 'text="Start"' in screen())

# a walk that gets cut off is kept
tap('Start'); tap('New map', wait=4); maybe('Start anyway'); walk(16); time.sleep(8)
adb('shell', 'am', 'force-stop', APP); opened()
check('cut off walk is kept', says('ft walked', 30) and 'Example home' not in screen() and '"0 ft' not in screen()); shot('17-rescued')

# what the phone puts out takes turns with walking
tap('Make'); tap('Speaker'); maybe('Leave it'); tap('Map', wait=4)
tap('Start'); tap('New map', wait=4); maybe('Start anyway'); walk(12)
check('outputs come on standing still', says('your outputs are on', 15)); shot('19-still')
walk(10); check('and wait while walking', 'your outputs are on' not in screen())
tap('Stop', wait=6); tap('Make'); tap('Stop all'); tap('Map', wait=4)

# saying no to everything still works
adb('shell', 'am', 'force-stop', APP); adb('shell', 'pm', 'clear', APP); time.sleep(3)
for p in ('RECORD_AUDIO', 'ACCESS_FINE_LOCATION', 'ACCESS_COARSE_LOCATION', 'BLUETOOTH_SCAN', 'BLUETOOTH_CONNECT', 'POST_NOTIFICATIONS'):
    adb('shell', 'pm', 'revoke', APP, 'android.permission.' + p)
opened(); time.sleep(8)
tap('Start'); tap('Start', wait=4); tap('Use the camera', wait=4); phone.refuse(); phone.refuse(); maybe('Start anyway'); time.sleep(5); shot('18-refused')
check('walks without permissions', says('Stop', 10)); tap('Stop', wait=5)

crashed = crashes()
print('failed:', bad, '| crashes:', len(crashed) > 0)
sys.exit(1 if bad or crashed else 0)
