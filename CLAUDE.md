# Working on Life List

Orientation for a Claude session picking this repo up cold.

## What this is

Offline-first Android app that identifies organisms from photos and sound, and answers **at the
deepest rank it can defend** rather than always at species. Denmark-scoped, on-device inference.

The taxonomic rollup is the product — but **[corrected 18 Aug 2026]** the wedge is narrower than
this file used to claim. Seek *does* fall back ("a member of the family Katydids"). What no
competitor does is tell you how sure it is about the rank it returned, show what it was choosing
between, or let you set how much certainty you want first. See VERIFICATION.md §18.

**[sharpened 18 Aug 2026]** Sharper still, and this is the one to hold on to: Seek's fallback is
presentational — it will tell you it is a katydid and then refuse to *save* the record, because
its model has a species field. Ours stores the returned node at whatever rank it was. That is a
data-model difference, not a screen difference, and it is why the genus-as-leaf work matters.

When trading off, trade in favour of a record being keepable at the rank the evidence supported.

## Read in this order

1. `BUILD.md` — the plan. Supersedes the original brief. Departures marked `[changed]`,
   `[added]`, `[decided]`, `[open]`.
2. `VERIFICATION.md` — claims that were checked, and the ones that were wrong.
3. `shared/taxonomy-spec.md` — the algorithm, in enough detail to reimplement.

## State

| | |
|---|---|
| contracts + spec | done |
| `training/` — rollup, fusion, audio, splits, names, GBIF, iNat, stages 1–2 | done, 239 tests |
| `core/` — Kotlin rollup + golden parity test | **compiles; 5 parity tests pass** (17 Aug 2026) |
| Gradle wrapper | added 17 Aug 2026 — it had never been committed, so CI had never run |
| stage 3 (`lifelist-embed`) | written, resumable, run against real BioCLIP + S3 |
| stage 4 (`lifelist-train`) | **has a builder now** — `--compare` fits a head per threshold from one embedding set (§42) |
| stage 6 (`export.py`) | written; **one 350 MB fp32 file, pixels → logits**, §21–22 |
| stage 5 (eval) | `evaluation.py` — per-group table and a threshold sweep (§41) |
| iNat→GBIF bridge | `lifelist-bridge` → `shared/model/taxon_bridge.json`; stage 4 needs no dumps (§42) |
| `app/` — Android | **home is the tree**: thirteen groups, your last finds above, Photo / Sound / Describe below (§98) |
| getting about | one stack of `Place`s; Back is always the last page, at the same spot in it (§98) |
| not added yet | a photograph is saved as a draft before the model sees it; deleted sightings last 30 days (§98) |
| looking a name up | `Finder` — English, Danish, Latin, from the second letter, forgiving (§98) |
| seen, not photographed | shape, then size, then photographs likeliest for the month: `Clues`, `LookalikeScreens.kt`. **An answer reorders and never removes** (§99) |
| Danish names | **9,917 of 14,553 species**, `shared/model/names.json`, shown on the species page (§98) |
| screens | rendered on the JVM by Paparazzi — `./gradlew :app:recordPaparazziDebug` (§33) |
| records | editable: settle the species later, add photos, place names, camera roll (§34) |
| adding by hand | a species you identified yourself, no photo and no model — `unaided`, and it still counts (§79) |
| common names | **3,253 of 3,482 species** have one; the other 229 have none anywhere (§28, §71) |
| multi-photo | fused via §3.2; **four zooms per photo, most confident wins** (§29, §53, §54) |
| species info | **18,345 of 32,275 nodes** carry a bundled Wikipedia intro — the checklist folded in (§31, §50, §70, §87) |
| reference photos | iNaturalist's curated pick — **3,462 vision leaves and 790 audio ones** (§37, §50, §66); stands in for a record with no photo of yours, always marked (§78) |
| reference sound | xeno-canto, **731 of 795 species**, ten-second Opus clips, **committed in `shared/audio/`** (§69, §97) |
| the list itself | `RecordStore`: one instance, one locked `change`, fourteen days of copies, damaged files set aside, zip export and restore (§97) |
| one tree of names | `Names.merge` — camera, microphone and checklist in one tree. **For the list only, never for identifying** (§97) |
| the data | models, photographs, recordings, map: six files the app fetches once, 884 MB, named by size and SHA-256 in `app/src/main/assets/packs.json` (`Packs`, `Download`, §100) |
| new versions | asked of GitHub once a day, offered on the home screen, installed by Android (`Updates`, §100) |
| the map | every sighting, and a place for one by sliding the map under a pin: MapLibre over our own OpenStreetMap cut, offline (`MapCanvas`, `MapScreens`, `Atlas`, §103) |
| trying the real app here | an emulator does run, slowly, with no KVM: recipe in §103 |
| when and where | `Sighting.of` the photographs' own evidence. The phone's position is used only for a photo just taken (§97) |
| running the app without a phone | `WholeAppTest`, Robolectric (§97) |
| corrections | rename to any taxon, or retreat to a rank you trust; the model's answer is kept (§38, §40) |
| going deeper | when the answer stops above species: **photograph the face** if it may still be there, the question if not. Quoted, sourced, a likelihood never a mask (§95) |
| character data | `lifelist-characters` mines the Wikipedia bodies we already fetch — **82 genera, 42 of them insects**, 1 structured question so far (§95, §96) |
| coverage | **3,482 leaves, 676 Lepidoptera** at ≥20 observations (§44) — up from 2,294 and 468 |
| rarity | Red List badge, family progress, and **Danish recording effort per species** (§55, §72) |
| checklist | **14,553 Danish species in 1,593 families** — seen in GBIF *and* vouched for by Denmark's national register (§81, §89, §90) |
| what counts as Danish | two sources, no list: GBIF says what was seen, arter.dk says what lives here. Name, genus, synonym — three clauses (§90) |
| sanity-checking it | `lifelist-audit` → a page of the weakest rows first: genus-only, rarest at the top. Every vertebrate is vouched by name (§92) |
| index | families fullest first, species commonest first, the unfound shown and the un-nameable marked (§82) |
| which build | the version is at the bottom of Settings, because sideloading makes that unknowable otherwise (§88) |
| checklist photos | **12,462 of 14,553 species have one** (86%) — 500 px for the model's, 240 px for the rest (§83, §89) |
| the one network call | a species page upgrades its 240 px photo to 1024 px when online, and nothing waits for it (§85) |
| certainty | **the dial is an accuracy, not a probability** — one threshold per group (§58, §59) |
| audio | §4A in both languages with a golden fixture; **801 BirdNET classes crossed, 795 leaves** (§60–62) |
| what audio can name | **397 of 495 Danish birds**, 21 of 83 mammals, 8 of 16 amphibians, **24 of 5,409 insects** — measured, and not what this file used to claim (§93) |
| when nothing appears | the screen names the best classes below the floor, with three decimals — so "not sure" and "no class for it" stop looking the same (§93) |
| getting a recording out | **share the last minute** on the listening screen (§97). The app only ever saved a clip when it succeeded, and the bug to explain is the case where nothing happened (§94) |
| listening screen | a **live spectrogram** — ours, for eyes, never the model's (§74) |
| audio honesty | the score is shown even when refused, coloured against its bar; playback never feeds the mic (§75, §76) |
| what reaches the dial | detection floor **0.03**, measured — 0 of 801 classes fire on silence, hum or noise. It was 0.25 and quiet birds were invisible, not refused (§91) |
| release workflow | tag `v*` → GitHub Release with an APK of about 85 MB. Fails if a pack it names is not published |
| data workflow | `packs.yml` → a prerelease `data-N`. Run by hand after retraining, then commit the `packs.json` it leaves (§100) |

## Rules that have already earned their place

- **Nothing changes the list except `RecordStore.change`.** Use `edit(id) { … }`, not a record you
  read earlier: writing that back undoes whatever happened since. Check the Boolean and say so
  when it is false.
- **`runCatching { … }.getOrNull()` around a whole operation hides which part failed.** It hid the
  photo locations through two fixes, and a 90-character error hid the recordings for ten releases.

- **The spec is the contract.** Python (`training/`) and Kotlin (`core/`) must agree exactly.
  `shared/golden/golden_rollup.json` is the check; `training/tools/gen_golden.py --check` runs in
  CI so Python cannot drift out from under Kotlin unnoticed. Regenerating the fixture is a
  deliberate act that shows up in a diff.
- **A stand-in for missing data must never be reachable from code that reads real data.** The
  demo taxonomy exists so the *result* screen works before a model is bundled. It became a
  fallback on the list path and crashed the app on launch for anyone with a saved record
  (§36), and later put an invented answer under real photographs (§98). `Demo` is deleted. Do not
  bring it back.
- **A function with a golden test can still be one nobody calls.** `Characters.narrow` was (§98).
- **`node` throws, `nodeOrNull` does not.** Rollup output is looked up strictly; a *stored*
  taxon id is looked up tolerantly, because a life list outlives the model that made it.
- **Never guess a taxon.** Refusing to resolve an ambiguous name is correct; picking one silently
  is how a beetle gets filed as a plant. Homonyms and unmatched BirdNET classes get reported.
- **Priors are never masks.** The audio geo prior reweights inside a confusion set built from raw
  scores. Applying it earlier would erase a vagrant, which is the record most worth having.
- **Split by observation, never by photo.** Photos of one individual straddling train and
  validation inflates accuracy invisibly. `assert_no_observation_leakage` runs in the pipeline,
  not only in tests.
- **Count observations, not photos.** Ten photos of one beetle is one piece of evidence.
- **Assert external schemas, loudly.** The iNaturalist columns are undocumented. A wrong guess
  filters to zero rows and reads as a fact about Denmark rather than a bug in us.
- **Don't write code you cannot test.** Stages 4–6 are unwritten on purpose — untested logic in a
  stage that costs hours to re-run is the worst place to be wrong. Stage 3 is written because
  there is now somewhere to run it, and it follows the same rule: sharding, resume and failure
  handling are pure and tested; the fetcher and the encoder are injected.

- **A list with nothing missing from it proves nothing.** The Long-tailed Tit was off the
  checklist from the day it was built, on 119,000 Danish records, because GBIF marks the name DOUBTFUL. The
  species a rule must not lose are named in `checklist.VOUCHED` (§99).

- **An app and its data must not get out of step.** A model beside another model's taxonomy names
  everything wrongly and looks healthy. Change `head.npz`, the leaves, or a photo index and
  `test_packs.py` fails until new packs are cut (§100).

- **The screen does not explain itself.** Labels, facts, errors with something to do about them, and
  the credits licences ask for. No reassurance, no how-it-works, no tips (§102). The reasons go here.

## Environment constraints that shaped the above

A cloud sandbox wrote most of this and could not reach Maven Central, Google's Maven, the Gradle
distribution server, GBIF, iNaturalist, or S3. Hence: `core/` is pure Kotlin/JVM so CI can test
the rollup without the Android SDK; network access is confined to thin clients; all logic is pure
functions over already-fetched records. Keep that shape — it is why any of this is testable.

**[changed 17 Aug 2026]** A Cowork cloud session *can* reach all of those. Maven Central resolved,
`:core:test` ran, GBIF answered, and the iNaturalist bucket served 12.7 GB at ~65 MB/s. The
constraint that shaped this repo no longer binds. Keep the shape anyway — the reason it is worth
having was never the sandbox, it is that pure functions over fetched records are the only part of
a pipeline you can test in a second rather than an hour. Nothing here should be rewritten to
assume the network.

## Commands

```bash
cd training && pip install -e '.[dev]'
pytest tests -q
ruff check src tests tools
python tools/gen_golden.py --check

./gradlew :core:test          # rollup parity, no Android SDK needed
./gradlew :app:assembleDebug  # needs the Android SDK; ANDROID_HOME or local.properties
git tag v0.1.0 && git push --tags   # builds an APK and attaches it to a GitHub Release
```

## Where each stage runs

Stage 3 runs anywhere with bandwidth: measured at 6.4 photos/s on 2 weak cloud cores, so 4–6 h
on an 8-core laptop and less on a T4, where S3 rather than the model is the limit. Stages 1, 2,
4, 5, 6 run on the laptop — stage 1
better there, since free Colab disconnects near 90 minutes and it takes 30–90.

## Decided, don't relitigate

- Backbone: BioCLIP v1 ViT-B/16 default, **benchmark ViT-L/14 on the Pixel 9a** before committing.
  Report mean returned rank alongside top-1 — depth is what a better backbone buys.
- Audio: **BirdNET V3.0, pinned**. ONNX (one runtime), CC BY-SA.
  **[corrected 27 Sep 2026]** This line used to say it "covers insects and amphibians — the
  vision model's blind spot", which was the stated reason for choosing it and was never
  checked. Measured against the Danish list: the western-palearctic model can name **397 of
  495 birds, 21 of 83 mammals, 8 of 16 amphibians and 24 of 5,409 insects**. The full
  11,560-class model takes insects to 39. It is a bird model. See §93.
- Inference: **CPU execution provider**, tuned threads. NNAPI is deprecated as of Android 15.
- Preprocessing lives **inside the ONNX graph**, never reimplemented on the client: a bilinear
  resize instead of antialiased bicubic costs 8% of predictions (§22).
- Precision: **fp32, not int8** — measured at 196 ms/image on two weak cores, so the 1.5 s budget
  is not binding, and int8 changes ~6% of identifications (§21).
- UI: **English only**, with the Danish name shown on a species page and searchable everywhere (§98).
- Target: Pixel 9a (Tensor G4), minSdk 29, targetSdk 35.
- **The map is our own and offline** (§103, which replaces "no map inside the app"). MapLibre is held
  at 13.0.2, the last built for Kotlin 2.0. A new cut wants a new date in `shared/map/source.json`.
- **Genus is a trainable leaf** where genus-only observations support it, via a synthetic
  `Carabus sp.` child with a negative taxon id (spec §1.1a, VERIFICATION.md §16).

## Retraining

`lifelist-images --joined cache/stage2_joined` re-derives the manifest at a new threshold in two
minutes instead of re-streaming 12.7 GB. Stage 3 then embeds only the new photos: the sampling
is per taxon, so a lower threshold produces a strict superset and every existing shard is still
good (§41, checked).

## Next action

**The backlog lives in BUILD.md §6A**, in order and with the reasoning. Short version: per-group
thresholds, then the backbone comparison, then seasonality, then BirdNET. The map is done
(§103).

**Per-group thresholds are done** (§58, §59): fitted, shipped in `model_meta.json`, and read by
the app, which now asks "how sure do you want to be?" instead of showing a probability slider.
The same 95% costs an insect 0.70 and a bird 0.82, and four groups cannot reach it at all — the
sheet says so rather than promising it.

**Audio is written end to end and has never run on a phone** (§60–63). §4A in both languages
against `golden_audio.json`; the audio taxonomy and class map from `lifelist-birdnet`; the model
pinned by digest and fetched in CI by `lifelist-birdnet-model`; `Listener`, `Recorder`,
`WindowBuffer` and a listening screen. Verified off-device down to a real recording — a
Wikimedia robin identifies at 93% and, in a quieter window at 0.62, is honestly refused.

**Untested and unknowable from here:** the microphone, the permission flow, the 149 MB model on
a real heap, and whether a Pixel hears a blackbird. That wants a tagged build and a garden.

The backbone comparison (`bioclip` vs `bioclip-vit-b-16-inat-only`) is still the next non-audio
item. It costs a re-embed, 4–6 hours, so it wants a deliberate day.
