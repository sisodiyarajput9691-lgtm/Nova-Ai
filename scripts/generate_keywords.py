#!/usr/bin/env python3
"""Generate verified Sherpa-ONNX dual wake-word files for 'Hey Neha' and 'Neha'."""

import argparse
from pathlib import Path
import sys

try:
    import sentencepiece as spm
except ImportError as exc:
    raise SystemExit("Install sentencepiece first: pip install sentencepiece") from exc

# Unified dual-phrase entries mapped to ONE assistant (NEHA).
# Default per-phrase thresholds give standalone "Neha" a stricter threshold to reduce false wakes.
WAKE_PHRASES = [
    # (phrase, default_boost, default_threshold, label)
    # Includes empirically verified GigaSpeech BPE decodes for Indian-English & Hindi voices
    # (e.g. "Hey Neha" -> "HE KNEEHA", "Neha" -> "NIHA" / "NAYHA").
    ("HEY NEHA", 2.50, 0.15, "HEY_NEHA"),
    ("HEY NEEHA", 2.50, 0.15, "HEY_NEHA"),
    ("HEY NAYHA", 2.50, 0.15, "HEY_NEHA"),
    ("HEY NIHA", 2.50, 0.15, "HEY_NEHA"),
    ("HEY KNEEHA", 2.50, 0.15, "HEY_NEHA"),
    ("HEY NEYA", 2.40, 0.16, "HEY_NEHA"),
    ("HEY NAYA", 2.40, 0.16, "HEY_NEHA"),
    ("HEY NIYA", 2.35, 0.17, "HEY_NEHA"),
    ("HEY NIA", 2.30, 0.18, "HEY_NEHA"),
    ("HE NEHA", 2.50, 0.15, "HEY_NEHA"),
    ("HE NEEHA", 2.50, 0.15, "HEY_NEHA"),
    ("HE NIHA", 2.50, 0.15, "HEY_NEHA"),
    ("HE KNEEHA", 2.50, 0.15, "HEY_NEHA"),
    ("HAY NEHA", 2.40, 0.16, "HEY_NEHA"),
    ("HI NEHA", 2.40, 0.16, "HEY_NEHA"),
    ("HI NIHA", 2.40, 0.16, "HEY_NEHA"),
    ("HI KNEEHA", 2.40, 0.16, "HEY_NEHA"),
    # Standalone "Neha"
    ("NEHA", 2.25, 0.22, "NEHA"),
    ("NEEHA", 2.25, 0.22, "NEHA"),
    ("NAYHA", 2.25, 0.22, "NEHA"),
    ("NIHA", 2.25, 0.22, "NEHA"),
    ("KNEEHA", 2.25, 0.22, "NEHA"),
    ("NEHAA", 2.20, 0.23, "NEHA"),
    ("NEYA", 2.20, 0.23, "NEHA"),
    ("NAYA", 2.20, 0.23, "NEHA"),
    ("NIYA", 2.15, 0.24, "NEHA"),
]


def load_tokens(tokens_path: Path) -> set[str]:
    tokens = set()
    for line in tokens_path.read_text(encoding="utf-8").splitlines():
        parts = line.strip().split()
        if parts:
            tokens.add(parts[0])
    return tokens


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--bpe-model", type=Path, required=True)
    parser.add_argument("--tokens", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--template-output", type=Path, required=True)
    parser.add_argument("--empty-output", type=Path, required=False)
    args = parser.parse_args()

    valid_tokens = load_tokens(args.tokens)
    sp = spm.SentencePieceProcessor()
    sp.load(str(args.bpe_model))

    default_lines: list[str] = []
    template_lines: list[str] = []
    seen: set[tuple[str, str]] = set()

    for phrase, boost, threshold, label in WAKE_PHRASES:
        pieces: list[str] = []
        for word in phrase.upper().split():
            pieces.extend(sp.encode(word, out_type=str))

        missing = [p for p in pieces if p not in valid_tokens]
        if missing:
            print(f"ERROR: OOV tokens {missing} for phrase '{phrase}'", file=sys.stderr)
            sys.exit(1)

        joined = " ".join(pieces)
        key = (joined, label)
        if key in seen:
            continue
        seen.add(key)

        default_line = f"{joined} :{boost:.2f} #{threshold:.2f} @{label}"
        template_line = f"{joined}|@{label}"
        default_lines.append(default_line)
        template_lines.append(template_line)
        print(f"  {phrase:12s} -> {default_line}")

    if not any(label == "HEY_NEHA" for _, label in seen):
        print("ERROR: Missing @HEY_NEHA entries", file=sys.stderr)
        sys.exit(1)
    if not any(label == "NEHA" for _, label in seen):
        print("ERROR: Missing @NEHA entries", file=sys.stderr)
        sys.exit(1)

    args.output.write_text("\n".join(default_lines) + "\n", encoding="utf-8")
    args.template_output.write_text("\n".join(template_lines) + "\n", encoding="utf-8")
    if args.empty_output is not None:
        # 1-byte newline ensures Android AAsset_getBuffer stays non-null while
        # adding zero keyword nodes so dynamic slider thresholds are never overwritten.
        args.empty_output.write_text("\n", encoding="utf-8")
        print(f"Wrote 1-byte empty base keywords file to {args.empty_output}")
    print(f"Wrote {len(default_lines)} verified dual-phrase entries to {args.output} and {args.template_output}")


if __name__ == "__main__":
    main()
