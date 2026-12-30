from pathlib import Path
import sys,json,hashlib,subprocess,base64,math,cv2,numpy as np
from PIL import Image,ImageDraw
root=Path('formula-review');tag=hashlib.sha256((root/'FormulaRegions.kt').read_bytes()).hexdigest()[:10]
out=root/tag;out.mkdir(exist_ok=True);(out/'auto').mkdir(exist_ok=True)
(out/'FormulaRegions.kt').write_bytes((root/'FormulaRegions.kt').read_bytes())
def load(p):return json.loads(Path(p).read_text('utf-8-sig'))
pages={f.stem:load(f) for f in sorted(Path('luna2/results').glob('*.json'))}
z=[]
for k,d in pages.items():
 for j,r in enumerate(d['rows']):
  xy=np.asarray(r['polygon']);a,b=xy.min(0);c,e=xy.max(0)
  z.append('\t'.join(map(str,[k,j,a,b,c,e,base64.b64encode(r['text'].encode()).decode(),*xy.ravel()])))
ret=subprocess.run([sys.argv[1],'-cp','formula-review/loc.jar;'+sys.argv[2],'LocateKt'],input='\n'.join(z)+'\n',capture_output=True,text=True,encoding='utf8')
if ret.returncode:raise RuntimeError(ret.stderr)
pred={}
for line in ret.stdout.splitlines():
 k,n,l=line.split('\t')
 pred[k,int(n)]=[list(map(float,b.split(','))) for b in l.split(';') if b]
assert len(pred)==len(z)==906
(out/'full-predictions.json').write_text(json.dumps({k+':'+str(i):v for (k,i),v in pred.items()}),'utf8')
print(tag,len(pred),sum(bool(v) for v in pred.values()),sum(len(v) for v in pred.values()))
sheet=Image.new('RGB',(990,9*106),'#f5f7fa');draw=ImageDraw.Draw(sheet)
meta=load('formula-eval/manifest.json');items=[]
for t in meta:
 k,i,idx=t['page'],t['row'],t['id'];d=pages[k];j,r=next((j,r) for j,r in enumerate(d['rows']) if r['source_rows']==[i]);assert r['text']==t['baseline']
 boxes=pred[k,j];record=dict(id=idx,page=k,source=i,text=r['text'],boxes=boxes);items.append(record)
 x=(idx-1)%3*330;y=(idx-1)//3*106;draw.text((x,y+84),f'#{idx}  {len(boxes)} candidates',fill='black')
 if not boxes:continue
 q=max(boxes,key=lambda b:((b[2]-b[0])*(b[3]-b[1]),-b[0]))
 im=cv2.imdecode(np.fromfile(d['file'],np.uint8),1);im=cv2.resize(im,tuple(d['shape'][1::-1]),interpolation=cv2.INTER_AREA)
 pts=np.asarray(q[4:],np.float32).reshape(4,2);tl,tr,br,bl=pts;dist=lambda x,y:np.linalg.norm(x-y);w=max(2,math.floor(max(dist(tl,tr),dist(bl,br))+.5));h=max(2,math.floor(max(dist(tl,bl),dist(tr,br))+.5));dst=np.float32([[0,0],[w-1,0],[w-1,h-1],[0,h-1]]);patch=cv2.warpPerspective(im,cv2.getPerspectiveTransform(pts,dst),(w,h),flags=cv2.INTER_LINEAR,borderMode=cv2.BORDER_REPLICATE);a,b,c,e=q[:4]
 assert patch.size>0
 f=out/'auto'/f'{idx:02}.png';cv2.imwrite(str(f),patch);pic=Image.open(f);pic.thumbnail((325,83));sheet.paste(pic,(x,y))
 record.update(projected=q[4:],rect=[a,b,c,e],sha=hashlib.sha256(f.read_bytes()).hexdigest())
(out/'regions.json').write_text(json.dumps(items,ensure_ascii=False,indent=2),'utf8')
sheet.save(out/'sheet.jpg',quality=93)
(root/'latest.txt').write_text(tag,'ascii')
print(len(list((out/'auto').glob('*.png'))),'auto inputs')
