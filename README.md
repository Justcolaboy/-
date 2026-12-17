# 板书 OCR · A 的 W1 工作包

## 2026-12-18 · A 侧交付

[模型下载、桌面复现和验证报告](deliverables/onnx/README.md) · [板书关系算法与测试](algorithms/relations/README.md)

## W1 基线

[下载已打包的 W1 交付材料](deliverables/W1_A_handoff.zip) · [交付包说明](deliverables/README.md)

范围：官方 PP-OCRv6 small 基线、48/64 高度对比、评测、标注流程及给 B 的协议交接。现有 APK 不修改。

先读 [截图逐项核对](docs/W1_checklist.md)、[本周状态](docs/status.md) 和 [实测报告](docs/baseline_report.md)。公开数据包括中文数字黑板和完整英文白板，尚不足以验收完整中文课堂文本。A/B 传输接口 v0.1 已冻结，见 [接口约定](docs/interface.md)。

已有数据和预测时，一键重建CSV、Markdown、分场景统计、失败样例与交接包：

```powershell
.\.venv\Scripts\python.exe eval/week1.py
```

加 `--infer` 会重新运行两组数据的48/64推理，并补跑20张英文白板的官方默认OCR流水线，保存SDK原始JSON与日志。默认流水线沿用动态宽度，与固定宽48/64控制实验分开报告。评测单独入口和指标口径见 [eval/README.md](eval/README.md)。

## 复现（Windows PowerShell，项目根目录）

本机已建 .venv 并安装依赖；新环境先执行：

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r board-ocr/requirements.txt
```

```powershell
$env:PYTHONPATH = 'board-ocr'
$env:PYTHONIOENCODING = 'utf-8'
.\.venv\Scripts\python.exe board-ocr/tools/fetch_public.py
.\.venv\Scripts\python.exe -m boardocr run data/baseline20.json --out outputs/baseline
.\.venv\Scripts\python.exe -m boardocr eval data/baseline20.json outputs/baseline/h48 --out outputs/eval_h48.json
.\.venv\Scripts\python.exe -m boardocr eval data/baseline20.json outputs/baseline/h64 --out outputs/eval_h64.json
.\.venv\Scripts\python.exe board-ocr/tools/report.py
.\.venv\Scripts\python.exe -m unittest discover -s board-ocr/tests -v
```

首次推理需要联网下载官方权重。Windows Paddle 无法从部分中文路径加载权重，代码使用系统临时目录 boardocr_w1_models 运行缓存，并归档到 models/cache/official_models；不需要移动项目。若本机代理失效，在当前终端临时清除 HTTP_PROXY/HTTPS_PROXY/ALL_PROXY 后重试，不修改系统代理。GPU 请另建合适环境，不在此 CPU 环境直接混装。

## 自有课堂数据

图片放 data/images，人工行标注放 data/annotations。manifest 路径以清单文件所在目录为基准；每条 id 唯一、scenes 为人工场景标签，annotation_level='line'。同一板面连拍必须整组划分，禁止训练/开发/封存集跨组泄漏。

```json
{"name":"classroom_dev","samples":[{"id":"board01","image":"images/board01.jpg","annotation":"annotations/board01.json","scenes":["blackboard","glare"],"annotation_level":"line"}]}
```

标注格式：

```json
{"image_id":"board01","annotation_level":"line","lines":[{"id":"1","polygon":[[10,10],[110,10],[110,40],[10,40]],"text":"板书内容","ignore":false}]}
```

没有标注时也可先跑预标（run 不读取 annotation），但 eval 必须提供人工审核真值。所有输出的坐标均为 EXIF 正向原图坐标。

## 预标、回导与双标质检

```powershell
.\.venv\Scripts\python.exe board-ocr/tools/annotation.py export data/baseline20.json outputs/baseline/h48 data/prelabels/Label.txt
# 在独立安装的 PPOCRLabel 中打开对应图片，导入/整理 Label.txt，人工修正后另存。
# 只有完成独立人工修正后，才能运行下面的回导与双标命令；质检目录仅放抽到的相同5张，--trial-images是已完成人工试标总数：
.\.venv\Scripts\python.exe board-ocr/tools/annotation.py import data/baseline20.json data/annotator_a/Label.txt data/annotator_a/json
.\.venv\Scripts\python.exe board-ocr/tools/annotation.py import data/baseline20.json data/annotator_b/Label.txt data/annotator_b/json
.\.venv\Scripts\python.exe board-ocr/tools/annotation.py agreement data/annotator_a/json data/annotator_b/json outputs/agreement.json --trial-images 50
```

默认导出绝对图片路径；可在export和import两个命令中同时加 `--image-root data`，用相对同一图片根目录的路径，不再需要手动改Label.txt。GUI若保存成另一基准目录，回导时显式传那个 `--image-root`。回导未指定根目录时，相对路径按Label.txt所在目录解释。规范和培训提纲见 docs/annotation_v0.1.md。

## B 的交接入口

```powershell
.\.venv\Scripts\python.exe -m boardocr validate schema/samples/result_v0.1.json
```

schema/ 下的根文件是协议定义，samples/ 下的是可直接读入的实例和图片，包括成功与 NO_TEXT 样例。五组是 mock 夹具。交接包里的 golden/ 是实际输出回归快照，人工准确性与原始张量对齐另行验收。接口说明见 docs/interface.md，模型前后处理与实际文件指纹见 docs/model_io.md。

数据来源固定在 docs/sources/。下载的图片、标注和权重均不提交 Git；数据使用为 CC BY-NC 4.0，仅非商业并保留署名。推理依赖与模型许可需随实际分发包保留上游文件。

## 完整英文白板实验

补充语料为21张作者手机实拍白板（CC-BY-4.0），选前20张运行，只有整页转写。该实验的整页CER与中文字符框实验分开计算。

```powershell
.\.venv\Scripts\python.exe board-ocr/tools/fetch_whiteboards.py
.\.venv\Scripts\python.exe -m boardocr run data/whiteboards20.json --out outputs/whiteboards
.\.venv\Scripts\python.exe board-ocr/tools/eval_pages.py outputs/whiteboards/h48 --out outputs/pages_h48.json
.\.venv\Scripts\python.exe board-ocr/tools/eval_pages.py outputs/whiteboards/h64 --out outputs/pages_h64.json
.\.venv\Scripts\python.exe board-ocr/tools/report.py
.\.venv\Scripts\python.exe board-ocr/tools/archive_run.py
.\.venv\Scripts\python.exe board-ocr/tools/handoff.py
```

交接包生成至 outputs/W1_A_handoff.zip，包含源码/文档/schema/mock、5张模型快照、20张真实英文白板双高度输出及输入、SDK原始输出与日志、CSV和8例失败截图；不包含完整数据池或权重。golden/ 内 expected.json 是实际模型输出，保留模型错字，用于回归和联调；作者转写在 reference.json，二者用途不同。20张供B直接接入的样例位于ZIP的real_samples20/。
