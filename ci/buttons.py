"""Presses every button, switch and slider on every tab and checks that each one does its job."""
import re, sys, time

from phone import *

results = []

def words():
    return screen().replace('&#10;', ' ').replace('&amp;', '&')

def alive():
    return adb('shell', 'pidof', APP) == 0

def check(name, good):
    good = bool(good) and alive()
    results.append((name, good))
    print('button:', name, 'ok' if good else 'FAILED')
    if not good: shot('failed-' + re.sub(r'\W+', '-', name))

def press(label, expect=None, lacks=None, name=None, **how):
    hit = tap(label, **how)
    text = words()
    check(name or label, hit and (expect is None or expect in text) and (lacks is None or lacks not in text))
    return text

def checked(label):
    at = re.search(r'text="%s[^"]*"[^>]*?checked="(\w+)"' % label, screen())
    return at and at.group(1) == 'true'

def switch(label):
    if not where(label): find('text="' + label)
    before = checked(label); tap(label, wait=2); after = checked(label)
    check(label, before is not None and after == (not before))

def tab(name):
    tap(name, wait=1)

android = int(adb('shell', 'getprop', 'ro.build.version.sdk', out=True))
adb('uninstall', APP)
adb('install', '-r', '-g', APK)
time.sleep(5)  # Android clears the old copy's task a moment late, and would take a fresh start with it
adb('logcat', '-c')
sensor('light', '100'); sensor('magnetic-field', '10:40:10')
launch()
opened = wait_for('text="Options"', 30)
evidence(stuck=not opened)

# the map is where it starts, and the same five are under every screen
shot('a-home'); check('opens on the map', opened)
press('Make', 'Presets'); back(); check('back goes to the map', 'text="Options"' in screen())
press('Devices', 'Devices heard'); press('Map', 'Options')
press('Watch', 'Stop watching', name='Devices tab listens'); press('Map', 'Options', name='Map from another tab')
tab('More'); switch('Keep running when I leave'); switch('Keep running when I leave')

# make
tab('Make')
for output in ('Speaker', 'Vibration motor', 'NFC', 'Bluetooth', 'Flashlight', 'Wi-Fi hotspot'):
    tap(output); text = words()
    if output + ' On' in text:
        tap(output); check(output, output + ' Off' in words())
    else:
        print('button:', output, 'not on this phone'); check(output + ' stays off', output + ' Off' in text)
tap('Screen flash'); covered = 'text="Presets"' not in screen()
adb('shell', 'input', 'tap', '540', '1200'); time.sleep(3)
check('Screen flash', covered and 'Screen flash Off' in words())
press('Presets', 'Haunt'); press('Toys', 'Whistle'); press('Whistle', 'Speaker On', name='Preset starts')
shot('b-make')
press('Stop all', 'Speaker Off')
tap('Presets'); tap('Toys'); press('Whistle', '★', hold=True, name='Hold to favorite'); back()
press('Presets', 'Favorites', name='Favorites group'); back()
press('Shuffle', 'Shuffle: '); tap('Stop all')
press('Thrift store mode', 'Thrift store: '); press('That did it'); tap('Stop all')
tab('More'); press('My finds', 'Speaker'); back(); tab('Make')
def slide(start):
    """Taps the bar under a label, once it is well clear of the buttons at the bottom."""
    for look in range(8):
        line = next((s for s in spots() if s[0].startswith(start)), None)
        if line and line[4] < 1800: break
        adb('shell', 'input', 'swipe', '30', '1500', '30', '1100', '600'); time.sleep(1)
    else:
        return check('Slider ' + start, False)
    for x in ('800', '400'):  # it may already be sitting at the first one
        adb('shell', 'input', 'tap', x, str(line[4] + 25)); time.sleep(2)
        after = next((t for t, *_ in spots() if t.startswith(start)), None)
        if after != line[0]: break
    check('Slider ' + start, after and after != line[0])

tap('Advanced')
for start in ('On for', 'Off for', 'Pitch', 'Strength', 'Runs'): slide(start)
shot('c-make-lower')
press('Screen color', 'Screen color: red')

# watch
tab('Watch')
press('Stop watching', 'Saved'); check('watching stops', 'text="Start"' in screen())
tab('Devices'); tab('Watch'); time.sleep(12)
tab('More'); switch('Test changes automatically'); switch('Keep sound clips'); switch('Keep sound clips')
slide('Sensitivity'); shot('u-more')
sensor('light', '101')  # the first reading after starting can go missing
tab('Make'); tap('Speaker'); time.sleep(6); sensor('light', '900'); time.sleep(8); tap('Stop all')
time.sleep(12); sensor('light', '50'); time.sleep(6); tab('Watch'); shot('d-watch')
press('Saved', 'change'); back(); tab('Watch')
press('What stood out', 'Other recordings'); shot('d-story')
press('Compare phones', 'Pick the summary'); back()
tab('Watch'); press('What stood out', 'Other recordings'); press('Full timeline', 'devices and test steps'); back(); tab('Watch')
switch('Sound picture'); shot('v-picture'); switch('Sound picture')
switch('Camera watch'); time.sleep(3); shot('w-camera'); switch('Camera watch')

def change():
    """Opens the change that is there to be tested."""
    tab('Watch'); return tap('It got brighter', True)

press('Test a change', 'It got'); press('It got brighter', 'Find what causes it', anywhere=True, name='A change in the list')
press('Readings', 'Every reading'); press('Every reading', 'Only what changed'); shot('f-moment'); back()
check('A change on the page', change())
for _ in range(3): # a new change can push the list down under the finger
    if tap('I know what it was') and where('Save'): break
    back(); change()
adb('shell', 'input', 'text', 'fridge'); time.sleep(2); press('Save', 'You said: fridge')
change(); press('Repeat it', 'Repeating Speaker'); shot('g-repeat'); press('Stop all', 'Start all')
change(); press('Find what causes it', 'Check this phone first'); press('Test anyway', 'This runs it again'); shot('h-ask')
press('Start', 'trial 1 of 12', name='Start the search'); shot('i-search'); press('Stop all', 'Start all', name='Stop the search')
tab('Make'); tap('Speaker'); tab('Watch'); press('Sweep', 'Sweep, step'); shot('j-sweep'); press('Stop all', 'Start all', name='Stop the sweep')
tab('Watch'); find('Show every signal'); switch('Show every signal'); shot('e-watch-all')
press('Light', 'Light: ', name='Graph another signal')
tab('Watch'); find('Show every signal'); switch('Show every signal'); time.sleep(20)
adb('shell', 'input', 'swipe', '540', '1500', '540', '1200', '600'); time.sleep(2)  # at the very top new rows are meant to come in
before = where('Show every signal'); sensor('light', '700'); time.sleep(3); after = where('Show every signal')
check('The page holds still', before and before == after); print('at', before, after); shot('k-watch-lower')
tab('Watch'); press('It happened'); time.sleep(6)
check('It happened is listed', find('It happened, marked by you'))
tab('More'); press('Check for updates', 'Updates', wait=8); back()
tab('More'); press('Play clips'); back() if 'Delete all' in words() or 'DELETE ALL' in words() else None
tap('Share everything', wait=6); check('Share everything', 'text="More"' not in screen()); back()
tab('More'); press('Clear log', 'Saved recordings stay'); shot('l-clear'); tap('Clear'); tab('Watch'); check('Clear', 'fridge' not in words())

# devices
tab('Devices'); tap('Full scan'); text = words(); shot('m-scan')
check('Full scan', 'Full scan, about' in text and 'Running: ' not in text); time.sleep(48)
text = words(); shot('n-scan-done'); check('Full scan ends', 'Full scan, about' not in text)
if ' known' in text: press('Mark all known', 'Devices heard')
tab('Devices'); press('Devices heard', '(known)'); known = words().count('(known)'); tap('(known)', True); press('Not known')
check('One less known', words().count('(known)') == known - 1); shot('o-devices')
tap('dBm', True); press('Find it', 'dBm'); shot('p-find'); press('Stop all', 'Start all', name='Stop finding')
press('Warmer / colder finder', 'Find which one?'); back()

# more
tab('More'); shot('q-more')
press('Coil how-to', 'enameled wire'); shot('r-coil'); back()
if android >= 33: tap('Add Full scan'); check('Add Full scan to quick settings', 'text="Coil how-to"' not in screen()); shot('s-tile'); back()
tab('More'); press('Forget known devices', 'Forget known devices?'); press('Forget', 'Start all', name='Forget known')
press('Forget device history', 'Forget every device ever heard?'); press('Forget', 'Start all', name='Forget history')
press('Start all', 'Running: '); time.sleep(3); shot('t-all'); press('Stop all', lacks='Running: ')

crash = crashes()
# what was chosen is still chosen next time
tab('More'); adb('shell', 'input', 'keyevent', '3'); time.sleep(3); adb('shell', 'am', 'force-stop', APP); time.sleep(2)
launch(); time.sleep(6); tab('More')
check('Settings are remembered', checked('Test changes automatically') is False)
crash += crashes()
bad = [name for name, good in results if not good]
print('buttons pressed:', len(results), 'failed:', bad)
sys.exit(1 if bad or crash else 0)
