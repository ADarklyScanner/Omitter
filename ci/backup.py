"""Fills the app, exports, removes the app altogether, installs it again and imports. All of it has to be back."""
import hashlib, re, subprocess, sys, time

from phone import *

APK = 'app/build/outputs/apk/debug/app-debug.apk'
ok = True

def inside(command, text=None):
    return subprocess.run(['adb', 'shell', f"run-as {APP} sh -c '{command}'"], input=text, capture_output=True).stdout

def check(what, good):
    global ok
    ok = ok and bool(good); print('check:', what, bool(good))

def start():
    adb('shell', 'am', 'start', '-n', APP + '/.MainActivity'); time.sleep(8)

def files():
    names = inside('cd files; ls -1 sessions/* moments/* clips/* devices.tsv finds.tsv changes.tsv').decode().split('\n')
    return {n.strip(): hashlib.md5(inside(f'cat "files/{n.strip()}"')).hexdigest() for n in names if n.strip()}

def pick(name):
    """Finds a file in Android's own file screen."""
    for place in (None, 'Downloads', 'Download'):
        if place:
            for menu in ('Show roots',):
                at = re.search(r'content-desc="%s"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % menu, screen())
                if at:
                    x1, y1, x2, y2 = map(int, at.groups())
                    adb('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(3)
            if not where(place): continue
            tap(place)
        at = where(name)
        for up in (0, 60, 260):  # its name, just above it, its picture
            if not at: break
            x, y = str(at[0]), str(at[1] - up)
            adb('shell', 'input', 'swipe', x, y, x, y, '80'); time.sleep(6)
            if 'documentsui' not in screen(): return True
            print('file screen: pressing', x, y, 'did nothing')
    return False

adb('uninstall', APP); adb('install', '-r', '-g', APK); adb('logcat', '-c')
start(); adb('shell', 'am', 'force-stop', APP)
inside('mkdir -p files/sessions files/moments files/clips shared_prefs')
now = 1766460000000
inside(f'cat > files/sessions/{now}.tsv', f'{now}\tINFO\t0\tStarted\n{now + 5000}\tCHANGE\t{now + 5000}\tIt got brighter\\nLight 50 to 900 lux\n'.encode())
inside(f'cat > files/moments/{now + 5000}.tsv', b'some readings\n')
inside('cat > "files/clips/12-22 19.40.05.wav"', bytes(range(256)) * 400)
inside('cat > files/devices.tsv', b'Bluetooth|aa:bb:cc:dd:ee:02\t2026-11-01\t2026-12-22\t9\tCar keys\n')
inside('cat > files/finds.tsv', b'\t1\t500\t500\t40\t0\t0\t440.0\t450.0\t\t19:40:11  Toys: whistle\t0\n')
inside('cat > shared_prefs/known.xml', b'<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><set name="keys"><string>N|Bluetooth|Car keys</string></set></map>\n')
inside('cat > shared_prefs/app.xml', b'<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><boolean name="auto" value="false" /><int name="sensitivity" value="13" /><set name="favorites"><string>Toys: whistle</string></set></map>\n')
start()
before = files(); print('check: saved', len(before), 'files')

tap('More'); tap('Export all', wait=6); shot('x1-export')
saved = tap('Save', wait=6)
shot('x2-exported'); check('export goes back to the app', saved and where('Export all'))

adb('uninstall', APP); adb('install', '-r', '-g', APK); start()
check('the app is empty', len(files()) <= 1)
tap('More'); tap('Import', wait=6); shot('x3-import')
found = pick('Liminal 20'); shot('x4-ask')
check('the export can be picked', found and 'replaces everything' in screen())
if not found:
    log = adb('logcat', '-d', out=True).decode(errors='ignore').splitlines()
    print('\n'.join('DBG ' + l for l in log if re.search(r'ocumentsui|DocumentsUI|Documents |MediaProvider|DownloadStorage|picker', l, re.I))[-9000:])
    print('DBG', re.findall(r'<node[^>]*Liminal[^>]*>', screen()))
tap('Replace', wait=8); shot('x5-imported')
after = files()
check('every file is back', before and all(after.get(n) == h for n, h in before.items()))
if after != before: print('check: differs', {n for n in before if after.get(n) != before[n]}, set(after) - set(before))
adb('shell', 'input', 'keyevent', '3'); time.sleep(3); adb('shell', 'am', 'force-stop', APP); start()  # nothing old may be written over it
again = files()
check('and still there next time', all(again.get(n) == h for n, h in before.items()))
known, kept = inside('cat shared_prefs/known.xml').decode(), inside('cat shared_prefs/app.xml').decode()
check('known devices', 'N|Bluetooth|Car keys' in known)
check('settings and favorites', 'name="auto" value="false"' in kept and 'name="sensitivity" value="13"' in kept and 'Toys: whistle' in kept)
tap('Make'); tap('My finds'); check('finds', 'whistle' in screen()); back()
tap('Watch'); tap('Sessions'); check('sessions', '1 change' in screen()); shot('x6-sessions'); back()

# something that is not an export must leave everything alone
adb('shell', 'echo nonsense > /sdcard/Download/wrong.zip'); adb('shell', 'am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', 'file:///sdcard/Download/wrong.zip'); time.sleep(3)
tap('More'); tap('Import', wait=6)
if pick('wrong'):
    tap('Replace', wait=6); check('a wrong file changes nothing', all(files().get(n) == h for n, h in before.items()))
else:
    print('check: could not pick the wrong file here'); back()

crash = crashes()
alive = adb('shell', 'pidof', APP) == 0
print('check: still running', alive, '| crash', bool(crash))
sys.exit(0 if ok and alive and not crash else 1)
