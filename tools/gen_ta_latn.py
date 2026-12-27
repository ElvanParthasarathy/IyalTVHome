#!/usr/bin/env python3
"""Generate launcher/app/src/main/res/values-b+ta+Latn/strings.xml from values-ta/strings.xml.

Ports Udukkai's Tolkappiyam phonetic transliteration engine (NavilMozhimaatri Extended++ mode)
so Tanglish (ta-Latn) has a single pure-Tamil source of truth and zero runtime overhead on 1 GB TVs.
"""

from __future__ import annotations

import pathlib
import re
import sys
import xml.etree.ElementTree as ET
from xml.sax.saxutils import escape

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / "launcher/app/src/main/res/values-ta/strings.xml"
DST = ROOT / "launcher/app/src/main/res/values-b+ta+Latn/strings.xml"

VIRAMA = "்"

VOWELS_BASE = {
    "அ": "a", "ஆ": "aa", "இ": "i", "ஈ": "ee", "உ": "u", "ஊ": "oo",
    "எ": "e", "ஏ": "ae", "ஐ": "ai", "ஒ": "o", "ஓ": "oa", "ஔ": "au",
}
VOWEL_SIGNS = {
    "ா": "aa", "ி": "i", "ீ": "ee", "ு": "u", "ூ": "oo",
    "ெ": "e", "ே": "ae", "ை": "ai", "ொ": "o", "ோ": "oa", "ௌ": "au",
}
HARD = {"க": "k", "ச": "ch", "ட": "t", "த": "th", "ப": "p", "ற": "r"}
SOFT = {"க": "g", "ச": "s", "ட": "d", "த": "dh", "ப": "b", "ற": "r"}
DOUBLED = {"க": "kk", "ச": "ch", "ட": "tt", "த": "th", "ப": "pp", "ற": "tr"}
NASAL_SOUND = {"ங": "ng", "ஞ": "ny", "ண": "n", "ந": "n", "ம": "m", "ன": "n"}
OTHER = {
    "ய": "y", "ர": "r", "ல": "l", "வ": "v", "ழ": "zh", "ள": "l",
    "ஹ": "h", "ஜ": "j", "ஷ": "sh", "ஸ": "s", "ஶ": "sh", "ஃ": "k",
}
GRANTHA = {"ஜ", "ஷ", "ஸ", "ஹ", "ஶ"}
SEMIVOWELS = {"ய", "ர", "ல", "வ", "ழ", "ள"}
TAMIL_RANGE = re.compile(r"[\u0B80-\u0BFF]")
TOKEN_SPLIT = re.compile(r"(%(?:\d+\$)?(?:\.\d+)?[sdf%]|\\n|\\['\"]|[\u0B80-\u0BFF]+)")


def is_stop(ch: str | None) -> bool:
    return ch is not None and ch in HARD


def is_nasal(ch: str | None) -> bool:
    return ch is not None and ch in NASAL_SOUND


def is_consonant(ch: str | None) -> bool:
    return ch is not None and (ch in HARD or ch in NASAL_SOUND or ch in OTHER)


def is_vowel_sign(ch: str | None) -> bool:
    return ch is not None and ch in VOWEL_SIGNS


def normalize_tamil(text: str) -> str:
    return (
        text.replace("\u0BC6\u0BBE", "\u0BCA")
        .replace("\u0BC7\u0BBE", "\u0BCB")
        .replace("\u0BC6\u0BD7", "\u0BCC")
        .replace("\u0B92\u0BD7", "\u0B94")
    )


def sanitize_redundant_vallina_mei(text: str) -> str:
    chars = list(normalize_tamil(text))
    out: list[str] = []
    i = 0
    while i < len(chars):
        out.append(chars[i])
        if i >= 1 and chars[i] == VIRAMA and chars[i - 1] in ("ற", "ட"):
            nxt = chars[i + 1] if i + 1 < len(chars) else None
            nxt2 = chars[i + 2] if i + 2 < len(chars) else None
            if nxt is not None and nxt2 == VIRAMA and is_stop(nxt):
                i += 2
        i += 1
    return "".join(out)


def is_voiced_nb_word(word: str) -> bool:
    time_excludes = (
        "முன்பக்க", "பின்பக்க", "பின்பாட்டு", "முன்பகுதி", "பின்பகுதி",
        "முன்பல்", "பின்பல்", "முன்பார்வை", "பின்பார்வை", "பின்பற்ற", "பின்பற்று",
    )
    if ("முன்ப" in word or "பின்ப" in word) and not any(x in word for x in time_excludes):
        return True
    for root in ("அன்ப", "பண்ப", "நண்பன்", "நண்பர்", "நண்பா", "இன்ப", "துன்ப", "மன்பதை", "தென்படு"):
        if root in word:
            return True
    if ("என்பு" in word or "என்பி" in word) and "என்பின்" not in word:
        return True
    for root in ("எண்பத", "ஒன்பத", "தொன்பத", "எண்பா", "ஒன்பா", "உண்ப", "காண்ப", "திண்ப", "பூண்ப"):
        if root in word:
            return True
    if any(r in word for r in ("என்பத", "என்பா", "என்பர்", "என்பன")):
        if not any(x in word for x in ("என்பார்வை", "என்பாடம்", "என்பாடு", "என்பொருள்")):
            return True
    return False


def is_morpheme_initial_stop(chars: list[str], j: int, start_idx: int) -> bool:
    c = chars[j]
    rem = "".join(chars[j:])
    prefix = "".join(chars[start_idx:j])
    if prefix.endswith(("இரு", "ஒரு", "அறு")):
        if c == "ப" and rem.startswith("பது"):
            return False
        return True
    if c == "க" and rem.startswith("கூட"):
        return True
    if c == "ப":
        if re.match(r"^பெ(?:ற்ற|ற்று|ற|று)", rem):
            return True
        if rem.startswith(("பிற", "பிடி", "பார்")):
            return True
        if re.match(r"^ப(?:ட்ட|ட்டு|ட|டு)", rem):
            return True
        if re.match(r"^போ(?:ட்ட|ட்டு|ட|டு|ல|ல்|ன்ற|ன்று)", rem):
            return True
        if re.match(r"^(?:பொரு|புக(?!்)|படை|பகுதி|பக்கம்|பாட்டு|பால்|பாண்ட)", rem):
            return True
    return False


def get_fusion(nasal: str, stop: str, stop_has_virama: bool, is_grantha: bool, word: str) -> str:
    if stop_has_virama:
        if (nasal, stop) == ("ஞ", "ச"):
            return "nch"
        if (nasal, stop) in (("ன", "ற"), ("ந", "ற")):
            return "ntr"
        if (nasal, stop) == ("ங", "க"):
            return "nk"
        return NASAL_SOUND.get(nasal, "n") + HARD.get(stop, stop)
    if is_grantha:
        return NASAL_SOUND.get(nasal, "n") + HARD.get(stop, stop)
    homorganic = {
        ("ங", "க"): "ng", ("ஞ", "ச"): "nj", ("ண", "ட"): "nd",
        ("ந", "த"): "ndh", ("ம", "ப"): "mb", ("ன", "ற"): "ndr", ("ந", "ற"): "ndr",
    }
    if (nasal, stop) in homorganic:
        return homorganic[(nasal, stop)]
    if nasal in ("ண", "ன") and stop == "ப":
        return NASAL_SOUND[nasal] + ("b" if is_voiced_nb_word(word) else "p")
    if (nasal, stop) == ("ன", "த") and ("தான்" in word or "தானே" in word):
        return "ndh"
    if nasal in ("ண", "ன") and stop == "க" and (word.endswith("கள்") or "கள" in word):
        return NASAL_SOUND[nasal] + "g"
    return NASAL_SOUND.get(nasal, "n") + HARD.get(stop, stop)


def transliterate_tamil_word(word: str) -> str:
    chars = list(word)
    out: list[str] = []
    prev_was_vowel = False
    is_grantha = any(ch in GRANTHA for ch in chars)
    j = 0
    end = len(chars)
    while j < end:
        c = chars[j]
        n1 = chars[j + 1] if j + 1 < end else None
        n2 = chars[j + 2] if j + 2 < end else None
        n3 = chars[j + 3] if j + 3 < end else None

        if c in VOWELS_BASE:
            out.append(VOWELS_BASE[c])
            prev_was_vowel = True
            j += 1
            continue
        if c == VIRAMA:
            j += 1
            continue
        if c == "ஃ":
            out.append("h")
            j += 1
            continue

        if is_nasal(c) and n1 == VIRAMA and is_stop(n2):
            stop_has_virama = n3 == VIRAMA
            vowel = VOWEL_SIGNS[n3] if is_vowel_sign(n3) else ("" if stop_has_virama else "a")
            fusion = get_fusion(c, n2, stop_has_virama, is_grantha, word)
            out.append(fusion + vowel)
            j += 4 if (is_vowel_sign(n3) or stop_has_virama) else 3
            prev_was_vowel = bool(vowel)
            continue

        if is_consonant(c) and n1 == VIRAMA and n2 == c:
            base = HARD.get(c) or NASAL_SOUND.get(c) or OTHER.get(c) or c
            if c == "ச":
                gem = "ch"
            elif c == "த":
                gem = "th"
            elif c == "ய":
                gem = "iy"
            else:
                gem = DOUBLED.get(c, base + base)
            vowel = VOWEL_SIGNS[n3] if is_vowel_sign(n3) else ("" if n3 == VIRAMA else "a")
            out.append(gem + vowel)
            j += 4 if (is_vowel_sign(n3) or n3 == VIRAMA) else 3
            prev_was_vowel = bool(vowel)
            continue

        if is_consonant(c):
            if is_stop(c):
                prev_ch = chars[j - 1] if j > 0 else None
                prev_prev = chars[j - 2] if j > 1 else None
                after_aaydham = prev_ch == "ஃ"
                after_vallina = prev_ch == VIRAMA and prev_prev in ("ற", "ட")
                after_semi_pulli = prev_ch == VIRAMA and prev_prev in SEMIVOWELS
                after_semi_direct = prev_ch in SEMIVOWELS and not is_vowel_sign(prev_ch) and prev_ch != VIRAMA
                if after_aaydham:
                    sound = "tr" if c == "ற" else HARD[c]
                elif after_vallina or j == 0 or is_morpheme_initial_stop(chars, j, 0) or n1 == VIRAMA:
                    sound = HARD[c]
                elif (prev_was_vowel or after_semi_pulli or after_semi_direct) and not is_grantha:
                    sound = SOFT[c]
                else:
                    sound = HARD[c]
            else:
                sound = NASAL_SOUND.get(c) or OTHER.get(c) or c

            vowel = VOWEL_SIGNS[n1] if is_vowel_sign(n1) else ("" if n1 == VIRAMA else "a")
            if c == "ய" and n1 == VIRAMA:
                sound = "i"
            out.append(sound + vowel)
            j += 2 if (is_vowel_sign(n1) or n1 == VIRAMA) else 1
            prev_was_vowel = bool(vowel)
            continue

        out.append(c)
        j += 1

    raw = "".join(out)
    return raw[:1].upper() + raw[1:] if raw else raw


def transliterate_text(text: str) -> str:
    """Transliterates only Tamil-script runs, keeping English acronyms, escapes, and format specs verbatim."""
    if not text:
        return text
    cleaned = sanitize_redundant_vallina_mei(text)
    parts: list[str] = []
    pos = 0
    for m in TOKEN_SPLIT.finditer(cleaned):
        if m.start() > pos:
            parts.append(cleaned[pos:m.start()])
        tok = m.group(0)
        if TAMIL_RANGE.search(tok):
            word = transliterate_tamil_word(tok)
            if m.start() > 0 and cleaned[m.start() - 1] == "-":
                word = word.lower()
            parts.append(word)
        else:
            parts.append(tok)
        pos = m.end()
    if pos < len(cleaned):
        parts.append(cleaned[pos:])
    return "".join(parts)


def render_xml(src_path: pathlib.Path = SRC) -> str:
    tree = ET.parse(src_path)
    root = tree.getroot()
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        '<!-- Generated by tools/gen_ta_latn.py from values-ta/strings.xml (Udukkai NavilMozhimaatri rules). -->',
        '<!-- Do not edit by hand; update values-ta/strings.xml and re-run tools/gen_ta_latn.py. -->',
        "<resources>",
    ]
    for child in root:
        if child.tag == "string":
            name = child.attrib["name"]
            val = child.text or ""
            # Preserve exact format patterns (e.g. date_format) without transliterating CLDR tokens.
            out_val = val if name in ("date_format",) else transliterate_text(val)
            lines.append(f'    <string name="{name}">{escape(out_val)}</string>')
        elif child.tag == "plurals":
            name = child.attrib["name"]
            lines.append(f'    <plurals name="{name}">')
            for item in child:
                qty = item.attrib["quantity"]
                out_val = transliterate_text(item.text or "")
                lines.append(f'        <item quantity="{qty}">{escape(out_val)}</item>')
            lines.append("    </plurals>")
    lines.append("</resources>")
    return "\n".join(lines) + "\n"


def main() -> int:
    xml_out = render_xml()
    if "--check" in sys.argv:
        if not DST.exists() or DST.read_text(encoding="utf-8") != xml_out:
            sys.stderr.write("values-b+ta+Latn/strings.xml is out of sync; run python tools/gen_ta_latn.py\n")
            return 1
        return 0
    DST.parent.mkdir(parents=True, exist_ok=True)
    DST.write_text(xml_out, encoding="utf-8", newline="\n")
    print(f"Wrote {DST.relative_to(ROOT)} ({len(xml_out.splitlines())} lines)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
