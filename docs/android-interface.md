# Android 接入 A/B v0.1

2026-12-07 冻结。双方以 [GitHub 上的 A/B 接口约定](https://github.com/Justcolaboy/-/blob/main/docs/interface.md) 为准。此工程的 [JSON Schema](../schema/result_v0.1.json) 和 [NO_TEXT 验收样例](../schema/samples/empty.json) 与上游一致。

## Android 对接

- 外部结果按 A 的 `image`、`blocks`、`status` 和 `error` 读取。图片方向字段为 `"upright"`，叠框使用正向原图像素。结果和图片由配对来源绑定，再校验解码后的宽高。
- 按从 0 开始的 `order` 生成本地阅读顺序。`pending` 与 `accepted` 分别映射为待核对和自动接受。人工确认、笔记 ID、修订 ID、选板和编辑状态由 Android 本地管理。
- `INVALID_IMAGE`、`NO_TEXT` 等错误保留 `code`、`message` 和 `retryable`，失败结果不绘制叠框。重试入口随对应识别流程接入。
- [旧版内置演示](../app/src/main/assets/result_v0.1.json)及既有本地记录通过兼容读取保留。调试版的「查看 A 的识别样例」加载 [真实配对样例](../app/src/debug/assets/a_handoff/result.json)。

模型张量、字典与前后处理事项见 [A 的模型 I/O 说明](https://github.com/Justcolaboy/-/blob/main/docs/model_io.md)。
