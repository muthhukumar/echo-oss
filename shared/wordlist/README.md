# Word list

`source/main_en_US.combined` is the AOSP LatinIME English (US) word list with frequencies and
bigrams, Apache License 2.0 (Copyright The Android Open Source Project). Downloaded on 2026-11-26 from
https://codeberg.org/Helium314/aosp-dictionaries/raw/branch/main/wordlists/main_en_US.combined
(origin: OpenBoard v1.4.5 `dictionaries/en_wordlist.combined.gz`).

`python3 shared/wordlist/build_dict.py` produces:

- `android/ime/src/main/assets/dict/en_main.ecd`: the keyboard's binary dictionary (format in the script).
- `en_words.txt`: lowercase words used by the capture filters on Android and Mac (English ratio).
