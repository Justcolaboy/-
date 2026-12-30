from pathlib import Path
from PIL import Image, ImageDraw
from shapely.geometry import Polygon
from shapely.ops import unary_union
import csv,json
p=Path.cwd()
boards={r['id']:r for r in json.loads(Path('dataset/boards.json').read_text('utf8'))}
runs=json.loads(Path('evaluation-both.json').read_text('utf8'))
sums={}
for name,rows in runs.items():
 sums[name]={key:sum(r[key] for r in rows) for key in ('eligible','misses','chars','errors_with_missed','oracle_errors','matched_chars','matched_errors')}
Path('summary.json').write_text(json.dumps(sums,indent=2)+'\n','utf8')
with Path('逐行对照.csv').open('w',encoding='utf-8-sig',newline='') as f:
 writer=csv.writer(f);writer.writerow(['图片','行号','标注','基线已匹配','基线识别','微调已匹配','微调识别','基线编辑距离','微调编辑距离','基线用标注框识别','微调用标注框识别','微调预测覆盖标注框面积占比','相交候选数'])
 for a,b in zip(runs['current_onnx'],runs['fine_tuned'],strict=True):
  assert a['page']==b['page']
  board=boards[a['page']]
  refs={g['id']:g for g in board['lines']}
  preds=[Polygon(r['polygon']) for r in b['all_predictions']]
  with Image.open(p/'dataset'/board['image']) as source:
   w,h=source.size; im=source.convert('RGB');im.thumbnail((1500,1000))
  drawer=ImageDraw.Draw(im)
  for x,y in zip(a['details'],b['details'],strict=True):
   assert x['reference_id']==y['reference_id'] and x['gold']==y['gold']
   coords=refs[x['reference_id']]['polygon']
   line=Polygon(coords)
   hits=[r.intersection(line) for r in preds if r.is_valid and r.area>0 and r.intersects(line)]
   hits=[r for r in hits if r.area>0]
   coverage=round(unary_union(hits).area/line.area,3) if hits and line.area else 0
   writer.writerow([a['page'],x['reference_id'],x['gold'],x['matched'],x['prediction'],y['matched'],y['prediction'],x['errors'],y['errors'],x['oracle_prediction'],y['oracle_prediction'],coverage,len(hits)])
   pts=[(q[0]*im.width/w,q[1]*im.height/h) for q in coords]
   drawer.line(pts+pts[:1],fill='#40ff85' if y['matched'] else '#ff826d',width=3)
   drawer.text(pts[0],x['reference_id'],fill='white',stroke_width=1,stroke_fill='black')
  im.save(a['page']+'-留出评测.jpg',quality=90)
print(json.dumps(sums))
