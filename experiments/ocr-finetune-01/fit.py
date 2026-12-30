import hashlib,json,sys,zipfile
from pathlib import Path
import cv2,numpy as np,paddle,pyclipper
from paddle.nn import functional as F
from weights import load
sys.path.insert(0,r'R:\a-publish-1218\board-ocr')
from boardocr.inference import crop,recognition_canvas
root=Path.cwd(); data=root/'dataset'
external=Path(r'Q:\OCR外部数据')
boards=json.loads((data/'boards.json').read_text('utf8'))
train=[page for page in boards if page['split']=='train']
rng=np.random.default_rng(1928)
paddle.seed(1928)
dict_path=Path(r'R:\ocr-stage1\model_package\character_dict.txt')
chars=['<blank>',*dict_path.read_text('utf8').splitlines(),' ']
assert len(chars)==18710
mapping={c:i for i,c in enumerate(chars)}
used=[]
def read_im(path):
 im=cv2.imdecode(np.frombuffer(path.read_bytes(),dtype=np.uint8),cv2.IMREAD_COLOR)
 assert im is not None
 return im
def tensor(p):return paddle.to_tensor(p)
def trainable(net,prefixes):
 net.eval()
 selected=[]
 for name,p in net.named_parameters():
  p.stop_gradient=not any(name.startswith(prefix) for prefix in prefixes)
  if not p.stop_gradient:selected.append(p)
 assert selected
 return selected
def register(kind, bucket, counts):
 used.append(dict(objective=kind,source=bucket,items=counts))
def mask_input(im,lines,side=640):
 h,w=im.shape[:2]
 scale=min(side/h,side/w)
 actual_w=min(side,round(w*scale));actual_h=min(side,round(h*scale))
 image=np.full((side,side,3),127,np.uint8)
 image[:actual_h,:actual_w]=cv2.resize(im,(actual_w,actual_h))
 truth=np.zeros((side,side),np.uint8)
 valid=np.zeros_like(truth)
 valid[:actual_h,:actual_w]=1
 ignores=[]
 for item in lines:
  q=(np.asarray(item['polygon'])*[actual_w/w,actual_h/h]).round().astype(np.int32)
  if item['ignore']:
   ignores.append(q); continue
  perimeter=cv2.arcLength(q,True)
  area=cv2.contourArea(q)
  if perimeter<1 or area<5: continue
  off=pyclipper.PyclipperOffset()
  off.AddPath(q.tolist(),pyclipper.JT_ROUND,pyclipper.ET_CLOSEDPOLYGON)
  shrunk=off.Execute(-area*(1-.4**2)/perimeter)
  if shrunk:cv2.fillPoly(truth,[np.asarray(p,np.int32) for p in shrunk],1)
  else:ignores.append(q)
 for q in ignores:cv2.fillPoly(valid,[q],0)
 # Keep known positives in an adjacent box when a broad uncertain polygon overlaps it.
 valid[truth==1]=1
 x=(image.astype(np.float32)/255-np.array([.485,.456,.406],np.float32))/np.array([.229,.224,.225],np.float32)
 return np.ascontiguousarray(x.transpose(2,0,1)[None]),truth.astype(np.float32)[None,None],valid.astype(np.float32)[None,None]
def external_digits():
 index=json.loads((external/'blackboard-zhnum-样本索引.json').read_text('utf8'))['samples']
 keep=[r for r in index if r['split']=='aux_train']
 selected=[keep[i] for i in rng.choice(len(keep),6,replace=False)]
 record=[]
 with zipfile.ZipFile(external/'blackboard-zhnum-repo.zip') as z:
  for row in selected:
   raw=z.read(row['image_member']);assert hashlib.sha256(raw).hexdigest()==row['sha256']
   im=cv2.imdecode(np.frombuffer(raw,np.uint8),1)
   h,w=im.shape[:2]
   lines=[]
   for box in row['boxes']:
    x,y,dw,dh=box['xywh_norm'];x*=w;y*=h;dw*=w;dh*=h
    p=[[x-dw/2,y-dh/2],[x+dw/2,y-dh/2],[x+dw/2,y+dh/2],[x-dw/2,y+dh/2]]
    lines.append(dict(polygon=p,text=box['text'],ignore=False))
   record.append((im,lines,row['image_member']))
 return record
digits=external_digits()
def fit_det():
 net=load('det')
 params=trainable(net,('head.binarize.conv2.','head.binarize.conv3.'))
 optimize=paddle.optimizer.Adam(learning_rate=0.00012,parameters=params,grad_clip=paddle.nn.ClipGradByGlobalNorm(1.0))
 batch={'real':[],'digit':[]}
 with paddle.no_grad():
  for page in train:
   image=read_im(data/page['image'])
   for gain,brightness in [(1.,0),(0.82,12),(1.14,-10)]:
    varied=np.clip(image.astype(np.float32)*gain+brightness,0,255).astype('uint8')
    x,y,ok=mask_input(varied,page['lines'])
    features=net.neck(net.backbone(tensor(x)))
    if isinstance(features,dict):features=features['fuse']
    batch['real'].append((features,tensor(y),tensor(ok)))
  for image,labels,_ in digits:
   x,y,ok=mask_input(image,labels)
   features=net.neck(net.backbone(tensor(x)))
   if isinstance(features,dict):features=features['fuse']
   batch['digit'].append((features,tensor(y),tensor(ok)))
 register('det','real_board_images',len(train)); register('det','number_board_images',[r[2] for r in digits])
 log=[]
 for step in range(36):
  bucket='digit' if step%4==3 else 'real'
  feature,y,ok=batch[bucket][int(rng.integers(len(batch[bucket])))]
  p=paddle.clip(net.head.binarize(feature),1.e-6,1-1.e-6)
  pos=y*ok; neg=(1-y)*ok
  positive=-(pos*paddle.log(p)).sum()/paddle.clip(pos.sum(),min=1.)
  count=max(1,min(int(3*pos.sum()),int(neg.sum())))
  hard=paddle.topk((-(neg*paddle.log(1-p))).flatten(),k=count)[0].mean()
  dice=1-(2*(p*pos).sum()+1)/((p*ok).sum()+pos.sum()+1)
  loss=positive+hard+.5*dice
  loss.backward();optimize.step();optimize.clear_grad()
  val=float(loss)
  assert np.isfinite(val)
  log.append(val)
  if step%8==0 or step==35:print('det',step+1,bucket,round(val,5),flush=True)
 paddle.save(net.state_dict(),str(root/'det-finetuned.pdparams'))
 return log
trans=str.maketrans('₀₁₂₃₄₅₆₇₈₉−','0123456789-')
def encode(s):
 return [mapping[c] for c in s] if all(c in mapping for c in s) else [mapping.get(c,0) for c in s.translate(trans)]
def rec_input(im):
 canvas=recognition_canvas(im,48,320)
 return np.ascontiguousarray(((canvas/255-.5)/.5).transpose(2,0,1))
def fit_rec():
 net=load('rec')
 params=trainable(net,('head.ctc_head.fc.',))
 optimize=paddle.optimizer.Adam(learning_rate=0.000035,parameters=params,grad_clip=paddle.nn.ClipGradByGlobalNorm(1.0))
 layers=net.head
 examples={'real':[],'paper':[],'digit':[]}
 def add(bucket,image,string,id):
  labels=encode(string.strip())
  if 0<len(labels)<=34 and min(labels)>0 and len(labels)+sum(a==b for a,b in zip(labels,labels[1:]))<39:
   examples[bucket].append((rec_input(image),labels,id))
 for page in train:
  image=read_im(data/page['image'])
  for item in page['lines']:
   if not item['ignore']:
    add('real',crop(image,item['polygon']),item['text'],page['id']+'/'+item['id'])
 paper_root=external/'CASIA-HWDB2.2-学术样本'
 notes=[json.loads(x) for x in (paper_root/'train.jsonl').read_text('utf8').splitlines()]
 for i in rng.permutation(len(notes)):
  item=notes[i]
  add('paper',read_im(paper_root/item['image']),item['text'],item['image'])
  if len(examples['paper'])>=20:break
 for image,lines,id in digits:
  for item in lines[:2]:add('digit',crop(image,item['polygon']),item['text'],id)
 assert examples['real'] and examples['paper'] and examples['digit']
 cached={}
 with paddle.no_grad():
  for source,rows in examples.items():
   feats=[]
   for i in range(0,len(rows),4):
    chunk=rows[i:i+4]
    x=tensor(np.stack([r[0] for r in chunk]))
    y=layers.ctc_encoder(net.backbone(x))
    feats.extend((y[j],row[1]) for j,row in enumerate(chunk))
   cached[source]=feats
   register('rec',source,[r[2] for r in rows])
 log=[]
 for step in range(42):
  real_n=3 if step%3==2 else 4
  real=[cached['real'][int(i)] for i in rng.choice(len(cached['real']),real_n,replace=False)]
  source='digit' if step%3==2 else 'paper'
  supplement=[cached[source][int(rng.integers(len(cached[source])))]]
  rows=real+supplement
  logits=layers.ctc_head.fc(paddle.stack([r[0] for r in rows])).transpose([1,0,2])
  sizes=[len(r[1]) for r in rows]
  encoded=np.zeros((len(rows),max(sizes)),dtype=np.int32)
  for i,(_,ids) in enumerate(rows):encoded[i,:len(ids)]=ids
  loss=F.ctc_loss(logits,tensor(encoded),tensor(np.full(len(rows),logits.shape[0],np.int64)),
                  tensor(np.asarray(sizes,np.int64)),blank=0,reduction='mean')
  loss.backward();optimize.step();optimize.clear_grad()
  val=float(loss);assert np.isfinite(val);log.append(val)
  if step%8==0 or step==41:print('rec',step+1,source,round(val,5),flush=True)
 paddle.save(net.state_dict(),str(root/'rec-finetuned.pdparams'))
 return log
if __name__=='__main__':
 histories=dict(det=fit_det(),rec=fit_rec())
 (root/'training.json').write_text(json.dumps(dict(seed=1928,used=used,histories=histories),ensure_ascii=False,indent=2),'utf8')
