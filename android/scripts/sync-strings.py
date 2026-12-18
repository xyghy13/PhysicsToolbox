#!/usr/bin/env python3
"""Builds app/src/main/assets/i18n/zh-Hans.json, the Android app's Chinese strings.

Sources, in order (later ones win):
  1. ../PhysicsToolbox/Localizable.xcstrings, the iOS app's catalog: the English text is the key.
     iOS placeholders (%@, %lld, %1$@ ...) become %s / %1$s, the form Kotlin's String.format takes.
  2. i18n/android-zh-Hans.json: strings only the Android app has, or Android rewordings.

Run from android/:  python3 scripts/sync-strings.py
The unit test StringsTest fails when a string used in code has no translation.
"""
import json
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
ANDROID = os.path.dirname(HERE)
CATALOG = os.path.join(ANDROID, "..", "PhysicsToolbox", "Localizable.xcstrings")
EXTRA = os.path.join(ANDROID, "i18n", "android-zh-Hans.json")
OUT = os.path.join(ANDROID, "app", "src", "main", "assets", "i18n", "zh-Hans.json")

PLACEHOLDER = re.compile(r"%(\d+\$)?(@|lld|ld|d|lf|f|\.\d+f)")


def convert(text: str) -> str:
    return PLACEHOLDER.sub(lambda m: "%" + (m.group(1) or "") + "s", text)


def chinese(entry: dict):
    zh = entry.get("localizations", {}).get("zh-Hans")
    if not zh:
        return None
    unit = zh.get("stringUnit")
    if unit:
        return unit.get("value")
    plural = zh.get("variations", {}).get("plural", {})
    for form in ("other", "one"):
        if form in plural:
            return plural[form]["stringUnit"]["value"]
    return None


def main():
    strings = {}
    with open(CATALOG, encoding="utf-8") as f:
        catalog = json.load(f)["strings"]
    for key, entry in catalog.items():
        value = chinese(entry)
        if value is not None:
            strings[convert(key)] = convert(value)
    with open(EXTRA, encoding="utf-8") as f:
        extra = json.load(f)
    strings.update(extra)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(dict(sorted(strings.items())), f, ensure_ascii=False, indent=1)
        f.write("\n")
    print(f"{len(strings)} strings ({len(extra)} Android-only) -> {os.path.relpath(OUT, ANDROID)}")


if __name__ == "__main__":
    main()
