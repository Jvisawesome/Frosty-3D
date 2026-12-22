"""Builds the card picture index for Frosty 3D's insert animation.

Reads the LaunchBox Games Database (https://gamesdb.launchbox-app.com/Metadata.zip, updated daily)
and keeps, for every Nintendo 3DS game that has one, its "Cart - Front" pictures by region.
The app matches a game by its title and downloads the picture from images.launchbox-app.com.

usage: python3 build_index.py Metadata.zip out.json
"""
import json
import re
import sys
import unicodedata
import zipfile
import xml.etree.ElementTree as ET

PLATFORM = "Nintendo 3DS"


def norm(name):
    """Lower case, no accents or punctuation, '&' as 'and', no leading 'the'."""
    s = unicodedata.normalize("NFKD", name)
    s = "".join(c for c in s if not unicodedata.combining(c)).lower()
    s = s.replace("&", " and ")
    s = re.sub(r"[^a-z0-9]+", " ", s).strip()
    if s.startswith("the "):
        s = s[4:]
    return s.replace(" ", "")


def main(src, out):
    games = {}        # database id -> names
    carts = {}        # database id -> {region: file}
    with zipfile.ZipFile(src) as z:
        name = next(n for n in z.namelist() if n.lower().endswith("metadata.xml"))
        with z.open(name) as f:
            for _, el in ET.iterparse(f):
                tag = el.tag
                if tag == "Game":
                    if (el.findtext("Platform") or "") == PLATFORM:
                        games[el.findtext("DatabaseID")] = {el.findtext("Name") or ""}
                    el.clear()
                elif tag == "GameAlternateName":
                    gid = el.findtext("DatabaseID")
                    if gid in games:
                        games[gid].add(el.findtext("AlternateName") or "")
                    el.clear()
                elif tag == "GameImage":
                    gid = el.findtext("DatabaseID")
                    if gid in games and (el.findtext("Type") or "") == "Cart - Front":
                        region = el.findtext("Region") or "World"
                        carts.setdefault(gid, {}).setdefault(region, el.findtext("FileName"))
                    el.clear()
    index = {}
    for gid, regions in carts.items():
        for n in games.get(gid, ()):
            key = norm(n)
            if key and key not in index:
                index[key] = regions
    with open(out, "w") as f:
        json.dump(index, f, separators=(",", ":"), sort_keys=True)
    print(f"{len(games)} 3DS games, {len(carts)} with card pictures, {len(index)} names")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
