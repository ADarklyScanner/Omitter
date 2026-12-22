"""Starts the app on an emulator, visits every tab, presses a few things, and fails on any crash."""
import re, subprocess, sys, time

APP = 'site.referralmarket.fieldplay'

def adb(*args, out=False):
    r = subprocess.run(['adb', *args], capture_output=True)
    return r.stdout if out else r.returncode

def screen():
    adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
    return adb('exec-out', 'cat', '/sdcard/ui.xml', out=True).decode(errors='ignore')

def tap(label):
    for text, x1, y1, x2, y2 in re.findall(r'text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', screen()):
        if text.replace('&#10;', ' ').startswith(label):
            adb('shell', 'input', 'tap', str((int(x1) + int(x2)) // 2), str((int(y1) + int(y2)) // 2))
            time.sleep(3)
            return True
    print('NOT FOUND:', label)
    return False

def shot(name):
    open(f'shots/{name}.png', 'wb').write(adb('exec-out', 'screencap', '-p', out=True))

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
ok &= tap('Watch'); ok &= tap('Start watching'); time.sleep(12); shot('5-watch')
ok &= tap('Camera watch'); time.sleep(6); shot('6-camera'); ok &= tap('Camera watch')
ok &= tap('Devices'); shot('7-devices')
ok &= tap('Devices heard'); shot('8-list'); back()
ok &= tap('More'); shot('9-more')
ok &= tap('Home'); ok &= tap('Keep running'); ok &= tap('Start all'); time.sleep(5)
adb('shell', 'input', 'keyevent', '3'); time.sleep(8)  # home button, app keeps running
adb('shell', 'am', 'start', '-n', APP + '/.MainActivity'); time.sleep(4); shot('10-back')
ok &= tap('Stop all')

log = adb('logcat', '-d', out=True).decode(errors='ignore')
crash = [l for l in log.splitlines() if 'AndroidRuntime' in l or 'FATAL' in l]
alive = adb('shell', 'pidof', APP) == 0
print('\n'.join(crash[:60]))
print('alive:', alive, 'all buttons found:', ok)
sys.exit(1 if crash and any('FATAL' in l for l in crash) or not alive else 0)
