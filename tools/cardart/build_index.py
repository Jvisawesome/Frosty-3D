"""Builds the card picture index for Frosty 3D: for every Nintendo 3DS game, by product code and by
title, where a picture of its card is to be had, best first, and which box art to fall back on.

Sources, none of which needs an account:
  L  LaunchBox Games Database, "Cart - Front"   https://gamesdb.launchbox-app.com/Metadata.zip
  A  EmuVR label pack on the Internet Archive   https://archive.org/details/emuvr-ugc
  G  GameTDB card pictures (asked by the app)   https://www.gametdb.com/3dstdb.zip (for the titles)
  B  libretro thumbnails, box fronts            https://github.com/libretro-thumbnails
  F  LaunchBox, "Box - Front"
Names and product codes also come from the No-Intro list in libretro-database.

Only addresses go into the index; the app downloads the pictures of the games it has.

usage: python3 build_index.py Metadata.zip out.json [work folder]
"""
import collections
import json
import os
import re
import subprocess
import sys
import unicodedata
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

PLATFORM = "Nintendo 3DS"
HERE = os.path.dirname(os.path.abspath(__file__))
NO_INTRO = ("https://raw.githubusercontent.com/libretro/libretro-database/master/metadat/no-intro/"
            "Nintendo%20-%20Nintendo%203DS.dat")
GAMETDB = "https://www.gametdb.com/3dstdb.zip"
LIBRETRO = "https://github.com/libretro-thumbnails/Nintendo_-_Nintendo_3DS"

# The code's last letter is the region; which LaunchBox regions suit it, best first
EUROPE = ["Europe", "United Kingdom", "Australia", "Germany", "France", "Spain", "Italy",
          "The Netherlands", "World"]
REGIONS = {
    "E": ["North America", "United States", "Canada", "World"],
    "A": ["World", "North America", "United States", "Europe"],
    "J": ["Japan", "World", "Asia"],
    "K": ["Korea", "World"],
}
# and whose picture to borrow when the game's own region has none
SISTERS = {"E": "PXYDFSIJKWC", "J": "EPKWCXYDFSI", "K": "JEPWCXYDFSI"}
EUROPEAN_SISTERS = "PXYZDFSIHEJKWC"
MOST_CARDS = 6
MOST_BOXES = 3


def norm(name):
    """Lower case, no accents or punctuation, '&' as 'and', no leading 'the'. As CardArt.titleKey."""
    s = unicodedata.normalize("NFKD", name)
    s = "".join(c for c in s if not unicodedata.combining(c)).lower()
    s = s.replace("&", " and ")
    s = re.sub(r"[^a-z0-9]+", " ", s).strip()
    if s.startswith("the "):
        s = s[4:]
    return s.replace(" ", "")


def key(name):
    """What two names are compared by. Names in other scripts keep their letters: without them, all
    that is left of a Japanese title is perhaps a digit, which is then every other title's too."""
    folded = unicodedata.normalize("NFKC", name)
    if any(c.isalpha() and ord(c) > 0x2FF for c in folded):
        return "".join(c for c in folded.lower() if c.isalnum())
    return norm(name)


def plain(name):
    """'Legend of X, The - Y (USA) (En,Fr)' -> 'The Legend of X - Y'"""
    s = re.sub(r"\s*\([^)]*\)", "", name).strip()
    m = re.match(r"(.*?), (The|A|An|Le|La|Les|Der|Die|Das|El)\b(.*)$", s)
    return f"{m.group(2)} {m.group(1)}{m.group(3)}" if m else s


def download(url, path):
    if not os.path.exists(path):
        request = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 Frosty3D"})
        with urllib.request.urlopen(request, timeout=120) as r:
            data = r.read()
        with open(path, "wb") as f:
            f.write(data)
    return path


def launchbox(path):
    """Database id -> names, and id -> kind -> region -> file"""
    names, images = {}, {}
    kinds = {"Cart - Front": 0, "Fanart - Cart - Front": 1, "Box - Front": 2}
    with zipfile.ZipFile(path) as z:
        name = next(n for n in z.namelist() if n.lower().endswith("metadata.xml"))
        with z.open(name) as f:
            for _, el in ET.iterparse(f):
                gid = el.findtext("DatabaseID") if el.tag.startswith("Game") else None
                if el.tag == "Game":
                    if (el.findtext("Platform") or "") == PLATFORM:
                        names[gid] = [el.findtext("Name") or ""]
                    el.clear()
                elif el.tag == "GameAlternateName":
                    if gid in names:
                        names[gid].append(el.findtext("AlternateName") or "")
                    el.clear()
                elif el.tag == "GameImage":
                    kind = kinds.get(el.findtext("Type") or "")
                    if gid in names and kind is not None:
                        region = el.findtext("Region") or "World"
                        images.setdefault(gid, {}).setdefault(kind, {}) \
                            .setdefault(region, el.findtext("FileName"))
                    el.clear()
    return names, images


def no_intro(path):
    """(product code's last four, full name) of every game that has a code"""
    with open(path, encoding="utf-8") as f:
        text = f.read()
    for block in text.split("\ngame (")[1:]:
        name = re.search(r'name "([^"]+)"', block)
        serial = re.search(r'serial "[A-Z]{3}-\w-(\w{4})', block)
        if name and serial:
            yield serial.group(1), name.group(1)


def gametdb(path):
    """Code -> titles in all languages"""
    titles = collections.defaultdict(list)
    with zipfile.ZipFile(path) as z, z.open(z.namelist()[0]) as f:
        for _, el in ET.iterparse(f):
            if el.tag == "game":
                for locale in el.findall("locale"):
                    title = locale.findtext("title")
                    if title:
                        titles[el.findtext("id") or ""].append(title)
                el.clear()
    return titles


def libretro_boxes(work):
    """The names of the box pictures, without downloading any"""
    folder = os.path.join(work, "libretro")
    if not os.path.isdir(folder):
        subprocess.run(["git", "clone", "-q", "--depth", "1", "--filter=blob:none", "--no-checkout",
                        LIBRETRO, folder], check=True)
    out = subprocess.run(["git", "ls-tree", "-r", "-z", "--name-only", "HEAD"], cwd=folder,
                         check=True, capture_output=True).stdout.decode("utf-8")
    start = "Named_Boxarts/"
    return {n[len(start):-4] for n in out.split("\0") if n.startswith(start) and n.endswith(".png")}


def label_region(name):
    m = re.search(r"\((USA|EUR|JPN)\)", name)
    return {"USA": "E", "EUR": "P", "JPN": "J"}.get(m.group(1), "E") if m else "E"


def main(src, out, work="."):
    lb_names, lb_images = launchbox(src)
    listed = list(no_intro(download(NO_INTRO, os.path.join(work, "no-intro.dat"))))
    tdb = gametdb(download(GAMETDB, os.path.join(work, "3dstdb.zip")))
    boxes = libretro_boxes(work)
    with open(os.path.join(HERE, "labels.txt"), encoding="utf-8") as f:
        labels = [line.rstrip("\n") for line in f if line.strip()]

    # a game's own name counts before the other names it goes by
    lb_first, lb_other = collections.defaultdict(list), collections.defaultdict(list)
    for gid, names in lb_names.items():
        lb_first[key(names[0])].append(gid)
        for n in names[1:]:
            lb_other[key(n)].append(gid)
    packs = collections.defaultdict(list)
    for file in labels:
        name = file.rsplit(".", 1)[0]
        packs[key(plain(name))].append((label_region(name), file))
        inner = re.search(r"\(([^)]{6,})\)", name)   # 'Japanese title (English title) (JPN)'
        if inner:
            packs[key(inner.group(1))].append((label_region(name), file))

    full = collections.defaultdict(list)
    for code, name in listed:
        full[code].append(name)
    codes = {c for c in set(full) | set(tdb) if re.fullmatch(r"[A-Z0-9]{4}", c)}
    family = collections.defaultdict(list)
    for code in sorted(codes):
        family[code[:3]].append(code)

    def keys(code):
        """The game's names, most certain first"""
        found = [key(plain(n)) for n in full.get(code, ())] + [key(t) for t in tdb.get(code, ())]
        return [k for k in dict.fromkeys(found) if len(k) > 2]

    def games(code):
        """The LaunchBox entries that go by one of its names: up to the first with a card picture"""
        found = []
        for table in (lb_first, lb_other):
            for k in keys(code):
                for gid in table.get(k, ()):
                    if gid not in found:
                        found.append(gid)
                if any(images_of(g, 0) or images_of(g, 1) for g in found):
                    return found
        return found

    def images_of(gid, kind):
        return lb_images.get(gid, {}).get(kind, {})

    def by_region(files, letter):
        order = REGIONS.get(letter, EUROPE)
        return sorted(files.items(), key=lambda x: order.index(x[0]) if x[0] in order else 99)

    def suits(region, letter):
        return region in REGIONS.get(letter, EUROPE)

    index = {}
    for code in sorted(codes):
        letter = code[3]
        order = SISTERS.get(letter, EUROPEAN_SISTERS)
        kin = [code] + sorted((c for c in family[code[:3]] if c != code),
                              key=lambda c: order.find(c[3]) % 99)
        own, other, box = [], [], []
        for c in kin:
            for gid in games(c):
                for kind in (0, 1):
                    for region, file in by_region(images_of(gid, kind), letter):
                        (own if suits(region, letter) else other).append("L" + file)
                box += ["F" + f for _, f in by_region(images_of(gid, 2), letter)[:1]]
            for k in keys(c):
                for region, file in packs.get(k, ()):
                    (own if region == letter else other).append("A" + file)
            box += ["B" + n for n in full.get(c, ()) if n in boxes][:1]
        cards = list(dict.fromkeys(own + other))[:MOST_CARDS]
        # libretro's boxes are kept by No-Intro name, so surely of this very game: they go first
        box = sorted(dict.fromkeys(box), key=lambda b: b[0] != "B")[:MOST_BOXES]
        if cards or box:
            index[code] = cards + box

    # for what has no code, or one nobody has listed
    titles = {}
    for table in (lb_first, lb_other):
        for k, gids in table.items():
            if len(k) < 3 or k in titles:
                continue
            found = []
            for gid in gids:
                for kind in (0, 1):
                    found += ["L" + f for _, f in by_region(images_of(gid, kind), "E")]
            found += ["A" + f for _, f in packs.get(k, ())]
            for gid in gids:
                found += ["F" + f for _, f in by_region(images_of(gid, 2), "E")[:1]]
            if found:
                titles[k] = list(dict.fromkeys(found))[:MOST_CARDS + 1]
    for k, files in packs.items():
        titles.setdefault(k, ["A" + f for _, f in files])
    # a listed game's title leads to the same pictures as its code
    for code, names in full.items():
        for k in {key(plain(n)) for n in names}:
            if len(k) > 2 and code in index:
                both = list(dict.fromkeys(titles.get(k, []) + index[code]))
                cards = [p for p in both if p[0] in "LA"][:MOST_CARDS]
                titles[k] = cards + [p for p in both if p[0] in "BF"][:MOST_BOXES]

    with open(out, "w", encoding="utf-8") as f:
        json.dump({"codes": index, "titles": titles}, f, separators=(",", ":"), sort_keys=True,
                  ensure_ascii=False)
    retail = {c for c, _ in listed}
    card = {c for c in retail if any(p[0] in "LA" for p in index.get(c, ()))}
    print(f"{len(retail)} listed codes: {len(card)} with a card picture, "
          f"{len(retail & set(index)) - len(card)} with box art only, "
          f"{len(retail - set(index))} with nothing; {len(titles)} titles")
    # the index in use stays if a source came back empty
    if len(card) < 1300:
        os.remove(out)
        raise SystemExit("too few card pictures; a source must have changed")


if __name__ == "__main__":
    main(*sys.argv[1:4])
