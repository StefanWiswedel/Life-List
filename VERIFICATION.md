# Verification of the build prompt

§9 of the build prompt asks for its own checkable claims to be verified against current
documentation rather than trusted. This is that pass. Findings are ordered by how much they
change the plan.

Checked 16 August 2026.

---

## 1. NNAPI is deprecated — §4.1 needs rewriting

**Claim:** "ONNX Runtime Mobile (NNAPI execution provider, CPU fallback)".

**Finding:** NNAPI was deprecated in **Android 15 (API 35)** — which is exactly the `targetSdk`
the prompt specifies in §1.6. Google's migration guide points to TFLite in Play Services or
AICore, neither of which is a route for an ONNX ViT.

The prompt already hedges — "If NNAPI is slower than XNNPACK CPU on this device — which happens
with quantised ViTs — measure and pick the winner." That instinct was right, and it is now
stronger than a performance question: building the primary inference path on a deprecated API
for a sideloaded app with a multi-year life is a bad trade even if it benchmarks well today.

**Complication.** XNNPACK is not the clean alternative the prompt assumes. ONNX Runtime's
XNNPACK EP supports **2-D MatMul and Gemm only**. A ViT's attention blocks are batched 3-D/4-D
MatMuls, so XNNPACK would claim the patch-embedding Conv and little else — the transformer body
falls back to the CPU EP anyway.

**Also ruled out:** the QNN EP is Qualcomm-only. The Pixel 6a is Tensor G1, so it is not
available regardless.

**Proposal:** default to the plain **CPU EP** with an explicitly tuned intra-op thread count,
treat XNNPACK as a measured variant rather than the target, and drop NNAPI to an
opt-in-behind-a-flag experiment at most. Benchmark all three on the actual device before
committing — but plan for CPU. This makes the 1.5 s budget in §4.1 the number to watch, and it
may be tight for an INT8 ViT-B/16 on a Tensor G1. If it misses, the honest levers are a smaller
input resolution or a distilled backbone, not a deprecated accelerator.

*Needs your call — see the open questions at the end.*

## 2. BioCLIP v1 — every claim checks out

Verified against `imageomics/bioclip`'s `open_clip_config.json` rather than assumed from CLIP
defaults, as §2.2 instructs:

| §2.2 claim | actual | verdict |
|---|---|---|
| ViT-B/16 | `patch_size: 16`, `width: 768`, `layers: 12` | correct |
| embedding 512-d | `embed_dim: 512` | correct |
| input resolution | `image_size: 224` | correct |
| normalisation | `0.48145466, 0.4578275, 0.40821073` / `0.26862954, 0.26130258, 0.27577711` | correct |

The constants *are* the OpenAI CLIP values, because BioCLIP v1 was fine-tuned from the OpenAI
ViT-B/16 checkpoint and kept its preprocessing. Verified rather than inherited — the distinction
matters because BioCLIP 2 does not necessarily follow.

Training data is TreeOfLife-10M, ~450K taxa with common names where available. OpenCLIP load
string: `hf-hub:imageomics/bioclip`.

These are now baked into `shared/taxonomy-spec.md` §5 and `model_meta.json`.

**One thing to consider:** there is also an `imageomics/bioclip-vit-b-16-inat-only` checkpoint —
same architecture, trained on the iNat subset alone. Since our downstream corpus is iNaturalist
Denmark, it is worth embedding a sample through both and comparing linear-probe accuracy before
committing to the general checkpoint. Cheap to test, potentially free accuracy.

## 3. iNaturalist open data — mostly right, one correction

**Correction:** §3 stage 2 describes "compressed TSVs" as separate files. The bucket actually
publishes a single archive, `inaturalist-open-data-latest.tar.gz` (plus dated monthly snapshots),
containing six tab-separated files: `observations`, `observers`, `photos`, `taxa`,
`observations_projects`, `projects`. Plan the Colab stage around one large download and extract,
not six.

Photo paths confirmed as `s3://inaturalist-open-data/photos/[photo_id]/[size].[ext]`, with sizes
original / large / medium / small / thumb / square. **Use `medium` (500 px)** — we resize to 224
anyway, and it cuts the download by roughly an order of magnitude versus `original`.

**Still unverified:** how `quality_grade` (research-grade) is represented in the observations
table, and the exact licence column values. The public README does not document the columns. I
will confirm these against the actual file headers during stage 2 rather than guess — it is a
five-minute check once the archive is open, and guessing would silently corrupt the filter.

## 4. Competitor read — from your screenshots

Sharper than "not like Seek and Arter":

**Arter already does multi-photo.** Its Billedgenkendelse screen says *"Tilføj gerne flere fotos
(maks 5). Jo flere fotos jo bedre resultat"* — the same cap as §1.2. So multi-image is not the
differentiator. What Arter does with it is: for a moth it returned **Gåsefod-bladmåler /
*Pelurga comitata* — "Vi er 80% sikre på denne artsbestemmelse"**. A species-level binomial at
80% confidence, with no honest fallback to genus or subfamily.

That is precisely the bug §1.3 defines. **The rollup is the product.** Everything else here has
an equivalent in an app your user already has installed; nothing else does this.

Worth stating in the README in those terms, because it also sets the evaluation priority: rollup
accuracy and calibration are the metrics that justify the app's existence, and leaf top-1 is a
diagnostic, not the headline.

**Seek** confirms the §4.2 grouping model (Mammals / Insects / Birds / Plants / Fungi …,
collapsible, per-group counts) — the structure is right and worth matching. Its hexagonal
achievement badges and full-screen "YOU OBSERVED A NEW SPECIES!" celebration are exactly the
gamification §7 rules out.

**Palette confirmation:** both Danish/Seek apps are green-chromed, so §7's avoidance is
well-founded. Notably the third app in your screenshots — the acoustic session view — uses a warm
cream and amber palette that sits much closer to the herbarium direction than either green app,
and gets tabular confidence figures right. Useful visual reference for §7 even though it is a
different modality.

## 5. Unchanged claims

GBIF backbone taxonomy and `country=DK` occurrence filtering (§3 stage 1) are as described.
Observation-level splitting (§3 stage 3), the rollup algorithm (§2.4), and the golden-file parity
requirement (§6) all stand — the spec now pins the parts the prompt left ambiguous (tie-breaking,
float accumulation order, threshold inclusivity).

---

# Second pass — 17 August 2026

Checked from a Cowork cloud session that, unlike the sandbox this repo was written in, could
reach Maven Central, GBIF and the iNaturalist bucket. So these are measurements, not readings.

## 6. CI had never run — the Gradle wrapper was never committed

`.github/workflows/core.yml` ends with `./gradlew :core:test --no-daemon`. `gradlew`,
`gradlew.bat` and `gradle/wrapper/` were not in the tree — only `gradle/libs.versions.toml`.
`git log --diff-filter=A -- gradlew` returns nothing, so they were never committed at all: the
sandbox could not reach the Gradle distribution server, and the gap went unnoticed because the
workflow's red X looked like the known network limitation.

So the "written, never compiled" row in `CLAUDE.md` was optimistic in one direction and
pessimistic in the other: nothing had ever compiled it, *and* nobody would have found out.

**Fixed.** Wrapper pinned at Gradle 8.10.2, committed with the exec bit set. `:core:test`
compiles and passes all five `RollupGoldenTest` cases, including `every golden case reproduces
exactly`. The Kotlin and Python rollups are now demonstrated to agree rather than asserted to.

**Note for a fresh laptop:** `core` pins `jvmToolchain(17)`, so a machine with only a newer JDK
fails with `Cannot find a Java installation ... languageVersion=17`. Either install a JDK 17 or
add the `foojay-resolver-convention` plugin to `settings.gradle.kts` and let Gradle fetch one.

## 7. The iNaturalist archive is 34 GB, not 4.5 GB — §3 and BUILD.md §8 are stale

`BUILD.md` line 387 carries the 2021 figures: 4.5 GB compressed, 11.6 GB uncompressed, 42M
observations. Measured today by `Content-Length`:

| file | size |
|---|---|
| `inaturalist-open-data-latest.tar.gz` | **34.2 GB** (Last-Modified 27 Jul 2026) |
| `observations.csv.gz` | 12.7 GB |
| `photos.csv.gz` | 19.6 GB |
| `taxa.csv.gz` | 39.5 MB |
| `observers.csv.gz` | 16.6 MB |

The "budget ~20–30 GB free" advice in BUILD.md §8 is therefore wrong by a factor of two or more.
Downloading the tarball alone needs 34 GB before a single row is read.

## 8. The bucket *does* publish the tables separately — correcting finding §3

Finding §3 above says the bucket "publishes a single archive … not six" and tells you to plan
around one large download. That is wrong. The per-table `.csv.gz` files listed in §7 exist at the
bucket root and are individually addressable.

This is not pedantry, it is what makes the stage runnable on a normal disk. `cli/images.py`
already reads observations to completion *before* it opens photos, and `open_table` already
accepts a directory of `.csv.gz` files. So the two tables never need to be resident together:
fetch observations (12.7 GB) → filter → cache the Danish subset → delete → fetch photos
(19.6 GB) → filter against the surviving uuids → delete. Peak disk is 20 GB, not 34 GB, and no
uncompressed copy is ever written.

That sequencing is what `tools/stage2_sequenced.py` does. It calls the same
`filter_observation_chunks` / `filter_photo_chunks` / `coverage` functions with the same
`DENMARK_BBOX`; only the I/O order differs.

## 9. Stage 1 was ~50 hours; it is now ~40 minutes

`GbifClient._get` did `session = self._session or requests` — and nothing ever passed a session,
so every call went through the module-level `requests.get`, which opens and TLS-handshakes a new
connection each time. Stage 1 makes three calls per taxon (`species`, `vernacularNames`,
`synonyms`) across a default 20,000 taxa: 60,000 handshakes.

Measured, 100 taxa, clean network:

| | per taxon | 20,000 taxa |
|---|---|---|
| original (new connection per call) | ~9 s* | ~50 h |
| pooled session, `--workers 1` | 0.81 s | ~4.5 h |
| pooled session, `--workers 8` | **0.13 s** | **~43 min** |

\* the 9 s figure was measured while a 12.7 GB download was saturating the link, so treat it as
indicative rather than exact. The clean serial-to-concurrent comparison is the 6.2× in the last
two rows; connection reuse accounts for the rest.

`GbifClient` already took a `session` argument — it was simply never used. The fix is a pooled
`requests.Session` created on first use, plus a `--workers` flag on `lifelist-taxa`.

**Determinism is preserved deliberately.** `ThreadPoolExecutor.map` yields in submission order,
so `taxa_raw.json` is byte-identical at 1 worker and 8 — verified live (100 taxa, both settings,
identical output) and in unit tests where the fake client sleeps longer on odd-numbered keys, so
a completion-ordered implementation would fail. This matters because leaf indices are assigned
from this ordering and a reshuffle silently invalidates every exported model.

## 10. GBIF's facet endpoint is not perfectly reproducible — stage 1's candidate list can drop a common species

One paired run came back different: the serial list contained *Columba palumbus* (wood pigeon,
704,651 Danish occurrences — top five nationally) and the concurrent list did not, with the
remaining 49 taxa in identical relative order.

Chased down, because an ordering bug here would be serious:

- three back-to-back direct calls to `/occurrence/search?facet=speciesKey` returned **identical**
  1,000-key pages, wood pigeon included;
- a clean re-run of the same serial/concurrent pair was **byte-identical**;
- the shared 49 taxa were in identical order in both, which is not what a race would produce.

So this is transient flakiness in GBIF's faceting, not in our fetch. But the consequence is real
and belongs on the record: **stage 1's candidate list is not guaranteed reproducible, and the
failure mode is a silently missing species rather than an error.** A wood pigeon dropping out of
a Danish organism identifier is not a subtle defect.

*Needs your call:* once you commit to a taxon set, the key list should be frozen as a checked-in
fixture and re-fetches diffed against it, rather than re-derived from a live facet query each
time. Cheap, and it converts a silent omission into a visible diff.

## 11. Stage 1 ran: 19,998 taxa — with six duplicate keys

Full run, `--workers 8`, 39 minutes (14:48–15:27). 19,998 taxa, 229,993 synonyms, 2 keys skipped.

| | |
|---|---|
| ranks | species only (19,998) |
| status | ACCEPTED 19,803, DOUBTFUL 195 |
| kingdoms | Animalia 9,869 · Fungi 4,769 · Plantae 3,833 · Bacteria 822 · Chromista 586 · Protozoa 102 · Viruses 16 |
| Danish vernaculars | 11,138 (56%) |
| English vernaculars | 10,528 (53%) |
| occurrences | 776,374 (*Anas platyrhynchos*) down to 14 |

**Defect found: six taxa appear twice.** `parse_backbone_record` keys on
`nubKey or key or usageKey`, and GBIF's facet can return two distinct `speciesKey`s that resolve
to the same nub key. The pairs:

| key | name | occurrences |
|---|---|---|
| 1536449 | *Episyrphus balteatus* | 4,716 + 4,718 |
| 2493551 | *Locustella luscinioides* | 4,710 + 4,718 |
| 3146791 | *Erigeron canadensis* | 4,695 + 4,701 |
| 2325755 | *Ampharete finmarchica* | 1,696 + 1,696 |
| 2529223 | *Cortinarius anserinus* | 847 + 847 |
| 7351210 | *Protoperidinium depressum* | 847 + 847 |

Not fatal — `build_taxonomy_nodes` already does `if taxon.key in nodes: continue`, so the
taxonomy tree gets one node. But the *occurrence count is split across both rows*, so a
hoverfly with ~9,400 Danish records is recorded twice as ~4,700. Anything that ranks or
thresholds on `occurrences` reads those six as half as common as they are.

Deliberately not fixed here: merging duplicates means choosing whether to sum the counts or take
the max, and that is a judgement about what a GBIF facet split means. Six rows in 19,998, so it
changes nothing structural — but it should be an explicit decision with a test, not a silent
`max()`.

## 12. Stage 2 ran: the number the build has been waiting for

Full run, 17 Aug 2026, against the 27 July 2026 snapshot.

| | |
|---|---|
| research-grade Danish observations | 1,019,878 |
| openly licensed photos of those | 1,531,899 |
| taxa with at least one usable photo | 12,483 |

| min observations | taxa | photos (capped 500/taxon) |
|---|---|---|
| 50 | 2,378 | 725,459 |
| 80 | 1,903 | 673,499 |
| 120 | 1,509 | 608,546 |
| 200 | 1,085 | 502,865 |

Breakdown by group, because "1,903 taxa" does not say whether they are worth having:

| group | 50 | 80 | 120 | 200 |
|---|---|---|---|---|
| Insects | 1,053 | 819 | 642 | 439 |
| Plants | 748 | 622 | 501 | 380 |
| Birds | 207 | 183 | 160 | 136 |
| Fungi | 131 | 95 | 66 | 40 |
| Arachnids | 72 | 51 | 41 | 26 |
| Molluscs | 54 | 42 | 34 | 22 |
| Mammals | 29 | 26 | 20 | 13 |
| Ray-finned fish | 18 | 12 | 4 | 1 |
| Amphibians | 11 | 9 | 9 | 7 |
| Reptiles | 6 | 5 | 5 | 5 |
| Other animals | 39 | 33 | 22 | 12 |

**The schema questions in §3 are closed.** `quality_grade == "research"` and the licence column
values are as coded — `assert_columns` passed and a million rows survived, which is not what a
wrong guess looks like.

**Two things worth noticing before picking a threshold.** Danish herpetofauna is a floor, not a
curve: 6 reptiles and 11 amphibians at 50, and 5 and 7 at 200. Tightening the threshold barely
costs you there, because that is close to the country's actual species count. Fish are the
opposite — 18 at 50 collapsing to 1 at 200, which is a statement about how people photograph
fish, not about Danish waters. Any threshold above ~120 effectively drops the class.

**Timings, for BUILD.md's estimates.** Observations: 3 min download, 13 min filter. Photos: 4 min
download, **2 h 0 min filter** (19.6 GB, checked against a 1.02M-uuid set). Budget three hours
for stage 2, not the "streaming CPU" the plan implies.

## 13. Stage 3 written and exercised — threshold 50, cap 150

**Decided:** `--min-observations 50`, `--max-photos-per-taxon 150`. 2,378 taxa, **333,947
photos**, 291,490 observations. Cap 150 rather than 500 halves the embedding job and costs
almost nothing: the cap only bites on species that are already well covered.

Stage 3 (`lifelist-embed`) is written, and unlike stages 4–6 it is written *because* there is
now somewhere to run it. The rule it respects is the same one: the parts that can silently
corrupt a training set are pure and tested, and the parts that cannot be tested — fetching
bytes, running the model — are injected, the same shape `GbifClient` has.

**Resumability, verified rather than asserted:**

| behaviour | check |
|---|---|
| completed shards are skipped | re-ran, went from 84 pending to 83 |
| a finished run is a no-op | re-ran, "3 done, 0 to go" |
| a hard kill mid-shard does not count as done | dropped a `.npz.tmp` in place, run correctly saw it as pending |
| a dead photo costs one photo, not the shard | unit test with a 404-ing fetcher |
| a shard where *everything* fails still completes | otherwise a permanently dead shard loops forever |

The atomic write matters more than it looks. `np.savez_compressed` appends `.npz` to any path
lacking it, which silently defeated the temp-then-rename on the first attempt and would have
left truncated shards looking finished — training data quietly missing rows, invisible until
accuracy was mysteriously bad. It is written through a file handle now, and there is a test.

**Ran for real against BioCLIP and the S3 photo bucket:** 600 photos, 263 taxa, 3 shards, zero
failures. open_clip reported the preprocessing config as `size (224, 224)`, mean
`0.48145466, 0.4578275, 0.40821073`, std `0.26862954, 0.26130258, 0.27577711` — matching §2
exactly, which is the first time those constants have been confirmed from a loaded model rather
than a config file.

Embeddings sanity-checked: 512-d, unit norm to 4 decimal places, no NaNs, and mean cosine
similarity **0.751 within a taxon against 0.314 across taxa**. The signal is real.

**Throughput.** 6.4 photos/s on this container's 2 Xeon cores, download included. A Ryzen 7 PRO
5850U has 8 Zen 3 cores, so 20–25 photos/s is the reasonable expectation: **4–6 hours** for all
333,947, not the 9–18 estimated before measuring. A T4 would be bound by S3 rather than the
model.

## 14. One photo, two species — found by running stage 3 over the real manifest

The photos table is not one row per photo. A `photo_id` appears under several
`observation_uuid`s, and in the Danish subset **565 photo_ids carry more than one taxon**.
1,367 rows were duplicated overall.

This surfaced as a crash, not as a suspicion: `write_shard` looked its rows up with
`.loc[list_of_ids]` against an index holding duplicates, which returns *every* match, so
`taxon_id` came out length 202 for 200 photos and the shard would not load again. Both are
fixed — the writer de-duplicates before the lookup, and there is a test.

The crash was the lucky part. The underlying data problem is silent and worse:

1. **Label noise.** The same JPEG becomes a training example for two species. The head cannot
   satisfy both, so it learns to be unsure about exactly the pairs a user is most likely to
   confuse.
2. **Leakage the existing assertion cannot see.** `assert_no_observation_leakage` splits on
   observations, which is right. But one photo sitting in two observations can land in train
   *and* validation with every observation still on one side. The split looks clean and the
   validation number is inflated — the precise failure the "split by observation" rule exists
   to prevent, arriving by a route it does not cover.

**Resolved by refusing, not guessing.** `join_photos_to_taxa` now drops any photo whose taxon is
ambiguous and collapses photos duplicated within a single taxon. Dropping 565 photos costs
nothing; assigning one of two labels silently is how a beetle gets filed as a plant.

Revised figures, replacing §12–13:

| | before | after |
|---|---|---|
| photos with a taxon | 1,531,899 | 1,530,595 |
| taxa at threshold 50 | 2,378 | **2,376** |
| manifest at cap 150 | 333,947 | **333,702** |

Two taxa fell below 50 observations once their ambiguous photos were removed, which is the
correct outcome: their coverage was partly other species.

Stage 3 was re-verified end to end after the fix — 700 photos, four shards, an extension from
400 to 700 embedding only the 300 new photos, zero duplicates, manifest fully covered.

## 15. The name index was refusing 17% of the training photos

Stage 4 needs the photos labelled with GBIF keys, because the taxonomy tree is GBIF. The
manifest labels them with **iNaturalist** taxon ids. Nothing in the repo bridges the two —
there is a BirdNET→GBIF bridge (§3.5) but no iNaturalist→GBIF one, so this had to be measured
before stage 4 could be written at all.

Bridging by name through `SynonymIndex` matched **83.0%** of the 2,376 manifest taxa. The 17%
that failed were not obscure: teal, bullfinch, common crossbill, common frog, brown rat,
chanterelle. That is not a plausible failure rate for a Danish species list, so it was a bug,
not a fact.

**Two defects, both in `names.py`, both the same mistake — precedence.**

*One.* `Anas crecca carolinensis` is accepted under a different key than `Anas crecca crecca`,
which correctly makes the **binomial unsafe to reach by fallback** from an unknown trinomial.
But the old index stored that in the same `_ambiguous` set the exact-name lookup consults, so
`resolve("Anas crecca")` refused — despite *Anas crecca* being an accepted name with exactly one
key. A fact about the fallback was poisoning the direct hit. Split into two sets; exact accepted
names now win. **83.0% → 93.1%.**

*Two.* GBIF publishes duplicate backbone entries. On this list 134 names carry more than one
accepted entry — but **133 of those pairs sit in the same family**, and 89 are an
ACCEPTED/DOUBTFUL pair where the doubtful entry has two orders of magnitude fewer occurrences
(*Rana dalmatina*: 6,210 against 54). Exactly **one** is a genuine cross-kingdom homonym.
Refusing all 134 was refusing GBIF's own answer.

Claims are now strong or weak. A DOUBTFUL entry and a synonym are weak; they lose a collision
rather than causing one, and only two claims of equal standing make a name ambiguous. That one
real homonym still refuses. **93.1% → 97.2%.**

This is not a softening of "never guess a taxon". Reading the status field GBIF publishes for
exactly this purpose is not guessing. Two ACCEPTED entries still refuse, and there is a test
that says so.

| | matched | photos dropped |
|---|---|---|
| as found | 83.0% | 56,974 (17.1%) |
| exact name beats contested fallback | 93.1% | 22,978 (6.9%) |
| ACCEPTED beats DOUBTFUL, synonyms weak | **97.2%** | **9,243 (2.8%)** |

The BirdNET bridge resolves through the same index, so its match rate improves too — unmeasured
until the labels file is in the repo.

**What still does not bridge, and why it is a decision rather than a bug.** 54 taxa remain
unmatched and 13 ambiguous.

| rank | count | |
|---|---|---|
| species | 32 | genuine misses, and 12 more with two equal ACCEPTED entries |
| genus | 14 | *Carabus*, *Cepaea*, *Syrphus* — observations identified only to genus |
| hybrid | 4 | correctly refused; §1.3 forbids resolving a hybrid to a parent |
| subgenus / complex | 4 | ranks the spec does not model |

The genus-rank rows are the interesting ones. iNaturalist observers frequently stop at genus,
and stage 1 fetched **species only** (all 19,998 are rank `species`), so a genus label has
nothing to match against. Whether the model should have genus-level leaves — so "a *Carabus*,
species indeterminate" is a trainable class rather than discarded data — is a real fork, and
BUILD.md §8 says to raise those rather than invent them.

*Needs your call — added to the open questions below.*

## 16. Genus is now a trainable leaf — decided 18 Aug 2026

**Decision:** a genus that carries genus-only observations becomes a class the head can predict,
rather than data thrown away. Danish naturalists stop at *Carabus* often enough that those
photographs are evidence, and an app whose whole argument is "answer at the deepest rank you can
defend" should be able to learn that answer directly rather than only reach it by rollup.

Invariant 4 forbids a genus being both an internal node and a leaf, and relaxing it would break
both implementations and the golden fixture. So the genus gets a synthetic child instead —
spec §1.1a:

| | |
|---|---|
| id | `-1036775` for *Carabus* `1036775` — negative, so it cannot collide with a GBIF key |
| name | `Carabus sp.`, the `sp.` roman per §1.2 |
| rank | one deeper than the parent |

A genus that has no species of its own is skipped: it is already a leaf, and a synthetic child
there would state the same thing twice.

**No refetch needed.** Every species record already carries `genusKey` and the genus name in its
lineage, so all 14 genus-rank manifest taxa resolve from data stage 1 already fetched. That
recovers **1,995 photos**, taking the bridge to 97.8%.

**Both implementations, because negative ids are exactly the kind of assumption that fails
quietly.** Nothing in the Kotlin side assumed `taxonId > 0`, but nothing proved it either, and
the failure mode is a silently dropped class rather than a crash. `IndeterminateLeafTest` now
covers loading, subtree membership, rollup in both directions, and — the one that matters for
honesty — that `Carabus sp.` never renders as a bare *Carabus*, which would claim a
determination the model does not have.

## 17. The app builds — an actual APK, verified here

`:app` existed only as a comment in `settings.gradle.kts` saying it would be added later. It is
added now, and the reason it could be added is that this container reaches Google's Maven and
the Android SDK repository, so the module was **built rather than merely written** — the rule
that kept stages 4–6 unwritten applies to Android code too.

| | |
|---|---|
| debug APK | 28.7 MB |
| release APK | 21 MB |
| package | `dk.lifelist.app`, minSdk 29, targetSdk 35 |
| permissions | `CAMERA` only |
| signing | Android debug key |
| version | injected from Gradle properties, so CI can stamp it from the tag |

What is in it: the result screen from the design mock, rendered by Compose over the **real**
`dk.lifelist.core.Rollup` and `Presentation`. The threshold slider re-runs the rollup on device.
Camera capture is wired — permission flow, lifecycle binding, preview surface — and the shutter
advances through four stand-in probability vectors, because stage 6 has exported no model.

**Two things that are not verified, and should not be presented as if they were.** There is no
camera and no display in this container, so every line of `CameraScreen.kt` is unproven until it
runs on the Pixel, and the layout has been reasoned about rather than seen. Compilation is not
correctness.

**One change with a consequence worth stating.** Adding `:app` means the root build configures an
Android module, which could have broken `core.yml` — that workflow has no Android SDK. Checked by
running `:core:test` with `ANDROID_HOME` unset *and* `local.properties` removed: it passes, because
AGP defers the SDK requirement to task execution. `core.yml` stays as it is.

Releases are cut by tag (`v*`), which builds `:app:assembleRelease` and attaches the APK to a
GitHub Release. The rollup parity test gates it: a build that disagrees with the spec must not
ship even if it compiles.

## 18. Seek already does the fallback — §4 overstated the differentiator

§4 says Seek and Arter "both return species-level binomials at 80% confidence with no honest
fallback", and `CLAUDE.md` repeats it as *"nothing else here is unavailable elsewhere"*. New
screenshots, 18 Aug 2026, show that is wrong about Seek:

> **WE BELIEVE THIS IS A MEMBER OF THE FAMILY — Katydids.** But Seek couldn't identify the exact
> species. You can try a different angle, zoom in, or try to get a clearer shot of the organism.

That is a rollup, shipped, in the competitor the plan was written against. Arter's screenshot is
as described — species at 80% with no fallback — so the claim holds for Arter and fails for Seek.

**What is actually left**, having looked at all three side by side:

| | Seek | Arter | ObsIdentify |
|---|---|---|---|
| falls back above species | **yes**, to family | no | no |
| says how confident in what it returned | no | yes, one figure | yes, 97% ring |
| shows what it was choosing between | no | no | "show all results" |
| lets the user move the threshold | no | no | no |
| answers at *any* depth, not just species or family | no | no | no |

So the honest claim is narrower and more specific than "nobody else does this": *Seek stops at
family and will not tell you how sure it is; nothing here lets you decide how much certainty you
want before it commits.* That is still a real difference, and it is still the reason the rollup
and the calibration matter more than leaf top-1 — but it is a thinner wedge than §4 assumed, and
the README should not claim more than that.

**This changes priorities, not plans.** If a competitor already does coarse fallback, then
*calibration* — the returned node's probability actually meaning what it says — is what carries
the product, not the fallback itself. Temperature fitting in §2 moves from hygiene to headline,
and `RESULTS.md` should lead with calibration error rather than accuracy.

## 19. The real differentiator: Seek falls back but will not *save* the fallback

§18 narrowed the claim to calibration. That was still not the sharpest reading. From Stefan,
18 Aug 2026, having used it:

> My issue with Seek is that I couldn't save the sighting as "Katydid" — it only allows
> species-level observations. And with insects that will often not be possible.

So Seek's fallback is **presentational**. It tells you it is a katydid and then declines to keep
the record, because its data model has a species field and a katydid is not a species. Arter and
ObsIdentify are the same: an observation is a species or it is nothing.

That is a much better wedge than calibration, and it is a *data model* difference rather than a
screen difference — which is why no amount of UI work by a competitor closes it cheaply.

**Consequences, and they reach further than the result screen:**

1. **An `Identification` record stores the returned node at whatever rank it was.** Not a species
   field left blank, not a "pending identification" state. `Carabus sp.` and *Aglais urticae* are
   both complete records.
2. **The life list counts three numbers, never one.** Records, of which to species, of which to
   genus or coarser. Collapsing them into a single score is the quiet dishonesty this app argues
   against, and it is the mechanism by which a life list becomes a leaderboard — which §7 rules
   out for reasons that now have teeth.
3. **A record can be refined without losing its history.** "A ground beetle" becomes *Carabus
   granulatus* later; the original determination, its threshold and its model version stay
   attached. §4.4 already stores the threshold in force for exactly this reason.
4. **This is what the genus-as-leaf decision (§16) was for.** It stopped being a training detail
   the moment the record model had to hold it.

*Needs your call:* when a genus record is refined to species, does the species tick belong to the
date of the original sighting or the date of the refinement? Birders have strong views; the honest
answer is probably the sighting date with the refinement date recorded alongside, but it is a
product decision and this document does not get to make it.

`design/my-list.html` shows the screen this implies.

## 20. Three decisions from using the app — 18 Aug 2026

**Records hang on the node they were determined at, and every ancestor shows them.** A sighting
kept at *Carabus* is visible when browsing Carabidae, alongside a species-level record from the
next day. Two sightings, two photos, two ranks, both real. No "unidentified" bucket to one side —
that is where the other apps put things and where nobody looks again. The rank ladder on a record
shows explicitly what is settled and what is still open, so "species: not identified yet" is a
state the app displays rather than an absence it hides.

**The user can break a tie the model cannot.** Speckled and Great Green bush-cricket sit at 41%
and 44%; no threshold makes that a species answer, but a person who can see the wing length can.
So the candidate list is selectable, each option carrying the field mark that actually separates
it — not a thumbnail, which is only reassurance.

*And the record stores that the user decided.* A determination by tap is not a determination by
model, and reporting one as the other would be the same overclaim as Arter's 80% species guess,
relocated. `model_version` and `threshold` stay attached either way (§4.4).

**Reference photo beside your photo, during identification.** Seek does this and it is the right
call: comparison is how identification actually works. It also makes the candidate list useful
rather than decorative.

*Consequence, flagged now rather than at the end:* reference photos come from iNaturalist under CC
licences, and BUILD.md §8 already calls attribution a real obligation. This is the screen where it
bites. Photographer credit has to be stored per photo in the manifest — which stage 2 kept, so the
data is there — and shown somewhere findable.

*Still open:* whether refining a genus record to species dates the species tick to the sighting or
the refinement.

`design/identify-and-refine.html` is all three.

## 21. Export: int8 costs more than the budget saves — 18 Aug 2026

Stage 6 exports BioCLIP's image tower to ONNX and then checks that the export still computes
what torch computed. The check earned itself immediately.

| variant | size | ms/image (2 weak cores) | min cosine vs torch | top-1 agreement |
|---|---|---|---|---|
| fp32 | 329 MB | 196 | **1.00000** | **100%** |
| int8 dynamic, per-tensor | 84 MB | 74 | 0.918 | 93.8% |
| int8 dynamic, per-channel | 84 MB | 72 | 0.915 | 90.6% |
| fp16 | 165 MB | impractical | — | — |

**fp32 is exact.** Not "close": cosine 1.00000 to five places on all 32 real photos, and the head
picks the same class every time.

**int8 changes roughly one identification in fifteen.** Per-channel quantisation, the usual fix
for transformers, did not help — marginally better cosine, slightly worse agreement.

**fp16 is a dead end on CPU.** ONNX Runtime's CPU provider has no native fp16 kernels, so it
inserts casts around every operator; the parity run did not finish in fifteen minutes against
fp32's six seconds. Half the size, many times the latency.

### The §4.1 budget is not the binding constraint

This is the useful part. §4.1 worried that an INT8 ViT-B/16 might miss 1.5 s, and treated
quantisation as necessary. Measured: **fp32 runs at 196 ms per image on two throttled Xeon
cores.** A Tensor G4 has eight and is not throttled. The budget has room; the reason to quantise
would be APK size, not speed — and paying ~6% of identifications for 245 MB is a bad trade for a
sideloaded app whose entire argument is not overclaiming.

**Recommendation: ship fp32.** Revisit only if the APK becomes a real obstacle.

### Two methodology notes, because both nearly produced a wrong answer

The first parity run used **random normal tensors** as input and reported int8 top-1 agreement of
16.7%. That was an artefact: random noise is nothing like a CLIP-normalised photograph, and the
comparison also skipped the L2 normalisation the head was trained behind. Re-run on 32 real
iNaturalist photos with normalisation applied, the true figure is 93.8%. A parity harness fed
synthetic inputs measures the harness.

**"Top-1 agreement" is not "accuracy loss".** A disagreement can move either way, and 6% of
predictions changing might cost 6 points or none. Measuring the real delta means embedding a test
split through the int8 graph and re-running stage 5 — worth doing before any decision to quantise,
and not worth doing to justify shipping fp32, which is exact.

### Also fixed here

The first export traced at batch 1, which folded the batch dimension into the attention reshapes.
It ran at batch 1 and threw at batch 5 — exactly the size the app uses for multi-photo fusion, so
the failure would have appeared only on the feature the export exists to serve. Traced at batch 2
now, and the parity harness runs batches 1, 5 and 24 before it reports anything.

## 22. Preprocessing drift costs as much as quantisation — so it went into the graph

Having just refused int8 because it changed ~6% of identifications, the obvious next question was
whether anything *else* changes that many. It does, and it is the thing that would have been
reimplemented by hand on Android.

**Bicubic versus bilinear resize, same photos, same model: 91.7% top-1 agreement, min cosine
0.915.** That is a bigger effect than int8 quantisation. Android's `Bitmap.createScaledBitmap`
is bilinear. PIL — which every training embedding went through — is bicubic *with antialiasing
on downscale*. Two reasonable engineers would have shipped that gap without noticing, and it
would have presented as "the app is a bit worse than the notebook".

**So preprocessing is not reimplemented; it is exported.** The shipped graph takes raw `uint8`
NHWC pixels and returns logits:

```
image_uint8 [batch,h,w,3]
  -> Cast -> Transpose(NCHW)
  -> Resize(cubic, antialias, half_pixel, cubic_coeff_a=-0.5) -> 224x224
  -> /255 -> -mean -> /std
  -> ViT-B/16 -> LpNormalization -> MatMul(head) + bias
  -> logits [batch, n_taxa]
```

Verified against PIL + torch on 20 real photos: **100% argmax agreement, logit correlation
0.99978.** One file, 350.8 MB, **165 ms per image pixels-to-logits on two throttled cores**.

The app's remaining obligation is a centre crop to a square, which is integer arithmetic and
cannot drift. That is exact rather than approximate for a nice reason: cropping to a square of
side `min(w,h)` and then scaling to 224 gives the same pixels as scaling the short side to 224
and then cropping 224.

`antialias` on Resize requires **opset 18**, so the opset is load-bearing rather than incidental
— the torch exporter's automatic downgrade to 17 silently removed the attribute, and the first
attempt failed the ONNX checker. Better than passing.

**Softmax and temperature stay outside the graph.** The threshold is adjustable at display time
(§4.4), and baking a temperature in would freeze at export something the user is meant to move.

## 23. The model ships through CI, not through a file transfer

A 433 MB APK cannot be handed over this session's bridge — 20 MB per file, 30 MB per upload —
and a 335 MB `.onnx` should not be committed either. Both problems have the same answer: **the
repo carries the 4 MB head and the taxonomy, and CI rebuilds the model.**

| committed | size |
|---|---|
| `shared/model/head.npz` | 4.1 MB |
| `shared/model/taxonomy.json` | 743 KB |
| `shared/model/model_meta.json` | 684 B |
| `app/src/main/assets/lifelist.onnx` | **gitignored — built by CI** |

`lifelist-export` rebuilds the 335 MB graph from those plus a pinned public checkpoint, so a
release APK is reproducible from source rather than a binary someone once made and nobody can
regenerate. The BioCLIP download is cached between runs.

**The app degrades rather than crashes without a model.** `android.yml` runs on every push and
does not spend five minutes exporting; that APK has no model asset, so `Identifier.openOrNull`
returns null, the demo cases are shown, and the screen says *"No model in this build"*. A missing
asset should not make every push look broken.

**Built and verified here:** debug APK **433 MB**, assembles cleanly with the 335 MB asset,
`noCompress "onnx"` so ONNX Runtime can map it out of the APK instead of inflating it to disk on
first run.

**Still unverified, and it is the important part.** No line of `Identifier.kt` has run. The
session opens, the tensor is built, the rollup is called — on a device none of which has happened.
Compilation is not correctness, and this is the last link in the chain that only Stefan's Pixel
can close.

## 24. The first APK with a model said it had none — two bugs, one screen

Installed on the Pixel, the v0.2.0 build reported *"No model in this build — showing example
results"* while being several hundred megabytes larger than the previous one. The model was in
the APK. It failed to load, and the message pointed everyone at CI.

**Bug one: the error was swallowed.** `openOrNull` returned a bare null for both "no asset was
bundled" and "the asset is there and broke", so a real failure and an intentional debug build
read identically. Now `openOrReport` distinguishes them by checking the asset descriptor first,
and a failure shows its exception on screen. A model that is present and broken is a bug report,
and the reason belongs where the person holding the phone is.

**Bug two, and the actual cause: `assets.open().readBytes()` on a 335 MB file.** That pulls the
whole model into the Java heap, and Android's default heap is around 256 MB. It works on any
machine with real memory, which is exactly why it survived being written and reviewed here — the
container has 7 GB and never ran it anyway.

Fixed by materialising the model as a file in internal storage once and letting ONNX Runtime map
it, rather than holding it twice. Size is the version check: a new APK ships a different model,
and a copy interrupted mid-write matches neither.

**The general lesson, which is the one worth keeping:** `Identifier.kt` was written, compiled,
packaged into a 433 MB APK and shipped without a single line of it ever executing. §23 said so
plainly — "no line of Identifier.kt has run" — and the first thing it did on a real device was
fail. Compiling is not running, and the repo's own rule about not writing code you cannot test
had been quietly suspended for the Android layer because testing it needs hardware.

## 25. It identified a bush-cricket — and reference photos are ready to ship

v0.4.0 on the Pixel, first real end-to-end identification: **Leptophyes punctatissima at 97%**,
from a photograph, on the device. The runner-ups were *Tettigonia viridissima*, *Phaneroptera
falcata*, *Conocephalus dorsalis* and *Decticus verrucivorus* — every one a bush-cricket. The
embedding space is coherent, not lucky.

The same screenshot showed a defect. All four runner-ups carried an amber **OTHER BRANCH** label,
because the answer was a leaf and every other candidate is therefore outside it. True, and
useless: it puts a warning colour on four rows of a confident, correct identification. The flag
now only appears when the rollup stopped somewhere with room underneath it, which is the only
case where it means anything.

### Reference photos

Every one of the **2,294 leaves has a reference photograph with a named photographer and a
licence**. Nothing is uncredited, and a taxon whose credit went missing would be skipped rather
than shipped uncredited.

| licence | photos |
|---|---|
| CC-BY-NC | 1,257 |
| CC-BY | 853 |
| CC0 | 142 |
| CC-BY-NC-SA | 23 |
| CC-BY-SA | 19 |

Measured: 120 photos at `small` (240 px) is 3.2 MB, so all 2,294 is **~61 MB** and about 40
seconds of CI at 24 workers.

Same split as the model: the **index is committed** (294 KB — which photo, whose, under what
licence) and CI fetches the bytes. Other people's photographs are not checked into this
repository, and the bucket stays the canonical copy.

BUILD.md §8 called attribution a real obligation. This is where it stopped being a note: the
credits ride into the app beside the images, so nothing has to ask the network who took a photo.

## 26. The warm rewrite, and the life list

`ResultScreen.kt` rewritten to the direction in `design/result-screen-warm.html`, and
`LifeListScreen.kt` added.

**The result screen leads with the photograph and the common name.** Your photo beside the
reference, one sentence, confidence as a ring whose colour says whether the app stopped short on
purpose — green for a species, amber for a rank above it. The taxonomic key and the full
candidate list are behind a tap: nothing honest was removed, it stopped leading with apparatus.

The keep button **says what it will keep and at what rank**: "Add to my list" for a species,
"Keep as *Carabus*" for a genus. Nobody should have to guess which of those they are about to
save, and this is the screen where §19's whole argument either shows up or does not.

Reference photo credit sits under the sentence, on every screen that shows one. CC-BY is not
satisfied by a credits page nobody opens.

**The life list is grouped, and counts three numbers.** Grouped the way Seek groups, because
that part of Seek is right — seeing forty insects and no amphibians is what sends someone
looking for amphibians, so empty groups are kept and say so rather than being hidden.

What is not like Seek: a record kept at genus is *in* the list, in its group, counted. The header
carries **records / to species / to genus or above**, never a single score, because collapsing
them is precisely how a life list becomes a leaderboard — which §7 rules out and §19 finally
gives a reason for.

`LifeList.kt` in `core` holds all of it: grouping, the three totals, browsing everything under a
node, and refinement. 15 tests, and the ones that matter are the counting rules — that an
indeterminate leaf is not a species tick, that ten photographs of one mallard is one taxon, that
browsing a family shows both the species record and the genus one, and that refining upward or
sideways is refused.

**Storage is a JSON file and a photo directory, not a database.** Hundreds of rows on a personal
device; Room would be a schema, a migration story and a DAO in exchange for nothing. Writes are
atomic, because a life list that loses records to a mid-write kill is worse than one that never
existed.

Still unrun on a device, as ever.

## 27. Every build was signed with a different key

Installing a new APK over an old one failed and needed an uninstall first. Signature mismatch:
Android will not let a differently-signed APK replace an installed one, and the release build
used `signingConfigs.getByName("debug")` — a key Gradle generates **per machine**, so every CI
run signed with a fresh one.

The reasoning behind that choice was sound and the consequence was not considered. "A real
signing key does not belong in a public repo" is true; it does not follow that a *random* key
per build is the alternative.

Fixed by committing a keystore at `app/keystore/sideload.jks`, password `sideload`, in plain
sight. That looks like a mistake and is not:

- It protects nothing. It is not a Play upload key, it identifies nobody, and the APK it signs
  is a sideload build from a public repository that anyone can rebuild.
- Its only job is to be **the same key every time**, so v0.6 can replace v0.5 on the phone.
- Distributing anywhere real needs a proper key from CI secrets — and that will be a *different*
  signing config, not this one with a better password. The distinction matters: a secret-backed
  key that people have got used to seeing committed is worse than no secret at all.

Debug builds use it too, so a locally-built APK and a CI one can also replace each other.

**One more uninstall.** Anything already on the phone was signed by a key that no longer exists,
so v0.5.1 needs a clean install. Everything after that updates in place.

---

## 28. The taxonomy shipped with no common names at all — 18 Aug 2026

Reported from the phone as "the common name isn't given, it just gives the species name twice".
It was not a display bug.

`shared/model/taxonomy.json` had `vernacular_en: null` on **all 4,657 nodes**. The two scripts
that built it (`train_smoke.py`, `full_run.py`) constructed `GbifTaxon(...)` with `key`,
`scientific_name`, `rank`, `status`, `lineage` and `lineage_names` — and quietly omitted
`vernacular_en` and `vernacular_da`, both of which default to `None`. `build_taxonomy_nodes`
faithfully copied the nulls through.

`headline(answer)` then fell through its `answer.vernacular != null` branch to the scientific
name, and the line directly beneath printed `answer.scientificName` again. Two correct lines of
code, one missing field, and the screen said *Leptophyes punctatissima* twice.

**The fix needed no refetch of anything expensive.** `cache/taxa_raw.json` already held 10,528
English and 11,138 Danish names from stage 1 — they were fetched, then dropped on the floor. The
ancestors are a different matter: family, order and class nodes are *derived* from
`lineage_names` and were never GBIF records in their own right, so they had no vernaculars to
drop. Those were fetched, 2,677 of them, from `/species/{key}/vernacularNames`.

| rank | with an English name | of |
|---|---|---|
| species | 2,115 | 2,294 |
| genus | 877 | 1,596 |
| family | 442 | 532 |
| order | 121 | 168 |
| class | 36 | 45 |

Family coverage matters more than it looks. A family-level answer is the answer this whole app
exists to give, and "Carabidae" is not an answer a person can use — "Ground beetles" is.

Two smaller decisions fell out of it:

- **Case is normalised on the first letter only.** GBIF returns whatever the contributing
  checklist used: `ground beetles` sits next to `Common Speckled Bush-cricket`. Lower-casing the
  rest would wreck `Eurasian Teal`, so only the first character is touched.
- **Indeterminate leaves inherit their genus's name.** `Arctium sp.` is a burdock, and GBIF has
  never heard of the synthetic node, so it takes the parent's vernacular. Saying "Burdock, and
  the species is not determined" is exactly what §1.1a is for.

`training/tests/test_shipped_assets.py` now asserts all of this against the real file — the
generated asset had no test of any kind, which is why a field being null on every row shipped.

---

## 29. Multi-photo fusion on device is §3.2, not §3.1 — and that is the export's fault

Several photos of one individual now fuse before the head sees them. The spec's default is
**§3.1, embedding-space**: normalise, average, renormalise, then run the head. The app does
**§3.2, probability-space** instead, and the reason is not a preference.

The exported graph folds preprocessing, the backbone, the L2 and the linear head into one
pixels-to-logits function (§21–22). That was the right call for a single photo — it is what
makes preprocessing drift impossible — but it means the 512-d embedding §3.1 wants to average
is not an output of the model. There is nothing on device to average.

§3.2 is available, and cheaper than it looks. Writing the geometric mean in log space:

```
log p_i     = z_i / T - logsumexp(z_i / T)
mean_i      = mean(z_i) / T - mean(logsumexp(z_i / T))
softmax(mean_i) = softmax(mean(z_i) / T)
```

The per-photo log-normalisers are constants across taxa, so the final softmax divides them out.
**Averaging logits is exactly the geometric mean of the probabilities** — one softmax instead of
k, and no underflow to guard against with 2,294 classes.

**Still to do:** re-export with the embedding as a second output, and switch to §3.1. Worth
measuring rather than assuming — the two agree on easy cases and diverge exactly where the
photos disagree, which is the case fusion exists for.

---

## 30. Why it "felt like a web app"

Reported as a feeling, and it had a specific cause. The app had:

- no `Scaffold`, no `TopAppBar`, no navigation bar — three screens, each drawing its own
  header and its own way back
- hand-rolled `Box` + `clickable` in place of every button, so no ripple, no elevation, no
  state layer, and touch targets set by whatever padding happened to be there
- a `MaterialTheme` given five colours and no typography or shapes, so the two M3 components
  that *were* used drew from defaults unrelated to everything around them
- a cold launch straight into a full-bleed viewfinder with two floating boxes on it
- no launcher icon, so the phone showed the green Android default

None of that is a taste question. Compose does not make an app feel like Android; using
Material 3 does. The rebuild keeps the palette exactly — same rust, same paper — and expresses
it as a real `ColorScheme`, `Typography` and `Shapes`, so a `Button` is a Material button that
happens to be rust.

Dynamic colour was refused deliberately. `ColorScheme.fromSeed` off the wallpaper is the modern
default and it would make this look like every other Android 12+ app; the warm palette is the
identity, and every competitor is already green.

---

## 31. Wikipedia, bundled — and a resume cache that recorded a throttle as a fact

"I would like information on each species (Wikipedia is totally fine), so that I can read a bit
about each species to help with ID."

**Bundled, not fetched.** The text ships in the APK. This is an offline-first app used in a
field with no signal, and an "about this" panel that is blank exactly when you are standing in
front of the animal is worse than no panel. The whole taxonomy costs about 1.6 MB of text next
to a 350 MB model.

**The Action API, not the REST summary endpoint.** `/api/rest_v1/page/summary/{title}` is one
page per request, and an anonymous caller from this sandbox is throttled to a 25-second
`Retry-After` — 4,645 titles would take a day. `action=query&prop=extracts&exlimit=max` takes
**50 titles per request**: the same job in 94 calls.

**A common name recovers what a binomial misses.** *Aglais urticae* is a redlink where "Small
tortoiseshell" is not, so a second pass asks for English vernaculars wherever the scientific
name found nothing.

That pass needed a guard. "Small tortoiseshell" is also a cat coat and a hair comb, and an
identification that opens an article about combs is worse than one that opens nothing. Every
candidate must name the taxon in its own text — the binomial, or at least the genus — before it
is accepted. Wikipedia's own convention puts the binomial in the first sentence, so the check
costs a handful of real articles and rejects every absurd one.

| rank | with an article | of | |
|---|---|---|---|
| species | 2,220 | 2,294 | 97% |
| genus | 1,497 | 1,596 | 94% |
| family | 527 | 532 | 99% |
| order | 166 | 168 | 99% |
| class | 44 | 45 | 98% |

2.6 MB of text, keyed by taxon id, parsed lazily on first use rather than at startup — decoding
it on the main thread before the viewfinder appears is a stutter a user would feel and never
understand.

### Two bugs, both of which reported themselves as coverage

This job produced three plausible-looking coverage figures before it produced a correct one:
38%, then 61%, then 81%, then 96%. Every wrong number looked like a fact about Wikipedia.

**First: the resume cache recorded a throttle as a fact.** The initial attempt ran ten threads
flat out, was rate-limited on nearly every request, and wrote its failures into
`wikipedia_missing.json` — the same file it consulted next run to skip titles already known to
have no article. It recorded **3,930 titles as having no Wikipedia article**, including *Anas
platyrhynchos*. Every later run skipped the mallard because a throttle three hours earlier had
been filed as a fact about the bird.

`fetch_all` now returns three things rather than two: articles, **absent** (Wikipedia answered
and has no article — permanent, cache it forever) and **unreachable** (we could not ask — a
fact about the afternoon, never written to disk). The poisoned file was discarded wholesale
rather than repaired, because there is no way to tell which entries were real.

**Second: `prop=extracts` is capped at 20 pages per request, and does not say no.** Asking for
50 titles returns all 50 pages; the last 30 simply have no `extract` field, which is
indistinguishable from "there is no article" unless you look at `limits.extracts` in the
response. Batches were 50. So roughly three in five titles were being marked absent on the
strength of a request-size mistake — and the resulting 81% read as a believable coverage
ceiling for English Wikipedia on Danish taxa.

The cap is *reported*, so it is checkable rather than guessable. `is_truncated()` compares the
batch against `limits.extracts` and hands the whole batch to `unreachable`, and `BATCH` is now
20 with a test asserting it never exceeds the cap. Real coverage was never 81%; it was 96%.

The shape is worth naming, because this project has now hit it twice: **a cache must record
what was observed, never what was attempted.** Stage 3's shard files get this right — a shard
exists only once it has been written atomically — and this did not. The tell in both cases was
the same: a number that got worse quietly, and looked like the world rather than like a bug.

---

## 32. "Doesn't feel coherent" had a structure, not a style — 19 Aug 2026

Reported as a feeling, twice, and the second time after the Material 3 rebuild had already
fixed the obvious things. Worth taking seriously rather than restyling again.

**The diagnosis: the app was a classifier with a list bolted on.** It opened on a viewfinder;
the collection lived behind a tab. That is a tool you use, and it is why nothing felt like it
belonged to anything — there was no *place*, only three screens taking turns. A life list is a
collection you add to, and a collection opens on what you have.

So home is now the list, capture is a full-screen moment entered from one button and left with
an X, and there is no tab bar because there is nowhere else to be.

Four things followed from that, and each was a separate defect:

1. **Nothing was ever a reward.** The app stored forty sightings without once saying "you have
   not seen this before". Firsts are the whole of why a collection is worth keeping, and
   `LifeList.isFirst` is four lines. Deliberately per *taxon*, not per genus — a mallard after
   a teal is a first, and making the badge rarer to feel special would be flattering the list
   rather than describing it.
2. **The result screen read as a document.** Three collapsed grey expanders stacked in a row
   was the most web-page-like thing in the app. Everything honest survives, behind one "Why
   this answer?"; the photograph, the name and one sentence are the screen.
3. **The hedge was passive.** It stopped at genus, explained itself, and left you there. It now
   offers the contenders as photographs to choose between. `LifeList.choices` returns only
   candidates *under* the returned node — a runner-up in another family belongs in the full
   list (§4.3) but picking it would contradict the answer rather than refine it. A choice is
   stored as `Determiner.USER` with `refinedFrom` set, so what the model said is kept beside
   it and never overwritten (§20).
4. **Too many voices.** Serif, sans and letterspaced caps, with rust, ochre, sage and moss all
   carrying signal. Now: serif for organism names only, rust for action, moss for "settled",
   amber for "stopped short deliberately", and nothing else means anything.

### The prototype was the cheapest part

Rather than guess in Kotlin at 15 minutes per APK, the redesign went out first as a single
self-contained HTML file with real iNaturalist photographs in it, tappable on a phone. Wrong
direction costs one file instead of one release. That is worth repeating for anything where the
question is "how does this feel" rather than "does this work".

---

## 33. The screens can now be looked at without a phone

Every screen in `app/` has shipped at least one bug that a single glance would have caught: the
camera drawn under the system buttons, a slider that did nothing, a species name printed twice,
a status line truncated to 28 characters inside a box 96dp wide. The cause was always the same.
Nothing in `app/` had ever been *run* before it reached the phone, because running it meant a
device, and this container has no `/dev/kvm` so it cannot run an emulator.

**Paparazzi renders composables through layoutlib on the JVM in about a second**, which closes
that loop without a device. `./gradlew :app:recordPaparazziDebug` writes eight PNGs, and CI
uploads them on every push.

It found three layout faults in the first run of the new screens:

| what the render showed | why it happened |
|---|---|
| "Why this answer?" nowhere on the confident screen | hero photo at 1.12 × screen width pushed it two scrolls down — the one thing this app exists to show, hidden |
| the Wikipedia paragraph ending mid-sentence under the action bar | 140dp of bottom padding against a ~160dp bar; it read as a rendering fault rather than as more text |
| "Nothing yet in … **other**" on the home screen | `UNGROUPED` listed as a gap to go and fill, which is not a thing anyone can find |

None of those would have failed a unit test. All three would have been reported from a field in
Denmark a day later.

Two notes for anyone extending the file. Bitmaps must be `by lazy`, not eager fields —
layoutlib's graphics stack is stood up by the Paparazzi rule and a field initialiser runs
before any rule, so `Bitmap.createBitmap` returns null and every test dies on the same NPE. And
these are deliberately *not* pixel-comparison tests in CI: golden images across layoutlib
versions are a maintenance tax, and the value here is being able to look at the thing.

---

## 34. Eight things from a day of real use — 19 Aug 2026

The app has now been used on actual moths in an actual garden, which found more in one evening
than the previous three days of building. All eight are fixed; two were bugs of the kind that
look like a design decision from the outside.

### The ermine moth was not asked about, and the crambid was

Two identifications, minutes apart. *Yponomeuta* at 71% offered no "which one is it?"; Crambidae
at 99% offered three. Same code.

`LifeList.choices` was reading `RollupResult.candidates`, which is the **global top five**. A
genus can easily hold one of those and no more — *Yponomeuta evonymella* at 69% was the only
one under the genus, so `size < 2` returned nothing. It now works from the **full probability
vector** via `subtreeLeafIndices`, so every leaf under the node is considered however far down
the global ranking it sits.

Two rules came with it. Indeterminate leaves are excluded: `Yponomeuta sp.` *is* the genus-level
answer, and listing it among the species to choose between offers the question as one of its own
answers. And **one contender is still a question** — "is it this one?" is something a naturalist
can answer, and the old `size < 2` rule was the reason the ermine moth was mute.

### Back threw the identification away

Picking a species and then pressing back landed on the home screen with the photograph gone, so
the shot had to be taken again. Back now un-picks first, then leaves the result, then leaves the
group — the order a person actually means it in.

### Photographs were only ever in memory

"Does it add it to my regular camera roll, so I don't lose the photo if I go back to the wrong
screen?" It did not, and it was worse than that: an un-kept capture existed only as a bitmap, so
backing out destroyed it. Every shutter press now writes a JPEG to `Pictures/Life List` through
MediaStore, which needs no permission from API 29.

### A second photo changed nothing visible

The hero kept showing the first one and the only evidence of fusion was "2 photos fused" in grey
type at the bottom of a scroll. There is now a thumbnail strip on the photograph, and a new shot
is the one you land on.

### The group cards went nowhere

`onOpenGroup = { }`. A number you cannot open is a scoreboard, and the point of grouping was
never the score. `GroupScreen` lists the group's sightings, newest first, with genus-level
records sitting beside species-level ones rather than in a bucket off to the side (§20).

### Location was three separate faults

Reported as "the location is not filling in", and none of the three was the one I would have
guessed:

1. **Asked too late.** Permission was requested after the first *keep*, so the record that
   triggered the dialog could never benefit from it. Now requested when the camera opens.
2. **Never actually requested a fix.** `getLastKnownLocation` is null on a phone where nothing
   has asked recently. `Where.current` now makes a real single-shot request with a 2.5 s
   deadline and falls back to last-known.
3. **The photograph knew and was not asked.** A picture from the gallery carries EXIF GPS, and
   that is better evidence of where the sighting happened than wherever the phone is standing
   now — which may be a sofa, three days later.

Suburb and town come from `Geocoder`, resolved once when the record is made and then stored: a
field that empties itself on a walk with no signal is worse than one that never filled.

**No inline map.** That means the Maps SDK and an API key in a public repository, or a second
tile source and its licence. Tapping the location opens the phone's own map app on the point,
which is one line and lands somewhere the user already knows how to use.

### "Why this answer?" was two mistakes

Renamed to **All results**, which is what it contains, and the ⓘ removed — an information icon
promises that tapping *it* explains something further, and here it explained nothing. It was
decoration wearing an affordance's clothes.

### A determination was final, and should never have been

"If I select genus level but find out more info later, I should be able to select the correct
species." That is the promise the data model has been making since §19. Opening a record now
offers **Settle the species**: a searchable list of the species under the recorded node, going
through `LifeList.refine`, which refuses to move sideways or upward and keeps the original in
`refinedFrom`. Photographs can be added to an existing record too — same sighting, same date,
same id.

Not a re-run of the model: the probabilities are long gone by then, only the one number that was
true at the time is stored. Settling later is a *choice*, and it is recorded as the user's.

---

## 35. What a real map would cost — measured, then deferred — 19 Aug 2026

`Where.openInMaps` hands the sighting to the phone's map app, which is one line of code and no
dependency. The question was what it would take to draw the map *inside* the app. Measured
rather than estimated, because the answer turns on numbers nobody remembers correctly.

### MapLibre Native + our own OpenStreetMap extract

No API key, no account, and it is the only option that works where this app is used.

| | measured 19 Aug 2026 |
|---|---|
| `org.maplibre.gl:android-sdk:13.5.0`, arm64-v8a only | **12.2 MB** |
| …all four ABIs | 47 MB |
| Glyphs (Latin ranges) + sprite, bundled | 0.45 MB |
| Denmark extract, z0–10 — towns and coastline | 29.3 MB |
| Denmark extract, z0–12 — neighbourhood | **124.3 MB** |
| Denmark extract, z0–14 — street level | 462.5 MB |

The extracts are real: `pmtiles extract` was run against the Protomaps daily planet
(`20260817.pmtiles`, 120 GB, z0–15) over HTTP range requests with
`--bbox=7.9,54.4,15.3,57.9`. Denmark z0–14 took 51 s and 100 requests. Each zoom level costs
roughly 4× the one below it, which is the number to remember.

Three findings that make the shape of the work clear:

- **PMTiles has been a first-class MapLibre Android source since 11.7.0**, including
  `pmtiles://file://` for a local archive. So an offline pack is a file in `filesDir` and a URL,
  not a tile database and a sync layer.
- **It cannot be read from `asset://`** — `AssetManagerFileSource` does not implement the byte
  ranges PMTiles needs. The archive has to be copied out of the APK first, which is exactly the
  dance `Identifier.modelFile` already does for the 350 MB model.
- **GitHub release assets serve byte ranges.** Verified against our own v0.6.1 APK:
  `Accept-Ranges: bytes`, `206 Partial Content`. So the extract can ride on a release beside the
  APK and be *streamed* when there is signal, with the download optional.

Licence is ODbL — an "© OpenStreetMap" line on the map, which the style already carries.

### Google Maps

Cheaper to build (~2 hours) and better looking. Google's own page says **"All mobile usage of
the Maps SDK for Android is unlimited"**, so displaying a map is not billed. But it needs a
Cloud project with **billing enabled and a card on file**, and an API key in the repository. The
key can be restricted to package name plus release SHA-1, which makes a leaked one close to
useless; Google's own advice is still not to commit it.

The disqualifying part is not the key. **There is no offline mode.** Grey squares in a field
with no signal is the exact situation this app exists for, and this app has otherwise spent 350
MB to avoid needing a network.

### Decided: neither, for now

**[decided 19 Aug 2026]** Leave `openInMaps`. The map app on the phone is already good, already
offline, and already installed. If this comes back, it is MapLibre, streamed from a GitHub
release, with the offline pack a toggle rather than a default — the numbers above are the ones
to build against and they do not need measuring again.

---

## 36. v0.7.1 crashed on launch for anyone with a saved record — 19 Aug 2026

Reported as: could not open after updating, worked after a clean install, crashed again right
after the first identification, and then crashed on every launch. No error shown.

That pattern names the bug exactly. **Empty list works, one record kills it.** It is a lookup
against the wrong tree.

```kotlin
val live = identifier != null && leafProbabilities != null
val taxonomy = if (live) identifier!!.taxonomy else Demo.taxonomy   // <- the bug
```

`live` requires an identification to have *already happened this session*. On every cold start
it is false, so the home screen was handed `Demo.taxonomy` — a hand-built stand-in with
nineteen nodes — and asked to look up real saved taxa in it. `Taxonomy.node` is
`nodes.getValue`, which throws `NoSuchElementException`. The first frame died, and so did every
frame after it, with no way back except clearing the app's data.

It also explains the crash straight after the first identification: `startOver()` sets
`leafProbabilities = null`, which flips `live` back to false, which swaps the taxonomy under the
home screen that is about to draw the record just saved.

v0.7.0 had the same substitution written as `identifier?.taxonomy ?: Demo.taxonomy`. That is
only wrong during the window while a 350 MB session opens — which is why v0.7.0 was flaky where
v0.7.1 was reliably dead.

### Why the fix is three things and not one

**1. The list reads the real taxonomy, and there is no fallback.** `Loaded` now carries the
parsed taxonomy independently of the model session, because the two fail independently: a 350 MB
ONNX session can refuse to open on a device where an 850 kB JSON file parses perfectly, and the
life list needs only the second. While it parses, the screen shows a spinner rather than an
empty list — "you have collected nothing" is a lie worth avoiding.

**2. A missing taxon stops being fatal.** This one outlives the wiring bug and would have bitten
eventually anyway: **a life list is permanent and a taxonomy is a build artefact.** Retrain at a
different occurrence threshold and taxa leave the tree; every record of a departed taxon then
points at nothing. `Taxonomy.nodeOrNull` and `contains` now exist beside `node`, `lineage` and
`isAncestorOrSelf` return empty and false rather than throwing, and everything in `LifeList`
that reads a *stored* id degrades. `node` still throws, because the rollup operates on ids it
produced from that same tree and a miss there is a broken invariant.

An orphaned record stays visible, reads "Not in this model", is filed under Other, and counts as
a record but not as a species. Hiding it would look like the app had eaten a sighting.

**3. The demo answer can no longer be saved.** With no model bundled, the result screen shows a
demo identification whose taxon ids mean nothing to the real taxonomy. Keeping one would put an
unresolvable record in a real list. The button now reads "No model in this build" and is
disabled.

`RecordStore.save` also stopped throwing — a failed write returns false instead of taking the
app down mid-gesture.

### The app now keeps its own crash log

"Is there an error log somewhere?" There was not. The only routes to an Android stack trace are
`adb logcat` from a computer or Developer options → Take bug report, neither of which is a
reasonable thing to ask of someone in a garden holding a moth.

`CrashLog` installs an uncaught-exception handler in `onCreate` before anything else can throw,
writes the trace plus version and device to `filesDir`, and the next launch offers it in a sheet
with a share button. The previous handler is still called afterwards, so the system dialog and
any platform reporting behave exactly as before — this only adds a copy the user can reach.

### What would have caught it

`OrphanedRecordTest` (core) and two Paparazzi renders. The render test is the honest one: it
fails by *throwing during composition*, which is precisely how the bug presented. Both were
written before the fix and both failed against the old code.

The deeper lesson is narrower than "test more". The demo taxonomy was a convenience that made a
screen work before there was a model, and it quietly became a fallback on a code path that
handles permanent user data. **A stand-in for missing data must never be reachable from the code
that reads real data.** It is now structurally impossible: the list surfaces do not have a
reference to `Demo` at all.

---

## 37. The reference photographs were bad in two different ways — 19 Aug 2026

"The reference images still always look a bit crap — doesn't really have a good picture of the
specimen, or it's very blurry, or both." Two independent faults, both ours.

### It asked for a thumbnail

`DEFAULT_SIZE = "small"`, which is **240 px**. The result screen draws the reference across the
full width of a phone — about 1,230 physical pixels on a 3× panel — and the viewer draws it
larger. Upscaled fivefold, a small photograph reads as a blurry one. That was most of "blurry"
and it was a one-word constant.

Measured on a sample of twelve, then twenty-five:

| | per photo | 2,294 taxa |
|---|---|---|
| `small`, as shipped | 23 KB | 53 MB |
| `medium`, as S3 serves it | 89–110 KB | 200–250 MB |
| `medium`, re-encoded at q78 | **42 KB** | **~93 MB** |

Four times the pixels for under twice the bytes.

### It picked the photograph nobody chose

The reference was whichever training photograph the manifest happened to list first — a picture
taken to teach a classifier, not to show a person what a species looks like. A specimen in a
hand at an angle, half out of frame, twenty metres away in a field.

The fix is not cleverness. **iNaturalist keeps a curated, community-ordered photo list per
taxon**, and the first entry is what the site itself shows as that taxon's face. That is exactly
the "tag that makes it work as a hero image" the request asked for, and it exists for nearly
everything we ship.

The catch is licensing: the curated favourite is very often *all rights reserved*, because
iNaturalist may display what we may not redistribute. So the rule walks the curated order and
takes the first photograph we are licensed to ship — the community's best answer, constrained by
what is ours to give away. `nd` licences are excluded because the pipeline re-encodes, and a
re-encode is a derivative work however small.

**2,289 of 2,294 taxa now take a curated photograph.** Five keep the training-set picture,
because nothing curated for them is shippable. Licences: 1,587 CC BY-NC, 329 CC BY, 168 CC
BY-NC-SA, 166 CC BY-SA, 39 CC0.

### The index had no builder

`shared/model/reference_photos.json` was a committed artefact that no committed code produced —
written once by a throwaway script and then trusted for weeks. Exactly the shape of §28, where
the taxonomy shipped with every vernacular null for the same reason. `lifelist-reference-index`
is now that script, written down and tested.

The GBIF↔iNaturalist id spaces are unrelated (GBIF 1688020 and iNat 1688020 are different
organisms), and the first build had to recover the mapping by joining the old index against the
334k-row photo manifest on `photo_id` — 2,294 of 2,294 recovered. The mapping is now stored in
the index, so no rebuild has to do that again.

---

## 38. Saying "no, it is not that"

Reported twice from real use: a clean photograph of a moth on a plain background, a confident
species answer, and it is the wrong moth. The app had no way to hear it. Every route off the
result screen either agreed with the model or threw the identification away, and `refine` only
narrows — there was nothing that could move a record sideways.

`LifeList.correct` does. Any taxon in the tree, at any rank, with three rules:

- **What the model said is never overwritten.** `confidence`, `modelVersion` and `threshold`
  stay exactly as they were. A record that rewrote its own history to agree with the correction
  would make the calibration claim unfalsifiable, and calibration is what this app is selling.
- **Correcting twice still remembers the first determination.** `refinedFrom` holds the
  *original*, not the previous, so a second thought cannot erase the evidence that the model was
  wrong.
- **Narrowing and replacing are told apart by asking the tree**, not by a flag —
  `wasNarrowed` checks ancestry against `refinedFrom`. One field, no way for the two to
  disagree.

`LifeList.search` finds the taxon: common or scientific name, ranked so that a prefix beats a
match buried in the middle, and species before the group above them at equal quality — someone
searching a name almost always wants the species, and offering the genus first is an extra tap
every time.

Reachable from two places, deliberately worded differently. On a record: *"Not this? Change it."*
On a fresh identification, at the bottom of the results: *"None of these — name it yourself."*

**Could corrections train the model?** Not on the device, and not soon — but the data is already
the right shape. A corrected record holds the photographs, the user's determination, the model's
original answer and its confidence, which is precisely a labelled example plus the error it
would fix. An exporter feeding a retrain is a real option and a small one; on-device learning is
not, and pretending otherwise would be the kind of promise this project has avoided making.

---

## 39. Two links out, because verification happens elsewhere

"I look through the Google images, and that kinda helps me verify the identification." An app
that answers with a probability and then makes you retype the name somewhere else to check it is
not taking verification seriously.

Every screen describing a taxon now ends with **Wikipedia** and **Image search** chips. The
image search uses the *scientific* name: a common name drags in everything that shares it —
"small tortoiseshell" is a butterfly, a cat coat and a hair comb — and the whole point of the
trip is to look at pictures of the right organism.

---

## 40. Adding photographs, and what to do when the answer is simply wrong — 19 Aug 2026

### Several photographs at once

"I often take out my phone and take a few pics of a bug and then feed it into the app later."
The picker took one image per trip, so three angles of the same moth meant three round trips.
`PickMultipleVisualMedia`, capped at six — five angles is thorough, twenty is a gallery and each
one costs an inference pass.

That cap exposed something already latent. A 12-megapixel photograph is **48 MB** as
ARGB_8888, and the app was holding every photo of a sighting in memory at full sensor
resolution. Five at once is 240 MB against a default heap around 256 — multi-select just made
it one gesture instead of five.

So decoding now caps the long edge at 2,048 px. The worry was that pre-shrinking would move the
model's answers, because the ONNX graph does its own antialiased resize to 224 and a second
resample is a second chance to drift — §22 cost 8% of predictions exactly that way.

**Measured, on eight 2,048 px photographs through the shipped model:**

| pre-shrink to | top-1 unchanged | mean shift in the top class's probability |
|---|---|---|
| 1,024 px | 8 / 8 | 0.0025 |
| 512 px | 8 / 8 | 0.0065 |

The 224 px resize dominates everything above it. 2,048 is far inside that margin. Eight images
is a small sample and the effect is small enough that it would take a much larger one to say
anything more precise — but the decision only needed "is this anywhere near the 8% that
preprocessing drift cost", and it is not.

### Adding a photograph now re-runs the model

Reported: added a second photo to a saved record, and the determination did not change. The home
screen literally promises otherwise — *"photograph one again and it may settle."*

It re-runs now, over every photograph the record holds, and **offers** the result: "With 3
photos the model now says X — 84%." Never applied silently, and never at all on a record the
*user* determined; the model does not get to reopen a question a person has already answered.
Accepting keeps `determinedBy = MODEL`, because it is still the model's call — it simply had
more to look at. Recording it as the user's would be a lie about who decided.

### "I don't think the app is right, and I have no idea what it is"

The hard case, and the app had no answer at all. Correcting requires a name, and there was none
to give.

There is always a rank you *do* believe, though. You can reject "Double-striped Pug" and remain
perfectly sure it is a geometer moth, or at least a moth. **Keep it broader** offers the
lineage above the answer — genus, family, order — and stores the sighting at the deepest rank
you actually trust. That is a real record, still settleable later, with the model's original
claim kept on it. It is the same argument this whole app is built on, finally pointed in the
direction the user needs rather than only the one the model does.

### Why this happens, which is worth being blunt about

The model can only ever answer with one of the **2,285 species it knows**, and of those only
**468 are Lepidoptera** — 104 Geometridae. Denmark has thousands of moth species. For a random
moth on a wall, the odds that its actual species is in the model are not good, and when it is
not, the model has no way to say so. It returns the nearest thing it knows, with a confidence
that reflects how sure it is *among its own classes* and says nothing about whether the right
answer was ever on the list.

No amount of calibration fixes that. Three things do, in increasing order of work:

1. **The threshold, which already exists.** At 95% many of these become family-level answers,
   which are correct. It is the one lever a user has today and nothing in the app connects it to
   this problem.
2. **More taxa.** The training threshold is ≥50 Danish observations, giving 2,395 taxa.
   Measured from the same data: **≥20 observations would give 3,667 — 1,272 more.** That is a
   pipeline re-run, not a redesign.
3. **An explicit "not in my list" answer.** Open-set recognition, genuinely hard, and not
   something to promise.

**[open]** Which of those, and in what order.

---

## 41. What a retrain costs, and the shape of the decision — 20 Aug 2026

The coverage problem in §40 has one real fix: more taxa. What that costs, measured rather than
estimated.

### The threshold table

From the cached stage 2 join, photo cap 150:

| min observations | taxa | moths & butterflies | new photos | stage 3 on the laptop |
|---|---|---|---|---|
| **≥50** (shipping) | 2,376 | 468 | — | done |
| ≥40 | 2,637 | 513 | +20,725 | ~1 h |
| ≥30 | 3,037 | 579 | +45,394 | ~2½ h |
| **≥20** | 3,627 | 679 | +71,775 | ~4 h |
| ≥15 | 4,069 | — | +86,197 | ~5 h |

Hours from the *measured* stage 3 rate — 333,702 photos in 18.5 h, so about 18,000/hour.

At ≥20 the Geometridae go 104 → 148, plus 54 Noctuidae, 29 Tortricidae, 12 Crambidae. Outside
Lepidoptera: 159 beetles, 86 flies, 60 bees and wasps, 59 gilled fungi, 41 spiders.

The new classes are thin — median **54 photos** each in the 20–49 band, 31 in the 15–19 band.
That is the cost side, and it will show up as lower leaf top-1.

### Two things that make this much cheaper than it looks

**Stage 3 resumes by photo id, and the sampling is per taxon.** `sample_photos` builds a fresh
RNG per taxon (`random_state=seed` inside the group loop), so widening the threshold cannot
perturb which photos an existing taxon contributes. Checked rather than assumed — the ≥20
manifest against the shipped ≥50 one:

```
old   333,702 photos / 2376 taxa
new   405,477 photos / 3627 taxa
kept  333,702  (100.00% of the old set)
gone        0
NEW    71,775  <- the only ones stage 3 has to embed
```

A strict superset. The 84 shards on the laptop are all still good.

**`lifelist-images --joined` skips the archive.** Re-deciding the threshold used to mean
streaming the 12.7 GB open-data tarball again, because stage 2 always started from the raw
tables. The join is deterministic and already cached; only the sampling depends on the
threshold. Now it is a two-minute job.

That gap is worth naming for its own sake: **the threshold is the single decision in this
pipeline most likely to be revisited, and it was the most expensive one to change.** Cost of
reversal should track how likely a decision is to be wrong, and this had it exactly backwards.

### Embed once, decide after

Each threshold's photo set is a subset of every lower one, and a head fit is minutes against
hours of embedding. So the right move is to embed down to ≥20 and then train and evaluate heads
at 20 / 30 / 40 / 50 from the same embeddings, choosing on measured accuracy. One four-hour run
buys the whole comparison instead of one guess.

### The metric that decides it is not leaf top-1

Adding 1,251 thin classes will lower top-1; that much is arithmetic. The question is whether
**rollup accuracy at a fixed threshold** holds, and it plausibly does, because a class the model
cannot separate produces a genus or family answer — which is *correct* — rather than a confident
wrong species. That mechanism is the entire reason this app can afford coverage that Seek could
not.

Alongside it: how often the true species was in the model's vocabulary at all. That is the
number §40 is really about, and no run has ever reported it.

### Stage 5, finally

`evaluation.py` breaks every metric down by group, because one headline number has been hiding
the answer to the question that keeps coming back from real use — *how good is it on moths?* A
model at 94.7% overall can be 97% on birds and 70% on micro-moths, and only one of those
describes the evening someone actually had.

Grouped by the **true** taxon, never the predicted one: a model that called every moth a beetle
would otherwise report excellent accuracy on moths, having no moths left to be wrong about.
Temperature is the single one fitted on the whole validation set, deliberately — refitting per
group would make every group look calibrated and destroy the finding.

`threshold_sweep` reports the same table at several thresholds, which answers a question the app
currently leaves to the user: **should the confidence threshold differ by group?** If birds
reach 95% rollup accuracy at 0.70 and moths need 0.90, one dial is serving two very different
instruments.

One test earned its place immediately. The obvious invariant — "a higher threshold never lowers
rollup accuracy" — is **false**, and asserting it would have hidden the trade the sweep exists
to show. Retreating up the tree turns wrong species into right genera right up until it reaches
root, and a refusal is never credited as correct. Accuracy rises and then falls off a cliff. The
monotone quantity is the refusal rate, and that is what the test asserts.

The group keys now exist in Python as well as Kotlin, so `tests/test_evaluation.py` reads
`LifeList.kt` and fails if the two lists drift — the same trick `gen_golden.py --check` plays on
the rollup.

---

## 42. The last two artefacts with no committed builder — 22 Aug 2026

Two more files in `shared/model/` were made by scripts in a scratch directory and then
committed: `head.npz`, and the iNaturalist→GBIF crossing that decides what the head's classes
even are. Both now have builders in the repo, under test.

**`training/src/lifelist_train/bridge.py` + `lifelist-bridge`.** The crossing is the step that
went from 83% of photographs matched to 97.2% over three attempts, and it lived nowhere. It now
precomputes `shared/model/taxon_bridge.json`, which matters beyond tidiness: with the crossing
written down, **stage 4 needs neither the 31 MB GBIF dump nor the 39 MB iNaturalist taxa table**.
A laptop with embeddings and that one file can fit a head. The two rules from `names.py` carry
over unchanged — a homonym is refused rather than guessed, and a genus-rank label becomes an
indeterminate leaf (§1.1a) rather than being forced onto some species underneath.

`bridge.restrict` is what makes the threshold decision cheap. Every higher threshold is a subset
of the taxa the artefact already covers, so narrowing is a dictionary comprehension and only
widening needs a rebuild — hence: **build the bridge at the lowest threshold you might ever
want.** One subtlety earned a test. A genus keeps its indeterminate leaf only if that leaf
itself survives the narrowing; otherwise the taxonomy grows a leaf with no photographs behind it
and every invariant downstream is quietly wrong.

**`training/src/lifelist_train/cli/train.py` + `lifelist-train`.** Stage 4, with `--compare 50 40
30 20`: fit a head at each threshold from the one embedding set, print one table, write nothing.
A head fit is minutes against hours of embedding, so the threshold gets decided on measured
numbers.

**Comparing thresholds fairly is not obvious, and this is the part worth remembering.** A
3,536-class model and a 2,294-class model are not solving the same problem — the bigger one is
being asked harder questions, and its lower overall accuracy is not evidence that it is worse.
So every candidate is *also* scored on the same test photographs: those whose true taxon
survives the strictest threshold in the comparison. That column, and only that column, can be
read down the page, and it answers the question actually being asked — **does adding thin
classes damage the ones we already had?**

Two guards, both from bugs already made here. `--commit` refuses to run alongside `--compare`,
because a flag that fits four models and silently saves one is a trap. And it returns 1 if every
vernacular is null, which is exactly the taxonomy that shipped in §28 and went unnoticed for
weeks.

Verified rather than assumed: the artefacts this writes have the **same schema as the ones
already shipped** — identical `model_meta.json` keys but for a new informational
`min_observations`, identical node fields, identical `head.npz` arrays and dtypes — and
`TaxonomyAssets` reads with `ignoreUnknownKeys`, so the new field cannot break the app. Both
CLIs were run end to end against a synthetic five-taxon dataset, since the container had no
copy of the real inputs: the bridge crossed 5/5 with the genus becoming `-1036775`, and the
trainer split, fitted, calibrated, printed the comparison table and the per-group table, refused
`--compare --commit`, and wrote the three artefacts.

What is *not* verified: the real numbers. `taxon_bridge.json` has to be built where the inputs
live, which is Stefan's laptop, and the earlier one-off measured 3,536 of 3,627 taxa crossing
(97.5%) into 6,673 nodes and 3,453 leaves, with 29 GBIF genus records fetched. Reproducing those
figures through the committed builder is the check that this section is worth anything.

---

## 43. Two out-of-memory kills, and what they were hiding — 22 Aug 2026

`--compare 50 40 30 20` was run in a 7 GB cloud container against the real 410,802 embeddings.
It was killed twice, and both causes were mine rather than the container's.

**The first: `--compare` held every candidate's test logits.** Those are photographs × taxa —
about half a gigabyte at 3,482 classes — kept so the per-group tables could be printed at the
end. Four of them alongside a 410,000-row embedding frame reached 6 GB three fits in. Each group
table is now rendered immediately, while its logits are still around, and the arrays are dropped
before the next fit. Only the model actually being written keeps its weights.

**The second: `evaluate` ran the softmax over the whole test set at once.** `softmax` works in
float64 and holds three arrays — scaled, exponentiated, normalised — so 38,000 test photographs
at 3,482 classes is three gigabytes of peak for a number then consumed one row at a time. It now
runs in blocks of 4,096. **The softmax is row-wise, so the arithmetic is bit-for-bit what it
was**, and the golden fixture confirms it. A third, smaller waste went with it: `fit` stacked
all 400,000 embeddings into one 820 MB array only to slice three disjoint pieces out of it, so
the whole thing was paid for twice at the moment it mattered.

Worth writing down because of what the failure looked like. `nohup` swallowed the kill, so the
log simply stopped after "`>=30 observations: ... 375,171 photos`" — no traceback, no exit
status, nothing to say the run had not merely got slow. **A background run needs its own
liveness check**; here that was `dmesg | grep oom-kill`, which said in one line what an hour of
staring at the log did not.

None of this would have shown up on the laptop, which has the headroom to absorb all three. That
is the argument for having run it here.

## 44. The threshold, measured — 22 Aug 2026

Full numbers in RESULTS.md, Run 3. The three findings:

**Rollup accuracy stops falling at ≥30.** 94.7 → 94.6 → 94.4 → 94.4 on the shared test
photographs. The last 551 taxa cost nothing on the metric the product is judged on. Leaf top-1
keeps sliding (85.4 → 83.9), which is the design working: the model is less often certain of the
exact species and the rollup answers one rank up instead.

**Calibration does not degrade.** ECE is 0.018 at ≥50 and 0.018 at ≥20. This was the number most
at risk — stated confidence is the differentiator (§18) — and a model carrying 50% more classes
at identical ECE is the strongest single argument for the lower threshold.

**The extra classes are moths.** Lepidoptera 468 → 676, Geometridae 104 → 147. That is the
failure from §40 addressed at its cause: a pug moth was confidently misidentified because the
real species was not in the model at all, and no amount of calibration fixes a class that does
not exist.

The ≥50 row reproduces the shipped model (Run 2: 94.7% rollup, 85.6% top-1, ECE 0.017, T 0.731)
through the committed builder and a re-derived manifest, and reproduced to the digit across
three separate runs. That is the check that §42 is worth anything.

---

## 45. The stages disagreed about where they were being run from — 22 Aug 2026

`lifelist-wikipedia` defaulted to `shared/model/taxonomy.json`, which is right from the repo
root. `lifelist-export` documented `../shared/model/head.npz`, which is right from `training/`.
`lifelist-train` inherited the first convention while its docstring told you to run it from the
second. So the defaults were wrong roughly half the time, silently — `--bridge` resolving to
`training/shared/model/taxon_bridge.json` produces "not found, run lifelist-bridge first",
which reads as a missing artefact rather than a missing directory level.

`shared_model()` walks up from the package to find `shared/model/`, so every stage resolves the
same directory from either working directory. Only the defaults changed; an explicit path is
still taken as given, relative to the cwd, as it always was.

Small, but it is the second time this repo has cost an hour to a path convention nobody wrote
down, and the person who hit it was running a 65-minute job at the time.

---

## 46. The location on a gallery photograph was never the photograph's — 22 Aug 2026

Asked to double-check that a record is geotagged from the picture rather than from the phone.
The code read as if it were: EXIF first, phone fix only as a fallback, with a comment saying
exactly that. It was wrong anyway, and silently.

**Since API 29, MediaStore and the photo picker hand out URIs with the location tags stripped.**
Reading EXIF from one returns null for latitude and longitude no matter what the file contains.
So `Gallery.coordinatesOf` always came back empty, the fallback always fired, and every
photograph chosen from the gallery was filed at wherever the phone was standing when the record
was kept — a moth photographed last week in another county gets today's coordinates, and the
record shows a place name that looks like evidence.

Two halves to the fix. `ACCESS_MEDIA_LOCATION` in the manifest and requested at the camera,
alongside the coarse-location permission the user is already being asked for — one
`RequestMultiplePermissions` rather than two launchers, because a second dialog raised while
the first is up is dropped. Then `MediaStore.setRequireOriginal(uri)` before opening the
stream, which is the actual ask for the unredacted file. It throws when the permission is
missing rather than degrading, so the permission is checked first and the plain URI is the
fallback.

**The honest half matters more than the fix.** `Record.locationSource` now records which of the
two claims a coordinate is — `PHOTO` or `DEVICE` — and the record sheet says "from the photo"
or "from your phone" under the coordinates. On a phone where the user declines the permission
the app still cannot read the photograph's location, and the point is that it now says so
instead of quietly substituting a different fact. A wrong coordinate is worse than a missing
one, because it looks like data.

Worth noting what made this invisible for so long: on the developer's own device, the photo
being tested was usually taken minutes earlier in the same place, so the phone fix and the
EXIF agreed. The bug only shows up in the use it was built for — coming back to pictures taken
somewhere else.

## 47. Three things from carrying the app around — 22 Aug 2026

**The volume keys take the picture.** Every camera app on the phone does this, and a photograph
of an insect is usually taken one-handed at an angle where the on-screen button is the hardest
thing on the device to reach. The key arrives at the Activity and the shutter lives several
composables down, so `VolumeShutter` holds one listener that the capture screen registers while
it is on screen and hands back when it leaves. The Activity consumes the key only while
somebody is listening — everywhere else in the app the volume keys are still volume keys — and
swallows the matching key-up, or the system volume panel appears on release.

**A gallery button on the home screen.** Choosing an existing photograph was reachable only
*through* the camera, which is a strange thing to make somebody open in order to say "not the
camera". The home screen now has two actions, because there are two ways a sighting happens:
pointing the phone at something now, and coming back to the pictures you already took. The
picker is the same multi-select contract, so several angles of one moth are still one sighting.

**Multi-select was already there** and did not need doing: `PickMultipleVisualMedia(6)` on both
the capture screen and add-a-photo-to-a-record, from §40.

---

## 48. The icon, the roll, and the three facts you can fix — 23 Aug 2026

**A moth, seen from above.** Four candidates were drawn and shown at launcher size, which is
the only size that settles anything: a ring of ticks read as a stopwatch, a stack of bars read
as a hamburger menu, and a taxonomy descending to the node it can defend — conceptually the
right icon, since it is the only one that says what the app *does* — read as a molecule at
48px. The moth won because it is the thing the app is actually pointed at and because every
competitor's icon is a green leaf. Two wing pairs rather than one: a butterfly's silhouette is
a pair of ovals and a moth's is swept-back forewings over smaller hindwings, and at 48px that
difference carries most of the recognition. Foreground, background and monochrome layers, drawn
inside the 66dp safe circle with the antenna tips as the outermost points.

**Our own grid over the camera roll.** The system photo picker cannot be pointed at a folder —
that is the one thing it does not expose — and DCIM is where photographs of animals are;
everything else in the picker is screenshots, saved memes and receipts. So `PhotoLibrary`
queries MediaStore directly, filtered to DCIM, newest first.

The trade is a permission, and it is a real cost: the photo picker needs none, because the user
hands over specific images and nothing else. It buys three things — only camera photographs,
newest first without scrolling past today's messages, and multi-select that looks like
multi-select rather than hiding behind a long press. **The system picker stays as the fallback**
on the same screen, so refusing the permission costs the grid rather than the feature.

Two details that would have been bugs. `DATE_ADDED` is in seconds and `DATE_TAKEN` is in
milliseconds, so falling back from one to the other without scaling puts every imported
photograph in January 1970 — at the bottom of a newest-first grid, which is exactly where it
would not be noticed. And the filter is `DCIM/%` rather than `DCIM/Camera/%`: which subfolder
of DCIM a phone uses varies by manufacturer, and being slightly generous beats an empty grid.

**Editing a sighting** covers the three facts nothing else can fix — the date, because a
photograph imported later is dated when it was kept rather than when it was taken; the place,
because a reverse geocode says "Frederiksberg" when you were in one specific hedge; and notes,
because a field guide has margins for a reason. Deliberately *not* the determination, which
already has three routes of its own, each keeping what the model said alongside your answer.

**The coordinates are not editable, on purpose.** A typed place name is a label you chose; a
latitude is a claim about where you were. Making the second hand-editable turns the one field
that now carries its provenance (§46) back into one that does not.

Delete removes the row immediately and the photographs only when the undo snackbar goes —
reversible while the offer is on screen, and files in the app's own directory only, because the
camera roll is not ours to tidy.

**One bug from §46 caught here.** `Record.locationSource` was added to the model and rendered on
the record sheet, but never added to `RecordStore.Stored`, so it was dropped on every save and
every record read back as "provenance unknown". The field that exists to stop the app quietly
losing where a coordinate came from was quietly losing where a coordinate came from. Found by
reading the store while adding `notes` beside it — which is the argument for keeping the
serialised shape in one small file that a person can read top to bottom.

---

## 49. The reference index could not grow — 23 Aug 2026

The ≥20 head was trained: 3,482 leaves, temperature 0.7586, 3,096 nodes carrying a vernacular,
and the numbers reproduce the comparison exactly. Before shipping it, the three stages that
still had to run were read rather than trusted. Two were fine. One would have shipped a
silent hole.

**`lifelist-reference-index` could only ever rebuild the taxa it already had.** Its pairs came
from the previous index — that was the point, since the GBIF↔iNaturalist crossing is recorded
there so a rebuild never has to reconstruct it. But it means a rebuild after a retrain fetches
exactly the 2,294 taxa the old index knew about and writes an index still covering 2,294. Every
one of the 1,188 new species would identify correctly and then show a blank where the
comparison photograph goes, with nothing in the run's output to say anything was missing. The
count would have gone *up* on the fallback line and looked healthy.

The fix was already sitting in the repo: `taxon_bridge.json` holds the crossing for all 3,536
taxa (§42), which is precisely what this needs. `--bridge` is now the default source and the
taxonomy decides which of them are leaves. Signed ids, not absolute — an indeterminate leaf is
`-1036775`, and taking `abs` would file "some *Carabus*" under the genus node, which is not a
leaf and is not what the result screen looks up. Two tests pin both.

**`lifelist-wikipedia` was already incremental** and needed nothing: it plans titles from the
taxonomy and skips anything cached or known-absent, so it fetches the new taxa and no others.
That is §31's resume cache doing the job it was built for.

**`lifelist-export` is size-agnostic** — it reads the class count out of `head.npz` and stamps
the meta with it — and, more usefully, **CI already runs it.** The release workflow exports the
ONNX, copies the taxonomy, meta and Wikipedia into assets, and fetches the reference
photographs, all on a tag. So the local work is the two index rebuilds and a commit; the 350 MB
artefact is not something to build by hand at all.

**§45 was not finished, and running a stage through the MCP server is what found it.** Two
`shared/model/...` defaults were still resolved against the cwd — `--out` in the bridge builder,
and `--previous` and `--out` in the reference index. From `training/`, which is where these
stages run, the index looked for `training/shared/model/reference_photos.json` and reported
"not found", which reads as a lost artefact rather than a wrong directory level. There is now a
test that walks the CLI package and fails on any `Path("shared/...")` default, because fixing
this by hand twice is evidence it will be fixed by hand a third time.

**The MCP server grew one verb.** `stage(name)` runs `reference-index`, `wikipedia` or `export`
from a fixed dict of argument vectors — a name, never a command, which is the rule the whole
file exists to keep. Training is deliberately absent: an hour-long run that writes the shipped
head should be something a person starts on purpose.

---

## 50. The reference index, rebuilt — 23 Aug 2026

Run through the MCP server's new `stage` verb, against the ≥20 taxonomy.

| | before | after |
|---|---|---|
| leaves with a photograph | 2,294 | **3,462 of 3,482** |
| from iNaturalist's curated list | 2,289 | 3,509 |
| falling back to a training photo | 5 | 7 |

Twenty leaves have no photograph at all, which is the expected residue: a taxon whose curated
list is empty or entirely under licences the pipeline cannot re-encode (§37 excludes `nd`).

**One bug the rebuild exposed: 51 duplicate `taxon_id`s.** 3,531 (gbif, inat) pairs for 3,482
leaves — iNaturalist splits where GBIF lumps, so a species and a subspecies of it both cross to
one key. `build_index` appended an entry per pair, so the index shipped the same taxon twice and
which photograph the app used depended on the order it read them in. Reproducible only by
accident, and a rebuild could silently swap the picture on a record.

Now one entry per leaf: a curated photograph beats a fallback, and the lower iNaturalist id
breaks the tie, so two rebuilds of the same inputs give the same file.

### Both indexes, rebuilt clean

| | ≥50 model | ≥20 model |
|---|---|---|
| leaves | 2,294 | 3,482 |
| with a reference photograph | 2,294 | **3,462** (99.4%) |
| duplicate entries | 51 would have shipped | **0** |
| with a Wikipedia intro | 2,220 | **3,261** (93.7%) |
| Wikipedia bundle | 2.6 MB | 3.67 MB |

The Wikipedia run found an empty resume cache and fetched all 6,675 titles rather than only the
new ones — sixteen minutes instead of five, and no harm done, but worth knowing that the cache
lives outside the repository and does not survive a machine that has been cleaned up. The
incremental path is right; there was simply nothing to be incremental against.

Twenty leaves still have no photograph and 221 no article. Both are residue rather than
failure: a taxon whose curated photographs are all under licences the pipeline cannot re-encode,
and a species English Wikipedia has never written about.

---

## 51. Every family lost its common name — 23 Aug 2026

`tests/test_shipped_assets.py` reads the shipped taxonomy rather than a fixture, and the moment
the ≥20 one landed, two of its assertions went red. Both were real.

**0 of 691 families carried an English name**, where the ≥50 taxonomy had more than 60%. The
cause is a decision made in §42 and written down as if it were obviously right: `needed_keys`
listed only the leaves and the indeterminate parents, because "`build_taxonomy_nodes`
reconstructs the ancestors from each record's own `lineage` and `lineage_names`". It does — and
that gives the taxonomy the correct shape, the correct ranks and the correct scientific names.
**What a lineage does not carry is a common name.** So "Anatidae" shipped with no "Ducks, geese
and swans" behind it, and so did every order, class and phylum. Costing a megabyte of records to
keep the whole upper tree readable is not a close call, and the bridge now ships the ancestors.

A second bug hid behind that one. Even with the records present, `build_taxonomy_nodes` skipped
any taxon whose key was already in the node map — and an ancestor usually *is*, put there as a
bare stub by the first leaf that mentioned it. Whether a family got its name depended on whether
its record happened to be iterated before or after its own children. The real record now fills
the stub in.

**And common names were not capitalised.** "sooty mud dweller", "black-streaked dung beetle" —
GBIF's vernacular field is inconsistent, and the ≥50 model never showed it because the taxa it
covered are the well-known ones somebody had already tidied. Only the first character is
touched: title-casing the rest turns "St John's-wort" into "St John'S-Wort", and lowering it
ruins "Daubenton's bat".

### The fix did not work, and the reason is worse than the bug

Rebuilding the bridge with the ancestors added produced **exactly the same 3,482 records as
before**. The ancestors were being added to `needed_keys` and then dropped again one line later
by `if k in records`, because **stage 1 fetched species and nothing else**: `taxa_raw.json` is
19,992 records and every single one is rank `species`. There was never a family record on disk
to ship.

So the higher ranks have to be *fetched* — two GBIF requests each, the same pair stage 1 makes
for a species, for about 3,200 keys. Written serially, that estimate of "twenty minutes" was
wrong: it ran past the server's half-hour ceiling and was killed with nothing written. It is
now concurrent, the way stage 1 has always fetched, and it checkpoints to
`cache/gbif_ancestors.json` every 250 keys — so a build that dies costs the next one nothing.
`ThreadPoolExecutor.map` yields in submission order, so twelve workers and one produce the same
file.

**A test passed through all of this.** `test_the_document_ships_the_ancestors` asserted
`doc["taxa"] == [] or {keys} >= {leaf}` — an empty list satisfied it, and the fixture's
ancestors were not in its records, so it never had the chance to fail. Written to pass rather
than to catch. It now builds a family record, ships it, and reads its common name back.

### And one more test that only passed because the data was empty

With the genera finally carrying common names, `test_indeterminate_leaves_inherit_their_genus_name`
went red for the first time. `_add_indeterminate_leaves` built `Arctium sp.` with no vernacular
at all, and the assertion is guarded by `if parent.get("vernacular_en")` — so for as long as no
genus had a name, there was never a parent name for the child to fail to inherit. Two tests in
this section passed for weeks by writing themselves out of the way of the bug.

The synthetic leaf now takes the genus's names, which is what it *is*: "some burdock", not a
nameless node under Burdocks. Without it, `Arctium sp.` reaches the result screen as Latin only
— exactly the reading §1.1a exists to avoid.

### Fixing labels without refitting an hour-long head

None of this changes what the model *learned* — only what the app reads out. `lifelist-train
--taxonomy-only` rewrites `taxonomy.json` from the bridge and stops.

That is safe because `assign_leaf_indices` orders by ascending taxon id and an ancestor is a
parent by construction, so adding ancestor records adds no leaves and moves none. **That is an
argument, and an argument is not a check**: the new leaf ordering is compared against the
taxonomy already on disk and a mismatch aborts the run. Refitting an hour-long head to change a
string would be silly; shipping a head whose class 1,847 quietly means a different animal would
be much worse.

## 52. Two more verbs, and the one that had already cost a release — 23 Aug 2026

Asked why the artefacts could not be committed from here. Because the MCP server had
`git_apply_patch`, `git_push` and `git_tag` but no `commit` — every commit until now arrived as
a patch, and `git am` stages and commits in one step, so the gap never showed. Artefacts are the
one thing patches cannot carry: they are produced on that machine, they are megabytes of binary,
and a 12 MB patch is not a thing to send.

`commit_artefacts(message)` fills it, staging `shared/model` and the app's assets and nothing
else. Not a general `git add`: source keeps arriving as a patch, where it can be read as a diff
before it lands, which is the property that makes this server worth trusting.

**`git_push(tags=True)` ran `git push --tags`, which pushes the tags and not the branch.** It
had already cost something: `v0.9.0` reached origin and CI built a release from it while `main`
sat two commits behind, with the model commit existing nowhere but one laptop. It now pushes the
branch and then the tags.

**Long output was truncated from the wrong end.** `run` kept the first 20,000 characters, and a
stage that fetches 3,500 taxa says what it did at the *end* — how many crossed, how many fell
back, what it wrote. Every one of those lines was cut while hundreds of lines of HTTP debug
survived, and twice in one afternoon the summary had to be recovered by reading the artefact
instead. It now keeps a quarter of the budget at the head and three quarters at the tail.

---

## 53. The DCIM grid did not work on the phone — 23 Aug 2026

Tried in the field on v0.9.0 and reverted the same day. The system photo picker is back, with
multi-select, which is the part that was actually wanted.

What it cost to find out: a `READ_MEDIA_IMAGES` permission the picker never needed, two files,
and a screen. What it bought is worth writing down, because the idea will come back.

**The premise was sound and the implementation was untestable here.** There is no emulator in
this container — Paparazzi renders composables on the JVM through layoutlib, which draws a
screen but has no MediaStore behind it. So `PhotoLibrary.recent` was reasoned about carefully
(two real bugs were caught by reading: `DATE_ADDED` in seconds against `DATE_TAKEN` in
milliseconds, and `DCIM/%` rather than `DCIM/Camera/%`) and then shipped without ever having
returned a row. Reading is not running. **A screen whose entire content comes from a system
service this environment does not have is a screen that cannot be built here**, and that is a
better rule to take away than anything about MediaStore.

If it is ever revisited, the thing to establish first is which of these it was: the permission
refused or auto-denied, the query returning nothing, or the grid drawing but the thumbnails
failing. They have completely different fixes and the failure looks identical from the outside —
an empty screen.

**`ACCESS_MEDIA_LOCATION` stays.** It is not part of the grid; it is what §46 needs so a
photograph's own coordinates can be read at all. Whether the *photo picker* honours it is the
open question there, and the app is now honest about the answer either way: the record says
"from the photo" or "from your phone", so the field will show which one is actually happening.

---

## 54. The app was feeding the model a wall — 24 Aug 2026

A moth on a white door frame. Our app: *Gymnoscelis rufifasciata*, Double-striped Pug, 75%.
Seek, ObsIdentify and Arter all said *Pelurga comitata*, Dark Spinach — ObsIdentify at 100%.

**Dark Spinach is in the model.** Leaf 2473, common name already attached. So this was never
the coverage problem the ≥20 retrain was meant to fix, and the retrain could never have fixed
it. Running the shipped head on the photograph directly:

| input | top-1 | Dark Spinach |
|---|---|---|
| the whole photograph, as the app sends it | Double-striped Pug, 0.726 | rank 12, p=0.003 |
| cropped to the moth | **Dark Spinach, 0.954** | rank 1 |

Same weights, same image, opposite answers. The photograph is 2160×3840 and the moth is about
450 px across. `Identifier.squarePixels` crops to a square of side `min(w, h)` — the full 2160
— and the graph scales that to 224. **The model was being shown a 45-pixel moth in 224 pixels of
paint.** At that size a Dark Spinach and a Double-striped Pug are both brown smudges with wavy
lines, and it picked the commoner one.

### Measured, because one moth cannot choose a policy

300 reference photographs — known species, subject filling the frame — scored twice: as they
come, and pasted at a fifth of the frame width onto a blank wall, which is what a phone
photograph of a moth actually is. Threshold 0.70.

| policy | subject fills frame | | | subject small in frame | | |
|---|---|---|---|---|---|---|
| | correct | species | ECE | correct | species | ECE |
| single view (what shipped) | 92.3% | 83.2% | 0.034 | **53.4%** | **1.0%** | **0.464** |
| most confident zoom | 89.6% | 87.6% | 0.044 | **90.3%** | **79.5%** | **0.029** |
| mean of probabilities | 92.6% | 23.2% | 0.182 | 93.6% | 22.5% | 0.255 |
| mean of logits (§3.2) | 93.6% | 53.7% | 0.058 | 93.0% | 48.0% | 0.107 |
| mean of logits, zoomed only | 89.9% | 30.2% | 0.105 | 93.0% | 61.1% | 0.046 |

The first row is the bug at scale. When the subject is small the app was **right about half the
time, reached species once in a hundred, and had an ECE of 0.464** — not merely wrong but wrong
and certain, which is the one failure this project exists to avoid.

**Picking the most confident zoom sounds reckless and the measurement says otherwise.** A crop
that misses the animal is not confidently wrong; it is diffusely unsure, because blank wall
looks like nothing in particular to a model trained on organisms. So the confident view is
almost always the one that found the animal. It recovers 90.3% accuracy and 79.5% species on
shrunken photographs at ECE 0.029 — *better calibrated than the shipped path is on well-framed
ones* — and on well-framed photographs it costs 2.7 points of accuracy while **gaining** 4.4
points of depth.

Averaging was the tempting alternative and it is the one that fails. It holds accuracy up and
throws the species away — 23% and 48% species-level — which is the product.

### What shipped

Four zooms — the whole frame, a third, a half, a quarter — with a budget of eight inferences per
identification, so one photograph gets four zooms and six photographs get one each. Several
photographs of an animal are already several views of it, which is where the budget should go.

**The framing guide was lying, and that is fixed too.** It was drawn at two-thirds of the frame
width while the model cropped to the full width, so anything carefully lined up inside it was
seen at two-thirds the intended scale. The guide now matches the square the model starts from.

The user was clear that a manual crop step is not wanted, and this needed none.

---

## 55. "12 of 310 Geometridae" — 24 Aug 2026

A rarity indicator was asked for, and the Red List is the obvious answer and the weakest one:
it measures extinction risk, not whether a find was good. A Mallard and a Dark Spinach are both
Least Concern, and one of them you see every day. So the Red List ships as a **badge**, and the
thing it is actually valuable for is something else entirely.

**It carries a family for each of 13,899 Danish species, which is a denominator.** Until now the
only number available for "how many of these are there" was our own vocabulary — 147 Geometridae
— which measures how much training data could be scraped and moves under the reader at every
retrain. Denmark has 310. That is a fact about the country, and it is the number the app shows.

| family | the model knows | Denmark has |
|---|---|---|
| Geometridae | 147 | 310 |
| Noctuidae | 167 | 377 |
| Syrphidae | 63 | 298 |
| Asteraceae | 99 | 333 |
| Anatidae | 41 | 65 |

Coverage: 2,538 of 3,482 leaves matched by scientific name, 79% of leaves in a family the Red
List also lists, 128 species worth a badge, and 47 Danish vernaculars for species where ours
were blank.

### Fixed at family, on purpose

The better-sized denominator comes from walking up until a clade has enough members — family
53% of the time, order 29%, class 10%. It was rejected: a reader has to work out what level each
number is at before it means anything, and consistency is worth more than fit. Family is what
field guides are organised by. Being occasionally awkward — three Canidae — is the smaller cost.

The tiny-family worry mostly dissolved once the denominator came from Denmark rather than from
us: leaves whose family has one species drop from 9% to 5%, and 55% now sit in a family of
thirty or more.

### Three decisions that keep the number honest

**`max(Denmark, ours)`, never Denmark alone.** The Red List does not assess every group — it
lists 19 Plantaginaceae where the model recognises 31. A denominator smaller than the numerator
is worse than one that undersells the country.

**The sentence changes with the source.** "Geometridae in Denmark" when the total is Denmark's,
"Geometridae this app can recognise" when it is ours. Not a hedge for its own sake: the second
number moves when the model is retrained, and a reader who takes it for a fact about Denmark has
been misled by us.

**Species only, in the numerator.** A record kept at genus — "some *Eupithecia*" — is a real
record and the whole point of the rollup, but it is not one of the 310, and counting it as one
would make the numerator a different kind of thing from the denominator. Indeterminate leaves
carry negative ids and are excluded for the same reason.

### Built

13,899 assessments fetched in eight minutes. **2,538 of 3,482 leaves matched (72.9%), 210 worth
a badge, 47 Danish names gained, 928 families with a Danish total** — 71 KB of artefact.

The release workflow copies it into assets behind an `if`, and warns when it is missing rather
than failing. The app draws no rows without it, which is the right fallback and a silent one,
so the build says out loud what it shipped without.

### Not IUCN

*"All forms of reposting, and any sub-licensing, reselling, or other forms of redistribution of
IUCN Red List Data… are strictly prohibited without the prior written permission of IUCN."* An
offline-first app bundles its data, and bundling is redistribution. The Danish list's terms are
one sentence — free for anyone to use as they are, not without proper citation — so the citation
travels inside the artefact rather than in a comment, and the screen that shows a category shows
where it came from.

---

## 56. The permission was asked for on a screen the gallery button never visits — 24 Aug 2026

Field report: the location on a record chosen from the gallery reads **"from your phone"**. That
line exists because of §46, so it did its job — but the cause is not the one it was built to
expose.

`ACCESS_MEDIA_LOCATION` was requested inside `LaunchedEffect(screen)`, guarded by
`if (screen != Screen.CAPTURE) return@LaunchedEffect`. The reasoning in §46 was sound: ask while
the user is already granting the camera. Then §47 added a gallery button to the *home* screen,
which opens the picker directly and never touches the capture screen. So on that path the
permission was never requested at all, `setRequireOriginal` was skipped, and every photograph
arrived with its coordinates stripped.

**Two features that each worked, composed into one that did not.** Neither commit was wrong on
its own, and nothing in either test would have caught it — the failure only exists in the path
between them.

The request now happens before the picker rather than on the way into a camera that path never
opens, and the launcher hands the user straight on to the picker when they answer, so the first
gallery use is not the one that silently misses out.

**What this does not yet settle.** It is still unknown whether the system photo picker honours
the permission at all — that was the open question §46 left, and this bug was standing in front
of it. The record still says which source it used, so the next gallery photograph answers it: if
it says "from the photo", the picker honours it; if it still says "from your phone" with the
permission granted, it does not, and the honest options are to read location only from the
camera path or to stop offering it for gallery photographs.

---

## 57. Adding a stage should not cost a restart of the desktop app — 24 Aug 2026

Asked why every new pipeline stage needed Claude Desktop restarting. The answer was a design
flaw rather than a fact about MCP.

An MCP server advertises its tool list once, when the client spawns it, so a genuinely new
*tool* does need a restart. But `stage(name)` is not a new tool — it has existed since §52 and
its signature never changes. What changes is the dict it picks a name from, and that dict was
baked into the module at import, so a one-line addition meant a stale process and a restart of
the whole app. Five stages, five restarts, each one interrupting whatever was running.

`tools/stages.toml` now holds them, read fresh on every call. A stage arrives with the patch
that adds it and works immediately.

**The allow-list is still an allow-list**, which is the property worth keeping. The file is in
the repository and lands by patch like any other source, so it is reviewable in a diff — but
reviewable is not safe, and a stage list that could name any module at all would quietly turn
this server into the arbitrary-command tool it exists not to be. So each entry must run a
module under `lifelist_train` with `-m`; anything else is ignored rather than refused, since a
malformed line should cost that line and not the file.

A broken or missing `stages.toml` yields no stages rather than an exception. A server that will
not start is a worse failure than one that will not run anything, and the refusal names the file
so the cause is findable.

## 58. The threshold sweep asked for numbers the app cannot be set to — 30 Aug 2026

`stage("thresholds")` ran for four minutes on your laptop and died:

```
ValueError: threshold 0.3 outside the settable range [0.5, 0.95]
```

The candidate list was written out by hand as `0.30 + 0.02 * i` for 36 steps — 0.30 to 1.00 —
next to a `rollup` that refuses anything outside `[MIN_THRESHOLD, MAX_THRESHOLD]`. Both ends
were illegal. The table would have recommended a threshold the app has no way to apply.

The unit tests passed because every one of them **passed its own candidates in**:
`sweep(..., candidates=(0.5, 0.9))`. That is the fourth test in this project that was green
only because it avoided the real value. The list is now derived from the settable range rather
than written beside it, and two tests run every candidate through the actual `rollup` and
assert the sweep's default is that list — so the two cannot drift apart again.

### The sweep was also a nine-hour job

Fixing the range exposed the real problem. Measured on the shipped taxonomy: `rollup` costs
**34.5 ms per photograph**, and the sweep is 40,595 test photographs by 24 thresholds. That is
9.2 hours — well past the server's 30-minute ceiling, so it would have failed a second time
after another four minutes of waiting.

Two costs, neither of them necessary:

- `rollup` returns a five-candidate list, which means a 3,482-element Python sort *per
  photograph*. Evaluation never looks at it.
- `node_probabilities` walks all 6,705 nodes summing subtrees, one row at a time — and the
  sums do not depend on the threshold, so the sweep was recomputing them 24 times over.

So the rollup is now split at that seam. `node_probability_block` does the subtree sums for a
whole block of rows at once; `descend_block` walks the tree with the block moving together, one
pass per node visited rather than one per photograph. `evaluate_many` computes the softmax and
the node probabilities once per block and scores every threshold against them.

**Measured: 9.2 hours → under a minute.** The single-row `rollup` is untouched — it is the
reference implementation the Kotlin has to match, and the golden fixture still passes.

### Why it is the same answer, not just a faster one

An optimisation that changes the arithmetic is a bug with a benchmark attached. Every node
still sums exactly its own subtree leaves, in ascending `leaf_index` order, in float64; the
block form hands numpy the same values in the same order per row, so the pairwise summation is
identical. Ties still break to the lower `taxon_id`. `test_the_block_path_and_the_row_path_agree_exactly`
runs 200 random rows at five thresholds through both paths and asserts the node ids are equal
and the probabilities **bit-identical** as float32 — no tolerance, because there is nothing to
tolerate. It agrees on the shipped 3,482-leaf taxonomy too.

One bug did surface while writing it: the descent wrote `at` inside the loop and then read it
back, which let a row descend twice in one pass and appear twice in the next. Snapshotting
fixes it, and the equality test is what would have caught it.

### Two things the table itself got wrong

The printed table had an `n` header with nothing under it — `Choice` never carried the sample
size. That is the column that decides whether "mammals cannot reach 95%" is a limit of the
model or a thin slice of the test set, so it is now filled in and a test asserts it.

And `document` recorded only the threshold. Four of the nine groups — Plants, Fungi, Mammals,
Other — cannot reach 95% at any threshold, and mammals top out at 89.7%. A file holding just
the dial setting would have let the app say "95% sure" over a model that is not. Each entry now
carries `accuracy`, `reached` and `n` alongside the threshold, so the screen can say "as good as
it gets: 90%" instead. Nothing on the Kotlin side reads this yet, which is the cheapest moment
to fix the shape.

`EVAL_BLOCK` drops from 4,096 to 2,048, because the node-probability block is 6,705 columns
wide where the softmax is 3,482 — peak stays where it was after the two OOM kills in §48.

---

## 59. The dial is an accuracy now, not a probability — 9 Sep 2026

§58 fitted the table. This reads it back, and it changes what the app asks.

The old sheet was a slider from 0.50 to 0.95 labelled "50% · more species, more mistakes" and
"95% · cautious" — which reads as an accuracy and is not one. It is a summed probability, and
the number a person picks has no fixed relationship to how often the app is right. **The same
0.70 delivers 95.3% on insects and about 76% on mammals.** Anyone reading that slider as a
promise was being misled by us, gently and by accident.

Now the sheet offers the accuracies the model was actually fitted against — 90%, 95%, 98% — and
resolves each one to a threshold *per group at display time*:

| | 95% costs | delivers |
|---|---|---|
| Insects | 0.70 | 95.3% |
| Birds | 0.82 | 95.4% |
| Molluscs | 0.88 | 95.2% |
| Mammals | — | 89.7%, and no threshold does better |

### The group has to be the predicted one

The threshold is an *input* to the rollup, so it cannot depend on the rollup's output. It comes
off the highest-scoring leaf, before any descent — the same condition the fit was measured
under. Choosing it from the true group would report a number measured under circumstances that
never occur at the moment of choosing, and would read as better than it is.

### Three things the screen is now allowed to say, and one it is not

- **Reached.** "For birds, that means committing above 82% — right about 95% of the time,
  measured on 3,387 photographs it had never seen."
- **Out of reach.** "95% is out of reach for mammals: at its best the model is right 90% of the
  time, on 497 photographs. This is that best." Four of the nine groups are in this position.
- **Unmeasured.** Reptiles and Fish had fewer than 100 test photographs, so nothing was fitted
  for them and they fall back to the global 0.70 — and say so, rather than borrowing a
  neighbour's number.
- **Not allowed:** "95%" over a group that manages 89.7%. That is the whole reason `reached` and
  `accuracy` are in the file at all, and it is what a table of bare thresholds would have let
  through.

### Two things found on the way

**The setting was never saved.** `var threshold by remember { mutableFloatStateOf(0.70f) }` — it
lived for one composition's lifetime, so every cold start silently put it back. Someone who
decided they wanted to be careful got the default again the next morning without being told. It
now persists, and it persists the *target* rather than the threshold: the threshold depends on
the group and on the model, both of which change under a phone in a pocket, and the accuracy a
person asked for does not.

**A stored preference outlives the model that answered it.** A phone holding 98% against a table
fitted at 90 and 95 resolves *upward* to the highest available, never down — becoming quietly
less careful than someone asked for is the one direction that must not happen silently.

Records still store the threshold they were saved at, so an old record re-renders exactly as it
did (spec §4.4). Nothing was rewritten.

**Checked:** 125 Kotlin tests including 9 new ones in `CertaintyTest`, the app unit tests, and
the golden rollup fixture still passes — the descent itself is untouched.

---

## 60. Audio, first slice: the algorithm crosses to Kotlin — 9 Sep 2026

§6A says to build BirdNET in slices that can be tested, because the last time a screen was
reasoned about carefully without being run it shipped broken (§53). The label bridge and the
prior are pure functions; only the capture screen is not. So the pure half went first, and it
needed no BirdNET files at all.

`core/.../Audio.kt` is now the Kotlin side of spec §4A, against `shared/golden/golden_audio.json`
— the same arrangement the rollup has had since §5.1, generated by
`training/tools/gen_golden_audio.py` and checked in both CI workflows. **135 Kotlin tests pass,
including all seven audio cases on the first run.**

Audio needs its own fixture rather than more cases in the rollup one, because what can drift is
what §4 does not have: which classes end up in a confusion set, and **whether the prior is applied
before or after that set is built**. The second is the one worth guarding. Applying it first is a
two-line mistake, it turns a prior into a silent mask, and nothing in the rollup fixture would
notice. Two of the seven cases exist only to pin it: `a_vagrant_survives_a_hostile_prior` gives a
willow warbler a range likelihood of 1e-6, and asserts it is still in the confusion set and still
carries its raw 0.55 — built prior-first it would have fallen below the margin and vanished.

### The Python side is float32 now, and that is not cosmetic

`audio.py` carried float64 through the conditional distribution while Kotlin holds `Float`. The
vision path already casts to float32 before the rollup; audio did not. Left alone, every golden
value would have disagreed in the seventh decimal — which is harmless right up until a score sits
on the margin, where it decides *set membership* rather than a rounding.

So the Python path now narrows at exactly the points Kotlin does: the score on entry, the
margin product, each renormalised leaf, and the stored raw scores. The float64 accumulation
inside the sum is kept, because Kotlin's `sumOf` does the same. All 416 Python tests still pass.

### Found while generating the fixture: a lone detection is reported at 100%

Not a bug in the port — the port reproduces it faithfully. It is in the spec.

§4A.3 renormalises across the confusion set. When nothing else scores within the margin, the set
is the detection alone, and `s_c / s_c = 1`. Measured on the fixture taxonomy at the strictest
setting the app offers:

| BirdNET says | app says |
|---|---|
| chiffchaff, 0.99 | *Phylloscopus collybita*, 100% |
| chiffchaff, 0.60 | *Phylloscopus collybita*, 100% |
| chiffchaff, 0.26 | *Phylloscopus collybita*, 100% |

**The detection confidence is discarded entirely.** A sound scraping over the 0.25 detection
threshold is presented exactly as a textbook recording, and no certainty setting can refuse it,
because the conditional is 1.0 by construction. For an app whose whole claim is that it says how
sure it is, that is the wrong number in the most visible place — and BirdNET's raw confidences
being over-trusted in the field is something §3.3 already names as a thing to fix rather than
inherit.

### Fixed the same day: "none of these" is an outcome too

Decided: give the confusion set an implicit extra member. BirdNET's scores are independent
per-class probabilities, so the chance that none of them is what made the sound is the product
of their complements, and that mass is handed to the rollup as **reserved** — belonging to no
taxon in the tree, where nothing can claim it. The leaves sum to `1 - reserved`; the root's
probability is `1 - reserved` rather than 1.

`reserved` is a parameter on `rollup` rather than a slackened tolerance on its "sums to 1"
check. The invariant becomes "leaves plus reserved sums to one", which still catches a malformed
vector; "the leaves sum to whatever" would not.

Two properties fall out, and both are why this was the option to take:

| | before | after |
|---|---|---|
| chiffchaff alone, 0.99 | species, **100%** | species, **99%** |
| chiffchaff alone, 0.26 | species, **100%** | **refused**, 26% |
| chiffchaff 0.90 + willow 0.85 | genus | genus, absent mass 0.015 |

A lone detection is worth exactly its own score — `s / (s + (1 - s)) = s` — so with nothing to
confuse it with the app is precisely as sure as BirdNET was. And confident competitors leave
almost nothing for the absent outcome, so the genus answer that justifies the whole design is
still reachable. **It also puts audio under the certainty dial from §59**, which the alternatives
did not: the same threshold now governs both modalities, from the same rollup.

Spec §4A.3 rewritten, both implementations updated, two fixture cases added to pin it —
`a_lone_detection_carries_its_own_score` and `a_weak_lone_detection_is_refused`.

### Three fixture cases were passing for the wrong reason

Raising the scores exposed it. `the_prior_outvotes_but_does_not_erase` used 0.45 and 0.40; under
the absent outcome that whole window is too weak to answer at all, so the case would have proved
its point by refusing — which is not the point it is named for. Four cases now use strong scores,
so each one demonstrates the thing its name claims rather than colliding with an unrelated
threshold. The boundary itself is still guarded, by `threshold_boundary` in the rollup fixture
where it belongs.

**Checked:** 138 Kotlin tests, 419 Python tests, both golden fixtures in sync. Kotlin reproduced
all nine audio cases on the first run, before and after the change.

---

## 61. BirdNET, measured — and a source that is not Zenodo — 9 Sep 2026

Zenodo, where BirdNET V3.0 publishes, times out through this session's network from both the
cloud container and your machine, and from your browser too. So the models came from
`tphakala/BirdNET-v3.0-Models` on Hugging Face: the same preview3.1 build, CC BY-SA 4.0, with
published SHA256SUMS.

**Stated plainly: that is a third-party mirror.** Its checksums can be verified against
themselves, but not against the official hashes while Zenodo is unreachable. Worth knowing
before this ships, not after.

### Four things that were assumed and are now read off the model

| | BUILD.md said | the model says |
|---|---|---|
| window | 3 s | **5 s** — `[batch, 160000]` float32 at 32 kHz |
| output | "independent per-class sigmoid confidences" | `activation: sigmoid, multi_label: true` ✓ |
| precision to ship | fp16 (smaller) | **fp32** — "ONNX Runtime upconverts FP16 on CPU; slower, and not a RAM saving" |
| geo model | "BirdNET ships a geo/meta model" | not in the V3.0 record — but `BirdNET+_Geomodel_V3.0.2` exists separately |

The window was V2.4's fixed segment, inherited into the plan and never rechecked; spec §4A.1 and
BUILD.md §3.6 are corrected. The sigmoid is the premise §4A is built on, and it is now confirmed
rather than trusted. The precision reaches the same conclusion as §21 did for vision, by the same
argument, which is reassuring in both directions. And §3.4 was about to be written down as wrong:
the geo model does exist, just not where the plan expected.

### Regional models, which change the size question entirely

| | classes | fp32 | min RAM |
|---|---|---|---|
| global | 11,560 | 557 MB | 800 MB |
| western-palearctic | 801 | 149 MB | 400 MB |
| central-europe | 644 | 143 MB | 350 MB |
| nordic | 422 | 135 MB | 300 MB |

And they are **validated numerically identical to the global model on the classes they keep** —
max absolute difference 1.1e-7. So scoping to a region costs coverage, not accuracy. That is the
audio analogue of filtering GBIF to `country=DK`, and it makes the difference between shipping
audio at 149 MB and shipping it at 557 MB alongside a 350 MB vision model.

**Taking western-palearctic**: 14 MB more than nordic, and it will not drop a central-European
species that turns up in Jutland. The choice is a build-time parameter, not a fork.

### The measurement that matters, and the problem it exposes

Of the 801 western-palearctic classes, **267 correspond to a leaf the app can already store.**
The other 534 are species BirdNET can hear and the shipped taxonomy has no room for — great reed
warbler, Blyth's reed warbler, house cricket — because that taxonomy is the *vision head's output
space*, and a bird that never reached 20 photographs has no class in it.

So audio cannot simply reuse `taxonomy.json`. A leaf there carries a `leaf_index` into the vision
head, contiguous by spec §1.1, and an audio-only leaf would break that invariant rather than bend
it. The clean shape is a **second taxonomy for audio**, built by the same GBIF machinery from
BirdNET's label list, with its own leaf indices — the rollup is already written against "a
taxonomy", not against the vision one. Records store a GBIF taxon id, which both trees share, so
the life list stays one list.

That is a slice of work, not a paragraph, and it is where audio goes next.

---

## 62. The audio taxonomy: 801 classes, 801 crossed, 480 species the app could not log before — 9 Sep 2026

`lifelist-birdnet` crosses BirdNET's western-palearctic label file into GBIF and writes two
artefacts plus a report. It follows the rule §28, §37 and §42 all paid for: **every committed
artefact has a committed builder behind it.**

- `shared/model/audio_taxonomy.json` — 1,362 nodes, **801 leaves**. *(Was 1,293 and 746 when first written; see §64 for why those numbers were wrong.)*
- `shared/model/birdnet_classes.json` — output-vector position → GBIF key. Index order is the
  contract, which is why BUILD.md §3.1 makes a BirdNET version bump a deliberate re-run.

### Only exact matches, and the reason is a goshawk

`801/801 classes resolved.` That number is only worth anything because of what is refused.

GBIF's match endpoint answers `HIGHERRANK` when it knows a genus but not the species under that
name. `Astur gentilis` — BirdNET's placement for the goshawk — comes back as the **genus**
*Astur*, `DOUBTFUL`, at confidence 92. Accepting it would file every goshawk detection under a
genus stub, and from the outside that is indistinguishable from a bridge that works. `FUZZY` is
GBIF guessing at a spelling, and this project does not accept guesses about which organism
something is.

So both are refused and reported separately, because they need different fixes. The first run
refused 11 classes:

| | |
|---|---|
| known only above species | 8 — `Astur`, `Tachyspiza`, `Anarhynchus`, `Botaurus`, `Thinornis`: recent generic moves GBIF has not adopted |
| fuzzy | 2 — including `Phylloscopus sibilatrix`, where **GBIF itself** holds the wood warbler as `sibillatrix`, with two l's |
| no match | 1 — `Chloris chloris`, the greenfinch, which GBIF files under `Carduelis chloris` |

Every one is a real taxonomic disagreement, and every one is about a bird you can see from a
Danish garden.

### Aliases, so a decision stays decided

`shared/birdnet_aliases.json` records eleven human decisions, each with a note saying which kind
it is — a **nomenclatural** rename that loses nothing, or a **lump** that does. Only one is a
lump: BirdNET splits the European red-rumped swallow `Cecropis rufula` from `Cecropis daurica`
and GBIF does not, so a detection will read as *daurica*. That is written down rather than
buried, because it is the sort of thing that is invisible once it works.

With the aliases: **801/801, 100%**, in twenty seconds.

### A retry, because a dropped connection is not a taxonomic fact

The aliased run first came back 798/801, and the three failures were the goshawk, the Levant
sparrowhawk and the bank myna — names that had just been *proved* to resolve. They were
connection resets. Recorded straight into an artefact, "GBIF has never heard of the goshawk" and
"the connection dropped" are indistinguishable, and a report that is mostly noise stops being
read. Four attempts with backoff, and a test that fails twice before succeeding.

### What audio actually buys

| | |
|---|---|
| audio leaves | 801 |
| already in the vision taxonomy | 272 |
| **species the app could not log at all before** | **529** |

Of the 529: 481 birds, **22 Orthoptera**, 20 mammals, 6 amphibians. Bush-crickets, field
crickets, *Bombina variegata*, *Psophus stridulus* — which is §3.2's argument arriving as a
measurement rather than a claim. Those are precisely the groups the vision model is worst at and
where sound is diagnostic, and 48 of them are not birds at all.

**Checked:** 433 Python tests, ruff clean, both golden fixtures in sync. *(The leaf counts
here were corrected by §64 — 55 classes were pointing at taxa the tree did not contain.)*

---

## 63. The model runs, on a real recording — 9 Sep 2026

The pinned asset, fetched, verified, inspected, and pointed at a bird.

### What was checked, in order

**The bytes.** `b77eda58…e48c`, matching both the mirror's `SHA256SUMS` and its `models.json`.
`shared/birdnet/models.lock.json` pins that digest **in the repository**, not by reading the
manifest served beside the file — a mirror that swapped the model would swap its manifest in the
same breath. `lifelist-birdnet-model` fetches to a `.part`, verifies, and only then moves into
place, because an interrupted download that lands on the final name looks to every later step
exactly like a good one.

**The graph.** opset 18, produced by PyTorch 2.9. Input `input: [batch, 160000]` float32; outputs
`predictions: [batch, 801]` and `embeddings: [batch, 1280]`. 1,166 nodes, of which 177 are Conv
and 133 Sigmoid, and **no STFT op** — the spectrogram is a Conv1d inside the graph. So the client
does no signal processing at all, which is the same division of labour §22 forced on the vision
side after a bilinear resize cost 8% of predictions.

**It runs.** 104 ms per five-second window on two weak cloud cores. Silence and white noise
produce nothing above 0.25 and everything stays inside [0, 1] without summing to 1 — sigmoid,
multi-label, confirmed by running it rather than by reading about it.

**It hears a bird.** BirdNET's own example soundscape gave one detection, Red Crossbill at 0.29,
with everything else at 0.01 — which is what a North American recording *should* look like
through a western-palearctic model, and is weak evidence of anything else. So: a CC-licensed
European robin from Wikimedia Commons, 67 seconds, resampled 48 kHz → 32 kHz.

```
0.936  European Robin        (Erithacus rubecula)
0.749  Carrion Crow          (Corvus corone)
0.487  Rose-ringed Parakeet  (Psittacula krameri)
```

Around 0.9 in every one of the fourteen windows. The crow and the parakeet are in the recording
too — multi-label doing exactly what §4A.1 says it does.

### Then the same audio through the whole app path

Class map → GBIF ids → audio taxonomy → §4A. Two windows, at the 70% target:

| window | BirdNET | the app says |
|---|---|---|
| 0–5 s | robin 0.93 | **European Robin**, species, 93% |
| 60–65 s | robin 0.62 | **cannot identify**, 38% held by "none of these" |

The second row is the decision from §60 arriving unprompted on real audio. Under the old §4A.3
that window said "European Robin, 100%".

### The client, and what is testable in it

`WindowBuffer` and `pcm16ToFloat` are in `core`, with tests, because they are where a session's
timestamps go quietly wrong by one hop and where a half-filled microphone buffer becomes a
stutter the model tries to identify. Nine tests, including the one that matters: the same audio
must window identically whether it arrives in one lump or in the ragged chunks a real device
hands over.

`Recorder` is deliberately thin — `AudioRecord`, a loop, and nothing else — because none of it
can run anywhere but a phone. That is §53's lesson applied rather than restated: the way to be
wrong less often about unrunnable code is to have less of it, not to reason harder about what
there is. It asks for `UNPROCESSED` where the device offers it, since the default `MIC` source
runs noise suppression tuned to keep a human voice and discard everything else — the exact wrong
instinct for a bush-cricket.

**Each detection is resolved at its own group's threshold.** A soundscape is precisely where a
bird and a frog turn up in one window, and answering both at one number would undo the argument
§59 exists to make. The record stores the threshold it was decided at, as a photographed record
does.

### Rendered, and two things were wrong

Paparazzi draws the listening screen on the JVM in a second (§33), which is the only look at it
available short of a phone. Two bugs, both invisible in code and obvious in a picture:

- **The screen had no ground of its own.** It borrowed the Scaffold's, so rendered on its own it
  came out on layoutlib's grey. The palette is ink on paper and there is no dark paper; a screen
  one container away from white-on-grey is a screen waiting for a refactor to break it.
- **The cards were invisible.** `colorScheme.surface` *is* the paper in this theme, so a card
  painted with it disappears into the page. Every other card in the app uses
  `surfaceContainerLowest` and 1 dp of elevation; this one does now too.

The render also confirms the line worth having on that screen: a *Phylloscopus* row reading
**"BirdNET 48% · against Willow Warbler, Wood Warbler"** beside an 81% ring. Two different
numbers, both shown, and the gap between them is the point.

### Not verified, and it cannot be from here

Nothing in this section ran on Android. The microphone, the permission flow, the 149 MB model
mapping into a phone's memory, and whether a Pixel hears a blackbird in a garden are all
untested and will stay that way until the APK is on the device. The parts that *could* be tested
off-device have been; the rest is honestly unknown.

**Checked:** 147 Kotlin tests, 440 Python tests, ruff clean, both golden fixtures in sync, the
app compiles.

---

## 64. The class map pointed at 55 taxa the tree did not contain — 9 Sep 2026

A test that loads the shipped artefacts through the *Kotlin* readers found it, before a phone
did. That is the whole reason it was written: Python built those files and Python's `Taxonomy`
validated them, but Python's validation is not the one that runs on a device.

Two bugs, both in `taxon_from_match`, both invisible in the summary line. `801/801 classes
resolved (100.0%)` was true and the artefacts were still wrong.

### A synonym was stored with its retired name and its retired status

GBIF's match for `Carduelis chloris` — the greenfinch, reached through an alias — returns
`status: SYNONYM` with `acceptedUsageKey: 5845582`. The key was followed correctly. The
**status** was not: `SYNONYM` was carried through into the `GbifTaxon`, and
`build_taxonomy_nodes` keeps only accepted taxa, so the greenfinch was filtered out of the tree
while its class stayed in the map pointing at it. The first greenfinch to sing would have thrown.

The name was wrong in the same way. `canonicalName` is the matched — retired — name, while the
lineage fields already describe the *accepted* taxon: the same payload carries
`species: "Chloris chloris"`. So the accepted name was there all along, next to the one being
stored.

### A subspecies made its own parent species an internal node

`Motacilla alba yarrellii` is a leaf; `Motacilla alba` is its parent. Another class names the
parent — and a parent is not a leaf, so `identify` would raise *"taxon 2490947 is not a leaf and
cannot carry a detection score"* the first time a white wagtail called.

Subspecies are now folded into their species, which the match payload supports for free. Nothing
else in the app records a subspecies anyway: §1.1a's genus leaves are the one deliberate
exception to species-level records, and it was made on purpose.

### The corrected numbers

| | before | after |
|---|---|---|
| leaves in the audio taxonomy | 746 | **801** |
| classes naming a leaf | 746 | **801** |
| shared with the vision taxonomy | 266 | 272 |
| species the app could not log before | 480 | **529** |

§62's table is corrected above. Every class now names a distinct species-rank leaf, and a test
asserts exactly that over the shipped files rather than over a fixture.

### The test that would not have caught it

`test_the_resolved_classes_build_a_valid_taxonomy` passed throughout. It builds a tree from two
chiffchaffs and checks the tree is valid — which it was. The property that mattered was never
about the tree in isolation: it is that **the class map and the tree agree**, and nothing
compared them until something loaded both.

**Checked:** 151 Kotlin tests, 442 Python tests. The new asset test loads
`audio_taxonomy.json` and `birdnet_classes.json` from disk, asserts every one of the 801 classes
names a leaf, and checks the two trees agree about the 272 taxa they share.

---

## 65. It works in a garden, and the thresholds were the wrong ones — 10 Sep 2026

v0.10.0 on the phone: it listens, it identifies, it saves. The first real report was that a
Eurasian Magpie at BirdNET 0.77 came back **"not sure enough"**, and a magpie is not a subtle
bird.

That is not a tuning quibble. **It was a category error, and it was mine.** §63 wired audio
through the per-group certainty table from §59, and described it as making one dial govern both
modalities. Those thresholds were fitted on 40,595 **photographs**, against the image head's
calibration. Birds need 0.82 there because the *vision* model is over-confident about birds —
a fact about pixels, with nothing whatsoever to say about BirdNET. Reusing it looked like
consistency and was nonsense; it just happened to be nonsense that compiled and read well.

The magpie made it visible because §60's absent outcome means a lone detection's confidence
**is** BirdNET's own score. So a 0.82 bird threshold silently became "BirdNET must say 0.82",
which is a very high bar for a sigmoid that is not calibrated that way.

### What it uses now, and what that is worth

`Audio.UNFITTED_THRESHOLDS`, and the name is the point:

| dial | needs | magpie 0.77 | blue tit 0.52 |
|---|---|---|---|
| 90% | 0.50 | named | named |
| 95% | 0.70 | named | refused |
| 98% | 0.85 | refused | refused |

**These are not fitted.** They are BirdNET's own conventions, honest defaults with a
placeholder's status, and the constant says so where somebody will read it. Fitting them needs
labelled Danish recordings — the same gap that has kept the confusion-set margin open since
BUILD.md §3.3 was written. Until that exists the app should not claim an audio answer is right
95% of the time, because nobody has checked.

The lesson generalises past audio: **a number is only transferable with the thing it was
measured on.** §59 went to some trouble to record `accuracy`, `reached` and `n` beside every
threshold precisely so a promise could not outrun its evidence — and then the threshold was
carried into a modality none of that evidence covered.

### The five seconds are kept now

A record that says "Eurasian Magpie, heard at 175s" and cannot play the 175 seconds asks to be
taken on trust, which is not what the rest of this app does. Each window that produces a
detection is written beside the record as a WAV — 320 KB, less than one of the photographs.

`wavBytes` is in `core` with tests, because it is a 44-byte header written by hand and the one
thing that can go wrong in it is silent: scaling a sample of exactly 1.0 by 32768 wraps to
−32768 in two's complement, putting a click in the loudest part of the recording — the part
worth listening to. It clamps, and a test plays the boundary.

**Playable whether or not the app was willing to name it.** A refusal is exactly the case where
you most want to hear what it heard and decide for yourself.

### And where

Audio records now resolve a location the way photographed ones do — saved immediately, the fix
filled in afterwards on a background thread. `DEVICE`, not `PHOTO`: the phone knows where it is,
and for a sound heard a moment ago that is the same place. A photograph is the case where those
two can differ by three days and a sofa.

---

## 66. A photograph for the birds only the microphone can reach — 10 Sep 2026

The result screen shows a reference photograph beside what the model said, so you can look at
both and disagree. A bird identified by ear showed a blank there, because the index is keyed by
**iNaturalist** taxon id and `taxon_bridge.json` only crosses the taxa the *camera* was trained
on — 272 of the audio tree's leaves. The other 523 had never been looked up by anything.

`lifelist-audio-bridge` resolves them by scientific name, which is the only handle there is:
the two id spaces are unrelated and GBIF carries no iNaturalist keys. **A name that resolves to
more than one taxon is refused**, per the rule that has held since the first synonym table. Here
a wrong answer only means a wrong photograph — and a wrong photograph beside a confident
identification is exactly what makes somebody trust the wrong bird.

### The three checklists disagree in different places

First pass: **475 of 525**. All fifty failures had one thing in common — iNaturalist follows the
*modern* checklist, and GBIF does not:

| the audio tree says (GBIF) | iNaturalist wants | |
|---|---|---|
| `Sylvia nisoria` | `Curruca nisoria` | and eleven more *Sylvia* |
| `Accipiter gentilis` | `Astur gentilis` | |
| `Charadrius dubius` | `Thinornis dubius` | little ringed plover |
| `Phylloscopus sibillatrix` | `Phylloscopus sibilatrix` | GBIF's own second l |

Which are, almost exactly, the names §62 aliased *away* — BirdNET is modern too. So the second
pass tries BirdNET's name where GBIF's failed, one extra request for a name that already
missed. **All 50 resolved**, and the two crossings together now cover every leaf.

**Result: 790 of 795 audio leaves have a reference photograph**, up from 272. The reference
index reads both trees, and the same photograph serves a bird whether it was seen or heard.

---

## 67. The wheatear that was two birds — 10 Sep 2026

The rebuild added 519 photographs and quietly took one away: *Oenanthe oenanthe*, the northern
wheatear, which had one before. One taxon out of four thousand, in a log line that said only a
larger number than last time.

**Two bugs met in the middle**, and each was invisible on its own.

### GBIF's rank field lied, so the audio tree had two wheatears

BirdNET has a class for `Oenanthe seebohmi`, the Atlas wheatear. GBIF answers:

```
rank: SPECIES, status: SYNONYM, acceptedUsageKey: 5845303, speciesKey: 5231240
```

Rank SPECIES — but 5845303 is the **subspecies** *Oenanthe oenanthe seebohmi*. §62's code
followed `acceptedUsageKey` and took the name from the `species` field, producing a leaf keyed
**5845303 and named "Oenanthe oenanthe"**. The vision tree already had that bird as **5231240**.

So a wheatear photographed and a wheatear heard were **two entries in one life list**, under one
name. Sharing GBIF ids is the whole reason two taxonomies can be one list, and this broke it
silently.

`speciesKey` is now what decides, rather than the reported rank — it is the one field that names
the species whatever the matched name turns out to be. 801 classes still resolve; the tree is
795 leaves rather than 801, because six BirdNET splits GBIF does not recognise fold into their
species, which is what §62 said should happen and did not.

### And a stale crossing quietly outvoted a good one

The first bridge had already written `iNaturalist 12822 → 5845303`. After the fix that taxon no
longer existed, but a `--merge` rerun kept the line, and `pairs_from_bridge` merged the two
bridges with **last-wins**. So the dead crossing overwrote the live one and the wheatear's
photograph was filed under a leaf that was not there.

Two guards, because either alone would have left the other:

- **First bridge wins**, and a disagreement is *reported* rather than absorbed. A silent
  overwrite is how one taxon in four thousand loses its photograph without a line in the log.
- **A merge drops crossings whose taxon is no longer a leaf.** A crossing kept past its taxon is
  worse than a missing one: it points somewhere that does not exist, and the taxon that should
  have had it loses it.

Rebuilt: **3,980 entries, 518 added, none lost.**

### What now checks it

A Kotlin test over the shipped files asserts **no species appears in both trees under two ids**.
That is the property that makes two taxonomies one life list, it is not implied by either tree
being valid, and nothing was checking it — the same shape of gap as §64, where the class map and
the tree were each fine and disagreed with each other.

---

## 68. Opening a family, and the phantom species in the denominator — 10 Sep 2026

"1 of 11 Katydids" is a score. The eleven names are a to-do list, which is what a life list is
actually for — and the ten you have not found are the half worth reading. Tapping a family row
now shows them: a tick against the one you have, a hollow circle against the rest, the common
name over the binomial.

A found species is tappable and opens its record. A missing one is not — there is nothing to
open, and a row that looks tappable and does nothing is worse than one that plainly is not.
The roster is built only for the row that is open; all of them at once is 691 subtree walks for
a screen showing twenty.

### The two denominators stop being a footnote here

§55 kept them apart in words — "Tettigoniidae **in Denmark**" against "Forficulidae **this app
can recognise**" — because they are different kinds of claim. Opening a row is where the
difference becomes concrete: a Red List total is a *count* with no species list behind it, so a
family counted against Denmark can only name what the model was trained on. The list ends with
**"and 8 more Tettigoniidae in Denmark this app cannot name yet"**, because listing three and
calling it eleven would be the more comfortable lie.

### And the number was wrong, in 19 families

Writing the roster produced a test that would not pass: the denominator said three Carabidae and
only two names came back. The third was `Carabus sp.` — a **synthetic leaf**, a class the head
can be trained on (spec §1.1a), not a beetle in a hedge.

`seenIn` had always excluded those from the numerator, deliberately and with a comment saying
why. `knownToApp` counted them in the denominator. So "1 of 3 European Earwigs" was a fraction
with two different kinds of thing in it, and **one third of that family was permanently
unfindable** — the fraction could never close. 19 of 691 families are affected, and they are the
small ones, where a phantom is a third of the total rather than a rounding.

This is the exact principle §55 wrote down for the Red List denominator — the numerator and the
denominator must be the same kind of thing — broken in the other direction two lines away.

**The test documented it rather than catching it.** The old assertion read:

```kotlin
assertEquals(3, progress.total, "three Carabidae leaves, including Carabus sp.")
```

Somebody wrote that message on purpose. It names the bug and calls it the intention, and it
passed for three weeks. A test can only catch what somebody thought to doubt, and what made this
visible was not a better test but a **second thing computed from the same data** — a roster whose
length had to equal a number nothing had ever compared it to. That is now the test:
`the denominator and the roster behind it are the same length`.

**Checked:** 166 Kotlin tests, and the roster rendered rather than reasoned about.

---

## 69. The bird next to the bird — 10 Sep 2026

With a xeno-canto key, **731 of 795 species have a reference recording** — against roughly 45%
from Wikimedia Commons, which was the alternative. 716 of them are quality A, xeno-canto's own
grade for "loud and clear".

The result screen has always put a reference photograph beside its answer so you can look at
both and disagree (§37). Sound now does the same: **"What you heard"** and **"The real thing"**,
side by side, your five seconds against ten of a clean recording. The comparison is offered on a
refusal too, which is the case where the doubt is the entire point.

### What is chosen, and what is refused

Quality first — C and below is xeno-canto saying the bird is in there somewhere behind a
motorway — then a song rather than an alarm call, then the shorter recording, because the clip is
cut from the start and a forty-minute dawn chorus is mostly not the bird you are looking for.
Ties break on the xeno-canto id so a rebuild picks the same recording instead of reshuffling the
index.

**Licence is a filter, not a preference.** No-derivatives is refused outright: a ten-second clip
is a derivative, and cutting one is precisely what that licence forbids. A recording with nobody
to credit is refused too — every licence in the set but CC0 requires attribution and we cannot
give one we do not have.

### The number worth reading twice: 702 of 731 are NonCommercial

That is not a new decision, and it is worth saying why rather than letting it pass. The
reference *photographs* have shipped under `cc-by-nc` and `cc-by-nc-sa` since the first index —
`reference.py`'s allow-list has always included them. So an audio policy stricter than the
picture policy would have been a distinction without a difference.

But it does retire an argument. BUILD.md §3.1 preferred BirdNET V3.0 over V2.4 partly because
V2.4 is NonCommercial and V3.0 is not, "which removes a decision you would otherwise have to
revisit if this ever became something you shared". **That decision was already made, in the
other direction, by the photographs** — and it is now made 702 more times. If this ever becomes
something shared commercially, the reference media is what has to be rebuilt, not the model.

### The key

It arrives in the environment, is used, and appears in no file, no log line and no artefact.
`urllib3` logs the full request URL at DEBUG and the key is a query parameter, so `-v` printed
the credential on all 795 lines until that logger was quietened — which is exactly the log
somebody pastes into a bug report without reading it.

**And CI needs no key at all.** Building the index takes one; a xeno-canto *download* URL is
public, so a tagged build fetches the audio with no secret — one fewer way for a release to
break, and one fewer secret to leak.

### The clips

Ten seconds, mono Opus at 24 kbit, **31.9 KB measured** on a real recording — so roughly 22 MB
for seven hundred, the same order as the photographs already bundled, for something the app
could not do at all.

The leading silence is trimmed and only the leading silence: xeno-canto recordings often open
with a few seconds of wind, and a ten-second clip that is eight seconds of nothing is one nobody
plays twice — but trimming *every* silence would close the gaps between the phrases of a song,
which is most of what makes it recognisable as that song.

---

## 70. Wikipedia, on the machine with the better network — 10 Sep 2026

The run that died here at batch 245 of 374 (§66's proxy restart) took **336 seconds on your
laptop**, because the stage checkpoints its cache every batch and your machine already had 6,280
titles from earlier runs. 788 left to fetch, not 7,463.

**7,111 of 7,493 nodes have an article, 95%** — up from 6,302 of 6,705. Every species only the
microphone can reach now has its paragraph too.

Worth keeping as a rule rather than an anecdote: a long job against a public API belongs on the
machine with the stable connection, and the reason it could simply be moved there is that
somebody made it resumable before it needed to be.

---

## 71. Names for the nameless, and a page behind every one — 10 Sep 2026

Two things from opening a family: rows reading `Apterygida albipennis` where every other row has
a name somebody would say, and no way to find out what one is.

### 142 names found, and 229 that do not exist

371 of the 3,482 species the camera knows had no English name. GBIF gave what it had when the
taxonomy was built (§28); **iNaturalist knows 142 more**, because its names come from the people
using it rather than from a nomenclatural authority — *Nicrophorus vespilloides* is the "Lesser
Vespillo Burying Beetle" to somebody, and nowhere in GBIF.

The other **229 have no English name anywhere**, and no amount of fetching will invent one. That
is the honest ceiling: weevils and small flies mostly, things with a binomial and nothing else.
"All should have common names" is a reasonable thing to want and a third of it is unavailable.

So the display changes instead. A binomial standing in for a name is now set in **italics**,
like the scientific name it is, rather than upright like a name that failed to load. The row
says "this is what it is called" rather than "something is missing here".

Two rules the stage keeps:

- **Only empty fields are touched.** A name GBIF already chose is not up for revision by a
  second source. This fills gaps; it does not arbitrate between authorities.
- **Leaf ordering must not move.** The shipped head is 3,482 logits whose meaning is positional,
  so a reordered taxonomy would silently relabel every prediction. The stage refuses to write if
  the order changed — the same guard `--taxonomy-only` has carried since §42.

iNaturalist's names arrive in whatever casing their contributors typed — "speckled longhorn
beetle" beside "Two-banded Longhorn Beetle" — so they go through the same `tidy_vernacular` as
GBIF's. Two capitalisation styles in one list reads as a bug in us.

### Every species opens, not only the ones you have

The roster creates a question — *what is the one I have not found?* — and the app already held
the answer. `TaxonSheet` has existed since §38: reference photograph, credit, the Wikipedia
paragraph. Now every row opens it, found or not, and it plays the **reference recording** too
(§69), so a species page about a bird lets you hear the bird.

That is the whole point of the roster having names rather than numbers: the ten you have not
found stop being a gap in a fraction and become ten things you could go and look for, each with
a picture, a paragraph and a sound.

---

## 72. A rarity signal, measured before it was chosen — 10 Sep 2026

The proposal was iNaturalist observation counts as a proxy for rarity. I measured both
candidates first, and the source changes:

| species | GBIF Denmark | iNaturalist Denmark |
|---|---|---|
| Blackbird | 685,953 | 10,582 |
| **Fire-bellied toad** | **3,434** | **0** |
| Stag beetle | 73 | 93 |
| Speckled bush-cricket | 2,079 | 952 |

**The toad settles it.** *Bombina bombina* is genuinely scarce, legally protected, and
intensively monitored — and iNaturalist has **zero** Danish records of it, because those
thousands come from amphibian surveys rather than from people with phones. iNaturalist would
file one of Denmark's most notable finds as "never seen". Its Danish coverage is thin in
general: 10,582 blackbirds where GBIF has 685,953.

So: **GBIF occurrence facets for Denmark**. Broader, country-scoped, and stage 1 already asks
that endpoint this exact question and throws the answer away after using it as a filter.

### Two things that stop it being a lie

**It measures recording effort, not abundance.** 686,000 blackbirds against 65,000 small
tortoiseshells does not mean ten times as many blackbirds; it means birds get recorded more. A
raw count compared across the tree is meaningless.

So the shipped figure is a **position within the species' own family** — the same argument that
put the progress figure at family level (§55). "Among the least recorded of the Tettigoniidae
this app knows" compares things recorded by the same people in the same way. Ties share the
better rank: three species on twelve records each are indistinguishable on the evidence, and
numbering them 4th, 5th and 6th would invent a difference.

**And it is never called rarity.** "Rare" is a claim about the animal; this is a fact about the
records. A test asserts the word never appears in any phrase the app can produce, and that
"record" always does. The Red List badge stays the authoritative signal where it exists — this
is the complement for the species nobody assessed.

### What the run found

52,397 Danish species keys in about eighty seconds. Of our 3,981:

| | |
|---|---|
| have Danish records | 3,754 |
| **never recorded in Denmark** | **227** |
| under 100 records | 509 |
| over 100,000 records | 142 |
| median | 900 records |

A zero is written down rather than left out, because "never recorded here" is among the more
interesting things the file can say — most of the 227 are birds BirdNET can hear and Denmark
has never had — and an absent key would read as missing data.

Two species have no family above them and are left unranked rather than guessed at. A family of
one gets the number and no position, because "fewest of its family" is silly when its family is
itself — hornwrack is exactly that case. And the line is only coloured when it is worth
noticing: an adjective on every species is noise that teaches the reader to skip the place where
the interesting ones appear.

173 KB.

---

## 73. Photographs where the names are — 10 Sep 2026

A list of eleven binomials is a list of eleven binomials. With photographs it is eleven animals,
and telling two bush-crickets apart begins with having seen them. So the roster rows carry a
44 dp thumbnail, and the listening card a 56 dp one — sound identification is precisely the case
where you have *not* seen the thing, which makes a picture the first way to judge whether the
answer is plausible at all.

Decoded small rather than scaled afterwards: a family of eleven at 500 px is about 11 MB of heap
to draw 200 KB of pixels anybody can see. `inSampleSize` decodes at a power-of-two fraction, so
what reaches memory is already the size of the hole it goes in — and the thumbnails cache apart
from the full photographs, because the same taxon can want both and one cache at the other's
size would make whichever came second look wrong.

A species with no photograph gets an empty rounded square rather than nothing, so its name stays
in the same column as the rest.

**Rendered before shipped, and the first render was wrong** — the stand-in bitmaps in the
snapshot test were built from `photo(40, 150)`, and 40 and 150 as ARGB integers are transparent
black. The photographs were being drawn perfectly and were invisible, which is a thing no amount
of reading the code would have shown.

---

## 74. A picture of the sound — 11 Sep 2026

Asked for directly, with a reference screenshot: a live spectrogram at the top of the listening
screen. It closes a real hole. Until now the screen offered a pulsing dot and a counter, so a
session that has heard nothing for forty seconds looked exactly like a session whose microphone
never opened — and the one bug this app cannot afford is a silent failure in the part that
records.

**This is not the model's spectrogram and must never become it.** BirdNET V3.0 does its own
inside the ONNX graph (§61: `has_stft_op: false`, the STFT rewritten as a Conv1d). Reimplementing
that on the client is exactly the mistake §22 measured — a bilinear resize instead of an
antialiased bicubic one moved 8% of image predictions. So `Spectrogram` is tuned for a person's
eyes and has no path into `Listener`: mel-spaced rows from 100 Hz to 15 kHz, 2048-point FFT every
50 ms, viridis.

**Two moving parts, not one.** The first version had a fixed floor 55 dB below an adaptive
ceiling, and rendering it showed why that cannot work: between song phrases the ceiling slid down
onto the room tone and the display filled with bright speckle, brightest exactly when there was
nothing to hear. Slowing the decay fixed the speckle and cost ten seconds of recovery after a
passing lorry. The fix was to let the **floor** move too — it follows the *median* row of each
column, which is the room, since a bird occupies a few rows out of sixty-four and cannot shift a
median. Black is then "the room + 6 dB" whatever the room is, and the ceiling is free to decay
fast. Three room-tone levels 60 dB apart now render as the same empty screen (test).

**The median, not a per-row minimum.** The textbook clean-up is per-row spectral subtraction, and
it would have been wrong here in a way that is specific to this app: a bush-cricket stridulates
continuously for minutes, so anything that subtracts "whatever has been in this row for a while"
erases one of the groups the audio model was chosen for (§60, insects and amphibians being the
vision model's blind spot). There is a test named for it — *a steady singer does not fade out* —
that runs twenty unbroken seconds of 12 kHz and asserts the last column is as bright as the
tenth.

**The fixture was wrong before the code was.** The synthetic birdsong in the Paparazzi snapshot
was written as `sin(2 · π · f(t) · t)`, which is the obvious way to write a falling note and is
not one: the instantaneous frequency of that expression is `f + t·df/dt`, several kilohertz below
zero within a breath, so what rendered was the aliasing. It looked convincing. It was caught by
reading the picture against its own axis — the 8.1 kHz seep drew where the mel scale says 8 kHz
is, and the "cascade" did not. Fixed with a phase accumulator, and the note about it is in the
test so the next person does not rediscover it.

**Measured, not assumed.** One 2048-point FFT per 50 ms of audio, on the microphone thread —
about a thousandth of what the model spends on the same audio a moment later. The display is
200 columns × 64 rows of pre-coloured pixels, shifted left one column at a time: 255,000 int
moves a second, against a 149 MB model running inference beside it.

**Still unknowable from here:** whether a Pixel's microphone, with `UNPROCESSED` off on devices
that lack it, has a noise floor low enough that a distant bird clears "room + 6 dB". That is the
one number in here that a garden will settle and a cloud container cannot.

---

## 75. Three things a field test found — 11 Sep 2026

Everything below came from twenty minutes in a garden with v0.11.3, and none of it could have
been found anywhere else.

**The scroll was lumpy, because the microphone is.** Android hands over a bufferful when it has
one — about four times a second at the sizes it picks — so five columns of spectrogram arrived
together and the picture lurched five columns wide, four times a second. Fixed the way a
streaming player fixes it: the columns queue and a clock hands them out at the rate they were
recorded, plus a fractional offset so a column *slides* on rather than appearing. `ColumnPacer`
is pure and tested against a simulated 60 Hz frame clock against a simulated bursty producer:
the worst gap between reveals is four frames, and the queue never passes a dozen.

The first pair of correction bands were 0.6x and 1.4x, and against a supply that is already the
right rate on average they made the queue swing through the stretch band on every burst — an
83 ms gap in a 50 ms scroll, correcting an error that was not there. A jitter buffer should
barely move. 0.8x and 1.2x.

**The counter jumped by three and then two**, because it was set from a window boundary, and
windows land every 2.5 s. It now ticks from the sample count, four times a second.

**The dial said "—" for anything the app would not commit to**, which told a magpie at 0.77 and
a raven at 0.12 apart not at all. The number is now always shown, coloured by how it stands
against the bar it had to clear: sage at or above, ochre within 15 points, clay below. The claim
is unchanged — the card still says NOT SURE ENOUGH — but the number is the one thing a person
standing in a field can act on, and hiding it behind the app's own decision was the app being
careful with the wrong thing.

The band is measured **from the threshold, not from an absolute score**, because the dial moves
the threshold (§59). A fixed "amber above 0.6" would mean something different at every setting.

**One subtlety in the number itself.** For a refusal the node being shown is the detection, not
the root the rollup retreated to, so `result.probability` is the wrong number there — it is one
minus the absent mass and says nothing about this bird. It comes from the candidate list
instead. For a lone detection the two coincide by construction (spec §4A.3), which is why the
ring reads as BirdNET's own score whenever there was nothing to confuse it with.

---

## 76. The app identified its own playback — 11 Sep 2026

Pressing "what it heard" during a live session plays the clip through the phone's speaker, into
the phone's open microphone. The app heard itself, identified itself, and the confidence climbed
with every replay. **A feedback loop looks exactly like growing certainty**, which makes this
worse than a cosmetic bug: it is the app manufacturing evidence for its own answer.

Not fixed by pausing the recorder. Timestamps come from a continuous count of samples, so a
pause would shift every later detection, and the picture of the sound is worth keeping while a
clip plays anyway. What is dropped is the *identification* of any window overlapping the
playback — `windowOverlaps` in `core`, four tests, including the case where a clip is still
sounding and has no end yet. The strip says so while it lasts rather than going quietly deaf.

**And a question underneath it.** He asked whether playing a reference recording instead would
be "too bloated". It is already there and has been since §69 — 731 ten-second Opus clips, 22 MB,
a "The real thing" button on every card. He has never seen it, which means it is not reaching
the phone.

The cause is not provable from here: xeno-canto is unreachable from this container *and* from
the sandbox on his machine, so the download cannot be tested from either end. But the shape of
the failure is visible in the code without testing anything. `lifelist-reference-audio` catches
every exception per recording — correctly, one dead URL must not fail a release — and then
returns 0 regardless. With every download failing it writes an empty `credits.json`, the app
finds no clip for any species, and the button never appears. Indistinguishable, on screen, from
a bird that happens to have no recording.

Two changes, since the diagnosis cannot be run:

1. `--min-yield`, default 0.5. Fewer clips than that and the build fails with a line saying the
   archive is refusing us rather than missing a few recordings. The next tagged build answers
   the question either way.
2. The app says it: with no reference recordings bundled, the listening screen states that,
   instead of silently dropping a button. **An absence the app can see should be an absence the
   app says** — the same rule §36 and §71 are about.

---

## 77. A diagnostic that took the release with it — 11 Sep 2026

v0.11.4 produced no APK. The release workflow failed at 4m 12s against the 9 minutes its
predecessors took, and `core`, `android` and `training` all went green on the same commit — so
the code was fine and the failure was in a step only the release job runs.

Only one of those steps changed in that commit: the reference-recordings fetch, where §76 had
just added `--min-yield`. **The gate fired.** Which is the answer to the question §76 could not
test — xeno-canto is not serving the release runner either, and that is why the comparison
button has never reached the phone — and it is also a mistake, because the gate sits in front of
the APK. One missing feature became no release at all.

The check was right and its position was wrong. It now runs **last**, after the APK is built and
the release is published, with `if: always()`. A silent archive is a red build with a reason on
it; the release still ships; and the app itself says on the listening screen that it carries no
reference recordings. Three ways to notice, none of which stop you installing the thing.

**The general shape, worth keeping:** a check that converts a silent failure into a loud one must
not also convert a partial success into a total one. Put it where it can shout without being able
to block.

**Not yet fixed: why the downloads fail.** Still unprovable from here — xeno-canto is unreachable
from this container and from the sandbox on his machine, so the only place the request can be
made is the runner. The fetcher logs the first twenty failures with their exception type, and it
now reaches that line instead of exiting first, so the next release names the cause. Guessing at
it in the meantime — that the archive now wants the API key on a download URL, say — would be
exactly the kind of unmeasured guess the rest of this file exists to avoid.

---

## 78. A blank square with a name under it — 12 Sep 2026

Two of the first three cards on his home screen were empty. Both were birds identified by
sound, and a record made by listening has no photograph — you heard it, you did not see it — so
`rememberThumbnail(record.photoPath)` returned null and the card drew nothing at all. The app
has a curated photograph of nearly every species it can name (§37) and was not using it in the
one place where there is certainly no other picture.

**Shown, but marked.** A reference photograph presented as yours would quietly turn a life list
into a field guide, so every borrowed picture carries something that says it is borrowed:

- On a 116dp tile there is no room for a sentence, so a 21dp mark in the corner — a **waveform**
  when the record has a clip, which says both "not your photograph" and *why* there isn't one.
- On the record page there is room, so the photographer's name goes under it in words. That is
  what the licence asks for anyway (§37), and it is also the least ambiguous possible marking.

**Two bugs found on the way, both about caching.**

`ReferencePhotos.thumbnail(taxonId, pixels)` took a size and then cached on the taxon alone, so
the same bird wanted at 44dp in a family roster and at 116dp on a recent card got whichever size
asked first — and which that was depended on which screen you happened to open. Keyed on both
now. It is the same mistake the class's own comment warns about one level up, where `photo` and
`thumbnail` are cached separately for exactly this reason.

And the composable nearly shipped with a `remember` behind an `if`. A conditional `remember`
moves in the slot table when the condition changes, which is how a card starts showing another
record's photograph. Both calls now run every time.

**The sheet rendered as a rectangle of nothing.** `ModalBottomSheet` draws into a dialog window
Paparazzi does not capture, so the first snapshot of the record page was blank. `Details` is
`internal` now and the snapshot renders that. Worth the widened visibility: this app's rule is
that nothing reaches the phone unlooked-at, and a screen that cannot be rendered is a screen
that gets shipped on reasoning.

---

## 79. A fourth way onto the list, with no model in it — 22 Sep 2026

Asked for: "a way to add species to my life list that I have identified outside of the app." A
fox across a field, a bird the camera never got near, a name somebody standing next to you knew.
Until now every route onto the list went through a model, which quietly made the app's own
opinion a condition of keeping a record.

A fourth small button by the camera opens the **same search the correction flow uses** — not a
second one. It already knows every taxon the model knows at every rank, and a record kept at
genus because that is all you could tell is the shape the whole app is built around. Picking a
name saves at today and here, with the location filled in afterwards on a background thread, and
opens the record page so the date and place can be changed. That is the audio path's shape,
reused; the two now share one `keep()` rather than two copies of the same twenty-five lines.

**`unaided`, and why it needed a name.** A hand-entered record has no confidence, no threshold it
cleared and no model version that means anything, so the record page prints none of those rows —
absent, not "not recorded". Printing an empty frame around machinery that never ran makes a thing
you knew perfectly well look like a failed identification.

It has to be told apart from a **corrected** record, which is also `USER` but keeps the model's
own confidence and the rank it came from (§38, §40). The model saw that one; you disagreed. So
the predicate is `USER && confidence == null && refinedFrom == null`, in `core` with tests, one
of which asserts the thing that matters most: **an unaided record still counts.** Nothing in the
tallies looks at who determined it, and a list that quietly filed a fox you watched under "not
really" would be a worse list.

**The picture comes free.** §78 landed a week ago: a record with no photograph of yours wears the
species' reference picture with a mark saying it is not yours. A hand-entered record is exactly
that case, so it arrives with a face already.

**Rendered before shipped, including the part that is easy to skip.** Four stacked buttons is
240dp of right-hand edge, and the kind of thing that reads fine in code and looks like a toolbar
on a phone. The cluster is its own composable (`WaysIn`) so it could be snapshotted over a real
home screen rather than on its own — the question was never whether the column looks right, it
was whether it swallows the list behind it. It does not.

---

## 80. The build broke without the repository changing — 22 Sep 2026

v0.12.0 produced no APK. Neither did v0.12.1, tagged on the identical commit to check whether
it was a flake: 18 seconds, exit 1, the same annotations. "Nothing should have changed" was
exactly right about the repository and exactly wrong about the world.

**Diagnosed without ever reading a log**, since GitHub requires a sign-in for Actions logs even
on a public repo and this session has no GitHub credentials. Three pieces of evidence, none of
which needed one:

1. **A controlled comparison the repo already contained.** Three workflows ran on the same
   commit. `android` and `release` failed; `core` passed. The only structural difference is that
   `core` is pure Kotlin/JVM and touches no Android SDK — the shape this repo has kept since the
   sandbox days for a completely different reason (see *Environment constraints* in CLAUDE.md),
   which turned out to be a free control group.
2. **Reproducibility.** The same tag on the same commit failed the same way twice.
3. **GitHub's own Node-20 deprecation annotation**, which names each action as it runs. The last
   good release run listed eight actions. The broken ones list three, stopping at
   `android-actions/setup-android@v3` — so that line ran, and `gradle/actions/setup-gradle@v4`
   immediately after it never did.

The fix is to stop using the action. It was never doing much: `ubuntu-latest` ships the Android
SDK with its licences accepted, and AGP downloads whatever platform or build-tools version the
build asks for. The replacement step reads `ANDROID_SDK_ROOT`, writes `local.properties`, and
**fails with a sentence** if there is no SDK there — which is the difference between this and
the thing it replaces: when it breaks, it says what it could not find.

Checked rather than assumed: `:app:assembleDebug` was run here against an SDK supplied exactly
that way, from the environment rather than from an action, and produced an APK.

**Worth keeping from this one.** A dependency that does something you could do in four lines is
a dependency whose failure mode you have not chosen. And a test matrix that happens to contain
one job without the suspect component is worth more on the day something breaks than any amount
of log access.

---

## 81. Denmark's checklist, and the groups that could never fill — 22 Sep 2026

Asked for: make the taxonomic list central, families as the grouping, and **show the things you
have not found**. The last clause is the one that costs something, because "not found" needs a
list of everything, and the app has never had one. Its taxonomy is its *output space*: 3,482
species that cleared twenty iNaturalist photographs, which measures how often people photograph
a thing rather than what lives here.

**Measured before choosing.** Against the Red List's own family totals the model can name a
median **40%** of a Danish family — 64 of 490 weevils, 2 of 228 webcaps. An index built on the
model's vocabulary would have shown a weevil family complete at 64 and never mentioned the
other 426. Decided: the checklist is the denominator, and **the list you can scroll is the
denominator** — a count from one source over a list from another gives "3 of 490" above 380
rows, and an index whose arithmetic disagrees with its own contents is worse than a smaller
honest world.

**What it is.** GBIF's Danish occurrence facets, every species key with at least five
independent records, resolved to a backbone record and a vernacular: **26,722 species in 2,461
families**, 4.7 MB, of which the model can name 3,430. 12,795 have an English name; 179 are
placed no finer than an order and are listed anyway, with no family to count towards.

Three filters, each measured rather than assumed:

- **Five records.** 1 gives 52,487, nearly all of the tail single records and taxonomic noise;
  50 gives 12,505 and starts dropping real species.
- **Accepted only.** 319 of the keys come back `DOUBTFUL` — GBIF saying it does not believe the
  taxon. Asking somebody to go and find a name nobody stands behind is not a quest.
- **Animals, plants and fungi.** Denmark's records hold 1,425 bacteria and 910 chromists —
  mostly diatoms — above five records. Real organisms, really recorded, and not things anybody
  goes out and finds. Left in they are 2,500 species of unreachable denominator making every
  group look less complete than it is.

### The bug this turned up

Grouping the checklist put **4,535 species in "Other"**, which sent me to look at the group
keys — and they are wrong in the shipped app. `Reptiles` was GBIF key 358 (Reptilia) and `Fish`
was 204 (Actinopterygii), and **neither appears in GBIF's current backbone lineages**. Checked
against the app's own bundled taxonomy, not the new data:

    Natrix natrix   -> Other      (class Squamata, not Reptilia)
    Vipera berus    -> Other
    Esox lucius     -> Other      (order Esociformes hangs straight off Chordata; no class)
    Perca fluviatilis -> Other

Every Danish reptile and every fish the app knows has been landing in "Other", while the home
screen offered "nothing yet in fish, reptiles" as categories that could never fill. Shipping
since the groups were written.

Fish is not a key any more, it is **Chordata, tested after the four vertebrate groups above
it** — the existing first-match-wins ordering does the work, and it survives GBIF reshuffling
its fish classes again, which it has now done twice. The cost is fifteen species of sea squirt
filed as fish; the alternative was a dozen order keys that break on the next revision. Reptiles
keeps **both** keys, because dropping Reptilia would make the app right about GBIF today and
wrong about every tree that still uses it — which is exactly how this happened.

Crustaceans, Worms and the corrected Fish take "Other" from 4,535 species to 865.

| group | families | in Denmark | the app can name |
|---|---|---|---|
| Birds | 90 | 705 | 238 |
| Insects | 456 | 10,296 | 1,561 |
| Fungi | 543 | 7,079 | 272 |
| Plants | 381 | 4,998 | 1,006 |
| Fish | 121 | 312 | 44 |
| Reptiles | 6 | 30 | 6 |

**A resumable fetch that remembers its failures.** Six keys hit a transient `ConnectionError`
and were written to the cache as error rows, which `cached_lines` then counted as done — so a
dropped packet became a permanent hole, invisible because the species is simply not there to
miss. One of the six was a swallow on 438,000 Danish records. Failures are no longer cached.

---

## 82. The index, and a denominator that described the screen — 22 Sep 2026

The checklist made into something you can look at: a group's families, then a family's species,
with what you have found laid over what there is. Rendered before it is wired to anything, which
is how it gets looked at before it ships rather than after (§33).

**Two levels, because ours cannot be one.** A bird guide groups 969 birds into families holding
about eleven each and one scrolling list works. Denmark has 26,722 species in 2,461 families,
39% of them holding a single species — one list would be a header every five rows.

**Families fullest first.** Not alphabetical, and deliberately not "the ones you have started":
an order that changes as you play makes the page you learned unlearnable. Ducks, waders and
gulls at the top of the birds is a better first screen than Aegithalidae.

**A roster is a to-do list, so it is ordered like one.** Yours first, then *commonest first* by
Danish record count. Alphabetical would open the ducks on a vagrant nobody has seen since 1987.

**The rows the camera cannot settle are the majority and are shown at full size**, with one
quiet "by hand" mark. Hiding them, or dropping them from the count, would put the app's own
limits back into the denominator — which is the single thing this screen exists to stop doing.

### The bug the render caught

Both headings computed their denominator by summing the rows on screen. With the fixture's nine
bird families that read **"4 of 335 birds"** against a true 705, and the duck roster read
**"4 of 16 in Denmark"** against a true 74 — while printing "the camera can name 41 of them"
directly beside it, a sentence that cannot be true of sixteen.

It is correct right up until the list is filtered or searched, at which point the headline
silently starts describing the filter. And it is *the same mistake in miniature* that the whole
checklist was built to fix: a denominator that describes what you happen to be holding rather
than the world. Both now take the total as a parameter, from a `GroupLine` computed over the
whole checklist.

Worth keeping: **a number that describes the world must not be derived from the rows on screen.**
A screen is a filter by nature. Nothing that is meant to be a fact about Denmark can be computed
from it.

---

## 83. A photograph for 22,387 of Denmark's 26,722 — 23 Sep 2026

"Everything we can get photos and data for, we should." Agreed, and the arithmetic decides how.

**The species page was the question that changed the answer.** Bundling 240 px for the tail and
calling it done would have re-opened §37 — the app used to draw 240 px across a full-width hero
and the field report was that it looked "a bit crap", which is what moved reference photos to
500 px. Measured again here: 240 px re-encodes to **9.5 KB**, 500 px to **33 KB**, 1024 px to
**110 KB**. 500 px for the 23,292 species the model cannot name is 762 MB; the APK is already
600.

So, two tiers and a stream:

- **240 px bundled for the tail** — 18,957 photographs, 176 MB. A 64 dp row is 192 physical
  pixels; 240 is already more than it needs, and it is there with no signal.
- **500 px bundled, unchanged, for the 3,430 the model can name** — those are the ones drawn
  full-width on the result screen, and identification still never touches a network.
- **1024 px fetched and cached on the species page**, when there is signal. The bundled 240 px
  shows immediately and is replaced if the fetch lands.

That last one is the app's **first network call**, and it was put to him as a decided principle
being changed rather than slipped in. It degrades honestly: you always see something, the fetch
is an upgrade and never a dependency.

### Crossing 26,722 species to iNaturalist without 26,722 requests

`taxon_bridge.json` only covers taxa the model was trained on. The rest came from
**iNaturalist's open-data taxa table** — one 38 MB download, no API at all — matched on exact
scientific name: **22,605 of 26,722 (84%)**. Eight names matched two active iNaturalist species
and were **refused rather than guessed**, which is the same rule the bridge follows and the same
reason: *Prunella* is a plant and a bird.

Photographs still need the API, because the curated per-taxon order is not in the export — but
**batched thirty ids at a time, 754 requests instead of 22,605**, four at a time with a quarter
second between. `reference.py` picks which one, unchanged: first in iNaturalist's curated order
that we may redistribute and that is big enough to be a plate rather than a thumbnail.

**18,957 of 22,600 crossed species have one (83%).** Licences: 13,058 CC BY-NC, 3,084 CC BY,
1,185 CC BY-SA, 1,011 CC BY-NC-SA, 524 CC0. Every one carries its photographer.

Taken on the way: iNaturalist's preferred common name for 11,181 of them, of which **354 were
species GBIF had no English name for** — the index now names 13,149 of 26,722.

### Still outstanding

**Wikipedia for the checklist is fetching at about a fifth of the rate it needs.** 32,244
distinct titles, and this container's proxy is doing roughly three batches a minute against the
1,613 needed — eight hours. §70 hit the same wall and the answer was the same: run it on the
machine with the better network. The cache is resumable, so whatever this run banks is kept.

---

## 84. The machine with the better network was already wired up — 23 Sep 2026

§83 ended by saying the Wikipedia fetch wanted "the machine with the better network" and asking
him to run it. He pointed out that the MCP server on his laptop has had a `stage` tool since
§70, and that running it was mine to do.

He was right, and the reason I got it wrong is worth writing down: the stage list is a **fixed
set of argument vectors in `tools/stages.toml`**, deliberately not a shell, and the `wikipedia`
entry took no arguments. So the capability was there and the *stage* was not — and rather than
notice that the file is read fresh on every call and a new entry costs nothing, I concluded the
capability was missing and handed the job back.

**A tool you have to configure before using is not a tool you do not have.**

Three changes, so the fix is the stage rather than the person:

- `lifelist-wikipedia` now folds the checklist in by default, flattening its species and
  families into the same node shape the taxonomies use. `setdefault` keeps the model's own node
  where a species is in both, because that one carries the vernacular the title fallback needs.
  The existing `wikipedia` stage therefore covers all 32,244 titles with no new arguments.
- `checklist` and `checklist-photos` are stages now too, so neither has to be re-run from a
  cloud container that is twenty times slower at it.
- The comments say which machine each wants and why, which is the part that was missing: the
  proxy here manages three batches a minute against 1,613 needed, and his laptop did 6,280 in
  336 seconds.

---

## 85. One network call, and the rule it is allowed to break — 26 Sep 2026

The species page draws a photograph full-width: about 1,100 physical pixels on a Pixel. The
18,957 checklist species ship a **240 px** copy, because 500 px for all of them is 762 MB of
APK. 240 px blown up 4.5× is precisely what §37 was written about — "a rumour of a moth".

So the app now makes **one network call**, and `INTERNET` is in the manifest for the first time.
The terms it is allowed on, written into the manifest comment so the next change has to argue
with them:

- The bundled photograph shows **first, always**. The fetch replaces it or it does not.
- **Nothing waits for it.** No spinner, no error, no retry button — the screen is already
  showing a photograph, and a failed upgrade nobody asked for is not news.
- **Kept once.** 1024 px, about 110 KB, into the cache directory, and the next visit is local.
- **Nothing on the identification path touches it.** Both models bundled, both taxonomies
  bundled, every identification screen works in aeroplane mode. That is not an accident to
  preserve by care, it is an invariant: the fetch is reachable only from a species page.

**Written to a temporary file and renamed.** A download cut off halfway otherwise leaves a
truncated JPEG that decodes to grey and is then cached forever — the kind of bug that looks
like a bad photograph rather than a bad byte count.

**The photo id had to ride along.** The downloader wrote `credits.json` with a photographer and
a licence and no way to name the image again, so the app had no URL to upgrade from. It now
carries `photo` and `ext` too. A five-line change that the feature was impossible without, and
which nothing about the feature made obvious until the code was being written.

`LargePhotos.urlFor` has five tests against it — a wrong extension is a 404 on 18,957 species
whose only symptom is that the page never gets sharper, which is a thing nobody reports because
nothing looks broken.

---

## 86. Three runs of fetching that produced no file — 26 Sep 2026

The Wikipedia stage is capped at 1800 seconds by the MCP server, and 32,244 titles do not fit.
That was known and fine: the fetch is resumable, so each run banks its progress and the next
carries on. Three runs later the cache held **23,015 resolved titles — 14,171 articles and
8,804 confirmed to have none** — and `shared/model/wikipedia.json` had not changed at all.

**The fetch was resumable and the write was not.** The bundle is assembled after the loop, so
every run that the timeout killed threw away its own output while keeping its input. An hour and
a half of somebody's laptop, banked perfectly and unusable.

It is a nastier shape than a plain bug because each individual piece is correct. The cache
works. The resume works. The timeout is a reasonable thing for a desktop app to impose. Nobody
wrote a line that was wrong; the composition has a hole in it, and the hole is invisible from
inside any one part.

`--from-cache` writes the bundle from what is banked and fetches nothing, and
`wikipedia-write` is a stage, so an interrupted run is now worth something within seconds.

**The general form, which is the bit worth keeping:** *a job that can be interrupted must be
able to produce its output at any point, not only at the end.* Resumability is about not losing
the input. It says nothing about the output, and those are different promises.

**Also measured, and it changes the plan:** the last run resolved **40 titles in ten minutes**
against 383 a minute earlier. Wikipedia has started throttling us, and the CLI's back-off is
correctly honouring `Retry-After` up to a minute. The remaining 9,229 are mostly obscure fungi
and beetles with a high absent rate, so the sensible thing is to write what we have — 14,171
articles, double the 7,111 that shipped before — and let the rest fill in over days rather than
sit on one machine hammering an API that has asked us to stop.

---

## 87. `--from-cache` only stopped one of the two fetches — 26 Sep 2026

`--from-cache` was added in §86 so an interrupted fetch would at least produce a bundle. The stage
entry says "Seconds". I started it, watched it report *318 seconds elapsed*, and went looking.

One `ls` settled it: `training/cache/wikipedia_articles.json` on the laptop had been written **that
same second**. So the flag was not stopping the fetch, it was stopping *one* of the two. `main()`
has a binomial pass and a common-name fallback pass, each with its own `todo`, its own getter and
its own progress callback. I had zeroed the first `todo` and never read as far as the second.

**What it actually cost this time: nothing.** The run finished in 350 s, exit 0, and wrote the
bundle — the fallback pass had only 1,866 titles left, 94 batches, about three and a half minutes.
So this is a bug caught before it bit rather than after. Worth writing down anyway, because the
reason it did not bite is that the fallback happened to be nearly done, which is luck, not design:
on the first run of a fresh checklist that pass is thousands of titles and the timeout would have
eaten it with nothing written, which is §86 verbatim.

**Two changes, and the second is the one that matters.**

`--from-cache` now gates both passes. Necessary, boring.

But the shape was wrong, not just the flag. The bundle is now written:

- after the binomial pass, **before** the fallback is attempted at all; and
- on **every batch** of the fallback pass, because `apply_fallback` only fills nodes the index has
  no article for, so calling it repeatedly is monotone — the file on disk is at every moment a
  valid bundle holding everything verified so far.

There is now no point in the run at which being killed loses the output. §86's rule was *a job
that can be interrupted must be able to produce its output at any point, not only at the end.* I
implemented it as an escape hatch — a flag you have to remember to pass — when it should have been
a property of the job. **A rule honoured by an option is not honoured.** The fix for "the write
only happens at the end" is to move the write, not to add a way to ask for it.

**And the bundle that came out.** 18,345 of 32,275 nodes carry an article, 57%, 9.8 MB — against
the **7,111** that shipped in v0.13.0. The checklist species are most of the gain and they are
exactly the ones a person lands on from the index without ever having found the animal, which is
the page that most needed a paragraph. 14,833 titles are now *known* absent, which is a real
answer rather than a gap: a Danish dandelion microspecies has no English article and never will.

---

## 88. "I don't see any difference" — 27 Sep 2026

Stefan, on v0.14.0, with a screenshot of the home screen: *I don't see any difference. Maybe have
the version number next to the title?*

He was right twice.

**The version request is the smaller half and is now done.** The only way to install this app is
to sideload a 936 MB APK, so "I don't see any difference" and "I am still on last week's build"
are the same sentence from the outside. `BuildConfig.VERSION_NAME` now sits next to the title.
CI already passes `-PversionName` from the tag, so a release build says `0.14.1` and a local
debug one says `0.0.0-dev`, which is also worth being able to tell at a glance.

**The bigger half: he was right that nothing had changed, on the screen he was looking at.** The
checklist (§81), the index (§82), 22,387 photographs (§83) and now 18,345 articles (§87) all
shipped, and the only route to any of it was: open a group you have *already collected*, find a
segmented control, flip it. Every group you have never found anything in — every amphibian, every
reptile, every mollusc in Denmark — was represented on the home screen by one grey sentence:

> Nothing yet in amphibians, reptiles, molluscs.

That sentence reads as an apology. It is also the exact opposite of what he asked for in §81,
which was *"where you can also see the things you haven't."* I built the denominator and then put
it behind the numerator.

**So home now shows every group, with Denmark's number on it.** A card is `0 of 18 · Amphibians ·
8 families to start on`, and it is a door into the index rather than a line of regret. Three
decisions inside that, each of which could have gone the other way:

- **The numerator is the checklist's, not the tally's.** `distinctTaxa` counts what is on your
  list, including a bush-cricket you only got to family; `GroupLine.found` counts Danish *species*
  ticked. Printing the first over the second gives "21 of 10,296" where the two numbers count
  different kinds of thing. The hero already says how many records are held broader (§19); the
  card says how many are settled.
- **The gaps are sorted smallest first**, which is the opposite of the rest of this screen and
  deliberate. 18 amphibians is a summer and 10,296 insects is a life, and the card worth putting
  in front of someone is the one they could finish.
- **The bar is not a percentage.** 21 of 8,912 is 0.2%, and a label reading "0%" beside a real
  afternoon's work is a lie about the afternoon. A sliver of colour with a 3% floor says the same
  thing without passing judgement.

Also: opening a group you have nothing in now lands on the checklist side rather than on "0 kinds
· 0 sightings", which is not a screen anyone walked into a group to read.

**Rendered before it shipped**, against Denmark's real per-group totals counted off
`shared/model/checklist.json` — 10,296 insects, 7,079 fungi, 4,998 plants, 705 birds, 30 reptiles,
18 amphibians — so the picture is the arithmetic the phone will do rather than a plausible
mock-up. The first render caught its own fixture: I had hand-written a standings list whose
numerator disagreed with its own records, and the card drew "0 of 769" with a rust sliver under
it, a state that cannot happen on a phone.

**The lesson is not about this screen.** Four sections of work were invisible from the surface the
app opens on, and the only reason I found out is that he said so. A feature reachable only from a
screen you get to by already having succeeded is a feature for people who do not need it.

---

## 89. A museum drawer is an occurrence in Denmark — 27 Sep 2026

Stefan opened the Bovidae roster and found the African Buffalo, the Lowland Anoa, the Aoudad, the
Alpine Ibex, the Muskox and something called Steppe Wisent listed as Danish mammals he had not
found yet. *Where does this list of "Danish" mammals come from?*

From one GBIF query: `/occurrence/search?country=DK&facet=speciesKey`, everything at five records
or more, filtered to accepted species in Animalia, Fungi and Plantae. What it never filtered on is
**what kind of record**.

**Measured, per species, before changing anything:**

| | DK records | basis of record |
|---|---|---|
| *Syncerus caffer* | 7 | 7 preserved specimens |
| *Bubalus depressicornis* | 5 | 5 preserved specimens |
| *Ammotragus lervia* | 15 | 15 preserved specimens |
| *Capra ibex* | 9 | 9 preserved specimens |
| *Ovibos moschatus* | 23 | 23 preserved specimens |
| *Bos priscus* | 7 | 7 preserved — extinct since the Pleistocene |
| *Bos taurus* | 1,928 | 1,542 preserved, 351 tissue samples, 12 fossils, 23 observations |

The Natural History Museum of Denmark's collection is "recorded in Denmark" in exactly the sense
GBIF means and exactly not the sense a life list means. The index was offering people a skull in a
drawer as a thing to go and find.

**The scale of it, across the whole 26,722:**

- **7,006 species (26%) had never been observed alive in Denmark at all** — zero human or machine
  observations, only specimens, samples and fossils.
- Only 14,871 (56%) had five or more observations.

By group, the shrink when only observations of present organisms count:

| | was | now | |
|---|---|---|---|
| Reptiles | 30 | **6** | −80% |
| Worms | 467 | 129 | −72% |
| Crustaceans | 349 | 104 | −70% |
| Molluscs | 518 | 251 | −52% |
| Insects | 10,296 | 5,430 | −47% |
| Plants | 4,998 | 2,827 | −43% |
| Fish | 312 | 184 | −41% |
| Fungi | 7,079 | 4,410 | −38% |
| Mammals | 137 | 93 | −32% |
| Birds | 705 | 520 | −26% |
| Amphibians | 18 | **16** | −11% |

Reptiles is the tell. Denmark has five native reptiles; the list said thirty. Amphibians barely
moves, because amphibians are things people actually see. **A denominator that is wrong is worse
than a denominator that is small**, and this one was wrong by a factor of five in the group where
it was easiest to check.

**The fix is two parameters** on that one query — `basisOfRecord=HUMAN_OBSERVATION,
MACHINE_OBSERVATION` and `occurrenceStatus=PRESENT` — and a `--all-records` flag to ask for the
old behaviour on purpose. The second parameter matters on its own: an `ABSENT` record is a survey
reporting that it looked and did **not** find the thing, and counting one towards "recorded in
Denmark" inverts its meaning exactly.

**The checklist is now 14,876 species in 1,654 families**, 12,738 of them with a photograph (86%,
unchanged), and Bovidae is six rows instead of thirteen.

**A bug the shrink exposed.** `checklist_photos` wrote its *whole cache* rather than the species
this checklist asked about, so the first re-run produced 18,960 photographs for a 14,876-species
list — four thousand pictures of things the app would never offer, carried in the APK. It had been
invisible for as long as the checklist only ever grew. That is the kind of bug that waits: a
resumable job whose cache is also its output is correct only while its input is monotone.

**Two things this does not fix, both now visible rather than hidden.**

*Livestock.* Six bovids remain and four are farm animals: `Bos taurus` (23 observations),
`Ovis aries` (39), `Capra hircus` (9), and `Ovis ammon` (16, at Æbelø and Ejlinge, which are
Danish islands with feral sheep). GBIF's `establishmentMeans` is empty on essentially every Danish
record — checked, not assumed — so there is no field to filter on. The European Bison and the
mouflon that survive alongside them are genuinely free-ranging here, so a blanket cut would take
real records with it. This wants a decision, not a heuristic.

*The vernacular.* `Bos taurus` is labelled **Aurochs**, because §28's rule is that the
most-repeated English name wins and GBIF's sources offer "Aurochs" three times against "Cattle"
once. The rule is right in general and adversarial for domesticates, whose wild ancestor shares
their binomial. Same reason `Ovis aries` reads "Red Sheep".

**And one process note.** I re-folded the Wikipedia bundle against the new checklist in the cloud
container, where the article cache holds 1,946 entries rather than the laptop's 18,345, and wrote
a bundle one twelfth the size of the shipped one before noticing. Restored from git. The bundle
did not need re-folding at all — the new checklist is a strict subset, so the old one already
covers it — and **a job whose real input is a cache must run where the cache is**.

---

## 90. Two sources, no list — 27 Sep 2026

Stefan, on the livestock §89 left behind: *stick to rules that get us as close as possible to
reality. We don't want to have to manually go through each family and decide.*

Right, and the rule exists. **Denmark keeps a national species register** — Taxonbasen, the
taxonomic backbone of arter.dk — published on GBIF and downloadable as a 3 MB Darwin Core
archive of 60,554 name usages. Its own metadata states its scope: taxa native to Denmark, plus
non-natives established at least locally. So:

> GBIF says what was **seen** here. Denmark's register says what **counts as living** here.

Two sources, one intersection, nobody going through families deciding.

**Checked before building anything.** *Bos taurus*: absent. *Ovis aries*, *Capra hircus*,
*Felis catus*, *Equus caballus*, *Syrmaticus reevesii*: absent. *Natrix natrix*, *Esox lucius*,
*Amanita muscaria*, *Parus major*: present. The register makes exactly the distinction that was
wanted and it makes it for 41,327 species at once.

**The naive version is wrong, and measuring it is what produced the real rule.** Matching our
names against the register's keeps 12,998 of 14,876 and throws away 1,878 — including *Corvus
cornix*, Denmark's commonest crow, at 636,849 records. A national register and a global
backbone never agree on names, and they disagree in three distinct ways that need three
distinct clauses:

| clause | fixes | recovers |
|---|---|---|
| the binomial, either side's spelling | nothing; it is the base case | 13,013 |
| **the genus** | *splits and lumps* — the register files the hooded crow as *Corvus corone cornix* and GBIF gives *Corvus cornix* its own key. Those keys never match. The genus does. | 1,163 |
| **GBIF's synonymy** | *recombination* — ours *Rabelera holostea*, Denmark's *Stellaria holostea*; *Maculinea arion* against *Phengaris arion*; *Calvatia gigantea* against *Langermannia gigantea*. This is where the botany and mycology live. | 365 |

Each clause alone is a bad rule, and I measured all three rather than reasoning about them.
Name alone loses 1,878. **Genus alone loses 700**, and its losses are not the farmyard — they
are the greater stitchwort at 23,172 records, the giant puffball, the Large Blue — because
plant and fungal genera churn constantly. Together: **14,541 of 14,876 kept, 98%.**

The synonym clause is also the expensive one, so it runs last and only on what the first two
could not vouch for: **700 requests, not 14,876, and not the 42,305 that resolving the register
from the other direction would have cost.** I tried that direction first. It was still running
after ten minutes at a tenth done, which is its own small lesson — *ask the question about the
smaller set*.

**What comes out.**

| | v0.15 | v0.16 |
|---|---|---|
| Insects | 5,430 | 5,409 |
| Fungi | 4,410 | 4,406 |
| Plants | 2,827 | **2,593** |
| Birds | 520 | **495** |
| Mammals | 93 | **83** |
| Reptiles | 6 | **5** |
| Amphibians | 16 | 16 |
| **total** | **14,876** | **14,541** |

Denmark has **five** native reptiles. The list says five. It said thirty two days ago.

**Bovidae is now absent from the checklist entirely**, which is the correct answer: Denmark has
no wild native bovid. The family that started this — thirteen rows of aurochs, anoa and African
buffalo — is not a family you can fail to complete, because it is not here.

**What it drops, in order of how much it deserved to go.** All ten mammals: the domestic cat,
cow, sheep, goat, horse, *Homo sapiens*, the Bornholm bison enclosure, an escaped muntjac. All
twenty-five birds bar a few: Muscovy duck, peafowl, budgerigar, cockatiel, rose-ringed parakeet,
Reeves's pheasant, flamingo, African sacred ibis, bearded vulture — a pet shop and a zoo. The
234 plants are wheat, walnut, borage, hollyhock, rhubarb, sweet chestnut, Douglas fir: the
register excludes cultivated plants and so now do we.

**And what it gets wrong, because a rule that is 98% right is 2% wrong and that should be
written down rather than discovered.** Roughly twenty to thirty of the 335 are real: *Hippophae
rhamnoides*, sea buckthorn, genuinely wild on Danish coasts, at 9,148 records; *Lenzites
betulinus*, a common bracket fungus; *Lycopsis arvensis*, which is *Anchusa arvensis* under a
name GBIF's synonymy does not carry. Each is a name the register spells differently in a way
none of the three clauses bridges. That is the price, it is about 0.2% of the list, and it is
the right trade against 300 budgerigars — but it is a price, not a rounding error.

**One guard.** `Register.usable` refuses a register carrying under 10,000 names, and the
checklist exits rather than filtering against it. A half-finished download vouches for nothing,
passes zero species, and produces a log line that reads exactly like a correct run against a
country with no wildlife. That is §84's failure mode and it is cheap to make impossible.

---

## 91. Not the gain — 27 Sep 2026

Stefan, after using the audio in a real garden: *"It works but it seems to struggle hearing
things that other apps don't. It doesn't show up but with low confidence, it just doesn't show
up at all. Could the gain be different?"*

Good question, decisively no, and the second sentence is the bug.

**First, the graph.** BirdNET 3.0's ONNX carries its own preprocessing — 127 nodes under
`/preprocess`, ending in a sequence that reads, in order: `Log → Sub(ReduceMax) → ReduceMin,
ReduceMax → Sub, Sub, Add, Div`. That is a log-magnitude spectrogram **min–max normalised
inside the model**. A constant gain is an additive offset in the log domain, and min–max
scaling removes an additive offset exactly. So level should cancel.

**Then, measured, rather than left as an argument.** The shipped model, a Wikimedia robin
recording, four windows, pure attenuation:

| gain | | w0 | w1 | w2 | w3 |
|---|---|---|---|---|---|
| ×1 | 0 dB | 0.911 | 0.908 | 0.906 | 0.810 |
| ×0.1 | −20 dB | 0.911 | 0.907 | 0.905 | 0.811 |
| ×0.01 | −40 dB | 0.911 | 0.917 | 0.912 | 0.810 |
| ×0.001 | −60 dB | 0.889 | 0.905 | 0.912 | 0.806 |
| ×0.0001 | −80 dB | 0.841 | 0.915 | 0.908 | 0.749 |

**Eighty decibels of attenuation moves the score by less than 0.07.** And peak-normalising each
window before scoring — precisely what a gain fix would do — changed the numbers *not at all*,
digit for digit, at every level. There is no gain fix to make. The recorder is already on
`UNPROCESSED` for the right reason (§76) and that is not what is costing detections.

**What does cost them is signal-to-noise, which is a different thing.** Same robin, attenuated
into a fixed −50 dBFS noise floor:

| bird, below the mix | w0 | w1 | w2 | w3 |
|---|---|---|---|---|
| −20 dB | 0.876 | 0.907 | 0.910 | 0.824 |
| −30 dB | 0.808 | 0.871 | 0.888 | 0.793 |
| **−40 dB** | **0.061** | 0.718 | 0.857 | 0.721 |
| −50 dB | 0.010 | 0.013 | 0.010 | 0.010 |

Look at the −40 dB row. A distant bird does not fade evenly; it produces **some windows at 0.86
and some at 0.06**, depending where in the five seconds the song fell and what else was
happening. That is the real signature of a bird at the end of the garden.

**And `DEFAULT_DETECTION_THRESHOLD` was 0.25.** Every one of those quiet windows was discarded
in `Audio.detect` before anything downstream ever saw it — before the confusion set, before the
rollup, before the dial, before the screen. §75 built the machinery to show a score honestly
even when it is refused, coloured against its own bar, and a constant upstream guaranteed there
was never anything to refuse. Stefan's sentence is a precise bug report: *not shown with low
confidence — not shown at all.*

0.25 is BirdNET-Analyzer's figure, and it was inherited rather than chosen. It is a reasonable
number for the job it was written for: batch-analysing a night of recordings into a report. It
is the wrong number for a person standing in a garden watching a dial they set themselves.

**So: what does a lower floor actually cost?** Measured on the shipped model — how many of 801
classes clear each floor on five seconds of audio with no bird in it:

| | >0.01 | >0.03 | >0.05 | >0.25 |
|---|---|---|---|---|
| white noise, −50 dBFS | 4.7 | **0** | 0 | 0 |
| white noise, −20 dBFS | 6.3 | **0** | 0 | 0 |
| mains hum and noise | 3.7 | **0** | 0 | 0 |
| digital silence | 7.0 | **0** | 0 | 0 |

Nothing fires on nothing, at 0.03, on four kinds of birdless audio. And the cost on real audio
is two rows: a robin window offering 2 classes above 0.25 offers 4 above 0.03.

**The floor is now 0.03**, in both languages, pinned by a test on each side. It is set where the
model stops being certain there is no bird, and the dial — which the person chose, and whose
verdict the screen already shows — does the deciding. Which is what this app is for.

**The shape of the mistake, which is the part worth keeping.** Two correct components were
composed into a broken one. A conservative floor is right for a batch analyser. An honest
refusal display is right for a live screen. Putting the first in front of the second produces a
screen that cannot refuse anything, because nothing reaches it. **Every constant inherited from
a tool doing a different job is a decision you have not made yet.**

Still open and unchanged: the thresholds are unfitted (§65) and the confusion-set margin has
never been fitted either (BUILD.md §3.3). Both want labelled Danish recordings. This changes
what reaches the dial, not what the dial means.

---

## 92. A list you can check without reading it — 27 Sep 2026

*"Some of the species listings still seem weird. It says raccoons. There aren't raccoons in DK
are there? Is there no way to just sanity check the list?"*

**There are raccoons in Denmark.** *Procyon lotor* is an established invasive here; GBIF holds
88 Danish observations of free-living ones, and Denmark's own national register carries it **by
name**, not by any inference of ours. It is on the list because the country says it is here. The
raccoon dog, *Nyctereutes procyonoides*, is separately on the list with 1,370 records and is the
one most people mean.

So that particular answer was right. The question behind it is the better one, and the answer to
*"is there no way to sanity check"* is not to read 14,541 rows. **It is to sort them by how far
the rule had to stretch, and read the top.**

Every species is on the list two ways at once (§90): GBIF has five or more Danish observations,
and the national register vouches for it. The second half has three clauses and they are very
unequal in strength:

| | what it means | how many |
|---|---|---|
| **by name** | the register carries this exact binomial. Nothing inferred. | 13,013 |
| **by synonym** | the register carries a name GBIF calls the same species. One step. | 365 |
| **by genus only** | the register has never heard of this species, but knows the genus. | **1,163** |

The genus clause is the one that keeps *Corvus cornix*, and it is the one that could keep a
garden escape in a genus with a wild Danish member. So it is exactly where a wrong answer will
be, and `lifelist-audit` writes a page with those rows first, rarest at the top — the two axes
of doubt combined, because a species held by its genus alone *and* seen five times is the most
questionable row the list can produce, while one held by name and seen forty thousand times is
not worth anybody's eyes.

**What it shows, which is reassuring in a specific and checkable way.** Every mammal, bird,
reptile and amphibian on the list is vouched **by name** — not one vertebrate rests on the genus
clause. The rarest mammals are cetaceans and seals (Eden's whale at 5 records, ringed seal at 5,
Sowerby's beaked whale at 6); the rarest birds are genuine Danish vagrants (Hermit Thrush,
Franklin's Gull, Blue-cheeked Bee-eater). The 1,163 genus-only rows are almost entirely insects,
fungi and plants, which is exactly where a national register and a global backbone disagree
about names and nothing else.

**The render caught its own bug**, as it keeps doing. The first page put every *by name* row at
the top — a negated sort rank — which is precisely the one thing a page called "where is this
weakest" must not do. Visible in one screenshot, invisible in the code.

**One thing the audit surfaced that is genuinely wrong and small:** `Anser anser x Branta
canadensis`, a hybrid goose, is rank `SPECIES` in GBIF and carried by the register, so it passes
both tests and sits on the bird list with 17 records. A hybrid is not a species you tick. Left
alone rather than special-cased, and now written down.

---

## 93. "Isn't that something different?" — 27 Sep 2026

Yes. Stefan, after §91 shipped: *"It currently shows low confidence identifications, but it only
allows you to add them above a certain threshold. What I am talking about is something that I can
clearly hear (and so can other apps) but nothing pops up on my app."*

He is right and I filed his report under the fix I had already made. §91 is a real bug and its
measurements hold, but it explains a bird at 0.06. A bird you can plainly hear scores 0.7 or
better — nowhere near either floor. Those are different failures and I merged them because one
of them was already in my hands.

**What was ruled out, each by measurement rather than reading.**

*Inference starving the microphone.* `onWindow` runs the model on the same thread that calls
`AudioRecord.read`, so a slow model would make the app deaf between windows — audio lost, not
merely unanalysed. Timed on the shipped ONNX: **146 ms at two threads, 213 at one, 349 at four**,
against a 2.5-second hop. A 10% duty cycle. Not it, and worth knowing.

*The geo prior crushing a score.* It multiplies by a likelihood floored at 1e-6, so a species
missing from the occurrence index would effectively vanish — except the phone never passes one.
`geo` is null on every call. Not it.

*The mute latch.* Playing a reference clip sets `mutedToS` to `POSITIVE_INFINITY` and only the
completion callback brings it back, which would silence every subsequent window. But it is reset
to zero each time listening starts. Not it.

*PCM scaling and the render path.* `pcm[i] / 32768f` is correct, and `heardFrom` always produces
a row — once a detection exists nothing downstream can drop it silently.

**What was found instead, and it is not a threshold at all.** BirdNET's western-palearctic model
has 801 classes. Against Denmark's own list:

| | on the list | BirdNET can name |
|---|---|---|
| Birds | 495 | **397** |
| Mammals | 83 | 21 |
| Amphibians | 16 | 8 |
| **Insects** | **5,409** | **24** |

**CLAUDE.md has said since the model was chosen that BirdNET "covers insects and amphibians —
the vision model's blind spot."** That was the stated reason for choosing it. It is wrong, it was
never checked, and it has now been corrected in place rather than quietly deleted. Twenty-four
insects.

I checked whether the full model rescues it: 11,560 classes, 557 MB fp32 or 279 MB fp16 against
the 149 MB we ship. Birds go **397 → 467**. Insects go **24 → 39**. BirdNET is a bird model with
a handful of extras, whatever its documentation implies, and that is a decision to make on birds
alone.

**But the real defect is that the app could not tell Stefan which of these he was looking at**,
and neither could I. "Nothing yet" is two completely different facts wearing one face:

- the model heard something and was not sure enough — a threshold question, now a 0.03 one; and
- the species is not one of the 801 — which no threshold will ever fix.

A person standing in a garden has no way to separate those, and the app that is built entirely
around saying how sure it is was saying nothing at all.

**So a window that finds nothing now says what it nearly heard**, with the number, to three
decimals — because the difference between 0.041 and 0.001 is the difference between "lower the
floor" and "this bird is not in the model", and at two decimals both read as 0.0. Below the
floor, labelled as no kind of answer, and carrying the sentence that closes the loop: *if the
bird you can hear is not here at all, the model has no class for it.*

That is §75's promise — show the score even when refusing — extended to the case where there was
not even a detection to refuse. It is also the instrument that ends this particular argument:
next time, the screen reports rather than me guessing.

**The lesson, and it is about me rather than the code.** A user report that resembles a bug you
have just fixed is the easiest thing in the world to file under that bug. Stefan had to say
*isn't that something different* to get it looked at properly, and he should not have had to. The
tell was in his own words the first time and I read past it: *clearly hear*. A clear bird is a
0.7 bird. The number was in the report.

---

## 94. Blue tit — 27 Sep 2026

The species, at last, and it makes the rest of this much sharper: **blue tit**. *Cyanistes
caeruleus*, 448,099 Danish records, one of the commonest birds in the country.

**It is in the model.** BirdNET class 275, crossed correctly to GBIF 2487879, present in the
audio taxonomy with its English name. So §93's coverage finding, real as it is, is not this.

**And the model is very good at it.** Three xeno-canto recordings through the shipped ONNX and
our own class map, five-second windows, 2.5-second hop:

| recording | windows | blue tit |
|---|---|---|
| XC538220 | 3 | 0.885 – 0.930 |
| XC539315 | 6 | 0.804 – 0.885 |
| XC541761 | 28 | 0.861 – **0.953** |

Top class in every one of the 37 windows, by a wide margin. So the model, the class map, the
taxonomy and the rollup are all fine, and **whatever is wrong is between his microphone and
that graph.**

**Two things measured about that gap.**

*A sample-rate mismatch is catastrophic, not degrading.* The same window, resampled as though
the phone had captured at one rate and we had read it as another:

| | blue tit |
|---|---|
| correct, 32 kHz | **0.930** |
| 48 kHz read as 32 kHz | **0.001** |
| 44.1 kHz read as 32 kHz | 0.002 |
| 16 kHz read as 32 kHz | 0.001 |
| 24 kHz read as 32 kHz | 0.177 |

**0.930 to 0.001.** That is not a low score, it is an absence, at any threshold anyone could
choose — and it is exactly the reported symptom. It does not prove the phone is doing this; it
proves the symptom has at least one cause that would look precisely like this, and that we have
no check anywhere that would catch it. `Recorder.supportsUnprocessed()` is a *version* check
wearing a capability check's name: it asks whether the SDK is 24 or later and never asks the
device whether `UNPROCESSED` works, or at what rate.

*A very short call dilutes, but only at the end.* The loudest half-second of a blue tit dropped
into five seconds of quiet background:

| call fills | blue tit |
|---|---|
| 100% | 0.859 |
| 50% | 0.887 |
| 20% | 0.903 |
| 10% | 0.894 |
| **5%** | **0.106** |

Flat until a quarter of a second in five, then a cliff. A single brief scold can land at 0.1 —
invisible at the old 0.25 floor, visible at 0.03.

**What was ruled out on the way, each by measurement**: the model, the class map, coverage,
input gain (§91), inference starving the microphone (146 ms against a 2.5 s hop), the geo prior
(never passed), the mute latch (reset on every start), PCM scaling (`/32768f`, correct),
`WindowBuffer` (read and correct), and the render path (`heardFrom` never drops a detection).

**And the thing that actually matters, which is that I cannot finish this from here.** Every
explanation above was tested on *somebody else's recording*. The one recording that would settle
it — what the microphone on his phone actually delivered while he could hear a blue tit and the
app said nothing — does not exist, because the app only saves a clip when there is a detection
to attach it to, and the entire complaint is that there was no detection.

So the listening screen now keeps the last minute of microphone and will write it to a file on
request. Not to identify — to send. **A diagnostic that only fires on success is not a
diagnostic**, and this app had exactly one, for six releases, while the failure it needed to
explain was by definition the case where nothing happened.

---

## 95. The wasp, and the question worth asking — 29 Sep 2026

*"I tried to ID a wasp today and couldn't. A feature where it identifies to family or genus and
then asks for defining features (are the antenna yellow or black) to help ID further would be
amazing but I imagine very difficult."*

Less difficult than it sounds, because **the hard half already exists**. The rollup stops above
species precisely when it was choosing between a known, small, taxonomically coherent set
(§3.3, §4A.2). The app already knew *Vespula vulgaris* against *V. germanica* was the question.
What it lacked was the answer, and the answer is one sentence.

**The content is finite and steeply distributed**, which is the measurement that turns "very
difficult" into a number. Genera holding two or more species the camera can name: **565** across
all groups, **258** of them insects, 783 species. By Danish records:

| | of insect records in ambiguous genera |
|---|---|
| top 10 genera | 44% |
| top 25 | 62% |
| **top 50** | **77%** |
| top 100 | 92% |

Fifty couplets to be genuinely useful, not fourteen thousand. His wasp is a three-way *Vespula*
and a three-way *Dolichovespula*.

**And some of the content was already in a file we fetch and throw away.** The app ships
Wikipedia *intros* (§31, §87). The diagnostics are in the bodies:

> *V. germanica* — "unlike the common wasp, has three tiny black dots on the clypeus"
> *V. vulgaris* — "only one black mark on its clypeus, usually anchor or dagger-shaped"
> and then — "can sometimes appear broken… making it look extremely similar"

That third sentence is the argument for quoting rather than summarising. A hand-written couplet
loses the caveat. **`lifelist-characters`** now mines those sentences for the ambiguous genera:
**42 genera, 41 with quoted comparisons, 107 sentences, 20 with a derived view hint, 30 KB.**

**Three passes to get the extraction honest, each caught by reading the output.**

1. Free-text cues only: **14%** of species yielded anything.
2. Targeting Wikipedia's `== Similar species ==` section convention: far more, and full of
   junk — *"the upper wing-coverts are brownish-black and similar to the outer primaries"* is a
   true sentence about one thrush and no help at all in telling it from another.
3. Requiring a real comparison even inside that section, where "real" means a comparative verb
   or a **parenthesised binomial** — Wikipedia's own convention for naming the other animal.
   The obvious regex for a binomial, `[A-Z][a-z]+ [a-z]+`, also matches "The upper", which is
   exactly how the junk survived pass two.

**The update is a likelihood, never a mask** — the rule the geo prior earned (§4A.4), and it
binds harder here. Wikipedia says the *vulgaris* clypeus mark can appear broken, so somebody
answering honestly may still be holding one. Each option carries a `reliability` (0.85 for this
one, below the 0.92 default, because the source says so); a contradicted species is multiplied
by 0.06 and never zeroed. **A species the character does not mention is left exactly alone** —
silence is not contradiction, and the alternative quietly deletes every candidate no key covers.
Two answers take a 50/50 past 0.99 without ever reaching certainty. Pinned by tests in both
languages.

**The design decision that came from his reply**, which was better than my question: *"I want
both 'photograph the face' and an interactive key if I'm working on older photos or something I
can't photograph."* So the app asks **which** to offer by whether the animal might still be
there:

- From the camera a moment ago → *"If it is still there, photograph the face, from the front."*
  Multi-photo fusion already exists (§3.2), and **a picture is evidence where a memory is a
  guess wearing evidence's clothes**.
- From the camera roll, or revisited later → the question, because asking is all that is left
  and a weak answer beats none.

One boolean, `fromCamera`, set where the photographs enter. That distinction is the feature.

**What this is not, and the bar it has to clear.** Every other failure in this app degrades to
"I am not sure". This one would degrade to *lying* — a confident wrong identification, the one
output the whole project exists to avoid. So: every sentence is quoted, every claim names its
URL on screen, every caveat the source gives is shown rather than swallowed, and the single
structured question that ships was hand-checked against a page that was actually read. Nothing
here is written from memory. **A character I wrote myself is an error nobody can trace.**

**A design mistake worth naming**, found while sharpening the extraction: the cache holds the
*extracted sentences* rather than the articles they came from, so improving the rule would mean
re-fetching 256 pages from an API that throttles. Re-filtering on the way out is exact here only
because every later rule narrowed the first. **A cache should hold the input**, so the thing it
makes can be improved without asking the network again — the same shape as §89's resumable job
whose cache was also its output.

**Still to do**, and stated rather than implied: one genus has a structured question. The other
41 have quoted prose and no question, and 20 have a view hint. Turning prose into questions is
judgement, not extraction, and it is the part I would want checked by somebody who knows the
group before it ships as an answer.

---

## 96. Thirty-eight genera of birds — 29 Sep 2026

*"The latest APK doesn't appear any different."*

It wouldn't. v0.20.0 built and shipped correctly, and §95's narrowing is real, but I pointed it
at the wrong forty-two genera. Of the guides that shipped, **38 of 42 were birds** — *Larus*,
*Turdus*, *Anas*, *Anser*, *Cygnus*, *Sylvia*, *Falco* — and the camera already names birds to
species. Two were insects. The feature was invisible because it had almost nothing to fire on.

**The mistake is in the ranking, and it is one I had already measured past.** I ordered the
ambiguous genera by *Danish occurrence records* and took the global top 60. But Danish
occurrence records measure **recording effort**, and recording effort in Denmark is
birdwatchers submitting checklists — 1.5 million *Larus* records against 112,215 for *Pieris*.
That number has almost nothing to do with **what gets photographed and cannot be identified**,
which is the only thing this feature is about. §95 even contains the right table, insects only,
and I then ran the tool against the wrong population.

The same error in one sentence: *a proxy that was right for one question was reused for a
different one without rechecking that it still measured the thing.* §91 was the same shape —
BirdNET-Analyzer's floor, right for batch analysis, wrong for a live screen.

**Fixed by selecting rather than re-ranking.** `--group` fetches within a clade, and the guides
are now built from **everything cached** rather than only the current run's selection, so a
second run adds to the file instead of replacing it. Run for Insecta:

| | before | after |
|---|---|---|
| guides | 42 | **82** |
| insect genera | 2 | **42** |
| bird genera | 38 | 38 |
| with a view hint | 20 | 44 |

The insect list is now the things people actually photograph and cannot name: *Bombus*,
*Andrena*, *Eristalis*, *Vespula*, *Coccinella*, the darters and hawkers — *Sympetrum*,
*Aeshna*, *Libellula*, *Ischnura*, *Coenagrion* — and thirty genera of moths and butterflies.
56 KB.

**And the discoverability lesson, for the third time.** §88 was a denominator behind a
numerator; §94 was a diagnostic that only fired on success; this is a feature aimed at the
species the model already gets right. Each time the code was correct and the thing was
unreachable, and each time it took Stefan saying *"it doesn't appear any different"* to find
out. **Shipping is not the same as being reachable, and I keep needing to be told.**

---

---

## 97. The list was the least protected thing in the app — 26 Dec 2026

A four-part review of the whole app (look, flows, code, sound). What follows is what was wrong
with the *record*; the redesign is a separate conversation.

**It could lose everything.** `load()` turned any read or parse failure into an empty list, and
the next sighting was then written over the file. Three threads could each load, change and save
their own copy. `renameTo`'s false was ignored, so a full disk said "Added". And 484 MB of models
sat in `filesDir` beside the list, over Google backup's 25 MB limit, so `allowBackup` had very
probably never backed up anything. There was no export at all.

Now: one `RecordStore` per process and one locked `change`; write, flush, atomic move, or an
honest failure; the previous version and fourteen days' copies kept; a damaged file set aside
and recovered from; models in `noBackupFilesDir`; **Back up my list** writes a zip of the list,
its files and a CSV, and **Restore** adds what is missing without touching what is there.

**Gallery photographs lied about when and where.** `observedAt` was always *now*. And §46 and §56
both claimed to have fixed the coordinates: neither did. The photo picker strips them whatever
permissions are held, and `setRequireOriginal` on a picker URI throws — inside a `runCatching`
that called it "no location", after which the phone's own position was used. The picker now takes
an extra asking for the location (Android 13+, SDK extension 23), which the user can refuse. A
gallery photograph with no position gets none.

| a gallery photo that | was filed | is filed |
|---|---|---|
| knows its date | today | that date |
| has no date | today | today, and says so |
| has no location | wherever the phone is | nowhere |
| follows a located one after "Start over" | at the previous sighting | on its own evidence |

**Names.** The list was read against the camera's tree only. 180 species on Denmark's list are in
the audio tree and not the camera's, Common Buzzard and Hooded Crow among them, and were shown
as "Not in this model"; 11,170 of 14,541 could not be added by name. `Names.merge` makes one tree
of all three. With no identification, "Keep without a name" was a disabled button; it now asks
for the name.

**Reference recordings: our bug, blamed on the archive.** The clip is written to `<id>.opus.tmp`
and ffmpeg picks a container by extension, so *every* conversion failed. The log printed twenty
failures cut to ninety characters, most of them genuine 503s, and §77 read those and concluded
"xeno-canto refusing us". The tests only used `out.opus`. Fixing it exposed a second: a recording
quieter than the silence threshold was trimmed to a 137-byte file and counted as a success. The
731 clips are now in `shared/audio/`.

**The blue tit (§94) is still unexplained**, and the diagnostic for it could not have worked: it
saved to private storage and printed its own template. It is now a share sheet with a page of
notes — source, rate, microphone, whether Android had silenced the app, audio time against clock
time. One clue from off the phone: low-passed at 4 kHz, a clean blue tit drops from 0.92 to 0.01,
while gain, rumble, clicks and dropouts barely move it. That is what a headset microphone does.
It is a hypothesis. A shared recording would settle it.

**What has been tested and what has not.** `WholeAppTest` launches the real app on the JVM, for
the first time. The microphone, the picker's location choice, the Drive end of a backup and the
model on a real heap still need the phone.

## §98 — The tree is the home screen, and two answers that were not answers (27 Dec 2026)

**The redesign.** Four reviews, a clickable preview, two agents trying every scenario in it, then this.
Home is all life in Denmark in thirteen drawers with your last finds above it and Photo, Sound
and Name always at the bottom. Six screens and nine sheets became one stack of pages (`Place`),
so Back means one thing everywhere. No app we read about opens on a tree; this is a bet on how
its owner uses it, not an industry norm.

**Bug: an invented answer.** If the photo model failed to open, the result screen showed a
`Demo` butterfly under the person's own photograph, with a percentage. §36 fixed the same class
of mistake on the list and left it on the result. `Demo` is now deleted. `WholeAppTest` picks a
photograph in a build with no model and asserts that no name and no percentage appears.

**Bug: "narrow it down" did nothing.** `Characters.narrow` was written, tested, and pinned to
Python by a golden file, and the app never called it. A green parity test says two functions
agree; it does not say anybody uses them. `judge()` now folds the answers in, always from the
model's own numbers, and the outcome is recorded as yours with the model's word beside it.

**Search.** "seven" found nothing until a space was typed. The preview turned number words into
digits, so "seven" became "7", which was one letter long and too short to search. `Finder` turns
digits into words instead, matches from the second letter, and forgives spelling only when
nothing matches as typed. Tested on every prefix, against every name the app ships.

**Names.** 11,547 of 14,541 species had no Danish name, *solsort* included. GBIF's vernacular
names take that to 4,631 (`training/tools/build_names.py` → `shared/model/names.json`). Danish
names GBIF does not hold for common or poisonous species are written in by hand there, and so
are about 150 British family names: the source calls Asparagaceae "Agave".

**Nothing is lost by leaving.** A photograph is on disk as "not kept yet" before the model sees
it. Drafts and deleted sightings live in two files of their own; the list's own file gains one
optional field, `reason`, and nothing else about it changed.

**Not tested here.** The photo and sound models, a camera and a microphone. `judge()` is tested
with made-up numbers over the real taxonomy. The path from a real photograph to a real answer has
not been run since this change.

---

## 99. A bird that got away (27 Dec 2026)

"What do I do if I see a bird that I can't record or photograph?" There was a page of the eighty
most recorded birds. Now: which shape, about how big, and then photographs in order of how often
Danes record each species around that month.

**An answer reorders and never removes.** Every clue is a multiplier with a floor under it.
Somebody who calls a hoverfly a wasp still finds it in the first twenty.

**Does it help?** 300 sightings per group, drawn the way Danes report them, with the right shape
and month. How often the species is in the first twenty photographs:

| | every answer right | size one step out |
|---|---|---|
| Birds | 100% | 99% |
| Arachnids | 96% | 91% |
| Insects | 70% | 64% |

These assume the right shape, which real people will not always give, so they are a ceiling. No
person has been measured. Pinned loosely by `CluesTest`.

**Where the clues come from.** Months: GBIF's Danish records (`tools/build_clues.py`), gathered by
splitting the tree, because one facet query stops at about 1,200 species *without saying so*; the
first file had 2,488 species in it and looked finished. Bird weight: AVONET, CC BY 4.0. Arthropod
body length: Bonte et al. 2025, **CC BY-NC 4.0**, which is fine for a free app and would not be
for a sold one. 2,716 species have a length; one without is neither helped nor hidden. Outlines:
PhyloPic, credited under the shapes. Which family goes under which outline is ours, by hand
(`tools/build_outlines.py`), and wants a naturalist's eye.

**Colour is not asked.** No source has it for these species. It would have to be read off
photographs and checked.

**Bug: the Long-tailed Tit was not on the Danish list.** Nor the Wall Brown, nor ten others. Seven
are marked DOUBTFUL in GBIF's backbone, which `wanted` took as a reason to drop them; five are in
the national register under a name its clauses do not connect. Found by checking that every family
an outline names exists. The camera could name them all along, so they could be logged, but had no
page in the tree and counted for nothing. Checked against both models' species, so a species
neither model knows could still be missing. `VOUCHED` keeps them through a rebuild.

**A full rebuild of the list does not run today.** GBIF refuses facet offsets past about 10,000,
and arter.dk's download answered with an empty archive. `tools/add_vouched.py` adds the twelve.

**Drawers.** Some groups on the home page opened in place and some went to a page, by whether they
had parts. They all go to a page now, and the parts are listed there.

---

## 100. The data leaves the app (27 Dec 2026)

"Then just update the app instead of an 800+ mb APK each time." v0.23.0 was 860 MB: 503 MB of
models, 215 MB of photographs, 16 MB of recordings, 55 MB of code for processors this has never
been put on, and the app.

**They had not changed.** The models in v0.21, v0.22 and v0.23 have the same checksums. Every
release sent the same 734 MB again.

**And the models were on the phone twice**, once in the APK and once unpacked beside it, because
ONNX Runtime wants a file. About 500 MB comes back.

Now four packs, fetched once from inside the app. The two zips are read as they are, never
unpacked. The first set is cut from v0.23.0 itself (`tools/build_packs.py --apk`), so the models
are byte for byte what a phone already unpacked: updating checks those, keeps them, and fetches
233 MB rather than 736.

**What stops the wrong data being used.** `packs.json` is inside the app and gives size and
SHA-256. A file gets its real name only after its checksum is right. A pack this version does not
name is deleted. `test_packs.py` ties each pack to the committed files it is made from.

**Dropped connections.** What arrived is kept and the rest asked for. `DownloadTest` does this to a
real server that hangs up, restarts from zero, corrupts a byte, and disappears.

**Without the data** the list, the tree, the search and the outlines all work, and a photograph
taken is kept to be named later.

**Not tested here:** a phone doing it. Android's own HTTP client, the installer prompt, and how
long checking 503 MB takes on a Pixel are unseen. `packs.yml`'s from-source half is the old
release recipe moved over, and has not run in its new place.

---

## 101. After using it (27 Dec 2026)

**Two ways to type a name, and none in plain sight to describe one.** "Name" at the bottom opened
the same search as the box at the top. It is now "Describe", straight to the shapes.

**A picture and a name is not enough to decide on.** Tapping a species in the shape search opens
its whole page, with "Add to life list" and "Not sure. Add it as crows, magpies and jays". Back
returns to the pictures. "Keep" is "add" everywhere it meant the list.

**Not a synonym.** "seve" brings up *Coccinella septempunctata* (7-plettet mariehøne, 7,668 Danish
records) and *Hippodamia septemmaculata* (7-prikket mariehøne, 13). Two accepted species, and GBIF
gives "Syvprikket mariehøne" for both. Search rows now show the record count beside a Danish name.
The rose underneath was there for "Seven-sisters Rose", which no row said; now it does.

**The strip was in the sheets too.** A sheet is its own window with its own contrast film.

**`packs.yml` published the data and then failed.** GitHub signs download links for GET, so asking
with HEAD gets a 401. `check_packs.py` now fetches one byte.

---

## 102. Fewer words (28 Dec 2026)

"There is a lot of helper text in the app that seems superfluous and also makes the app feel more AI
than it needs to." Every string was read and about forty went: what the camera can name, what a mark
on a bar means, that a photograph is safe, that changes save themselves, how to phrase a search.

Kept: errors that say what to do, the size of a download, that a backup leaves out what is not added,
"Body length, actual size" (the bars cannot be answered without it), and credits. BirdNET's moved
from every row of the listening screen to Settings.

---

## 103. A map after all (28 Dec 2026)

"I am adding some stuff from memory. I know the date will be wrong but at least I can get the
approximate location. I would also like to view all of my sightings on a map." §35 said what it
would be if it came back, and it is that, downloaded rather than streamed.

**Two files**, cut from the Protomaps build of 28 December: Denmark to zoom 12 (133 MB) and the world
to zoom 5 (15 MB), so a sighting in Cape Town has a coastline under it. Zoom 13 would have been
262 MB; "approximate" does not need it. The same day cut twice is the same bytes, so `packs.yml`
makes them itself and publishes only if they match. Protomaps keeps a day for about a week.

**A place you give is yours.** `LocationSource.YOU` is never replaced by the phone or by a photograph
added later. Moving the pin clears the old name, which belonged to the old spot.

**Pins that share a spot are listed.** The phone's position is only good to a kilometre or two and
many sightings have the very same one, so zooming would never part them.

**The library** wanted precise location and wifi state; both are taken out of the manifest. The OpenGL
build, not the default Vulkan one, as the longer proven of the two.

**Tested on Android**, for the first time in this project: an emulator with no KVM, which takes three
minutes to boot and half a minute a page.

    ANDROID_I_WANT_MY_TCG=yes emulator -avd t64 -accel off -no-window -gpu swangle_indirect

With `-gpu swiftshader_indirect` every label on the map is missing and nothing says why. That is the
emulator. Opened, zoomed, listed, moved a pin and saved it. Not tested: looking a place up by name,
because the emulator has no geocoder; and speed on a phone.

**"You named it." is gone** except where the app had thought otherwise.

---

## Open questions

1. **Inference backend.** Accept the CPU-EP-first proposal in §1 above, or hold NNAPI as the
   default until benchmarked on your actual Pixel 6a?
2. **Backbone checkpoint.** Spend one Colab session comparing `bioclip` against
   `bioclip-vit-b-16-inat-only` before committing?
3. ~~**Genus-level leaves.**~~ **Decided 18 Aug 2026: yes.** See §16.
4. **The 1.5 s budget.** If an INT8 ViT-B/16 on CPU misses it on a Tensor G1, which gives —
   the budget, the resolution, or the backbone?
5. ~~**What a lone audio detection should claim (§60).**~~ **Decided 9 Sep 2026: the absent
   outcome.** The confusion set gets an implicit "none of these" member carrying the product of
   the complements, handed to the rollup as reserved mass. A lone detection is then worth exactly
   its own score, and audio comes under the same certainty dial as the camera. See §60.
6. **The confusion-set margin** (BUILD.md §3.3, still open). It defaults to 0.5 and was never
   fitted against Danish recordings. Flagged rather than guessed since the plan was written; it
   wants real audio, which is the next slice.
