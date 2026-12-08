"""
Fetch every stadium's real seating capacity and exact location (free, no key).

Runs on GitHub's build servers (the cloud sandbox can't reach Wikipedia). For every stadium in the data pack's
venues.json it finds the stadium's Wikipedia article and saves its infobox (capacity, coordinates; CC BY-SA 4.0).
At the article's coordinates it asks Open-Meteo (CC BY 4.0) for elevation, time zone and, where the stadium is far
from where the city geocoder put it, the monthly game-day climate.

Writes tools/datapack/raw/stadiums/stadiums.json. build_stadiums.py puts it into datapack/venues.json.
Put [stadiums-only] in a data-refresh commit message to run just this.
"""
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from fetch_history import api, infoboxes  # noqa: E402
from build_stadiums import coords, capacity  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT = os.path.join(HERE, "raw", "stadiums")
os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "CFBStadiumSnapshot/1.0 (one-off data snapshot, a few hundred requests; python-urllib)"}
CLIMATE_SEASONS = [2022, 2023, 2024]
STADIUM_BOX = ("infobox stadium", "infobox venue", "infobox sports venue", "infobox building")


def get(url, tries=3):
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r:
                return json.loads(r.read())
        except Exception as e:  # noqa: BLE001
            print(f"  retry {i + 1} {url[:120]}: {e}", file=sys.stderr)
            time.sleep(2 * (i + 1))
    return None


def article(title):
    d = api({"action": "query", "prop": "revisions", "titles": title, "rvprop": "content", "rvslots": "main",
             "redirects": "1"})
    try:
        p = d["query"]["pages"][0]
        if p.get("missing") or "revisions" not in p:
            return None
        text = p["revisions"][0]["slots"]["main"]["content"]
    except Exception:  # noqa: BLE001
        return None
    box = next((b for b in infoboxes(text) if b[2:40].strip().lower().startswith(STADIUM_BOX)), None)
    if box is None:
        return None
    where = coords(box) or coords(text)
    return {"title": p["title"], "infobox": box, "lat": where[0] if where else None, "lon": where[1] if where else None}


def find(v):
    """The stadium's article: by its name, else the first search hit with a stadium infobox in the right city."""
    page = article(v["name"])
    if page and capacity(page["infobox"]):
        return page
    city = (v.get("city") or "").lower()
    bare = re.sub(r"\s*\([^)]*\)\s*$", "", v["name"])  # ESPN's "Memorial Stadium (Lincoln, NE)"
    for q in (f'{bare} {v.get("city") or ""}', f'{bare} stadium', f'{v["name"]} {v.get("city") or ""}'):
        d = api({"action": "query", "list": "search", "srsearch": q, "srlimit": "5"})
        for hit in ((d or {}).get("query") or {}).get("search", []):
            cand = article(hit["title"])
            if cand and capacity(cand["infobox"]) and (not city or city in cand["infobox"].lower()):
                return cand
    return page


def place(lat, lon, want_climate):
    out = {"lat": lat, "lon": lon}
    f = get(f"https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}&timezone=auto&current=temperature_2m") or {}
    out["timezone"] = f.get("timezone")
    e = get(f"https://api.open-meteo.com/v1/elevation?latitude={lat}&longitude={lon}") or {}
    if e.get("elevation"):
        out["elevationFt"] = round(e["elevation"][0] * 3.281)
    if not want_climate:
        return out
    days = []
    for yr in CLIMATE_SEASONS:
        url = ("https://archive-api.open-meteo.com/v1/archive"
               f"?latitude={lat}&longitude={lon}&start_date={yr}-08-25&end_date={yr + 1}-01-15"
               "&daily=temperature_2m_max,temperature_2m_min,precipitation_sum,snowfall_sum,wind_speed_10m_max"
               "&temperature_unit=fahrenheit&wind_speed_unit=mph&precipitation_unit=inch&timezone=auto")
        d = (get(url) or {}).get("daily") or {}
        for i, day in enumerate(d.get("time", []) or []):
            try:
                days.append((int(day[5:7]), d["temperature_2m_max"][i], d["temperature_2m_min"][i],
                             d["precipitation_sum"][i], d["snowfall_sum"][i], d["wind_speed_10m_max"][i]))
            except (KeyError, IndexError, TypeError):
                pass
        time.sleep(0.15)
    months = {}
    for m in (8, 9, 10, 11, 12, 1):
        rows = [r for r in days if r[0] == m and None not in r]
        if not rows:
            continue
        n = len(rows)
        months[str(m)] = {
            "high": round(sum(r[1] for r in rows) / n), "low": round(sum(r[2] for r in rows) / n),
            "rain": round(sum(1 for r in rows if r[3] >= 0.08) / n, 2),
            "heavy": round(sum(1 for r in rows if r[3] >= 0.5) / n, 2),
            "snow": round(sum(1 for r in rows if r[4] >= 0.2) / n, 2),
            "wind": round(sum(r[5] for r in rows) / n),
        }
    out["climate"] = months
    return out


def main():
    with open(os.path.join(ROOT, "engine", "src", "main", "resources", "datapack", "venues.json")) as f:
        venues = json.load(f)["venues"]
    with open(os.path.join(HERE, "venue_overrides.json")) as f:
        overrides = json.load(f).get("venues", {})
    # STADIUMS="A,B" fetches only those and keeps the rest of an existing snapshot.
    only = {x.strip() for x in os.environ.get("STADIUMS", "").split(",") if x.strip()}
    path = os.path.join(OUT, "stadiums.json")
    out = {}
    if only and os.path.exists(path):
        with open(path) as f:
            out = json.load(f)
    for v in venues:
        if only and v["name"] not in only:
            continue
        page = find(v)
        if not page:
            print(f"  MISSING {v['name']} ({v.get('city')})")
            out[v["name"]] = {}
            continue
        rec = {"title": page["title"], "infobox": page["infobox"]}
        o = overrides.get(v["name"], {})
        if page["lat"] is None and "lat" in o and "lon" in o:
            page["lat"], page["lon"] = o["lat"], o["lon"]  # no coordinates in the article's wikitext (Wembley)
        if page["lat"] is not None:
            far = abs(page["lat"] - (v.get("lat") or 0)) > 0.5
            rec["place"] = place(page["lat"], page["lon"], want_climate=far)
        out[v["name"]] = rec
        print(f"  {v['name']} -> {page['title']}: capacity {capacity(page['infobox'])}, at {page['lat']},{page['lon']}")
    with open(path, "w") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print(f"{sum(1 for r in out.values() if r)} of {len(out)} stadiums found")


if __name__ == "__main__":
    main()
