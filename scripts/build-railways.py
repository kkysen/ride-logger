#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.12"
# dependencies = ["osmium==4.3.2", "shapely==2.2.0"]
# ///
"""Build the Android map's physical track layer from local Geofabrik extracts.

`uv run scripts/build-railways.py new-york-latest.osm.pbf pennsylvania-latest.osm.pbf district-of-columbia-latest.osm.pbf`

The input files are from `https://download.geofabrik.de/north-america/us/`.
The checked-in extract uses the December 25, 2026 snapshots of New York and Pennsylvania,
and December 26, 2026 for the District of Columbia.
The resulting `railways.geojson` is © OpenStreetMap contributors, ODbL 1.0.
See `https://www.openstreetmap.org/copyright`.
"""

import argparse
import json
from collections import Counter, defaultdict
from itertools import batched, pairwise
from pathlib import Path
from typing import NamedTuple

from osmium import FileProcessor, osm
from osmium.filter import TagFilter
from shapely import LineString, clip_by_rect, get_parts

ASSET = Path(__file__).resolve().parents[1] / "android/app/src/main/assets/railways.geojson"
BOUNDS = {
    "ny": (-74.30, 40.45, -73.45, 41.10),
    "pa": (-75.50, 39.80, -74.94, 40.20),
    "dc": (-77.13, 38.78, -76.90, 39.00),
}
KINDS = ("subway", "rail", "light_rail", "tram")

type Point = tuple[float, float]
type Line = list[Point]
type Bounds = tuple[float, float, float, float]


class Track(NamedTuple):
    kind: str
    tunnel: bool
    service: bool


def read_ways(path: Path) -> list[tuple[Track, list[int]]]:
    ways = []
    source = FileProcessor(path, osm.WAY)
    for way in source.with_filter(TagFilter(*[("railway", kind) for kind in KINDS])):
        assert isinstance(way, osm.Way)
        tags = way.tags
        if any(
            tags.get(key) not in (None, "no")
            for key in (
                "abandoned",
                "disused",
                "construction",
                "proposed",
                "planned",
                "area",
            )
        ):
            continue
        if tags.get("service") == "display" or len(way.nodes) < 2:
            continue
        track = Track(
            tags["railway"],
            tags.get("tunnel") in ("yes", "building_passage") or tags.get("location") == "underground",
            tags.get("service") not in (None, "no")
            or tags.get("usage") in ("industrial", "military", "test"),
        )
        ways.append((track, [node.ref for node in way.nodes]))
    return ways


def read_nodes(path: Path, references: Counter[int]) -> dict[int, Point]:
    # A second pass keeps only rail coordinates in memory,
    # avoiding an index of every node in the state.
    source = FileProcessor(path, osm.NODE)
    nodes = {}
    # `IdFilter` indexes the entire OSM ID space and takes nearly 2 GiB for these extracts.
    for node in source:
        assert isinstance(node, osm.Node)
        if node.id in references:
            nodes[node.id] = (node.lon, node.lat)
    if len(nodes) != len(references):
        raise ValueError(f"{path} is missing {len(references) - len(nodes)} rail nodes")
    return nodes


def tracks(path: Path, bounds: Bounds) -> dict[Track, list[Line]]:
    ways = read_ways(path)
    references = Counter(ref for _, refs in ways for ref in refs)
    nodes = read_nodes(path, references)
    west, south, east, north = bounds
    groups: dict[Track, list[Line]] = defaultdict(list)
    for track, refs in ways:
        points = [nodes[ref] for ref in refs]
        xs, ys = zip(*points)
        if max(xs) < west or min(xs) > east or max(ys) < south or min(ys) > north:
            continue
        # Keep every switch and portal fixed by simplifying between shared nodes.
        cuts = [i for i, ref in enumerate(refs) if i in (0, len(refs) - 1) or references[ref] > 1]
        line: Line = []
        for start, end in pairwise(cuts):
            part = LineString(points[start : end + 1])
            # One degree spans at most 112 km, so this moves the line by at most 45 cm.
            simplified = part.simplify(0.000004, preserve_topology=False)
            line.extend(simplified.coords[1:] if line else simplified.coords)
        clipped = clip_by_rect(LineString(line), *bounds)
        for segment in get_parts(clipped):
            if isinstance(segment, LineString):
                rounded = [(round(x, 6), round(y, 6)) for x, y in segment.coords]
                if len(set(rounded)) > 1:
                    groups[track].append(rounded)
    if not groups:
        raise ValueError(f"No railways in {path} within {bounds}")
    return groups


def build(paths: dict[str, Path], output: Path) -> None:
    features = []
    for region, bounds in BOUNDS.items():
        groups = tracks(paths[region], bounds)
        for track, lines in sorted(groups.items()):
            # Keep each feature local and share properties across nearby ways.
            lines.sort(key=lambda line: (round(line[0][0], 2), line[0][1], line[0][0]))
            for batch in batched(lines, 32):
                features.append(
                    {
                        "type": "Feature",
                        "properties": track._asdict(),
                        "geometry": {"type": "MultiLineString", "coordinates": batch},
                    }
                )
        counts = Counter({key: len(lines) for key, lines in groups.items()})
        print(
            region, counts.total(), "ways,", sum(n for key, n in counts.items() if key.tunnel), "in tunnels"
        )
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open("w", encoding="utf-8") as asset:
        json.dump({"type": "FeatureCollection", "features": features}, asset, separators=(",", ":"))
        asset.write("\n")
    print(output, len(features), "features,", output.stat().st_size, "bytes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for region in BOUNDS:
        parser.add_argument(region, type=Path)
    parser.add_argument("--output", type=Path, default=ASSET)
    args = parser.parse_args()
    build({region: getattr(args, region) for region in BOUNDS}, args.output)
