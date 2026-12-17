# 官方模型 I/O 与前后处理交接

[PP-OCRv6 small ONNX 交付与验证](../deliverables/onnx/README.md)

## W1 历史记录

模型：PP-OCRv6_small_det、PP-OCRv6_small_rec，PaddleOCR 3.7.0 / PaddlePaddle 3.2.2 CPU，完整安装版本见 board-ocr/requirements-lock.txt。真实下载文件在 models/cache/official_models，各文件字节数与 SHA256 见 sources/model_hashes.json；上游模型卡标注 Apache-2.0，分发时保留其许可与说明。当前交付的是 Paddle 静态模型实验，尚未生成 ONNX 发布包，不可直接接 Android ORT。

输入图片先用 PIL ImageOps.exif_transpose 应用 EXIF 方向，再转换 RGB → BGR ndarray。所有返回 polygon 都属于这个正向尺寸；基线没有整板变换。行 crop 通过四点单应变换至矩形，不额外对竖行旋转。顶点顺序采用官方 DB 四点框顺序，参考 implementation 在 boardocr/inference.py。

检测模块：SDK TextDetection，张量逻辑输入 float32 NCHW，三个 BGR 通道；缩放与 shape 映射、32 对齐由官方 DetResizeForTest 实现；NormalizeImage 使用 scale=1/255，mean=[0.485,0.456,0.406]，std=[0.229,0.224,0.225]，之后 ToCHW。下载的 inference.yml 中 DB thresh=0.2、box_thresh=0.45、unclip_ratio=1.4、max_candidates=3000。输出是文本概率图，经 DBPostProcess 还原正向原图 dt_polys；当前接口只使用多边形，不把检测概率当识别置信度。

识别模块：SDK TextRecognition，固定输入 float32 [N,3,H,320]，H=48 或64，batch_size=1。先按高等比缩放短行，右侧补127.5灰值，宽行超过320时压缩宽度；这是固定宽参考实验，与 SDK 默认动态宽的预处理不同。SDK RecResizeImg 的静态入口再按同尺寸缩放，转 CHW，除255、减0.5、除0.5，因此填充归一化后恰为0。CTC输出由官方字典顺序解码，去除blank与连续重复，rec_score 是保留时间步概率的平均；不要擅自改成句子正确率。字典来自下载的 inference.yml/PostProcess.character_dict，不能混用v4/v5字典。

SDK模块返回字段：检测 dt_polys，识别 rec_text/rec_score。当前 Python 从 Result.json.res 读取并映射为项目 schema；B 将来对原生张量接入时，必须由实际导出模型读取张量名/shape/dtype，不能从 SDK 字段名反推 ONNX 输出名。W5 ONNX manifest 未完成，故此处不编造输出节点名。

置信阈值：--accept-threshold 默认0.9，仅生成 accepted/pending，不过滤低置信行。当前是规则初值，未做温度校准。固定宽48/64实验仍需要在完整课堂行级数据上复验，不凭数字子集选最终方案。

来源：

补充官方默认OCR流水线：tools/official_demo.py直接调用PaddleOCR，并明确指定small权重。实际返回text_det_params为limit_side_len=64、limit_type=min、max_side_limit=4000、thresh=0.3、box_thresh=0.6、unclip_ratio=1.5；这与上面的独立TextDetection模块配置不同。识别使用模型配置的48高度、官方动态宽度，不经过本项目recognition_canvas。该运行单独存放outputs/official_default/，其成绩与固定宽控制实验分开报告。原图4096×3072会因max_side_limit降至4000边界，这条官方运行提示保留在日志。

- 官方模型说明：https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/algorithm/PP-OCRv6/PP-OCRv6.en.md
- 官方小模型训练配置：https://github.com/PaddlePaddle/PaddleOCR/blob/main/configs/rec/PP-OCRv6/PP-OCRv6_small_rec.yml
- 模块 API：https://www.paddleocr.ai/main/en/version3.x/module_usage/text_recognition.html
- 当前实际前后处理：.venv/Lib/site-packages/paddlex/inference/models/text_recognition/processors.py，以及 text_detection/ 对应实现。

部署参考前后处理 golden 仍需包含模型输入张量与原始输出张量；目前五个 mock 是协议/UI夹具，不是 DB/CTC 数值一致性测试。真实样例的运行输出可作为回归快照，但模型准确性以人工标签为准。
