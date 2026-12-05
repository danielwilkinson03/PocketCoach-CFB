"""
Fetch real stadium facts and local climate for game-day weather and crowd noise.

Runs on GitHub's build servers after fetch_espn.py (the cloud sandbox can't reach these hosts).
Reads tools/datapack/raw/schedules.json and writes raw/venues.json and raw/climate.json.
Sources (all free): ESPN's public scoreboards and game summaries (roofs, turf), Open-Meteo's
geocoder (location, elevation, time zone) and historical weather archive (CC BY 4.0).
Saves as it goes and stops cleanly at a time limit, so a slow host never loses the whole run.
"""
import json
import os
import sys
import time
import urllib.parse
import urllib.request

SEASON = int(os.environ.get("SEASON", "2026"))
OUT = os.path.join(os.path.dirname(__file__), "raw")
SITE = "https://site.api.espn.com/apis/site/v2/sports/football/college-football"
UA = {"User-Agent": "Mozilla/5.0 (data snapshot for a personal game project)"}
DEADLINE = time.time() + float(os.environ.get("VENUE_MINUTES", "40")) * 60


def get(url, tries=2):
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=15) as r:
                return json.loads(r.read())
        except Exception as e:  # noqa: BLE001
            print(f"  retry {i + 1} {url[:120]}: {e}", file=sys.stderr)
            time.sleep(1 + i)
    return None


def save(name, obj):
    with open(os.path.join(OUT, name), "w") as f:
        json.dump(obj, f, separators=(",", ":"))


def load(name):
    p = os.path.join(OUT, name)
    if not os.path.exists(p):
        return None
    with open(p) as f:
        return json.load(f)


def out_of_time():
    return time.time() > DEADLINE


STATES = {
    "AL": "Alabama", "AK": "Alaska", "AZ": "Arizona", "AR": "Arkansas", "CA": "California", "CO": "Colorado",
    "CT": "Connecticut", "DE": "Delaware", "DC": "District of Columbia", "FL": "Florida", "GA": "Georgia",
    "HI": "Hawaii", "ID": "Idaho", "IL": "Illinois", "IN": "Indiana", "IA": "Iowa", "KS": "Kansas",
    "KY": "Kentucky", "LA": "Louisiana", "ME": "Maine", "MD": "Maryland", "MA": "Massachusetts",
    "MI": "Michigan", "MN": "Minnesota", "MS": "Mississippi", "MO": "Missouri", "MT": "Montana",
    "NE": "Nebraska", "NV": "Nevada", "NH": "New Hampshire", "NJ": "New Jersey", "NM": "New Mexico",
    "NY": "New York", "NC": "North Carolina", "ND": "North Dakota", "OH": "Ohio", "OK": "Oklahoma",
    "OR": "Oregon", "PA": "Pennsylvania", "RI": "Rhode Island", "SC": "South Carolina", "SD": "South Dakota",
    "TN": "Tennessee", "TX": "Texas", "UT": "Utah", "VT": "Vermont", "VA": "Virginia", "WA": "Washington",
    "WV": "West Virginia", "WI": "Wisconsin", "WY": "Wyoming",
}
CLIMATE_SEASONS = [2022, 2023, 2024]


def fetch_venues_and_climate(schedules):
    """
    Stadium facts and local climate for weather on game day:
    - roof (dome or open air) and venue id from ESPN's weekly scoreboards,
    - grass or artificial turf from one game summary per stadium,
    - latitude, elevation and time zone from Open-Meteo's free geocoder,
    - typical game-day weather by month (highs, lows, rain, snow, wind) from Open-Meteo's free
      historical archive (CC BY 4.0), averaged over a few recent seasons.
    """
    venues = {}  # venue name -> facts

    def note(comp):
        v = comp.get("venue") or {}
        name = v.get("fullName")
        if not name:
            return None
        addr = v.get("address") or {}
        rec = venues.setdefault(name, {"name": name, "city": addr.get("city"), "state": addr.get("state")})
        if v.get("id"):
            rec["venueId"] = v.get("id")
        if v.get("indoor") is not None:
            rec["indoor"] = bool(v.get("indoor"))
        if v.get("grass") is not None:
            rec["grass"] = bool(v.get("grass"))
        return rec

    sample_event = {}
    for st, weeks in ((2, range(1, 17)), (3, range(1, 2))):
        for wk in weeks:
            board = get(f"{SITE}/scoreboard?groups=80&limit=400&dates={SEASON}&seasontype={st}&week={wk}") or {}
            for ev in board.get("events", []):
                for comp in ev.get("competitions", [])[:1]:
                    rec = note(comp)
                    if rec is not None:
                        sample_event.setdefault(rec["name"], ev.get("id"))
            time.sleep(0.1)
    post = get(f"{SITE}/scoreboard?seasontype=3&groups=80&limit=200&dates={SEASON}") or {}
    for ev in post.get("events", []):
        for comp in ev.get("competitions", [])[:1]:
            rec = note(comp)
            if rec is not None:
                sample_event.setdefault(rec["name"], ev.get("id"))
    # Venues seen in team schedules but not on a scoreboard (keeps every home stadium).
    for evs in schedules.values():
        for e in evs:
            if e.get("venue"):
                rec = venues.setdefault(e["venue"], {"name": e["venue"], "city": e.get("city"), "state": e.get("state")})
                sample_event.setdefault(e["venue"], e.get("id"))
    print(f"{len(venues)} venues from scoreboards and schedules")

    save("venues.json", venues)
    for name, rec in venues.items():
        if out_of_time():
            break
        if "grass" in rec or not sample_event.get(name):
            continue
        summ = get(f"{SITE}/summary?event={sample_event[name]}") or {}
        gv = ((summ.get("gameInfo") or {}).get("venue")) or {}
        if gv.get("grass") is not None:
            rec["grass"] = bool(gv.get("grass"))
        time.sleep(0.05)

    # Geocode each city once.
    places = {}
    for rec in venues.values():
        city, st = rec.get("city"), rec.get("state")
        if not city:
            continue
        key = f"{city}|{st or ''}"
        if key not in places and not out_of_time():
            q = urllib.parse.quote(city)
            res = get(f"https://geocoding-api.open-meteo.com/v1/search?name={q}&count=10&language=en&format=json") or {}
            want = STATES.get(st or "", st or "")
            hits = [r for r in res.get("results", []) or [] if r.get("country_code") == "US"]
            best = next((r for r in hits if r.get("admin1") == want), None) or (hits[0] if hits and not want else None)
            places[key] = None if best is None else {
                "lat": round(best["latitude"], 3), "lon": round(best["longitude"], 3),
                "elevationFt": round((best.get("elevation") or 0) * 3.281), "timezone": best.get("timezone"),
            }
            time.sleep(0.2)
        if places.get(key):
            rec.update(places[key])
    print(f"{sum(1 for p in places.values() if p)} of {len(places)} cities geocoded")
    save("venues.json", venues)

    # Typical weather by month at each place (Aug..Jan), from recent seasons.
    climate = load("climate.json") or {}
    for key, pl in places.items():
        if not pl or key in climate:
            continue
        if out_of_time():
            print("time limit reached: climate is partial")
            break
        days = []
        for yr in CLIMATE_SEASONS:
            url = ("https://archive-api.open-meteo.com/v1/archive"
                   f"?latitude={pl['lat']}&longitude={pl['lon']}&start_date={yr}-08-25&end_date={yr + 1}-01-15"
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
        climate[key] = months
        save("climate.json", climate)
    print(f"climate for {len(climate)} places")
    save("climate.json", climate)


def main():
    schedules = load("schedules.json") or {}
    print(f"{len(schedules)} team schedules")
    fetch_venues_and_climate(schedules)
    print("done")


if __name__ == "__main__":
    main()
