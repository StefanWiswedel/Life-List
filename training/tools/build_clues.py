"""Write shared/model/clues.json: when each Danish species is recorded, and how big it is.

    python tools/build_clues.py --traits arthropod-trait-dataset.zip --birds avonet.xlsx

For somebody who saw an animal and has neither a photograph nor a name. Three clues, all of
which reorder a list of photographs and none of which remove anything from it.

- `months`  Danish GBIF records by month, January first, as a share of 1000.
- `mm`      adult body length. Arthropods, from Bonte et al. 2025, *An in-depth dataset of
            northwestern European arthropod life histories and ecological traits* (CC BY-NC 4.0:
            fine in a free app, not in one that is sold).
- `grams`   body mass. Birds, from AVONET, Tobias et al. 2022 (CC BY 4.0).

--traits  https://ipt.biodiversity.be/archive.do?r=arthropod-trait-dataset
--birds   https://ndownloader.figshare.com/files/34480856
"""

from __future__ import annotations

import argparse
import collections
import concurrent.futures
import csv
import io
import json
import time
import urllib.request
import zipfile
from pathlib import Path

MODEL = Path(__file__).resolve().parents[2] / "shared" / "model"
FULL = 1000
SEARCH = "https://api.gbif.org/v1/occurrence/search"

# AVONET follows older or newer names than GBIF for a few Danish birds.
BIRD_SYNONYMS = {
    "Coloeus monedula": "Corvus monedula", "Phylloscopus sibillatrix": "Phylloscopus sibilatrix",
    "Setophaga aestiva": "Setophaga petechia",
    "Corvus cornix": "Corvus corone", "Acanthis cabaret": "Acanthis flammea",
    "Anser serrirostris": "Anser fabalis", "Curruca communis": "Sylvia communis",
}


def months_of(families: dict) -> dict[str, list[int]]:
    """GBIF names at most 1,200 species per question, silently, and refuses to page past that.

    So ask about a kingdom, and wherever the answer comes back full, ask about each of its parts.
    """
    below: dict[int, set[int]] = collections.defaultdict(set)
    for key, family in families.items():
        path = [0, *family["lineage"]]
        if path[-1] != int(key):
            path.append(int(key))
        for parent, child in zip(path, path[1:], strict=False):
            below[parent].add(child)
    counts: dict[str, list[int]] = collections.defaultdict(lambda: [0] * 12)

    def ask(job: tuple[int, int]) -> list[tuple[int, int]]:
        taxon, month = job
        url = (
            f"{SEARCH}?country=DK&month={month}&taxonKey={taxon}&limit=0"
            f"&facet=speciesKey&facetLimit={FULL}"
        )
        for attempt in range(6):
            try:
                with urllib.request.urlopen(url, timeout=300) as response:
                    facets = json.load(response)["facets"]
                break
            except OSError:
                if attempt == 5:
                    raise
                time.sleep(2**attempt)
        rows = facets[0]["counts"] if facets else []
        if len(rows) >= FULL and below[taxon]:
            return [(child, month) for child in below[taxon]]
        for row in rows:
            counts[row["name"]][month - 1] = row["count"]
        return []

    jobs = [(kingdom, month) for kingdom in below[0] for month in range(1, 13)]
    with concurrent.futures.ThreadPoolExecutor(6) as pool:
        while jobs:
            jobs = [again for more in pool.map(ask, jobs) for again in more]
    return counts


def lengths_of(archive: Path) -> dict[str, float]:
    csv.field_size_limit(10**8)
    with zipfile.ZipFile(archive) as z:

        def rows(name: str):
            text = io.TextIOWrapper(z.open(name), "utf8")
            return csv.DictReader(text, delimiter="\t", quoting=csv.QUOTE_NONE)

        names = {r["id"]: " ".join(r["scientificName"].split()[:2]) for r in rows("taxon.txt")}
        found = {}
        for r in rows("measurementorfacts.txt"):
            if r["measurementType"] != "Body_size":
                continue
            if r["measurementUnit"] != "mm":
                raise SystemExit(f"body size in {r['measurementUnit']!r}, not mm")
            found[names[r["id"]]] = float(r["measurementValue"])
    return found


def masses_of(workbook: Path) -> dict[str, float]:
    import openpyxl

    book = openpyxl.load_workbook(workbook, read_only=True)
    found: dict[str, float] = {}
    for sheet, column in (
        ("AVONET1_BirdLife", "Species1"), ("AVONET2_eBird", "Species2"),
        ("AVONET3_BirdTree", "Species3"),
    ):
        rows = book[sheet].iter_rows(values_only=True)
        head = list(next(rows))
        name, mass = head.index(column), head.index("Mass")
        for row in rows:
            if row[name] and isinstance(row[mass], int | float):
                found.setdefault(row[name], float(row[mass]))
    return found


def share(counts: list[int]) -> list[int]:
    """Of a thousand. Any month with a record keeps at least one, or it would say "never"."""
    total = sum(counts)
    return [max(1, round(1000 * c / total)) if c else 0 for c in counts]


def build(species: dict, months: dict, lengths: dict, masses: dict) -> dict:
    out: dict[str, dict] = {"months": {}, "mm": {}, "grams": {}}
    for key, item in species.items():
        name = item["name"]
        if any(months.get(key, [])):
            out["months"][key] = share(months[key])
        if name in lengths:
            out["mm"][key] = lengths[name]
        mass = masses.get(name) or masses.get(BIRD_SYNONYMS.get(name, ""))
        if mass:
            out["grams"][key] = round(mass, 1)
    return out


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--traits", type=Path, required=True)
    parser.add_argument("--birds", type=Path, required=True)
    args = parser.parse_args()
    checklist = json.loads((MODEL / "checklist.json").read_text())
    species = checklist["species"]
    months = months_of(checklist["families"])
    # A half-answered question would read as "nothing is about in July", so it is an error.
    known = sum(k in months for k in species)
    if known < 0.9 * len(species):
        raise SystemExit(f"months for only {known} of {len(species)} species")
    clues = build(species, months, lengths_of(args.traits), masses_of(args.birds))
    text = json.dumps(clues, separators=(",", ":"), sort_keys=True)
    (MODEL / "clues.json").write_text(text + "\n")
    print({k: len(v) for k, v in clues.items()}, "of", len(species))


if __name__ == "__main__":
    main()
