"""
Fetch the 32 NFL teams (names, colors, conference and division) from ESPN's free public site API.

Runs on GitHub's build servers (the cloud sandbox can't reach ESPN), as part of the data-refresh
workflow. Writes raw responses to tools/datapack/raw/nfl/. build_nfl.py turns them into
engine/src/main/resources/datapack/nfl.json. No key, free.
"""
import json
import os
import sys
import time
import urllib.request

SEASON = int(os.environ.get("SEASON", "2026"))
OUT = os.path.join(os.path.dirname(__file__), "raw", "nfl")
SITE = "https://site.api.espn.com/apis/site/v2/sports/football/nfl"
UA = {"User-Agent": "Mozilla/5.0 (data snapshot for a personal game project)"}


def get(url, tries=3):
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=30) as r:
                return json.loads(r.read())
        except Exception as e:  # noqa: BLE001
            print(f"  retry {i + 1} {url}: {e}", file=sys.stderr)
            time.sleep(2 * (i + 1))
    return None


def save(name, obj):
    with open(os.path.join(OUT, name), "w") as f:
        json.dump(obj, f, separators=(",", ":"))


def main():
    os.makedirs(OUT, exist_ok=True)
    teams = get(f"{SITE}/teams")
    save("teams.json", teams)
    # Divisions: standings at level 3 are grouped conference -> division.
    save("standings.json", get(f"https://site.api.espn.com/apis/v2/sports/football/nfl/standings?level=3&season={SEASON}"))
    save("groups.json", get(f"{SITE}/groups"))
    details = {}
    for sport in (teams or {}).get("sports", []):
        for lg in sport.get("leagues", []):
            for t in lg.get("teams", []):
                tid = t["team"]["id"]
                details[tid] = get(f"{SITE}/teams/{tid}")
                time.sleep(0.2)
    save("team_details.json", details)
    print(f"NFL: {len(details)} teams fetched")


if __name__ == "__main__":
    main()
