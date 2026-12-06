"""
Build engine/src/main/resources/datapack/nfl.json from the ESPN snapshot that fetch_nfl.py saved.

    python3 tools/datapack/build_nfl.py <snapshot raw folder, e.g. tools/datapack/raw>

Keeps the existing file's team ids (ESPN abbreviations) so saves that name a pro team keep working.
"""
import json
import os
import sys

RAW = sys.argv[1] if len(sys.argv) > 1 else "tools/datapack/raw"
OUT = os.path.join(os.path.dirname(__file__), "..", "..", "engine", "src", "main", "resources", "datapack", "nfl.json")
NOTE = ("Pro teams for draft night and simulated pro careers, from ESPN's public NFL team list. "
        "Real names: swap with the rest of the data pack before any public release.")
DIVS = ["East", "North", "South", "West"]


def hex_color(c, fallback):
    c = (c or "").strip().lstrip("#")
    return f"#{c.upper()}" if len(c) == 6 else fallback


def build(raw):
    nfl = os.path.join(raw, "nfl") if os.path.isdir(os.path.join(raw, "nfl")) else raw
    teams_raw = json.load(open(os.path.join(nfl, "teams.json")))
    standings = json.load(open(os.path.join(nfl, "standings.json")))
    details = json.load(open(os.path.join(nfl, "team_details.json"))) if os.path.exists(os.path.join(nfl, "team_details.json")) else {}

    # Conference and division from the standings tree (conference -> division -> entries).
    div_of = {}

    def walk(node, conf=None):
        name = node.get("abbreviation") or node.get("name") or ""
        if name in ("AFC", "NFC") or "American Football Conference" in name or "National Football Conference" in name:
            conf = "AFC" if ("AFC" in name or "American" in name) else "NFC"
        div = next((d for d in DIVS if name.endswith(d)), None)
        for e in (node.get("standings") or {}).get("entries", []):
            if conf and div:
                div_of[e["team"]["id"]] = (conf, div)
        for ch in node.get("children", []):
            walk(ch, conf)
    walk(standings)

    old = {}
    if os.path.exists(OUT):
        old = {t["id"]: t for t in json.load(open(OUT))["teams"]}

    out = []
    for sport in teams_raw.get("sports", []):
        for lg in sport.get("leagues", []):
            for t in lg.get("teams", []):
                t = t["team"]
                d = (details.get(t["id"]) or {}).get("team", {})
                tid = t.get("abbreviation")
                prev = old.get(tid, {})
                conf, div = div_of.get(t["id"], (prev.get("conference"), prev.get("division")))
                if not conf or not div:
                    sys.exit(f"No conference/division for {tid}")
                out.append({
                    "id": tid,
                    "city": t.get("location") or d.get("location"),
                    "name": t.get("name") or d.get("name"),
                    "conference": conf,
                    "division": div,
                    "primaryColor": hex_color(t.get("color") or d.get("color"), prev.get("primaryColor", "#333333")),
                    "secondaryColor": hex_color(t.get("alternateColor") or d.get("alternateColor"), prev.get("secondaryColor", "#FFFFFF")),
                })
    if len(out) != 32:
        sys.exit(f"Expected 32 NFL teams, got {len(out)}")
    out.sort(key=lambda x: (x["conference"], DIVS.index(x["division"]), list(old).index(x["id"]) if x["id"] in old else 99, x["id"]))
    missing = set(old) - {t["id"] for t in out}
    if missing:
        sys.exit(f"Team ids changed, saves may name these: {sorted(missing)}")
    with open(OUT, "w") as f:
        json.dump({"league": "NFL", "note": NOTE, "teams": out}, f, indent=1, ensure_ascii=False)
        f.write("\n")
    print(f"nfl.json: {len(out)} teams")


if __name__ == "__main__":
    build(RAW)
