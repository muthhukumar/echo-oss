#!/usr/bin/env python3
"""Build the keyboard's emoji list from Unicode's emoji-test.txt.

Input:  shared/emoji/source/emoji-test.txt (https://unicode.org/Public/emoji/latest/emoji-test.txt,
        Unicode License v3)
Output: android/ime/src/main/assets/emoji/emoji.tsv  lines "group<TAB>emoji<TAB>name"
Skin-tone variants are left out (the base emoji is kept); the keyboard hides emoji the phone
cannot draw.
"""
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
SRC = os.path.join(HERE, "source", "emoji-test.txt")
OUT = os.path.join(ROOT, "android", "ime", "src", "main", "assets", "emoji", "emoji.tsv")
SHORT = {"Smileys & Emotion": "smileys", "People & Body": "people", "Animals & Nature": "nature",
         "Food & Drink": "food", "Travel & Places": "travel", "Activities": "activities",
         "Objects": "objects", "Symbols": "symbols", "Flags": "flags"}
SKIN = re.compile(r"[\U0001F3FB-\U0001F3FF]")

rows = []
group = None
with open(SRC, encoding="utf-8") as f:
    for line in f:
        if line.startswith("# group:"):
            group = SHORT.get(line.split(":", 1)[1].strip())
            continue
        if group is None or line.startswith("#") or "; fully-qualified" not in line:
            continue
        m = re.search(r"#\s+(\S+)\s+E[\d.]+\s+(.+)$", line.strip())
        if not m:
            continue
        emoji, name = m.group(1), m.group(2)
        if SKIN.search(emoji):
            continue
        rows.append(f"{group}\t{emoji}\t{name}")
os.makedirs(os.path.dirname(OUT), exist_ok=True)
with open(OUT, "w", encoding="utf-8") as f:
    f.write("\n".join(rows) + "\n")
print(f"{len(rows)} emoji -> {os.path.relpath(OUT, ROOT)}")
