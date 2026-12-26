"""Reading and pressing the screen of a virtual phone."""
import base64, io, re, subprocess, time

from PIL import Image

APP = 'site.referralmarket.omitter.test'
APK = 'app/build/outputs/apk/debug/app-debug.apk'

def adb(*args, out=False):
    r = subprocess.run(['adb', *args], capture_output=True)
    return r.stdout if out else r.returncode

def launch():
    """Opens the app the way its icon does."""
    adb('shell', 'am', 'start', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-n', APP + '/site.referralmarket.fieldplay.MainActivity')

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

def spots():
    """Every piece of text on screen and where it is."""
    found = re.findall(r'text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', screen())
    return [(t.replace('&#10;', ' '), *map(int, at)) for t, *at in found if t]

def where(label, anywhere=False):
    """The exact text if it is there, or else the first that starts with it."""
    all = spots()
    for fits in (lambda t: t == label, lambda t: t.lower() == label.lower(), lambda t: t.startswith(label), lambda t: anywhere and label in t):
        for text, x1, y1, x2, y2 in all:
            if fits(text) and y2 - y1 > 30: return (x1 + x2) // 2, (y1 + y2) // 2, x1, x2  # not a sliver at the edge
    return None

def tap(label, anywhere=False, wait=3, hold=False):
    for look in range(6):
        at = where(label, anywhere)
        if at:
            x, y = str(at[0]), str(at[1])
            adb('shell', 'input', *(['swipe', x, y, x, y, '900'] if hold else ['tap', x, y]))
            time.sleep(wait)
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

def wait_for(words, seconds):
    """Waits for words to show up, and says how long that took."""
    began = time.time()
    while True:
        seen = words in screen()
        spent = time.time() - began
        if seen or spent > seconds:
            print(f'{words!r} {"showed" if seen else "did not show"} after {spent:.0f} s')
            return seen
        time.sleep(2)

def evidence(stuck):
    """What Android says about how the app opened, and where it is if it is stuck."""
    log = adb('logcat', '-d', '-b', 'main,system,crash,events', out=True).decode(errors='ignore').splitlines()
    wanted = re.compile(r'Displayed|am_anr|ANR in|not responding|Input dispatching|Skipped \d+ frames|lowmemorykiller|am_crash|am_proc_died|' + APP)
    print('\n'.join([l for l in log if wanted.search(l)][-80 if stuck else -12:]))
    if not stuck: return
    print(adb('shell', 'dumpsys window | grep -E "mCurrentFocus|mFocusedApp"; top -b -n 1 | head -20', out=True).decode(errors='ignore'))
    pid = adb('shell', 'pidof', APP, out=True).decode().strip()
    adb('root'); adb('wait-for-device')
    if pid: print(adb('shell', 'debuggerd', '-j', pid, out=True).decode(errors='ignore')[:12000])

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

def crashes():
    """What went wrong in this app, and only this app, since the log was cleared."""
    lines = adb('logcat', '-d', out=True).decode(errors='ignore').splitlines()
    ours = []
    for i, line in enumerate(lines):
        if 'FATAL EXCEPTION' in line or 'Fatal signal' in line:
            report = lines[i:i + 14]
            print('crash in the log:', '\n'.join(report))
            if any(APP in l for l in report): ours += report
    return ours

def back():
    adb('shell', 'input', 'keyevent', '4')
    time.sleep(2)
