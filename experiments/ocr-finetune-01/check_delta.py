import paddle,numpy as np, json
from pathlib import Path
out={}
for kind in ('det','rec'):
 a=paddle.load(kind+'.pdparams')
 b=paddle.load(kind+'-finetuned.pdparams')
 delta={}
 for k,v in a.items():
  x=np.asarray(v); y=np.asarray(b[k]); assert x.shape==y.shape
  if not np.array_equal(x,y):
   delta[k]=float(np.max(np.abs(x-y)))
 print(kind,delta,flush=True)
 assert delta
 assert all(k.startswith(('head.binarize.conv2.','head.binarize.conv3.') if kind=='det' else ('head.ctc_head.fc.',)) for k in delta)
 out[kind]=delta
Path('changed-weights.json').write_text(json.dumps(out,indent=2),'utf8')
