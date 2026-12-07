"""
Build rivalries.json and programs.json for the data pack from the Wikipedia/ESPN history snapshot.

    python3 tools/datapack/build_history.py tools/datapack/raw/history

Inputs (from fetch_history.py): rivalries.json and programs.json (Wikipedia article text as of the
baseline date, after the 2025 season) and recent_games.json (ESPN results for the last few seasons);
from fetch_rivalry_games.py: rivalry_games.json (each rivalry's meetings since 2006, for the past-meetings recap).
Writes engine/src/main/resources/datapack/rivalries.json and programs.json: all-time series records,
trophy holders, streaks, program records, national and conference titles, bowl and playoff records.
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
RAW = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "raw", "history")
OUT = os.path.join(ROOT, "engine", "src", "main", "resources", "datapack")
LAST_SEASON = 2025
YEAR = r"(18[6-9]\d|19\d\d|20\d\d)"


def load(name):
    with open(os.path.join(RAW, name)) as f:
        return json.load(f)


def clean(v):
    """Wikitext value to plain text."""
    v = re.sub(r"<!--.*?-->", "", v, flags=re.S)
    v = re.sub(r"<ref[^>]*/>", "", v)
    v = re.sub(r"<ref[^>]*>.*?</ref>", "", v, flags=re.S)
    v = re.sub(r"<br\s*/?>", " ; ", v)
    v = re.sub(r"<[^>]+>", "", v)
    # Record templates become "W–L–T".
    v = re.sub(r"\{\{\s*(?:[Ww]inning percentage|[Ww]inpct|[Ww]pct)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*(?:\|\s*(\d+)\s*)?[^{}]*\}\}",
               lambda m: "–".join(x for x in m.groups() if x), v)
    v = re.sub(r"\{\{\s*[Ww]in[-–]loss record\s*\|([^{}]*)\}\}",
               lambda m: "–".join(re.search(k + r"\s*=\s*(\d+)", m.group(1)).group(1) for k in ("w", "l", "t") if re.search(k + r"\s*=\s*(\d+)", m.group(1))), v)
    for _ in range(3):
        v = re.sub(r"\{\{(?:nowrap|Nowrap|nobr)\|([^{}]*)\}\}", r"\1", v)
        v = re.sub(r"\{\{(?:sortname)\|([^|{}]*)\|([^|{}]*)[^{}]*\}\}", r"\1 \2", v)
        v = re.sub(r"\{\{(?:cfb link|Cfb link|CFB link)\|[^{}]*?\|title=([^|{}]*)[^{}]*\}\}", r"\1", v)
        v = re.sub(r"\{\{(?:cfb link|Cfb link|CFB link)\|year=\d+\|team=([^|{}]*)[^{}]*\}\}", r"\1", v)
        v = re.sub(r"\{\{(?:efn|Efn|refn|Refn|sfn|nbsp|Nbsp|small)[^{}]*\}\}", " ", v)
        v = re.sub(r"\{\{[^{}]*\}\}", "", v)
    v = re.sub(r"\[\[(?:[^|\]]*\|)?([^\]]*)\]\]", r"\1", v)
    v = v.replace("&nbsp;", " ").replace("&ndash;", "–").replace("'''", "").replace("''", "")
    return re.sub(r"\s+", " ", v).strip()


def infoboxes(text):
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


def params(box):
    """Top-level | key = value pairs of a template."""
    body = box[2:-2]
    parts, depth, cur, i = [], 0, [], 0
    while i < len(body):
        two = body[i:i + 2]
        if two in ("{{", "[["):
            depth += 1; cur.append(two); i += 2; continue
        if two in ("}}", "]]"):
            depth -= 1; cur.append(two); i += 2; continue
        if body[i] == "|" and depth == 0:
            parts.append("".join(cur)); cur = []; i += 1; continue
        cur.append(body[i]); i += 1
    parts.append("".join(cur))
    out = {}
    for p in parts[1:]:
        if "=" in p:
            k, v = p.split("=", 1)
            out[k.strip().lower().replace(" ", "_").replace("-", "_")] = v.strip()
    return out


def field(p, *keys):
    for k in keys:
        if p.get(k):
            return clean(p[k])
    return ""


def first_int(s):
    m = re.search(r"\d[\d,]*", s or "")
    return int(m.group(0).replace(",", "")) if m else 0


def years(raw):
    s = clean(raw) if raw else ""
    return sorted({int(y) for y in re.findall(YEAR, s) if int(y) <= LAST_SEASON})


teams = {t["id"]: t for t in json.load(open(os.path.join(OUT, "teams.json")))["teams"]}

EXTRA = {"ole-miss": ["Mississippi"], "miami": ["Miami (FL)", "Miami"], "miami-oh": ["Miami (OH)", "RedHawks", "Miami RedHawks"],
         "usc": ["Southern California", "USC"], "lsu": ["Louisiana State"], "byu": ["Brigham Young"], "tcu": ["Texas Christian"],
         "smu": ["Southern Methodist"], "pittsburgh": ["Pitt"], "hawaii": ["Hawaii", "Hawaiʻi"], "appalachian-state": ["Appalachian State", "App State"],
         "ul-monroe": ["Louisiana–Monroe", "Louisiana-Monroe", "ULM"], "louisiana": ["Louisiana", "Louisiana–Lafayette", "Southwestern Louisiana"],
         "fiu": ["FIU"], "umass": ["UMass"], "san-jose-state": ["San Jose State", "San José State"], "ucf": ["UCF", "Central Florida"],
         "uconn": ["UConn", "Connecticut"], "nc-state": ["NC State", "North Carolina State", "N.C. State"], "south-florida": ["USF", "South Florida"],
         "southern-miss": ["Southern Miss", "Southern Mississippi"], "texas-a-m": ["Texas A&M", "A&M"], "army": ["Army"], "navy": ["Navy"],
         "air-force": ["Air Force"], "california": ["California", "Cal"], "stanford": ["Stanford"], "michigan-state": ["Michigan State", "MSU"]}


def names(tid):
    t = teams[tid]
    out = {t["school"], t["nickname"]}
    out.update(EXTRA.get(tid, []))
    return sorted((n for n in out if n), key=len, reverse=True)


ALL_NAMES = sorted({n for tid in teams for n in names(tid)}, key=len, reverse=True)


def which(text, ids):
    """The team (of ids) named first in text. Longer names win ties (Michigan State before Michigan)."""
    best, pos = "", 10 ** 9
    for tid in ids:
        for n in names(tid):
            for m in re.finditer(r"(?<![A-Za-z])" + re.escape(n) + r"(?![A-Za-z])", text):
                # "Michigan" inside "Michigan State" belongs to another school.
                overlap = any(len(n2) > len(n) and text[m.start():m.start() + len(n2)] == n2 and n2 not in names(tid)
                              for n2 in ALL_NAMES)
                if overlap:
                    continue
                if m.start() < pos:
                    best, pos = tid, m.start()
                break
    return best


def nums(s):
    m = re.search(r"(\d+)\s*[–\-−]\s*(\d+)(?:\s*[–\-−]\s*(\d+))?", s)
    return [int(x) for x in m.groups() if x is not None] if m else []


def build_rivalries(recent):
    cur = json.load(open(os.path.join(HERE, "rivalries_curated.json")))
    pages = load("rivalries.json")["pages"]
    try:
        meetings_list = load("rivalry_games.json")["games"]
    except FileNotFoundError:
        meetings_list = {}
    out, unknown = [], []
    for r in cur["rivalries"]:
        a, b = r["teams"]
        entry = {"teams": r["teams"], "name": r["name"], "trophy": r.get("trophy", ""), "group": r.get("group", ""), "known": False}
        page = pages.get(f"{a}|{b}")
        box = None
        for bx in infoboxes(page["text"]) if page else []:
            p = params(bx)
            t = clean(p.get("team1", "") + " " + p.get("team2", ""))
            if which(t, [a]) and which(t, [b]):
                box = p
                break
        if box:
            series = field(box, "all_time_series", "series", "all_time_record", "record")
            n = nums(series)
            if len(n) >= 2:
                lead = which(series, [a, b]) if "lead" in series.lower() else ""
                hi, lo = max(n[0], n[1]), min(n[0], n[1])
                tie = n[2] if len(n) > 2 else 0
                if "tied" in series.lower() or not lead:
                    wa, wb = n[0], n[1]
                else:
                    wa, wb = (hi, lo) if lead == a else (lo, hi)
                entry.update(known=True, winsA=wa, winsB=wb, ties=tie)
                total = first_int(field(box, "total_meetings", "meetings"))
                if total and abs(total - (wa + wb + tie)) > 3:
                    print(f"  {r['name']}: series {wa}-{wb}-{tie} vs {total} meetings", file=sys.stderr)
            fm = field(box, "first_meeting", "first_meeting_date", "first_contested")
            fy = re.search(YEAR, fm)
            if fy:
                entry["firstYear"] = int(fy.group(1))
            lm = field(box, "latest_meeting", "last_meeting", "latest_meeting_date")
            ly = re.search(YEAR, lm)
            if ly:
                entry["lastYear"] = int(ly.group(1))
                result = lm[ly.end():].strip(" ;,")
                seg = next((x for x in result.split(";") if re.search(r"\d", x) and which(x, [a, b])), result)
                win = which(seg, [a, b]) or which(result, [a, b])
                sc = nums(result)
                if win and "tie" not in result.lower()[:5]:
                    lose = b if win == a else a
                    entry["lastWinner"] = win
                    entry["lastScore"] = f"{teams[win]['school']} {max(sc[:2])}, {teams[lose]['school']} {min(sc[:2])}" if len(sc) >= 2 else ""
            cs = field(box, "current_win_streak", "current_streak")
            if cs:
                st = which(cs, [a, b])
                k = re.search(r",\s*(\d+)", cs) or re.search(r"(\d+)\s*\(", cs)
                if st and k:
                    entry["streakTeam"], entry["streak"] = st, int(k.group(1))
            ls = field(box, "longest_win_streak", "longest_streak")
            if ls:
                st = which(ls, [a, b])
                k = re.search(r",\s*(\d+)", ls) or re.search(r"(\d+)\s*\(", ls)
                yrs = re.search(YEAR + r"\s*[–\-]\s*(" + YEAR[1:-1] + r"|present)", ls)
                if st and k:
                    entry["longestTeam"], entry["longest"] = st, int(k.group(1))
                    if yrs:
                        entry["longestYears"] = f"{yrs.group(1)}-{yrs.group(2)}".replace("present", str(LAST_SEASON))
            lv = field(box, "largest_victory", "largest_win", "largest_margin")
            if lv:
                st = which(lv, [a, b])
                sc = nums(lv)
                yr = re.search(YEAR, lv)
                if st and len(sc) >= 2:
                    entry["bigWinTeam"], entry["bigWinMargin"] = st, abs(sc[0] - sc[1])
                    entry["bigWinText"] = f"{teams[st]['school']}, {max(sc[:2])}-{min(sc[:2])}" + (f" ({yr.group(1)})" if yr else "")
            if not entry.get("lastWinner"):
                # The infobox's latest-meeting line didn't name a winner: take it from ESPN's recent results, or else
                # from the current win streak (whoever is on a streak won the last meeting). Without it, nobody
                # would hold the trophy.
                ly = entry.get("lastYear")
                fill_from_recent(entry, recent)
                if not entry.get("lastWinner"):
                    if ly:
                        entry["lastYear"] = ly
                    if entry.get("streakTeam") and entry.get("streak", 0) > 0:
                        entry["lastWinner"] = entry["streakTeam"]
            if entry.get("streakTeam") and entry.get("lastWinner") and entry["streakTeam"] != entry["lastWinner"]:
                print(f"  {r['name']}: streak team != last winner", file=sys.stderr)
        if not entry["known"]:
            unknown.append(r["name"])
            fill_from_recent(entry, recent)
        # The last ten real meetings (ESPN, from fetch_rivalry_games.py) for the rivalry-week recap, newest last.
        past = [g for g in meetings_list.get(f"{a}|{b}", []) if g["season"] <= LAST_SEASON][-10:]
        if past:
            entry["recent"] = [{"season": g["season"], "scoreA": g["scoreA"], "scoreB": g["scoreB"], "home": g["home"]} for g in past]
        out.append(entry)
    groups = []
    for gid, g in cur.get("groups", {}).items():
        holder = ""
        page = pages.get("group:" + gid)
        for bx in infoboxes(page["text"]) if page else []:
            p = params(bx)
            h = field(p, "holder", "current_holder", "holders", "current_holders")
            if h:
                holder = which(h, g["teams"])
        if not holder:
            holder = group_holder(g["teams"], recent)
        groups.append({"id": gid, "name": g["name"], "teams": g["teams"], "holder": holder})
    print(f"rivalries: {len(out) - len(unknown)}/{len(out)} with real records; unknown: {', '.join(unknown)}")
    return {"lastSeason": LAST_SEASON, "rivalries": out, "groups": groups}


def meetings(recent, a, b):
    ea = teams[b]["espnId"]
    return [g for g in recent.get(a, []) if g["opp"] == ea]


def fill_from_recent(entry, recent):
    """No Wikipedia record: at least know who won the last meeting (and holds the trophy) from ESPN."""
    a, b = entry["teams"]
    ms = meetings(recent, a, b)
    if ms:
        g = ms[-1]
        entry["lastYear"] = g["season"]
        winner = a if g["win"] else b
        entry["lastWinner"] = winner
        hi, lo = int(max(g["us"], g["them"])), int(min(g["us"], g["them"]))
        loser = b if winner == a else a
        entry["lastScore"] = f"{teams[winner]['school']} {hi}, {teams[loser]['school']} {lo}"


def group_holder(ids, recent):
    for season in range(LAST_SEASON, LAST_SEASON - 3, -1):
        wins = {t: 0 for t in ids}
        for t in ids:
            for g in recent.get(t, []):
                if g["season"] == season and g["win"] and any(teams[o]["espnId"] == g["opp"] for o in ids if o != t):
                    wins[t] += 1
        best = max(wins.values())
        leaders = [t for t, w in wins.items() if w == best]
        if best > 0 and len(leaders) == 1:
            return leaders[0]
    return ""


def streaks(games):
    done = [g for g in games if g["season"] <= LAST_SEASON]
    if not done:
        return 0, 0, 0
    last = done[-1]["win"]
    n = 0
    start = done[-1]["season"]
    for g in reversed(done):
        if bool(g["win"]) != bool(last):
            break
        n += 1
        start = g["season"]
    home = 0
    for g in reversed([g for g in done if g["home"] and not g["neutral"]]):
        if not g["win"]:
            break
        home += 1
    return (n if last else -n), start, home


def build_programs(recent):
    pages = load("programs.json")["pages"]
    out, missing = [], []
    for tid, t in teams.items():
        e = {"id": tid}
        page = pages.get(tid)
        box = None
        for bx in infoboxes(page["text"]) if page else []:
            if "football" in bx[:60].lower() and "rivalry" not in bx[:60].lower():
                box = params(bx)
                break
        if box:
            e.update(
                wins=first_int(field(box, "atwins")), losses=first_int(field(box, "atlosses")), ties=first_int(field(box, "atties")),
                nationalTitles=years(box.get("natltitles", "")), confTitles=years(box.get("conftitles", "")),
                bowlWins=first_int(field(box, "bowlwins")), bowlLosses=first_int(field(box, "bowllosses")), bowlTies=first_int(field(box, "bowlties")),
                cfpWins=first_int(field(box, "cfpwins")), cfpLosses=first_int(field(box, "cfplosses")), cfpYears=years(box.get("cfpapps", "")),
                firstSeason=(years(box.get("firstyear", "")) or [0])[0],
            )
            if e["wins"] == 0:
                missing.append(tid)
        else:
            missing.append(tid)
        s, start, home = streaks(recent.get(tid, []))
        e.update(streak=s, streakStart=start, homeStreak=home)
        out.append(e)
    print(f"programs: {len(out) - len(missing)}/{len(out)} with real history; missing: {', '.join(missing)}")
    return {"lastSeason": LAST_SEASON, "programs": out}


def main():
    try:
        recent = load("recent_games.json")["games"]
    except FileNotFoundError:
        recent = {}
    riv = build_rivalries(recent)
    progs = build_programs(recent)
    with open(os.path.join(OUT, "rivalries.json"), "w") as f:
        json.dump(riv, f, ensure_ascii=False, indent=1)
    with open(os.path.join(OUT, "programs.json"), "w") as f:
        json.dump(progs, f, ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
