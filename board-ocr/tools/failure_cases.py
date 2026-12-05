"""Produce reproducible failure evidence; distinguish observations from causes."""
import sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from PIL import Image,ImageOps,ImageDraw
from boardocr.common import ROOT,load,save
from boardocr.metrics import match

def draw_overlay(source,pred,gt,target):
    with Image.open(source) as img:image=ImageOps.exif_transpose(img).convert('RGB')
    scale=min(1,1000/image.width); image=image.resize((round(image.width*scale),round(image.height*scale)))
    draw=ImageDraw.Draw(image)
    for prefix,items,color in [('G',gt,'#00c95f'),('P',pred,'#ff4040')]:
        for i,item in enumerate(items):
            points=[(x*scale,y*scale) for x,y in item['polygon']]
            draw.line(points+[points[0]],fill=color,width=3)
            draw.text(points[0],prefix+str(i),fill=color,stroke_width=1)
    image.save(target)

def main():
    target=ROOT/'outputs/failure_cases';target.mkdir(parents=True,exist_ok=True)
    text='# W1 失败样例分析\n\n来自实际H=48输出，按错误量选样；红框为预测P，绿框为已有字符真值G。原图只按宽度缩小显示，模型输入仍是原始正向图。截图显示现象，不能单凭模型错误断言反光或模糊是原因。\n\n'
    manifest=load(ROOT/'data/baseline20.json'); numeric={s['id']:s for s in manifest['samples']}
    report=load(ROOT/'outputs/eval_h48.json')
    cases=[]
    for row in sorted(report['per_image'],key=lambda r:(r['edits'],r['fn']),reverse=True)[:4]:
        sid=row['id']; sample=numeric[sid]; gt=load(ROOT/'data'/sample['annotation'])['lines']; pred=load(ROOT/f'outputs/baseline/h48/{sid}.json')['blocks']
        pairs=match(gt,pred); gi={i for i,j,v in pairs};pi={j for i,j,v in pairs}
        details=dict(id=sid,annotation_level='character',counts=row,
            matched=[dict(gt_index=i,pred_index=j,iou=v,reference=gt[i]['text'],prediction=pred[j]['text']) for i,j,v in pairs],
            unmatched_gt=[i for i in range(len(gt)) if i not in gi],unmatched_predictions=[j for j in range(len(pred)) if j not in pi])
        save(target/(sid+'.json'),details); cases.append(details)
        draw_overlay(ROOT/'data'/sample['image'],pred,gt,target/(sid+'.png'))
        text+=f"## {sid}：字符框漏检与识别错误\n\nTP={row['tp']}，FP={row['fp']}，FN={row['fn']}，匹配字符编辑距离={row['matched_edits']}。字符框与OCR文本行粒度可能冲突；不能把所有FN解释为行检测失败。匹配文本与漏检索引见同名JSON。\n\n![{sid}]({sid}.png)\n\n"
    pages=load(ROOT/'outputs/pages_h48.json')
    samples={s['id']:s for s in load(ROOT/'data/whiteboards20.json')['samples']}
    for row in sorted(pages['per_image'],key=lambda r:r['edits']/max(1,r['chars']),reverse=True)[:4]:
        sid=row['id']; pred=load(ROOT/f'outputs/whiteboards/h48/{sid}.json')['blocks']
        draw_overlay(ROOT/'data'/samples[sid]['image'],pred,[],target/(sid+'.png'))
        save(target/(sid+'.json'),dict(**row,predicted_text=' '.join(b['text'] for b in pred),
            observation='整页转写与预测不一致；可能同时含识别、漏检、阅读顺序与作者标点约定差异，尚未逐行裁决。'))
        text+=f"## {sid}：完整笔记转写偏差\n\n场景标签：{', '.join(samples[sid]['scenes'])}；整页CER={row['edits']/max(1,row['chars']):.4f}，编辑距离={row['edits']}。没有人工行框，无法分离检测与识别贡献。\n\n![{sid}]({sid}.png)\n\n"
    text+='## 已查看截图的具体观察\n\nzhnum-0012：上方和中间的多枚数字分别被合为长行框，而原标注逐字符画框，存在明确粒度冲突。因此本字符框代理F1不能当文本行检测F1。whiteboard-02：预测框覆盖多条英文手写长行，并包含单独的短行片段；需要对照整页作者转写检查错字与阅读顺序，尚无行框可判定检测指标。\n\n## 仍缺的场景证据\n\n已知英文来源包含table/diagram/flowchart等作者标签；中文数据只有粉笔数字。尚未建立人工确认的反光、倾斜、多公式课堂行级测试集，这些类别不能标为已评测通过。后续优先补实际课堂照片，按固定板面分组划分，先人工转写和行框再评测。\n'
    (target/'README.md').write_text(text,encoding='utf-8')
    (ROOT/'docs/failure_analysis.md').write_text('# W1 失败样例\n\n[打开8个实际失败样例与截图](../outputs/failure_cases/README.md)。快照另随交接ZIP的failure_cases/目录分发。\n\n数字基线的主要问题是漏检、框粒度冲突与错字；完整英文笔记还受阅读顺序影响。当前没有足够人工证据将具体错误归因于反光或倾斜，也未验证完整中文公式/表格。\n',encoding='utf-8')
    print('Generated 8 failure cases:',target)

if __name__=='__main__':main()
