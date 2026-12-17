"""Run the official PP-OCRv6 small ONNX pair on the W1 handoff fixtures."""

import argparse
import hashlib
from io import BytesIO
import json
from pathlib import Path
import sys
import time
from zipfile import ZipFile

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from boardocr.common import save
from boardocr.inference import PipelineError
from boardocr.metrics import match
from boardocr.onnx_reference import DesktopOcr


class PaddleModel:
    def __init__(self, directory):
        from paddle import inference

        directory = Path(directory)
        config = inference.Config(
            str(directory / "inference.json"), str(directory / "inference.pdiparams")
        )
        config.disable_gpu()
        config.disable_mkldnn()
        config.set_cpu_math_library_num_threads(4)
        config.disable_glog_info()
        self.predictor = inference.create_predictor(config)
        input_name, = self.predictor.get_input_names()
        output_name, = self.predictor.get_output_names()
        self.input_handle = self.predictor.get_input_handle(input_name)
        self.output_handle = self.predictor.get_output_handle(output_name)

    def __call__(self, tensor):
        self.input_handle.reshape(tensor.shape)
        self.input_handle.copy_from_cpu(tensor)
        self.predictor.run()
        return self.output_handle.copy_to_cpu()


def compare_tensor(ort_output, paddle_output):
    if ort_output.shape != paddle_output.shape:
        return {
            "same_shape": False,
            "onnx_shape": list(ort_output.shape),
            "paddle_shape": list(paddle_output.shape),
        }
    difference = np.abs(ort_output - paddle_output)
    return {
        "same_shape": True,
        "max_absolute_difference": float(difference.max()),
        "mean_absolute_difference": float(difference.mean()),
        "allclose_rtol_0.001_atol_0.0001": bool(
            np.allclose(ort_output, paddle_output, rtol=1e-3, atol=1e-4)
        ),
    }


def compare_observed_result(expected, generated):
    reference_blocks = expected["blocks"]
    observed_blocks = generated["blocks"]
    matches = match(reference_blocks, observed_blocks)
    return {
        "reference_blocks": len(reference_blocks),
        "observed_blocks": len(observed_blocks),
        "matched_blocks_iou_ge_0.5": len(matches),
        "exact_polygons": sum(
            reference_blocks[g]["polygon"] == observed_blocks[p]["polygon"]
            for g, p, _ in matches
        ),
        "exact_texts": sum(
            reference_blocks[g]["text"] == observed_blocks[p]["text"]
            for g, p, _ in matches
        ),
        "minimum_matched_polygon_iou": min((iou for _, _, iou in matches), default=None),
        "maximum_matched_confidence_difference": max(
            (abs(reference_blocks[g]["confidence"] - observed_blocks[p]["confidence"])
             for g, p, _ in matches),
            default=None,
        ),
    }


def run_handoff(ocr, zip_path, out, native):
    rows = []
    with ZipFile(zip_path) as handoff:
        cases = json.loads(handoff.read("golden/manifest.json"))["cases"]
        for case in cases:
            image_id = case["id"]
            case_dir = out / image_id
            case_dir.mkdir(exist_ok=True)
            entry = f"golden/{image_id}"
            expected = json.loads(handoff.read(f"{entry}/expected.json"))
            image_name = expected["image"]["path"]
            original = handoff.read(f"{entry}/{image_name}")
            image_sha256 = hashlib.sha256(original).hexdigest()
            if image_sha256 != case["input_sha256"]:
                raise ValueError(f"{image_id}: handoff input hash does not match")
            (case_dir / image_name).write_bytes(original)
            save(case_dir / "paddle_observed_result.json", expected)
            tensors = {}
            raw_comparison = {}

            def capture(stage, inputs, outputs):
                if stage not in ("detector", "recognizer_000"):
                    return
                tensors[f"{stage}_input"] = inputs
                tensors[f"{stage}_onnx_output"] = outputs

            start = time.perf_counter()
            result = ocr.recognize(original, image_id, image_name, capture)
            elapsed_ms = (time.perf_counter() - start) * 1000
            if result["status"] != "ok":
                raise RuntimeError(f"{image_id}: expected a successful result, got {result['error']}")
            save(case_dir / "result.json", result)
            if native:
                for stage, predictor in zip(("detector", "recognizer_000"), native):
                    native_output = predictor(tensors[f"{stage}_input"])
                    tensors[f"{stage}_paddle_output"] = native_output
                    ort_output = tensors[f"{stage}_onnx_output"]
                    comparison = compare_tensor(ort_output, native_output)
                    if comparison["same_shape"]:
                        if stage == "detector":
                            threshold = ocr.det_profile.threshold
                            comparison["pixels_crossing_db_threshold"] = int(np.count_nonzero(
                                (ort_output > threshold) != (native_output > threshold)
                            ))
                        else:
                            comparison["ctc_argmax_steps_different"] = int(np.count_nonzero(
                                ort_output.argmax(axis=-1) != native_output.argmax(axis=-1)
                            ))
                    raw_comparison[stage] = comparison
            np.savez_compressed(case_dir / "tensors.npz", **tensors)
            row = {
                "id": image_id,
                "image_sha256": image_sha256,
                "desktop_pipeline_ms": elapsed_ms,
                "recorded_paddle_h48_output": compare_observed_result(expected, result),
                "same_input_raw_tensor_comparison": raw_comparison,
            }
            save(case_dir / "verification.json", row)
            rows.append(row)
            print(f"{image_id}: {row['recorded_paddle_h48_output']}", flush=True)
    return rows


def verify_errors(ocr, out):
    blank = BytesIO()
    Image.new("RGB", (640, 360), color="white").save(blank, format="PNG")
    inputs = (
        ("blank", "blank.png", blank.getvalue(), "NO_TEXT"),
        ("invalid", "invalid.png", b"not a PNG", "INVALID_IMAGE"),
    )
    for image_id, image_name, image_data, code in inputs:
        result = ocr.recognize(image_data, image_id, image_name)
        if result["status"] != "error" or result["error"]["code"] != code:
            raise RuntimeError(f"{image_id}: expected {code}, got {result['error']}")
        folder = out / image_id
        folder.mkdir(exist_ok=True)
        (folder / image_name).write_bytes(image_data)
        save(folder / "result.json", result)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--det", type=Path, required=True)
    parser.add_argument("--rec", type=Path, required=True)
    parser.add_argument("--det-config", type=Path, required=True)
    parser.add_argument("--rec-config", type=Path, required=True)
    parser.add_argument("--handoff", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--paddle-det", type=Path, help="Native detector directory for a raw tensor comparison")
    parser.add_argument("--paddle-rec", type=Path, help="Native recognizer directory for a raw tensor comparison")
    args = parser.parse_args()
    if bool(args.paddle_det) != bool(args.paddle_rec):
        parser.error("Supply both native model directories for a raw tensor comparison")
    args.out.mkdir(parents=True, exist_ok=True)
    if any(args.out.iterdir()):
        parser.error("Use an empty verification output directory")
    native = (PaddleModel(args.paddle_det), PaddleModel(args.paddle_rec)) if args.paddle_det else None
    try:
        ocr = DesktopOcr(args.det, args.rec, args.det_config, args.rec_config)
        rows = run_handoff(ocr, args.handoff, args.out, native)
        verify_errors(ocr, args.out)
    except PipelineError as failure:
        save(args.out / "error.json", failure.error)
        print(json.dumps(failure.error, ensure_ascii=False), file=sys.stderr)
        raise SystemExit(1) from failure
    summary = {
        "graph_io": {"detector": ocr.det.io(), "recognizer": ocr.rec.io()},
        "models": {
            key: {"filename": path.name, "size_bytes": path.stat().st_size,
                  "sha256": hashlib.sha256(path.read_bytes()).hexdigest()}
            for key, path in (("detector", args.det), ("recognizer", args.rec))
        },
        "recognition_height": 48,
        "recognition_width": 320,
        "ctc_class_count": len(ocr.rec_profile.labels),
        "raw_tensor_reference": "local native Paddle" if native else None,
        "cases": rows,
        "structured_error_cases": ["NO_TEXT", "INVALID_IMAGE"],
    }
    save(args.out / "summary.json", summary)
    print(f"Verified {len(rows)} image cases and 2 error cases; {args.out / 'summary.json'}")


if __name__ == "__main__":
    main()
