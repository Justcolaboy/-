"""Generate the sample board image and matching result_v0.1.json.

Run from the repository root:
    python tools/generate_mock.py
"""

from __future__ import annotations

import json
import random
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app" / "src" / "main" / "assets"
SCHEMA = ROOT / "schema"
FONT_PATH = "C:/Windows/Fonts/simhei.ttf"

WIDTH, HEIGHT = 1600, 1200
CHALK = (244, 241, 232)
AMBER = (255, 209, 102)
SKY = (155, 201, 221)


def font(size: int) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(FONT_PATH, size)


def polygon(x: int, y: int, w: int, h: int) -> list[list[int]]:
    return [[x, y], [x + w, y], [x + w, y + h], [x, y + h]]


def text_box(draw: ImageDraw.ImageDraw, xy: tuple[int, int], text: str, f: ImageFont.FreeTypeFont):
    left, top, right, bottom = draw.textbbox(xy, text, font=f)
    return [left - 10, top - 10, right + 10, bottom + 10]


def main() -> None:
    ASSETS.mkdir(parents=True, exist_ok=True)
    SCHEMA.mkdir(parents=True, exist_ok=True)

    image = Image.new("RGB", (WIDTH, HEIGHT), (31, 61, 51))
    draw = ImageDraw.Draw(image)

    for y in range(HEIGHT):
        ratio = y / HEIGHT
        color = (
            int(27 + 6 * ratio),
            int(55 + 8 * ratio),
            int(46 + 7 * ratio),
        )
        draw.line([(0, y), (WIDTH, y)], fill=color)

    random.seed(7)
    for _ in range(2600):
        x = random.randrange(WIDTH)
        y = random.randrange(HEIGHT)
        alpha = random.randrange(8, 26)
        draw.point((x, y), fill=(210 + alpha, 220 + alpha, 205 + alpha))

    draw.rounded_rectangle(
        (28, 24, WIDTH - 28, HEIGHT - 24),
        radius=18,
        outline=(96, 120, 102),
        width=4,
    )

    title_font = font(64)
    formula_font = font(84)
    body_font = font(52)
    note_title_font = font(54)
    note_formula_font = font(64)
    label_font = font(34)

    title_xy = (110, 90)
    draw.text(title_xy, "牛顿第二定律", font=title_font, fill=CHALK)
    title_bounds = text_box(draw, title_xy, "牛顿第二定律", title_font)

    formula_xy = (120, 250)
    draw.text(formula_xy, "F = ma", font=formula_font, fill=AMBER)
    formula_bounds = text_box(draw, formula_xy, "F = ma", formula_font)

    line1_xy = (120, 430)
    line2_xy = (120, 520)
    draw.text(line1_xy, "合外力与加速度成正比", font=body_font, fill=CHALK)
    draw.text(line2_xy, "加速度方向与合外力方向相同", font=body_font, fill=CHALK)
    line1_bounds = text_box(draw, line1_xy, "合外力与加速度成正比", body_font)
    line2_bounds = text_box(draw, line2_xy, "加速度方向与合外力方向相同", body_font)
    body_bounds = [
        min(line1_bounds[0], line2_bounds[0]) - 8,
        min(line1_bounds[1], line2_bounds[1]) - 8,
        max(line1_bounds[2], line2_bounds[2]) + 8,
        max(line1_bounds[3], line2_bounds[3]) + 8,
    ]

    note_title_xy = (1000, 150)
    draw.text(note_title_xy, "应用：斜面滑块", font=note_title_font, fill=SKY)
    note_title_bounds = text_box(draw, note_title_xy, "应用：斜面滑块", note_title_font)

    note_formula_xy = (1000, 250)
    draw.text(note_formula_xy, "a = g sinθ", font=note_formula_font, fill=CHALK)
    note_formula_bounds = text_box(draw, note_formula_xy, "a = g sinθ", note_formula_font)

    diagram = (980, 360, 1500, 760)
    draw.rounded_rectangle(diagram, radius=12, outline=CHALK, width=3)
    draw.line([(1010, 700), (1450, 700)], fill=CHALK, width=4)
    draw.line([(1010, 700), (1450, 470)], fill=CHALK, width=4)
    draw.line([(1380, 520), (1450, 470), (1390, 455)], fill=CHALK, width=4)
    draw.rectangle((1200, 560, 1290, 620), outline=AMBER, width=4)
    draw.line([(1245, 560), (1245, 500)], fill=AMBER, width=3)
    draw.line([(1245, 500), (1225, 522)], fill=AMBER, width=3)
    draw.line([(1245, 500), (1265, 522)], fill=AMBER, width=3)
    draw.text((1040, 680), "θ", font=label_font, fill=CHALK)
    draw.text((1160, 640), "m", font=label_font, fill=AMBER)

    arrow_start = (540, 330)
    arrow_end = (890, 480)
    draw.line([arrow_start, arrow_end], fill=AMBER, width=5)
    draw.line([arrow_end, (arrow_end[0] - 28, arrow_end[1] - 6)], fill=AMBER, width=5)
    draw.line([arrow_end, (arrow_end[0] - 12, arrow_end[1] - 26)], fill=AMBER, width=5)

    image_path = ASSETS / "sample_board.png"
    image.save(image_path)

    def block(
        block_id: str,
        block_type: str,
        order: int,
        bounds: list[int],
        confidence: float,
        status: str = "auto",
        text: str | None = None,
        lines: list[dict] | None = None,
        relations: list[dict] | None = None,
    ) -> dict:
        x1, y1, x2, y2 = bounds
        return {
            "id": block_id,
            "type": block_type,
            "order": order,
            "polygon": polygon(x1, y1, x2 - x1, y2 - y1),
            "bbox": [x1, y1, x2 - x1, y2 - y1],
            "status": status,
            "confidence": confidence,
            "text": text,
            "crop": None,
            "lines": lines or [],
            "relations": relations or [],
        }

    def line(line_id: str, bounds: list[int], text: str, confidence: float,
             status: str = "auto", alternatives: list[dict] | None = None) -> dict:
        x1, y1, x2, y2 = bounds
        return {
            "id": line_id,
            "polygon": polygon(x1, y1, x2 - x1, y2 - y1),
            "machine_text": text,
            "human_text": None,
            "confidence": confidence,
            "alternatives": alternatives or [],
            "status": status,
            "edits": [],
        }

    blocks = [
        block("b1", "title", 1, title_bounds, 0.97, text="牛顿第二定律"),
        block(
            "b2", "formula", 2, formula_bounds, 0.95,
            text="F = ma",
            relations=[{"to": "b3", "type": "arrow", "confidence": 0.84}],
        ),
        block(
            "b3", "text", 3, body_bounds, 0.78, status="needs_review",
            text="合外力与加速度成正比\n加速度方向与合外力方向相同",
            lines=[
                line("l1", line1_bounds, "合外力与加速度成正比", 0.91),
                line(
                    "l2", line2_bounds, "加速度方向与合外力方向相同", 0.67,
                    status="needs_review",
                    alternatives=[{"text": "加速度方向与合外力方向相问", "score": 0.08}],
                ),
            ],
        ),
        block("b4", "note", 4, note_title_bounds, 0.90, text="应用：斜面滑块"),
        block("b5", "formula", 5, note_formula_bounds, 0.84, text="a = g sinθ"),
        block("b6", "diagram", 6, list(diagram), 0.80, text="斜面受力图"),
    ]

    document = {
        "schema_version": "0.1",
        "note_id": "sample_note",
        "revision_id": "sample_r1",
        "image": {
            "path": "sample_board.png",
            "width": WIDTH,
            "height": HEIGHT,
            "orientation": 1,
        },
        "board_quad": [[40, 30], [1560, 30], [1560, 1170], [40, 1170]],
        "quality": {"blur": 0.05, "glare": 0.08, "occlusion": 0.0},
        "blocks": blocks,
        "reading_order": ["b1", "b2", "b3", "b4", "b5", "b6"],
        "review": {"total": len(blocks), "needs_review": 1, "confirmed": 0},
    }

    payload = json.dumps(document, ensure_ascii=False, indent=2)
    (SCHEMA / "result_v0.1.json").write_text(payload, encoding="utf-8")
    (ASSETS / "result_v0.1.json").write_text(payload, encoding="utf-8")

    print(f"wrote {image_path}")
    print(f"wrote {SCHEMA / 'result_v0.1.json'}")


if __name__ == "__main__":
    main()