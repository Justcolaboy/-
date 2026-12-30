exec(open('bench.py',encoding='utf-8-sig').read().split('for code in sys.argv')[0])
import onnx,paddle,hashlib
from onnx import numpy_helper as nh
paddle.set_device('cpu')
model=onnx.load(str(m/'rec.onnx'));g=model.graph
params={n.output[0]:n.attribute[0].t for n in g.node if n.output[0].startswith('linear_8')}
w,b=[paddle.to_tensor(nh.to_array(params[f'linear_8.{k}_0']).copy(),stop_gradient=False) for k in 'wb']
g.output.append(onnx.helper.make_tensor_value_info(g.node[-4].input[0],onnx.TensorProto.FLOAT,[1,None,120]))
opts=ort.SessionOptions();opts.intra_op_num_threads=3
net=ort.InferenceSession(model.SerializeToString(),opts,providers=['CPUExecutionProvider'])
del g.output[-1]
rng=np.random.default_rng(1230)
opt=paddle.optimizer.Adam(learning_rate=0.000035,parameters=[w,b],grad_clip=paddle.nn.ClipGradByGlobalNorm(1.0))
data=Path('R:/ocr-finetune-01/dataset');pages=json.loads((data/'boards.json').read_text('utf8'))
vocab={c:i for i,c in enumerate(['<blank>',*(m/'character_dict.txt').read_text('utf8').splitlines(),' '])}
ex=[]
for page in pages:
 if page['split']!='train':continue
 assert page['id'] in ['classroom-01','classroom-11','supplement-12']
 im=cv2.imdecode(np.fromfile(data/page['image'],np.uint8),1)
 for row in page['lines']:
  if row['ignore']:continue
  s=row['text'].strip()
  if any(c not in vocab for c in s):s=s.translate(str.maketrans('₀₁₂₃₄₅₆₇₈₉−','0123456789-'))
  ids=[vocab.get(c,0) for c in s]
  if not ids or not min(ids) or len(ids)>34 or len(ids)+sum(a==z for a,z in zip(ids,ids[1:]))>=39:continue
  c=crop(im,row['polygon'])
  for x in [c,cv2.convertScaleAbs(c,alpha=.72,beta=30)]:
   a=recognition_canvas(x,48,320);arr=np.ascontiguousarray(((a.transpose(2,0,1)/255-.5)/.5)[None])
   feat=net.run(None,{net.get_inputs()[0].name:arr})[1][0]
   ex.append((feat,ids,page['id']+'/'+str(row['id'])))
print('training rows',len(ex),flush=True)
losses=[]
for step in range(36):
 batch=[ex[i] for i in rng.choice(len(ex),4,replace=False)]
 logits=(paddle.to_tensor(np.stack([e[0] for e in batch]))@w+b).transpose([1,0,2])
 labels=np.zeros((4,34),np.int32)
 for i,e in enumerate(batch):labels[i,:len(e[1])]=e[1]
 loss=paddle.nn.functional.ctc_loss(logits,paddle.to_tensor(labels),paddle.to_tensor(np.full(4,logits.shape[0],np.int64)),paddle.to_tensor(np.array([len(e[1]) for e in batch],np.int64)),blank=0)
 loss.backward();opt.step();opt.clear_grad();losses.append(float(loss));assert np.isfinite(losses[-1])
 if step%10==0:print(step,losses[-1],flush=True)
for k,v in zip('wb',[w,b]):params[f'linear_8.{k}_0'].CopyFrom(nh.from_array(v.numpy()))
onnx.checker.check_model(model);onnx.save(model,'candidate.onnx')
Path('train.json').write_text(json.dumps(dict(seed=1230,losses=losses,rows=[e[2] for e in ex],sha=hashlib.sha256(Path('candidate.onnx').read_bytes()).hexdigest()),indent=2),'utf8')
