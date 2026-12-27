"""Put the species in `checklist.VOUCHED` on the shipped list, without rebuilding it.

    python3 tools/add_vouched.py

GBIF stopped answering the deep facet pages `lifelist-checklist` reads, so the whole list cannot
be fetched again the old way. Twelve species do not need it to be. See VERIFICATION.md §99.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

from lifelist_train.checklist import VOUCHED, family_key, lineage_of
from lifelist_train.gbif import GbifClient, parse_backbone_record, pick_vernacular

MODEL = Path(__file__).resolve().parents[2] / "shared" / "model"


def main() -> int:
    path = MODEL / "checklist.json"
    document = json.loads(path.read_text(encoding="utf-8"))
    species, families = document["species"], document["families"]
    leaves = {
        n["taxon_id"]
        for n in json.loads((MODEL / "taxonomy.json").read_text(encoding="utf-8"))
        if n.get("leaf_index") is not None
    }
    client = GbifClient()
    for key, name in VOUCHED.items():
        if str(key) in species:
            continue
        taxon = parse_backbone_record(client.species(key))
        if taxon is None or taxon.scientific_name != name:
            print(f"{key} is not {name}: {taxon}")
            return 1
        row = {"key": key, "lineage": taxon.lineage, "lineage_names": taxon.lineage_names}
        family = family_key(row)
        if str(family) not in families:
            lineage = lineage_of(row)
            families[str(family)] = {
                "name": taxon.lineage_names["family"],
                "vernacular_en": pick_vernacular(client.vernacular_names(family), "eng"),
                "lineage": list(lineage[: lineage.index(family) + 1]),
                "species": 0,
                "model": 0,
            }
        records = client._get(
            "/occurrence/search", country="DK", taxonKey=key, limit=0,
            basisOfRecord=list(GbifClient.SEEN), occurrenceStatus="PRESENT",
        )["count"]
        species[str(key)] = {
            "name": name,
            "vernacular_en": pick_vernacular(client.vernacular_names(key), "eng"),
            "family": family,
            "records": records,
            "model": key in leaves,
        }
        families[str(family)]["species"] += 1
        families[str(family)]["model"] += key in leaves
        print(name, species[str(key)])
    path.write_text(json.dumps(document, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
