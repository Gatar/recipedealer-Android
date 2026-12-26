#!/usr/bin/env python3
"""Checks the app's translations against the British English default (app/src/main/res/values/strings.xml).

For every values-<qualifier>/strings.xml: missing and extra keys, placeholders (%1$s, %d, %%) that differ from the
English text, plural items with quantities the language does not use (CLDR), apostrophes / quotes that would break
aapt, words mixing Latin and Cyrillic letters, and texts left in English. values-en-rUS is partial (only the American spellings); values-en-rGB repeats values/ for exactly those keys.

Usage: scripts/check-translations.py [qualifier …]   (no argument: every language folder)
       scripts/check-translations.py --missing <qualifier>   (prints only the missing keys, one per line)
Exit code 1 when a problem is found.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

RES = Path(__file__).resolve().parent.parent / "app/src/main/res"
PARTIAL = {"en-rUS", "en-rGB"}
# Correct translations that happen to equal the English text; not counted as "identical to English".
SAME_WORD = {"da": {"send", "feedback_send", "feedback_menu", "feedback_title"}}
PLACEHOLDER = re.compile(r"%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfx%]")
# CLDR plural categories Android uses per language (integers); "other" is always required.
PLURALS = {
    "pl": {"one", "few", "many", "other"}, "cs": {"one", "few", "many", "other"}, "sk": {"one", "few", "many", "other"},
    "uk": {"one", "few", "many", "other"}, "be": {"one", "few", "many", "other"}, "lt": {"one", "few", "many", "other"},
    "ru": {"one", "few", "many", "other"}, "hr": {"one", "few", "other"}, "sr": {"one", "few", "other"},
    "ro": {"one", "few", "other"}, "lv": {"zero", "one", "other"}, "ar": {"zero", "one", "two", "few", "many", "other"},
    "cy": {"zero", "one", "two", "few", "many", "other"}, "fr": {"one", "many", "other"}, "es": {"one", "many", "other"},
    "it": {"one", "many", "other"}, "pt": {"one", "many", "other"},
    "zh-rCN": {"other"}, "ja": {"other"}, "ko": {"other"}, "th": {"other"}, "vi": {"other"}, "ms": {"other"},
    "in": {"other"}, "id": {"other"}, "ky": {"one", "other"}, "tg": {"one", "other"},
}
DEFAULT_PLURALS = {"one", "other"}


def load(path):
    root = ET.parse(path).getroot()
    out = {}
    for el in root:
        name = el.get("name")
        if el.tag == "string":
            if el.get("translatable") == "false":
                continue
            out[name] = ("string", "".join(el.itertext()))
        elif el.tag == "plurals":
            out[name] = ("plurals", {i.get("quantity"): "".join(i.itertext()) for i in el})
    return out


def placeholders(text):
    return sorted(p for p in PLACEHOLDER.findall(text) if p != "%%") + (["%%"] if "%%" in text else [])


MIXED = re.compile(r"\b(?=\w*[A-Za-z])(?=\w*[\u0400-\u04FF])\w+\b")


def mixed_script(text):
    """Words mixing Latin and Cyrillic letters (a Latin 'i' or 'e' typed inside a Cyrillic word)."""
    return MIXED.findall(re.sub(r"\\[nt]", " ", text))


def unescaped(text):
    # an apostrophe or double quote must be escaped (\' \") in Android string resources
    return re.search(r"(?<!\\)['\"]", text) is not None


def check(qualifier, base, missing_only=False):
    path = RES / f"values-{qualifier}" / "strings.xml"
    if not path.exists():
        print(f"{qualifier}: no file {path.relative_to(RES.parent.parent.parent)}")
        return 1
    try:
        tr = load(path)
    except ET.ParseError as e:
        print(f"{qualifier}: XML error: {e}")
        return 1
    missing = [k for k in base if k not in tr]
    if missing_only:
        print("\n".join(missing))
        return 0
    problems = []
    if qualifier not in PARTIAL and missing:
        problems.append(f"missing {len(missing)}: {', '.join(missing[:20])}{' …' if len(missing) > 20 else ''}")
    extra = [k for k in tr if k not in base]
    if extra:
        problems.append(f"extra (not in values/): {', '.join(extra)}")
    lang = qualifier.split("-")[0]
    allowed = PLURALS.get(qualifier, PLURALS.get(lang, DEFAULT_PLURALS))
    same = 0
    for key, (kind, value) in tr.items():
        if key not in base:
            continue
        bkind, bvalue = base[key]
        if kind != bkind:
            problems.append(f"{key}: {kind} instead of {bkind}")
            continue
        if kind == "string":
            texts = {"": value}
            want = placeholders(bvalue)
            if (value.strip() == bvalue.strip() and re.search(r"[A-Za-z]{4}", value)) and key not in SAME_WORD.get(qualifier, ()):
                same += 1
        else:
            texts = value
            want = placeholders(bvalue["other"])
            if "other" not in value:
                problems.append(f"{key}: plural without 'other'")
            bad = set(value) - allowed
            if bad:
                problems.append(f"{key}: plural quantities {sorted(bad)} not used in '{lang}' (allowed {sorted(allowed)})")
        for q, text in texts.items():
            got = placeholders(text)
            # a plural item may drop the number (e.g. "one" written as a word); the others must keep every placeholder
            if got != want and not (kind == "plurals" and q in ("zero", "one", "two") and set(got) <= set(want)):
                problems.append(f"{key}{'[' + q + ']' if q else ''}: placeholders {got} instead of {want}")
            if mixed_script(text):
                problems.append(f"{key}{'[' + q + ']' if q else ''}: Latin and Cyrillic letters in one word: {mixed_script(text)}")
            if unescaped(text):
                problems.append(f"{key}{'[' + q + ']' if q else ''}: unescaped ' or \"")
    if qualifier not in PARTIAL and lang != "en" and same > 15:
        problems.append(f"{same} texts identical to English (untranslated?)")
    if qualifier == "en-rGB":
        # must repeat values/ for exactly the keys values-en-rUS overrides
        us = load(RES / "values-en-rUS" / "strings.xml")
        if set(us) != set(tr):
            problems.append(f"keys differ from values-en-rUS: {sorted(set(us) ^ set(tr))}")
        problems += [f"{k}: differs from values/" for k in tr if k in base and tr[k] != base[k]]
    for p in problems:
        print(f"{qualifier}: {p}")
    if not problems:
        print(f"{qualifier}: OK ({len(tr)} texts)")
    return 1 if problems else 0


def main():
    args = sys.argv[1:]
    base = load(RES / "values" / "strings.xml")
    if args[:1] == ["--missing"]:
        return check(args[1], base, missing_only=True)
    qualifiers = args or sorted(p.name[len("values-"):] for p in RES.glob("values-*")
                                if (p / "strings.xml").exists() and not re.search(r"-v\d+$|night|land", p.name))
    return 1 if sum(check(q, base) for q in qualifiers) else 0


if __name__ == "__main__":
    sys.exit(main())
