import json
import math
from pathlib import Path
from statistics import median

groups = sorted(Path("measured").glob("*.jsonl")) + sorted(Path(".").glob("baseline*.jsonl"))
for path in groups:
    rows = [json.loads(line) for line in path.read_text("utf-8").splitlines()]
    times = sorted(row["ms"] for row in rows if "error" not in row)
    if not times:
        continue
    print(path.stem, len(rows), len(rows)-len(times),
          f"median={median(times):.1f}", f"p95={times[math.ceil(len(times)*.95)-1]:.1f}",
          f"max={times[-1]:.1f}", "long_outputs", sum(len(r.get("text",""))>300 for r in rows))
