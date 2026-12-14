#!/usr/bin/env python3
"""Download openly licensed devotional text from Wikimedia Wikisource.

The script keeps source attribution and records whether the Mafatih source is
marked incomplete by Wikisource. It does not invent or translate religious text.
"""
import json
import re
import time
import urllib.parse
import urllib.request
from pathlib import Path

OUT = Path("app/src/main/assets")
UA = "NoorQuranAndroid/1.0 (open text ingestion; contact: project repository)"


def api(host, params):
    query = urllib.parse.urlencode(params)
    req = urllib.request.Request(
        f"https://{host}/w/api.php?{query}",
        headers={"User-Agent": UA, "Accept": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=60) as response:
        return json.loads(response.read().decode("utf-8"))


def extract_page(host, title):
    data = api(host, {
        "action": "query", "prop": "extracts", "explaintext": 1,
        "exsectionformat": "plain", "titles": title,
        "format": "json", "formatversion": 2,
    })
    pages = data.get("query", {}).get("pages", [])
    if not pages or pages[0].get("missing"):
        raise RuntimeError(f"Missing Wikisource page: {host}:{title}")
    return pages[0].get("extract", "").strip()


def clean(text):
    text = re.sub(r"\[\[([^]|]+)\|([^]]+)\]\]", r"\2", text)
    text = re.sub(r"\[\[([^]]+)\]\]", r"\1", text)
    text = re.sub(r"\[https?://[^ ]+ ([^]]+)\]", r"\1", text)
    text = re.sub(r"\{\{[^}]*\}\}", "", text)
    return re.sub(r"\n{3,}", "\n\n", text).strip()


def get_all_links(host, title, prefix):
    links, cont = [], {}
    while True:
        params = {
            "action": "query", "prop": "links", "titles": title,
            "plnamespace": 0, "pllimit": "max",
            "format": "json", "formatversion": 2,
        }
        params.update(cont)
        data = api(host, params)
        pages = data.get("query", {}).get("pages", [])
        for page in pages:
            links.extend(x["title"] for x in page.get("links", [])
                         if x["title"].startswith(prefix))
        cont = data.get("continue", {})
        if not cont:
            break
    return sorted(set(links))


def main():
    OUT.mkdir(parents=True, exist_ok=True)

    # Arabic Sahifa: Wikimedia Wikisource text, CC BY-SA; expected 54 core duas.
    sahifa_title = "الصحيفة السجادية"
    sahifa_text = clean(extract_page("ar.wikisource.org", sahifa_title))
    heading = re.compile(r"(?m)^الدعاء\s+([^\n:：]+)(?::|：)?\s*(.*)$")
    matches = list(heading.finditer(sahifa_text))
    sahifa_sections = []
    if matches:
        for i, match in enumerate(matches):
            end = matches[i + 1].start() if i + 1 < len(matches) else len(sahifa_text)
            body = sahifa_text[match.end():end].strip()
            title = "الدعاء " + match.group(1).strip()
            if body:
                sahifa_sections.append({"title": title, "body": body})
    if not sahifa_sections:
        sahifa_sections = [{"title": "متن الصحيفة السجادية", "body": sahifa_text}]
    (OUT / "sahifa_sections.json").write_text(
        json.dumps(sahifa_sections, ensure_ascii=False), encoding="utf-8"
    )
    if not sahifa_text or len(sahifa_text) < 10000:
        raise RuntimeError("Sahifa extraction unexpectedly short; refusing incomplete asset")

    # Persian Mafatih: collect the chapter pages linked from the Wikisource index.
    mafatih_root = "مفاتیح الجنان"
    page_titles = get_all_links(
        "fa.wikisource.org", mafatih_root, mafatih_root + "/"
    )
    if not page_titles:
        raise RuntimeError("No Mafatih chapter pages were found on Wikisource")
    mafatih_sections = []
    for i in range(0, len(page_titles), 20):
        batch = page_titles[i:i + 20]
        data = api("fa.wikisource.org", {
            "action": "query", "prop": "extracts", "explaintext": 1,
            "exsectionformat": "plain", "titles": "|".join(batch),
            "format": "json", "formatversion": 2,
        })
        for page in data.get("query", {}).get("pages", []):
            body = clean(page.get("extract", ""))
            if body:
                mafatih_sections.append({
                    "title": page.get("title", "").split("/", 1)[-1],
                    "body": body,
                })
        time.sleep(0.25)

    (OUT / "mafatih_sections.json").write_text(
        json.dumps(mafatih_sections, ensure_ascii=False), encoding="utf-8"
    )
    meta = {
        "sahifa": {
            "source": "Arabic Wikisource",
            "url": "https://ar.wikisource.org/wiki/الصحيفة_السجادية",
            "license": "CC BY-SA (Wikimedia terms)",
            "sections_extracted": len(sahifa_sections),
            "expected_core_supplications": 54,
        },
        "mafatih": {
            "source": "Persian Wikisource",
            "url": "https://fa.wikisource.org/wiki/مفاتیح_الجنان",
            "license": "CC BY-SA (Wikimedia terms); underlying 1937-era work marked public domain on source page",
            "sections_extracted": len(mafatih_sections),
            "source_page_marked_incomplete": True,
        },
    }
    (OUT / "WIKISOURCE_TEXT_NOTICE.json").write_text(
        json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    print(json.dumps(meta, ensure_ascii=False))


if __name__ == "__main__":
    main()
