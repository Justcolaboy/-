# 对照截图的 W1 A 交付核对

截图作为任务参考清单，下面按实际证据记录；其中招人、群同步、真人培训等文字不是已执行记录。W1不做微调训练。

| 要求 | 本次交付 / 证据 | 状态 |
|---|---|---|
| PP-OCRv6 small det/rec | 官方权重、固定版本；默认流水线20张及48/64参考实验均实跑，模型hash见sources/model_hashes.json | 已运行 |
| 20张真实板书，48/64对比 | 中文数字20张与完整英文白板20张，各两种高度 | 已做公开数据实验；完整中文课堂行标注不足 |
| 原始框/文本/置信、JSON/日志 | outputs/{baseline,whiteboards}/raw/，inference.log | 已保留SDK原始字段；不是logits |
| 失败case截图与分析 | docs/failure_analysis.md → outputs/failure_cases/ | 8例，可追溯；未虚构反光/斜拍原因 |
| eval/ + README，一键运行 | eval/run.py；eval/week1.py --infer | 已实现 |
| IoU0.5、匹配文本CER | boardocr/metrics.py；CSV的cer_matched | 已实现；默认数据标注为字符级 |
| 分场景指标 | 中文真实标签；英文作者类别含table、diagram等 | 已输出；缺完整中文公式/反光/倾斜行级真值 |
| CSV + Markdown | outputs/eval/character_h{48,64}/；outputs/pages_h{48,64}.{csv,md} | 已生成 |
| 模型I/O、正向原图坐标 | docs/model_io.md；docs/interface.md | 已提供 |
| 一页标注规范与区域类型约定 | docs/annotation_v0.1.md | A草案，待与B审阅 |
| PPOCRLabel预标流程 | tools/annotation.py 导出/回导/质检 | 脚本可用；GUI未验证 |
| 培训2名标注员、50张试标 | 已提供规范/培训提纲/工具 | 待真人执行，无有效双标数据 |
| 50张试标、抽10%双标边界一致率≥85% | agreement工具可统计 | 未验收，不报虚构数值 |
| result_v0.1.json | schema/result_v0.1.json、samples/与20真实样例 | A草案可接入，待B确认冻结 |
| 8条接口契约 | docs/interface.md | 已提供，待双方确认 |
| 20张供B做mock的真实输出 | 交接ZIP的real_samples20/，各含输入/48/64/作者转写 | 已打包 |
| 80–120张数据池 | 下载100张中文数字及21张英文白板，共121张 | 已下载；另缺自有完整课堂数据 |
| repo、issue、周报、看板 | 本地Git已初始化、.github/、docs/weekly_template.md、project_board.md | 本地文件已建；未发布外部仓库 |

G1仍未通过：不能把代理标注当课堂行真值、把模型预标当独立双标、把A草案当双方冻结，也不能用已打包的英文样例证明中文课堂达标。
