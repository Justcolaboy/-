from pathlib import Path
import sys
import yaml,paddle,numpy as np
root=Path.cwd()
sys.path.insert(0,str(root/'upstream'))
from ppocr.modeling.architectures import build_model
paddle.set_device('cpu')
def load(kind):
 cfg=yaml.safe_load((root/'upstream/configs'/kind/'PP-OCRv6'/f'PP-OCRv6_small_{kind}.yml').read_text('utf8'))['Architecture']
 if kind=='rec':
  p=cfg['Head'];p['out_channels_list']={'CTCLabelDecode':18710,'NRTRLabelDecode':18713}
 net=build_model(cfg)
 state=paddle.load(str(root/(kind+'.pdparams')))
 print(kind,'state keys',len(state),list(state)[:6],len(net.state_dict()),flush=True)
 missing=[k for k,v in net.state_dict().items() if k not in state or v.shape!=state[k].shape]
 print('missing',len(missing),missing[:8],flush=True)
 net.set_state_dict({k:v for k,v in state.items() if k in net.state_dict() and net.state_dict()[k].shape==v.shape})
 return net
if __name__=='__main__':
 for kind in ('det','rec'):
  net=load(kind);net.eval()
  shape=[1,3,256,352] if kind=='det' else [1,3,48,320]
  x=np.random.default_rng(2026).random(shape,dtype=np.float32)
  with paddle.no_grad():
   o=net(paddle.to_tensor(x))
  y=(o['maps'] if kind=='det' else o).numpy()
  import onnxruntime as ort
  opt=ort.SessionOptions();opt.log_severity_level=3;opt.intra_op_num_threads=4
  sess=ort.InferenceSession(fr'R:\ocr-stage1\model_package\{kind}.onnx',opt,providers=['CPUExecutionProvider'])
  ref=sess.run(None,{'x':x})[0]
  print(kind,y.shape,'abs',np.max(np.abs(y-ref)),np.mean(np.abs(y-ref)),flush=True)
