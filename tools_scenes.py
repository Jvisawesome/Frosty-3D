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
    open(path, 'wb').write(h + bytes(24) + struct.pack('<I', 0xEAFFFFFE) * 0x400 + s)
GAMES = [(t, (90 + 20 * i, 120, 200 - 15 * i)) for i, t in enumerate(['Super Mario 3D Land', 'Cubic Ninja', 'Garfield Kart', 'Tomodachi Life', 'Shin Megami Tensei IV', 'Fire Emblem Fates - Birthright', 'Pokémon Omega Ruby', 'Not A Real Game Anywhere'])]
def pick_folder(name):
    """In the system's folder picker"""
    time.sleep(2)
    if not find(name, 2):
        tap('Show roots', 2); tap('sdk_gphone.*|Android SDK.*', 2)
    tap(name, 3); tap('Use this folder', 3); tap('Allow', 3); time.sleep(2)
def setup():
    adb('install', '-r', '-t', 'apk/app.apk', t=200)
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
    tap('Select User Folder|Select User Directory|Select Azahar User Folder|User Folder'); pick_folder('Frosty'); tap('OK'); time.sleep(3)
    shot('setup-after-folder')
    tap('Games|Applications'); pick_folder('Games'); tap('OK', 1); tap('Next', 2); shot('setup-done'); tap('Continue'); time.sleep(6)
def screens(tag, all=True):
    shot(tag + '-menu', 3)
    tap('Look and music'); shot(tag + '-look'); back()
    tap('Settings'); shot(tag + '-home', 2); scroll(); shot(tag + '-home2')
    if all:
        scroll(1500); tap('About'); shot(tag + '-about'); back(); time.sleep(1)
        tap('System Files|Set Up System Files|.*System Files.*'); shot(tag + '-system-files'); back(); time.sleep(1)
    scroll(-1500); scroll(-1500); tap('Settings'); time.sleep(2); shot(tag + '-settings')
    tap('Graphics'); shot(tag + '-graphics', 2); tap('Internal Resolution'); shot(tag + '-dialog'); back()
    scroll(); shot(tag + '-graphics2'); back(); back(); time.sleep(1)
    tap('Search'); shot(tag + '-search'); tap('Applications|Games'); time.sleep(3)
def relook(name):
    if not tap('Look and music', 2): tap('Settings', 2); tap('Look and music')
    tap(name); time.sleep(5)
def choose(style, layout):
    tap('Settings'); time.sleep(1); tap('TV skin'); tap(style); tap(layout); shot('dialog-' + style.replace(' ', '') + '-' + layout.replace(' ', '')); tap('Done'); back(); time.sleep(2)
def boot(tag):
    sh('am force-stop ' + P); sh('settings put global overlay_display_devices none'); sh(f'monkey -p {P} 1'); time.sleep(9)
    tap('Super Mario 3D Land'); time.sleep(1); tap('Play'); time.sleep(20); shot(tag + '-phone')
    sh('settings put global overlay_display_devices 1920x1080/240'); time.sleep(8); shot(tag + '-tv')
def tv():
    sh('am force-stop ' + P)
    cfg = sh('ls /sdcard/Frosty/config/config.ini; cat /sdcard/Frosty/config/config.ini | grep -v "^#" | grep .'); say(cfg[:600])
    sh('mkdir -p /sdcard/Frosty/config')
    open('/tmp/c.ini', 'w').write('[Renderer]\ngraphics_api = 1\nbg_red = 1\nbg_blue = 0\nbg_green = 0\n[Layout]\nbg_red = 1\n'); adb('push', '/tmp/c.ini', '/sdcard/Frosty/config/config.ini')
    sh(f'monkey -p {P} 1'); time.sleep(9)
    if PART == 'glass':
        boot('console')
        sh('wm size 1848x1386'); time.sleep(5); shot('large'); back(); time.sleep(2); shot('drawer'); scroll(); shot('drawer2')
        if tap('menu_secondary_screen_layout|.*Secondary.*'):
            shot('popup'); tap('TV skin'); shot('live-dialog'); tap('Glass city'); shot('live-glass', 3); tap('Stacked'); shot('live-stacked', 3); tap('No skin'); shot('live-off', 3); tap('Cream'); shot('live-cream', 3)
        sh('settings put global overlay_display_devices none'); shot('gone', 4)
        sh('settings put global overlay_display_devices 1280x960/240'); shot('other-shape', 8)
    else:
        choose('Glass city', 'Side by side'); boot('glass')
        sh('am force-stop ' + P); sh(f'monkey -p {P} 1'); time.sleep(9); choose('Cream', 'Side by side'); boot('cream')
        sh('am force-stop ' + P); sh(f'monkey -p {P} 1'); time.sleep(9); choose('Cream', 'Stacked'); boot('cream2')
        sh('am force-stop ' + P); sh(f'monkey -p {P} 1'); time.sleep(9); choose('Console', 'Stacked'); boot('console2')
def main():
    size(1224, 924); sh('wm density 210'); sh('settings put global window_animation_scale 0'); time.sleep(2)
    setup()
    if not find('Surprise me', 3): say('NO MENU', [(t, d) for t, d, *_ in nodes()]); shot('stuck'); return
    def flip(k):
        for i in range(k):
            relook('Cream' if i % 2 == 0 else 'Glass city'); p = sh(f'pidof {P}').strip(); say('STRESS', i, p, sh(f'dumpsys meminfo {P} | grep -E "TOTAL PSS|GL mtrack|Graphics:|Activities"').split())
            if not p: return
        shot('end')
    if PART.startswith('stress'):
        sh('setprop debug.frosty.v ' + {'stress1': 'off', 'stress2': 'flat', 'stress3': 'normal'}[PART])
        sh(f'am force-stop {P}'); sh(f'monkey -p {P} 1'); time.sleep(8); shot('start')
        for i in range(4):
            size(624, 986); time.sleep(4); p = sh(f'pidof {P}').strip(); say('COVER', i, p); shot('cover')
            if not p: return
            size(1224, 924); time.sleep(3)
    if PART in ('glass', 'cream'): return tv()
    if True:
        time.sleep(45); G = 'Super Mario 3D Land'
        if PART == 'cream': relook('Cream')
        shot('menu', 3); tap(G, long=True); shot('sheet', 2); tap('Cartridge art'); shot('looking', .3); time.sleep(25); shot('choices')
        tap('Box art'); time.sleep(3); shot('picked')
        sh(f'am force-stop {P}'); sh(f'monkey -p {P} 1'); time.sleep(12); shot('restarted')
        tap(G, long=True); tap('Cartridge art'); time.sleep(25); shot('choices-again'); tap('Automatic'); time.sleep(3); shot('automatic')
        tap('Not A Real Game Anywhere', long=True); shot('no-choices', 2)
        return
    if PART == 'glass':
        screens('glass'); tap('Turbo Comet Racers', long=True); shot('glass-game'); tap('Cheats', 2); shot('glass-cheats', 2); back(); back()
        relook('Classic'); shot('classic-menu'); tap('Options'); shot('classic-home'); tap('Settings'); shot('classic-settings')
    if PART == 'cream':
        relook('Cream'); screens('cream')
        tap('Turbo Comet Racers', long=True); shot('cream-game'); back(); time.sleep(1)
        tap('Tiny Dungeon Tales'); shot('cream-chosen', 1); tap('Play'); [shot('cream-fly', .03) for _ in range(2)]; sh(f'am force-stop {P}'); sh(f'monkey -p {P} 1'); time.sleep(10); shot('cream-hero')
    if PART == 'sizes':
        size(924, 1224); shot('glass-tall', 3); tap('Settings'); shot('glass-tall-home'); tap('Games|Applications'); time.sleep(2)
        relook('Cream'); shot('cream-tall'); tap('Settings'); shot('cream-tall-home'); tap('Games|Applications'); time.sleep(2)
        size(624, 986); shot('cream-cover', 3); tap('Look and music'); shot('cream-cover-look'); back(); tap('Settings'); shot('cream-cover-home'); tap('Settings'); shot('cream-cover-settings'); back(); tap('Games|Applications'); time.sleep(2)
        relook('Glass city'); shot('glass-cover'); tap('Settings'); shot('glass-cover-home')
    if PART == 'sizes':
        tap('Games|Applications'); time.sleep(2)
        for i in range(12): relook('Cream' if i % 2 == 0 else 'Glass city'); say('STRESS', i, sh(f'pidof {P}').strip())
        shot('stress-end')
