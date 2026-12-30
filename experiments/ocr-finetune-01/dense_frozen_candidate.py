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
from collections import defaultdict
import subprocess
physical=json.loads((r.parent/'physical-line-audit.json').read_text('utf8'))
boards=json.loads((r/'boards.json').read_text('utf8'))
baseline=Path(r'R:\ocr-finetune-01\device-heldout-20261219')
regions={'classroom-19': ([0,18,1439,18,1439,570,0,570],1440,586),'classroom-15':([6,138,1243,220,1243,797,6,810],1244,1000)}
def recognize_exact(im,q):
 c=crop(im,q); h,w=c.shape[:2]
 original=rec_segments(c) if w>=16*h else rec(c)
 best=original
 def upgrade(value):
  return value[0].strip() and len(value[0])*5>=len(original[0])*4 and value[1]>=max(.50,best[1]+.06)
 if original[1]<.88 and w<16*h:
  required=int(np.ceil(48*w/h/32)*32)
  if required>320:
   a=recognition_canvas(c,48,min(required,768))
   wider=ocr.rec_profile.decode(ocr.rec(np.ascontiguousarray(((a.transpose(2,0,1)/255-.5)/.5)[None])))
   if upgrade(wider):best=wider
  gray=cv2.cvtColor(c,cv2.COLOR_BGR2GRAY)
  lo,hi=np.percentile(gray,[10,97])
  if best[1]<.88 and 12<=hi-lo<=200:
   adjusted=rec(contrast(c))
   if upgrade(adjusted):best=adjusted
 return original,best
def score(labels,pred):
 pairs={i:j for i,j,_ in match(labels,pred,.5)}
 return (len(labels)-len(pairs),len(labels),sum(distance(canon(g['text']),canon(pred[pairs[i]]['text'] if i in pairs else '')) for i,g in enumerate(labels) if g['text'] is not None),sum(len(canon(g['text'])) for g in labels if g['text'] is not None))
out={}
for d in boards:
 name=d['id']
 if name not in regions:continue
 im=cv2.imread(str(r/d['image'])); h,w=im.shape[:2]; sample=1
 while max(h,w)//sample>2048:sample*=2
 if sample>1:im=cv2.resize(im,(w//sample,h//sample),interpolation=cv2.INTER_AREA)
 iw,ih=im.shape[1],im.shape[0]
 q,pw,ph=regions[name]; poly=np.array(q).astype('float32').reshape(4,2) * np.array([iw/pw,ih/ph],dtype='float32')
 l,t=np.floor(poly.min(0)).astype(int); ri,b=np.ceil(poly.max(0)).astype(int); region=im[t:b,l:ri]
 raw=json.loads((baseline/(name+'.json')).read_text('utf-8-sig'))['after']
 results=[dict(x) for x in raw]
 changes=[]
 for x,result in zip(raw,results):
  quad=[[p[0]*iw/w,p[1]*ih/h] for p in x['polygon']]
  original,best=recognize_exact(im,quad)
  if best!=original:
   changes.append(dict(a=x['text'],b=best[0], oldscore=original[1],newscore=best[1]))
   result.update(text=best[0])
 profile=replace(ocr.det_profile,side_limit=1280)
 balanced=local(region)
 candidates=profile.decode(ocr.det(profile.preprocess(balanced)),(region.shape[1],region.shape[0]))
 recovered=[]
 for q in candidates:
  q=np.array(q)+[l,t]
  if cv2.pointPolygonTest(poly,tuple(q.mean(0)),False)<0:continue
  points=[[x*w/iw,y*h/ih] for x,y in q]
  candidate=Polygon(points)
  if any(candidate.intersection(shape).area>=min(candidate.area,shape.area)*.32 for x in raw+recovered if (shape:=Polygon(x['polygon'])).area>0):
   continue
  _,(content,confidence)=recognize_exact(im,q)
  if any(c.isalnum() for c in content) and len(content.strip())>=2 and confidence>=.72:
   recovered.append(dict(text=content,polygon=points,confidence=confidence))
 report={}
 for label_kind,labels in [('physical',physical[name]),('segments',[x for x in d['lines'] if not x['ignore']])]:
  report[label_kind]=[score(labels,x) for x in (raw,results,results+recovered)]
 print(name,report,'changes=',len(changes),'recoveries=',len(recovered),flush=True)
 out[name]=dict(report=report,changed=changes,added=recovered)
Path(r'R:\ocr-finetune-01\dense-frozen-candidate.json').write_text(json.dumps(out,ensure_ascii=False,indent=2),'utf8')

