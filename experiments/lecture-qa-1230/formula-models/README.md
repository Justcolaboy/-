# 本地公式模型测试
环境为 Windows x64、Python 3.13.14、PaddlePaddle 3.3.1、PaddleX 3.8.0 与 tokenizers 0.22.2。安装命令为 `python -m pip install paddlepaddle==3.3.1 "paddlex[ocr]==3.8.0" tokenizers==0.22.2`。通用对照使用现有 ONNX Runtime 1.22.0。
两个官方模型由 [PaddleOCR 公式识别文档](https://www.paddleocr.ai/main/en/version3.x/module_usage/formula_recognition.html) 的 Paddle BOS 地址下载。PaddleOCR 项目许可证为 Apache-2.0，留档 paddleocr-license.txt。两个模型的官方 ModelScope 模型卡也分别标注 apache-2.0，副本为 PP-FormulaNet-S-model-card.md 和 PP-FormulaNet_plus-S-model-card.md。
| 模型 | 下载包字节 | 解包合计字节 | 下载包 SHA-256 |
|---|---:|---:|---|
| PP-FormulaNet-S | 234434560 | 234424065 | a3ea2c005abdbe525d9e46c1e2e96021d900b0dd45535a112260d46dd437612e |
| PP-FormulaNet_plus-S | 259604480 | 259596526 | 31e8659fd5bdbefcc1339ab531e359c58fae6c0971097ca4cc897073e3fd28a6 |
| 通用 rec.onnx | 21148338 | 21148338 | 3e3def686ac9a1676b59bc9749ad896263d8f68b53f352060774de359a2e23ed |

benchmark.py 用冻结 PNG 本地推理，记录每图 SHA-256、原始文本和耗时。默认 CPU 4 线程参数、OpenCV 1 线程；每个配置先用前两图预热再计时，文件读取及 PNG 解码在计时外，可选反色和拉伸在计时内。反色实验固定先转灰度，用 2%/98% 百分位拉伸后反相。Paddle 用 CPU，关闭 MKLDNN。run-paddle-invert.ps1 顺序运行两模型的整行和独立公式反色组。run-paddle-followup.ps1 运行两模型的独立公式二值化组和整行／独立公式各前六张的原色冒烟。二值化使用 3×3 中值滤波、Otsu 阈值、经边缘极性检查转黑字白底，并四边补白各约输入高度 15%。正式结果在 measured/，早期原色预跑保存在 runs/，预跑的引擎配置未显式生效，不参与正式计时汇总，输出文件以独占创建防止误覆盖，复验时可用 benchmark.py 指定新路径。通用参照的 baseline*.jsonl 采用 320 加宽策略，无 Android 后续的符号复核，正式基线由负责评分的一侧另行复跑。没有使用标签或云推理。


