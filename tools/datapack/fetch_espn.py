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
                "venueId": venue.get("id"), "indoor": venue.get("indoor"), "grass": venue.get("grass"),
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

    # Home stadiums: roof (dome or open air), grass or turf, capacity, elevation. Feeds weather and crowd noise.
    venue_ids = {e.get("venueId") for evs in schedules.values() for e in evs if e.get("venueId")}
    venues = {}
    for vid in sorted(venue_ids):
        v = get(f"https://sports.core.api.espn.com/v2/sports/football/leagues/college-football/venues/{vid}")
        if v:
            addr = v.get("address") or {}
            venues[vid] = {"name": v.get("fullName"), "capacity": v.get("capacity"), "indoor": v.get("indoor"),
                           "grass": v.get("grass"), "city": addr.get("city"), "state": addr.get("state"),
                           "elevation": v.get("elevation")}
        time.sleep(0.05)
    print(f"{len(venues)} venues")
    save("venues.json", venues)
    save("rosters.json", rosters)
    print("done")


if __name__ == "__main__":
    main()
