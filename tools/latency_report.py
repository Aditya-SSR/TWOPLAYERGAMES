#!/usr/bin/env python3
"""Report nearest-rank latency percentiles from Street Football diagnostic CSVs."""
import argparse
import csv
import math
from collections import defaultdict
from pathlib import Path


def summarize(path):
    metrics = defaultdict(list)
    with path.open(newline="") as source:
        for row in csv.DictReader(source):
            metrics[row["metric"]].append(int(row["value"]))
    for name, values in sorted(metrics.items()):
        if name.endswith("_ns") or name.endswith("_milliunits"):
            values.sort()
            unit = "ms" if name.endswith("_ns") else "world units"
            divisor = 1_000_000 if unit == "ms" else 1000
            quantiles = [round(values[math.ceil(p * len(values)) - 1] / divisor, 3) for p in (.5, .95, .99)]
            yield (path.stem, name, unit, len(values), *quantiles)
        elif name == "nearby_bandwidth_quality":
            yield (path.stem, name, "callback order", len(values), "", "", "/".join(map(str, values)))
        else:
            yield (path.stem, name, "count", sum(values), "", "", "")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("traces", type=Path, nargs="+")
    args = parser.parse_args()
    import sys
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(["run", "metric", "unit", "n", "p50", "p95", "p99"])
    for path in args.traces:
        writer.writerows(summarize(path))


if __name__ == "__main__":
    main()
