#!/usr/bin/env python3
"""Generate verified Sherpa-ONNX dual wake-word files for 'Hey Alexa' and 'Alexa'."""

import argparse
from pathlib import Path
import sys

try:
    import sentencepiece as spm
except ImportError as exc:
    raise SystemExit("Install sentencepiece first: pip install sentencepiece") from exc

# Unified dual-phrase entries mapped to ONE assistant (Alexa).
# Includes Indian-English / Hindi pronunciation variants verified against GigaSpeech BPE.
WAKE_PHRASES = [
    # "Hey Alexa" (@HEY_ALEXA)
    ("HEY ALEXA", 2.30, 0.18, "HEY_ALEXA"),
    ("HEY ALEXAH", 2.25, 0.18, "HEY_ALEXA"),
    ("HEY ALEKSA", 2.25, 0.18, "HEY_ALEXA"),
    ("HEY ALIXA", 2.20, 0.19, "HEY_ALEXA"),
    ("HEY ELEXA", 2.20, 0.19, "HEY_ALEXA"),
    ("HEY A LEXA", 2.20, 0.19, "HEY_ALEXA"),
    ("HAY ALEXA", 2.20, 0.19, "HEY_ALEXA"),
    ("HI ALEXA", 2.20, 0.19, "HEY_ALEXA"),
    ("HE ALEXA", 2.25, 0.18, "HEY_ALEXA"),
    ("HEY ALEXA", 2.30, 0.18, "HEY_ALEXA"),
    # Standalone "Alexa" (@ALEXA — slightly stricter default to reduce false triggers)
    ("ALEXA", 2.05, 0.26, "ALEXA"),
    ("ALEXAH", 2.05, 0.26, "ALEXA"),
    ("ALEKSA", 2.05, 0.26, "ALEXA"),
    ("ALIXA", 2.00, 0.27, "ALEXA"),
    ("ELEXA", 2.00, 0.27, "ALEXA"),
    ("A LEXA", 2.00, 0.27, "ALEXA"),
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
            print(f"SKIPPING OOV tokens {missing} for variant '{phrase}'", file=sys.stderr)
            continue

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

    if not any(label == "HEY_ALEXA" for _, label in seen):
        print("ERROR: Missing @HEY_ALEXA entries", file=sys.stderr)
        sys.exit(1)
    if not any(label == "ALEXA" for _, label in seen):
        print("ERROR: Missing @ALEXA entries", file=sys.stderr)
        sys.exit(1)

    args.output.write_text("\n".join(default_lines) + "\n", encoding="utf-8")
    args.template_output.write_text("\n".join(template_lines) + "\n", encoding="utf-8")
    if args.empty_output is not None:
        args.empty_output.write_text("\n", encoding="utf-8")
        print(f"Wrote 1-byte empty base keywords file to {args.empty_output}")
    print(f"Wrote {len(default_lines)} verified dual-phrase entries to {args.output} and {args.template_output}")


if __name__ == "__main__":
    main()
