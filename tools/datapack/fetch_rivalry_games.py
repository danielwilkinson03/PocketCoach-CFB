"""
Fetch the real results of every curated rivalry's recent meetings from ESPN (free, no key).

Runs on GitHub's build servers with the history refresh (the cloud sandbox can't reach ESPN). For each
rivalry in rivalries_curated.json it reads the first school's ESPN schedule for every season in SEASONS
and keeps the games against the other school: date, season, home team (or neutral) and both scores.

Writes tools/datapack/raw/history/rivalry_games.json. build_history.py turns it into each rivalry's
"recent" list (the past-meetings recap shown in rivalry week).
"""
import json
import os
import sys
import time
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT = os.path.join(HERE, "raw", "history")
os.makedirs(OUT, exist_ok=True)
ESPN = "https://site.api.espn.com/apis/site/v2/sports/football/college-football"
# Twenty seasons before the game's first season (2026).
SEASONS = list(range(2006, 2026))
UA = {"User-Agent": "CFBHistorySnapshot/1.1 (one-off data snapshot; python-urllib)"}


def espn(url, tries=3):
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r:
                return json.loads(r.read())
        except Exception as e:  # noqa: BLE001
            print(f"  retry {i + 1} {url}: {e}", file=sys.stderr)
            time.sleep(2 * (i + 1))
    return None


def score(c):
    s = c.get("score")
    if isinstance(s, dict):
        s = s.get("value")
    return int(float(s or 0))


def main():
    cur = json.load(open(os.path.join(HERE, "rivalries_curated.json")))
    teams = json.load(open(os.path.join(ROOT, "engine", "src", "main", "resources", "datapack", "teams.json")))["teams"]
    by_id = {t["id"]: t for t in teams}
    schedules = {}  # team id -> list of events (all seasons), fetched once per school

    def events_for(tid):
        if tid in schedules:
            return schedules[tid]
        espn_id = by_id[tid].get("espnId")
        evs = []
        if espn_id:
            for season in SEASONS:
                for st in (2, 3):
                    d = espn(f"{ESPN}/teams/{espn_id}/schedule?season={season}&seasontype={st}")
                    for ev in (d or {}).get("events", []):
                        evs.append((season, ev))
                    time.sleep(0.05)
        schedules[tid] = evs
        return evs

    out = {}
    for r in cur["rivalries"]:
        a, b = r["teams"]
        if a not in by_id or b not in by_id:
            continue
        ea, eb = by_id[a].get("espnId"), by_id[b].get("espnId")
        if not ea or not eb:
            continue
        rows = {}
        for season, ev in events_for(a):
            try:
                comp = ev["competitions"][0]
                if ((comp.get("status") or {}).get("type") or {}).get("name") != "STATUS_FINAL":
                    continue
                cs = comp["competitors"]
                me = next(c for c in cs if c["id"] == ea)
                op = next((c for c in cs if c["id"] == eb), None)
                if op is None:
                    continue
                neutral = bool(comp.get("neutralSite"))
                home = "" if neutral else (a if me.get("homeAway") == "home" else b)
                rows[ev.get("date")] = {"date": ev.get("date"), "season": season, "home": home,
                                        "scoreA": score(me), "scoreB": score(op)}
            except Exception as e:  # noqa: BLE001
                print(f"  game skipped {a}-{b}: {e}", file=sys.stderr)
        out["|".join(r["teams"])] = sorted(rows.values(), key=lambda g: g["date"])
        print(f"{r['name']}: {len(rows)} meetings since {SEASONS[0]}")
    with open(os.path.join(OUT, "rivalry_games.json"), "w") as f:
        json.dump({"seasons": SEASONS, "games": out}, f, separators=(",", ":"))
    print(f"rivalry games: {sum(len(v) for v in out.values())} across {len(out)} rivalries")


if __name__ == "__main__":
    main()
