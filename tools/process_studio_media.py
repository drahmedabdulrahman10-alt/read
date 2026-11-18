#!/usr/bin/env python3
"""Process manually produced Google AI Studio narration audio and cover images.

Reads <textId>_story.wav, <textId>_dict.wav, and <textId>_cover.{png,jpg,jpeg,webp}
from the input directory (default: tools/studio_raw/), splits audio into per-sentence
AAC .m4a clips based on sentence counts in app/src/main/assets/seed_texts.json,
scales/encodes covers to WebP (or JPEG fallback), and updates
app/src/main/assets/content/manifest.json.

Uses Python 3 standard library + ffmpeg/ffprobe on PATH only.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import statistics
import subprocess
import sys
from pathlib import Path
from typing import Any

COVER_IN_EXTENSIONS = (".png", ".jpg", ".jpeg", ".webp")
COVER_OUT_PRIORITY = (".webp", ".jpg", ".jpeg", ".png")
AUDIO_OUT_PRIORITY = (".m4a", ".wav")

# Progressive silence detection attempts: (noise_dB, min_duration_sec)
SILENCE_ATTEMPTS: list[tuple[int, float]] = [
    (-35, 0.35),
    (-35, 0.28),
    (-35, 0.20),
    (-33, 0.25),
    (-33, 0.20),
    (-30, 0.25),
    (-30, 0.20),
]

TRIM_SILENCE_MIN_DUR = 0.05
TRIM_PAD_SEC = 0.120
EDGE_EPSILON_SEC = 0.020
SHORT_SEGMENT_SEC = 0.6
MEDIAN_SPIKE_MULTIPLIER = 3.0


def run_cmd(cmd: list[str]) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        cmd,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        encoding="utf-8",
        errors="replace",
        check=False,
    )


def has_libwebp_encoder() -> bool:
    res = run_cmd(["ffmpeg", "-hide_banner", "-encoders"])
    if res.returncode != 0:
        return False
    return re.search(r"\blibwebp\b", res.stdout) is not None


def probe_duration(audio_path: Path) -> float:
    res = run_cmd(
        [
            "ffprobe",
            "-v",
            "error",
            "-show_entries",
            "format=duration",
            "-of",
            "default=noprint_wrappers=1:nokey=1",
            str(audio_path),
        ]
    )
    if res.returncode != 0:
        raise RuntimeError(f"ffprobe failed for {audio_path.name}: {res.stderr.strip()}")
    try:
        duration = float(res.stdout.strip())
    except ValueError as exc:
        raise RuntimeError(f"Invalid duration from ffprobe for {audio_path.name}: {res.stdout.strip()}") from exc
    if duration <= 0.0:
        raise RuntimeError(f"Audio duration must be positive for {audio_path.name} (got {duration})")
    return duration


def detect_silences(
    audio_path: Path,
    noise_db: int,
    min_duration: float,
    total_duration: float,
) -> list[tuple[float, float]]:
    res = run_cmd(
        [
            "ffmpeg",
            "-hide_banner",
            "-nostats",
            "-i",
            str(audio_path),
            "-af",
            f"silencedetect=noise={noise_db}dB:d={min_duration:.3f}",
            "-f",
            "null",
            "-",
        ]
    )
    if res.returncode != 0:
        raise RuntimeError(f"ffmpeg silencedetect failed for {audio_path.name}: {res.stderr.strip()}")

    silences: list[tuple[float, float]] = []
    pending_start: float | None = None

    for line in res.stderr.splitlines():
        m_start = re.search(r"silence_start:\s*([-+]?\d+(?:\.\d+)?)", line)
        if m_start:
            pending_start = max(0.0, float(m_start.group(1)))
            continue
        m_end = re.search(r"silence_end:\s*([-+]?\d+(?:\.\d+)?)", line)
        if m_end:
            end_val = min(total_duration, float(m_end.group(1)))
            start_val = pending_start if pending_start is not None else 0.0
            pending_start = None
            if end_val > start_val:
                silences.append((start_val, end_val))

    if pending_start is not None and total_duration > pending_start:
        silences.append((pending_start, total_duration))

    return silences


def choose_split_midpoints(
    silences: list[tuple[float, float]],
    expected_count: int,
    total_duration: float,
) -> list[float] | None:
    if expected_count <= 0:
        return None
    if expected_count == 1:
        return []

    needed = expected_count - 1
    internal = [
        (s, e)
        for (s, e) in silences
        if s > EDGE_EPSILON_SEC and e < (total_duration - EDGE_EPSILON_SEC) and e > s
    ]
    if len(internal) < needed:
        return None

    # Pick the N-1 longest internal silences, tie-breaking by earlier midpoint.
    longest = sorted(internal, key=lambda pair: (-(pair[1] - pair[0]), (pair[0] + pair[1]) / 2.0))[:needed]
    midpoints = sorted((s + e) / 2.0 for s, e in longest)

    boundaries = [0.0, *midpoints, total_duration]
    for idx in range(len(boundaries) - 1):
        if boundaries[idx + 1] <= boundaries[idx]:
            return None
    return midpoints


def compute_trimmed_segments(
    raw_segments: list[tuple[float, float]],
    fine_silences: list[tuple[float, float]],
) -> list[tuple[float, float]]:
    trimmed: list[tuple[float, float]] = []
    for raw_start, raw_end in raw_segments:
        t_start = raw_start
        t_end = raw_end

        for s_start, s_end in fine_silences:
            if s_start <= raw_start + EDGE_EPSILON_SEC and s_end > raw_start:
                t_start = max(t_start, min(raw_end, s_end - TRIM_PAD_SEC))
            if s_start < raw_end and s_end >= raw_end - EDGE_EPSILON_SEC:
                t_end = min(t_end, max(raw_start, s_start + TRIM_PAD_SEC))

        if t_end <= t_start:
            trimmed.append((raw_start, raw_end))
        else:
            trimmed.append((t_start, t_end))
    return trimmed


def print_segment_table(header: str, segments: list[tuple[float, float]]) -> None:
    durations = [end - start for start, end in segments]
    med = statistics.median(durations) if durations else 0.0

    print(f"  {header}")
    print(f"    {'seg':>4}  {'start':>9}  {'end':>9}  {'duration':>9}  {'status'}")
    print(f"    {'----':>4}  {'---------':>9}  {'---------':>9}  {'---------':>9}  {'------'}")
    for idx, (start, end) in enumerate(segments):
        dur = end - start
        flagged = dur < SHORT_SEGMENT_SEC or (med > 0.0 and dur > MEDIAN_SPIKE_MULTIPLIER * med)
        status = "CHECK" if flagged else ""
        print(f"    {idx:>4}  {start:>8.3f}s  {end:>8.3f}s  {dur:>8.3f}s  {status}")


def encode_m4a_segment(input_wav: Path, start: float, end: float, out_m4a: Path) -> None:
    out_m4a.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = out_m4a.parent / f".{out_m4a.stem}.{os.getpid()}.tmp.m4a"
    try:
        res = run_cmd(
            [
                "ffmpeg",
                "-y",
                "-hide_banner",
                "-loglevel",
                "error",
                "-i",
                str(input_wav),
                "-ss",
                f"{start:.6f}",
                "-to",
                f"{end:.6f}",
                "-vn",
                "-c:a",
                "aac",
                "-b:a",
                "32k",
                "-ac",
                "1",
                "-ar",
                "24000",
                str(tmp_path),
            ]
        )
        if res.returncode != 0 or not tmp_path.exists() or tmp_path.stat().st_size == 0:
            raise RuntimeError(f"ffmpeg AAC encode failed for {out_m4a.name}: {res.stderr.strip()}")
        tmp_path.replace(out_m4a)
    finally:
        if tmp_path.exists():
            tmp_path.unlink()


def process_audio_file(
    input_wav: Path,
    expected_count: int,
    prefix: str,
    out_dir: Path,
    dry_run: bool,
    silence_db: int | None = None,
    min_silence: float | None = None,
) -> bool:
    if expected_count <= 0:
        print(f"  [FAILED] {input_wav.name}: expected sentence count is {expected_count}")
        return False

    total_duration = probe_duration(input_wav)
    chosen_midpoints: list[float] | None = None
    attempts = (
        [(
            silence_db if silence_db is not None else SILENCE_ATTEMPTS[0][0],
            min_silence if min_silence is not None else SILENCE_ATTEMPTS[0][1],
        )]
        if (silence_db is not None or min_silence is not None)
        else SILENCE_ATTEMPTS
    )
    used_noise = attempts[0][0]
    used_d = attempts[0][1]

    for noise_db, min_d in attempts:
        silences = detect_silences(input_wav, noise_db, min_d, total_duration)
        midpoints = choose_split_midpoints(silences, expected_count, total_duration)
        if midpoints is not None:
            chosen_midpoints = midpoints
            used_noise = noise_db
            used_d = min_d
            break

    if chosen_midpoints is None:
        print(
            f"  [FAILED] {input_wav.name}: could not find {expected_count - 1} internal silences "
            f"to split into {expected_count} segments (retried down to d=0.20, noise=-30dB); wrote nothing."
        )
        return False

    boundaries = [0.0, *chosen_midpoints, total_duration]
    raw_segments = [(boundaries[i], boundaries[i + 1]) for i in range(expected_count)]
    fine_silences = detect_silences(input_wav, used_noise, TRIM_SILENCE_MIN_DUR, total_duration)
    trimmed_segments = compute_trimmed_segments(raw_segments, fine_silences)

    mode_tag = " [dry-run]" if dry_run else ""
    print_segment_table(
        f"{input_wav.name} -> {prefix}0..{prefix}{expected_count - 1}.m4a "
        f"(noise={used_noise}dB, d={used_d:.2f}s){mode_tag}",
        trimmed_segments,
    )

    if dry_run:
        return True

    for idx, (start, end) in enumerate(trimmed_segments):
        out_m4a = out_dir / f"{prefix}{idx}.m4a"
        encode_m4a_segment(input_wav, start, end, out_m4a)

    # Remove older .wav files and any stale higher-index .m4a files for this prefix.
    if out_dir.exists():
        for existing in list(out_dir.iterdir()):
            if not existing.is_file():
                continue
            if re.fullmatch(rf"{re.escape(prefix)}\d+\.wav", existing.name):
                existing.unlink()
                continue
            m_m4a = re.fullmatch(rf"{re.escape(prefix)}(\d+)\.m4a", existing.name)
            if m_m4a and int(m_m4a.group(1)) >= expected_count:
                existing.unlink()

    return True


def find_cover_input(in_dir: Path, text_id: str) -> Path | None:
    for ext in COVER_IN_EXTENSIONS:
        candidate = in_dir / f"{text_id}_cover{ext}"
        if candidate.is_file() and candidate.stat().st_size > 0:
            return candidate
    return None


def process_cover_file(
    input_cover: Path,
    out_dir: Path,
    use_webp: bool,
    dry_run: bool,
) -> bool:
    target_ext = ".webp" if use_webp else ".jpg"
    out_path = out_dir / f"cover{target_ext}"
    codec_label = "WebP q=72" if use_webp else "JPEG q=80 fallback"

    if dry_run:
        print(f"  [dry-run] {input_cover.name} -> {out_path.name} (max width 1280px, {codec_label})")
        return True

    out_dir.mkdir(parents=True, exist_ok=True)
    tmp_path = out_dir / f".cover.{os.getpid()}.tmp{target_ext}"
    try:
        cmd = [
            "ffmpeg",
            "-y",
            "-hide_banner",
            "-loglevel",
            "error",
            "-i",
            str(input_cover),
            "-vf",
            "scale='min(1280,iw)':-2",
        ]
        if use_webp:
            cmd.extend(["-c:v", "libwebp", "-quality", "72"])
        else:
            # ffmpeg mjpeg uses -q:v 2..31 (lower is higher quality); 5 approximates JPEG quality 80.
            cmd.extend(["-c:v", "mjpeg", "-q:v", "5"])
        cmd.extend(["-frames:v", "1", str(tmp_path)])

        res = run_cmd(cmd)
        if res.returncode != 0 or not tmp_path.exists() or tmp_path.stat().st_size == 0:
            print(f"  [FAILED] {input_cover.name}: ffmpeg cover encode failed: {res.stderr.strip()}")
            return False
        tmp_path.replace(out_path)
    finally:
        if tmp_path.exists():
            tmp_path.unlink()

    for ext in COVER_IN_EXTENSIONS:
        if ext != target_ext:
            old_cover = out_dir / f"cover{ext}"
            if old_cover.exists():
                old_cover.unlink()

    print(f"  [ok] {input_cover.name} -> {out_path.name} ({codec_label})")
    return True


def scan_text_dir_entry(text_dir: Path) -> dict[str, Any] | None:
    if not text_dir.is_dir():
        return None

    sentences_by_idx: dict[int, tuple[int, str]] = {}
    dictation_by_idx: dict[int, tuple[int, str]] = {}
    cover_choice: tuple[int, str] | None = None

    for item in sorted(text_dir.iterdir()):
        if not item.is_file() or item.stat().st_size == 0:
            continue
        m_s = re.fullmatch(r"s(\d+)(\.(?:m4a|wav))", item.name)
        if m_s:
            idx = int(m_s.group(1))
            prio = AUDIO_OUT_PRIORITY.index(m_s.group(2))
            if idx not in sentences_by_idx or prio < sentences_by_idx[idx][0]:
                sentences_by_idx[idx] = (prio, item.name)
            continue

        m_d = re.fullmatch(r"d(\d+)(\.(?:m4a|wav))", item.name)
        if m_d:
            idx = int(m_d.group(1))
            prio = AUDIO_OUT_PRIORITY.index(m_d.group(2))
            if idx not in dictation_by_idx or prio < dictation_by_idx[idx][0]:
                dictation_by_idx[idx] = (prio, item.name)
            continue

        m_c = re.fullmatch(r"cover(\.(?:webp|jpg|jpeg|png))", item.name)
        if m_c:
            prio = COVER_OUT_PRIORITY.index(m_c.group(1))
            if cover_choice is None or prio < cover_choice[0]:
                cover_choice = (prio, item.name)

    sentences = {str(idx): name for idx, (_, name) in sorted(sentences_by_idx.items())}
    dictation = {str(idx): name for idx, (_, name) in sorted(dictation_by_idx.items())}
    cover = cover_choice[1] if cover_choice is not None else None

    if not sentences and not dictation and cover is None:
        return None

    entry: dict[str, Any] = {
        "sentences": sentences,
        "dictation": dictation,
    }
    if cover is not None:
        entry["cover"] = cover
    return entry


def load_existing_manifest_texts(manifest_path: Path) -> dict[str, Any]:
    if not manifest_path.is_file():
        return {}
    try:
        data = json.loads(manifest_path.read_text(encoding="utf-8-sig"))
    except Exception:
        return {}
    if not isinstance(data, dict):
        return {}
    texts = data.get("texts")
    if not isinstance(texts, dict):
        return {}
    return {str(k): v for k, v in texts.items() if isinstance(k, str) and isinstance(v, dict)}


def write_updated_manifest(
    manifest_path: Path,
    content_root: Path,
    processed_text_ids: set[str],
) -> None:
    existing_texts = load_existing_manifest_texts(manifest_path)
    merged: dict[str, Any] = {}

    for text_id, entry in existing_texts.items():
        if text_id not in processed_text_ids:
            merged[text_id] = entry

    for text_id in sorted(processed_text_ids):
        scanned = scan_text_dir_entry(content_root / text_id)
        if scanned is not None:
            merged[text_id] = scanned

    manifest = {
        "version": 1,
        "texts": {k: merged[k] for k in sorted(merged)},
    }
    content_root.mkdir(parents=True, exist_ok=True)
    tmp_manifest = content_root / f".manifest.{os.getpid()}.tmp.json"
    try:
        tmp_manifest.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        tmp_manifest.replace(manifest_path)
    finally:
        if tmp_manifest.exists():
            tmp_manifest.unlink()


def parse_args(argv: list[str] | None = None, default_in: Path | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Split AI Studio narration WAVs and optimize cover images into bundled app assets."
    )
    parser.add_argument(
        "--in",
        dest="in_dir",
        default=str(default_in) if default_in is not None else "tools/studio_raw",
        help="Input directory containing <textId>_story.wav, <textId>_dict.wav, <textId>_cover.* (default: tools/studio_raw/)",
    )
    parser.add_argument("--only", metavar="TEXT_ID", help="Process only the specified textId")
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Analyse audio and print segment tables without writing output files",
    )
    parser.add_argument(
        "--silence-db",
        type=int,
        default=None,
        help="Optional per-run override for silence detection threshold in dB (e.g. -28 or -42)",
    )
    parser.add_argument(
        "--min-silence",
        type=float,
        default=None,
        help="Optional per-run override for minimum silence duration in seconds (e.g. 0.35)",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    repo_root = Path(__file__).resolve().parent.parent
    args = parse_args(argv, default_in=repo_root / "tools" / "studio_raw")

    if shutil.which("ffmpeg") is None or shutil.which("ffprobe") is None:
        print("Error: ffmpeg and ffprobe executables must be available on PATH.", file=sys.stderr)
        return 1

    in_dir = Path(args.in_dir)
    if not in_dir.is_dir():
        print(f"Error: input directory not found: {in_dir}", file=sys.stderr)
        return 1

    seed_path = repo_root / "app" / "src" / "main" / "assets" / "seed_texts.json"
    if not seed_path.is_file():
        print(f"Error: seed_texts.json not found at {seed_path}", file=sys.stderr)
        return 1

    with seed_path.open("r", encoding="utf-8-sig") as fh:
        seed_texts: list[dict[str, Any]] = json.load(fh)

    if args.only:
        seed_texts = [t for t in seed_texts if t.get("id") == args.only]
        if not seed_texts:
            print(f"Error: textId '{args.only}' not found in {seed_path.name}.", file=sys.stderr)
            return 1

    content_root = repo_root / "app" / "src" / "main" / "assets" / "content"
    manifest_path = content_root / "manifest.json"
    use_webp = has_libwebp_encoder()

    processed_text_ids: set[str] = set()
    failures = 0

    for item in seed_texts:
        text_id = str(item.get("id") or "").strip()
        if not text_id:
            continue

        story_wav = in_dir / f"{text_id}_story.wav"
        dict_wav = in_dir / f"{text_id}_dict.wav"
        cover_in = find_cover_input(in_dir, text_id)

        has_story = story_wav.is_file()
        has_dict = dict_wav.is_file()
        has_cover = cover_in is not None

        if not (has_story or has_dict or has_cover):
            continue

        processed_text_ids.add(text_id)
        out_dir = content_root / text_id
        story_count = len(item.get("sentences") or [])
        dict_count = len(item.get("dictationSentences") or [])

        print(f"Processing {text_id}:")
        if has_story:
            if not process_audio_file(
                story_wav,
                story_count,
                "s",
                out_dir,
                args.dry_run,
                silence_db=args.silence_db,
                min_silence=args.min_silence,
            ):
                failures += 1
        if has_dict:
            if not process_audio_file(
                dict_wav,
                dict_count,
                "d",
                out_dir,
                args.dry_run,
                silence_db=args.silence_db,
                min_silence=args.min_silence,
            ):
                failures += 1
        if has_cover and cover_in is not None:
            if not process_cover_file(cover_in, out_dir, use_webp, args.dry_run):
                failures += 1

    if not processed_text_ids:
        print("No matching studio input files found.")
        return 0

    if args.dry_run:
        print(f"[dry-run] would update manifest at {manifest_path.relative_to(repo_root).as_posix()}")
    else:
        write_updated_manifest(manifest_path, content_root, processed_text_ids)
        print(f"Updated manifest: {manifest_path.relative_to(repo_root).as_posix()}")

    return 1 if failures > 0 else 0


if __name__ == "__main__":
    raise SystemExit(main())
