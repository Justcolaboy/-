import csv,hashlib,json,subprocess,time
from pathlib import Path
from PIL import Image,ImageDraw
from shapely.geometry import Polygon
import evaluate as e
from math import ceil, floor
from dataclasses import replace
import sys

detail = "detail" in sys.argv[1:]
# Board corners in the inspection preview coordinate system.
selected_boards = {
    "classroom-19": ((1440, 586), [(0, 18), (1439, 18), (1439, 570), (0, 570)]),
    "classroom-15": ((1244, 1000), [(6, 138), (1243, 220), (1243, 797), (6, 810)]),
}

def detail_predictions(page, img, original_size):
    h, w = img.shape[:2]
    original_w, original_h = original_size
    (preview_w, preview_h), corners = selected_boards[page]
    board = e.np.array([(x * w / preview_w, y * h / preview_h) for x, y in corners], dtype=e.np.float32)
    left, top = e.np.floor(board.min(axis=0)).astype(int)
    right, bottom = e.np.ceil(board.max(axis=0)).astype(int)
    region = img[top:bottom, left:right]
    profile = replace(e.app.det_profile, side_limit=1280)
    boxes = profile.decode(e.app.det(profile.preprocess(region)), (right-left, bottom-top))
    predictions = []
    for box in boxes:
        quad = [[x + left, y + top] for x, y in box]
        center = e.np.mean(quad, axis=0)
        if e.cv2.pointPolygonTest(board, tuple(center), False) < 0:
            continue
        text = e.rec_on(e.app.rec, img, quad)
        polygon = [[x * original_w / w, y * original_h / h] for x, y in quad]
        predictions.append(dict(polygon=polygon, text=text))
    return predictions
root=Path.cwd()
cp=Path(r'Q:\board-note-handoff-2026-11-25\board-note\app\build\tmp\kotlin-classes\debug')
stdlib=next(Path(r'R:\gradle-home\caches\modules-2\files-2.1\org.jetbrains.kotlin\kotlin-stdlib\2.2.20').rglob('*.jar'))
jdk=Path(r'R:\jdk\jdk-21.0.13.1+2\bin\java.exe')
raw=json.loads(Path('evaluation-both.json').read_text('utf8'))['current_onnx']
# Separate audit of physical lines. The original 29 labelled spans are also scored unchanged.
physical={
 'classroom-19': ((1440,586),[
  ('19-row-a','2.计算 对角线法则',34,372,327,432),
  ('19-row-b','3.应用解方程组 克拉默法则',36,430,464,503),
  ('19-row-c','2.计算 对角线法则',783,267,1065,326),
  ('19-row-d','3.应用解方程组 克拉默法则',788,327,1237,384)
 ]),
 'classroom-15': ((1244,1000),[
  ('15-row-a','1.Th. 若f(x)满足 ①在[a,b]上连续 ②在(a,b)内可导',44,184,611,252),
  ('15-row-b',None,46,478,598,553),
  ('15-row-c','若a<b⇒…… 说明a<ξ<b',144,599,496,643),
  ('15-row-d','b<a⇒…… b<ξ<a',147,629,491,669),
  ('15-row-e','设x,y∈(0,π/2) 证明|tanx−tany|≥|x−y|',729,500,1100,535)
 ])}
def check_shape(page,shape,lines,w,h):
 w0,h0=shape
 return [dict(id=i,text=t,polygon=[[x*w/w0,y*h/h0] for x,y in ((l,a),(r,a),(r,b),(l,b))]) for i,t,l,a,r,b in lines]
annotations={}
for page in e.tests:
 im=e.cv2.imread(str(root/'dataset'/page['image']))
 h,w=im.shape[:2]
 shape,lines=physical[page['id']]
 annotations[page['id']]=check_shape(page,shape,lines,w,h)
Path('physical-line-audit.json').write_text(json.dumps(annotations,ensure_ascii=False,indent=2),'utf8')
def merge(boxes):
 stdin=''.join(' '.join(str(c) for p in box for c in p)+'\n' for box in boxes)
 ret=subprocess.run([str(jdk),'-cp',str(cp)+';'+str(stdlib),str(root/'MergeRunner.java')],
                    input=stdin,text=True,capture_output=True,check=True)
 return [[[p[i],p[i+1]] for i in range(0,8,2)] for p in
         ([float(v) for v in line.split()] for line in ret.stdout.splitlines())]
def score(gt,pred):
 pairs={i:j for i,j,_ in e.match(gt,pred,.5)}
 misses=len(gt)-len(pairs)
 errors=chars=0
 example=[]
 for i,r in enumerate(gt):
    if r['text'] is not None:
     text=e.canon(r['text'])
     got=pred[pairs[i]]['text'] if i in pairs else ''
     errors+=e.distance(text,e.canon(got));chars+=len(text)
    example.append(dict(id=r['id'],matched=i in pairs))
 return dict(lines=len(gt),misses=misses,chars=chars,errors=errors,results=example)
report={}
for before in raw:
 page=next(r for r in e.tests if r['id']==before['page'])
 id=page['id']
 img=e.cv2.imread(str(root/'dataset'/page['image']))
 h,w=img.shape[:2];factor=1
 while max(h,w)//factor>2048:factor*=2
 if factor>1:img=e.cv2.resize(img,(w//factor,h//factor),interpolation=e.cv2.INTER_AREA)
 predictions=detail_predictions(id, img, (w,h)) if detail else before['all_predictions']
 scoring_before=[r for r in predictions if r['text'].strip()] if detail else predictions
 coords=merge([r['polygon'] for r in predictions])
 orig={tuple(c for p in r['polygon'] for c in p):r['text'] for r in predictions}
 combined=[]
 after=[]
 for poly in coords:
  key=tuple(c for p in poly for c in p)
  if key in orig:
   text=orig[key]
  else:
   clips=[[min(w,max(0,x)),min(h,max(0,y))] for x,y in poly]
   quad=[[x*img.shape[1]/w,y*img.shape[0]/h] for x,y in clips]
   text=e.rec_on(e.app.rec,img,quad)
   covered=Polygon(poly)
   fragments=[j for j,r in enumerate(predictions) if (pg:=Polygon(r['polygon'])).area>0 and
              pg.intersection(covered).area/pg.area>.54]
   combined.append(dict(fragments=fragments,text=text,polygon=clips))
   poly=clips
  if not detail or text.strip():
   after.append(dict(polygon=poly,text=text))
 old=[l for l in page['lines'] if not l['ignore']]
 new=annotations[id]
 report[id]=dict(original_before=score(old,scoring_before),original_after=score(old,after),
                 physical_before=score(new,scoring_before),physical_after=score(new,after),
                 before_count=len(scoring_before),after_count=len(after),joined=combined)
 if detail:
  (root/(id+'-detail-predictions.json')).write_text(json.dumps(predictions,ensure_ascii=False,indent=2),'utf8')
 im=Image.open(root/'dataset'/page['image']).convert('RGB');im.thumbnail((1500,1050))
 d=ImageDraw.Draw(im)
 for i,item in enumerate(combined,1):
  pts=[(x*im.width/w,y*im.height/h) for x,y in item['polygon']]
  d.line(pts+pts[:1],fill='#00edff',width=3);d.text(pts[0],str(i),fill='white',stroke_width=1,stroke_fill='black')
 for i,item in enumerate(new,1):
  pts=[(x*im.width/w,y*im.height/h) for x,y in item['polygon']]
  d.line(pts+pts[:1],fill='#ffd350',width=2)
 im.save(root/(id+('-detail-merge.jpg' if detail else '-merge.jpg')),quality=94)
 print(id,[(k,v['misses'],v['lines'],v['errors'],v['chars']) for k,v in report[id].items() if isinstance(v,dict)],len(combined),flush=True)
(root/('merge-detail-audit.json' if detail else 'merge-audit.json')).write_text(json.dumps(report,ensure_ascii=False,indent=2),'utf8')
