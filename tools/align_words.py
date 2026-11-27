#!/usr/bin/env python3
"""Generate per-word [startMs, endMs] timings for bundled Arabic narration clips.

Uses CTC forced alignment via TorchAudio's `MMS_FA` bundle on CPU, with Arabic
text romanized via `uroman` after stripping Arabic diacritics (tashkeel).
Updates `app/src/main/assets/content/manifest.json` in place under optional keys:
  - "words": { "<sentenceIndex>": [[startMs, endMs], ...] }
  - "dictationWords": { "<dictationSentenceIndex>": [[startMs, endMs], ...] }

It NEVER modifies, re-encodes, or touches any `.m4a` (or other audio/image) files.

Requirements (install in a separate environment once approved):
  pip install torch torchaudio uroman
  # ffmpeg on PATH is also used as a read-only fallback decoder if torchaudio
  # lacks an AAC/.m4a backend on Windows/Linux.

Usage examples:
  # Preview alignments and confidence report for a single story without writing:
  python tools/align_words.py --story level1_goal --dry-run --report

  # Align all stories in seed_texts.json and write timings into manifest.json:
  python tools/align_words.py --report

  # Align one story and update manifest.json:
  python tools/align_words.py --story level2_engineer

Word Tokenization Rule (MUST match the Android app 1-for-1):
  The reading UI (`ArabicTextUtils.tokenizeSentenceChips` in
  `app/src/main/java/com/example/domain/reading/ArabicTextUtils.kt`, used by
  `ReadingSessionScreen.kt`) splits each sentence on Unicode whitespace and keeps
  non-blank tokens:
      sentence.split(Regex("\\\\s+")).filter { it.isNotBlank() }
  In Python (`tokenize_sentence_chips` below):
      [tok for tok in re.split(r"\\s+", sentence_text) if tok.strip()]
  Across all curriculum sentences in `seed_texts.json`, every whitespace token is a
  real Arabic word (no standalone punctuation tokens), so this count also matches
  `ArabicTextUtils.tokenizeRawWords` and `tokenizeSentenceForHumanGrading`.
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any

# Ensure UTF-8 stdout/stderr on Windows terminals when printing Arabic words in --report
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8")

WHITESPACE_RE = re.compile(r"\s+")
TASHKEEL_RE = re.compile(r"[\u064B-\u065F\u0670\u06D6-\u06ED]")
TATWEEL_RE = re.compile(r"\u0640")
PUNCTUATION_RE = re.compile(r"""[.,،؛؟!:«»…“”‘’"()\[\]{}\-—–/\\]""")

LOW_CONFIDENCE_THRESHOLD = 0.45


@dataclass
class AlignedWord:
    index: int
    display_token: str
    stripped_arabic: str
    romanized: str
    start_ms: int
    end_ms: int
    score: float


def tokenize_sentence_chips(sentence_text: str) -> list[str]:
    """Exact Python mirror of `ArabicTextUtils.tokenizeSentenceChips(input)`:
    `input.split(Regex("\\\\s+")).filter { it.isNotBlank() }`.
    """
    return [tok for tok in WHITESPACE_RE.split(sentence_text) if tok.strip()]


def strip_diacritics_for_romanization(token: str) -> str:
    """Strip Arabic harakat/tashkeel, tatweel, and attached punctuation before uroman."""
    no_marks = TASHKEEL_RE.sub("", token)
    no_tatweel = TATWEEL_RE.sub("", no_marks)
    cleaned = PUNCTUATION_RE.sub("", no_tatweel).strip()
    return cleaned


def sanitize_for_mms_vocab(romanized: str, allowed_chars: set[str]) -> str:
    """Keep only characters present in the MMS_FA token dictionary (lowercase a-z and ')."""
    lowered = romanized.lower()
    # Fold curly apostrophes/glottal markers to ASCII apostrophe if supported by vocab
    lowered = lowered.replace("’", "'").replace("‘", "'").replace("ʼ", "'").replace("ʾ", "'").replace("ʿ", "'")
    filtered = "".join(ch for ch in lowered if ch in allowed_chars)
    return filtered


def decode_audio_readonly(audio_path: Path, target_sample_rate: int, torch_mod: Any, torchaudio_mod: Any) -> Any:
    """Load an audio clip read-only as a [1, num_samples] float32 CPU tensor at `target_sample_rate`.

    Never modifies `audio_path`. Tries `torchaudio.load` first, falling back to an
    in-memory `ffmpeg` PCM pipe when `.m4a` decoding is unavailable in torchaudio.
    """
    if not audio_path.is_file():
        raise FileNotFoundError(f"Missing audio file: {audio_path}")

    try:
        waveform, sr = torchaudio_mod.load(str(audio_path))
        waveform = waveform.to(dtype=torch_mod.float32, device="cpu")
        if waveform.dim() == 2 and waveform.size(0) > 1:
            waveform = waveform.mean(dim=0, keepdim=True)
        elif waveform.dim() == 1:
            waveform = waveform.unsqueeze(0)
        if sr != target_sample_rate:
            waveform = torchaudio_mod.functional.resample(waveform, sr, target_sample_rate)
        if waveform.numel() > 0:
            return waveform
    except Exception:
        pass

    cmd = [
        "ffmpeg",
        "-v",
        "error",
        "-nostdin",
        "-i",
        str(audio_path),
        "-f",
        "f32le",
        "-acodec",
        "pcm_f32le",
        "-ac",
        "1",
        "-ar",
        str(target_sample_rate),
        "pipe:1",
    ]
    proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False)
    if proc.returncode != 0 or not proc.stdout:
        err = proc.stderr.decode("utf-8", errors="replace").strip()
        raise RuntimeError(f"Failed to decode {audio_path} via torchaudio or ffmpeg: {err}")

    # Copy buffer so PyTorch receives a writable copy without warning
    pcm_bytes = bytearray(proc.stdout)
    waveform = torch_mod.frombuffer(pcm_bytes, dtype=torch_mod.float32).unsqueeze(0)
    return waveform


def resolve_asset_file(assets_root: Path, story_id: str, raw_entry: str) -> Path:
    trimmed = raw_entry.lstrip("/")
    if trimmed.startswith("content/"):
        return assets_root / trimmed
    return assets_root / "content" / story_id / trimmed


def align_sentence_clip(
    audio_path: Path,
    sentence_text: str,
    uroman_instance: Any,
    bundle: Any,
    model: Any,
    tokenizer: Any,
    aligner: Any,
    allowed_chars: set[str],
    torch_mod: Any,
    torchaudio_mod: Any,
) -> tuple[list[AlignedWord], int]:
    """Run CTC forced alignment for one sentence clip and return per-word alignments + clip duration ms."""
    tokens = tokenize_sentence_chips(sentence_text)
    if not tokens:
        raise ValueError("Sentence produced 0 tokens")

    waveform = decode_audio_readonly(audio_path, bundle.sample_rate, torch_mod, torchaudio_mod)
    total_samples = int(waveform.size(1))
    clip_duration_ms = max(1, int(round(total_samples * 1000.0 / bundle.sample_rate)))

    stripped_words: list[str] = []
    mms_words: list[str] = []
    alignable_indices: list[int] = []

    for idx, tok in enumerate(tokens):
        stripped = strip_diacritics_for_romanization(tok)
        rom = uroman_instance.romanize_string(stripped, lcode="ara") if stripped else ""
        mms_tok = sanitize_for_mms_vocab(rom, allowed_chars)
        stripped_words.append(stripped)
        if mms_tok:
            mms_words.append(mms_tok)
            alignable_indices.append(idx)
        else:
            mms_words.append("")

    if not alignable_indices:
        raise ValueError(f"No alignable characters after romanization for sentence: {sentence_text}")

    with torch_mod.inference_mode():
        emission, _ = model(waveform)
        active_mms_words = [mms_words[i] for i in alignable_indices]
        token_ids = tokenizer(active_mms_words)
        word_spans = aligner(emission[0], token_ids)

    num_frames = int(emission.size(1))
    ms_per_frame = (total_samples / max(1, num_frames)) * 1000.0 / bundle.sample_rate

    raw_bounds: list[tuple[int, int, float] | None] = [None] * len(tokens)
    for span_list, orig_idx in zip(word_spans, alignable_indices):
        if not span_list:
            continue
        start_frame = span_list[0].start
        end_frame = span_list[-1].end
        total_span_frames = sum(max(1, s.end - s.start) for s in span_list)
        weighted_score = sum(float(s.score) * max(1, s.end - s.start) for s in span_list) / total_span_frames
        start_ms = max(0, int(round(start_frame * ms_per_frame)))
        end_ms = max(start_ms + 1, int(round(end_frame * ms_per_frame)))
        raw_bounds[orig_idx] = (start_ms, end_ms, weighted_score)

    # Fill any unalignable token (if one ever occurs) and enforce strict monotonicity (start < end, monotonic)
    aligned_words: list[AlignedWord] = []
    prev_end = 0
    for idx, tok in enumerate(tokens):
        bound = raw_bounds[idx]
        if bound is None:
            start_ms = prev_end
            end_ms = start_ms + 20
            score = 0.0
        else:
            start_ms, end_ms, score = bound
            if start_ms < prev_end:
                start_ms = prev_end
            if end_ms <= start_ms:
                end_ms = start_ms + 1
        prev_end = end_ms
        aligned_words.append(
            AlignedWord(
                index=idx,
                display_token=tok,
                stripped_arabic=stripped_words[idx],
                romanized=mms_words[idx],
                start_ms=start_ms,
                end_ms=end_ms,
                score=score,
            )
        )

    return aligned_words, clip_duration_ms


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "Populate per-word [startMs, endMs] timings in manifest.json using "
            "TorchAudio MMS_FA CTC forced alignment on CPU + uroman."
        )
    )
    parser.add_argument(
        "--story",
        type=str,
        default=None,
        help="Optional story ID (e.g. level1_goal) to align only that story.",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Run alignment and validation without modifying manifest.json.",
    )
    parser.add_argument(
        "--report",
        action="store_true",
        help="Print per-sentence word counts, clip durations, and low-confidence words.",
    )
    parser.add_argument(
        "--no-dictation",
        action="store_true",
        help="Skip aligning dictation sentences under 'dictationWords'.",
    )
    parser.add_argument(
        "--low-confidence-threshold",
        type=float,
        default=LOW_CONFIDENCE_THRESHOLD,
        help=f"Confidence score threshold for --report warnings (default: {LOW_CONFIDENCE_THRESHOLD}).",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    args = build_arg_parser().parse_args(argv)

    repo_root = Path(__file__).resolve().parent.parent
    assets_root = repo_root / "app" / "src" / "main" / "assets"
    seed_path = assets_root / "seed_texts.json"
    manifest_path = assets_root / "content" / "manifest.json"

    if not seed_path.is_file():
        print(f"ERROR: seed_texts.json not found at {seed_path}", file=sys.stderr)
        return 1
    if not manifest_path.is_file():
        print(f"ERROR: manifest.json not found at {manifest_path}", file=sys.stderr)
        return 1

    seed_stories: list[dict[str, Any]] = json.loads(seed_path.read_text(encoding="utf-8"))
    manifest_data: dict[str, Any] = json.loads(manifest_path.read_text(encoding="utf-8"))
    manifest_texts: dict[str, Any] = manifest_data.setdefault("texts", {})

    stories_by_id = {entry["id"]: entry for entry in seed_stories}
    if args.story is not None:
        if args.story not in stories_by_id:
            print(
                f"ERROR: Unknown --story '{args.story}'. Available stories: {', '.join(sorted(stories_by_id))}",
                file=sys.stderr,
            )
            return 1
        target_ids = [args.story]
    else:
        target_ids = [entry["id"] for entry in seed_stories if entry["id"] in manifest_texts]

    try:
        import torch
        import torchaudio
        import uroman as ur
    except ImportError as exc:
        print(
            f"ERROR: Missing required Python dependency ({exc}).\n"
            "Install dependencies in an approved environment first:\n"
            "  pip install torch torchaudio uroman",
            file=sys.stderr,
        )
        return 2

    print("Loading uroman and TorchAudio MMS_FA model on CPU...")
    uroman_instance = ur.Uroman()
    bundle = torchaudio.pipelines.MMS_FA
    device = torch.device("cpu")
    model = bundle.get_model().to(device)
    model.eval()
    tokenizer = bundle.get_tokenizer()
    aligner = bundle.get_aligner()
    allowed_chars = set(bundle.get_dict().keys()) - {"-", "*"}

    aligned_sentence_count = 0
    aligned_dictation_count = 0
    low_conf_total = 0

    for story_id in target_ids:
        story = stories_by_id[story_id]
        manifest_entry = manifest_texts.get(story_id)
        if not isinstance(manifest_entry, dict):
            if args.report:
                print(f"[{story_id}] skipped (not present in manifest.json)")
            continue

        sentences_audio_map: dict[str, str] = manifest_entry.get("sentences") or {}
        story_words_out: dict[str, list[list[int]]] = {}

        if args.report:
            print(f"\n=== {story_id} ({story.get('title', '')}) ===")

        for s_idx, s_item in enumerate(story.get("sentences", [])):
            key = str(s_idx)
            rel_audio = sentences_audio_map.get(key)
            if not rel_audio:
                if args.report:
                    print(f"  sentence[{s_idx}]: no bundled audio entry, skipping")
                continue

            audio_path = resolve_asset_file(assets_root, story_id, rel_audio)
            aligned, dur_ms = align_sentence_clip(
                audio_path=audio_path,
                sentence_text=s_item["text"],
                uroman_instance=uroman_instance,
                bundle=bundle,
                model=model,
                tokenizer=tokenizer,
                aligner=aligner,
                allowed_chars=allowed_chars,
                torch_mod=torch,
                torchaudio_mod=torchaudio,
            )
            story_words_out[key] = [[w.start_ms, w.end_ms] for w in aligned]
            aligned_sentence_count += 1

            low_words = [w for w in aligned if w.score < args.low_confidence_threshold]
            low_conf_total += len(low_words)
            if args.report:
                mean_score = sum(w.score for w in aligned) / len(aligned)
                print(
                    f"  sentence[{s_idx}] ({audio_path.name}, {dur_ms}ms): "
                    f"{len(aligned)} words, mean_conf={mean_score:.2f}"
                )
                for lw in low_words:
                    print(
                        f"    LOW_CONF word[{lw.index}] '{lw.display_token}' "
                        f"({lw.romanized}) [{lw.start_ms}, {lw.end_ms}]ms conf={lw.score:.2f}"
                    )

        if story_words_out:
            manifest_entry["words"] = story_words_out

        if not args.no_dictation:
            dict_audio_map: dict[str, str] = manifest_entry.get("dictation") or {}
            dict_words_out: dict[str, list[list[int]]] = {}
            for d_idx, d_item in enumerate(story.get("dictationSentences", [])):
                key = str(d_idx)
                rel_audio = dict_audio_map.get(key)
                if not rel_audio:
                    continue
                audio_path = resolve_asset_file(assets_root, story_id, rel_audio)
                aligned, dur_ms = align_sentence_clip(
                    audio_path=audio_path,
                    sentence_text=d_item["text"],
                    uroman_instance=uroman_instance,
                    bundle=bundle,
                    model=model,
                    tokenizer=tokenizer,
                    aligner=aligner,
                    allowed_chars=allowed_chars,
                    torch_mod=torch,
                    torchaudio_mod=torchaudio,
                )
                dict_words_out[key] = [[w.start_ms, w.end_ms] for w in aligned]
                aligned_dictation_count += 1

                low_words = [w for w in aligned if w.score < args.low_confidence_threshold]
                low_conf_total += len(low_words)
                if args.report:
                    mean_score = sum(w.score for w in aligned) / len(aligned)
                    print(
                        f"  dictation[{d_idx}] ({audio_path.name}, {dur_ms}ms): "
                        f"{len(aligned)} words, mean_conf={mean_score:.2f}"
                    )
                    for lw in low_words:
                        print(
                            f"    LOW_CONF dict_word[{lw.index}] '{lw.display_token}' "
                            f"({lw.romanized}) [{lw.start_ms}, {lw.end_ms}]ms conf={lw.score:.2f}"
                        )

            if dict_words_out:
                manifest_entry["dictationWords"] = dict_words_out

    print(
        f"\nSummary: aligned {aligned_sentence_count} story sentences, "
        f"{aligned_dictation_count} dictation sentences, "
        f"{low_conf_total} low-confidence words (< {args.low_confidence_threshold:.2f})."
    )

    if args.dry_run:
        print("Dry run complete (--dry-run): manifest.json was NOT modified.")
    else:
        serialized = json.dumps(manifest_data, ensure_ascii=False, indent=2) + "\n"
        manifest_path.write_text(serialized, encoding="utf-8")
        print(f"Updated {manifest_path}")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
