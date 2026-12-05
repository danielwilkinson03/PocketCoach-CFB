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


def main():
    teams = get(f"{SITE}/teams?groups=80&limit=400")
    save("teams.json", teams)
    try:
        team_list = [t["team"] for t in teams["sports"][0]["leagues"][0]["teams"]]
    except Exception as e:  # noqa: BLE001
        print(f"teams parse failed: {e}; got {str(teams)[:500]}")
        team_list = []
    print(f"{len(team_list)} FBS teams")

    save("standings.json", get(f"https://site.api.espn.com/apis/v2/sports/football/college-football/standings?group=80&season={SEASON}"))
    save("rankings.json", get(f"{SITE}/rankings"))
    save("groups.json", get(f"{SITE}/groups?groups=80"))
    save("fpi.json", get(f"https://site.web.api.espn.com/apis/fitt/v3/sports/football/college-football/powerindex?region=us&lang=en&season={SEASON}&limit=200"))
    save("scoreboard_post.json", get(f"{SITE}/scoreboard?seasontype=3&groups=80&limit=200&dates={SEASON}"))
    save("calendar.json", get(f"{SITE}/scoreboard?groups=80&limit=1&dates={SEASON}"))

    details = {}
    schedules = {}
    for t in team_list:
        tid = t["id"]
        details[tid] = slim_details(get(f"{SITE}/teams/{tid}"))
        schedules[tid] = slim_schedule(get(f"{SITE}/teams/{tid}/schedule?season={SEASON}"))
        if SEASON_TYPE_POST:
            post = slim_schedule(get(f"{SITE}/teams/{tid}/schedule?season={SEASON}&seasontype=3"))
            schedules[tid] += [e for e in post if e["id"] not in {x["id"] for x in schedules[tid]}]
        for logo in t.get("logos", []):
            rel = logo.get("rel", [])
            kind = "dark" if "dark" in rel else "default"
            path = os.path.join(LOGOS, f"{tid}_{kind}.png")
            if not os.path.exists(path):
                data = get(logo["href"], binary=True)
                if data:
                    with open(path, "wb") as f:
                        f.write(data)
        time.sleep(0.15)
    save("team_details.json", details)
    save("schedules.json", schedules)
    print("done")


if __name__ == "__main__":
    main()
