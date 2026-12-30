exec(open('bench.py',encoding='utf-8-sig').read().split('for code in sys.argv')[0])
from boardocr.metrics import match
from boardocr.common import distance
import unicodedata
def norm(s):return ''.join(unicodedata.normalize('NFKC',s).replace('−','-').split())
def load(part):
 if part=='H':return {b['id']:[g for g in b['lines'] if not g['ignore']] for b in json.loads(Path('R:/ocr-finetune-01/dataset/boards.json').read_text('utf8')) if b['split']=='test'}
 data={}
 for s in Path('dev.txt' if part=='1' else 'test.txt').read_text('utf-8-sig').splitlines():
  if not s:continue
  a,s=s.split(' ',1);x,y,u,v,h=map(int,s.split(' ')[:5]);q=np.array([[x,y-h/2],[u,v-h/2],[u,v+h/2],[x,y+h/2]])*3.15
  data.setdefault(part+'_'+a.zfill(2),[]).append(dict(polygon=q.tolist(),text=s.split(' ',5)[5]))
 return data
def options(c):
 for mode in ['inv','tight','wide','bright','invwide']:
  x=c
  if mode=='tight':
   pad=round(len(c)*.11);x=c[pad:-pad] if pad else c
  if mode in ['inv','invwide']:x=255-c
  if mode=='bright':
   lo,hi=np.percentile(c,[5,97]);x=np.uint8(np.clip((c.astype('float32')-lo)*255/max(hi-lo,1),0,255))
  w=320 if 'wide' not in mode else max(320,min(768,32*int(np.ceil(48*x.shape[1]/len(x)/32))))
  if w==320:yield mode,rec(x)
  else:
   a=recognition_canvas(x,48,w);yield mode,o.rec_profile.decode(o.rec(np.ascontiguousarray(((a.transpose(2,0,1)/255-.5)/.5)[None])))
for part in sys.argv[1]:
 for f in sorted(Path('.').glob(('classroom*' if part=='H' else part+'_*')+'-*-*.json')):
  if f.name.startswith('alt'):continue
  d=json.loads(f.read_text('utf8'));im=cv2.imdecode(np.fromfile(d['file'],np.uint8),1)
  im=cv2.resize(im,tuple(d['shape'][1::-1]),interpolation=cv2.INTER_AREA)
  dst=Path('alt'+f.name)
  if not dst.exists():
   for r in d['rows']:
    c=crop(im,r['polygon']);r['alt']=dict(options(c)) if r['conf']<.94 else {};r['mean']=float(c.mean())
   dst.write_text(json.dumps(d,ensure_ascii=False),'utf8');print(dst,flush=True)
