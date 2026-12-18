#!/usr/bin/env python3
"""Checks PhysicsToolbox/Localizable.xcstrings against the strings the compiler extracted.

Run after an xcodebuild into build/ (SWIFT_EMIT_LOC_STRINGS writes .stringsdata files):
    python3 scripts/check-strings.py
Reports keys used in code with no zh-Hans translation, catalog keys no longer used, and
translations whose format specifiers (%@, %lld, ...) differ from the key. Exits 1 on any
missing translation or specifier mismatch.
"""
import glob
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
CATALOG = ROOT / "PhysicsToolbox" / "Localizable.xcstrings"
LANG = "zh-Hans"
SPEC = re.compile(r"%(?:\d+\$)?(?:lld|ld|d|@|f|\.\d+f)")


def extracted_keys():
    pattern = str(ROOT / "build/Build/Intermediates.noindex/PhysicsToolbox.build/*/PhysicsToolbox.build/Objects-normal/*/*.stringsdata")
    files = glob.glob(pattern)
    if not files:
        sys.exit("No .stringsdata found: build the app into build/ first (see CLAUDE.md).")
    keys = set()
    for f in files:
        for table, entries in json.load(open(f)).get("tables", {}).items():
            if table == "Localizable":
                keys.update(e["key"] for e in entries)
    return keys


def specifiers(s):
    # Positional forms (%1$@) count as their plain specifier.
    return sorted(re.sub(r"\d+\$", "", m) for m in SPEC.findall(s))


def main():
    used = extracted_keys()
    strings = json.load(open(CATALOG))["strings"]
    missing, mismatched = [], []
    for key in sorted(used):
        entry = strings.get(key)
        if entry is not None and entry.get("shouldTranslate") is False:
            continue
        unit = (entry or {}).get("localizations", {}).get(LANG, {}).get("stringUnit")
        if not unit or unit.get("state") != "translated" or not unit.get("value"):
            missing.append(key)
        elif specifiers(unit["value"]) != specifiers(key):
            mismatched.append((key, unit["value"]))
    stale = sorted(set(strings) - used)

    for key in missing:
        print(f"missing {LANG}: {key!r}")
    for key, value in mismatched:
        print(f"format mismatch: {key!r} -> {value!r}")
    for key in stale:
        print(f"unused in code: {key!r}")
    print(f"{len(used)} keys in code, {len(strings)} in catalog: {len(missing)} missing, "
          f"{len(mismatched)} format mismatches, {len(stale)} unused")
    sys.exit(1 if missing or mismatched else 0)


if __name__ == "__main__":
    main()
