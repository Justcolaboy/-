"""Desktop reference for the fixed-height PP-OCRv6 small baseline."""

from dataclasses import dataclass
from io import BytesIO
from pathlib import Path
import math

import cv2
import numpy as np
from PIL import Image, ImageOps
import pyclipper
import yaml

from .common import validate
from .inference import PipelineError, crop, recognition_canvas, result_for


@dataclass
class DetectionProfile:
    side_limit: int
    mean: list[float]
    std: list[float]
    threshold: float
    box_threshold: float
    unclip_ratio: float
    max_candidates: int

    @classmethod
    def load(cls, path):
        config = yaml.safe_load(Path(path).read_text(encoding="utf-8"))
        if config["Global"]["model_name"] != "PP-OCRv6_small_det":
            raise ValueError("Expected the official PP-OCRv6_small_det configuration")
        operators = {
            key: args
            for entry in config["PreProcess"]["transform_ops"]
            for key, args in entry.items()
        }
        normalizer = operators["NormalizeImage"]
        resize = operators["DetResizeForTest"] or {}
        if (
            operators["DecodeImage"]["img_mode"] != "BGR"
            or normalizer["order"] != "hwc"
            or normalizer["scale"] != "1./255."
            or resize.get("limit_type", "max") != "max"
        ):
            raise ValueError("Unexpected official detection preprocessing")
        db = config["PostProcess"]
        if (
            db["name"] != "DBPostProcess"
            or db.get("box_type", "quad") != "quad"
            or db.get("score_mode", "fast") != "fast"
            or db.get("use_dilation", False)
        ):
            raise ValueError("Unexpected official DB postprocessing")
        # PaddleX TextDetRunnerPredictor defaults small_det to max-side 960.
        return cls(
            resize.get("resize_long", 960),
            normalizer["mean"],
            normalizer["std"],
            db["thresh"],
            db["box_thresh"],
            db["unclip_ratio"],
            db["max_candidates"],
        )

    def preprocess(self, bgr):
        height, width = bgr.shape[:2]
        if height + width < 64:
            bgr = cv2.copyMakeBorder(
                bgr, 0, max(0, 32 - height), 0, max(0, 32 - width),
                cv2.BORDER_CONSTANT,
            )
            height, width = bgr.shape[:2]
        scale = min(1.0, self.side_limit / max(height, width))
        resized_height = max(32, round(int(height * scale) / 32) * 32)
        resized_width = max(32, round(int(width * scale) / 32) * 32)
        if (resized_width, resized_height) != (width, height):
            bgr = cv2.resize(bgr, (resized_width, resized_height))
        mean = np.asarray(self.mean, dtype=np.float32)
        std = np.asarray(self.std, dtype=np.float32)
        normalized = (bgr.astype(np.float32) * (1 / 255) - mean) / std
        return np.ascontiguousarray(normalized.transpose(2, 0, 1)[None])

    def decode(self, output, image_size):
        if output.ndim != 4 or output.shape[:2] != (1, 1):
            raise ValueError(f"Expected detector output [1,1,H,W], got {output.shape}")
        prob = output[0, 0]
        if not np.isfinite(prob).all() or prob.min() < 0 or prob.max() > 1:
            raise ValueError("Detector output must be a finite probability map")
        bitmap = (prob > self.threshold).astype(np.uint8) * 255
        contours, _ = cv2.findContours(bitmap, cv2.RETR_LIST, cv2.CHAIN_APPROX_SIMPLE)
        map_height, map_width = prob.shape
        width, height = image_size
        boxes = []
        for contour in contours[: self.max_candidates]:
            box, min_side = minimum_box(contour)
            if min_side < 3 or fast_box_score(prob, box) < self.box_threshold:
                continue
            perimeter = cv2.arcLength(box, True)
            if perimeter == 0:
                continue
            expander = pyclipper.PyclipperOffset()
            expander.AddPath(box, pyclipper.JT_ROUND, pyclipper.ET_CLOSEDPOLYGON)
            expanded = expander.Execute(cv2.contourArea(box) * self.unclip_ratio / perimeter)
            if not expanded:
                continue
            expanded = np.asarray([point for path in expanded for point in path], dtype=np.int32)
            box, min_side = minimum_box(expanded)
            if min_side < 5:
                continue
            boxes.append([
                [
                    float(max(0, min(round(x * (width / map_width)), width))),
                    float(max(0, min(round(y * (height / map_height)), height))),
                ]
                for x, y in box
            ])
        return sorted(boxes, key=lambda p: (min(y for _, y in p), min(x for x, _ in p)))


def minimum_box(contour):
    rect = cv2.minAreaRect(contour)
    points = sorted(cv2.boxPoints(rect), key=lambda point: point[0])
    left_top, left_bottom = points[:2] if points[1][1] > points[0][1] else points[:2][::-1]
    right_top, right_bottom = points[2:] if points[3][1] > points[2][1] else points[2:][::-1]
    return np.asarray([left_top, right_top, right_bottom, left_bottom]), min(rect[1])


def fast_box_score(prob, box):
    height, width = prob.shape
    x0 = max(0, min(math.floor(box[:, 0].min()), width - 1))
    x1 = max(0, min(math.ceil(box[:, 0].max()), width - 1))
    y0 = max(0, min(math.floor(box[:, 1].min()), height - 1))
    y1 = max(0, min(math.ceil(box[:, 1].max()), height - 1))
    mask = np.zeros((y1 - y0 + 1, x1 - x0 + 1), dtype=np.uint8)
    points = (box - np.asarray([x0, y0], dtype=np.float32)).astype(np.int32)
    cv2.fillPoly(mask, points[None], 1)
    return cv2.mean(prob[y0:y1 + 1, x0:x1 + 1], mask)[0]


class RecognitionProfile:
    def __init__(self, path):
        config = yaml.safe_load(Path(path).read_text(encoding="utf-8"))
        if config["Global"]["model_name"] != "PP-OCRv6_small_rec":
            raise ValueError("Expected the official PP-OCRv6_small_rec configuration")
        post = config["PostProcess"]
        if post["name"] != "CTCLabelDecode":
            raise ValueError("Expected CTCLabelDecode in the official model configuration")
        self.labels = ["<blank>", *post["character_dict"], " "]

    def preprocess(self, bgr, polygon):
        canvas = recognition_canvas(crop(bgr, polygon), height=48, width=320)
        tensor = (canvas.transpose(2, 0, 1) / 255 - 0.5) / 0.5
        return np.ascontiguousarray(tensor[None])

    def decode(self, output):
        if output.ndim != 3 or output.shape[0] != 1 or output.shape[-1] != len(self.labels):
            raise ValueError(f"Expected [1,T,{len(self.labels)}] for CTC recognition, got {output.shape}")
        probability = output[0]
        if not np.isfinite(probability).all() or not np.allclose(probability.sum(axis=-1), 1, atol=1e-4):
            raise ValueError("Recognizer output must contain softmax probabilities")
        ids = probability.argmax(axis=-1)
        keep = ids != 0
        keep[1:] &= ids[1:] != ids[:-1]
        text = "".join(self.labels[i] for i in ids[keep])
        selected_scores = probability.max(axis=-1)[keep]
        return text, float(selected_scores.mean()) if selected_scores.size else 0.0


class OrtModel:
    def __init__(self, path, threads=4):
        import onnxruntime as ort

        options = ort.SessionOptions()
        options.intra_op_num_threads = threads
        self.session = ort.InferenceSession(
            Path(path).read_bytes(), sess_options=options, providers=["CPUExecutionProvider"]
        )
        self.input, = self.session.get_inputs()
        self.output, = self.session.get_outputs()

    def __call__(self, tensor):
        try:
            return self.session.run([self.output.name], {self.input.name: tensor})[0]
        except Exception as exc:
            raise PipelineError("INFERENCE_FAILED", str(exc)) from exc

    def io(self):
        return {
            "inputs": [{"name": self.input.name, "shape": self.input.shape, "dtype": self.input.type}],
            "outputs": [{"name": self.output.name, "shape": self.output.shape, "dtype": self.output.type}],
        }


class DesktopOcr:
    def __init__(self, det_path, rec_path, det_config, rec_config):
        try:
            self.det = OrtModel(det_path)
            self.rec = OrtModel(rec_path)
            self.det_profile = DetectionProfile.load(det_config)
            self.rec_profile = RecognitionProfile(rec_config)
        except Exception as exc:
            raise PipelineError("MODEL_LOAD_FAILED", str(exc)) from exc

    def recognize(self, document_image, image_id, image_name, capture_tensor=None):
        sample = {"id": image_id, "image": image_name}
        try:
            with Image.open(BytesIO(document_image)) as source:
                rgb = ImageOps.exif_transpose(source).convert("RGB")
        except (OSError, ValueError) as exc:
            error = {"code": "INVALID_IMAGE", "message": str(exc), "retryable": False}
            return validate(result_for(sample, (1, 1), [], error))
        bgr = np.ascontiguousarray(np.asarray(rgb)[:, :, ::-1])
        x_det = self.det_profile.preprocess(bgr)
        y_det = self.det(x_det)
        if capture_tensor:
            capture_tensor("detector", x_det, y_det)
        boxes = self.det_profile.decode(y_det, rgb.size)
        blocks = []
        for index, box in enumerate(boxes):
            x_rec = self.rec_profile.preprocess(bgr, box)
            y_rec = self.rec(x_rec)
            if capture_tensor:
                capture_tensor(f"recognizer_{index:03}", x_rec, y_rec)
            text, confidence = self.rec_profile.decode(y_rec)
            blocks.append({
                "id": f"line-{index + 1:03}",
                "type": "text",
                "polygon": box,
                "text": text,
                "confidence": confidence,
                "review_state": "accepted" if confidence >= 0.9 else "pending",
                "order": index,
            })
        error = None if blocks else {
            "code": "NO_TEXT", "message": "No text detected", "retryable": True
        }
        return validate(result_for(sample, rgb.size, blocks, error))
