"""
Fetch ESPN data for the famous games listed in historic_games.json (Historic Moments).

Runs on GitHub's build servers like fetch_espn.py (the cloud sandbox can't reach ESPN). For each game it finds
the ESPN event from the first team's schedule that season, then saves the game summary (box score, drives and
play-by-play) and both teams' rosters for that season to tools/datapack/raw/historic/<id>.json.
build_historic.py turns these into engine/src/main/resources/datapack/historic.json. Free, no key.
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
from fetch_espn import SITE, get, slim_roster  # noqa: E402

HERE = os.path.dirname(__file__)
OUT = os.path.join(HERE, "raw", "historic")
os.makedirs(OUT, exist_ok=True)
PACK = os.path.join(HERE, "..", "..", "engine", "src", "main", "resources", "datapack", "teams.json")


def espn_ids():
    t = json.load(open(PACK))
    teams = t["teams"] if isinstance(t, dict) else t
    return {x["id"]: x.get("espnId") for x in teams}


def find_event(espn_a, espn_b, season, seasontype):
    for st in (seasontype, 2 if seasontype == 3 else 3):
        sched = get(f"{SITE}/teams/{espn_a}/schedule?season={season}&seasontype={st}") or {}
        for e in sched.get("events", []):
            comps = (e.get("competitions") or [{}])[0].get("competitors", [])
            ids = {str(c.get("id") or (c.get("team") or {}).get("id")) for c in comps}
            if str(espn_b) in ids:
                return e["id"]
    return None


def slim_play(p):
    return {
        "text": p.get("text"), "type": (p.get("type") or {}).get("text"),
        "period": (p.get("period") or {}).get("number"), "clock": (p.get("clock") or {}).get("displayValue"),
        "home": p.get("homeScore"), "away": p.get("awayScore"), "scoring": p.get("scoringPlay"),
        "start": {k: (p.get("start") or {}).get(k) for k in ("down", "distance", "yardLine", "yardsToEndzone")}
        | {"team": ((p.get("start") or {}).get("team") or {}).get("id")},
        "yards": p.get("statYardage"),
    }


def main():
    games = json.load(open(os.path.join(HERE, "historic_games.json")))["games"]
    ids = espn_ids()
    for g in games:
        a, b = (ids.get(t) for t in g["teams"])
        print(f"{g['id']}: {g['teams']} espn {a} vs {b}")
        if not a or not b:
            print("  missing espn id", file=sys.stderr)
            continue
        ev = find_event(a, b, g["season"], g["seasontype"])
        if not ev:
            print("  event not found", file=sys.stderr)
            continue
        s = get(f"{SITE}/summary?event={ev}") or {}
        drives = []
        for d in (s.get("drives") or {}).get("previous", []):
            drives.append({
                "team": (d.get("team") or {}).get("id"), "description": d.get("description"), "result": d.get("displayResult"),
                "start": {"period": ((d.get("start") or {}).get("period") or {}).get("number"),
                          "clock": ((d.get("start") or {}).get("clock") or {}).get("displayValue"),
                          "yardLine": (d.get("start") or {}).get("yardLine"), "text": (d.get("start") or {}).get("text")},
                "plays": [slim_play(p) for p in d.get("plays", [])],
            })
        comp = ((s.get("header") or {}).get("competitions") or [{}])[0]
        out = {
            "id": g["id"], "event": ev,
            "date": comp.get("date"), "neutral": comp.get("neutralSite"),
            "competitors": [{"id": c.get("id"), "homeAway": c.get("homeAway"), "score": c.get("score"),
                             "team": (c.get("team") or {}).get("displayName")} for c in comp.get("competitors", [])],
            "venue": ((s.get("gameInfo") or {}).get("venue") or {}).get("fullName"),
            "attendance": (s.get("gameInfo") or {}).get("attendance"),
            "boxscore": (s.get("boxscore") or {}).get("players", []),
            "drives": drives,
            "rosters": {str(t): slim_roster(get(f"{SITE}/teams/{t}/roster?season={g['season']}")) for t in (a, b)},
        }
        print(f"  event {ev}: {len(drives)} drives, {sum(len(d['plays']) for d in drives)} plays, "
              f"box teams {len(out['boxscore'])}, rosters {[len(v) for v in out['rosters'].values()]}")
        with open(os.path.join(OUT, f"{g['id']}.json"), "w") as f:
            json.dump(out, f, indent=1)
    print("done")


if __name__ == "__main__":
    main()
