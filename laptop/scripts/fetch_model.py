#!/usr/bin/env python3
"""Download the MediaPipe Face Landmarker model once (about 4 MB)."""

from __future__ import annotations

import sys
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from focusproof.vision import MODEL_PATH, MODEL_URL  # noqa: E402


def main() -> None:
    MODEL_PATH.parent.mkdir(parents=True, exist_ok=True)
    if MODEL_PATH.exists():
        print(f"model already present: {MODEL_PATH}")
        return
    print(f"downloading {MODEL_URL}")
    urllib.request.urlretrieve(MODEL_URL, MODEL_PATH)
    print(f"saved {MODEL_PATH} ({MODEL_PATH.stat().st_size // 1024} KB)")


if __name__ == "__main__":
    main()
