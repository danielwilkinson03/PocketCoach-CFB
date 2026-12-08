"""
Put real seating capacities and exact stadium locations into datapack/venues.json.

Usage: python3 tools/datapack/build_stadiums.py tools/datapack/raw/stadiums

fetch_stadiums.py saves, for every stadium in venues.json, its Wikipedia infobox (capacity and coordinates, CC BY-SA
4.0) and, at those coordinates, Open-Meteo's elevation, time zone and monthly climate (CC BY 4.0). This script reads
that snapshot and updates venues.json in place:
- "capacity" becomes the stadium's listed seating capacity (it used to be the biggest crowd ESPN reported for one
  season, which is far below capacity at schools with small crowds, such as UTEP's 51,500-seat Sun Bowl).
- "lat", "timezone", "elevationFt" and "climate" come from the stadium's own coordinates wherever the city geocoder
  had placed it in the wrong town (Dublin, Georgia for Dublin's Aviva Stadium; London, Ohio for Wembley).
Hand-kept values in venue_overrides.json ("capacity", "state") win over both.
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
PACK = os.path.join(ROOT, "engine", "src", "main", "resources", "datapack")


def infobox_field(box, name):
    m = re.search(r"\n\s*\|\s*" + name + r"\s*=\s*(.*?)(?=\n\s*\|\s*[\w ]+=|\n\}\})", box or "", re.S | re.I)
    return m.group(1).strip() if m else ""


def capacity(box):
    """The infobox's current capacity: the line marked "present" if the infobox lists its history, else the first
    seat count; years, refs and record crowds don't count."""
    raw = infobox_field(box, "capacity") or infobox_field(box, "seating_capacity")
    raw = re.sub(r"<ref[^>]*/>|<ref[^>]*>.*?</ref>|<!--.*?-->", "", raw, flags=re.S)
    raw = re.sub(r"(?i)\{\{\s*(?:br|bull)\s*\}\}", "\n", raw)
    raw = re.sub(r"(?i)\{\{\s*(?:formatnum:|nowrap\s*\||nobr\s*\||small\s*\||ubli\s*\||plainlist\s*\||unbulleted list\s*\|)", "", raw)
    raw = raw.replace("}}", "")
    lines = [x for x in re.split(r"<br\s*/?>|\n|\*", raw) if x.strip() and not re.search(r"(?i)record|attendance", x)]

    def seats(line):
        for m in re.finditer(r"(?<![\d.])(\d{1,3}(?:,\d{3})+|\d{4,6})(?![\d,])", line):
            n = int(m.group(1).replace(",", ""))
            if 1850 <= n <= 2040 and "," not in m.group(1):
                continue  # a year
            if 3000 <= n <= 160000:
                return n
        return 0
    for line in lines:
        if re.search(r"(?i)american football", line) and seats(line):
            return seats(line)  # Dublin's Aviva Stadium seats fewer for American football
    for line in lines:
        if re.search(r"(?i)present|current|since", line) and seats(line):
            return seats(line)
    return next((seats(x) for x in lines if seats(x)), 0)


def _dms(parts):
    """['33','45','N'] or ['33.7','N'] or ['33.7'] -> signed degrees."""
    nums, sign = [], 1
    for p in parts:
        p = p.strip()
        if p.upper() in ("S", "W"):
            sign = -1
            break
        if p.upper() in ("N", "E"):
            break
        try:
            nums.append(float(p))
        except ValueError:
            return None
    if not nums:
        return None
    deg = nums[0] + (nums[1] / 60 if len(nums) > 1 else 0) + (nums[2] / 3600 if len(nums) > 2 else 0)
    return sign * deg


def coords(text):
    """(lat, lon) from the first {{coord|...}} in the text, decimal or degrees-minutes-seconds."""
    m = re.search(r"\{\{\s*[Cc]oord\s*\|([^{}]*)\}\}", text or "")
    if not m:
        return None
    parts = [p for p in m.group(1).split("|") if "=" not in p and ":" not in p and p.strip()]
    for i, p in enumerate(parts):
        if p.strip().upper() in ("N", "S"):
            lat, lon = _dms(parts[:i + 1]), _dms(parts[i + 1:])
            break
    else:
        if len(parts) < 2:
            return None
        lat, lon = _dms(parts[:1]), _dms(parts[1:2])
    if lat is None or lon is None or not (-90 <= lat <= 90 and -180 <= lon <= 180):
        return None
    return round(lat, 3), round(lon, 3)


def build(folder):
    with open(os.path.join(folder, "stadiums.json")) as f:
        snap = json.load(f)
    with open(os.path.join(HERE, "venue_overrides.json")) as f:
        overrides = json.load(f).get("venues", {})
    path = os.path.join(PACK, "venues.json")
    with open(path) as f:
        pack = json.load(f)
    cap_n = moved = 0
    for v in pack["venues"]:
        s = snap.get(v["name"]) or {}
        cap = capacity(s.get("infobox"))
        if cap:
            v["capacity"] = cap
            cap_n += 1
        place = s.get("place") or {}
        if place.get("lat") is not None and abs(place["lat"] - (v.get("lat") or 0)) > 0.5:
            print(f"  {v['name']}: moved from lat {v.get('lat')} to {place['lat']} ({place.get('timezone')})")
            v["lat"] = place["lat"]
            v["timezone"] = place.get("timezone") or v["timezone"]
            v["elevationFt"] = place.get("elevationFt", v["elevationFt"])
            if place.get("climate"):
                v["climate"] = place["climate"]
            moved += 1
        o = overrides.get(v["name"], {})
        for k in ("capacity", "state", "city"):
            if k in o:
                v[k] = o[k]
    missing = [v["name"] for v in pack["venues"] if not capacity((snap.get(v["name"]) or {}).get("infobox"))
               and "capacity" not in overrides.get(v["name"], {})]
    with open(path, "w") as f:
        json.dump(pack, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print(f"{cap_n} capacities from Wikipedia, {moved} stadiums moved to their real place")
    print(f"no capacity found ({len(missing)}), kept the biggest crowd:", missing)


if __name__ == "__main__":
    build(sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "raw", "stadiums"))
