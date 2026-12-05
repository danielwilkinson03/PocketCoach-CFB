"""
Fetch the real-world college football snapshot used to build the game's data pack.

Runs on GitHub's build servers (the cloud sandbox can't reach ESPN). Writes raw responses to
tools/datapack/raw/ and logos to tools/datapack/raw/logos/. The game never calls the internet:
build_datapack.py turns this snapshot into engine/src/main/resources/datapack/.

Uses ESPN's public site API (no key). Free.
"""
import json
import os
import sys
import time
import urllib.parse
import urllib.request

SEASON = int(os.environ.get("SEASON", "2026"))
OUT = os.path.join(os.path.dirname(__file__), "raw")
LOGOS = os.path.join(OUT, "logos")
os.makedirs(LOGOS, exist_ok=True)

SEASON_TYPE_POST = True
SITE = "https://site.api.espn.com/apis/site/v2/sports/football/college-football"
UA = {"User-Agent": "Mozilla/5.0 (data snapshot for a personal game project)"}


def get(url, binary=False, tries=3):
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=30) as r:
                data = r.read()
                return data if binary else json.loads(data)
        except Exception as e:  # noqa: BLE001
            print(f"  retry {i + 1} {url}: {e}", file=sys.stderr)
            time.sleep(2 * (i + 1))
    return None


def save(name, obj):
    with open(os.path.join(OUT, name), "w") as f:
        json.dump(obj, f, separators=(",", ":"))


def slim_schedule(sched):
    """Keep only what the data pack needs (full responses are ~200 MB, over GitHub's file limit)."""
    out = []
    for ev in (sched or {}).get("events", []):
        try:
            comp = ev["competitions"][0]
            venue = comp.get("venue", {}) or {}
            addr = venue.get("address", {}) or {}
            teams = []
            for c in comp.get("competitors", []):
                score = c.get("score")
                if isinstance(score, dict):
                    score = score.get("displayValue")
                teams.append({
                    "id": c.get("id"), "homeAway": c.get("homeAway"), "score": score,
                    "winner": c.get("winner"),
                    "rank": (c.get("curatedRank") or {}).get("current"),
                })
            out.append({
                "id": ev.get("id"), "date": ev.get("date"), "name": ev.get("name"),
                "week": (ev.get("week") or {}).get("number"),
                "seasonType": (ev.get("seasonType") or {}).get("type"),
                "neutral": comp.get("neutralSite"), "conf": comp.get("conferenceCompetition"),
                "venue": venue.get("fullName"), "city": addr.get("city"), "state": addr.get("state"),
                "attendance": comp.get("attendance"),
                "notes": [n.get("headline") for n in comp.get("notes", [])],
                "status": ((comp.get("status") or {}).get("type") or {}).get("name"),
                "teams": teams,
            })
        except Exception as e:  # noqa: BLE001
            print(f"  schedule event skipped: {e}", file=sys.stderr)
    return out


def slim_details(d):
    t = (d or {}).get("team", {})
    keep = ["id", "location", "name", "nickname", "abbreviation", "displayName", "color",
            "alternateColor", "rank", "standingSummary", "groups"]
    out = {k: t.get(k) for k in keep}
    out["record"] = [
        {"type": i.get("type"), "summary": i.get("summary"),
         "stats": {s.get("name"): s.get("value") for s in i.get("stats", [])}}
        for i in (t.get("record") or {}).get("items", [])
    ]
    v = (t.get("franchise") or {}).get("venue") or {}
    out["venue"] = {"name": v.get("fullName"), "capacity": v.get("capacity"), "grass": v.get("grass"),
                    "indoor": v.get("indoor"), "city": (v.get("address") or {}).get("city"),
                    "state": (v.get("address") or {}).get("state")}
    return out


def slim_roster(r):
    out = []
    for grp in (r or {}).get("athletes", []):
        items = grp.get("items", []) if isinstance(grp, dict) and "items" in grp else [grp]
        for a in items:
            try:
                out.append({
                    "first": a.get("firstName"), "last": a.get("lastName"),
                    "pos": (a.get("position") or {}).get("abbreviation"),
                    "jersey": a.get("jersey"), "year": (a.get("experience") or {}).get("abbreviation"),
                    "ht": a.get("height"), "wt": a.get("weight"),
                    "city": (a.get("birthPlace") or {}).get("city"), "state": (a.get("birthPlace") or {}).get("state"),
                })
            except Exception as e:  # noqa: BLE001
                print(f"  roster entry skipped: {e}", file=sys.stderr)
    return out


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

    for name, rec in venues.items():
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
        if key not in places:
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
        if places[key]:
            rec.update(places[key])
    print(f"{sum(1 for p in places.values() if p)} of {len(places)} cities geocoded")
    save("venues.json", venues)

    # Typical weather by month at each place (Aug..Jan), from recent seasons.
    climate = {}
    for key, pl in places.items():
        if not pl:
            continue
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
            time.sleep(0.5)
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
    print(f"climate for {len(climate)} places")
    save("climate.json", climate)


def main():
    fpi = get(f"https://site.web.api.espn.com/apis/fitt/v3/sports/football/college-football/powerindex?region=us&lang=en&season={SEASON}&limit=200")
    save("fpi.json", fpi)
    standings = get(f"https://site.api.espn.com/apis/v2/sports/football/college-football/standings?group=80&season={SEASON}")
    save("standings.json", standings)
    save("standings_sunbelt.json", get(f"https://site.api.espn.com/apis/v2/sports/football/college-football/standings?group=37&season={SEASON}"))
    save("rankings.json", get(f"{SITE}/rankings"))
    save("scoreboard_post.json", get(f"{SITE}/scoreboard?seasontype=3&groups=80&limit=200&dates={SEASON}"))
    save("scoreboard_ccg.json", get(f"{SITE}/scoreboard?seasontype=2&week=15&groups=80&limit=200&dates={SEASON}"))
    save("calendar.json", get(f"{SITE}/scoreboard?groups=80&limit=1&dates={SEASON}"))

    # The FBS team list: everyone in the Football Power Index plus the standings.
    teams = {}
    for t in (fpi or {}).get("teams", []):
        tm = t["team"]
        teams[tm["id"]] = tm
    for c in (standings or {}).get("children", []):
        for e in (c.get("standings") or {}).get("entries", []):
            teams.setdefault(e["team"]["id"], e["team"])
    print(f"{len(teams)} FBS teams")
    save("teams.json", teams)

    details, schedules, rosters = {}, {}, {}
    for tid in teams:
        details[tid] = slim_details(get(f"{SITE}/teams/{tid}"))
        sched = slim_schedule(get(f"{SITE}/teams/{tid}/schedule?season={SEASON}"))
        post = slim_schedule(get(f"{SITE}/teams/{tid}/schedule?season={SEASON}&seasontype=3"))
        seen = {e["id"] for e in sched}
        schedules[tid] = sched + [e for e in post if e["id"] not in seen]
        rosters[tid] = slim_roster(get(f"{SITE}/teams/{tid}/roster?season={SEASON}"))
        for kind, folder in (("default", "500"), ("dark", "500-dark")):
            path = os.path.join(LOGOS, f"{tid}_{kind}.png")
            if os.path.exists(path):
                continue
            data = get(f"https://a.espncdn.com/combiner/i?img=/i/teamlogos/ncaa/{folder}/{tid}.png&w=256&h=256", binary=True)
            if not data:
                data = get(f"https://a.espncdn.com/i/teamlogos/ncaa/{folder}/{tid}.png", binary=True)
            if data:
                with open(path, "wb") as f:
                    f.write(data)
        time.sleep(0.1)
    save("team_details.json", details)
    save("schedules.json", schedules)

    fetch_venues_and_climate(schedules)
    save("rosters.json", rosters)
    print("done")


if __name__ == "__main__":
    main()
