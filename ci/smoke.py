"""Starts the app on an emulator, visits every tab, presses a few things, and fails on any crash."""
import base64, io, re, subprocess, sys, time

from PIL import Image

APP = 'site.referralmarket.fieldplay'

def adb(*args, out=False):
    r = subprocess.run(['adb', *args], capture_output=True)
    return r.stdout if out else r.returncode

def screen():
    for attempt in range(8):
        adb('shell', 'rm', '-f', '/sdcard/ui.xml')
        said = adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml', out=True)
        xml = adb('exec-out', 'cat', '/sdcard/ui.xml', out=True).decode(errors='ignore')
        if '<node' in xml:
            return xml
        print('screen read failed:', said.decode(errors='ignore').strip())
        time.sleep(2)
    return ""

def tap(label, anywhere=False):
    for look in range(4):
        for text, x1, y1, x2, y2 in re.findall(r'text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', screen()):
            text = text.replace('&#10;', ' ')
            if text.startswith(label) or (anywhere and label in text):
                adb('shell', 'input', 'tap', str((int(x1) + int(x2)) // 2), str((int(y1) + int(y2)) // 2))
                time.sleep(3)
                return True
        adb('shell', 'input', 'swipe', '540', '1700', '540', '1100', '400')  # maybe further down
        time.sleep(1)
    print('NOT FOUND:', label)
    return False

def find(words):
    """True when the words are on screen or further down."""
    for look in range(30):  # a session can be long
        if words in screen():
            return True
        adb('shell', 'input', 'swipe', '540', '1600', '540', '900', '400')
        time.sleep(1)
    return False

def refuse():
    """Says no to whatever Android is asking for."""
    for look in range(4):
        spot = re.search(r'resource-id="[^"]*permission_deny[^"]*"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', screen())
        if not spot:
            return
        x1, y1, x2, y2 = map(int, spot.groups())
        adb('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
        time.sleep(3)

def sensor(name, value):
    adb('emu', 'sensor', 'set', name, value)

def shot(name):
    png = adb('exec-out', 'screencap', '-p', out=True)
    open(f'shots/{name}.png', 'wb').write(png)
    # also into the run log as a small picture, so it can be looked at from there
    small = io.BytesIO()
    Image.open(io.BytesIO(png)).convert('RGB').resize((360, 800)).save(small, 'JPEG', quality=55)
    text = base64.b64encode(small.getvalue()).decode()
    for i in range(0, len(text), 4000):
        print(f'SHOT {name} {text[i:i + 4000]}')

def back():
    adb('shell', 'input', 'keyevent', '4')
    time.sleep(2)

adb('install', '-r', '-g', 'app/build/outputs/apk/debug/app-debug.apk')
adb('logcat', '-c')
adb('shell', 'am', 'start', '-n', APP + '/.MainActivity')
time.sleep(8)
shot('1-home')
ok = tap('Make'); shot('2-make')
ok &= tap('Presets'); shot('3-presets'); back()
ok &= tap('Thrift store mode'); time.sleep(3); shot('4-thrift')
ok &= tap('That did it'); ok &= tap('Stop all')
ok &= tap('Speaker'); adb('shell', 'dumpsys', 'battery', 'set', 'temp', '450'); time.sleep(3); shot('5-heat')
hot = 'TOO HOT' in screen() and 'text="Stop all"' not in screen()
print('stops itself when hot:', hot); ok &= hot
adb('shell', 'dumpsys', 'battery', 'reset'); time.sleep(3)
ok &= tap('Watch'); ok &= tap('Start watching'); time.sleep(12); shot('6-watch')
ok &= tap('Sound clips: off'); ok &= tap('Sound picture'); time.sleep(6); shot('7-picture')
sensor('magnetic-field', '90:40:10'); sensor('light', '900'); time.sleep(8)  # two things at once
ok &= tap('It happened'); time.sleep(7)
ok &= tap('Sessions'); shot('8-sessions')
ok &= tap(' change', True); shot('9-timeline')
text = screen()
print('check: together', 'At the same moment' in text, '| you', 'YOU: It happened' in text)
ok &= 'YOU: It happened' in text
ok &= tap('magnetic field got', True); shot('10-moment')
seen = screen(); print('check: readings', 'Magnetic field' in seen and 'Share readings'.upper() in seen.upper()); ok &= 'Magnetic field' in seen
print('check: sound kept', 'Play the sound' in seen); ok &= 'Play the sound' in seen
if 'At the same moment' not in text:
    print('check: light events', [l.strip() for l in adb('shell', 'dumpsys', 'sensorservice', out=True).decode(errors='ignore').splitlines() if 'ight' in l][:6])
back(); back()
ok &= tap('Home'); ok &= tap('Watch'); ok &= tap('Sound picture')
ok &= tap('Camera watch'); time.sleep(6); shot('11-camera'); ok &= tap('Camera watch')
ok &= tap('Devices'); shot('12-devices')
ok &= tap('Devices heard'); shot('13-list'); back()
ok &= tap('More'); shot('14-more')
# a mark made while a check is running must be kept
ok &= tap('Make'); ok &= tap('Speaker'); time.sleep(12); sensor('magnetic-field', '20:10:10'); sensor('light', '40')
for wait in range(20):
    if 'NOW TESTING' in screen(): break
    time.sleep(3)
time.sleep(6); testing = 'NOW TESTING' in screen(); shot('16-testing')
ok &= tap('It happened')
# with the real suspect skipped, what is probably the phone itself gets its turn
ok &= tap('NOW TESTING'); own = False
for wait in range(20):
    text = screen(); own = 'NOW TESTING' in text and 'sensing itself' in text
    if own: break
    time.sleep(3)
shot('19-own'); print('check: likely itself gets tested', own); ok &= own
ok &= tap('Stop all')
ok &= tap('Watch'); ok &= tap('Sessions'); ok &= tap(' change', True)
kept = find('During a test'); shot('17-kept')
print('check: automatic test ran', testing, '| mark during a test kept', kept); ok &= testing and kept
back()
ok &= tap('Sessions'); ok &= tap(' change', True)
opened = find('sensing itself') and tap('sensing itself', True); time.sleep(2)
own = 'SHARE READINGS' in screen().upper(); shot('20-own-readings')
print('check: readings kept for likely itself', own); ok &= opened and own
back(); back()
ok &= tap('Home'); ok &= tap('Keep running'); ok &= tap('Start all'); time.sleep(5)
adb('shell', 'input', 'keyevent', '3'); time.sleep(8)  # home button, app keeps running
held = b'KeepService' in adb('shell', 'dumpsys', 'activity', 'services', APP, out=True)
print('kept running in the background:', held)
ok &= held
adb('shell', 'am', 'start', '-n', APP + '/.MainActivity'); time.sleep(4); shot('15-back')
ok &= tap('Stop all')

# nothing Android does to the screen may end a session
android = int(adb('shell', 'getprop', 'ro.build.version.sdk', out=True))
if android >= 29: adb('shell', 'cmd', 'uimode', 'night', 'yes'); time.sleep(4)
adb('shell', 'settings', 'put', 'system', 'font_scale', '1.15'); time.sleep(4)
ok &= tap('Watch'); lasted = 'Stop watching' in screen(); shot('21-dark')
print('check: watching survives dark mode and text size', lasted); ok &= lasted
if android >= 29: adb('shell', 'cmd', 'uimode', 'night', 'no')
adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0'); time.sleep(4)
adb('shell', 'input', 'keyevent', '223'); time.sleep(15)  # screen off
adb('shell', 'input', 'keyevent', '224'); time.sleep(2); adb('shell', 'input', 'keyevent', '82'); time.sleep(10)
ok &= tap('Watch'); lasted = 'Stop watching' in screen()
ok &= tap('Sessions'); ok &= tap(' change', True)
noted = find('Screen off') and find('Screen on'); shot('22-screen-off')
print('check: watching survives the screen going off', lasted, '| noted', noted); ok &= lasted and noted
for l in [l for l in re.findall(r'text="([^"]*)"', screen()) if 'Screen o' in l or 'Bluetooth would' in l]: print('check: said', l)
back()
flags = re.search(r'flags=\[([^\]]*)\]', adb('shell', 'dumpsys', 'package', APP, out=True).decode(errors='ignore'))
private = bool(flags) and 'ALLOW_BACKUP' not in flags.group(1)
print('check: left out of backup', private); ok &= private

# watching has to start for someone who allowed the microphone but not location
for p in ('ACCESS_FINE_LOCATION', 'ACCESS_COARSE_LOCATION'):
    adb('shell', 'pm', 'revoke', APP, 'android.permission.' + p)
time.sleep(2)
adb('shell', 'am', 'start', '-n', APP + '/.MainActivity'); time.sleep(6)
ok &= tap('Watch'); ok &= tap('Start watching'); refuse(); time.sleep(4); shot('18-refused')
text = screen()
started = 'Stop watching' in text and 'not allowed' in text
print('check: watches without location', started); ok &= started

log = adb('logcat', '-d', out=True).decode(errors='ignore')
crash = [l for l in log.splitlines() if 'AndroidRuntime' in l or 'FATAL' in l]
alive = adb('shell', 'pidof', APP) == 0
print('\n'.join(crash[:60]))
print('alive:', alive, 'all buttons found:', ok)
sys.exit(1 if any('FATAL' in l for l in crash) or not alive or not ok else 0)
