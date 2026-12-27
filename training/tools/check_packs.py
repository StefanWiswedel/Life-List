"""Is every pack this version of the app names there to be downloaded, at the right size?

    python3 tools/check_packs.py [--once]

Nothing but the standard library, so a workflow can run it before installing anything.
"""

from __future__ import annotations

import json
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

MANIFEST = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "assets" / "packs.json"
PAUSE_S = 10


def size_of(url: str, tries: int = 6) -> int:
    """How big the file is, by downloading its first byte the way the app would.

    Not HEAD: GitHub hands out links that are signed for GET, and answers anything else with 401.
    A file just uploaded can also take a few seconds to be there.
    """
    for attempt in range(tries):
        try:
            request = urllib.request.Request(url, headers={"Range": "bytes=0-0"})
            with urllib.request.urlopen(request) as answer:
                return int(answer.headers["Content-Range"].rsplit("/", 1)[1])
        except urllib.error.HTTPError as e:
            if attempt == tries - 1:
                return -e.code
            time.sleep(PAUSE_S)
    return 0


def main() -> int:
    once = "--once" in sys.argv
    bad = 0
    for pack in json.loads(MANIFEST.read_text(encoding="utf-8"))["packs"]:
        size = size_of(pack["url"], 1 if once else 6)
        good = size == pack["size"]
        bad += not good
        print(f"{'ok     ' if good else 'MISSING'} {pack['file']} ({size})")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
