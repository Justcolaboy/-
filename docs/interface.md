# A → B 接口 v0.1

状态：A 实现稿，供 B 接入 mock；待双方确认后冻结。不是已共同确认的版本。

1. 坐标：完成 EXIF 旋转后的正向原图左上角为 (0,0)，x 向右、y 向下，单位像素。width/height 是正向尺寸。polygon 为左上、右上、右下、左下的四点，允许浮点数，范围 [0,width] × [0,height]。A 的基线不做整板透视矫正，只矫正行裁剪；若后续加板面变换，A 负责逆变换。
2. schema：`schema/result_v0.1.json` 是机器可验的 JSON Schema，`schema/samples/result_v0.1.json` 是结果实例。v0.1 一块即一行，仅 text 类型，id 在图内唯一、order 从 0 开始。v0.2 再扩展公式/区域/关系。破坏性变更须提前一天通知并双方确认。
3. 模型包：最终为 ONNX + model_manifest.json，包含真实张量名、dtype、shape、预处理、字典、解码、阈值、版本、来源、许可证、SHA256。当前官方 Paddle 模块基线不冒充 ONNX 发布包；未导出的 I/O 不猜测。见 model_io.md。
4. 前后处理：A 提供 Python 基线及参考输出，B 将 DB/CTC 在 Kotlin 对齐。samples 中五个夹具只验证坐标和协议，不能替代真实模型 golden case。真实输出在 outputs/baseline/h48 和 h64；标注审核后才能选为 golden。
5. confidence：行置信取官方 rec_score，尚未校准。当前块=行，所以块也有 confidence。自动接受阈值为 CLI `--accept-threshold`，默认 0.9 仅供试验，不能解释为 90% 正确率。
6. 错误：INVALID_IMAGE（换图）；BOARD_NOT_FOUND（手动/全图）；NO_TEXT（重拍或保留空白）；MODEL_LOAD_FAILED（检查包）；INFERENCE_FAILED（重试/日志）。单图错误实例 status=error、blocks=[]；无法解码时 width/height=1 是错误占位，B 不应渲染该图。模型加载/执行异常在输出根目录 error.json 返回结构化 code/message/retryable，并以非零退出，禁止继续当作空结果评测。BOARD_NOT_FOUND 为预留错误；当前没有自动板面检测，不声称已经实现。
7. 性能：当前计时是桌面 CPU 参考，不是 Android P95。固定宽参考实验的det_decode_crop_ms包含解码/检测/原始JSON写入/裁剪，rec_ms包含识别/转换/写JSON，冷启动和预热排除；官方默认流水线的首图包含预热，计时另存official_default/run.json，不混合平均。不将这些数冒充纯模型耗时。真机PSS、APK体积归B记录。
8. 目录：Python 在 board-ocr/，Android 由 B 放 android/，协议在 schema/，文档在 docs/。data/、models/、outputs/ 和 APK 忽略提交；公开来源清单与 hash 留在 docs/sources/。当前没有提交或发消息到外部仓库。

B 联调：加载 samples/result_v0.1.json；按照 image 尺寸计算图像到视图的同一缩放和平移矩阵，再绘制 polygon。点击列表按 block.id 选中，缩放后仍使用同一矩阵。不要把 schema 文件当识别结果读入。

冻结核对：坐标/字段/错误展示/置信含义/样例联动五项由 B 验证后，在 docs/status.md 记录双方确认时间。
