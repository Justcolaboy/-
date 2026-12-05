"""One-command W1 evaluation; works independently of current working directory."""
import argparse
import csv
import sys
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'board-ocr'))
from boardocr.common import load
from boardocr.evaluate import evaluate
from boardocr.metrics import aggregate

def write_report(report,folder):
    folder=Path(folder); folder.mkdir(parents=True,exist_ok=True)
    rows=[]
    def add(scope,name,stats,images):
        rows.append(dict(scope=scope,name=name,images=images,tp=stats['tp'],fp=stats['fp'],fn=stats['fn'],
            precision=stats['precision'],recall=stats['recall'],f1=stats['f1'],
            cer_matched=stats['matched_cer'],cer_with_detection_errors=stats['cer']))
    add('overall',report['dataset'],report['overall'],report['images'])
    for name,stats in report['by_scene'].items():
        add('scene',name,stats,sum(name in r['scenes'] for r in report['per_image']))
    for row in report['per_image']:add('image',row['id'],aggregate([row]),1)
    with (folder/'metrics.csv').open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.DictWriter(f,fieldnames=list(rows[0])); w.writeheader(); w.writerows(rows)
    def fmt(value):return 'null' if value is None else f'{value:.4f}'
    text=f"# {report['dataset']} 评测\n\n图片数：{report['images']}；标注粒度：{', '.join(report['annotation_levels'])}。\n\n"
    text+='IoU≥0.5 最大数量一对一匹配。主 CER 仅统计匹配成功文本；同时报告召回率，避免漏检导致 CER 看起来偏低。扩展 CER 额外计入漏检和误检，不与主 CER 混用。NFC 规范化，保留空格、标点和大小写。无分母记 null。\n\n'
    text+='| 范围 | 名称 | 图片数 | Precision | Recall | F1 | CER（匹配） | 扩展 CER |\n|---|---|---:|---:|---:|---:|---:|---:|\n'
    for r in rows:
        if r['scope']=='image':continue
        text+=f"| {r['scope']} | {r['name']} | {r['images']} | {fmt(r['precision'])} | {fmt(r['recall'])} | {fmt(r['f1'])} | {fmt(r['cer_matched'])} | {fmt(r['cer_with_detection_errors'])} |\n"
    text+='\n只有真实存在的场景标签才参与统计。当前数据若没有 formula/glare/tilt 标签，就不产出这些场景的虚构指标。普通/公式多/表格/反光/倾斜应由人工看图标注；多标签图片可同时计入多个场景，场景样本数不可相加当总数。逐图数据见 metrics.csv，原始计数见 metrics.json。\n'
    (folder/'report.md').write_text(text,encoding='utf-8')

def main():
    p=argparse.ArgumentParser(); p.add_argument('--manifest',type=Path,default=ROOT/'data/baseline20.json')
    p.add_argument('--predictions',type=Path,default=ROOT/'outputs/baseline/h48'); p.add_argument('--out',type=Path,default=ROOT/'outputs/eval/character_h48')
    a=p.parse_args(); a.out.mkdir(parents=True,exist_ok=True)
    report=evaluate(a.manifest,a.predictions,a.out/'metrics.json'); write_report(report,a.out)
    print(a.out/'report.md')

if __name__=='__main__':main()
