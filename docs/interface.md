# A/B 板书识别结果接口 v0.1

2026-12-07 冻结。模型侧输出和 Android 端接入统一使用 [JSON Schema](../schema/result_v0.1.json)。[成功样例](../schema/samples/result_v0.1.json)和 [NO_TEXT 样例](../schema/samples/empty.json)可用 `python -m boardocr validate <文件路径>` 校验，运行方式见[项目 README](../README.md)。

## 结果结构

| 字段 | 约定 |
| --- | --- |
| `schema_version` | 字符串 `"0.1"` |
| `status` | `ok` 表示至少有一块识别结果，`error` 表示单图失败或无文字 |
| `image` | 包含 `id`、`path`、`width`、`height` 和 `orientation` |
| `blocks` | `ok` 时为非空数组，`error` 时为 `[]` |
| `error` | `ok` 时为 `null`，`error` 时包含 `code`、`message` 和 `retryable` |

`image.id` 是来源图片 ID。交接包应同时提供原图与结果，包内 `image.path` 相对结果 JSON 所在目录。Python 批处理的中间产物可沿用数据清单的图片引用，打包时会改为配套图片的相对路径。Android 打开时按已绑定的原图读取，并用解码后的正向尺寸校验。图片与结果的绑定由交接包的配对关系确定。

`image.orientation` 固定为字符串 `"upright"`，`width` 和 `height` 是 EXIF 校正后的原图像素尺寸。所有四点 `polygon` 以正向原图左上角为原点，依次为左上、右上、右下、左下，允许浮点坐标，边界为 `[0,width] × [0,height]`。模型侧如做缩放、裁剪或透视变换，交付前须映射回正向原图。Android 绘图时对图像和框使用同一视图变换。

## 文本块、顺序与核对

- v0.1 一块是一行，`type` 固定为 `text`。每块包含 `id`、`type`、`polygon`、`text`、`confidence`、`review_state` 和 `order`。
- `id` 在同一结果内唯一。按 `order` 升序阅读，`order` 从 0 开始并连续。需要外接矩形时从 `polygon` 派生；Android 可由排序后的 ID 生成本地 `reading_order`。
- `confidence` 为 0～1 的模型识别分数，当前未校准。模型侧给出 `pending` 或 `accepted`，Android 分别显示待核对和自动接受。人工确认由用户操作产生，保存在 Android 笔记内。
- Android 自己生成和管理本地笔记 ID、修订 ID、选板及编辑状态，并保留收到的 JSON。内置旧版演示及已保存的旧数据由 Android 兼容读取。

## 错误与恢复

单图的 `error` 有机器可读的 `code`、可显示的 `message` 和布尔值 `retryable`。Android 按错误码给出对应操作。可重试且有对应执行入口时提供重试。图像不可读时 A 可填 `1×1` 占位，失败结果不进入叠框。

| 错误码 | 推荐处理 |
| --- | --- |
| `INVALID_IMAGE` | 图片不合法或无法解码，提示更换图片 |
| `BOARD_NOT_FOUND` | 提示手动框选或使用全图，当前基线预留 |
| `NO_TEXT` | 提示无文字，允许重拍或返回预览 |
| `MODEL_LOAD_FAILED` | 提示检查模型包 |
| `INFERENCE_FAILED` | 根据 `retryable` 提示重试并保留日志 |

Python 批处理遇到模型加载或推理异常时，在输出根目录写入由 `code`、`message`、`retryable` 组成的 `error.json` 并以非零状态退出。这是批次错误，单图无文字使用 `NO_TEXT`。

## 模型部署与版本演进

当前交付为 Paddle 桌面基线，前后处理及实测边界见[模型 I/O 说明](model_io.md)。Android 部署包需提供 ONNX、`model_manifest.json`、相应字符字典和用于 DB／CTC 对齐的用例。manifest 记录真实张量名称、dtype、shape、预处理、解码、阈值、版本、来源、许可证和 SHA-256。桌面耗时和回归快照分别用于桌面对照与协议联调。Android 端 P95、PSS 和模型包大小由真机测量。

版面、公式／图示区域和关系字段进入后续协议版本。破坏性变更须先说明兼容方式并经双方确认，再升级 `schema_version`。Android 真机验收单独记录。
