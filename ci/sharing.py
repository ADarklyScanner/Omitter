"""A busy evening fills the log. Sharing it has to work anyway, and nothing may be missing."""
import re, subprocess, sys, time

from phone import *

LINES = 6000

adb('install', '-r', '-g', 'app/build/outputs/apk/debug/app-debug.apk')
adb('shell', 'am', 'start', '-n', APP + '/.MainActivity'); time.sleep(6)
adb('shell', 'am', 'force-stop', APP); adb('logcat', '-c')
line = '2026-12-22 19:%02d:%02d  It got quieter | Sound level 13.8 to 2.41 dB | During a test: First pass, trial 3 of 12, with it | running: Speaker (on 500 ms, off 500 ms, strength 40%%, 440 Hz)'
text = '\n'.join(line % (i // 60 % 60, i % 60) for i in range(LINES)) + '\nthe very last line\n'
subprocess.run(['adb', 'shell', f'run-as {APP} sh -c "cat > files/log.txt"'], input=text.encode())
adb('shell', 'am', 'start', '-n', APP + '/.MainActivity'); time.sleep(6)
ok = tap('More') and tap('Share log', wait=6)
shot('share-log')
away = 'text="More"' not in screen()
alive = adb('shell', 'pidof', APP) == 0
crash = crashes()
print('check: a full log opens the share screen', away, '| app still running', alive, '| crash', bool(crash))
kept = subprocess.run(['adb', 'shell', f'run-as {APP} sh -c "tail -n 1 cache/shared/*; wc -l cache/shared/*"'], capture_output=True).stdout.decode()
print('check: what is shared:', ' '.join(kept.split()))
whole = 'the very last line' in kept and str(LINES) in kept.replace(str(LINES + 1), str(LINES))
sys.exit(0 if ok and away and alive and not crash and whole else 1)
