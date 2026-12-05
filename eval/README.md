# W1 评测入口

安装 board-ocr/requirements.txt 后，项目根目录一条命令可评估已有预测：

```powershell
.\.venv\Scripts\python.exe eval/run.py
```

默认读取 data/baseline20.json 与 outputs/baseline/h48，生成 outputs/eval/character_h48/metrics.csv、metrics.json、report.md。CSV含总计、真实场景标签和逐图数据。路径默认相对脚本所在项目，命令可从任意工作目录执行。

```powershell
.\.venv\Scripts\python.exe eval/run.py --manifest data/baseline20.json --predictions outputs/baseline/h64 --out outputs/eval/character_h64
```

真实课堂行标注沿用根目录 README.md 的 manifest 和 lines 格式，annotation_level=line。输入图像先应用EXIF，GT与预测必须处在相同正向原图坐标系。调用时传入对应 manifest 与预测目录。

口径：IoU≥0.5 多边形一对一匹配，检测Precision/Recall/F1；**主CER只计算匹配成功的文本**，字段cer_matched。另列cer_with_detection_errors，与历史JSON中的cer对应。两项显式命名，不能混报。跨图按字符总数加权。漏文件、无效预测、重复ID、图像ID错配直接报错，禁止静默跳过。

当前默认数据为中文数字字符框代理实验，不能称为完整课堂文本行评测。英文白板只有整页转写，使用 board-ocr/tools/eval_pages.py 单独计算整页CER，不强行生成空间IoU指标。

完整实验、CSV、错例、原始输出、交接包一键重建：

```powershell
.\.venv\Scripts\python.exe eval/week1.py --infer
```

数据已经下载并完成推理时可省略 --infer，只重建评测和交接材料。首次运行前按根目录README下载两份公开数据。
