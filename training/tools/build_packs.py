"""Cut the data the app downloads into packs, and write down exactly what each one is.

    python3 tools/build_packs.py --apk v0.23.0.apk --tag data-1 --out /tmp/packs
    python3 tools/build_packs.py --assets /tmp/data --tag data-2 --out /tmp/packs

Four packs, each one file: two models as they are, and two zips the app reads without unpacking.
`app/src/main/assets/packs.json` names the size and SHA-256 of each, so a version of the app can
only ever use the data it was tested with. A model beside another model's taxonomy would put
wrong names on everything and look perfectly healthy. See VERIFICATION.md §100.

The same input always gives the same bytes: nothing in a pack has a date in it.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
import zipfile
from collections.abc import Callable
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MANIFEST = ROOT / "app" / "src" / "main" / "assets" / "packs.json"
DOWNLOADS = "https://github.com/StefanWiswedel/Life-List/releases/download"

#: name, extension, the assets inside, and the committed files that decide what those are.
PACKS: tuple[tuple[str, str, tuple[str, ...], tuple[str, ...]], ...] = (
    ("photos", "zip", ("reference/", "checklist/"),
     ("shared/model/reference_photos.json", "shared/model/checklist_photos.json")),
    ("photo-model", "onnx", ("lifelist.onnx",),
     ("shared/model/head.npz", "shared/model/taxonomy.json#leaves")),
    ("sound-model", "onnx", ("birdnet.onnx",),
     ("shared/birdnet/models.lock.json", "shared/model/birdnet_classes.json")),
    ("sounds", "zip", ("reference-audio/",), ("shared/audio/credits.json",)),
)


def digest(path: Path) -> str:
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def fingerprint(source: str) -> str:
    """A committed file, or `#leaves`: which taxon each output of the model stands for.

    Only the order of the leaves ties a taxonomy to a model. A better English name does not.
    """
    if not source.endswith("#leaves"):
        return digest(ROOT / source)
    nodes = json.loads((ROOT / source.removesuffix("#leaves")).read_text(encoding="utf-8"))
    leaves = sorted(
        (n["leaf_index"], n["taxon_id"]) for n in nodes if n.get("leaf_index") is not None
    )
    return hashlib.sha256(json.dumps(leaves).encode()).hexdigest()


def made_from(sources: tuple[str, ...]) -> dict[str, str]:
    return {source: fingerprint(source) for source in sources}


def write_zip(target: Path, names: list[str], read: Callable[[str], bytes]) -> None:
    with zipfile.ZipFile(target, "w", zipfile.ZIP_STORED) as out:
        for name in sorted(names):
            out.writestr(zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0)), read(name))


def row_of(name: str, rough: Path, tag: str, sources: tuple[str, ...]) -> dict:
    """Give a finished file the name its contents earn, and describe it."""
    sha = digest(rough)
    file = rough.with_name(f"{name}-{sha[:10]}{rough.suffix}")
    rough.rename(file)
    return {
        "name": name, "file": file.name, "url": f"{DOWNLOADS}/{tag}/{file.name}",
        "size": file.stat().st_size, "sha256": sha, "made_from": made_from(sources),
    }


def settle(rows: list[dict], check: bool, tag: str | None = None) -> int:
    """Write these rows into packs.json beside the ones that were not made this time."""
    before = json.loads(MANIFEST.read_text(encoding="utf-8"))
    made = {row["name"]: row for row in rows}
    packs = [made.pop(row["name"], row) for row in before["packs"]] + list(made.values())
    text = json.dumps({"tag": tag or before["tag"], "packs": packs}, indent=2) + "\n"
    if not check:
        MANIFEST.write_text(text, encoding="utf-8")
    elif text != MANIFEST.read_text(encoding="utf-8"):
        print(f"not what {MANIFEST} describes:\n{text}")
        return 1
    else:
        print("exactly what packs.json describes")
    return 0


def build(names: list[str], read: Callable[[str], bytes], tag: str, out: Path) -> list[dict]:
    out.mkdir(parents=True, exist_ok=True)
    rows = []
    for name, extension, inside, sources in PACKS:
        members = [n for n in names if n.startswith(inside)]
        if not members:
            raise SystemExit(f"nothing for {name}: looked for {inside}")
        rough = out / f"{name}.{extension}"
        if extension == "zip":
            write_zip(rough, members, read)
        else:
            rough.write_bytes(read(members[0]))
        rows.append(row_of(name, rough, tag, sources))
        print(f"{rows[-1]['file']}: {rows[-1]['size'] / 1e6:.1f} MB, {len(members)} inside")
    return rows


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    where = parser.add_mutually_exclusive_group(required=True)
    where.add_argument("--apk", type=Path, help="a release that still had everything in it")
    where.add_argument("--assets", type=Path, help="a folder laid out the way assets/ used to be")
    parser.add_argument("--tag", required=True, help="the release the packs will hang on")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--check", action="store_true",
                        help="change nothing, and fail unless the result is what packs.json says")
    args = parser.parse_args()

    if args.apk:
        with zipfile.ZipFile(args.apk) as apk:
            names = [n.removeprefix("assets/") for n in apk.namelist() if n.startswith("assets/")]
            packs = build(names, lambda n: apk.read(f"assets/{n}"), args.tag, args.out)
    else:
        files = [path for path in args.assets.rglob("*") if path.is_file()]
        names = [path.relative_to(args.assets).as_posix() for path in files]
        packs = build(names, lambda n: (args.assets / n).read_bytes(), args.tag, args.out)

    return settle(packs, args.check, args.tag)


if __name__ == "__main__":
    sys.exit(main())
