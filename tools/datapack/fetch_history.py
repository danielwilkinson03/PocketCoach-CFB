"""
Fetch real program history and rivalry series records from Wikipedia (free, no key).

Runs on GitHub's build servers (the cloud sandbox can't reach Wikipedia). For every rivalry in
rivalries_curated.json and every FBS school in the data pack, it saves the lead section of the
Wikipedia article as it stood on BASELINE_DATE (after the 2025 bowls, before the 2026 season),
so the game starts from records through the 2025 season and plays 2026 itself.

Writes tools/datapack/raw/history/rivalries.json and programs.json (raw wikitext). build_history.py
turns them into the data pack.
"""
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import re
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT = os.path.join(HERE, "raw", "history")
os.makedirs(OUT, exist_ok=True)
BASELINE = os.environ.get("BASELINE_DATE", "2026-08-20T00:00:00Z")
API = "https://en.wikipedia.org/w/api.php"
ESPN = "https://site.api.espn.com/apis/site/v2/sports/football/college-football"
STREAK_SEASONS = [2023, 2024, 2025]
UA = {"User-Agent": "CFBHistorySnapshot/1.1 (one-off data snapshot, a few hundred requests; python-urllib)"}
# Wikipedia asks bots to go slowly; 429 means wait.
PAUSE = 1.2

PAGE_TITLES = {
    "appalachian-state": "Appalachian State Mountaineers football", "fiu": "FIU Panthers football",
    "umass": "UMass Minutemen football", "hawaii": "Hawaii Rainbow Warriors football",
    "san-jose-state": "San Jose State Spartans football", "miami-oh": "Miami RedHawks football",
    "ul-monroe": "Louisiana–Monroe Warhawks football", "louisiana": "Louisiana Ragin' Cajuns football",
}


def api(params, tries=4):
    params = dict(params, format="json", formatversion="2")
    url = API + "?" + urllib.parse.urlencode(params)
    for i in range(tries + 2):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r:
                time.sleep(PAUSE)
                return json.loads(r.read())
        except urllib.error.HTTPError as e:
            wait = int(e.headers.get("Retry-After") or 0) or 20 * (i + 1)
            print(f"  retry {i + 1} {params.get('titles') or params.get('srsearch')}: {e}; waiting {wait}s", file=sys.stderr)
            time.sleep(min(wait, 120))
        except Exception as e:  # noqa: BLE001
            print(f"  retry {i + 1} {params.get('titles') or params.get('srsearch')}: {e}", file=sys.stderr)
            time.sleep(5 * (i + 1))
    return None


def espn(url, tries=3):
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r:
                return json.loads(r.read())
        except Exception as e:  # noqa: BLE001
            print(f"  retry {i + 1} {url}: {e}", file=sys.stderr)
            time.sleep(2 * (i + 1))
    return None


def infoboxes(text):
    """Every {{Infobox ...}} template in the article, matched brace for brace."""
    out = []
    for m in re.finditer(r"\{\{\s*[Ii]nfobox", text):
        depth, i = 0, m.start()
        while i < len(text) - 1:
            two = text[i:i + 2]
            if two == "{{":
                depth += 1; i += 2; continue
            if two == "}}":
                depth -= 1; i += 2
                if depth == 0:
                    out.append(text[m.start():i]); break
                continue
            i += 1
    return out


def page_at_baseline(title):
    d = api({"action": "query", "prop": "revisions", "titles": title, "rvprop": "content|timestamp|ids",
             "rvslots": "main", "rvlimit": "1", "rvstart": BASELINE, "rvdir": "older", "redirects": "1"})
    try:
        p = d["query"]["pages"][0]
        if p.get("missing") or "revisions" not in p:
            return None
        rev = p["revisions"][0]
        text = rev["slots"]["main"]["content"]
        if text.lstrip().upper().startswith("#REDIRECT"):
            target = text.split("[[", 1)[1].split("]]", 1)[0].split("#")[0]
            return page_at_baseline(target)
        # The lead and every infobox (multi-sport rivalry articles keep the football one further down).
        cut = text.find("\n==")
        lead = text[: cut if cut > 0 else 60000][:60000]
        boxes = [b for b in infoboxes(text) if b not in lead]
        return {"title": p["title"], "timestamp": rev["timestamp"], "revid": rev["revid"],
                "text": lead + "\n" + "\n".join(boxes)}
    except Exception as e:  # noqa: BLE001
        print(f"  page {title} unreadable: {e}", file=sys.stderr)
        return None


def search(q):
    d = api({"action": "query", "list": "search", "srsearch": q, "srlimit": "3"})
    try:
        return [h["title"] for h in d["query"]["search"]]
    except Exception:  # noqa: BLE001
        return []


def fetch(title, queries, ok=lambda page: True):
    """The article as of the baseline; if the title is wrong, the first search hit that passes ok()."""
    page = page_at_baseline(title)
    if page is not None and ok(page):
        return page
    tried = {title}
    for q in queries:
        for t in search(q):
            if t in tried:
                continue
            tried.add(t)
            cand = page_at_baseline(t)
            if cand is not None and ok(cand):
                print(f"  {title!r} not usable, using search hit {t!r}")
                return cand
    print(f"  MISSING {title!r}")
    return None


def names(team):
    out = {team["school"], team["school"].replace("State", "St."), team["nickname"]}
    extra = {"ole-miss": ["Mississippi"], "miami": ["Miami (FL)", "Miami Hurricanes"], "miami-oh": ["Miami (OH)", "RedHawks", "Miami RedHawks"],
             "usc": ["Southern California", "Trojans"], "lsu": ["Louisiana State"], "byu": ["Brigham Young"], "tcu": ["Texas Christian"],
             "smu": ["Southern Methodist"], "pittsburgh": ["Pitt"], "hawaii": ["Hawaii", "Hawaiʻi"], "appalachian-state": ["Appalachian State"],
             "ul-monroe": ["Louisiana–Monroe", "Louisiana-Monroe"], "fiu": ["FIU"], "umass": ["UMass"], "san-jose-state": ["San Jose State"],
             "ucf": ["UCF", "Central Florida"], "uconn": ["UConn", "Connecticut"], "nc-state": ["NC State", "North Carolina State"],
             "south-florida": ["USF", "South Florida"], "southern-miss": ["Southern Miss", "Southern Mississippi"]}
    out.update(extra.get(team["id"], []))
    return {n for n in out if n}


def infobox_teams(text):
    return " ".join(m.group(1) for m in re.finditer(r"\|\s*team\d\s*=\s*([^\n]*)", text))


ALL_TEAMS = []


def mentions(text, team):
    """True if text names the school, not just a longer name that starts with it ("Utah" in "Utah State")."""
    mine = names(team)
    longer = {n for t in ALL_TEAMS for n in names(t)} - mine
    for n in mine:
        for m in re.finditer(r"(?<![A-Za-z])" + re.escape(n) + r"(?![A-Za-z])", text):
            if not any(len(n2) > len(n) and text.startswith(n2, m.start()) for n2 in longer):
                return True
    return False


def rivalry_ok(a, b):
    def ok(page):
        t = infobox_teams(page["text"])
        return bool(t) and mentions(t, a) and mentions(t, b)
    return ok


def main():
    cur = json.load(open(os.path.join(HERE, "rivalries_curated.json")))
    teams = json.load(open(os.path.join(ROOT, "engine", "src", "main", "resources", "datapack", "teams.json")))["teams"]
    by_id = {t["id"]: t for t in teams}
    ALL_TEAMS.extend(teams)

    # Keep pages a previous run already got; only fetch what's missing.
    old_riv, old_prog = {}, {}
    try:
        old_riv = json.load(open(os.path.join(OUT, "rivalries.json")))["pages"]
        old_prog = json.load(open(os.path.join(OUT, "programs.json")))["pages"]
    except Exception:  # noqa: BLE001
        pass

    riv = {}
    for r in cur["rivalries"]:
        a, b = (by_id[x] for x in r["teams"])
        key = "|".join(r["teams"])
        ok = rivalry_ok(a, b)
        if old_riv.get(key) and ok(old_riv[key]):
            riv[key] = old_riv[key]
            continue
        riv[key] = fetch(r["wiki"], [f"{a['school']} {b['school']} football rivalry", f"{r['name']} {a['school']} {b['school']} football"], ok)
    for gid, g in cur.get("groups", {}).items():
        key = "group:" + gid
        riv[key] = old_riv.get(key) or fetch(g["wiki"], [g["name"]])
    with open(os.path.join(OUT, "rivalries.json"), "w") as f:
        json.dump({"baseline": BASELINE, "pages": riv}, f, ensure_ascii=False, indent=0)
    print(f"rivalries: {sum(1 for v in riv.values() if v)}/{len(riv)}")

    progs = {}
    for t in teams:
        okp = (lambda page, t=t: page["title"].endswith("football") and t["nickname"].replace("'", "") in page["title"].replace("'", ""))
        if old_prog.get(t["id"]) and okp(old_prog[t["id"]]):
            progs[t["id"]] = old_prog[t["id"]]
            continue
        title = PAGE_TITLES.get(t["id"], f"{t['school']} {t['nickname']} football")
        progs[t["id"]] = fetch(title, [f"{t['school']} {t['nickname']} football"], okp)
    with open(os.path.join(OUT, "programs.json"), "w") as f:
        json.dump({"baseline": BASELINE, "pages": progs}, f, ensure_ascii=False, indent=0)
    print(f"programs: {sum(1 for v in progs.values() if v)}/{len(progs)}")

    # Results of the last few seasons from ESPN, to work out each program's win streak going into 2026.
    if os.path.exists(os.path.join(OUT, "recent_games.json")) and not os.environ.get("REFRESH_GAMES"):
        print("recent games: kept from the last run")
        return
    games = {}
    for t in teams:
        tid = t.get("espnId")
        if not tid:
            continue
        rows = []
        for season in STREAK_SEASONS:
            for st in (2, 3):
                d = espn(f"{ESPN}/teams/{tid}/schedule?season={season}&seasontype={st}")
                for ev in (d or {}).get("events", []):
                    try:
                        comp = ev["competitions"][0]
                        if ((comp.get("status") or {}).get("type") or {}).get("name") != "STATUS_FINAL":
                            continue
                        me = next(c for c in comp["competitors"] if c["id"] == tid)
                        op = next(c for c in comp["competitors"] if c["id"] != tid)
                        sc = lambda c: (c.get("score") or {}).get("value") if isinstance(c.get("score"), dict) else c.get("score")
                        rows.append({"date": ev.get("date"), "season": season, "home": me.get("homeAway") == "home",
                                     "neutral": comp.get("neutralSite"), "opp": op["id"],
                                     "us": float(sc(me) or 0), "them": float(sc(op) or 0), "win": me.get("winner")})
                    except Exception as e:  # noqa: BLE001
                        print(f"  game skipped {t['id']}: {e}", file=sys.stderr)
        games[t["id"]] = sorted({r["date"]: r for r in rows}.values(), key=lambda r: r["date"])
        time.sleep(0.05)
    with open(os.path.join(OUT, "recent_games.json"), "w") as f:
        json.dump({"seasons": STREAK_SEASONS, "games": games}, f, separators=(",", ":"))
    print(f"recent games: {sum(len(v) for v in games.values())}")


if __name__ == "__main__":
    main()
