exec(open('replay.py',encoding='utf-8-sig').read().split("for part in '12H'")[0])
import math
new=DesktopOcr(m/'det.onnx',Path('candidate.onnx'),m/'det.yml',m/'rec.yml')
def predict(engine,c,wide):
 h,w=c.shape[:2]
 if w>=16*h:return ''.join(engine.rec_profile.decode(engine.rec(a))[0] for a in rec_input(c))
 def do(width):
  a=recognition_canvas(c,48,width)
  return engine.rec_profile.decode(engine.rec(np.ascontiguousarray(((a.transpose(2,0,1)/255-.5)/.5)[None])))
 text,conf=do(320)
 if wide and conf<.88 and w*48>320*h:
  s,v=do(min(768,32*math.ceil(48*w/h/32)))
  if s.strip() and len(s)*5>=len(text)*4 and v>=max(.50,conf+.06):return s
 return text
path=Path('results');path.mkdir(exist_ok=True)
for f in sorted(Path('.').glob('*-960-raw.json')):
 if f.name.startswith('alt'):continue
 key=f.name.split('-960')[0];d=json.loads(f.read_text('utf8'))
 im=cv2.imdecode(np.fromfile(d['file'],np.uint8),1);im=cv2.resize(im,tuple(d['shape'][1::-1]),interpolation=cv2.INTER_AREA)
 crops=[crop(im,r['polygon']) for r in d['rows']]
 for name,engine,wide in [('base',o,False),('wide',o,True),('tuned',new,True)]:
  t=time.perf_counter()
  for r,c in zip(d['rows'],crops):r[name]=predict(engine,c,wide)
  d[name]=round(time.perf_counter()-t,3)
 (path/(key+'.json')).write_text(json.dumps(d,ensure_ascii=False),'utf8');print(key,d['base'],d['wide'],d['tuned'],flush=True)
