"""Assemble a BoardNote package from the verified official small-model exports."""

import argparse
import hashlib
import json
from pathlib import Path
import shutil
import tempfile

import numpy as np
import onnx
import onnxruntime as ort
import yaml


DET_NAME = "PP-OCRv6_small_det"
REC_NAME = "PP-OCRv6_small_rec"


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def asset(path):
    return {"file": path.name, "sha256": digest(path), "bytes": path.stat().st_size}


def io_fields(arguments):
    return [
        {"name": argument.name, "dtype": argument.type, "shape": argument.shape}
        for argument in arguments
    ]


def verify_graph(path, probe_shape):
    onnx.checker.check_model(onnx.load(path))
    graph = onnx.load(path, load_external_data=False)
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    session = ort.InferenceSession(path.read_bytes(), options, providers=["CPUExecutionProvider"])
    inputs = session.get_inputs()
    outputs = session.get_outputs()
    if len(inputs) != 1 or len(outputs) != 1 or inputs[0].type != "tensor(float)":
        raise ValueError(f"Unexpected inference I/O for {path.name}")
    result = session.run(None, {inputs[0].name: np.zeros(probe_shape, dtype=np.float32)})[0]
    if result.size == 0 or not np.isfinite(result).all():
        raise ValueError(f"Non-finite or empty ONNX output from {path.name}")
    details = {
        **asset(path),
        "ir_version": graph.ir_version,
        "opsets": {item.domain or "ai.onnx": item.version for item in graph.opset_import},
        "inputs": io_fields(inputs),
        "outputs": io_fields(outputs),
        "probe_input_shape": list(probe_shape),
        "probe_output_shape": list(result.shape),
    }
    return details, result


def package(args):
    output = args.out.resolve()
    if output.exists():
        raise FileExistsError(output)
    output.parent.mkdir(parents=True, exist_ok=True)
    sources = json.loads((args.upstream / "upstream_sources.json").read_text(encoding="utf-8-sig"))
    with tempfile.TemporaryDirectory(dir=output.parent) as work:
        staging = Path(work) / output.name
        staging.mkdir()
        for suffix, source, model in (("det", args.det, DET_NAME), ("rec", args.rec, REC_NAME)):
            shutil.copyfile(source, staging / f"{suffix}.onnx")
            shutil.copyfile(args.upstream / model / "inference.yml", staging / f"{suffix}.yml")
        shutil.copyfile(args.upstream / "LICENSE", staging / "LICENSE")

        det, det_probe = verify_graph(staging / "det.onnx", (1, 3, 96, 128))
        rec, rec_probe = verify_graph(staging / "rec.onnx", (1, 3, 48, 320))
        if det_probe.shape != (1, 1, 96, 128) or not ((0 <= det_probe) & (det_probe <= 1)).all():
            raise ValueError(f"Unexpected DB probability shape/range: {det_probe.shape}")
        if rec_probe.ndim != 3 or not np.allclose(rec_probe.sum(axis=-1), 1, atol=1e-4):
            raise ValueError("CTC output does not have the expected probability distribution")

        det_config = yaml.safe_load((staging / "det.yml").read_text(encoding="utf-8"))
        rec_config = yaml.safe_load((staging / "rec.yml").read_text(encoding="utf-8"))
        dictionary = rec_config["PostProcess"]["character_dict"]
        if any("\r" in label or "\n" in label for label in dictionary):
            raise ValueError("A dictionary entry cannot be preserved in a line-based file")
        if rec_probe.shape[-1] != len(dictionary) + 2:
            raise ValueError(f"CTC class count {rec_probe.shape[-1]} does not match blank + dictionary + space")
        dict_file = staging / "character_dict.txt"
        dict_file.write_text("\n".join(dictionary) + "\n", encoding="utf-8", newline="\n")

        manifest = {
            "package_version": args.version,
            "result_schema_version": "0.1",
            "license": "Apache-2.0",
            "model_family": "PP-OCRv6_small",
            "export_method": args.export_method,
            "validation_runtime": {"provider": "CPUExecutionProvider", "onnxruntime": ort.__version__},
            "sources": sources,
            "models": {"det": det, "rec": rec},
            "assets": [asset(staging / name) for name in ("det.yml", "rec.yml", "LICENSE", "character_dict.txt")],
            "preprocess": {
                "coordinates": "EXIF-upright original pixels",
                "det": {
                    "color": "BGR",
                    "layout": "NCHW",
                    "limit_type": "max",
                    "limit_side_len": 960,
                    "max_side_limit": 4000,
                    "dimension_multiple": 32,
                    "scale": 1 / 255,
                    "mean": [0.485, 0.456, 0.406],
                    "std": [0.229, 0.224, 0.225],
                },
                "rec": {
                    "color": "BGR",
                    "layout": "NCHW",
                    "height": 48,
                    "width": 320,
                    "perspective_crop": True,
                    "resize_width": "min(width, ceil(height * crop_width / crop_height))",
                    "pad_right_value": 127.5,
                    "scale": 1 / 255,
                    "mean": 0.5,
                    "std": 0.5,
                },
            },
            "postprocess": {
                "det": {
                    **det_config["PostProcess"],
                    "box_type": "quad",
                    "score_mode": "fast",
                },
                "rec": {
                    "name": "CTCLabelDecode",
                    "output": "probabilities",
                    "dictionary": dict_file.name,
                    "dictionary_lines": len(dictionary),
                    "blank_index": 0,
                    "append_tokens": [" "],
                    "classes": rec_probe.shape[-1],
                    "confidence": "mean probability of retained greedy-decode steps",
                    "accept_threshold": 0.9,
                    "confidence_calibrated": False,
                },
            },
        }
        (staging / "model_manifest.json").write_text(
            json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
        )
        staging.rename(output)
    print(f"{output}: det/rec ONNX validated; weights {det['bytes'] + rec['bytes']} bytes")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("upstream", "det", "rec", "out"):
        parser.add_argument(f"--{name}", required=True, type=Path)
    parser.add_argument("--version", required=True)
    parser.add_argument("--export-method", required=True)
    package(parser.parse_args())


if __name__ == "__main__":
    main()
