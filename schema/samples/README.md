# 五个协议夹具

`python board-ocr/tools/make_fixtures.py` 可重建 single/unicode/tilted/multiline/empty 五组 PNG + JSON。
result_v0.1.json 是 multiline 的快捷副本。image.path 相对该 JSON 所在目录。

全部是程序绘制的 mock，confidence 为构造值，仅用于 B 的叠框、点击、缩放、低置信和空结果处理，不能用于 OCR 精度报告，也不是已经审核的真实模型 golden cases。
真实模型输入在 data/，输出在 outputs/baseline/；后续人工审核选 5 张，复制图片与输出并修正 image.path 后交给 B。
