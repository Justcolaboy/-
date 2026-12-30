import sys,base64,html
sys.path.insert(0,'formula-eval')
from score import *
root=Path('formula-review');d=root/(root/'latest.txt').read_text().strip()
out=Path('Q:/课堂板书测试集-20261230/公式定位验收');out.mkdir(exist_ok=True)
files=list(csv.DictReader((root/'frozen.csv').open(encoding='utf-8-sig')))
for r in files:assert hashlib.sha256(Path(r['Path']).read_bytes()).hexdigest().upper()==r['Hash'],r['Path']
def read(f):
 a=[json.loads(x) for x in f.read_text('utf8').splitlines()]
 z={int(Path(r['image']).stem):r for r in a}
 assert len(z)==len(a) and all((r['model'],r['preprocess'],r['threads'])==('PP-FormulaNet-S','invert-stretch',4) and 'error' not in r for r in a)
 return z
m=read(root/'manual.jsonl');old=read(models/'measured/PP-FormulaNet-S-isolated-invert-stretch.jsonl')
assert len(m)==len(old)==27
print('frozen',len(files),'same',sum(m[i]['text']==old[i]['text'] for i in m),'manual',sum(canon(m[t['id']]['text'])==canon(t['ref']) for t in iso))
a=read(d/'run.jsonl');regions=load(d/'regions.json')
assert set(a)=={r['id'] for r in regions if r['boxes']}
rows=[];cards=[]
def img(p):
 return '<img src="data:image/png;base64,'+base64.b64encode(p.read_bytes()).decode()+'">'
for r,t in zip(regions,iso):
 i=r['id'];assert i==t['id'] and m[i]['sha256']==t['sha']
 if i in a:assert a[i]['sha256']==r['sha']
 ref=t['ref'];at=a.get(i,{}).get('text','');mt=m[i]['text']
 ac=canon(at)==canon(ref);mc=canon(mt)==canon(ref)
 rows.append([i,r['page'],r['source'],ref,at,int(ac),mt,int(mc),a.get(i,{}).get('ms',''),m[i]['ms']])
 def cell(p,s,ok):
  return '<td>'+((img(p)+'<br>'+html.escape(s)) if p.exists() else '未定位')+('<b> ✓</b>' if ok else ' ✗')+'</td>'
 cards.append(f'<tr><td>#{i} · {r["page"]}<br>{html.escape(ref)}</td>'+cell(d/'auto'/f'{i:02}.png',at,ac)+cell(wd/'isolated'/f'{i:02}.png',mt,mc)+'</tr>')
for z,k in [(a,5),(m,7)]:
 v=sorted(r['ms'] for r in z.values());print(len(z),sum(r[k] for r in rows),statistics.median(v),v[math.ceil(.95*len(v))-1],[r[0] for r in rows if r[k]])
n=sum(r[5] for r in rows);h=sum(r[7] for r in rows)
title=f'同批 27 条公式 · 自动正确 {n} 条，人工正确 {h} 条'
desc=f'来自 {len(set(r[1] for r in rows))} 张板书。自动组对全部 OCR 行定位，在标注行选择面积最大、同面积靠左的候选。{27-len(a)} 条未定位按错计。人工组沿用上轮在透视矫正行内划定的裁片。两组均采用 PP-FormulaNet-S、反色拉伸与同一套整式规范化规则。仅为桌面回放，未计人工操作时间。'
(out/'公式逐图对照.html').write_text('<!doctype html><meta charset=utf-8><title>公式定位验收</title><style>body{font:16px/1.6 system-ui;margin:4%;color:#142542}table{width:100%;table-layout:fixed;border-collapse:collapse}th{position:sticky;top:0;background:#e6f2ff}td,th{padding:14px;text-align:left;border-bottom:1px solid #ccd7e4;overflow-wrap:anywhere}img{max-width:100%;max-height:130px}b{color:green}</style><h1>'+title+'</h1><p>'+desc+'</p><table><tr><th style="width:24%">板书与标准答案</th><th>自动定位</th><th>人工框选</th></tr>'+''.join(cards)+'</table>','utf8')
(out/'逐条判定.json').write_text(json.dumps([dict(zip('编号 板书 原始框序号 标准答案 自动输出 自动正确 人工输出 人工正确 自动毫秒 人工毫秒'.split(),r)) for r in rows],ensure_ascii=False,indent=2),'utf8')
print(title,desc)
