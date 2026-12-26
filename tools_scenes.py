def smdh(title, pub, rgb):
    b = bytearray(0x36C0); b[0:4] = b'SMDH'
    for l in range(16):
        o = 8 + l * 0x200
        for off, s, size in ((0, title, 0x80), (0x80, title, 0x100), (0x180, pub, 0x80)):
            e = s.encode('utf-16le')[:size - 2]; b[o + off:o + off + len(e)] = e
    r, g, c = rgb
    def px(k): return struct.pack('<H', (int(r * k) >> 3) << 11 | (int(g * k) >> 2) << 5 | int(c * k) >> 3)
    for i in range(24 * 24): b[0x2040 + i * 2:0x2042 + i * 2] = px(1)
    for i in range(48 * 48): b[0x24C0 + i * 2:0x24C2 + i * 2] = px(1 if (i // 64) % 2 else .82)
    return bytes(b)
def homebrew(path, title, pub, rgb):
    s = smdh(title, pub, rgb); hdr = 44; body = hdr + 24
    h = b'3DSX' + struct.pack('<HHIIIIII', hdr, 8, 0, 0, 0x1000, 0, 0, 0) + struct.pack('<III', body + 0x1000, len(s), 0)
    open(path, 'wb').write(h + bytes(24) + bytes(0x1000) + s)
GAMES = [('Star Garden', (79, 165, 69)), ('Turbo Comet Racers', (216, 64, 44)), ('Bubble Parade', (224, 112, 160)), ('Tiny Dungeon Tales', (46, 138, 91)), ('Skyline Drifters', (42, 112, 192)), ('Meadow Days', (122, 176, 64)), ('Moonlight Tactics', (58, 79, 160)), ('Sunset Safari', (224, 138, 32))]
def pick_folder(name):
    """In the system's folder picker"""
    time.sleep(2)
    if not find(name, 2):
        tap('Show roots', 2); tap('sdk_gphone.*|Android SDK.*', 2)
    tap(name, 3); tap('Use this folder', 3); tap('Allow', 3); time.sleep(2)
def setup():
    adb('install', '-r', '-t', glob.glob('src/android/app/build/outputs/apk/vanilla/release/*.apk')[0], t=200)
    os.makedirs('/tmp/g', exist_ok=True)
    sh('mkdir -p /sdcard/Frosty /sdcard/Games')
    for t, c in GAMES:
        f = f'/tmp/g/{t}.3dsx'; homebrew(f, t, 'Frosty Test Games', c); adb('push', f, '/sdcard/Games/')
    for p in ('POST_NOTIFICATIONS', 'RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {P} android.permission.{p}')
    sh(f'appops set {P} MANAGE_EXTERNAL_STORAGE allow')
    sh('settings put global window_animation_scale 1; settings put system screen_off_timeout 1800000')
    sh(f'monkey -p {P} 1'); time.sleep(12)
    shot('setup-welcome'); tap('Get started'); shot('setup-permissions'); tap('Next')
    shot('setup-folders')
    tap('Select User Folder|Select User Directory|Select Azahar User Folder|User Folder'); pick_folder('Frosty')
    shot('setup-after-folder')
    tap('Applications|Games'); pick_folder('Games'); tap('Next', 2); shot('setup-done'); tap('Done|Continue'); time.sleep(6)
def main():
    size(1224, 924); sh('wm density 210'); time.sleep(2)
    setup(); shot('menu')
    say([(t, d, i) for t, d, b, i, e in nodes() if t or d])
    tap('Settings'); shot('home-settings'); scroll(); shot('home-settings-2')
