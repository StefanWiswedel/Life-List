"""The look of the map: `app/src/main/assets/map-style.json`.

    python3 tools/build_map_style.py

Quiet greys and greens, so the coloured pins are what is seen. Two sources: Denmark in detail,
over a coarse world that is stretched as far as anybody zooms, so a sighting in Cape Town still
has a coastline. `{map}` and `{world}` are filled in by the app with where the files are.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "assets"
FONT = ["Noto"]
WATER, LAND, GREEN, WOOD, TOWN = "#C3DAE8", "#F4F4F0", "#DCE8CF", "#CADDB9", "#E9E8E4"


#: Danish first, because it is what the signs say. Then English, because a label in letters the
#: app has no font for can hold up every other label on its tile.
NAME = ["coalesce", ["get", "name:da"], ["get", "name:en"], ["get", "name"]]


def by_zoom(*stops: float) -> list:
    return ["interpolate", ["exponential", 1.6], ["zoom"], *stops]


def kind(*kinds: str) -> list:
    return ["in", ["get", "kind"], ["literal", list(kinds)]]


def fill(name: str, layer: str, colour: str, keep: list | None = None, **more: object) -> dict:
    polygon = ["==", ["geometry-type"], "Polygon"]
    return {"id": name, "type": "fill", "source-layer": layer, "paint": {"fill-color": colour},
            "filter": ["all", polygon, keep] if keep else polygon, **more}


def road(name: str, keep: list, colour: str, width: list, **more: object) -> dict:
    return {"id": name, "type": "line", "source-layer": "roads", "filter": keep,
            "layout": {"line-cap": "round", "line-join": "round"},
            "paint": {"line-color": colour, "line-width": width}, **more}


def label(name: str, layer: str, keep: list, size: object, colour: str, **more: object) -> dict:
    return {
        "id": name, "type": "symbol", "source-layer": layer, "filter": keep,
        "layout": {"text-field": NAME,
                   "text-font": FONT, "text-size": size, "text-max-width": 8, "text-padding": 6},
        "paint": {"text-color": colour, "text-halo-color": "#FFFFFF", "text-halo-width": 1.4},
        **more,
    }


def ground() -> list[dict]:
    return [
        fill("earth", "earth", LAND),
        fill("town", "landuse", TOWN, kind(
            "residential", "industrial", "commercial", "urban_area")),
        fill("green", "landuse", GREEN, kind(
            "park", "nature_reserve", "grass", "meadow", "scrub", "grassland", "heath", "wetland",
            "golf_course", "cemetery", "recreation_ground", "national_park", "protected_area")),
        fill("wood", "landuse", WOOD, kind("wood", "forest")),
        fill("water", "water", WATER),
        {"id": "stream", "type": "line", "source-layer": "water", "minzoom": 9,
         "filter": ["==", ["geometry-type"], "LineString"],
         "paint": {"line-color": WATER, "line-width": by_zoom(9, 0.5, 16, 4)}},
    ]


def border() -> dict:
    return {"id": "border", "type": "line", "source-layer": "boundaries",
            "filter": ["==", ["get", "kind"], "country"],
            "paint": {"line-color": "#A9A9A9", "line-width": 1, "line-dasharray": [3, 2]}}


def denmark() -> list[dict]:
    towns = ["all", ["==", ["get", "kind"], "locality"]]
    return [
        *ground(),
        road("path", kind("path"), "#CFCBC0", by_zoom(11, 0.4, 16, 2), minzoom=11),
        road("minor", kind("minor_road", "other"), "#FFFFFF", by_zoom(10, 0.5, 16, 9), minzoom=10),
        road("major-edge", kind("major_road", "highway"), "#D3D0C8", by_zoom(6, 0.8, 16, 17)),
        road("major", kind("major_road", "highway"), "#FFFFFF", by_zoom(6, 0.4, 16, 14)),
        {**road("rail", kind("rail"), "#BDBDBD", by_zoom(9, 0.4, 16, 1.6)), "minzoom": 9},
        border(),
        label("water-name", "water", ["==", ["geometry-type"], "Point"], 11, "#4F7C96", minzoom=7),
        label("park-name", "pois", kind("park", "nature_reserve", "forest", "national_park",
                                        "beach", "garden", "wood"), 11, "#41683A", minzoom=10),
        label("quarter", "places", kind("neighbourhood", "macrohood"), 12, "#5B636B", minzoom=11),
        label("town-name", "places", towns, by_zoom(5, 11, 12, 16), "#15181C"),
    ]


def world() -> list[dict]:
    rows = [*ground(), border(),
            label("name", "places", kind("country", "locality"), by_zoom(2, 10, 8, 15), "#15181C")]
    out = []
    for row in rows:
        if row["id"] == "stream":
            continue
        row = {**row, "id": f"world-{row['id']}"}
        if row["type"] == "symbol":
            row["layout"] = {**row["layout"], "text-field": ["get", "name:en"]}
            row["filter"] = ["all", ["has", "name:en"], row["filter"]]
        out.append(row)
    return out


def main() -> int:
    style = {
        "version": 8,
        "name": "Life List",
        "glyphs": "asset://glyphs/{fontstack}/{range}.pbf",
        "sources": {
            "world": {"type": "vector", "url": "pmtiles://{world}"},
            "denmark": {"type": "vector", "url": "pmtiles://{map}"},
        },
        "layers": [
            {"id": "sea", "type": "background", "paint": {"background-color": WATER}},
            *({**row, "source": "world"} for row in world()),
            *({**row, "source": "denmark"} for row in denmark()),
        ],
    }
    (ASSETS / "map-style.json").write_text(json.dumps(style, indent=1) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
