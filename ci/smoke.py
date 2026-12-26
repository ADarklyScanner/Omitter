"""Starts the app on a virtual phone, uses it the way a person would, and fails on any crash."""
import re, sys, time

from phone import *

adb('uninstall', APP) # settings another test left behind must not count
adb('install', '-r', '-g', APK)
time.sleep(5)  # Android clears the old copy's task a moment late, and would take a fresh start with it
adb('logcat', '-c')
launch()
time.sleep(8)
shot('1-home')
ok = tap('Make'); shot('2-make')
ok &= tap('Presets'); shot('3-presets'); back()
ok &= tap('Thrift store mode'); time.sleep(3); shot('4-thrift')
ok &= tap('That did it'); ok &= tap('Stop all')
ok &= tap('Speaker'); adb('shell', 'dumpsys', 'battery', 'set', 'temp', '450'); time.sleep(3); shot('5-heat')
hot = 'Too hot' in screen() and 'text="Stop all"' not in screen()
print('stops itself when hot:', hot); ok &= hot
adb('shell', 'dumpsys', 'battery', 'reset'); time.sleep(3)
ok &= tap('Devices'); ok &= tap('Watch'); time.sleep(12); shot('6-watch')  # watching, without a walk
ok &= tap('More'); ok &= tap('Keep sound clips'); ok &= tap('Watch'); ok &= tap('Sound picture'); time.sleep(6); shot('7-picture')
sensor('magnetic-field', '90:40:10'); sensor('light', '900'); time.sleep(8)  # two things at once
ok &= tap('It happened'); time.sleep(7)
ok &= tap('Watch'); ok &= tap('Saved', wait=5); shot('8-saved')
ok &= tap(' change', True); shot('9-story')
ok &= tap('Full timeline'); shot('9-timeline')
text = screen()
print('check: together', 'At the same moment' in text, '| you', 'You: it happened' in text)
ok &= 'You: it happened' in text
ok &= tap('magnetic field got', True); shot('10-moment')
seen = screen(); print('check: readings', 'Magnetic field' in seen and 'SHARE' in seen.upper()); ok &= 'Magnetic field' in seen
print('check: sound kept', 'Play the sound' in seen); ok &= 'Play the sound' in seen
if 'At the same moment' not in text:
    print('check: light events', [l.strip() for l in adb('shell', 'dumpsys', 'sensorservice', out=True).decode(errors='ignore').splitlines() if 'ight' in l][:6])
back(); back(); ok &= tap('Watch')  # the reading, the timeline, then off the map
ok &= tap('Sound picture')
ok &= tap('Camera watch'); time.sleep(6); shot('11-camera')
if 'The camera can' in screen(): ok &= tap('OK')  # a virtual camera may show black
ok &= tap('Camera watch')
ok &= tap('Devices'); shot('12-devices')
ok &= tap('Devices heard'); shot('13-list'); back()
ok &= tap('More'); shot('14-more')
# a mark made while a check is running must be kept
ok &= tap('Make'); ok &= tap('Speaker'); time.sleep(12); sensor('magnetic-field', '20:10:10'); sensor('light', '40')
for wait in range(20):
    if 'Testing: ' in screen(): break
    time.sleep(3)
time.sleep(6); testing = 'Testing: ' in screen(); shot('16-testing')
ok &= tap('It happened')
# with the real suspect skipped, what is probably the phone itself gets its turn
ok &= tap('Testing: '); own = False
for wait in range(20):
    text = screen(); own = 'Testing: ' in text and 'probably the phone itself' in text
    if own: break
    time.sleep(3)
shot('19-own'); print('check: likely itself gets tested', own); ok &= own
ok &= tap('Stop all')
ok &= tap('Watch'); ok &= tap('Saved', wait=5); ok &= tap(' change', True); ok &= tap('Full timeline')
kept = find('During a test'); shot('17-kept')
print('check: automatic test ran', testing, '| mark during a test kept', kept); ok &= testing and kept
back(); ok &= tap('Watch')
ok &= tap('Saved', wait=5); ok &= tap(' change', True); ok &= tap('Full timeline')
opened = find('probably the phone itself') and tap('probably the phone itself', True); time.sleep(2)
own = 'EVERY READING' in screen().upper(); shot('20-own-readings')
print('check: readings kept for likely itself', own); ok &= opened and own
back(); back(); ok &= tap('More'); ok &= tap('Keep running'); ok &= tap('Start all'); time.sleep(5)
adb('shell', 'input', 'keyevent', '3'); time.sleep(8)  # home button, app keeps running
held = b'KeepService' in adb('shell', 'dumpsys', 'activity', 'services', APP, out=True)
print('kept running in the background:', held)
ok &= held
launch(); time.sleep(4); shot('15-back')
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
ok &= tap('Saved', wait=5); ok &= tap(' change', True); ok &= tap('Full timeline')
noted = find('Screen off') and find('Screen on'); shot('22-screen-off')
print('check: watching survives the screen going off', lasted, '| noted', noted); ok &= lasted and noted
for l in [l for l in re.findall(r'text="([^"]*)"', screen()) if 'Screen o' in l or 'Bluetooth would' in l]: print('check: said', l)
back(); ok &= tap('Watch')
flags = re.search(r'flags=\[([^\]]*)\]', adb('shell', 'dumpsys', 'package', APP, out=True).decode(errors='ignore'))
private = bool(flags) and 'ALLOW_BACKUP' not in flags.group(1)
print('check: left out of backup', private); ok &= private

# watching has to start for someone who allowed the microphone but not location
for p in ('ACCESS_FINE_LOCATION', 'ACCESS_COARSE_LOCATION'):
    adb('shell', 'pm', 'revoke', APP, 'android.permission.' + p)
time.sleep(2)
launch(); time.sleep(6)
if adb('shell', 'pidof', APP) != 0:  # taking a permission away closes the app, and that can swallow the next start
    print('check: started it a second time'); launch(); time.sleep(6)
ok &= tap('Devices'); refuse(); ok &= tap('Watch'); time.sleep(4); shot('18-refused')
text = screen()
started = 'Stop watching' in text and 'Not allowed' in text
print('check: watches without location', started); ok &= started

crash = crashes()
alive = adb('shell', 'pidof', APP) == 0
print('alive:', alive, 'all buttons found:', ok)
sys.exit(1 if crash or not alive or not ok else 0)
