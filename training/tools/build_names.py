"""Write shared/model/names.json: what things are called, for people.

    python tools/build_names.py --fetched danish.json

Three things, all looked up by GBIF key:

- `en`   a better English name than the source gives. Families arrive as "Cutworm Moths And
         Allies" and "Indet. Skipper"; a Danish naturalist wants "Owlet moths" and "Skippers".
- `da`   Danish names, first one shown.
- `also` other names people type. Used by the search and never shown.

`--fetched` is GBIF's `/species/{key}/vernacularNames` for every key in the checklist, saved as
`{key: [[name, language, source, country, preferred], …]}`. Pass `--fetch` to make it.
"""

from __future__ import annotations

import argparse
import collections
import concurrent.futures
import json
import re
import time
import urllib.request
from pathlib import Path

MODEL = Path(__file__).resolve().parents[2] / "shared" / "model"

# The families people meet first, in British English. Hand-written: the source mixes American
# names, raw plurals and "and allies", and some are simply wrong (Asparagaceae is not "Agave").
FAMILIES = {
    "Accipitridae": "Hawks, eagles and kites", "Acrocephalidae": "Reed warblers",
    "Adelidae": "Longhorn moths", "Agaricaceae": "Mushrooms and parasols",
    "Alcidae": "Auks and guillemots", "Amanitaceae": "Amanitas",
    "Amaranthaceae": "Goosefoot family", "Amaryllidaceae": "Onions, snowdrops and daffodils",
    "Anatidae": "Ducks, geese and swans", "Andrenidae": "Mining bees",
    "Anguidae": "Slow worms", "Anguillidae": "Eels", "Apiaceae": "Carrot family",
    "Apidae": "Bumblebees and honeybees", "Apocynaceae": "Periwinkle family",
    "Aquifoliaceae": "Holly family", "Araceae": "Arums and duckweeds",
    "Araliaceae": "Ivy family", "Araneidae": "Orb weavers", "Ardeidae": "Herons and egrets",
    "Asellidae": "Water hoglice", "Asparagaceae": "Asparagus family",
    "Asteraceae": "Daisy family", "Athyriaceae": "Lady ferns", "Bibionidae": "March flies",
    "Boletaceae": "Boletes", "Brassicaceae": "Cabbage family", "Bufonidae": "Toads",
    "Calcariidae": "Longspurs and snow buntings", "Canidae": "Foxes and dogs",
    "Caprimulgidae": "Nightjars", "Carabidae": "Ground beetles", "Carcinidae": "Shore crabs",
    "Celastraceae": "Spindle family", "Cerambycidae": "Longhorn beetles",
    "Ceratophyllaceae": "Hornworts", "Certhiidae": "Treecreepers",
    "Cladoniaceae": "Cup and reindeer lichens", "Clupeidae": "Herrings",
    "Coccinellidae": "Ladybirds", "Coenagrionidae": "Blue and red damselflies",
    "Colubridae": "Grass snakes and relatives", "Columbidae": "Pigeons and doves",
    "Convolvulaceae": "Bindweed family", "Coreidae": "Squash bugs",
    "Corvidae": "Crows, magpies and jays", "Cossidae": "Goat and leopard moths",
    "Crambidae": "Grass moths", "Cricetidae": "Voles", "Cupressaceae": "Juniper family",
    "Cyprinidae": "Carps and minnows", "Drepanidae": "Hook-tips and lutestrings",
    "Dryopteridaceae": "Buckler ferns", "Ericaceae": "Heather family",
    "Erebidae": "Tiger and tussock moths", "Fabaceae": "Pea family",
    "Falconidae": "Falcons", "Formicidae": "Ants", "Fringillidae": "Finches",
    "Gasterosteidae": "Sticklebacks", "Geometridae": "Geometer moths",
    "Geotrupidae": "Dor beetles", "Hesperiidae": "Skippers", "Hepialidae": "Swift moths",
    "Hygrophoraceae": "Waxcaps", "Hylidae": "Tree frogs", "Ichneumonidae": "Ichneumon wasps",
    "Inocybaceae": "Fibrecaps", "Iridaceae": "Iris family", "Lacertidae": "Lizards",
    "Laridae": "Gulls and terns", "Lasiocampidae": "Eggar moths",
    "Leporidae": "Hares and rabbits", "Libellulidae": "Chasers, skimmers and darters",
    "Linyphiidae": "Money spiders", "Locustellidae": "Grasshopper warblers",
    "Lucanidae": "Stag beetles", "Lumbricidae": "Earthworms",
    "Lycaenidae": "Blues, coppers and hairstreaks", "Lymnaeidae": "Pond snails",
    "Lythraceae": "Loosestrife family", "Malvaceae": "Mallow and lime family",
    "Marasmiaceae": "Parachutes", "Muridae": "Mice and rats",
    "Muscicapidae": "Flycatchers, robins and chats", "Mustelidae": "Weasels and badgers",
    "Mycenaceae": "Bonnets", "Myricaceae": "Bog myrtle family", "Noctuidae": "Owlet moths",
    "Nolidae": "Tuft moths", "Notodontidae": "Prominent moths",
    "Nymphalidae": "Brush-footed butterflies", "Onagraceae": "Willowherb family",
    "Orchidaceae": "Orchids", "Oriolidae": "Orioles", "Paridae": "Tits",
    "Parmeliaceae": "Shield lichens", "Passeridae": "Sparrows", "Pentatomidae": "Shield bugs",
    "Percidae": "Perches", "Phalangiidae": "Harvestmen",
    "Phasianidae": "Pheasants and partridges", "Phylloscopidae": "Leaf warblers",
    "Physalacriaceae": "Honey fungi and relatives", "Pieridae": "Whites and yellows",
    "Pleuronectidae": "Flatfish", "Plumbaginaceae": "Thrift family",
    "Poaceae": "Grasses", "Polygonaceae": "Dock family", "Polyporaceae": "Bracket fungi",
    "Polytrichaceae": "Haircap mosses", "Portunidae": "Swimming crabs",
    "Psathyrellaceae": "Brittlestems and inkcaps", "Ranidae": "Frogs",
    "Rallidae": "Rails, crakes and coots", "Regulidae": "Goldcrests",
    "Remizidae": "Penduline tits", "Russulaceae": "Brittlegills and milkcaps",
    "Salamandridae": "Newts", "Salmonidae": "Salmon and trout",
    "Sapindaceae": "Maple family", "Scarabaeidae": "Chafers and dung beetles",
    "Scolopacidae": "Sandpipers and snipes", "Sphagnaceae": "Bog mosses",
    "Sphingidae": "Hawk-moths", "Stercorariidae": "Skuas", "Strophariaceae": "Roundheads",
    "Sulidae": "Gannets", "Sylviidae": "Typical warblers", "Syrphidae": "Hoverflies",
    "Talpidae": "Moles", "Theridiidae": "Comb-footed spiders", "Agelenidae": "Funnel weavers",
    "Tettigoniidae": "Bush-crickets", "Threskiornithidae": "Ibises and spoonbills",
    "Tortricidae": "Tortrix moths", "Turdidae": "Thrushes", "Typhaceae": "Bulrushes",
    "Vespidae": "Social and potter wasps", "Viperidae": "Vipers",
    "Zygaenidae": "Burnet moths", "Cortinariaceae": "Webcaps", "Hypnaceae": "Plait-mosses",
    "Dicranaceae": "Fork-mosses", "Brachytheciaceae": "Feather-mosses",
    "Hylocomiaceae": "Glittering wood-moss family", "Limacodidae": "Festoon moths",
    "Tachinidae": "Tachinid flies", "Gomphidiaceae": "Spike-caps", "Suillaceae": "Slippery jacks",
    "Sclerodermataceae": "Earthballs", "Tricholomataceae": "Knights and relatives",
    "Entolomataceae": "Pinkgills", "Pleurotaceae": "Oyster mushrooms",
    "Pluteaceae": "Shields", "Helvellaceae": "Saddles", "Clavariaceae": "Fairy clubs",
    "Orobanchaceae": "Broomrape family", "Myrmeleontidae": "Antlions",
}

GENERA = {
    "Vespula": "Vespula wasps", "Larus": "Large gulls", "Sylvia": "Sylvia warblers",
    "Coenagrion": "Bluets", "Phylloscopus": "Leaf warblers", "Bombus": "Bumblebees",
}

SPECIES = {
    "Larus canus": "Common Gull", "Capreolus capreolus": "Roe Deer",
    "Harmonia axyridis": "Harlequin Ladybird",
    "Carcinus maenas": "Shore Crab", "Boletus edulis": "Penny Bun",
}

TYPED = {
    "Boletus edulis": ["cep", "porcini"], "Amanita phalloides": ["death cap"],
    "Larus canus": ["mew gull"], "Urtica dioica": ["stinging nettle"],
    "Luscinia luscinia": ["nightingale"], "Harmonia axyridis": ["asian ladybird"],
    "Coccinella septempunctata": ["seven-spot ladybird", "seven spotted ladybird"],
    "Columba palumbus": ["woodpigeon"], "Larus argentatus": ["seagull"],
}


# Common species GBIF holds no Danish name for.
DANISH = {
    "Amanita muscaria": ["Rød fluesvamp"], "Sylvia communis": ["Tornsanger"],
    "Silene flos-cuculi": ["Trævlekrone"], "Cerastium holosteoides": ["Almindelig hønsetarm"],
    "Myosotis laxa": ["Sump-forglemmigej"], "Thysselinum palustre": ["Kær-svovlrod"],
    "Buteo buteo": ["Musvåge"], "Amanita phalloides": ["Grøn fluesvamp"],
    "Amanita rubescens": ["Rødmende fluesvamp"], "Amanita porphyria": ["Porfyr-fluesvamp"],
    "Amanita vaginata": ["Grå kam-fluesvamp"], "Aconitum napellus": ["Ægte stormhat"],
}


def tidy(name: str) -> str:
    '''"Finches, Euphonias, and Allies" -> "Finches, euphonias".'''
    name = re.sub(r"^indet\.?\s*", "", name.strip(), flags=re.I)
    name = re.sub(r",?\s*(and|&)\s+(their\s+)?(allies|allied.*|relatives)$", "", name, flags=re.I)
    name = name.replace(" & ", " and ").replace(", and ", " and ").replace(", And ", " and ")
    words = name.split()
    keep = {"Old", "New", "World", "St.", "John's"}
    if len(words) > 1 or name.isupper():
        words = [w if w in keep else w.lower() for w in words]
    name = " ".join(words)
    return name[:1].upper() + name[1:]


def british(name: str) -> str:
    for old, new in (("Lady Beetle", "Ladybird"), ("Lady beetle", "Ladybird"),
                     ("lady beetle", "ladybird"), ("Yellowjacket", "Wasp"),
                     ("yellowjacket", "wasp"), ("Gray", "Grey"), ("gray", "grey")):
        name = name.replace(old, new)
    return name[:1].upper() + name[1:]


def fetch(keys: list[str], out: Path) -> dict:
    """Polite and resumable. About six minutes for the whole checklist."""
    got = json.loads(out.read_text()) if out.exists() else {}

    def one(key: str):
        url = f"https://api.gbif.org/v1/species/{key}/vernacularNames?limit=300"
        for attempt in range(4):
            try:
                with urllib.request.urlopen(url, timeout=30) as response:
                    rows = json.load(response)["results"]
                return key, [
                    [r["vernacularName"], r.get("language"), r.get("source", ""),
                     r.get("country", ""), r.get("preferred")]
                    for r in rows if r.get("language") in ("dan", "eng")
                ]
            except OSError:
                time.sleep(2**attempt)
        return key, None

    with concurrent.futures.ThreadPoolExecutor(12) as pool:
        for key, rows in pool.map(one, [k for k in keys if k not in got]):
            if rows is not None:
                got[key] = rows
    out.write_text(json.dumps(got, ensure_ascii=False))
    return got


def ranked(rows: list[list], language: str) -> list[str]:
    """Names in one language, the one most sources agree on first."""
    count: collections.Counter = collections.Counter()
    spelling: dict[str, str] = {}
    for name, lang, _source, _country, preferred in rows:
        if lang != language:
            continue
        name = re.sub(r"\s+", " ", re.sub(r"\(.*?\)", "", name)).strip(" ,;")
        # Bird-ringing codes, and two names in one cell.
        if not 2 < len(name) < 60 or any(c in name for c in ",/.") or (
            name.isupper() and len(name) < 6
        ):
            continue
        key = name.lower()
        count[key] += 2 if preferred else 1
        if key not in spelling or (name[0].isupper() and not name.isupper()):
            spelling[key] = name
    first = {k: i for i, k in enumerate(spelling)}
    return [spelling[k] for k in sorted(count, key=lambda k: (-count[k], first[k]))]


def build(
    checklist: dict, taxonomies: list[list[dict]], fetched: dict, red_list: dict[str, str]
) -> dict:
    en: dict[str, str] = {}
    da: dict[str, list[str]] = {}
    also: dict[str, list[str]] = {}

    # What each model's own tree calls it. They disagree: the camera's says "German
    # Yellowjacket" about the wasp the checklist calls German Wasp.
    called: dict[str, set[str | None]] = collections.defaultdict(set)
    for tree in taxonomies:
        for node in tree:
            called[str(node["taxon_id"])].add(node.get("vernacular_en"))
            key, raw = str(node["taxon_id"]), node.get("vernacular_en")
            latin = node["scientific_name"]
            if node.get("vernacular_da") and node["taxon_id"] > 0:
                da[key] = [n.strip() for n in node["vernacular_da"].split("/") if n.strip()]
            if node["rank"] == "species":
                continue
            better = FAMILIES.get(latin) if node["rank"] == "family" else GENERA.get(latin)
            better = better or (tidy(raw) if raw else None)
            if better and better != raw:
                en[key] = better
    for key, family in checklist["families"].items():
        raw = family.get("vernacular_en")
        better = FAMILIES.get(family["name"]) or (tidy(raw) if raw else None)
        # A family named after itself is a family with no common name.
        if better and better.lower() != family["name"].lower() and better != raw:
            en[key] = better

    for key, species in checklist["species"].items():
        raw, latin, rows = species.get("vernacular_en"), species["name"], fetched.get(key, [])
        english = ranked(rows, "eng")
        others = sorted(n for n in called[key] if n)
        best = raw or (others[0] if others else None)
        shown = SPECIES.get(latin) or (british(best) if best else None)
        if shown and (shown != raw or any(n != shown for n in others)):
            en[key] = shown
        danish = ranked(rows, "dan") + ([red_list[key]] if red_list.get(key) else [])
        held = DANISH.get(latin, []) + da.get(key, [])
        names = held + [n for n in danish if n.lower() not in {h.lower() for h in held}]
        if names:
            da[key] = [n[:1].upper() + n[1:] for n in names[:4]]
        seen = {(shown or "").lower()}
        extra = []
        for name in TYPED.get(latin, []) + ([raw] if raw else []) + others + english:
            if name.lower() not in seen and name.lower() != latin.lower():
                seen.add(name.lower())
                extra.append(name)
        if extra:
            also[key] = extra[:6]
    return {"en": en, "da": da, "also": also}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fetched", type=Path, required=True)
    parser.add_argument("--fetch", action="store_true")
    args = parser.parse_args()
    load = lambda name: json.loads((MODEL / name).read_text())  # noqa: E731
    checklist = load("checklist.json")
    fetched = (
        fetch([*checklist["species"], *checklist["families"]], args.fetched)
        if args.fetch else json.loads(args.fetched.read_text())
    )
    names = build(checklist, [load("audio_taxonomy.json"), load("taxonomy.json")], fetched,
                  load("redlist.json").get("vernacular_da", {}))
    out = MODEL / "names.json"
    out.write_text(json.dumps(names, ensure_ascii=False, indent=0, sort_keys=True) + "\n")
    danish = sum(k in names["da"] for k in checklist["species"])
    print(f"{danish} of {len(checklist['species'])} species have a Danish name")


if __name__ == "__main__":
    main()
