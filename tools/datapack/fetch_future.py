"""
Fetch the real future non-conference schedules of every FBS school from Wikipedia (free, no key).

Runs on GitHub's build servers (the cloud sandbox can't reach Wikipedia). For every FBS school in the
data pack it reads the school's football article as it stands now and keeps every section whose heading
mentions future games ("Future non-conference opponents", "Future schedules", ...), as raw wikitext.
Article text is CC BY-SA 4.0 (see licenses/).

Writes tools/datapack/raw/future/pages.json. build_future.py turns it into datapack/future_games.json.
"""
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from fetch_history import PAGE_TITLES, api, search  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT = os.path.join(HERE, "raw", "future")
os.makedirs(OUT, exist_ok=True)

HEADING = re.compile(r"^(={2,5})\s*(.*?)\s*\1\s*$", re.M)


def latest(title):
    d = api({"action": "query", "prop": "revisions", "titles": title, "rvprop": "content|timestamp|ids",
             "rvslots": "main", "rvlimit": "1", "redirects": "1"})
    try:
        p = d["query"]["pages"][0]
        if p.get("missing") or "revisions" not in p:
            return None
        rev = p["revisions"][0]
        return {"title": p["title"], "timestamp": rev["timestamp"], "revid": rev["revid"],
                "text": rev["slots"]["main"]["content"]}
    except Exception as e:  # noqa: BLE001
        print(f"  page {title} unreadable: {e}", file=sys.stderr)
        return None


def future_sections(text):
    heads = list(HEADING.finditer(text))
    out = []
    for i, h in enumerate(heads):
        name = h.group(2)
        if not re.search(r"future|upcoming|scheduled", name, re.I):
            continue
        level = len(h.group(1))
        end = len(text)
        for h2 in heads[i + 1:]:
            if len(h2.group(1)) <= level:
                end = h2.start()
                break
        out.append({"heading": name, "text": text[h.start():end]})
    return out


def main():
    teams = json.load(open(os.path.join(ROOT, "engine", "src", "main", "resources", "datapack", "teams.json")))["teams"]
    pages = {}
    for t in teams:
        title = PAGE_TITLES.get(t["id"], f"{t['school']} {t['nickname']} football")
        page = latest(title)
        ok = lambda p: p is not None and p["title"].endswith("football") and t["nickname"].replace("'", "") in p["title"].replace("'", "")
        if not ok(page):
            for cand in search(f"{t['school']} {t['nickname']} football"):
                page = latest(cand)
                if ok(page):
                    break
            else:
                page = None
        if page is None:
            print(f"  MISSING {t['id']}")
            pages[t["id"]] = None
            continue
        secs = future_sections(page["text"])
        # Some schools keep the list in a separate "... football schedule" article or a template.
        if not secs:
            print(f"  no future section: {t['id']} ({page['title']})")
        pages[t["id"]] = {"title": page["title"], "timestamp": page["timestamp"], "revid": page["revid"], "sections": secs}
    with open(os.path.join(OUT, "pages.json"), "w") as f:
        json.dump({"pages": pages}, f, ensure_ascii=False, indent=0)
    print(f"future schedules: {sum(1 for v in pages.values() if v and v['sections'])}/{len(pages)}")


if __name__ == "__main__":
    main()
