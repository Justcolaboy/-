"""Page CER: separate from spatially matched line CER; explicit whitespace rule."""
import sys
import argparse
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from boardocr.common import load,save,distance,normalize,ROOT,validate
import json
import csv

def main():
    p=argparse.ArgumentParser(); p.add_argument('predictions'); p.add_argument('--out',required=True); a=p.parse_args()
    records={r['id']:r for r in [json.loads(x) for x in (ROOT/'data/public/whiteboards/metadata.jsonl').read_text(encoding='utf-8').splitlines()]}
    rows=[]
    for sample in load(ROOT/'data/whiteboards20.json')['samples']:
        record=records[sample['id'].removeprefix('whiteboard-')]
        result=validate(load(Path(a.predictions)/(sample['id']+'.json')))
        if result['image']['id']!=sample['id']:raise ValueError('Prediction image id mismatch')
        if result['status']=='error' and result['error']['code']!='NO_TEXT':raise ValueError('Inference error')
        gt=' '.join(normalize(record['transcription']).split())
        pred=' '.join(normalize(' '.join(b['text'] for b in sorted(result['blocks'],key=lambda b:b['order']))).split())
        rows.append(dict(id=sample['id'],chars=len(gt),edits=distance(gt,pred),scenes=sample['scenes']))
    chars=sum(r['chars'] for r in rows); edits=sum(r['edits'] for r in rows)
    by_scene={}
    for scene in sorted({s for r in rows for s in r['scenes']}):
        group=[r for r in rows if scene in r['scenes']]; gc=sum(r['chars'] for r in group); ge=sum(r['edits'] for r in group)
        by_scene[scene]=dict(images=len(group),chars=gc,edits=ge,page_cer=ge/gc if gc else None)
    save(a.out,dict(images=len(rows),chars=chars,edits=edits,page_cer=edits/chars if chars else None,per_image=rows,by_scene=by_scene,
        normalization='NFC; all whitespace runs collapsed to one ASCII space; case/punctuation retained',
        scope='Page reading-order CER on author transcriptions. No spatial matching, no detection F1; not comparable to character/line CER.'))
    table=[dict(scope='overall',name='all',images=len(rows),chars=chars,edits=edits,page_cer=edits/chars if chars else None)]
    table += [dict(scope='scene',name=k,**v) for k,v in by_scene.items()]
    table += [dict(scope='image',name=r['id'],images=1,chars=r['chars'],edits=r['edits'],page_cer=r['edits']/r['chars'] if r['chars'] else None) for r in rows]
    with Path(a.out).with_suffix('.csv').open('w',encoding='utf-8-sig',newline='') as f:
        writer=csv.DictWriter(f,fieldnames=list(table[0]));writer.writeheader();writer.writerows(table)
    text='# 英文整页转写评测\n\n没有行框，不计算IoU/F1；与字符框/行级CER分开解释。NFC规范化，连续空白折叠成一个空格，保留大小写和标点。\n\n| 范围 | 名称 | 图片数 | 字符数 | 编辑距离 | 整页CER |\n|---|---|---:|---:|---:|---:|\n'
    for row in table:
        if row['scope']=='image':continue
        value='null' if row['page_cer'] is None else f"{row['page_cer']:.4f}"
        text+=f"| {row['scope']} | {row['name']} | {row['images']} | {row['chars']} | {row['edits']} | {value} |\n"
    Path(a.out).with_suffix('.md').write_text(text,encoding='utf-8')

if __name__=='__main__':main()
