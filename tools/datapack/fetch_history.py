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
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT = os.path.join(HERE, "raw", "history")
os.makedirs(OUT, exist_ok=True)
BASELINE = os.environ.get("BASELINE_DATE", "2026-08-20T00:00:00Z")
API = "https://en.wikipedia.org/w/api.php"
UA = {"User-Agent": "PocketCoachDataSnapshot/1.0 (personal game project; one-off snapshot)"}

PAGE_TITLES = {
    "appalachian-state": "Appalachian State Mountaineers football", "fiu": "FIU Panthers football",
    "umass": "UMass Minutemen football", "hawaii": "Hawaii Rainbow Warriors football",
    "san-jose-state": "San Jose State Spartans football", "miami-oh": "Miami RedHawks football",
    "ul-monroe": "Louisiana–Monroe Warhawks football", "louisiana": "Louisiana Ragin' Cajuns football",
}


def api(params, tries=4):
    params = dict(params, format="json", formatversion="2")
    url = API + "?" + urllib.parse.urlencode(params)
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r:
                return json.loads(r.read())
        except Exception as e:  # noqa: BLE001
            print(f"  retry {i + 1} {params.get('titles') or params.get('srsearch')}: {e}", file=sys.stderr)
            time.sleep(3 * (i + 1))
    return None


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
        # The infobox and lead are all we need; keep files small.
        cut = text.find("\n==")
        return {"title": p["title"], "timestamp": rev["timestamp"], "revid": rev["revid"],
                "text": text[: cut if cut > 0 else 60000][:60000]}
    except Exception as e:  # noqa: BLE001
        print(f"  page {title} unreadable: {e}", file=sys.stderr)
        return None


def search(q):
    d = api({"action": "query", "list": "search", "srsearch": q, "srlimit": "3"})
    try:
        return [h["title"] for h in d["query"]["search"]]
    except Exception:  # noqa: BLE001
        return []


def fetch(title, query, must=""):
    page = page_at_baseline(title)
    if page is None:
        for t in search(query):
            if must.lower() in t.lower():
                print(f"  {title!r} not found, using search hit {t!r}")
                page = page_at_baseline(t)
                if page:
                    break
    if page is None:
        print(f"  MISSING {title!r}")
    time.sleep(0.3)
    return page


def main():
    cur = json.load(open(os.path.join(HERE, "rivalries_curated.json")))
    teams = json.load(open(os.path.join(ROOT, "engine", "src", "main", "resources", "datapack", "teams.json")))["teams"]
    by_id = {t["id"]: t for t in teams}

    riv = {}
    for r in cur["rivalries"]:
        a, b = (by_id[x]["school"] for x in r["teams"])
        riv["|".join(r["teams"])] = fetch(r["wiki"], f"{a} {b} football rivalry", "football")
    for gid, g in cur.get("groups", {}).items():
        riv["group:" + gid] = fetch(g["wiki"], g["name"], "")
    with open(os.path.join(OUT, "rivalries.json"), "w") as f:
        json.dump({"baseline": BASELINE, "pages": riv}, f, ensure_ascii=False, indent=0)
    print(f"rivalries: {sum(1 for v in riv.values() if v)}/{len(riv)}")

    progs = {}
    for t in teams:
        title = PAGE_TITLES.get(t["id"], f"{t['school']} {t['nickname']} football")
        progs[t["id"]] = fetch(title, f"{t['school']} {t['nickname']} football", "football")
    with open(os.path.join(OUT, "programs.json"), "w") as f:
        json.dump({"baseline": BASELINE, "pages": progs}, f, ensure_ascii=False, indent=0)
    print(f"programs: {sum(1 for v in progs.values() if v)}/{len(progs)}")


if __name__ == "__main__":
    main()
