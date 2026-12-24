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
    ("HEY NEHA", 2.10, 0.20, "HEY_NEHA"),
    ("HEY NEEHA", 2.10, 0.20, "HEY_NEHA"),
    ("HEY NAYHA", 2.10, 0.20, "HEY_NEHA"),
    ("HEY NEYA", 2.00, 0.22, "HEY_NEHA"),
    ("HEY NAYA", 2.00, 0.22, "HEY_NEHA"),
    ("HEY NIYA", 1.95, 0.22, "HEY_NEHA"),
    ("HEY NIA", 1.90, 0.24, "HEY_NEHA"),
    ("HAY NEHA", 2.00, 0.22, "HEY_NEHA"),
    ("HI NEHA", 2.00, 0.22, "HEY_NEHA"),
    # Standalone "Neha"
    ("NEHA", 1.85, 0.26, "NEHA"),
    ("NEEHA", 1.85, 0.26, "NEHA"),
    ("NAYHA", 1.85, 0.27, "NEHA"),
    ("NEHAA", 1.80, 0.27, "NEHA"),
    ("NEYA", 1.80, 0.28, "NEHA"),
    ("NAYA", 1.80, 0.28, "NEHA"),
    ("NIYA", 1.75, 0.29, "NEHA"),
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
    print(f"Wrote {len(default_lines)} verified dual-phrase entries to {args.output} and {args.template_output}")


if __name__ == "__main__":
    main()
