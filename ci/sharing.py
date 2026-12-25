"""A busy evening fills the log. Sharing it has to work anyway, and nothing may be missing."""
import io, re, subprocess, sys, time, zipfile

from phone import *

LINES = 6000

adb('install', '-r', '-g', APK)
launch(); time.sleep(6)
adb('shell', 'am', 'force-stop', APP); adb('logcat', '-c')
line = '2026-12-22 19:%02d:%02d  It got quieter | Sound level 13.8 to 2.41 dB | During a test: First pass, trial 3 of 12, with it | running: Speaker (on 500 ms, off 500 ms, strength 40%%, 440 Hz)'
text = '\n'.join(line % (i // 60 % 60, i % 60) for i in range(LINES)) + '\nthe very last line\n'
subprocess.run(['adb', 'shell', f'run-as {APP} sh -c "cat > files/log.txt"'], input=text.encode())
launch(); time.sleep(6)
ok = tap('More') and tap('Share everything', wait=6)
time.sleep(5)
shot('share-everything')
away = 'text="More"' not in screen()
alive = adb('shell', 'pidof', APP) == 0
crash = crashes()
print('check: a full log opens the share screen', away, '| app still running', alive, '| crash', bool(crash))
packed = subprocess.run(['adb', 'exec-out', f"run-as {APP} sh -c 'cat cache/shared/*.zip'"], capture_output=True).stdout
try:
    inside = zipfile.ZipFile(io.BytesIO(packed))
    kept = inside.read('log.txt').decode().rstrip().split('\n')
    print('check: what is shared:', len(packed), 'bytes,', inside.namelist()[:12], '| log lines', len(kept), '|', kept[-1])
    whole = 'report.txt' in inside.namelist() and kept[-1] == 'the very last line' and len(kept) > LINES
except Exception as e:
    print('check: got', len(packed), packed[:200], repr(e))
    whole = False
sys.exit(0 if ok and away and alive and not crash and whole else 1)
