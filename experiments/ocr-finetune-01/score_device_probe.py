"""Score Android OCR output from the paired instrumentation test."""
import json
import sys
import unicodedata
from pathlib import Path

from PIL import Image, ImageDraw
from shapely.geometry import Polygon

sys.path.insert(0, r"R:\a-publish-1218\board-ocr")
from boardocr.common import distance
from boardocr.metrics import match

root = Path(__file__).parent
out = root / "device-heldout-20261219"
boards = json.loads((root / "dataset/boards.json").read_text("utf8"))
physical = json.loads((root / "physical-line-audit.json").read_text("utf8"))

def canon(text):
    return "".join(ch for ch in unicodedata.normalize("NFKC", text).replace("−", "-") if not ch.isspace())

def score(labels, results):
    pairs = {i: (j, overlap) for i, j, overlap in match(labels, results, .5)}
    errors = chars = 0
    items = []
    for i, label in enumerate(labels):
        j, overlap = pairs.get(i, (None, None))
        item = {"id": label["id"], "iou": overlap, "expected": label["text"]}
        if label["text"] is not None:
            text = results[j]["text"] if j is not None else ""
            chars += len(canon(label["text"]))
            errors += distance(canon(label["text"]), canon(text))
            item["recognized"] = text
        items.append(item)
    return dict(lines=len(labels), misses=len(labels) - len(pairs), chars=chars, errors=errors, results=items)

def same_geometry(a, b):
    return all(abs(p - q) < .002 for xy, uv in zip(a, b) for p, q in zip(xy, uv))

def find_joins(before, after):
    added = []
    for result in after:
        polygon = result["polygon"]
        if any(same_geometry(polygon, block["polygon"]) for block in before):
            continue
        new_shape = Polygon(polygon)
        components = []
        for block in before:
            old_shape = Polygon(block["polygon"])
            if old_shape.area > 0 and new_shape.intersection(old_shape).area / old_shape.area > .54:
                components.append(block)
        added.append(dict(polygon=polygon, text=result["text"], components=components))
    return added

def overlay(name, filename, joins):
    image = Image.open(root / "dataset" / filename).convert("RGB")
    width, height = image.size
    image.thumbnail((1500, 1050))
    draw = ImageDraw.Draw(image)
    def outline(poly, color, size, label=None):
        points = [(x * image.width / width, y * image.height / height) for x, y in poly]
        draw.line(points + points[:1], fill=color, width=size)
        if label is not None:
            draw.text(points[0], label, fill=color, stroke_fill="black", stroke_width=1)
    for line in physical[name]:
        outline(line["polygon"], "#ffd350", 2)
    for index, join in enumerate(joins, start=1):
        for part in join["components"]:
            outline(part["polygon"], "#e973ff", 2)
        outline(join["polygon"], "#00e8ff", 3, str(index))
    image.save(out / (name + "-device-overlay.jpg"), quality=94)

report = {}
for board in boards:
    if board["id"] not in physical:
        continue
    name = board["id"]
    raw = json.loads((out / (name + ".json")).read_text("utf-8-sig"))
    baseline = [block for block in raw["before"] if block["text"].strip()]
    final = raw["after"]
    original = [label for label in board["lines"] if not label["ignore"]]
    whole_rows = physical[name]
    joined = find_joins(raw["before"], final)
    overlay(name, board["image"], joined)
    report[name] = {
        "original_before": score(original, baseline),
        "original_after": score(original, final),
        "physical_before": score(whole_rows, baseline),
        "physical_after": score(whole_rows, final),
        "boxes_before": len(baseline),
        "boxes_after": len(final),
        "joined": joined,
    }

(out / "device-metrics.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), "utf8")
for name, audit in report.items():
    print(name, audit["boxes_before"], audit["boxes_after"], "joins", len(audit["joined"]))
    for key, value in audit.items():
        if isinstance(value, dict):
            print(key, *(value[k] for k in ("misses", "lines", "errors", "chars")))
