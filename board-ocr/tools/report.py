import sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from boardocr.common import ROOT, load

def main():
    rows=[]
    for h in (48,64):
        p=ROOT/f'outputs/eval_h{h}.json'
        if not p.exists(): continue
        report=load(p); r=report['overall']
        matched='null' if r['matched_cer'] is None else f"{r['matched_cer']:.4f}"
        rows.append(f"| {h} | {report['images']} | {r['tp']} | {r['fp']} | {r['fn']} | {r['precision']:.4f} | {r['recall']:.4f} | {r['f1']:.4f} | {matched} | {r['cer']:.4f} |")
    text='''# W1 A 基线报告

数据：Cute-Cube/blackboard-zhnum-datasets 的 C_blackboard_1280 官方 val 集前 20 张（文件名字典序）。真实粉笔黑板照片，仅一至十。下载 100 张形成公开开发池，图片 SHA256、固定 commit 和许可见 docs/sources/public_data_inventory.json。未用于训练或调参，不充当封存测试集。

**适用范围：字符框代理基线。原始标注是 YOLO 字符框，并非课堂文本行标注；不能据此判断通用行检测/CER 达标，也不能宣布 G1 通过。** 单模型可能把多个字符合为一行，此类粒度冲突会增加 FP/FN，需结合错例判断。当前场景仅 blackboard/chinese_numeral，分场景数值重复且不覆盖反光、双栏或公式。

实验：同一官方 PP-OCRv6_small_det 检测输出与行裁剪，分别送官方 PP-OCRv6_small_rec，input_shape=(3,48,320)/(3,64,320)，短行按高等比缩放、右侧补 127.5 灰值，宽度超过 320 时压缩到 320。CPU FP32、4 线程、关闭 MKLDNN。使用官方权重与 SDK 模块，固定宽参考前处理不同于 SDK 默认动态宽流水线，不代表官方默认精度。高度实验使用相同权重，不是重新训练对比。

指标：多边形 IoU≥0.5，最大数量一对一匹配、再以 IoU 打破同数量平局；主 CER 仅统计匹配成功文本的编辑距离，除以匹配真值字符数，必须和召回率一起读。扩展 CER 在匹配编辑距离基础上计入漏检真值字符数和误检预测字符数，除以全部有效真值字符数，可能超过1。历史JSON字段matched_cer对应主CER、cer对应扩展CER；新CSV显式命名cer_matched/cer_with_detection_errors。NFC规范化，不去标点空格、不改大小写；无分母记null。

| 输入高度 | 图片数 | TP | FP | FN | Precision | Recall | F1 | CER（匹配） | 扩展 CER |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
'''
    text+='\n'.join(rows) if rows else '| 尚未完成推理 | — | — | — | — | — | — | — | — | — |'
    text+='''

复现命令见 README.md。原始 JSON、分场景与逐图计数在 outputs/eval_h48.json、eval_h64.json，推理参数和依赖版本在 outputs/baseline/run.json。outputs/ 不进 Git；共享报告时应另行附上这些文件。

计时为桌面参考，包含 Python 和读写开销，不作为纯模型延迟或 Android 性能。没有真机 PSS 或 APK 基线（属于 B）。未基于本小样本选择最终输入高度；需要完整中文课堂行标注和更多场景后再定。

交付：eval/ 提供一键入口和CSV/Markdown；outputs/baseline/raw及outputs/whiteboards/raw保存官方SDK的det/rec后处理原始字段，未冒充原始神经网络logits；inference.log保存重跑日志。outputs/failure_cases含8例叠框截图及可追溯计数，docs/failure_analysis.md为入口。交接ZIP包含20张完整英文白板的输入和双高度JSON。

G1：公开数据代理实验与工程脚本可检查；20 张完整中文课堂行级真值、50 张试标及10%独立双标、≥85% 边界一致率、真人培训、五张人工审核真实模型 golden、双方 schema 冻结仍未完成。B 的 mock UI 验收不在本次范围。
'''
    pages=[]
    for h in (48,64):
        path=ROOT/f'outputs/pages_h{h}.json'
        if path.exists():
            r=load(path)
            pages.append(f"| {h} | {r['images']} | {r['chars']} | {r['edits']} | {r['page_cer']:.4f} |")
    if pages:
        text+='''

## 完整英文白板补充实验

来源：danielrosehill/Whiteboard-OCR-Few-Shot-Learning 的 hf-dataset，作者公开 CC-BY-4.0，下载21张，前20张按作者编号作为开发实验。作者为同一书写者，均为英文，包含连续文本、列表和图示；不代表中文课堂泛化能力。固定commit、图片hash见 sources/whiteboards_inventory.json，未训练或调参。

作者只给整页转写、没有行框。因此这里计算整页阅读顺序CER：按输出order拼接，各类连续空白折叠成一个ASCII空格，保留大小写和标点，再算整页编辑距离。该指标包含阅读顺序错误，不做IoU匹配，也不报告行检测F1，不能与上面的字符框CER直接比较。作者转写可能存在标点或布局约定差异，结果需人工复核。

| 高度 | 图片数 | 真值字符数 | 编辑距离 | 整页CER |
|---|---:|---:|---:|---:|
'''+ '\n'.join(pages)+'\n\n复现：先运行 tools/fetch_whiteboards.py，再对 data/whiteboards20.json 运行 run，最后用 tools/eval_pages.py 分别处理 h48/h64 目录。完整命令见 README.md。\n'
    official=ROOT/'outputs/pages_official_default.json'
    if official.exists():
        r=load(official)
        text+=f'''\n## 官方默认流水线基线\n\n另直接调用PaddleOCR官方OCR流水线，明确指定small det/rec，关闭可选方向与整板矫正，沿用官方默认检测/识别前后处理（识别H=48、动态宽度）。同一20张完整英文白板，整页CER={r['page_cer']:.4f}，编辑距离={r['edits']}，真值字符数={r['chars']}。其原始输出和日志在outputs/official_default/；不是固定宽48/64控制实验，不能只把差异归因于高度。\n\n该实验验证官方demo链路可运行，不代表中文课堂行级验收。命令：`.venv/Scripts/python.exe board-ocr/tools/official_demo.py`。\n'''
    (ROOT/'docs/baseline_report.md').write_text(text,encoding='utf-8')

if __name__=='__main__': main()
