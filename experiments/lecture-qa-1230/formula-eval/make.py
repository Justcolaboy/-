import sys
sys.path.insert(0,'review2')
from audit import *
from boardocr.inference import crop
import cv2
from PIL import ImageDraw
out=Path('formula-eval')
sheet=Image.new('RGB',(1050,9*112),'#eee')
draw=ImageDraw.Draw(sheet)
meta=[]
for idx,r in enumerate(csv.DictReader(open('review2/formula.csv',encoding='utf-8-sig')),1):
 k=r['页'];d=old[k];g=groups[r['分组']][k];a=int(r['序号'])-1
 j=next(j for i,j,v in match(g,d['rows']) if i==a)
 box=d['rows'][j]['polygon']
 im=cv2.imdecode(np.fromfile(d['file'],np.uint8),1);im=cv2.resize(im,tuple(d['shape'][1::-1]),interpolation=cv2.INTER_AREA)
 c=crop(im,box);f=out/'crops'/f'{idx:02}.png'
 cv2.imwrite(str(f),c)
 meta.append(dict(id=idx,page=k,row=j,quad=box,reference=r['参考'],baseline=r['之后'],sha=hashlib.sha256(f.read_bytes()).hexdigest()))
 pic=Image.open(f);pic.thumbnail((345,89));x=(idx-1)%3*350;y=(idx-1)//3*112;sheet.paste(pic,(x,y));draw.text((x,y+89),f'{idx} {k} {c.shape[1]}x{c.shape[0]}',fill='black')
sheet.save(out/'sheet.jpg',quality=96)
(out/'manifest.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2),'utf8')
print(len(meta),len(set(d['page'] for d in meta)),len(set(d['sha'] for d in meta)))
