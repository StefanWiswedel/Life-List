"""Is every pack this version of the app names there to be downloaded, at the right size?

    python3 tools/check_packs.py

Nothing but the standard library, so a workflow can run it before installing anything.
"""

from __future__ import annotations

import json
import sys
import urllib.error
import urllib.request
from pathlib import Path

MANIFEST = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "assets" / "packs.json"


def main() -> int:
    bad = 0
    for pack in json.loads(MANIFEST.read_text(encoding="utf-8"))["packs"]:
        try:
            with urllib.request.urlopen(urllib.request.Request(pack["url"], method="HEAD")) as r:
                size = int(r.headers["Content-Length"])
        except urllib.error.HTTPError as e:
            size = -e.code
        good = size == pack["size"]
        bad += not good
        print(f"{'ok     ' if good else 'MISSING'} {pack['file']} ({size})")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
