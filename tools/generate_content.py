#!/usr/bin/env python3
"""Generate bundled narration WAVs and story cover illustrations from seed_texts.json.

Uses Python 3 standard library only and reads GEMINI_API_KEY exclusively from
the environment. Never prints, logs, or writes the API key.
"""

import argparse
import base64
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import wave
from pathlib import Path
from typing import Any

# Copied defaults from app/src/main/java/com/example/domain/model/DomainModels.kt (GeminiModelsConfig)
DEFAULT_IMAGE_MODEL = "gemini-nano-banana-2.1"
DEFAULT_TTS_MODEL = "gemini-3.8-flash-tts"
DEFAULT_TTS_VOICE = "Vindemiatrix"

BASE_MODELS_URL = "https://generativelanguage.googleapis.com/v1beta/models"
READING_TTS_STYLE = "calm, clear, and steady"
DICTATION_TTS_STYLE = "calm, clear, and slow, with deliberate pauses for dictation"
COVER_EXTENSIONS = (".webp", ".png", ".jpg", ".jpeg")


def clean_model_id(model_id: str) -> str:
    cleaned = model_id.strip()
    if cleaned.startswith("models/"):
        cleaned = cleaned[len("models/") :]
    return cleaned


def supports_speech_metadata(model_id: str) -> bool:
    clean = clean_model_id(model_id).lower()
    return not clean.startswith("gemini-2.") and not clean.startswith("gemini-3.1-")


def build_tts_request_body(text: str, model_id: str, voice_name: str, style: str) -> dict[str, Any]:
    effective_voice = voice_name.strip() or DEFAULT_TTS_VOICE
    text_part: dict[str, Any] = {"text": text}
    if supports_speech_metadata(model_id) and style.strip():
        text_part["speechMetadata"] = {"style": style.strip()}

    if effective_voice.startswith("voice_") or effective_voice.startswith("voicekey_"):
        voice_config: dict[str, Any] = {"voice": effective_voice}
    else:
        voice_config = {"prebuiltVoiceConfig": {"voiceName": effective_voice}}

    return {
        "contents": [
            {
                "role": "user",
                "parts": [text_part],
            }
        ],
        "generationConfig": {
            "responseModalities": ["AUDIO"],
            "speechConfig": {"voiceConfig": voice_config},
        },
    }


def build_image_request(title: str, full_text: str, model_id: str) -> tuple[str, dict[str, Any], bool]:
    clean = clean_model_id(model_id)
    prompt = (
        f'Flat, calm, modern editorial illustration suitable for teenagers '
        f'depicting the Arabic story "{title}": {full_text}. '
        f"Warm cream, cobalt blue, and muted terracotta palette. "
        f"Strictly no text, no letters, no Arabic or English words inside the image."
    )
    if clean.lower().startswith("imagen"):
        url = f"{BASE_MODELS_URL}/{clean}:predict"
        body: dict[str, Any] = {
            "instances": [{"prompt": prompt}],
            "parameters": {"sampleCount": 1, "aspectRatio": "16:9"},
        }
        return url, body, True

    url = f"{BASE_MODELS_URL}/{clean}:generateContent"
    body = {
        "contents": [{"parts": [{"text": prompt}]}],
        "generationConfig": {
            "responseModalities": ["TEXT", "IMAGE"],
            "imageConfig": {"aspectRatio": "16:9"},
        },
    }
    return url, body, False


def post_json_with_retry(
    url: str,
    api_key: str,
    payload: dict[str, Any],
    max_tries: int = 3,
    timeout_sec: int = 90,
) -> dict[str, Any]:
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    last_error: Exception | None = None

    for attempt in range(1, max_tries + 1):
        req = urllib.request.Request(
            url=url,
            data=data,
            method="POST",
            headers={
                "Content-Type": "application/json; charset=utf-8",
                "x-goog-api-key": api_key,
            },
        )
        try:
            with urllib.request.urlopen(req, timeout=timeout_sec) as resp:
                raw = resp.read().decode("utf-8")
                return json.loads(raw)
        except urllib.error.HTTPError as err:
            status = err.code
            try:
                err_body = err.read().decode("utf-8", errors="replace")[:300]
            except Exception:
                err_body = ""
            last_error = RuntimeError(f"HTTP {status}: {err_body}".strip())
            if status in (429, 500, 502, 503, 504) and attempt < max_tries:
                delay = 2 ** attempt
                print(f"  retrying in {delay}s after HTTP {status} (attempt {attempt}/{max_tries})...")
                time.sleep(delay)
                continue
            raise last_error
        except (urllib.error.URLError, TimeoutError, OSError) as err:
            last_error = RuntimeError(f"Network error: {err}")
            if attempt < max_tries:
                delay = 2 ** attempt
                print(f"  retrying in {delay}s after network error (attempt {attempt}/{max_tries})...")
                time.sleep(delay)
                continue
            raise last_error

    assert last_error is not None
    raise last_error


def find_inline_data_part(response_json: dict[str, Any], mime_prefix: str) -> dict[str, Any] | None:
    candidates = response_json.get("candidates") or []
    if not candidates:
        return None
    parts = (candidates[0].get("content") or {}).get("parts") or []
    for part in parts:
        inline = part.get("inlineData")
        if not isinstance(inline, dict):
            continue
        mime = str(inline.get("mimeType") or "").lower()
        if mime.startswith(mime_prefix):
            return inline
    return None


def is_riff_wav(audio_bytes: bytes) -> bool:
    return len(audio_bytes) >= 12 and audio_bytes[:4] == b"RIFF" and audio_bytes[8:12] == b"WAVE"


def parse_sample_rate(mime_type: str, default_rate: int = 24000) -> int:
    match = re.search(r"rate=(\d+)", mime_type)
    if match:
        try:
            rate = int(match.group(1))
            if 8000 <= rate <= 192000:
                return rate
        except ValueError:
            pass
    return default_rate


def write_wav_file(out_path: Path, audio_bytes: bytes, mime_type: str) -> None:
    out_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = out_path.with_suffix(f".wav.{os.getpid()}.tmp")
    try:
        if "wav" in mime_type.lower() or is_riff_wav(audio_bytes):
            tmp_path.write_bytes(audio_bytes)
        else:
            sample_rate = parse_sample_rate(mime_type, default_rate=24000)
            with wave.open(str(tmp_path), "wb") as wf:
                wf.setnchannels(1)
                wf.setsampwidth(2)
                wf.setframerate(sample_rate)
                wf.writeframes(audio_bytes)
        tmp_path.replace(out_path)
    finally:
        if tmp_path.exists():
            tmp_path.unlink()


def generate_tts_wav(
    api_key: str,
    model_id: str,
    voice_name: str,
    text: str,
    style: str,
    out_path: Path,
) -> None:
    url = f"{BASE_MODELS_URL}/{clean_model_id(model_id)}:generateContent"
    body = build_tts_request_body(text=text, model_id=model_id, voice_name=voice_name, style=style)
    resp = post_json_with_retry(url, api_key, body)
    part = find_inline_data_part(resp, "audio/")
    if not part or not part.get("data"):
        raise RuntimeError("No audio inlineData returned by TTS model.")
    audio_bytes = base64.b64decode(part["data"])
    mime_type = str(part.get("mimeType") or "audio/pcm")
    write_wav_file(out_path, audio_bytes, mime_type)


def existing_cover_path(text_dir: Path) -> Path | None:
    for ext in COVER_EXTENSIONS:
        candidate = text_dir / f"cover{ext}"
        if candidate.exists() and candidate.stat().st_size > 0:
            return candidate
    return None


def generate_cover_image(
    api_key: str,
    model_id: str,
    title: str,
    full_text: str,
    text_dir: Path,
) -> Path:
    url, body, is_imagen = build_image_request(title=title, full_text=full_text, model_id=model_id)
    resp = post_json_with_retry(url, api_key, body)

    if is_imagen:
        predictions = resp.get("predictions") or []
        b64 = (predictions[0].get("bytesBase64Encoded") if predictions else "") or ""
        if not b64:
            raise RuntimeError("No image returned by Imagen model.")
        image_bytes = base64.b64decode(b64)
        ext = ".png"
    else:
        part = find_inline_data_part(resp, "image/")
        if not part or not part.get("data"):
            raise RuntimeError("No image inlineData returned by image model.")
        image_bytes = base64.b64decode(part["data"])
        mime = str(part.get("mimeType") or "image/png").lower()
        if "webp" in mime:
            ext = ".webp"
        elif "jpeg" in mime or "jpg" in mime:
            ext = ".jpg"
        else:
            ext = ".png"

    text_dir.mkdir(parents=True, exist_ok=True)
    out_path = text_dir / f"cover{ext}"
    tmp_path = text_dir / f"cover.{os.getpid()}.tmp"
    try:
        tmp_path.write_bytes(image_bytes)
        tmp_path.replace(out_path)
    finally:
        if tmp_path.exists():
            tmp_path.unlink()

    for old_ext in COVER_EXTENSIONS:
        if old_ext != ext:
            old_file = text_dir / f"cover{old_ext}"
            if old_file.exists():
                old_file.unlink()
    return out_path


def build_manifest(content_root: Path) -> dict[str, Any]:
    texts_entry: dict[str, Any] = {}
    if content_root.exists():
        for text_dir in sorted(p for p in content_root.iterdir() if p.is_dir()):
            sentences: dict[str, str] = {}
            dictation: dict[str, str] = {}

            for item in sorted(text_dir.iterdir()):
                if not item.is_file() or item.stat().st_size == 0:
                    continue
                s_match = re.fullmatch(r"s(\d+)\.wav", item.name)
                if s_match:
                    sentences[s_match.group(1)] = item.name
                    continue
                d_match = re.fullmatch(r"d(\d+)\.wav", item.name)
                if d_match:
                    dictation[d_match.group(1)] = item.name

            cover_file = existing_cover_path(text_dir)
            if sentences or dictation or cover_file is not None:
                entry: dict[str, Any] = {
                    "sentences": dict(sorted(sentences.items(), key=lambda kv: int(kv[0]))),
                    "dictation": dict(sorted(dictation.items(), key=lambda kv: int(kv[0]))),
                }
                if cover_file is not None:
                    entry["cover"] = cover_file.name
                texts_entry[text_dir.name] = entry

    return {
        "version": 1,
        "texts": texts_entry,
    }


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Generate bundled Gemini TTS audio and cover images for reviewed stories."
    )
    parser.add_argument("--tts-model", default=DEFAULT_TTS_MODEL, help=f"TTS model ID (default: {DEFAULT_TTS_MODEL})")
    parser.add_argument("--image-model", default=DEFAULT_IMAGE_MODEL, help=f"Image model ID (default: {DEFAULT_IMAGE_MODEL})")
    parser.add_argument("--voice", default=DEFAULT_TTS_VOICE, help=f"TTS voice name (default: {DEFAULT_TTS_VOICE})")
    parser.add_argument("--force", action="store_true", help="Regenerate files even if they already exist")
    parser.add_argument("--only", metavar="TEXT_ID", help="Process only the specified textId")
    parser.add_argument("--dry-run", action="store_true", help="Print planned operations without network calls or file writes")
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)

    repo_root = Path(__file__).resolve().parent.parent
    seed_path = repo_root / "app" / "src" / "main" / "assets" / "seed_texts.json"
    content_root = repo_root / "app" / "src" / "main" / "assets" / "content"
    manifest_path = content_root / "manifest.json"

    if not seed_path.exists():
        print(f"Error: seed file not found at {seed_path}", file=sys.stderr)
        return 1

    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not args.dry_run and not api_key:
        print(
            "Error: GEMINI_API_KEY environment variable is not set. "
            "Export GEMINI_API_KEY before running (or pass --dry-run).",
            file=sys.stderr,
        )
        return 1

    with seed_path.open("r", encoding="utf-8") as fh:
        texts: list[dict[str, Any]] = json.load(fh)

    if args.only:
        texts = [t for t in texts if t.get("id") == args.only]
        if not texts:
            print(f"Error: textId '{args.only}' not found in {seed_path.name}.", file=sys.stderr)
            return 1

    processed_texts = 0
    skipped_unreviewed = 0
    generated_files = 0
    planned_files = 0
    skipped_existing = 0
    failures = 0

    for text_item in texts:
        text_id = str(text_item.get("id") or "")
        if not text_item.get("reviewed", False):
            print(f"{text_id}: skipped: not reviewed")
            skipped_unreviewed += 1
            continue

        processed_texts += 1
        text_dir = content_root / text_id
        sentences = text_item.get("sentences") or []
        dictation_sentences = text_item.get("dictationSentences") or []
        full_text = " ".join(str(s.get("text") or "") for s in sentences).strip()
        title = str(text_item.get("title") or text_id)

        print(f"Processing {text_id} ({len(sentences)} reading, {len(dictation_sentences)} dictation, 1 cover):")

        # Reading sentences: s<i>.wav
        for idx, sent in enumerate(sentences):
            sent_text = str(sent.get("text") or "")
            out_path = text_dir / f"s{idx}.wav"
            if out_path.exists() and out_path.stat().st_size > 44 and not args.force:
                print(f"  [skip] {text_id}/s{idx}.wav (already exists)")
                skipped_existing += 1
                continue
            if args.dry_run:
                print(f"  [dry-run] would generate {text_id}/s{idx}.wav via {args.tts_model} (voice={args.voice})")
                planned_files += 1
                continue
            try:
                generate_tts_wav(
                    api_key=api_key,
                    model_id=args.tts_model,
                    voice_name=args.voice,
                    text=sent_text,
                    style=READING_TTS_STYLE,
                    out_path=out_path,
                )
                print(f"  [ok] {text_id}/s{idx}.wav")
                generated_files += 1
            except Exception as exc:
                print(f"  [error] {text_id}/s{idx}.wav: {exc}", file=sys.stderr)
                failures += 1

        # Dictation sentences: d<i>.wav (slower via speechMetadata.style)
        for idx, d_sent in enumerate(dictation_sentences):
            d_text = str(d_sent.get("text") or "")
            out_path = text_dir / f"d{idx}.wav"
            if out_path.exists() and out_path.stat().st_size > 44 and not args.force:
                print(f"  [skip] {text_id}/d{idx}.wav (already exists)")
                skipped_existing += 1
                continue
            if args.dry_run:
                print(
                    f"  [dry-run] would generate {text_id}/d{idx}.wav via {args.tts_model} "
                    f"(voice={args.voice}, slow style)"
                )
                planned_files += 1
                continue
            try:
                generate_tts_wav(
                    api_key=api_key,
                    model_id=args.tts_model,
                    voice_name=args.voice,
                    text=d_text,
                    style=DICTATION_TTS_STYLE,
                    out_path=out_path,
                )
                print(f"  [ok] {text_id}/d{idx}.wav")
                generated_files += 1
            except Exception as exc:
                print(f"  [error] {text_id}/d{idx}.wav: {exc}", file=sys.stderr)
                failures += 1

        # Cover illustration: cover.webp or cover.png (stdlib writes PNG/WebP as returned by API)
        cover_existing = existing_cover_path(text_dir)
        if cover_existing is not None and not args.force:
            print(f"  [skip] {text_id}/{cover_existing.name} (already exists)")
            skipped_existing += 1
        elif args.dry_run:
            print(f"  [dry-run] would generate {text_id}/cover.png via {args.image_model}")
            planned_files += 1
        else:
            try:
                written = generate_cover_image(
                    api_key=api_key,
                    model_id=args.image_model,
                    title=title,
                    full_text=full_text,
                    text_dir=text_dir,
                )
                print(f"  [ok] {text_id}/{written.name}")
                generated_files += 1
            except Exception as exc:
                print(f"  [error] {text_id}/cover.png: {exc}", file=sys.stderr)
                failures += 1

    if args.dry_run:
        print(f"[dry-run] would write manifest at {manifest_path.relative_to(repo_root).as_posix()}")
    else:
        content_root.mkdir(parents=True, exist_ok=True)
        manifest = build_manifest(content_root)
        manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"Wrote manifest: {manifest_path.relative_to(repo_root).as_posix()}")

    print("\nSummary:")
    print(f"  texts processed (reviewed): {processed_texts}")
    print(f"  texts skipped (not reviewed): {skipped_unreviewed}")
    if args.dry_run:
        print(f"  files planned: {planned_files}")
    else:
        print(f"  files generated: {generated_files}")
    print(f"  files skipped (existing): {skipped_existing}")
    print(f"  failures: {failures}")

    return 1 if failures > 0 else 0


if __name__ == "__main__":
    raise SystemExit(main())
