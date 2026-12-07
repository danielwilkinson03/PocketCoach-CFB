"""
Second survey: free stadium crowd, cheering and chant recordings on Wikimedia Commons and the Internet Archive.
Writes tools/audio/raw/crowd_discovery.json (titles, licenses, lengths, download URLs). Nothing is downloaded.
"""
import json
import os
import sys
import urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from discover_audio import COMMONS, OUT, UA, api, file_info  # noqa: E402
import urllib.request  # noqa: E402

COMMONS_Q = ["crowd", "cheering", "applause", "stadium", "football game", "fans chanting", "sports fans",
             "audience cheering", "booing", "spectators", "match atmosphere", "supporters", "goal celebration",
             "basketball crowd", "baseball crowd", "rugby crowd", "soccer fans", "hockey crowd", "crowd noise",
             "field recording stadium"]
CATS = ["Category:Audio files of crowds", "Category:Crowd sounds", "Category:Applause", "Category:Audio files of applause",
        "Category:Audio files of sports", "Category:Sound effects", "Category:Audio files of football (soccer)",
        "Category:Audio files of American football", "Category:Field recordings", "Category:Cheering"]
IA_Q = ['stadium crowd', 'football crowd', 'college football', 'crowd cheering', 'marching band college',
        'crowd noise', 'sports crowd', 'fight song', 'cheering fans', 'football game ambience']


def ia(q):
    params = {"q": f'({q}) AND mediatype:audio AND (licenseurl:*publicdomain* OR licenseurl:*creativecommons*)',
              "fl[]": ["identifier", "title", "licenseurl", "downloads"], "rows": 60, "output": "json", "sort[]": "downloads desc"}
    url = "https://archive.org/advancedsearch.php?" + urllib.parse.urlencode(params, doseq=True)
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=40) as r:
            return json.loads(r.read())["response"]["docs"]
    except Exception as e:  # noqa: BLE001
        print("ia", q, e, file=sys.stderr)
        return []


def ia_files(ident):
    try:
        with urllib.request.urlopen(urllib.request.Request(f"https://archive.org/metadata/{ident}", headers=UA), timeout=40) as r:
            m = json.loads(r.read())
        return [{"name": f["name"], "length": f.get("length"), "size": f.get("size"), "format": f.get("format")}
                for f in m.get("files", []) if f.get("format") in ("VBR MP3", "Ogg Vorbis", "Flac", "WAVE", "MP3")][:30]
    except Exception as e:  # noqa: BLE001
        print("iafiles", ident, e, file=sys.stderr)
        return []


def main():
    commons = {}
    for q in COMMONS_Q:
        d = api(COMMONS, {"action": "query", "list": "search", "srnamespace": 6, "srlimit": 60, "srsearch": f"{q} filetype:audio"})
        commons[q] = [h["title"] for h in (d or {}).get("query", {}).get("search", [])]
    for c in CATS:
        d = api(COMMONS, {"action": "query", "list": "categorymembers", "cmtitle": c, "cmlimit": 300, "cmtype": "file|subcat"})
        commons[c] = [m["title"] for m in (d or {}).get("query", {}).get("categorymembers", [])]
    files = sorted({f for v in commons.values() for f in v if f.startswith("File:")})
    info = file_info(files, COMMONS)
    archive = {}
    seen = set()
    for q in IA_Q:
        docs = ia(q)
        archive[q] = docs
        for d in docs[:25]:
            if d["identifier"] not in seen:
                seen.add(d["identifier"])
                d["files"] = ia_files(d["identifier"])
    json.dump({"commons": commons, "files": info, "archive": archive}, open(os.path.join(OUT, "crowd_discovery.json"), "w"), indent=1)
    print("commons files", len(info), "archive items", len(seen), file=sys.stderr)


if __name__ == "__main__":
    main()
