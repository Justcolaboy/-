import json,re,sys,time,unicodedata
from pathlib import Path
import cv2,numpy as np,paddle,yaml
from weights import load
sys.path.insert(0,r'R:\a-publish-1218\board-ocr')
from boardocr.onnx_reference import DesktopOcr
from boardocr.metrics import match,iou
from boardocr.common import distance
from boardocr.inference import crop,recognition_canvas
root=Path.cwd();m=Path(r'R:\ocr-stage1\model_package')
app=DesktopOcr(m/'det.onnx',m/'rec.onnx',m/'det.yml',m/'rec.yml')
boards=json.loads((root/'dataset/boards.json').read_text('utf8'))
tests=[r for r in boards if r['split']=='test']
assert not ({r['group'] for r in tests}&{r['group'] for r in boards if r['split']=='train'})
def canon(s):
    s=unicodedata.normalize('NFKC',s).replace('−','-')
    return ''.join(c for c in s if not c.isspace())
def rec_input(im):
    w,h=im.shape[1],im.shape[0]
    if w<16*h:
        parts=[im]
    else:
        count=min(8,int(np.ceil(w/(7*h))))
        gray=cv2.cvtColor(im[round(.08*h):round(.87*h)],cv2.COLOR_BGR2GRAY)
        _,ink=cv2.threshold(gray,0,1,cv2.THRESH_BINARY_INV|cv2.THRESH_OTSU)
        density=cv2.GaussianBlur(ink.mean(axis=0).astype(np.float32)[None],(5,1),0)[0]
        cuts=[0]
        for j in range(1,count):
            target=j*w/count
            rng=range(max(cuts[-1]+h,round(target-.6*h)),min(w-h,round(target+.6*h))+1)
            cuts.append(min(rng,key=lambda x:density[x]+.12*abs(x-target)/h))
        cuts.append(w)
        parts=[im[:,a:b] for a,b in zip(cuts[:-1],cuts[1:])]
    for p in parts:
        c=recognition_canvas(p,48,320)
        yield np.ascontiguousarray(((c/255-.5)/.5).transpose(2,0,1)[None])
def rec_on(rec,im,box):
    return ''.join(app.rec_profile.decode(rec(x))[0] for x in rec_input(crop(im,box)))
def model(kind,after):
    net=load(kind)
    if after:
        state=paddle.load(str(root/(kind+'-finetuned.pdparams')))
        net.set_state_dict(state)
    net.eval()
    def run(x):
        with paddle.no_grad():
            y=net(paddle.to_tensor(x))
        return (y['maps'] if kind=='det' else y).numpy()
    return run
def one_page(baseline,det,rec,page):
    im=cv2.imread(str(root/'dataset'/page['image']))
    assert im is not None
    h,w=im.shape[:2]
    factor=1
    while max(h,w)//factor>2048:factor*=2
    if factor>1:im=cv2.resize(im,(w//factor,h//factor),interpolation=cv2.INTER_AREA)
    t0=time.perf_counter()
    boxes=app.det_profile.decode(det(app.det_profile.preprocess(im)),(im.shape[1],im.shape[0]))
    pred=[dict(polygon=[[x*w/im.shape[1],y*h/im.shape[0]] for x,y in box],text=rec_on(rec,im,box)) for box in boxes]
    elapsed=time.perf_counter()-t0
    reference=[l for l in page['lines'] if not l['ignore']]
    ignored=[l for l in page['lines'] if l['ignore']]
    pairs={i:(j,overlap) for i,j,overlap in match(reference,pred,.5)}
    fp=[p for j,p in enumerate(pred) if j not in {k for k,_ in pairs.values()} and not any(iou(p['polygon'],g['polygon'])>=.32 for g in ignored)]
    details=[]
    for i,g in enumerate(reference):
        raw=g['text']; gold=canon(raw);detected=i in pairs
        text=pred[pairs[i][0]]['text'] if detected else ''
        gt_box=[[x*im.shape[1]/w,y*im.shape[0]/h] for x,y in g['polygon']]
        oracle=rec_on(rec,im,gt_box)
        details.append(dict(reference_id=g['id'],gold=raw,prediction=text,oracle_prediction=oracle,matched=detected,
            iou=pairs[i][1] if detected else None,chars=len(gold),errors=distance(gold,canon(text)),oracle_errors=distance(gold,canon(oracle))))
    return dict(page=page['id'],detected=len(pairs),eligible=len(reference),misses=len(reference)-len(pairs),other_candidates=len(fp),
        missed_rate=(len(reference)-len(pairs))/len(reference),chars=sum(d['chars'] for d in details),
        errors_with_missed=sum(d['errors'] for d in details),oracle_errors=sum(d['oracle_errors'] for d in details),
        matched_chars=sum(d['chars'] for d in details if d['matched']),
        matched_errors=sum(d['errors'] for d in details if d['matched']),runtime=elapsed,
        details=details,all_predictions=pred)
if __name__=='__main__':
    runs={}
    mode=sys.argv[1] if len(sys.argv)>1 else 'both'
    configs=[]
    if mode in ('before','both'): configs.extend([('current_onnx',app.det,app.rec),('pretrained_paddle',None,None)])
    if mode in ('after','both'): configs.append(('fine_tuned',None,None))
    for name,det,rec in configs:
        if det is None:
            det=model('det',name=='fine_tuned');rec=model('rec',name=='fine_tuned')
        results=[one_page(name,det,rec,page) for page in tests]
        for r in results:
            r['cer_with_missed']=r['errors_with_missed']/r['chars']
            r['oracle_cer']=r['oracle_errors']/r['chars']
            r['matched_cer']=r['matched_errors']/r['matched_chars'] if r['matched_chars'] else None
            print(name,{k:v for k,v in r.items() if k not in ['details','all_predictions']},flush=True)
        runs[name]=results
    (root/('evaluation-'+mode+'.json')).write_text(json.dumps(runs,ensure_ascii=False,indent=2),'utf8')
