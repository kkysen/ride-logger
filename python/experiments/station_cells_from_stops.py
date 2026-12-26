"""Adds to the cell-to-station table (`station_cells.py`, from the rider's tags) the LTE cells registered at the
stops the replays name, over every ride: each cell's station is the one named at most rides' stops on it.
Left out: cells whose rides disagree (under 80% for one station), and those seen at a single ride's stop
with GNSS, as above ground a cell covers more than its station.
On rides left out of the vote, underground, it names 74% of the stops, 96% of them the same as the replay did;
of the 18 that differ, most are the replay's own (72 St named for 86 St, whose cell 9 other rides agree on).

Usage: `station_cells_from_stops.py <replays> <tag> <cells>`, with each ride's stops in `<replays>/<ride>/stops-<tag>.txt`
(scratch example `maskexport`), its fixes in `fixes.txt` beside, and `t_ns,cell_id` rows in `<cells>/<ride>.csv`."""

import csv
import math
import sys
from bisect import bisect_left, bisect_right
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / "crates/fusion/data"
OUT = DATA / "station_cells.csv"
FROM_S, TO_S, LEAVES_S, HELD_S = 4, 20, 2, 30
SHARE = 0.8


def meters(a, b):
    return math.hypot((a[0] - b[0]) * 111e3, (a[1] - b[1]) * 84e3)


def main():
    replays, tag, cells_dir = Path(sys.argv[1]), sys.argv[2], Path(sys.argv[3])
    stations = [
        (r["station"], r["lines"], float(r["lat"]), float(r["lon"])) for r in csv.DictReader(open(DATA / "stations.csv"))
    ]
    votes: dict[int, dict[tuple[float, float], set[str]]] = defaultdict(lambda: defaultdict(set))
    below: dict[int, set[str]] = defaultdict(set)
    for path in sorted(cells_dir.glob("*.csv")):
        ride = path.stem
        cells = [(int(t), int(c)) for t, c, *_ in csv.reader(open(path)) if c]
        times = [t for t, _ in cells]
        fixes_path = replays / ride / "fixes.txt"
        fixes = [int(float(line.split()[0])) for line in open(fixes_path)] if fixes_path.exists() else []
        for line in open(replays / ride / f"stops-{tag}.txt"):
            x = line.split()
            stopped, departed, _, closed, _, _, between, subway = map(int, x[:8])
            if x[9] == "-" or between or not subway:
                continue
            start = stopped + FROM_S * 10**9
            end = max(start + 8 * 10**9, (departed or closed or stopped + TO_S * 10**9) - LEAVES_S * 10**9)
            i, j = bisect_right(times, start) - 1, bisect_left(times, end)
            if i < 0 or start - times[i] > HELD_S * 10**9:
                i += 1
            gnss = bisect_left(fixes, end) - bisect_left(fixes, start - HELD_S * 10**9) > 5
            for _, cell in cells[i:j]:
                votes[cell][float(x[10]), float(x[11])].add(ride)
                if not gnss:
                    below[cell].add(ride)
    rows = list(csv.reader(open(OUT)))
    head, rows = rows[0], rows[1:]
    known = {int(r[0]) for r in rows}
    added = []
    for cell, by in votes.items():
        # A complex's parts count as one station.
        places: dict[tuple[float, float], set[str]] = defaultdict(set)
        for at, rides in by.items():
            places[next((p for p in places if meters(p, at) < 200), at)] |= rides
        at, rides = max(places.items(), key=lambda p: len(p[1]))
        if cell in known or len(rides) < SHARE * sum(map(len, places.values())):
            continue
        if len(rides) < 2 and not below[cell]:
            continue
        name, lines, lat, lon = min(stations, key=lambda s: meters(at, s[2:]))
        added.append([str(cell), name, lines, f"{lat:.6f}", f"{lon:.6f}"])
    with open(OUT, "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(head)
        w.writerows(sorted(rows + added, key=lambda r: int(r[0])))
    print(f"{len(added)} cells added to {len(rows)}, now {len({r[1] for r in rows + added})} stations")


if __name__ == "__main__":
    main()
