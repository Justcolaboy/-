import json,sys,time,cv2,numpy as np
from pathlib import Path
from dataclasses import replace
from PIL import Image
import onnxruntime as ort
ort.set_default_logger_severity(3)
sys.path.insert(0,r'R:\a-publish-1218\board-ocr')
from boardocr.onnx_reference import DesktopOcr
from boardocr.metrics import iou,match
from boardocr.common import distance
from boardocr.inference import crop,recognition_canvas
m=Path(r'R:\ocr-stage1\model_package')
ocr=DesktopOcr(m/'det.onnx',m/'rec.onnx',m/'det.yml',m/'rec.yml')
labels=Path(r'Q:\A阶段1-板书标注\新增样本与首批标注\原图核对初稿')
out=Path(r'R:\ocr-stage2')
rows=[]
for id,src in [('classroom-01',r'R:\annotation-phase1\upright'),('supplement-12',r'R:\annotation-phase2')]:
 gt=json.loads((labels/(id+'.json')).read_text('utf8'))['lines']
 path=Path(src)/(id+'.png')
 with Image.open(path) as raw:
  orig=raw.size
  sample=1
  while max(orig)//sample>2048:sample*=2
  im=np.asarray(raw.resize(tuple(s//sample for s in orig),Image.Resampling.BOX))[:,:,::-1].copy()
 roi = (110,238,670,955,810,1000) if id=='classroom-01' else (107,219,1418,892,1461,1100)
 l,t,r,b,iw,ih=roi
 left=round(l*im.shape[1]/iw);top=round(t*im.shape[0]/ih)
 right=round(r*im.shape[1]/iw);bottom=round(b*im.shape[0]/ih)
 region=im[top:bottom,left:right]
 def rec(q,mode):
  imc = crop(im,q)
  if mode=='inverse': imc=255-imc
  if mode=='clahe':
   lab=cv2.cvtColor(imc,cv2.COLOR_BGR2LAB)
   lab[:,:,0]=cv2.createCLAHE(clipLimit=2,tileGridSize=(8,4)).apply(lab[:,:,0])
   imc=cv2.cvtColor(lab,cv2.COLOR_LAB2BGR)
  if mode=='contrast':
   lo,hi=np.percentile(imc,[10,97])
   if hi-lo>=12:imc=np.clip((imc.astype(np.float32)-lo)*255/(hi-lo),0,255).astype('uint8')
  a=recognition_canvas(imc,height=48,width=320)
  return ocr.rec_profile.decode(ocr.rec(np.ascontiguousarray(((a.transpose(2,0,1)/255-.5)/.5)[None])))
 def evaluate(boxes):
  eligible=[g for g in gt if not g['ignore']]
  # Match confirmed draft regions first, then ignore predictions overlapping flagged regions.
  pred=[{'polygon':[[x*sample,y*sample] for x,y in q]} for q in boxes]
  p=match(eligible,pred)
  ignored=[g for g in gt if g['ignore']]
  fp=[j for j,b in enumerate(pred) if j not in {v for _,v,_ in p} and all(iou(b['polygon'],g['polygon'])<.32 for g in ignored)]
  metrics=dict(matches=len(p),labelled=len(eligible),other_candidates=len(fp),boxes=len(pred),mean_iou=round(float(np.mean([v for _,_,v in p])),3) if p else 0)
  return eligible,p,metrics
 detail=[]
 for side in [960,1280]:
  init=time.perf_counter(); profile=replace(ocr.det_profile,side_limit=side); prob=ocr.det(profile.preprocess(im if side==960 else region)); ms=(time.perf_counter()-init)*1000
  for bt in [.45]:
   pprof=replace(profile,box_threshold=bt)
   if side==960:
    decoded=pprof.decode(prob,(im.shape[1],im.shape[0]))
   else:
    decoded=[[[x+left,y+top] for x,y in q] for q in pprof.decode(prob,(region.shape[1],region.shape[0]))]
   boxes=[]
   for q in decoded:
    cx,cy=np.mean(q,axis=0)
    if not (left<=cx<=right and top<=cy<=bottom):continue
    if side!=960 and not rec(q,'raw')[0].strip():continue
    boxes.append(q)
   eligible,p,stat=evaluate(boxes)
   stat.update(id=id,side=side,box_threshold=bt,det_ms=round(ms))
   if bt==.45:
    targets=[(g,boxes[j]) for i,j,_ in p for g in [eligible[i]]]
    for mode in ['raw']:
     errors=0;chars=0
     for g,box in targets:
      value,conf=rec(box,mode)
      errors+=distance(g['text'],value);chars+=len(g['text'])
      detail.append(dict(side=side,mode=mode,target=g['id'],text=value,confidence=conf))
     stat[mode]=[errors,chars]
   rows.append(stat);print(stat,flush=True)
 (out/(id+'.selected.json')).write_text(json.dumps(detail,ensure_ascii=False,indent=2),'utf8')
(out/'selected-board-comparison.json').write_text(json.dumps(rows,ensure_ascii=False,indent=2),'utf8')
