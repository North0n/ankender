"""Convert CMUdict to the offline US pronunciation asset.

Run with Python 3 from the root: python3 tools/build_ipa_dictionary.py /path/to/cmudict.dict
Source: https://github.com/cmusphinx/cmudict (see app/src/main/assets/cmudict.LICENSE).
Input SHA-256: 81917843c7f44ce2b094ac63873c2c7a4cf802040792c455ba3ca406891c3d22
"""
import gzip
from pathlib import Path
import re
import sys

PHONES = dict(
    AA="ɑː", AE="æ", AH="ʌ", AO="ɔː", AW="aʊ", AY="aɪ", EH="ɛ", ER="ɝː", EY="eɪ",
    IH="ɪ", IY="iː", OW="oʊ", OY="ɔɪ", UH="ʊ", UW="uː", B="b", CH="tʃ", D="d",
    DH="ð", F="f", G="ɡ", HH="h", JH="dʒ", K="k", L="l", M="m", N="n", NG="ŋ",
    P="p", R="r", S="s", SH="ʃ", T="t", TH="θ", V="v", W="w", Y="j", Z="z", ZH="ʒ",
    AH0="ə", ER0="ɚ", IY0="i",
)
# CMUdict puts stress on the vowel. IPA puts it before the syllable onset.
CLUSTERS = set("""
bl br dr fl fr ɡl ɡr kl kr pl pr sk sl sm sn sp st sw tr tw kw dw ɡw
θr ʃr bj kj fj ɡj hj mj nj pj vj tj dj lj sj zj θj
skr skw spl spr str stj skj spj
""".split())


def transcribe(phones):
    vowels = [i for i, p in enumerate(phones) if p[-1].isdigit()]
    symbols = [PHONES[p] if p in PHONES else PHONES[p[:-1]] for p in phones]
    if len(vowels) > 1:
        previous = -1
        for syllable, i in enumerate(vowels):
            stress = phones[i][-1]
            # CMUdict sometimes stresses adjacent syllables in compounds, or
            # marks a weak prefix immediately before primary stress.
            if stress == "2" and syllable == 0 and phones[vowels[1]].endswith("1") and phones[i] == "IH2":
                stress = "0"
            if stress == "1" and previous != -1 and phones[previous].endswith("1"):
                stress = "2"
            if stress != "0":
                start = i
                if previous < 0:
                    start = 0
                elif i > previous + 1 and symbols[i - 1] != "ŋ":
                    start -= 1
                    while start > previous + 1 and "".join(symbols[start - 1:i]) in CLUSTERS:
                        start -= 1
                symbols[start] = ("ˈ" if stress == "1" else "ˌ") + symbols[start]
            previous = i
    return "".join(symbols)


def build(source):
    entries = {}
    for line in source.read_text(encoding="utf-8").splitlines():
        word, *phones = line.partition("#")[0].split()
        word = word.partition("(")[0]
        if not re.fullmatch("[a-z]+(?:['-][a-z]+)*", word):
            continue
        ipa = transcribe(phones)
        readings = entries.setdefault(word, [])
        if ipa not in readings:
            readings.append(ipa)
    # Android asset merging transparently expands files ending in .gz.
    with open("app/src/main/assets/en_US.ipa.gzip", "wb") as out:
        with gzip.GzipFile(filename="", fileobj=out, mode="wb", mtime=0) as data:
            for word, readings in sorted(entries.items()):
                data.write(("\t".join([word, *readings]) + "\n").encode())


if __name__ == "__main__":
    build(Path(sys.argv[1]))
