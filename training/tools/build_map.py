"""Cut the two map packs out of a day's OpenStreetMap, as `shared/map/source.json` says.

    GOTOOLCHAIN=go1.27.5 go install github.com/protomaps/go-pmtiles@v1.31.2
    python3 tools/build_map.py --tag data-1 --out /tmp/packs [--check]

Reads only the parts of a 130 GB file it needs. The same day cut twice gives the same bytes if
the tool was built with the same Go (1.26 and 1.27 compress differently), but
a day is kept for about a week, so this can remake a published map only while it is new.
"""

from __future__ import annotations

import argparse
import json
import shutil
import subprocess
import sys
from pathlib import Path

from build_packs import ROOT, row_of, settle

SOURCE = "shared/map/source.json"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", required=True, help="the release the packs will hang on")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--check", action="store_true",
                        help="change nothing, and fail unless the result is what packs.json says")
    args = parser.parse_args()

    tool = shutil.which("go-pmtiles") or shutil.which("pmtiles")
    if tool is None:
        raise SystemExit("go-pmtiles is not installed")
    source = json.loads((ROOT / SOURCE).read_text(encoding="utf-8"))
    args.out.mkdir(parents=True, exist_ok=True)
    rows = []
    for name in ("map", "world"):
        cut, rough = source[name], args.out / f"{name}.pmtiles"
        command = [tool, "extract", f"https://build.protomaps.com/{source['build']}.pmtiles",
                   str(rough), f"--maxzoom={cut['maxzoom']}"]
        if "bbox" in cut:
            command.append(f"--bbox={cut['bbox']}")
        subprocess.run(command, check=True)
        rows.append(row_of(name, rough, args.tag, (SOURCE,)))
        print(f"{rows[-1]['file']}: {rows[-1]['size'] / 1e6:.1f} MB")
    return settle(rows, args.check)


if __name__ == "__main__":
    sys.exit(main())
