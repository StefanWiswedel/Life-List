"""Fetch the reference recordings and cut each to a listenable clip — build plan §3.6.

    lifelist-reference-audio --index shared/model/reference_audio.json \\
        --out shared/audio -v

The sibling of `lifelist-reference-photos`, and it runs in the same place for the same reason:
the index is committed and small, the bytes belong to the archive, and every one carries its
recordist into the app.

**Run by hand, not by a release** (§97). The clips live in `shared/audio/`, so a build copies
them and xeno-canto is asked once rather than 731 times per version. Run this again after
`lifelist-recordings` changes the index; clips already there are not fetched again.

Ten seconds of Opus at 24 kbit is about 30 KB, so seven hundred of them are 21 MB — the same
order as the 3,462 photographs already bundled, for something the app currently cannot do.
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import time
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Any

from ._common import LOG, setup_logging, shared_model

USER_AGENT = "LifeList/0.10 (https://github.com/StefanWiswedel/Life-List)"
CLIP_SECONDS = 10
ATTEMPTS = 5
# A header and a third of a second. Some calls really are that short; an empty file is 137.
SMALLEST_CLIP = 1000
TRIM = "silenceremove=start_periods=1:start_threshold=-45dB:start_duration=0.1"


def credit_line(entry: dict[str, Any]) -> str:
    """What the credits screen prints. Attribution is the licence, not a courtesy."""
    who = str(entry.get("recordist") or "").strip() or "unknown"
    return f"{who} · xeno-canto XC{entry.get('xc_id')}, shortened"


def ffmpeg_argv(
    source: Path, destination: Path, seconds: int = CLIP_SECONDS, trim: bool = True
) -> list[str]:
    """Trim the quiet start, take [seconds], encode mono Opus.

    The leading silence matters: xeno-canto recordings often open with a few seconds of wind
    before the bird, and a ten-second clip that is eight seconds of nothing is a clip nobody
    plays twice. `silenceremove` cuts only the *leading* run, so a natural pause between two
    phrases of a song survives.

    Mono at 24 kbit because this is a bird at arm's length on a phone speaker, and because the
    alternative is a bundle four times the size for a difference nobody can hear there.
    """
    return [
        "ffmpeg", "-v", "error", "-y",
        "-i", str(source),
        *(["-af", TRIM] if trim else []),
        "-t", str(seconds),
        "-ac", "1", "-c:a", "libopus", "-b:a", "24k",
        # Said, not inferred. The clip is written to `<id>.opus.tmp` and moved into place, and
        # ffmpeg picks a container from the extension: `.tmp` is not one, so every clip of
        # every release failed here, and the build blamed xeno-canto for it (§97).
        "-f", "opus",
        str(destination),
    ]


def wait_before_retry(status: int, retry_after: str | None, attempt: int) -> float | None:
    """How long to hold off after a refusal, or None if asking again is pointless.

    xeno-canto answers 503 when it is asked too quickly. It is a volunteer archive: the answer
    to that is to slow down, for as long as it says, and not to ask harder.
    """
    if status not in (429, 503) or attempt >= ATTEMPTS - 1:
        return None
    try:
        asked = float(retry_after or 0)
    except ValueError:  # an HTTP date rather than a number of seconds
        asked = 0.0
    return min(max(asked, 5.0 * 2**attempt), 120.0)


def convert(source: Path, destination: Path, seconds: int = CLIP_SECONDS) -> None:
    """Cut one clip, or raise with what ffmpeg actually said.

    A recording quieter than the silence threshold from end to end is trimmed to *nothing*, and
    ffmpeg calls that a success: a 137-byte file, a play button and no cricket. So a clip that
    comes out empty is cut again without the trim.
    """
    for trim in (True, False):
        done = subprocess.run(
            ffmpeg_argv(source, destination, seconds, trim=trim),
            capture_output=True, text=True, errors="replace", check=False,
        )
        if done.returncode != 0:
            destination.unlink(missing_ok=True)
            raise RuntimeError(f"ffmpeg: {done.stderr.strip()[:200] or done.returncode}")
        if destination.stat().st_size >= SMALLEST_CLIP:
            return
    destination.unlink(missing_ok=True)
    raise RuntimeError("ffmpeg: the clip came out empty")


def poor_yield(fetched: int, wanted: int, minimum: float) -> bool:
    """Is this few enough clips to mean something is wrong rather than something is missing?"""
    if minimum <= 0 or wanted <= 0:
        return False
    return fetched < minimum * wanted


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--index", type=Path, default=shared_model("reference_audio.json"))
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--workers", type=int, default=2)
    parser.add_argument("--seconds", type=int, default=CLIP_SECONDS)
    parser.add_argument("--limit", type=int, default=None)
    parser.add_argument(
        "--min-yield",
        type=float,
        default=0.5,
        help=(
            "fail if fewer than this fraction of the index produced a clip. "
            "0 restores the old behaviour of always succeeding."
        ),
    )
    parser.add_argument("-v", "--verbose", action="store_true")
    return parser


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    setup_logging(args.verbose)

    if not args.index.exists():
        LOG.error("%s not found — run lifelist-recordings first", args.index)
        return 1
    entries = json.loads(args.index.read_text(encoding="utf-8"))
    if args.limit:
        entries = entries[: args.limit]

    args.out.mkdir(parents=True, exist_ok=True)
    import requests
    from requests.adapters import HTTPAdapter

    session = requests.Session()
    session.mount("https://", HTTPAdapter(pool_connections=args.workers, pool_maxsize=args.workers))

    failures: list[tuple[int, str]] = []
    started = time.time()

    def fetch(entry: dict[str, Any]) -> None:
        taxon_id = int(entry["taxon_id"])
        destination = args.out / f"{taxon_id}.opus"
        if destination.exists() and destination.stat().st_size > 0:
            return
        source = args.out / f"{taxon_id}.download"
        try:
            for attempt in range(ATTEMPTS):
                response = session.get(
                    str(entry["url"]), headers={"User-Agent": USER_AGENT}, timeout=120
                )
                hold = wait_before_retry(
                    response.status_code, response.headers.get("Retry-After"), attempt
                )
                if hold is None:
                    break
                time.sleep(hold)
            response.raise_for_status()
            source.write_bytes(response.content)
            temporary = destination.with_suffix(".opus.tmp")
            convert(source, temporary, args.seconds)
            temporary.rename(destination)
        except Exception as exc:  # noqa: BLE001 — one dead recording is not a failed build
            failures.append((taxon_id, f"{type(exc).__name__}: {exc}"[:240]))
        finally:
            source.unlink(missing_ok=True)

    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        list(pool.map(fetch, entries))

    credits = {
        str(entry["taxon_id"]): {
            "credit": credit_line(entry),
            "licence": str(entry.get("licence") or ""),
            "url": f"https://xeno-canto.org/{entry.get('xc_id')}",
        }
        for entry in entries
        if (args.out / f"{int(entry['taxon_id'])}.opus").exists()
    }
    (args.out / "credits.json").write_text(json.dumps(credits, indent=1) + "\n", encoding="utf-8")

    total = sum(p.stat().st_size for p in args.out.glob("*.opus"))
    LOG.info(
        "%d clips, %.1f MB, in %.0f s — %d failed",
        len(credits), total / 1e6, time.time() - started, len(failures),
    )
    # The kinds first. Twenty lines of the same 503 hid that a third of the failures were ours.
    kinds = Counter(
        "ffmpeg" if "ffmpeg" in why else next(iter(re.findall(r"\b[45]\d\d\b", why)), "other")
        for _, why in failures
    )
    if kinds:
        LOG.warning("failures by kind: %s", dict(kinds.most_common()))
    for taxon_id, reason in failures[:20]:
        LOG.warning("  [%d] %s", taxon_id, reason)

    # A tolerant fetcher that exits 0 having downloaded nothing is how a release ships with
    # the whole comparison missing and nobody notices: `credits.json` is written empty, the
    # app finds no clip for any species, and the button simply never appears. One dead
    # recording must not fail a build; an archive that has stopped answering must.
    if poor_yield(len(credits), len(entries), args.min_yield):
        LOG.error(
            "only %d of %d clips — below the %.0f%% this build requires. "
            "The archive is refusing us, not missing a few recordings.",
            len(credits), len(entries), args.min_yield * 100,
        )
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
