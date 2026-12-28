"""The data the app downloads must be the data this version of the repository describes (§100)."""

from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "training" / "tools"))

from build_packs import fingerprint  # noqa: E402


def packs() -> list[dict]:
    path = ROOT / "app/src/main/assets/packs.json"
    return json.loads(path.read_text(encoding="utf-8"))["packs"]


def test_nothing_a_pack_is_made_from_has_changed_since() -> None:
    """Retrain, and this fails until a new pack is cut: a new taxonomy over an old model lies."""
    for pack in packs():
        for source, sha in pack["made_from"].items():
            same = fingerprint(source) == sha
            assert same, f"{source} changed: cut a new {pack['name']} with tools/build_packs.py"


def test_a_pack_is_named_after_what_is_in_it() -> None:
    assert [p["name"] for p in packs()] == [
        "photos", "photo-model", "sound-model", "sounds", "map", "world"]
    for pack in packs():
        assert pack["sha256"][:10] in pack["file"]
        assert pack["url"].endswith("/" + pack["file"])
        assert pack["size"] > 1_000_000
