"""Write shared/model/outlines.json and the silhouettes it points at.

    python tools/build_outlines.py

"What shape was it?" is worth more than size, colour or month put together: knowing the family
puts the right beetle among the first twenty photographs four times in five, against one in
three for the month alone (VERIFICATION.md §99). Nobody knows families, but everybody can point
at the one with the long antennae.

- `fits`      families, or a genus where one family holds two shapes (*Bombus* is not a bee to
              look at). A genus named here is taken out of its family's outline.
- `mistaken`  what this gets picked for by mistake: a hoverfly for a wasp, most of all.

Silhouettes are from PhyloPic, public domain or CC BY, and each keeps its credit.
"""

from __future__ import annotations

import io
import json
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODEL = ROOT / "shared" / "model"
PICTURES = ROOT / "app" / "src" / "main" / "assets" / "outlines"

CHOSEN = json.loads((Path(__file__).parent / "outline_pictures.json").read_text())

MICRO_MOTHS = (
    "Tortricidae Crambidae Pyralidae Gelechiidae Gracillariidae Nepticulidae Yponomeutidae "
    "Plutellidae Oecophoridae Depressariidae Adelidae Alucitidae Peleopodidae Psychidae Ethmiidae "
    "Lypusidae Tineidae Ypsolophidae Choreutidae Argyresthiidae Momphidae Elachistidae "
    "Coleophoridae Incurvariidae Glyphipterigidae Lyonetiidae Tischeriidae Stathmopodidae "
    "Cosmopterigidae Micropterigidae Praydidae Epermeniidae Eriocraniidae Bucculatricidae "
    "Batrachedridae Schreckensteiniidae Autostichidae Opostegidae Scythrididae Bedelliidae "
    "Blastobasidae Roeslerstammiidae Pterophoridae Nolidae"
)
SMALL_BEETLES = (
    "Dermestidae Latridiidae Nitidulidae Histeridae Phalacridae Silvanidae Scirtidae Ciidae "
    "Endomychidae Anobiidae Ptinidae Byrrhidae Monotomidae Tetratomidae Cerylonidae Kateretidae "
    "Leiodidae Erotylidae Cryptophagidae Throscidae Corylophidae Mycetophagidae Zopheridae "
    "Mycetaeidae Sphindidae Trogossitidae Byturidae Anthicidae Scraptiidae Mordellidae "
    "Phloiophilidae Nosodendridae Heteroceridae Dryopidae"
)
SMALL_FLIES = (
    "Drosophilidae Sphaeroceridae Agromyzidae Chloropidae Phoridae Opomyzidae Heleomyzidae "
    "Ephydridae Lauxaniidae Psilidae Pallopteridae Platystomatidae Sepsidae Anthomyzidae "
    "Tephritidae Ulidiidae Sciomyzidae Dryomyzidae Micropezidae Chamaemyiidae Asteiidae "
    "Platypezidae Scenopinidae Lonchopteridae Dolichopodidae Heterocheilidae Helcomyzidae "
    "Coelopidae Hybotidae Empididae"
)
MIDGES = (
    "Culicidae Chironomidae Cecidomyiidae Sciaridae Ceratopogonidae Mycetophilidae Psychodidae "
    "Simuliidae Anisopodidae Bibionidae Scatopsidae Keroplatidae Diadocidiidae Ditomyiidae "
    "Thaumaleidae"
)

# (group, heading, key, label, hint, fits, mistaken)
OUTLINES = [
    ("Birds", "", "duck", "Duck", "Swimming, flat bill", "Anatidae", "Podicipedidae Rallidae"),
    ("Birds", "", "goose", "Goose or swan", "Big, long neck",
     "Anser Branta Cygnus Alopochen Tadorna", "Anatidae"),
    ("Birds", "", "coot", "Coot or moorhen", "Dark, by the water", "Rallidae", "Podicipedidae"),
    ("Birds", "", "diver", "Diver, grebe or cormorant", "Low in the water, dives",
     "Gaviidae Podicipedidae Phalacrocoracidae", "Mergus Mergellus Alcidae"),
    ("Birds", "", "gull", "Gull or tern", "White and grey, long wings",
     "Laridae Stercorariidae", "Sulidae Procellariidae"),
    ("Birds", "", "seabird", "Out at sea", "Upright, or gliding low",
     "Alcidae Sulidae Procellariidae Hydrobatidae Diomedeidae", "Stercorariidae"),
    ("Birds", "", "wader", "Wader", "Long legs or bill, on mud or shore",
     "Scolopacidae Charadriidae Haematopodidae Recurvirostridae Burhinidae Glareolidae",
     "Rallidae"),
    ("Birds", "", "heron", "Heron, stork or crane", "Tall, very long legs",
     "Ardeidae Ciconiidae Gruidae Threskiornithidae Pelecanidae", ""),
    ("Birds", "", "prey", "Bird of prey", "Hooked bill, soars or hovers",
     "Accipitridae Falconidae Pandionidae", "Corvidae Cuculidae Stercorariidae"),
    ("Birds", "", "owl", "Owl", "Big round head", "Strigidae Tytonidae", "Caprimulgidae"),
    ("Birds", "", "crow", "Crow or magpie", "Strong bill", "Corvidae", "Turdus"),
    ("Birds", "", "pigeon", "Pigeon or dove", "Small head, plump",
     "Columbidae Pteroclididae", ""),
    ("Birds", "", "pheasant", "Pheasant or partridge", "Runs on the ground",
     "Phasianidae Otididae", ""),
    ("Birds", "", "woodpecker", "Woodpecker", "Clings to trunks", "Picidae", "Sittidae"),
    ("Birds", "", "creeper", "Creeps on bark", "Tiny, up or down a trunk",
     "Certhiidae Sittidae", "Troglodytidae"),
    ("Birds", "", "swallow", "Swallow or swift", "Always in the air",
     "Hirundinidae Apodidae", "Meropidae"),
    ("Birds", "", "thrush", "Thrush or starling", "Hops or runs on grass",
     "Turdidae Sturnidae Oriolidae Cinclidae", "Bombycillidae Laniidae"),
    ("Birds", "", "wagtail", "Wagtail, pipit or lark", "Walks, slim, open ground",
     "Motacillidae Alaudidae Oenanthe Calcariidae", "Emberizidae"),
    ("Birds", "", "tit", "Tit", "Small and round, acrobatic",
     "Paridae Aegithalidae Panuridae Remizidae Regulidae", "Phylloscopidae"),
    ("Birds", "", "slim", "Small, thin bill", "Robins, warblers, flycatchers",
     "Muscicapidae Sylviidae Phylloscopidae Acrocephalidae Locustellidae Troglodytidae "
     "Prunellidae Cisticolidae Cettiidae Parulidae Vireonidae",
     "Regulidae Paridae Motacillidae"),
    ("Birds", "", "finch", "Small, thick bill", "Finches, sparrows, buntings",
     "Fringillidae Passeridae Emberizidae Passerellidae Calcariidae",
     "Prunellidae Alaudidae Paridae"),
    ("Birds", "", "kingfisher", "Unlike any of these", "Kingfisher, hoopoe, cuckoo, shrike",
     "Alcedinidae Upupidae Meropidae Coraciidae Cuculidae Caprimulgidae Laniidae Bombycillidae "
     "Psittacidae", ""),

    ("Insects", "Butterflies and moths", "butterfly", "Butterfly", "Flies by day",
     "Nymphalidae Pieridae Lycaenidae Papilionidae Riodinidae", "Hesperiidae Geometridae"),
    ("Insects", "Butterflies and moths", "skipper", "Skipper", "Small, darting, thick body",
     "Hesperiidae", "Lycaenidae"),
    ("Insects", "Butterflies and moths", "burnet", "Burnet or clearwing",
     "By day, red and black, or like a wasp", "Zygaenidae Sesiidae", "Erebidae"),
    ("Insects", "Butterflies and moths", "hawkmoth", "Hawk-moth", "Large, pointed wings",
     "Sphingidae Saturniidae", "Notodontidae"),
    ("Insects", "Butterflies and moths", "stoutmoth", "Stout moth", "Thick body, wings like a roof",
     "Noctuidae Erebidae Notodontidae Lasiocampidae Hepialidae Cossidae Endromidae Brahmaeidae "
     "Limacodidae", "Nolidae Drepanidae Geometridae"),
    ("Insects", "Butterflies and moths", "flatmoth", "Flat moth", "Thin body, wings spread flat",
     "Geometridae Drepanidae", "Crambidae Erebidae"),
    ("Insects", "Butterflies and moths", "tinymoth", "Tiny moth", "Narrow, under 15 mm or so",
     MICRO_MOTHS, "Noctuidae Geometridae"),

    ("Insects", "Beetles", "ladybird", "Ladybird", "Round and domed", "Coccinellidae",
     "Chrysomelidae Endomychidae"),
    ("Insects", "Beetles", "ground", "Ground beetle", "Long legs, runs fast",
     "Carabidae Tenebrionidae Melandryidae Pythidae Salpingidae", "Staphylinidae Trogidae"),
    ("Insects", "Beetles", "longhorn", "Long antennae", "As long as the body, or nearly",
     "Cerambycidae", "Oedemeridae Cantharidae"),
    ("Insects", "Beetles", "soldier", "Long and soft", "On flowers",
     "Cantharidae Lampyridae Oedemeridae Pyrochroidae Lycidae Malachiidae Melyridae Dasytidae "
     "Cleridae Meloidae Drilidae Lymexylidae Ripiphoridae Dascillidae Megalopodidae",
     "Cerambycidae Elateridae"),
    ("Insects", "Beetles", "click", "Bullet-shaped", "May click and jump",
     "Elateridae Buprestidae Eucnemidae", "Cantharidae Melandryidae"),
    ("Insects", "Beetles", "chafer", "Chafer or dung beetle", "Heavy, rounded, digs or bumbles",
     "Scarabaeidae Geotrupidae Trogidae", "Hydrophilidae"),
    ("Insects", "Beetles", "stag", "Big jaws", "Large", "Lucanidae Prostomidae", "Carabidae"),
    ("Insects", "Beetles", "weevil", "Weevil", "A snout",
     "Curculionidae Apionidae Brentidae Attelabidae Rhynchitidae Brachyceridae Dryophthoridae "
     "Anthribidae", ""),
    ("Insects", "Beetles", "leaf", "Small and shiny", "On leaves, often metallic",
     "Chrysomelidae " + SMALL_BEETLES, "Coccinellidae"),
    ("Insects", "Beetles", "rove", "Rove beetle", "Short wing cases, long tail end",
     "Staphylinidae", "Forficulidae"),
    ("Insects", "Beetles", "water", "Water beetle", "Swims or dives",
     "Dytiscidae Hydrophilidae Haliplidae Noteridae Gyrinidae Hygrobiidae Helophoridae "
     "Hydraenidae Elmidae", ""),

    ("Insects", "Bees, wasps and ants", "bumblebee", "Bumblebee", "Round and furry", "Bombus",
     "Volucella Bombyliidae Anthophora"),
    ("Insects", "Bees, wasps and ants", "bee", "Other bee", "Slim to medium, some fur",
     "Apidae Andrenidae Halictidae Megachilidae Colletidae Melittidae", "Syrphidae"),
    ("Insects", "Bees, wasps and ants", "wasp", "Wasp", "Narrow waist, black and yellow",
     "Vespidae Eumenidae Crabronidae Sphecidae Pompilidae Tiphiidae Sapygidae Mutillidae "
     "Chrysididae", "Syrphidae Sesiidae Conopidae Nomada Siricidae"),
    ("Insects", "Bees, wasps and ants", "ichneumon", "Very thin wasp",
     "Long antennae, maybe a long tail",
     "Ichneumonidae Braconidae Evaniidae Ibaliidae Chalcididae Pteromalidae Diapriidae Dryinidae "
     "Megaspilidae Encyrtidae", "Tenthredinidae"),
    ("Insects", "Bees, wasps and ants", "sawfly", "Sawfly", "Wasp-like with no waist",
     "Tenthredinidae Argidae Cimbicidae Diprionidae Pamphiliidae Siricidae Xiphydriidae Cephidae "
     "Xyelidae", "Ichneumonidae"),
    ("Insects", "Bees, wasps and ants", "ant", "Ant", "", "Formicidae", "Mutillidae"),
    ("Insects", "Bees, wasps and ants", "gall", "A gall on a leaf",
     "The growth, not the insect in it", "Cynipidae", "Cecidomyiidae"),

    ("Insects", "Flies", "hoverfly", "Hoverfly", "Hovers, often striped", "Syrphidae",
     "Vespidae Stratiomyidae"),
    ("Insects", "Flies", "housefly", "Like a house fly", "Bristly, grey, green or blue",
     "Muscidae Calliphoridae Tachinidae Sarcophagidae Anthomyiidae Scathophagidae Polleniidae "
     "Fanniidae Oestridae", "Syrphidae"),
    ("Insects", "Flies", "horsefly", "Horse fly or soldier fly", "Broad and flat, big eyes",
     "Tabanidae Stratiomyidae Xylomyidae Hippoboscidae Athericidae Acroceridae", "Syrphidae"),
    ("Insects", "Flies", "robber", "Robber or snipe fly", "Long body, sits and waits",
     "Conopidae Asilidae Rhagionidae Therevidae Empididae Xylophagidae", "Dolichopodidae"),
    ("Insects", "Flies", "beefly", "Bee fly", "Furry, hovers, long tongue", "Bombyliidae",
     "Bombus"),
    ("Insects", "Flies", "cranefly", "Crane fly", "Very long, dangling legs",
     "Tipulidae Limoniidae Pediciidae Ptychopteridae Trichoceridae Cylindrotomidae", ""),
    ("Insects", "Flies", "mosquito", "Mosquito, midge or gnat", "Thin and weak",
     MIDGES, "Trichoceridae Limoniidae"),
    ("Insects", "Flies", "smallfly", "Tiny fly", "Under 5 mm or so, some with patterned wings",
     SMALL_FLIES, "Anthomyiidae"),

    ("Insects", "Bugs", "shield", "Shield bug", "Flat and shield-shaped",
     "Pentatomidae Acanthosomatidae Scutelleridae Cydnidae Thyreocoridae", "Coreidae"),
    ("Insects", "Bugs", "narrowbug", "Narrow bug", "Longer than wide, crossed wings",
     "Miridae Coreidae Rhopalidae Lygaeidae Rhyparochromidae Pyrrhocoridae Nabidae Anthocoridae "
     "Reduviidae Alydidae Berytidae Aradidae Tingidae Cymidae Blissidae Artheneidae Geocoridae "
     "Piesmatidae Cimicidae Microphysidae Saldidae Ceratocombidae Hebridae", "Pentatomidae"),
    ("Insects", "Bugs", "hopper", "Leafhopper", "Small, jumps, wings like a roof",
     "Cicadellidae Aphrophoridae Cercopidae Delphacidae Cixiidae Membracidae Issidae Caliscelidae "
     "Psyllidae Triozidae Liviidae", ""),
    ("Insects", "Bugs", "aphid", "Aphid or barklouse", "Tiny and soft, often in crowds",
     "Aphididae Adelgidae Eriococcidae Coccidae Psocidae Caeciliusidae Elipsocidae Peripsocidae "
     "Mesopsocidae Trogiidae Ectopsocidae Stenopsocidae Psyllipsocidae Paracaeciliidae "
     "Amphipsocidae Lachesillidae Philotarsidae", "Psyllidae"),
    ("Insects", "Bugs", "skater", "Pond skater", "On top of the water",
     "Gerridae Veliidae Hydrometridae Mesoveliidae", ""),
    ("Insects", "Bugs", "boatman", "Water bug", "Under water",
     "Corixidae Notonectidae Nepidae Naucoridae Pleidae Micronectidae Aphelocheiridae", ""),

    ("Insects", "Others", "dragonfly", "Dragonfly", "Rests with wings out",
     "Libellulidae Aeshnidae Corduliidae Gomphidae Cordulegastridae", ""),
    ("Insects", "Others", "damselfly", "Damselfly", "Thin, usually folds its wings",
     "Coenagrionidae Calopterygidae Lestidae Platycnemididae", ""),
    ("Insects", "Others", "grasshopper", "Grasshopper", "Short antennae, jumps",
     "Acrididae Tetrigidae", "Tettigoniidae"),
    ("Insects", "Others", "cricket", "Bush-cricket or cricket", "Very long antennae",
     "Tettigoniidae Gryllidae Rhaphidophoridae Gryllotalpidae Mantidae", "Acrididae"),
    ("Insects", "Others", "earwig", "Earwig", "Pincers",
     "Forficulidae Labiduridae Spongiphoridae", "Staphylinidae"),
    ("Insects", "Others", "cockroach", "Cockroach", "Flat, long antennae",
     "Ectobiidae Blattidae", "Carabidae"),
    ("Insects", "Others", "silverfish", "Silverfish or bristletail", "No wings, three tails",
     "Lepismatidae Machilidae", ""),
    ("Insects", "Others", "lacewing", "Lacewing or alderfly", "Clear or smoky net-like wings",
     "Chrysopidae Hemerobiidae Sialidae Raphidiidae Sisyridae Myrmeleontidae Osmylidae "
     "Coniopterygidae", ""),
    ("Insects", "Others", "scorpionfly", "Scorpionfly", "Long beak, spotted wings",
     "Panorpidae Boreidae", ""),
    ("Insects", "Others", "caddis", "Caddisfly", "Moth-like, by water, long antennae",
     "Limnephilidae Leptoceridae Phryganeidae Polycentropodidae Hydroptilidae Goeridae "
     "Sericostomatidae Hydropsychidae Molannidae Psychomyiidae Beraeidae Rhyacophilidae Ecnomidae "
     "Lepidostomatidae Philopotamidae Glossosomatidae Brachycentridae", "Tortricidae"),
    ("Insects", "Others", "mayfly", "Mayfly", "Wings held up, long tails",
     "Caenidae Baetidae Ephemeridae Heptageniidae Ephemerellidae Leptophlebiidae Siphlonuridae",
     ""),
    ("Insects", "Others", "stonefly", "Stonefly", "Flat, by streams, two tails",
     "Nemouridae Leuctridae Perlodidae Taeniopterygidae Capniidae", ""),

    ("Arachnids", "", "orb", "Orb weaver", "In a round web, large back end",
     "Araneidae", "Theridiidae Tetragnathidae"),
    ("Arachnids", "", "longjaw", "Stretched out", "Long and thin, legs together",
     "Tetragnathidae Uloboridae", "Philodromidae"),
    ("Arachnids", "", "comb", "Round back end", "In a messy web",
     "Theridiidae Nesticidae Mimetidae Theridiosomatidae", "Araneidae Linyphiidae"),
    ("Arachnids", "", "money", "Tiny and dark", "Under 4 mm, sheet webs",
     "Linyphiidae Dictynidae Hahniidae Oonopidae Ochyroceratidae", "Theridiidae"),
    ("Arachnids", "", "wolf", "Runs on the ground", "Long legs, no web, may carry eggs",
     "Lycosidae Pisauridae Zoropsidae Cybaeidae Oxyopidae", "Agelenidae Gnaphosidae"),
    ("Arachnids", "", "funnel", "Funnel web or house spider", "Large, hairy, fast",
     "Agelenidae Amaurobiidae Segestriidae Eresidae Atypidae", "Lycosidae"),
    ("Arachnids", "", "hunter", "Pale or grey hunter", "At night, or in rolled leaves",
     "Gnaphosidae Clubionidae Anyphaenidae Miturgidae Cheiracanthiidae Liocranidae Phrurolithidae "
     "Dysderidae Sparassidae Scytodidae Zodariidae", "Lycosidae"),
    ("Arachnids", "", "jumper", "Jumping spider", "Small, big eyes, jumps", "Salticidae", ""),
    ("Arachnids", "", "crab", "Crab spider", "Long front legs, on flowers",
     "Thomisidae Philodromidae", ""),
    ("Arachnids", "", "daddy", "Cellar spider", "Very long legs, indoors", "Pholcidae",
     "Phalangiidae"),
    ("Arachnids", "", "harvest", "Harvestman", "One round body, thread legs",
     "Phalangiidae Sclerosomatidae Nemastomatidae Trogulidae", "Pholcidae"),
    ("Arachnids", "", "pseudo", "Tiny with pincers", "",
     "Neobisiidae Chernetidae Cheliferidae", ""),
    ("Arachnids", "", "mite", "Tick or mite", "Or a gall on a leaf",
     "Ixodidae Eriophyidae Trombidiidae Tetranychidae Proctophyllodidae Analgidae Tarsonemidae "
     "Pteronyssidae Phytoptidae Psoroptoididae Xolalgidae Falculiferidae Trouessartiidae "
     "Freyanidae Gabuciniidae Avenzoariidae Alloptidae", ""),
]


def picture(url: str, out: Path) -> None:
    """Black on nothing, 240 px on the long side. Greys become half-transparent."""
    from PIL import Image, ImageChops, ImageOps

    with urllib.request.urlopen(url, timeout=60) as response:
        image = Image.open(io.BytesIO(response.read())).convert("RGBA")
    ink = ImageChops.multiply(ImageOps.invert(image.convert("RGB")).convert("L"), image.split()[3])
    ink = ink.crop(ink.point(lambda v: 255 if v > 24 else 0).getbbox())
    ink.thumbnail((240, 240), Image.LANCZOS)
    flat = Image.new("RGBA", ink.size, (0, 0, 0, 0))
    flat.putalpha(ink)
    flat.save(out, optimize=True)


def main() -> None:
    checklist = json.loads((MODEL / "checklist.json").read_text())
    families = {f["name"] for f in checklist["families"].values()}
    genera = {s["name"].split()[0] for s in checklist["species"].values()}
    PICTURES.mkdir(parents=True, exist_ok=True)
    rows = []
    for group, heading, key, label, hint, fits, mistaken in OUTLINES:
        for name in f"{fits} {mistaken}".split():
            # A typo here is a family that no outline ever finds.
            if name not in families | genera:
                print(f"  {key}: {name} is not on the Danish list")
        source = CHOSEN[key]
        if not (PICTURES / f"{key}.png").exists():
            picture(source["url"], PICTURES / f"{key}.png")
        rows.append({
            "group": group, "heading": heading, "key": key, "label": label, "hint": hint,
            "fits": fits.split(), "mistaken": mistaken.split(),
            "credit": source["credit"], "licence": source["licence"],
        })
    out = MODEL / "outlines.json"
    out.write_text(json.dumps(rows, ensure_ascii=False, indent=1) + "\n")
    print(len(rows), "outlines")


if __name__ == "__main__":
    main()
