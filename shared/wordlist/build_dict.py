#!/usr/bin/env python3
"""Build Echo's bundled dictionary from the AOSP English word list.

Input:  shared/wordlist/source/main_en_US.combined  (AOSP LatinIME word list, Apache-2.0,
        via https://codeberg.org/Helium314/aosp-dictionaries, originally OpenBoard v1.4.5)
Output: android/ime/src/main/assets/dict/en_main.ecd   binary dictionary for the keyboard engine
        shared/wordlist/en_words.txt                    plain lowercase word list for the capture
                                                        filters (Android and Mac share it)

Binary format "ECD2" (big-endian), read by engine/Dictionary.kt with bulk array copies:
  "ECD2", u32 version=2, u32 N words, u32 B bigrams, u32 T trie nodes, u32 blob bytes, u32 G swipe words
  i32[N+1] word offsets into blob, blob (UTF-8), u8[N] freq (0..255, log scale), u8[N] flags
  trie: i32[T] childStart, i32[T] childCount, i32[T] childList, u16[T] char, u8[T] max freq below,
        i32[T] first word slot (-1 if none), i32[T] word count, i32[N] word indices by node
  bigrams (CSR by first word): i32[N+1] start, i32[B] second word, u8[B] strength 1..3 (higher = likelier)
  swipe buckets by (first, last) letter: i32[677] start, i32[G] word indices

Flags: bit0 possibly offensive (never suggested), bit1 abbreviation.

Run: python3 shared/wordlist/build_dict.py
"""
import os
import re
import struct
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
SRC = os.path.join(HERE, "source", "main_en_US.combined")
OUT_BIN = os.path.join(ROOT, "android", "ime", "src", "main", "assets", "dict", "en_main.ecd")
OUT_TXT = os.path.join(HERE, "en_words.txt")

WORD_RE = re.compile(r"^[^\W\d_](?:[^\W\d_]|['\-.])*$", re.UNICODE)
MAX_BYTES = 48


def parse(path):
    words = []  # (word, freq, flags)
    bigrams = []  # (first, second, strength)
    current = None
    with open(path, encoding="utf-8") as f:
        for line in f:
            if line.startswith(" word="):
                fields = dict(kv.split("=", 1) for kv in line.strip().split(",") if "=" in kv)
                w = fields.get("word", "")
                current = None
                if fields.get("not_a_word") == "true":
                    continue
                if not WORD_RE.match(w) or len(w.encode("utf-8")) > MAX_BYTES:
                    continue
                try:
                    freq = int(fields.get("f", "0"))
                except ValueError:  # "whitelist"
                    freq = 255
                flags = 0
                if fields.get("possibly_offensive") == "true":
                    flags |= 1
                if "abbreviation" in fields.get("flags", ""):
                    flags |= 2
                words.append((w, max(0, min(255, freq)), flags))
                current = w
            elif line.startswith("  bigram=") and current is not None:
                fields = dict(kv.split("=", 1) for kv in line.strip().split(",") if "=" in kv)
                b = fields.get("bigram", "")
                try:
                    strength = int(fields.get("f", "1"))
                except ValueError:
                    strength = 3
                bigrams.append((current, b, max(1, min(3, strength))))
    return words, bigrams


ACCENTS = {}
for base, chars in {"a": "àáâäãåā", "c": "çćč", "e": "èéêëēęė", "i": "îïíīįì", "n": "ñń", "o": "ôöòóøōõ",
                    "s": "śš", "u": "ûüùúū", "y": "ÿ", "z": "žźż"}.items():
    for ch in chars:
        ACCENTS[ch] = base


def letters_only(word):
    """Same rule as GestureDecoder.lettersOnly: a-z only, accents folded, ' - . dropped."""
    out = []
    for ch in word.lower():
        c = ACCENTS.get(ch, ch)
        if "a" <= c <= "z":
            out.append(c)
        elif c in "'-.\u2019":
            continue
        else:
            return None
    return "".join(out)


def write_ecd2(ordered, pairs):
    """Words, frequencies, a ready-made trie, bigrams and swipe buckets as flat arrays (format in Dictionary.kt)."""
    n = len(ordered)
    words = [w for w, _ in ordered]
    freq = bytes(f for _, (f, _) in ordered)
    flags = bytes(fl for _, (_, fl) in ordered)
    blob = bytearray()
    offsets = [0]
    for w in words:
        blob += w.encode("utf-8")
        offsets.append(len(blob))

    # Group by lowercase key; most frequent spelling first.
    keys = {}
    for i, w in enumerate(words):
        keys.setdefault(w.lower(), []).append(i)
    uk = sorted(keys)
    words_by_node = []
    child_start, child_count, child_list, node_char, node_max, node_words, node_wcount = [], [], [], [], [], [], []

    def new_node(c):
        child_start.append(0); child_count.append(0); node_char.append(c); node_max.append(0)
        node_words.append(-1); node_wcount.append(0)
        return len(node_char) - 1

    slot = 0
    root = new_node(0)
    # Iterative build: (node, lo, hi, depth) with post-order max computation.
    import sys as _s
    _s.setrecursionlimit(10000)

    def build(node, lo, hi, depth):
        nonlocal slot
        m = 0
        if lo < hi and len(uk[lo]) == depth:
            grp = sorted(keys[uk[lo]], key=lambda i: -freq[i])
            node_words[node] = len(words_by_node)
            node_wcount[node] = len(grp)
            words_by_node.extend(grp)
            for i in grp:
                if not (flags[i] & 1):
                    m = max(m, freq[i])
            lo += 1
        groups = []
        a = lo
        while a < hi:
            c = uk[a][depth]
            b = a + 1
            while b < hi and uk[b][depth] == c:
                b += 1
            groups.append((c, a, b))
            a = b
        child_start[node] = slot
        child_count[node] = len(groups)
        base = slot
        slot += len(groups)
        child_list.extend([0] * len(groups))
        for k, (c, a, b) in enumerate(groups):
            ch = new_node(ord(c))
            child_list[base + k] = ch
            m = max(m, build(ch, a, b, depth + 1))
        node_max[node] = m
        return m

    build(root, 0, len(uk), 0)
    child_list.append(0)  # the root is nobody's child: pad so every node array has one entry per node
    assert all(c < 0x10000 for c in node_char), "non-BMP character in dictionary"

    # Bigram CSR.
    bstart = [0] * (n + 1)
    for a, _, _ in pairs:
        bstart[a + 1] += 1
    for i in range(n):
        bstart[i + 1] += bstart[i]

    # Swipe buckets: best spelling per letters-only key, bucketed by (first, last) letter.
    best = {}
    for i, w in enumerate(words):
        if flags[i] & 1 or freq[i] < 1:
            continue
        k = letters_only(w)
        if not k or len(k) < 2:
            continue
        if k not in best or freq[best[k]] < freq[i]:
            best[k] = i
    buckets = [[] for _ in range(26 * 26)]
    for k, i in sorted(best.items()):
        buckets[(ord(k[0]) - 97) * 26 + ord(k[-1]) - 97].append(i)
    gstart = [0]
    gwords = []
    for b in buckets:
        gwords.extend(b)
        gstart.append(len(gwords))

    t = len(node_char)
    def ints(a):
        return struct.pack(">%di" % len(a), *a)
    with open(OUT_BIN, "wb") as out:
        out.write(b"ECD2")
        out.write(struct.pack(">IIIIII", 2, n, len(pairs), t, len(blob), len(gwords)))
        out.write(ints(offsets)); out.write(bytes(blob)); out.write(freq); out.write(flags)
        out.write(ints(child_start)); out.write(ints(child_count)); out.write(ints(child_list))
        out.write(struct.pack(">%dH" % t, *node_char)); out.write(bytes(node_max))
        out.write(ints(node_words)); out.write(ints(node_wcount)); out.write(ints(words_by_node))
        out.write(ints(bstart)); out.write(ints([b for _, b, _ in pairs])); out.write(bytes(s for _, _, s in pairs))
        out.write(ints(gstart)); out.write(ints(gwords))


def main():
    if not os.path.exists(SRC):
        sys.exit(f"missing {SRC}; see shared/wordlist/README.md")
    words, bigrams = parse(SRC)
    # Deduplicate exact spellings, keep the highest frequency.
    best = {}
    for w, f, fl in words:
        if w not in best or best[w][0] < f:
            best[w] = (f, fl)
    ordered = sorted(best.items(), key=lambda kv: (kv[0].lower(), kv[0]))
    index = {w: i for i, (w, _) in enumerate(ordered)}
    pairs = sorted({(index[a], index[b], s) for a, b, s in bigrams if a in index and b in index})

    os.makedirs(os.path.dirname(OUT_BIN), exist_ok=True)
    write_ecd2(ordered, pairs)

    # Plain list for the English-ratio filter: lowercase, real words (freq > 0), not offensive-only.
    plain = sorted({w.lower() for w, (f, fl) in ordered if f > 0 and "." not in w})
    with open(OUT_TXT, "w", encoding="utf-8") as out:
        out.write("\n".join(plain) + "\n")

    print(f"{len(ordered)} words, {len(pairs)} bigrams -> {os.path.relpath(OUT_BIN, ROOT)} "
          f"({os.path.getsize(OUT_BIN) // 1024} KB); {len(plain)} words -> {os.path.relpath(OUT_TXT, ROOT)}")


if __name__ == "__main__":
    main()
