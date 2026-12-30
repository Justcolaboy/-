import hashlib, json
from pathlib import Path

for path in sorted(Path("measured").glob("*.jsonl")):
    dataset = "isolated" if "-isolated-" in path.name else "crops"
    count = 6 if path.stem.endswith("-original") else 27
    expected = sorted((Path("../formula-eval") / dataset).glob("*.png"))[:count]
    rows = [json.loads(line) for line in path.read_text("utf-8").splitlines()]
    if len(rows) != count:
        print(path.name, f"incomplete {len(rows)}/{count}")
        continue
    for row, image in zip(rows, expected, strict=True):
        assert row["image"] == image.name
        assert row["sha256"] == hashlib.sha256(image.read_bytes()).hexdigest()
        assert row["threads"] == 4 and row["ms"] > 0 and "error" not in row
        assert row["preprocess"] in {"original", "invert-stretch", "binary-pad"}
        assert path.stem.endswith("-" + row["preprocess"])
        assert isinstance(row["text"], str)
    print(path.name, f"verified {count}/{count}")
