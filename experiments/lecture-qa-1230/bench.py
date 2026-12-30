from pathlib import Path
import json,sys,time,cv2,numpy as np,onnxruntime as ort
from PIL import Image
from dataclasses import replace
ort.set_default_logger_severity(3)
sys.path.insert(0,'R:/a-publish-1218/board-ocr')
from boardocr.onnx_reference import DesktopOcr
from boardocr.inference import crop,recognition_canvas
m=Path('R:/ocr-stage1/model_package')
o=DesktopOcr(m/'det.onnx',m/'rec.onnx',m/'det.yml',m/'rec.yml')
src=Path('Q:/课堂板书测试集-20261230/多校板书测试集')
def rec(c):
 a=recognition_canvas(c,48,320)
 return o.rec_profile.decode(o.rec(np.ascontiguousarray(((a.transpose(2,0,1)/255-.5)/.5)[None])))
def run(f,name,side,mode):
 dst=Path(f'{name}-{side}-{mode}.json')
 if dst.exists():return
 im=cv2.imdecode(np.fromfile(f,np.uint8),1)
 while max(im.shape)>2048:im=cv2.resize(im,None,fx=.5,fy=.5,interpolation=cv2.INTER_AREA)
 t=time.perf_counter();profile=replace(o.det_profile,side_limit=side)
 x=im
 if mode=='inv':x=255-im
 if mode=='clahe':
  g=cv2.cvtColor(im,cv2.COLOR_BGR2GRAY);x=cv2.cvtColor(cv2.createCLAHE(2,(8,8)).apply(g),cv2.COLOR_GRAY2BGR)
 boxes=profile.decode(o.det(profile.preprocess(x)),im.shape[1::-1]);rows=[]
 for box in boxes:
  c=crop(im,box);text,conf=rec(c)
  rows.append(dict(polygon=box,text=text,conf=float(conf)))
 dt=time.perf_counter()-t
 dst.write_text(json.dumps(dict(file=str(f),shape=im.shape,seconds=dt,rows=rows),ensure_ascii=False),'utf8')
 print(dst,len(rows),round(dt,2),flush=True)
for code in sys.argv[1]:
 if code=='H':
  for b in json.loads(Path('R:/ocr-finetune-01/dataset/boards.json').read_text('utf8')):
   if b['split']=='test':run(Path('R:/ocr-finetune-01/dataset')/b['image'],b['id'],int(sys.argv[2]),sys.argv[3])
 else:
  for f in sorted(next(src.glob('0'+code+'_*')).glob('*.*')):run(f,code+'_'+f.stem,int(sys.argv[2]),sys.argv[3])
