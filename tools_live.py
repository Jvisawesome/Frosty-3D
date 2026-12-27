"""Drives the whole app on an emulator and takes pictures of its screens."""
import glob, os, re, struct, subprocess, sys, time, traceback
import xml.etree.ElementTree as ET
P = 'io.github.jvisawesome.frosty3d'
PART = sys.argv[1]; OUT = f'live/{PART}'
import shutil; shutil.rmtree('live', ignore_errors=True); os.makedirs(OUT)
log = open(f'{OUT}/steps.txt', 'w')
def say(*a): print(*a, flush=True); print(*a, file=log, flush=True)
def adb(*a, out=False, t=60):
    try: r = subprocess.run(['adb', *a], capture_output=True, timeout=t)
    except subprocess.TimeoutExpired: say('timeout', a); return b'' if out else None
    return r.stdout if out else r
def sh(c, **k): return adb('shell', c, out=True, **k).decode(errors='replace')
n = 0
stream = subprocess.Popen(['adb', 'logcat'], stdout=open(f'{OUT}/stream.txt', 'wb'))
def shot(name, wait=1.2):
    global n; time.sleep(wait)
    open(f'{OUT}/{n:02d}-{name}.png', 'wb').write((lambda b: b[max(b.find(b'\x89PNG'), 0):])(adb('exec-out', 'screencap', '-p', out=True))); n += 1
def nodes():
    sh('uiautomator dump /sdcard/ui.xml')
    try: root = ET.fromstring(adb('exec-out', 'cat', '/sdcard/ui.xml', out=True))
    except ET.ParseError: return []
    o = []
    for e in root.iter('node'):
        b = list(map(int, re.findall(r'-?\d+', e.get('bounds'))))
        o.append((e.get('text') or '', e.get('content-desc') or '', b, e.get('resource-id') or '', e))
    return o
def find(what, tries=4):
    for _ in range(tries):
        for t, d, b, i, e in nodes():
            if re.fullmatch(what, t, re.I) or re.fullmatch(what, d, re.I) or i.endswith('/' + what): return b
        time.sleep(1)
def tap(what, tries=4, long=False):
    b = find(what, tries)
    if not b:
        say('NOT FOUND', what, '| on screen:', [t or d for t, d, *_ in nodes() if t or d][:40]); return False
    x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    sh(f'input swipe {x} {y} {x} {y} 900' if long else f'input tap {x} {y}'); say('tap', what, x, y); time.sleep(1.2); return True
def back(): sh('input keyevent 4'); time.sleep(1)
def scroll(d=600):
    w, h = SIZE; sh(f'input swipe {w//2} {int(h*.75)} {w//2} {int(h*.75)-d} 400'); time.sleep(.8)
SIZE = (1224, 924)
def size(w, h):
    global SIZE; SIZE = (w, h); sh(f'wm size {w}x{h}'); time.sleep(4)
exec(open('tools_scenes.py').read())
try: main()
except Exception: say(traceback.format_exc())
stream.kill(); t = open(f'{OUT}/stream.txt', 'rb').read()[-60000:]; open(f'{OUT}/stream.txt', 'wb').write(t)
crash = sh('logcat -d -b crash')
open(f'{OUT}/crash.txt', 'w').write(crash[-20000:])
open(f'{OUT}/log.txt', 'w').write('\n'.join(l for l in sh('logcat -d').splitlines() if re.search('Citra|Azahar|AndroidRuntime|Shelf|GLES|System.err', l))[-30000:])
