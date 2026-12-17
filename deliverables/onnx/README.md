# PP-OCRv6 small 离线交付 · 2026-12-18

- [ONNX 模型包](boardnote-ppocrv6-small-onnx.zip) 包含 det、rec、配置、字典、许可与清单。两张模型图由官方 Paddle 推理权重经 Paddle2ONNX 2.1.0 转出，检测用 opset 14，识别用 opset 11。权重未经微调。
- [公开白板对照包](boardnote-onnx-golden-cases.zip) 包含 5 张白板、框和文字、输入输出张量及两个错误样例。原图来自 Daniel Rosehill 的 [Whiteboards](https://huggingface.co/datasets/danielrosehill/Whiteboards)，按 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 提供。仅增加预测和验证材料。
- [包校验值](SHA256SUMS) · [模型清单](model_manifest.json) · [官方权重来源](upstream_sources.json) · [五组验证报告](summary.json)

## 复现

在仓库根目录运行，建议使用独立的 Python 3.12 或 3.13 环境。仅运行 ONNX 基线无需 Paddle。输出目录请使用未占用的路径。

~~~powershell
python -m pip install -r board-ocr/requirements-onnx.txt
python -m zipfile -e deliverables/onnx/boardnote-ppocrv6-small-onnx.zip outputs/model
python board-ocr/tools/verify_onnx_baseline.py --det outputs/model/det.onnx --rec outputs/model/rec.onnx --det-config outputs/model/det.yml --rec-config outputs/model/rec.yml --handoff deliverables/W1_A_handoff.zip --out outputs/check
~~~

核对 outputs/check/summary.json 中各组的 exact_polygons 和 exact_texts。2026-12-18 从归档模型重新运行，5 张白板的 34 个四边形和 34 行文本与 W1 Paddle h48 快照一致，空图和损坏图片分别返回 NO_TEXT 和 INVALID_IMAGE。这只衡量移植一致性。真实中文笔记准确率仍需独立标注集评估。

本目录的 summary.json 还包含使用原生 Paddle 对照的张量记录，有一组检测概率未通过严格逐点容差，最终框和文字一致。复做原生对照时另装兼容的 PaddlePaddle，并传入 --paddle-det 和 --paddle-rec 两个模型目录。重新组装已有的 ONNX 图时，另装 onnx，见 board-ocr/tools/build_onnx_package.py --help。上游目录须包含 upstream_sources.json、LICENSE 和 PP-OCRv6_small_det、PP-OCRv6_small_rec 两个配置目录。
