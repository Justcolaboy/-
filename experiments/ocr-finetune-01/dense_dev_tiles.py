import json,sys,unicodedata
from pathlib import Path
from dataclasses import replace
import cv2,numpy as np,onnxruntime as ort
ort.set_default_logger_severity(3)
from shapely.geometry import Polygon
sys.path.insert(0,r'R:\a-publish-1218\board-ocr')
from boardocr.onnx_reference import DesktopOcr
from boardocr.metrics import iou,match
from boardocr.common import distance
from boardocr.inference import crop,recognition_canvas
m=Path(r'R:\ocr-stage1\model_package')
r=Path(r'R:\ocr-finetune-01\dataset')
ocr=DesktopOcr(m/'det.onnx',m/'rec.onnx',m/'det.yml',m/'rec.yml')
def canon(text):
 return ''.join(c for c in unicodedata.normalize('NFKC',text).replace('−','-') if not c.isspace())
def contrast(im):
 lo,hi=np.percentile(cv2.cvtColor(im,cv2.COLOR_BGR2GRAY),[10,97])
 return np.clip((im.astype(np.float32)-lo)*255/(hi-lo),0,255).astype('uint8') if hi-lo>=12 else im
def local(im):
 lab=cv2.cvtColor(im,cv2.COLOR_BGR2LAB)
 lab[:,:,0]=cv2.createCLAHE(clipLimit=2,tileGridSize=(8,8)).apply(lab[:,:,0])
 return cv2.cvtColor(lab,cv2.COLOR_LAB2BGR)
def rec(im):
 x=recognition_canvas(im,48,320)
 return ocr.rec_profile.decode(ocr.rec(np.ascontiguousarray(((x.transpose(2,0,1)/255-.5)/.5)[None])))
def rec_segments(im):
 h,w=im.shape[:2]; count=min(8,int(np.ceil(w/(7*h))))
 if count==1:return rec(im)
 gray=cv2.cvtColor(im[round(.08*h):round(.87*h)],cv2.COLOR_BGR2GRAY)
 _,ink=cv2.threshold(gray,0,1,cv2.THRESH_BINARY_INV|cv2.THRESH_OTSU)
 density=cv2.GaussianBlur(ink.mean(axis=0).astype(np.float32)[None],(5,1),0)[0]
 if ink.mean()>.54:density=1-density
 cuts=[0]
 for j in range(1,count):
  target=j*w/count
  rng=range(max(cuts[-1]+h,round(target-.6*h)),min(w-h,round(target+.6*h))+1)
  cuts.append(min(rng,key=lambda x:density[x]+.12*abs(x-target)/h))
 cuts.append(w)
 v=[rec(im[:,a:b]) for a,b in zip(cuts[:-1],cuts[1:])]
 return ''.join(s for s,c in v),sum(len(s)*c for s,c in v)/max(1,sum(len(s) for s,c in v))
def recognize(im,q):
 c=crop(im,q); w,h=c.shape[1],c.shape[0]
 normal=rec_segments(c) if w>=16*h else rec(c)
 shadow=rec_segments(contrast(c)) if w>=16*h else rec(contrast(c))
 seg=ocr.rec_profile.decode(ocr.rec(np.ascontiguousarray(((recognition_canvas(c,48,min(768,max(384, int(np.ceil(48*w/h/32)*32))),).transpose(2,0,1)/255-.5)/.5)[None]))) if w>=6.67*h else normal
 return normal,shadow,seg
regions = {'classroom-01':(110,238,670,955,810,1000),'supplement-12':(107,219,1418,892,1461,1100)}
report={}
for d in json.loads((r/'boards.json').read_text('utf8')):
 name=d['id']
 if name not in regions and name!='classroom-11':continue
 im=cv2.imread(str(r/d['image'])); h,w=im.shape[:2]; sample=1
 while max(h,w)//sample>2048:sample*=2
 if sample>1:im=cv2.resize(im,(w//sample,h//sample),interpolation=cv2.INTER_AREA)
 iw,ih=im.shape[1],im.shape[0]
 l,t,ri,b,pw,ph=regions.get(name,(65,390,1345,965,1440,966)); l,t,ri,b=round(l*iw/pw),round(t*ih/ph),round(ri*iw/pw),round(b*ih/ph)
 region=im[t:b,l:ri]
 refs=[x for x in d['lines'] if not x['ignore']]
 trials={}
 for mode,view,side in [('baseline',region,1280),('tiles',region,1280),('local-tiles',local(region),1280)]:
  det=replace(ocr.det_profile,side_limit=side)
  if mode=='baseline':
   boxes=det.decode(ocr.det(det.preprocess(view)),(view.shape[1],view.shape[0]))
  else:
   width=view.shape[1]
   boxes=[]
   for start,end in ((0,round(width*.66)),(round(width*.34),width)):
    tile=view[:,start:end]
    for q in det.decode(ocr.det(det.preprocess(tile)),(tile.shape[1],tile.shape[0])):
     x1,y1=np.min(q,0); x2,y2=np.max(q,0)
     margin=max(2,(y2-y1)*.42)
     if (start>0 and x1<margin) or (end<width and x2>tile.shape[1]-margin):continue
     boxes.append([[x+start,y] for x,y in q])
  results=[]
  for q in boxes:
   quad=[[x+l,y+t] for x,y in q]
   pred=recognize(im,quad)
   results.append(dict(polygon=[[x*w/iw,y*h/ih] for x,y in quad],text=pred[0][0],variants=pred))
  trials[mode]=results
 def measure(boxes,recvariant):
  pairs=match(refs,boxes,.5); lookup={i:j for i,j,v in pairs}
  errors=0; chars=0
  for i,ref in enumerate(refs):
   if not ref['text']:continue
   expected=canon(ref['text']); chars+=len(expected)
   if i not in lookup: errors+=len(expected); continue
   normal,shadow,seg=boxes[lookup[i]]['variants']
   best=normal
   if recvariant!='raw':
    for candidate in (shadow,seg):
     if candidate[0] and candidate[0]!=best[0] and candidate[1]>=best[1]+float(recvariant) and len(candidate[0])>=len(normal[0])*.8:
      best=candidate
   errors+=distance(expected,canon(best[0]))
  return (len(refs)-len(pairs),len(refs),errors,chars,len(boxes))
 for mode,results in trials.items():
  print(name,mode,[measure(results,margin) for margin in ('raw','.03','.06','.10')],flush=True)
  if mode=='baseline':continue
  for threshold in [.5,.6,.7,.8]:
   exposed=[p for p in results if p['variants'][0][1]>=threshold and len(canon(p['text']))>=2 and not any(Polygon(p['polygon']).intersection(Polygon(g['polygon'])).area>=min(Polygon(p['polygon']).area,Polygon(g['polygon']).area)*.32 for g in trials['baseline'])]
   print(name,'extra',mode,threshold,measure(trials['baseline']+exposed,'raw'),[str(p["text"]) for p in exposed],flush=True)
 report[name]=trials
Path(r'R:\ocr-finetune-01\dense-dev-tiles.json').write_text(json.dumps(report, ensure_ascii=False,indent=2),'utf8')


