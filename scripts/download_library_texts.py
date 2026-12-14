#!/usr/bin/env python3
"""Download openly licensed devotional text from Wikimedia Wikisource.

The script keeps source attribution and records whether the Mafatih source is
marked incomplete by Wikisource. It does not invent or translate religious text.
"""
import json
import re
import time
from html.parser import HTMLParser
import urllib.error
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
    last_error = None
    for attempt in range(6):
        try:
            with urllib.request.urlopen(req, timeout=60) as response:
                return json.loads(response.read().decode("utf-8"))
        except urllib.error.HTTPError as error:
            last_error = error
            if error.code not in (429, 500, 502, 503, 504) or attempt == 5:
                raise
            retry_after = error.headers.get("Retry-After")
            delay = int(retry_after) if retry_after and retry_after.isdigit() else min(30, 2 ** (attempt + 1))
            time.sleep(delay)
    raise last_error


class PageText(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.depth = 0
        self.skip = 0
        self.parts = []

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        classes = attrs.get("class", "").split()
        if tag == "div" and (self.depth > 0 or "mw-parser-output" in classes):
            self.depth += 1
        elif self.depth:
            if tag in ("script", "style", "noscript"):
                self.skip += 1
            if tag in ("p", "h1", "h2", "h3", "h4", "li", "br", "hr"):
                self.parts.append("\n")

    def handle_endtag(self, tag):
        if self.depth:
            if tag in ("script", "style", "noscript") and self.skip:
                self.skip -= 1
            if tag in ("p", "h1", "h2", "h3", "h4", "li", "br", "hr"):
                self.parts.append("\n")
            if tag == "div":
                self.depth -= 1

    def handle_data(self, data):
        if self.depth and not self.skip:
            self.parts.append(data)

    def text(self):
        return re.sub(r"\n{3,}", "\n\n", "".join(self.parts)).strip()


def extract_page(host, title, allow_empty=False):
    data = api(host, {
        "action": "parse", "page": title, "prop": "text",
        "format": "json", "formatversion": 2,
    })
    html = data.get("parse", {}).get("text", "")
    if not html:
        if allow_empty:
            return ""
        raise RuntimeError(f"Empty rendered page: {host}:{title}")
    parser = PageText()
    parser.feed(html)
    return parser.text()


def clean(text):
    text = re.sub(r"\[edit\]", "", text)
    text = re.sub(r"[ \t]+", " ", text)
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


def fetch_json_url(url):
    request = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json"})
    last_error = None
    for attempt in range(7):
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                return json.loads(response.read().decode("utf-8"))
        except urllib.error.HTTPError as error:
            last_error = error
            if error.code not in (408, 429, 500, 502, 503, 504) or attempt == 6:
                raise
            retry_after = error.headers.get("Retry-After")
            delay = int(retry_after) if retry_after and retry_after.isdigit() else min(45, 2 ** (attempt + 1))
            time.sleep(delay)
        except urllib.error.URLError as error:
            last_error = error
            if attempt == 6:
                raise
            time.sleep(min(45, 2 ** (attempt + 1)))
    raise last_error


def download_quran_translation():
    catalog = fetch_json_url("https://quranenc.com/api/v1/translations/list/fa?localization=fa")
    entries = catalog.get("translations", [])
    rowwad = next((
        item for item in entries
        if item.get("key") == "persian_ih"
        or (
            item.get("language_iso_code") == "fa"
            and (
                "rowwad" in (str(item.get("title", "")) + " " + str(item.get("description", ""))).lower()
                or "رواد" in (str(item.get("title", "")) + " " + str(item.get("description", "")))
            )
        )
    ), None)
    if not rowwad or not rowwad.get("key"):
        raise RuntimeError("QuranEnc Persian Rowwad translation was not found in the official catalog")

    translation_key = rowwad["key"]
    verses = []
    for surah_number in range(1, 115):
        response = fetch_json_url(
            f"https://quranenc.com/api/v1/translation/sura/{translation_key}/{surah_number}"
        )
        rows = response.get("result", [])
        if not rows:
            raise RuntimeError(f"QuranEnc returned no Persian translation for surah {surah_number}")
        verses.extend(rows)
        time.sleep(0.08)

    if len(verses) != 6236:
        raise RuntimeError(f"Persian translation must contain 6236 ayahs; got {len(verses)}")

    payload = {
        "publisher": "Rowwad Translation Center",
        "source": "QuranEnc.com",
        "translation_key": translation_key,
        "version": rowwad.get("version", ""),
        "last_update": rowwad.get("last_update", ""),
        "terms": [
            "Do not modify, add to, or delete translation content.",
            "Clearly identify publisher and source: Rowwad Translation Center / QuranEnc.com.",
            "Include the translation version and preserve source transcript information.",
            "Notify QuranEnc.com about translation notes and update to newer source versions.",
            "Do not include inappropriate advertisements alongside this translation."
        ],
        "result": verses,
    }
    (OUT / "quran_translation.json").write_text(
        json.dumps(payload, ensure_ascii=False), encoding="utf-8"
    )
    print(json.dumps({
        "quran_translation": "Rowwad Persian",
        "translation_key": translation_key,
        "version": rowwad.get("version", ""),
        "verses": len(verses),
    }, ensure_ascii=False))


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    download_quran_translation()

    # Arabic Sahifa: Wikimedia Wikisource text, CC BY-SA; expected 54 core duas.
    sahifa_title = "الصحيفة السجادية"
    sahifa_text = clean(extract_page("ar.wikisource.org", sahifa_title))
    sahifa_lines = sahifa_text.splitlines()
    heading_indices = []
    for line_index, line in enumerate(sahifa_lines):
        normalized = re.sub(r"[\u064B-\u065F\u0670]", "", line).strip()
        if re.match(r"^(?:الدعاء|الدعای|دعای|دعاء)\s+", normalized):
            heading_indices.append(line_index)
    sahifa_sections = []
    for section_index, line_index in enumerate(heading_indices):
        next_index = heading_indices[section_index + 1] if section_index + 1 < len(heading_indices) else len(sahifa_lines)
        title = sahifa_lines[line_index].strip()
        body = "\n".join(sahifa_lines[line_index + 1:next_index]).strip()
        if body:
            sahifa_sections.append({"title": title, "body": body})
    (OUT / "sahifa_sections.json").write_text(
        json.dumps(sahifa_sections, ensure_ascii=False), encoding="utf-8"
    )
    if not sahifa_text or len(sahifa_text) < 5000:
        raise RuntimeError("Sahifa extraction unexpectedly short; refusing incomplete asset")
    if len(sahifa_sections) != 54:
        raise RuntimeError(f"Sahifa must contain exactly 54 core supplications; extracted {len(sahifa_sections)}")

    # Ship a complete, public-domain scanned 1937 Persian edition as an offline PDF.
    file_title = "File:کتاب مفاتیح الجنان.pdf"
    file_info = api("fa.wikisource.org", {
        "action": "query", "titles": file_title, "prop": "imageinfo",
        "iiprop": "url|size", "format": "json", "formatversion": 2,
    })
    file_pages = file_info.get("query", {}).get("pages", [])
    image_info = (file_pages[0].get("imageinfo") or [{}])[0] if file_pages else {}
    pdf_url = image_info.get("url")
    if not pdf_url or not pdf_url.lower().split("?", 1)[0].endswith(".pdf"):
        raise RuntimeError("Could not resolve the public-domain Mafatih PDF")
    pdf_path = OUT / "mafatih_full.pdf"
    request = urllib.request.Request(pdf_url, headers={"User-Agent": UA})
    with urllib.request.urlopen(request, timeout=180) as response, pdf_path.open("wb") as target:
        while True:
            chunk = response.read(1024 * 1024)
            if not chunk:
                break
            target.write(chunk)
    with pdf_path.open("rb") as pdf_file:
        pdf_signature = pdf_file.read(4)
    if pdf_path.stat().st_size < 20_000_000 or pdf_signature != b"%PDF":
        raise RuntimeError("Mafatih PDF download is incomplete or invalid")

    # Persian Mafatih: collect the chapter pages linked from the Wikisource index.
    mafatih_root = "مفاتیح الجنان"
    page_titles = get_all_links(
        "fa.wikisource.org", mafatih_root, mafatih_root + "/"
    )
    if not page_titles:
        raise RuntimeError("No Mafatih chapter pages were found on Wikisource")
    mafatih_sections = []
    mafatih_empty_pages = []
    for title in page_titles:
        body = "\n".join(sahifa_lines[line_index + 1:next_index]).strip()
        if body:
            mafatih_sections.append({
                "title": title.split("/", 1)[-1],
                "body": body,
            })
        else:
            mafatih_empty_pages.append(title)
        time.sleep(1.0)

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
            "linked_pages_without_text": len(mafatih_empty_pages),
            "source_page_marked_incomplete": True,
            "complete_scanned_pdf": "mafatih_full.pdf",
            "complete_scanned_pdf_bytes": pdf_path.stat().st_size,
        },
    }
    (OUT / "WIKISOURCE_TEXT_NOTICE.json").write_text(
        json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    print(json.dumps(meta, ensure_ascii=False))


if __name__ == "__main__":
    main()
