#!/usr/bin/env python3
"""Validate app/src/main/assets/seed_texts.json against curriculum and schema specs.

Uses Python 3 standard library only. Exits 0 on success, 1 on any validation error.
"""

import json
import re
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")

EXISTING_REVIEWED = {"level1_goal", "level2_engineer", "level3_desert"}
EXISTING_UNREVIEWED = {"level1_cycling", "level2_robot", "level3_valley"}
EXISTING_IDS = EXISTING_REVIEWED | EXISTING_UNREVIEWED

TOP_KEYS = {
    "id",
    "level",
    "title",
    "topic",
    "reviewed",
    "language",
    "direction",
    "sentences",
    "questions",
    "dictationSentences",
}
SENTENCE_KEYS = {"id", "text"}
QUESTION_KEYS = {"question", "options", "correctIndex"}
DICTATION_KEYS = {"text", "reviewed"}

AR_LETTER_RE = re.compile(r"[\u0621-\u064A\u0671]")
TASHKEEL_RE = re.compile(r"[\u064B-\u065F\u0670]")
TANWEEN_RE = re.compile(r"[\u064B-\u064D]")
PUNCT_RE = re.compile(r"[.,،؛؟!:«»\"'()\-—–]")

SUN_LETTERS = set("تثدذرزسشصضطظلن")
HAMZA_FORMS = set("أإؤئءآ")
HARAKAT = set("\u064B\u064C\u064D\u064E\u064F\u0650\u0652\u0670")
SHADDA = "\u0651"
ALL_DIACRITICS = HARAKAT | {SHADDA}
AR_LETTERS = set("ءآأؤإئابةتثجحخدذرزسشصضطظعغفقكلمنهوىيٱ")


def strip_diacritics_and_punct(word: str) -> str:
    return PUNCT_RE.sub("", TASHKEEL_RE.sub("", word)).strip()


def check_letter_level_tashkeel(word: str, label: str, errors: list[str]) -> None:
    clean = PUNCT_RE.sub("", word)
    if not clean:
        return
    clusters: list[tuple[str, str]] = []
    for ch in clean:
        if ch in AR_LETTERS:
            clusters.append((ch, ""))
        elif ch in ALL_DIACRITICS:
            if not clusters:
                errors.append(f"{label}: orphan diacritic in '{word}'")
            else:
                clusters[-1] = (clusters[-1][0], clusters[-1][1] + ch)

    for idx, (ch, marks) in enumerate(clusters):
        if SHADDA in marks:
            rest = marks.replace(SHADDA, "", 1)
            if len(rest) != 1 or rest not in HARAKAT or "\u0652" in rest:
                errors.append(f"{label}: invalid shadda marks on '{ch}' in '{word}'")
        elif len(marks) > 1:
            errors.append(f"{label}: multiple vowels without shadda on '{ch}' in '{word}'")

        if marks or ch == "آ":
            continue
        if ch == "ا":
            if idx == 0:
                continue
            if idx == 1 and clusters[0][0] in "بوفكل":
                continue
            if idx == 2 and clusters[0][0] in "وف" and clusters[1][0] in "بكل":
                continue
            if idx == 2 and clusters[0][0] == "ا" and clusters[1][0] == "ل":
                continue
            prev_ch, prev_marks = clusters[idx - 1]
            if "\u064E" in prev_marks or "\u064B" in prev_marks:
                continue
            if idx == len(clusters) - 1 and prev_ch == "و" and prev_marks == "" and idx >= 2 and "\u064F" in clusters[idx - 2][1]:
                continue
        if ch == "ل":
            if idx >= 1 and clusters[idx - 1][0] == "ا" and clusters[idx - 1][1] == "":
                if idx == 1 or (idx == 2 and clusters[0][0] in "بوفك"):
                    continue
            if idx + 1 < len(clusters) and SHADDA in clusters[idx + 1][1] and idx >= 1 and clusters[idx - 1][0] == "ل":
                continue
        if ch == "و" and idx >= 1 and "\u064F" in clusters[idx - 1][1]:
            continue
        if ch == "ي" and idx >= 1 and "\u0650" in clusters[idx - 1][1]:
            continue
        if ch == "ى" and idx >= 1 and ("\u064E" in clusters[idx - 1][1] or "\u064B" in clusters[idx - 1][1]):
            continue
        errors.append(f"{label}: unvocalized letter '{ch}' in '{word}'")


def check_level_dictation_traps(level: int, dict_texts: list[str], errors: list[str]) -> None:
    raw_words = [w for sent in dict_texts for w in sent.split()]
    bare_words = [strip_diacritics_and_punct(w) for w in raw_words if strip_diacritics_and_punct(w)]
    joined_bare = " ".join(bare_words)

    has_ta_marbuta = any(w.endswith("ة") for w in bare_words)
    has_final_ha = any(w.endswith("ه") for w in bare_words)
    has_final_ta = any(w.endswith("ت") for w in bare_words)
    has_hamza_alif = any(c in joined_bare for c in ("أ", "إ"))
    has_hamza_waw = "ؤ" in joined_bare
    has_hamza_ya = "ئ" in joined_bare
    has_hamza_line = "ء" in joined_bare
    has_maqsura = any(w.endswith("ى") for w in bare_words)
    has_final_ya = any(w.endswith("ي") for w in bare_words)
    if level in (1, 2):
        has_tanween_fath_alif = any("\u064B" in rw and strip_diacritics_and_punct(rw).endswith("ا") for rw in raw_words)
    else:
        # Unvocalized indefinite accusative nouns/adverbs ending in tanween alif (excluding الـ/وا/ما/لا/ها/نا)
        has_tanween_fath_alif = any(
            len(w) >= 4
            and w.endswith("ا")
            and not w.startswith("ال")
            and not w.endswith(("وا", "ها", "نا", "ما"))
            for w in bare_words
        )
    has_shamsiyya = any(
        (w.startswith("ال") and len(w) >= 3 and w[2] in SUN_LETTERS)
        or (len(w) >= 4 and w[0] in "بوفكل" and w[1:3] == "ال" and w[3] in SUN_LETTERS)
        for w in bare_words
    )
    has_madd = any(len(w) >= 4 and any(m in w[1:-1] for m in "اوي") for w in bare_words)
    has_waw_jamaa = any(w.endswith("وا") and len(w) >= 4 for w in bare_words)
    has_seen_sad = ("س" in joined_bare) and ("ص" in joined_bare)
    has_ta_taa = ("ت" in joined_bare) and ("ط" in joined_bare)
    has_dhal_zay_za = all(c in joined_bare for c in ("ذ", "ز", "ظ"))

    checks = {
        "ة/ه": has_ta_marbuta and has_final_ha,
        "ة/ت": has_ta_marbuta and has_final_ta,
        "hamza on alif": has_hamza_alif,
        "hamza on waw": has_hamza_waw,
        "hamza on ya": has_hamza_ya,
        "hamza on line": has_hamza_line,
        "ى/ي": has_maqsura and has_final_ya,
        "tanween fath alif": has_tanween_fath_alif,
        "ال الشمسية": has_shamsiyya,
        "madd": has_madd,
        "واو الجماعة": has_waw_jamaa,
        "similar sounds س/ص": has_seen_sad,
        "similar sounds ت/ط": has_ta_taa,
        "similar sounds ذ/ز/ظ": has_dhal_zay_za,
    }
    for cat, ok in checks.items():
        if not ok:
            errors.append(f"Level {level} dictation missing spelling trap category: {cat}")


def main() -> int:
    repo_root = Path(__file__).resolve().parent.parent
    seed_path = repo_root / "app" / "src" / "main" / "assets" / "seed_texts.json"
    data = json.loads(seed_path.read_text(encoding="utf-8"))

    errors: list[str] = []
    if not isinstance(data, list) or len(data) != 30:
        errors.append(f"Expected 30 texts total, got {len(data) if isinstance(data, list) else type(data).__name__}")
        print("\n".join(errors), file=sys.stderr)
        return 1

    seen_ids: set[str] = set()
    seen_sentence_ids: set[str] = set()
    by_level: dict[int, list[dict]] = {lvl: [] for lvl in range(1, 6)}

    for idx, entry in enumerate(data):
        if not isinstance(entry, dict) or set(entry.keys()) != TOP_KEYS:
            errors.append(f"Entry #{idx}: schema keys mismatch: {set(entry.keys()) if isinstance(entry, dict) else entry}")
            continue

        tid = entry["id"]
        lvl = entry["level"]
        is_existing = tid in EXISTING_IDS

        if tid in seen_ids:
            errors.append(f"Duplicate text id: {tid}")
        seen_ids.add(tid)

        if lvl not in by_level:
            errors.append(f"{tid}: invalid level {lvl}")
            continue
        by_level[lvl].append(entry)

        if not re.fullmatch(rf"level{lvl}_[a-z][a-z0-9_]*", tid):
            errors.append(f"{tid}: id must match level{lvl}_<english_slug>")
        if entry["language"] != "ar" or entry["direction"] != "rtl":
            errors.append(f"{tid}: language/direction must be ar/rtl")
        if not isinstance(entry["title"], str) or not entry["title"].strip():
            errors.append(f"{tid}: empty title")
        if not isinstance(entry["topic"], str) or not entry["topic"].strip():
            errors.append(f"{tid}: empty topic")
        if not isinstance(entry["reviewed"], bool):
            errors.append(f"{tid}: reviewed must be bool")

        if tid in EXISTING_REVIEWED and entry["reviewed"] is not True:
            errors.append(f"{tid}: existing reviewed text must stay reviewed=True")
        if not is_existing and entry["reviewed"] is not False:
            errors.append(f"{tid}: new text must have reviewed=False")

        # Sentences check
        sentences = entry["sentences"]
        if not isinstance(sentences, list) or not sentences:
            errors.append(f"{tid}: sentences must be non-empty list")
            continue

        sc = len(sentences)
        if lvl == 1 and not (4 <= sc <= 5):
            errors.append(f"{tid}: level 1 requires 4-5 sentences, got {sc}")
        elif lvl == 2 and (not is_existing) and sc != 5:
            errors.append(f"{tid}: level 2 new text requires 5 sentences, got {sc}")
        elif lvl == 3 and (not is_existing) and not (5 <= sc <= 6):
            errors.append(f"{tid}: level 3 new text requires 5-6 sentences, got {sc}")
        elif lvl == 4 and not (6 <= sc <= 7):
            errors.append(f"{tid}: level 4 requires 6-7 sentences, got {sc}")
        elif lvl == 5 and not (6 <= sc <= 8):
            errors.append(f"{tid}: level 5 requires 6-8 sentences, got {sc}")

        ar_words_total = 0
        ar_words_tashkeel = 0

        for s in sentences:
            if not isinstance(s, dict) or set(s.keys()) != SENTENCE_KEYS:
                errors.append(f"{tid}: invalid sentence schema {s}")
                continue
            sid, stext = s["id"], s["text"]
            if not isinstance(sid, str) or not sid.strip() or sid in seen_sentence_ids:
                errors.append(f"{tid}: duplicate or empty sentence id '{sid}'")
            seen_sentence_ids.add(sid)

            words = stext.split()
            wc = len(words)
            if not is_existing:
                if lvl == 1 and not (3 <= wc <= 5):
                    errors.append(f"{tid}.{sid}: level 1 sentence must have 3-5 words, got {wc}")
                elif lvl == 2 and not (5 <= wc <= 8):
                    errors.append(f"{tid}.{sid}: level 2 sentence must have 5-8 words, got {wc}")

            for w in words:
                if AR_LETTER_RE.search(w):
                    ar_words_total += 1
                    if TASHKEEL_RE.search(w):
                        ar_words_tashkeel += 1
                    elif lvl in (1, 2):
                        errors.append(f"{tid}.{sid}: word missing tashkeel in level {lvl}: '{w}'")
                    if lvl in (1, 2) and not is_existing:
                        check_letter_level_tashkeel(w, f"{tid}.{sid}", errors)

        if lvl == 2:
            full_reading = " ".join(s["text"] for s in sentences)
            bare_reading_words = [strip_diacritics_and_punct(w) for w in full_reading.split()]
            if SHADDA not in full_reading:
                errors.append(f"{tid}: level 2 reading must include shadda")
            if not TANWEEN_RE.search(full_reading):
                errors.append(f"{tid}: level 2 reading must include tanween")
            if not is_existing and len({c for c in full_reading if c in HAMZA_FORMS}) < 2:
                errors.append(f"{tid}: level 2 reading must include multiple hamza forms")
            has_sun = any(
                (w.startswith("ال") and len(w) >= 3 and w[2] in SUN_LETTERS)
                or (len(w) >= 4 and w[0] in "بوفكل" and w[1:3] == "ال" and w[3] in SUN_LETTERS)
                or w.startswith("لل")
                for w in bare_reading_words
            )
            if not has_sun:
                errors.append(f"{tid}: level 2 reading must include ال الشمسية")

        if lvl in (3, 4):
            ratio = ar_words_tashkeel / max(ar_words_total, 1)
            if ratio > 0.20:
                errors.append(f"{tid}: level {lvl} reading has too much tashkeel ({ar_words_tashkeel}/{ar_words_total})")
        elif lvl == 5:
            if ar_words_tashkeel != 0:
                errors.append(f"{tid}: level 5 reading must have NO tashkeel, found {ar_words_tashkeel} diacritised words")

        # Questions check
        questions = entry["questions"]
        if not isinstance(questions, list) or len(questions) != 2:
            errors.append(f"{tid}: expected 2 questions, got {len(questions) if isinstance(questions, list) else questions}")
        else:
            for qi, q in enumerate(questions):
                if not isinstance(q, dict) or set(q.keys()) != QUESTION_KEYS:
                    errors.append(f"{tid}.q{qi}: invalid question schema")
                    continue
                opts = q["options"]
                ci = q["correctIndex"]
                if not isinstance(q["question"], str) or not q["question"].strip():
                    errors.append(f"{tid}.q{qi}: empty question text")
                if not isinstance(opts, list) or len(opts) != 3 or len(set(opts)) != 3 or any(not isinstance(o, str) or not o.strip() for o in opts):
                    errors.append(f"{tid}.q{qi}: options must be 3 distinct non-empty strings")
                if type(ci) is not int or not (0 <= ci < 3):
                    errors.append(f"{tid}.q{qi}: correctIndex out of range: {ci}")
                for qtext_label, qtext in [("q", q["question"]), *((f"opt{oi}", o) for oi, o in enumerate(opts))]:
                    if lvl in (1, 2):
                        for w in qtext.split():
                            if AR_LETTER_RE.search(w) and not TASHKEEL_RE.search(w):
                                errors.append(f"{tid}.q{qi}.{qtext_label}: word missing tashkeel: '{w}'")
                            if not is_existing:
                                check_letter_level_tashkeel(w, f"{tid}.q{qi}.{qtext_label}", errors)
                    elif lvl == 5 and TASHKEEL_RE.search(qtext):
                        errors.append(f"{tid}.q{qi}.{qtext_label}: level 5 question/option must have NO tashkeel")

        # Dictation sentences check
        dict_sents = entry["dictationSentences"]
        expected_dc = 4 if tid == "level1_goal" else 3
        if not isinstance(dict_sents, list) or len(dict_sents) != expected_dc:
            errors.append(f"{tid}: expected {expected_dc} dictationSentences, got {len(dict_sents) if isinstance(dict_sents, list) else dict_sents}")
        else:
            for di, ds in enumerate(dict_sents):
                if not isinstance(ds, dict) or set(ds.keys()) != DICTATION_KEYS:
                    errors.append(f"{tid}.d{di}: invalid dictation schema")
                    continue
                if not isinstance(ds["text"], str) or not ds["text"].strip() or not isinstance(ds["reviewed"], bool):
                    errors.append(f"{tid}.d{di}: invalid dictation text/reviewed")
                    continue
                if not is_existing and ds["reviewed"] is not False:
                    errors.append(f"{tid}.d{di}: new dictation sentence must have reviewed=False")
                d_words = ds["text"].split()
                if lvl in (1, 2):
                    for w in d_words:
                        if AR_LETTER_RE.search(w) and not TASHKEEL_RE.search(w):
                            errors.append(f"{tid}.d{di}: dictation word missing tashkeel in level {lvl}: '{w}'")
                        if not is_existing:
                            check_letter_level_tashkeel(w, f"{tid}.d{di}", errors)
                else:
                    if TASHKEEL_RE.search(ds["text"]):
                        errors.append(f"{tid}.d{di}: dictation in level {lvl} must have NO tashkeel")

    missing_existing = EXISTING_IDS - seen_ids
    if missing_existing:
        errors.append(f"Missing existing texts: {sorted(missing_existing)}")

    for lvl in range(1, 6):
        items = by_level[lvl]
        if len(items) != 6:
            errors.append(f"Level {lvl}: expected 6 texts, got {len(items)}")
        indices_used = {q["correctIndex"] for it in items for q in it["questions"]}
        if len(indices_used) < 2:
            errors.append(f"Level {lvl}: correctIndex does not vary: {indices_used}")
        dict_texts = [ds["text"] for it in items for ds in it["dictationSentences"]]
        check_level_dictation_traps(lvl, dict_texts, errors)

    if errors:
        print(f"VALIDATION FAILED ({len(errors)} error(s)):", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    reviewed_count = sum(1 for t in data if t["reviewed"])
    unreviewed_count = sum(1 for t in data if not t["reviewed"])
    print(
        f"OK: {len(data)} texts validated across 5 levels "
        f"({', '.join(f'L{k}={len(v)}' for k, v in by_level.items())}); "
        f"reviewed={reviewed_count}, unreviewed={unreviewed_count}; "
        f"unique sentence ids={len(seen_sentence_ids)}; "
        f"all schema, tashkeel, word/sentence count, and dictation trap checks passed."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
