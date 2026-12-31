import time, subprocess, os
from phone import *

def seed(name, text):
    open('/tmp/' + name, 'w').write(text)
    adb('push', '/tmp/' + name, '/data/local/tmp/' + name)
    adb('shell', 'run-as', APP, 'cp', '/data/local/tmp/' + name, 'files/' + name)

def pic(name):
    open('shots/%s.png' % name, 'wb').write(adb('exec-out', 'screencap', '-p', out=True))

def go(label, name=None, **how):
    hit = tap(label, **how)
    print('tap', label, hit)
    if name: pic(name)
    return hit

adb('install', '-r', '-g', APK); time.sleep(5)
launch(); time.sleep(10); pic('01-first-open')
go('Options', '02-options'); back()
go('Devices', '03-devices-empty')
adb('shell', 'am', 'force-stop', APP); time.sleep(2)
now = int(time.time() * 1000); H = 3600000; M = 60000
seed('company.tsv', 'D\tWi-Fi|AndroidWifi\t0,1,2\t0\n')
tail = 'P\t39.5296\t-119.8138\t\nP\t39.5096\t-119.8000\t\nP\t39.4749\t-119.7857\t\nP\t39.5300\t-119.8139\t\n'
def w(key, name, ms, road, times, at):
    return 'W\t%s\t%s\t%d\t%d\t%d\t%d\t%d\t%s\n' % (key, name, now - 72 * H, now - H, ms, road, times, at)
tail += w('Bluetooth|Galaxy Buds (4F2A)', 'Galaxy Buds (4F2A)', 95 * M, 20 * M, 6, '0:2:%d:%d,1:2:%d:%d,2:1:%d:%d' % (40*M, now-50*H, 20*M, now-26*H, 15*M, now-H))
tail += w('Bluetooth|[TV] Room 214', '[TV] Room 214', 41 * H, 0, 9, '0:9:%d:%d' % (41*H, now - H))
tail += w('Bluetooth|C3:91:0A:7E:22:B4', 'Unnamed Bluetooth C3:91:0A:7E:22:B4', 12 * M, 0, 3, '0:2:%d:%d,3:1:%d:%d' % (8*M, now-30*H, 4*M, now-3*H))
seed('tail.tsv', tail)
launch(); time.sleep(8); go('Devices'); time.sleep(20); pic('04-devices')
if go('1 goes where', '05-suggest'):
    go('AndroidWifi', '06-suggest-ticked', anywhere=True); go('Watch closer', '07-after-watch')
go('Watched closely', '08-watched-list')
for n, label in enumerate(['Galaxy Buds', '[TV]', 'Unnamed', 'AndroidWifi']):
    if go(label, '09-one-%d' % n, anywhere=True):
        back(); time.sleep(1)
    go('Watched closely')
back()
go('Full scan'); time.sleep(50); pic('10-scan-result'); back()
go('Devices heard', '11-heard'); go('dBm', '12-heard-menu', anywhere=True); back(); back()
go('Watch', '13-watch'); time.sleep(10); pic('14-watching')
go('More', '15-more')
adb('shell', 'input', 'swipe', '540', '1800', '540', '600', '400'); time.sleep(2); pic('16-more-lower')
go('Make', '17-make')
go('Map', '18-map'); go('Saved', '19-saved'); go('store', '20-store', anywhere=True)

# mark with a whole list, then have it turn up in more places
adb('shell', 'am', 'force-stop', APP); adb('shell', 'run-as', APP, 'rm', 'files/tail.tsv')
launch(); time.sleep(8); go('Devices'); time.sleep(10); go('Devices heard'); go('Mark all known'); time.sleep(3)
adb('shell', 'am', 'force-stop', APP); time.sleep(2)
seed('company.tsv', 'D\tWi-Fi|AndroidWifi\t0,1,2,3,4,5\t0\n')
launch(); time.sleep(8); go('Devices'); time.sleep(20); pic('21-devices')
go('may be wrong', '22-doubts', anywhere=True); go('AndroidWifi', '23-settle', anywhere=True); go('Unmark and watch', '24-after', anywhere=True)
