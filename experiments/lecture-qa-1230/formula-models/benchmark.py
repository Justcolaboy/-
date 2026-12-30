import argparse, hashlib, json, os, sys, time
from pathlib import Path

cli = argparse.ArgumentParser()
cli.add_argument("model")
cli.add_argument("crops", type=Path)
cli.add_argument("output", type=Path)
cli.add_argument("--threads", type=int, choices=(1,4), default=4)
mode = cli.add_mutually_exclusive_group()
mode.add_argument("--invert-stretch", action="store_true")
mode.add_argument("--binary-pad", action="store_true")
cli.add_argument("--limit", type=int)
args = cli.parse_args()
for key in ("OMP_NUM_THREADS", "MKL_NUM_THREADS", "OPENBLAS_NUM_THREADS"):
    os.environ[key] = str(args.threads)
os.environ["PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK"] = "True"
import cv2
import numpy as np
cv2.setNumThreads(1)

if args.model == "baseline":
    import onnxruntime as ort
    ort.set_default_logger_severity(3)
    sys.path.insert(0, "R:/a-publish-1218/board-ocr")
    from boardocr.onnx_reference import DesktopOcr
    from boardocr.inference import recognition_canvas
    model_dir = Path("R:/ocr-stage1/model_package")
    desktop = DesktopOcr(*(model_dir / name for name in ("det.onnx", "rec.onnx", "det.yml", "rec.yml")))
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = args.threads
    opts.inter_op_num_threads = 1
    session = ort.InferenceSession(str(model_dir / "rec.onnx"), sess_options=opts, providers=["CPUExecutionProvider"])
    input_name = session.get_inputs()[0].name

    def recognize(image):
        def decode(width):
            canvas = recognition_canvas(image, 48, width)
            x = np.ascontiguousarray(((canvas.transpose(2,0,1)/255-.5)/.5)[None])
            return desktop.rec_profile.decode(session.run(None, {input_name: x})[0])
        text, confidence = decode(320)
        h,w = image.shape[:2]
        width = min(768, 32 * int(np.ceil(48*w/h/32)))
        if confidence < .88 and w < 16*h and width > 320:
            alt, score = decode(width)
            if alt.strip() and len(alt)*5 >= len(text)*4 and score >= max(.50, confidence+.06):
                text,confidence = alt,score
        return {"text":text, "confidence":float(confidence)}
else:
    from paddlex import create_model
    path = Path(args.model + "_infer").absolute()
    predictor = create_model(model_name=args.model, model_dir=str(path), device="cpu",
                             engine="paddle_static", engine_config={"cpu_threads": args.threads, "run_mode": "paddle"})
    def recognize(image):
        result = next(iter(predictor.predict(input=image, batch_size=1)))
        return {"text": str(result["rec_formula"])}

def load(path):
    raw = path.read_bytes()
    image = cv2.imdecode(np.frombuffer(raw, np.uint8), cv2.IMREAD_COLOR)
    if image is None:
        raise ValueError(f"cannot decode {path}")
    return image, hashlib.sha256(raw).hexdigest()

def preprocess(image):
    if args.binary_pad:
        gray = cv2.cvtColor(image, cv2.COLOR_BGR2GRAY)
        gray = cv2.medianBlur(gray, 3)
        _, binary = cv2.threshold(gray, 0, 255, cv2.THRESH_BINARY | cv2.THRESH_OTSU)
        border = np.concatenate((binary[0], binary[-1], binary[:, 0], binary[:, -1]))
        if np.median(border) < 128:
            binary = 255 - binary
        padding = max(1, round(image.shape[0] * .15))
        padded = cv2.copyMakeBorder(binary, padding, padding, padding, padding, cv2.BORDER_CONSTANT, value=255)
        return cv2.cvtColor(padded, cv2.COLOR_GRAY2BGR)
    if not args.invert_stretch:
        return image
    gray = cv2.cvtColor(image, cv2.COLOR_BGR2GRAY)
    low, high = np.percentile(gray, (2,98))
    if high > low:
        gray = np.clip((gray.astype(np.float32)-low)*255/(high-low), 0, 255).astype(np.uint8)
    return cv2.cvtColor(255-gray, cv2.COLOR_GRAY2BGR)

files = sorted(args.crops.glob("*.png"))[:args.limit]
if not files:
    cli.error("no PNG inputs")
for path in files[:2]:
    recognize(preprocess(load(path)[0]))
with args.output.open("x", encoding="utf-8") as stream:
    for path in files:
        image, sha = load(path)
        start = time.perf_counter()
        try:
            result = recognize(preprocess(image))
        except Exception as error:
            result = {"error": f"{type(error).__name__}: {error}"}
        record = {"image":path.name,"sha256":sha,"model":args.model,"threads":args.threads,
                  "preprocess":"binary-pad" if args.binary_pad else "invert-stretch" if args.invert_stretch else "original",
                  "ms":round((time.perf_counter()-start)*1000,3),**result}
        stream.write(json.dumps(record,ensure_ascii=False)+"\n")
        stream.flush()
        print(path.name, record["ms"], "error" in record, flush=True)



