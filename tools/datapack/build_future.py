"""
Build datapack/future_games.json from the Wikipedia snapshot fetch_future.py saved.

Usage: python3 tools/datapack/build_future.py tools/datapack/raw/future

Every FBS school's article has a table of future non-conference opponents (most copy FBSchedules.com). Tables
come in a few layouts: one column per season, or one row per season (sometimes with a "Non-conference opponents"
column group next to conference games). Each game is read from its cell: "at X" is a road game, "vs X (Stadium,
City)" a neutral-site game, anything else a home game. A game listed by both schools is kept once. Games against
schools in the same conference, and seasons up to the pack's season, are left out (the league sets those).

Non-conference rivals that meet every year (the "annual" list) are named rivalries played outside conference
in the pack's season that the tables also list for at least two of the next three seasons, plus Army-Navy.
"""
import json
import os
import re
import sys
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
PACK = os.path.join(ROOT, "engine", "src", "main", "resources", "datapack")
MONTHS = {"jan": 1, "feb": 2, "mar": 3, "apr": 4, "may": 5, "jun": 6, "jul": 7, "aug": 8, "sep": 9, "sept": 9, "oct": 10, "nov": 11, "dec": 12}
YEAR = re.compile(r"^\s*(?:'''|\*\*)?\s*(20[2-4]\d)\s*(?:'''|\*\*)?\s*$")
LINK = re.compile(r"\[\[([^\]|]+)(?:\|([^\]]+))?\]\]")


def cfb_link(m):
    """{{cfb link|year=2027|team=Norfolk State Spartans|title=Norfolk State}} -> [[Norfolk State Spartans football|Norfolk State]]."""
    f = dict(re.findall(r"\|\s*(\w+)\s*=\s*([^|}]*)", m.group(0)))
    team = f.get("team", "").strip()
    if not team:
        return ""
    target = team if team.endswith("football") else team + " football"
    return f"[[{target}|{f.get('title', team).strip()}]]"


def clean(s):
    s = re.sub(r"(?i)\{\{\s*cfb link[^{}]*\}\}", cfb_link, s)
    s = re.sub(r"\{\{efn\|([^{}]*(?:\[\[[^\]]*\]\][^{}]*)*)\}\}", lambda m: " (" + m.group(1).replace("(", " ").replace(")", " ") + ")"
               if re.search(r"(?i)stadium|field|dome|neutral", m.group(1)) else "", s)
    s = re.sub(r"\{\{small\|([^{}]*)\}\}", r"\1", s)
    s = re.sub(r"<ref[^>]*/>", "", s)
    s = re.sub(r"<ref[^>]*>.*?</ref>", "", s, flags=re.S)
    s = re.sub(r"<!--.*?-->", "", s, flags=re.S)
    s = re.sub(r"\{\{(?:efn|refn|sfn|nbsp|cite)[^{}]*\}\}", "", s, flags=re.I)
    s = s.replace("&nbsp;", " ").replace("'''", "").replace("''", "")
    return s


def strip_attrs(cell):
    """'style="..." | text' -> 'text' (a lone | separates attributes from the cell's text)."""
    depth = 0
    i = 0
    while i < len(cell):
        two = cell[i:i + 2]
        if two in ("[[", "{{"):
            depth += 1; i += 2; continue
        if two in ("]]", "}}"):
            depth -= 1; i += 2; continue
        if cell[i] == "|" and depth == 0:
            return cell[:i], cell[i + 1:]
        i += 1
    return "", cell


def split_cells(line):
    """A table line starting with | or ! into cells (handles || and !! on one line)."""
    head = line[0]
    body = line[1:]
    sep = "||" if head == "|" else "!!"
    parts, depth, cur, i = [], 0, "", 0
    while i < len(body):
        two = body[i:i + 2]
        if two in ("[[", "{{"):
            depth += 1; cur += two; i += 2; continue
        if two in ("]]", "}}"):
            depth -= 1; cur += two; i += 2; continue
        if depth == 0 and (two == sep or two == "||"):
            parts.append(cur); cur = ""; i += 2; continue
        cur += body[i]; i += 1
    parts.append(cur)
    out = []
    for p in parts:
        attrs, text = strip_attrs(p)
        out.append({"header": head == "!", "attrs": attrs, "text": text.strip()})
    return out


def tables(text):
    """Every {| ... |} table as a list of rows (each a list of cells)."""
    out = []
    for m in re.finditer(r"\{\|", text):
        depth, i = 0, m.start()
        while i < len(text) - 1:
            two = text[i:i + 2]
            if two == "{|":
                depth += 1; i += 2; continue
            if two == "|}":
                depth -= 1; i += 2
                if depth == 0:
                    break
                continue
            i += 1
        body = text[m.start() + 2:i - 2]
        rows, cur = [], []
        lines = body.split("\n")[1:]
        for ln in lines:
            # "<!-- 2027 -->| Temple": a comment in front of a cell line (UConn's table) hides the cell.
            s = re.sub(r"^(?:\s*<!--.*?-->)+", "", ln).strip()
            if s.startswith("|-"):
                if cur:
                    rows.append(cur)
                cur = []
                # A style row can hold header text after it (|- style=... ||'''2026'''||...)
                rest = re.sub(r"^\|-[^|]*", "", s)
                if rest.startswith("||"):
                    cur.extend(split_cells(rest[1:]))
                continue
            if s.startswith("|+"):
                continue
            if s.startswith("{{") and "Header" in s:
                # {{CollegePrimaryHeader|team=X|Week|2027|2028|...}}: every unnamed parameter is a column
                # ("Week" is a label column), named ones (team=, border=) are not. The header is a row of its own
                # even when the first game row follows without a |- line (San Jose State's table).
                if cur:
                    rows.append(cur)
                params = [x.strip() for x in s.strip("{} ").split("|")[1:]]
                cur = [{"header": True, "attrs": "", "text": x} for x in params if "=" not in x]
                rows.append(cur)
                cur = []
                continue
            if s.startswith("|") or s.startswith("!"):
                cur.extend(split_cells(s))
            elif cur and s:
                cur[-1]["text"] += "\n" + s
        if cur:
            rows.append(cur)
        out.append(rows)
    return out


def colspan(cell):
    m = re.search(r'colspan\s*=\s*"?(\d+)', cell["attrs"])
    return int(m.group(1)) if m else 1


def cell_games(text):
    """Games in one cell: [(kind, link_target_or_name, display, venue, city, month, day)]."""
    text = clean(text)
    text = re.sub(r"<small>|</small>", "", text)
    # "vs X<br/>(Stadium, City)": the place belongs to the game above it.
    text = re.sub(r"(<br\s*/?>|\n)\s*\(", " (", text)
    # "Tulane<br />Aug. 26th" (Iowa State's table): a date on its own line belongs to the game above it. Left alone,
    # "Aug. 26th" read as a home game against "th", and "Sep. 2nd" against "nd", which is Notre Dame's short name.
    text = re.sub(r"(?i)(?:<br\s*/?>|\n)\s*((?:jan|feb|mar|apr|may|jun|jul|aug|sept?|oct|nov|dec)[a-z]*\.?\s+\d{1,2}(?:st|nd|rd|th)?)\s*(?=<br|\n|$)",
                  r" (\1)", text)
    out = []
    for part in re.split(r"<br\s*/?>|\n", text):
        p = part.strip().strip("*").strip()
        if not p or re.fullmatch(r"(TBD|TBA|tbd|-|–|—|\?)", p):
            continue
        month = day = 0
        md = re.match(r"(?i)^(jan|feb|mar|apr|may|jun|jul|aug|sept?|oct|nov|dec)[a-z]*\.?\s+(\d{1,2})[,]?\s*", p)
        if md:
            month, day = MONTHS[md.group(1).lower()], int(md.group(2))
            p = p[md.end():]
        dm = re.search(r"\((\d{1,2})/(\d{1,2})\)", p)
        if dm:
            month, day = int(dm.group(1)), int(dm.group(2))
            p = p.replace(dm.group(0), "")
        dp = re.search(r"(?i)\((jan|feb|mar|apr|may|jun|jul|aug|sept?|oct|nov|dec)[a-z]*\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s*20\d\d)?\)", p)
        if dp:
            month, day = MONTHS[dp.group(1).lower()], int(dp.group(2))
            p = p.replace(dp.group(0), "")
        kind = "home"
        low = p.lower()
        if re.match(r"^\s*(@|at)\s", low):
            kind = "away"
            p = re.sub(r"(?i)^\s*(@|at)\s+", "", p)
        elif re.match(r"^\s*vs\.?\s", low):
            p = re.sub(r"(?i)^\s*vs\.?\s+", "", p)
        links = LINK.findall(p)
        team = None
        rest = p
        if links and "football" in links[0][0]:
            team = (links[0][0].strip(), (links[0][1] or links[0][0]).strip())
            rest = p.split("]]", 1)[1] if "]]" in p else ""
        else:
            plain = re.split(r"[\(\[]", p)[0].strip().rstrip(",")
            if plain and len(plain) < 40:
                team = (None, plain)
                rest = p[len(plain):]
        if not team:
            continue
        venue = city = ""
        par = re.search(r"\((.+)\)", rest)
        inner = par.group(1) if par else ""
        tag = re.search(r"(?i)\b(rivalry|border war|p4|g6|fbs|fcs|pac-12|mw|acc|big ten|big 12|sec|c-?usa|mac|sun belt|aac|american|rescheduled|cancel|tbd|tentative|week|ot)\b", inner)
        place = (re.search(r"(?i)\b(stadium|field|dome|arena|bowl|park|coliseum|center|centre)\b", inner)
                 or re.search(r"[A-Za-z]+,\s*[A-Z][A-Za-z\.]{1,5}\s*$", re.sub(r"\[\[(?:[^\]|]*\|)?([^\]]*)\]\]", r"\1", inner))
                 or re.match(r"(?i)\s*(at|in)\s", inner))
        if par and place and not tag:
            vl = LINK.findall(inner)
            names = [(b or a).strip() for a, b in vl]
            plain = re.sub(r"\[\[[^\]]*\]\]", "|", inner)
            bits = [re.sub(r"(?i)^(at|in)\s+", "", x.strip(" ,")) for x in plain.split("|") if x.strip(" ,")]
            allv = [x for x in names + bits if x and x.lower() not in ("at", "in")]
            allv = [x for x in allv if not re.search(r"[\[\]<>()]", x)]
            venue = allv[0] if allv else ""
            city = ", ".join(allv[1:3]) if len(allv) > 1 else ""
            if venue and not re.search(r"(?i)stadium|field|dome|arena|bowl|park|coliseum|center|centre", venue):
                city, venue = (venue + (", " + city if city else "")), ""
            kind = "neutral"
        out.append((kind, team[0], team[1], venue, city, month, day))
    return out


def templates(text, name):
    """Every {{name ...}} template, brace for brace."""
    out = []
    for m in re.finditer(r"\{\{\s*" + name, text):
        depth, i = 0, m.start()
        while i < len(text) - 1:
            two = text[i:i + 2]
            if two == "{{":
                depth += 1; i += 2; continue
            if two == "}}":
                depth -= 1; i += 2
                if depth == 0:
                    out.append((m.start(), text[m.start():i]))
                    break
                continue
            i += 1
    return out


def entry_games(text):
    """Games written as {{CFB schedule entry}} templates under a heading per season."""
    games = []
    heads = [(m.start(), int(m.group(1))) for m in re.finditer(r"\n=+[^\n=]*?(20[2-4]\d)[^\n=]*=+", text)]
    for pos, t in templates(text, "CFB schedule entry"):
        season = next((y for p, y in reversed(heads) if p < pos), None)
        f = {}
        for m in re.finditer(r"\|\s*([a-z_/]+)\s*=\s*((?:[^|{}\[]|\{\{[^{}]*\}\}|\[\[[^\]]*\]\])*)", t[2:-2]):
            f[m.group(1)] = m.group(2).strip()
        dy = re.search(r"(20[2-4]\d)", f.get("date", ""))
        if dy:
            season = int(dy.group(1))
        if not season or "opponent" not in f:
            continue
        opp = clean(f["opponent"])
        cl = re.search(r"team\s*=\s*([^|}]+)", opp)
        if cl:
            target, display = cl.group(1).strip() + " football", (re.search(r"title\s*=\s*([^|}]+)", opp) or cl).group(1).strip()
        else:
            lk = LINK.search(opp)
            if not lk:
                continue
            target, display = lk.group(1).strip(), (lk.group(2) or lk.group(1)).strip()
        month = day = 0
        md = re.match(r"(?i)\s*(jan|feb|mar|apr|may|jun|jul|aug|sept?|oct|nov|dec)[a-z]*\.?\s+(\d{1,2})", f.get("date", ""))
        if md:
            month, day = MONTHS[md.group(1).lower()], int(md.group(2))
        neutral = f.get("neutral", "").lower().startswith("y")
        kind = "neutral" if neutral else ("away" if f.get("away", "").lower().startswith("y") else "home")
        venue = city = ""
        if neutral:
            venue = clean(re.sub(r"\[\[(?:[^\]|]*\|)?([^\]]*)\]\]", r"\1", f.get("site_stadium", ""))).strip()
            city = clean(re.sub(r"\[\[(?:[^\]|]*\|)?([^\]]*)\]\]", r"\1", f.get("site_cityst", ""))).strip()
        games.append((season, kind, target, display, venue, city, month, day))
    return games


# One FCS school, one name: the tables spell some schools several ways.
FCS_ALIASES = {"HCU": "Houston Christian", "Houston Baptist": "Houston Christian", "UT-Martin": "UT Martin",
               "Southeast Missouri": "Southeast Missouri State", "LIU": "Long Island"}


def uncomment(text):
    """A section with its HTML comments taken out. Editors hide old tables in comments, and a heading can sit inside
    one (NC State's old 2025-2035 table): a section that closes a comment it never opened starts out hidden."""
    first_close, first_open = text.find("-->"), text.find("<!--")
    if first_close >= 0 and (first_open < 0 or first_close < first_open):
        text = text[first_close + 3:]
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    return re.sub(r"<!--.*", "", text, flags=re.S)


def parse_page(text):
    """[(season, kind, target, display, venue, city, month, day)] from one school's future-schedule sections."""
    games = entry_games(text)
    for rows in tables(text):
        if not rows:
            continue
        # Layout 1: a row of season headers, one column per season.
        col_years = None
        for r in rows[:3]:
            ys = [YEAR.match(c["text"]) for c in r]
            if sum(1 for y in ys if y) >= 1 and sum(1 for y in ys if y) >= len(r) - 1:
                col_years = [int(y.group(1)) if y else None for y in ys]
                if col_years[0] is None and len(col_years) > 1:
                    col_years = col_years  # a leading label column
                start = rows.index(r) + 1
                break
        if col_years:
            for r in rows[start:]:
                for i, c in enumerate(r):
                    if i < len(col_years) and col_years[i]:
                        for g in cell_games(c["text"]):
                            games.append((col_years[i],) + g)
            continue
        # Layout 2: a season at the start of each row (maybe with a "Non-conference opponents" group first).
        nonconf = None
        for r in rows[:2]:
            texts = [c["text"].lower() for c in r]
            for j, t in enumerate(texts):
                if "non-conference" in t or "nonconference" in t or "non conference" in t:
                    nonconf = colspan(r[j])
        year = None
        for r in rows:
            cells = list(r)
            if cells and YEAR.match(clean(cells[0]["text"])):
                year = int(YEAR.match(clean(cells[0]["text"])).group(1))
                cells = cells[1:]
            if year is None:
                continue
            if nonconf:
                cells = cells[:nonconf]
            for c in cells:
                for g in cell_games(c["text"]):
                    games.append((year,) + g)
    return games


def main():
    raw = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "raw", "future")
    pages = json.load(open(os.path.join(raw, "pages.json")))["pages"]
    teams = json.load(open(os.path.join(PACK, "teams.json")))["teams"]
    sched = json.load(open(os.path.join(PACK, "schedule.json")))
    riv = json.load(open(os.path.join(PACK, "rivalries.json")))["rivalries"]
    pack_season = sched["season"]
    conf = {t["id"]: t["conference"] for t in teams}
    by_title = {}
    by_name = {}
    for t in teams:
        p = pages.get(t["id"])
        if p:
            by_title[p["title"].lower()] = t["id"]
        by_title[f"{t['school']} {t['nickname']} football".lower()] = t["id"]
        for n in {t["school"], t.get("abbr", ""), t["school"].replace("State", "St.")}:
            if n:
                by_name[n.lower()] = t["id"]
    extra = {"miami (fl)": "miami", "miami (oh)": "miami-oh", "ole miss": "ole-miss", "usc": "usc", "ucf": "ucf", "smu": "smu",
             "tcu": "tcu", "byu": "byu", "lsu": "lsu", "utep": "utep", "utsa": "utsa", "uab": "uab", "unlv": "unlv", "uconn": "uconn",
             "pitt": "pittsburgh", "umass": "umass", "fiu": "fiu", "fau": "florida-atlantic", "ul monroe": "ul-monroe", "louisiana": "louisiana",
             "hawai'i": "hawaii", "hawaii": "hawaii", "san josé state": "san-jose-state", "nc state": "nc-state", "north carolina state": "nc-state",
             "southern miss": "southern-miss", "app state": "appalachian-state", "appalachian state": "appalachian-state"}
    for k, v in extra.items():
        if v in conf:
            by_name.setdefault(k, v)

    def resolve(target, display):
        if target:
            tid = by_title.get(target.lower().replace("_", " "))
            if tid:
                return tid, ""
            tid = by_name.get(display.lower())
            if tid:
                return tid, ""
            tl = target.lower()
            for t in teams:
                if tl.startswith(f"{t['school']} ".lower()) and t["nickname"].lower() in tl:
                    return t["id"], ""
            name = re.sub(r"\s*\(FCS\)", "", display).replace("– ", "–").strip()
            return "fcs", FCS_ALIASES.get(name, name)
        tid = by_name.get(display.lower())
        return (tid, "") if tid else (None, "")

    found = defaultdict(list)  # (season, a, b-or-fcs:name) -> [(home, away, neutral, venue, city, date)]
    per_team = defaultdict(int)
    for tid, p in pages.items():
        if not p or tid not in conf:
            continue
        text = "\n".join(uncomment(s["text"]) for s in p["sections"])
        for (season, kind, target, display, venue, city, month, day) in parse_page(text):
            if season <= pack_season or season > pack_season + 15:
                continue
            opp, fcs_name = resolve(target, display)
            if opp is None or opp == tid:
                continue
            if opp != "fcs" and conf[opp] == conf[tid] and conf[tid] != "Independent":
                continue
            date = f"{season}-{month:02d}-{day:02d}" if month else ""
            if opp == "fcs":
                if kind != "home":
                    continue  # FBS schools don't visit FCS schools in this game
                key = (season, tid, "fcs:" + fcs_name)
                found[key].append((tid, "fcs", False, "", "", date, fcs_name, tid))
            else:
                key = (season,) + tuple(sorted([tid, opp]))
                home, away = (opp, tid) if kind == "away" else (tid, opp)
                found[key].append((home, away, kind == "neutral", venue, city, date, "", tid))
            per_team[tid] += 1

    # Two games for one school on one date: one table is out of date (Georgia Tech's page dates its 2029 trip to
    # Notre Dame on the day Notre Dame's own page has Clemson). The date that school's own table gives wins; the
    # other game stays on the list without a date, and the schedule finds it a week.
    def dated(seen):
        return next((x for x in seen if x[5]), None)
    by_day = defaultdict(list)
    for key, seen in found.items():
        d = dated(seen)
        if d:
            for t in {x for x in (seen[0][0], seen[0][1]) if x != "fcs"}:
                by_day[(t, d[5])].append(key)
    undated = 0
    for (t, date), keys in sorted(by_day.items()):
        if len(keys) < 2:
            continue
        own = [k for k in keys if any(x[5] == date and x[7] == t for x in found[k])]
        keep = own[0] if own else sorted(keys)[0]
        for k in keys:
            if k != keep:
                found[k] = [x[:5] + ("",) + x[6:] for x in found[k]]
                undated += 1
    if undated:
        print(f"{undated} dates dropped where a school had two games on one day")

    games = []
    both = 0
    for key, seen in sorted(found.items()):
        season = key[0]
        neutral = any(s[2] for s in seen)
        # Home and away: the school whose own table says it hosts wins ties.
        homes = defaultdict(int)
        for s in seen:
            homes[s[0]] += 1
        home = max(homes, key=lambda h: (homes[h], h == seen[0][0]))
        away = next(s[1] for s in seen if s[0] == home)
        venue = next((s[3] for s in seen if s[3]), "")
        city = next((s[4] for s in seen if s[4]), "")
        date = next((s[5] for s in seen if s[5]), "")
        if len(seen) > 1:
            both += 1
        g = {"season": season, "home": home, "away": away}
        if neutral:
            g["neutral"] = True
            if venue:
                g["venue"] = venue
            if city:
                g["city"] = city
        if date:
            g["date"] = date
        if seen[0][6]:
            g["fcsName"] = seen[0][6]
        games.append(g)

    # Every-year non-conference rivals.
    names = {frozenset(r["teams"]) for r in riv}
    pairs = set()
    for g in sched["games"]:
        pair = frozenset([g["home"], g["away"]])
        if g.get("afterTitleGames"):  # Army-Navy
            pairs.add(pair)
            continue
        if g["conference"] or pair not in names:
            continue
        seasons = {x["season"] for x in games if frozenset([x["home"], x["away"]]) == pair and x["season"] <= pack_season + 3}
        if len(seasons) >= 2:
            pairs.add(pair)
    annual = sorted(sorted(p) for p in pairs)

    as_of = max((p["timestamp"] for p in pages.values() if p), default="")[:10]
    out = {"asOf": as_of, "source": "Wikipedia future-schedule tables (CC BY-SA 4.0)", "annual": annual, "games": games}
    with open(os.path.join(PACK, "future_games.json"), "w") as f:
        json.dump(out, f, ensure_ascii=False, indent=0)
    seasons = defaultdict(int)
    for g in games:
        seasons[g["season"]] += 1
    print(f"{len(games)} future games ({both} listed by both schools), annual rivals {len(annual)}: {annual}")
    print("by season:", dict(sorted(seasons.items())))
    quiet = [t["id"] for t in teams if per_team[t["id"]] == 0]
    print(f"schools with no games parsed ({len(quiet)}):", quiet)


if __name__ == "__main__":
    main()
