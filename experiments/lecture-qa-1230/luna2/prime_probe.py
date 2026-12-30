from pathlib import Path
import json,re
s=Path(__file__).with_name('replay.py').read_text(encoding='utf8').split('for f in sorted((root/')[0]
exec(s)
hits=[]
def tokens(im,w):
    a=recognition_canvas(im,48,w)
    q=ocr.rec(np.ascontiguousarray(((a.transpose(2,0,1)/255-.5)/.5)[None]))[0]
    prime=[ocr.rec_profile.labels.index(x) for x in [chr(39),chr(8242)]]
    ids=q.argmax(axis=-1); runs=[]
    i=0
    while i<len(ids):
        j=i+1
        while j<len(ids) and ids[j]==ids[i]:j+=1
        if ids[i]:
            k=i+int(q[i:j,ids[i]].argmax())
            runs.append((ocr.rec_profile.labels[ids[i]],float(q[k,prime].sum() if ids[i] in prime else q[k,ids[i]]),k))
        i=j
    return runs, q[:,prime].sum(axis=1)
for f in sorted((root/'results').glob('*.json')):
    d=json.loads(f.read_text('utf8')); im=cv2.imdecode(np.fromfile(d['file'],np.uint8),1)
    im=cv2.resize(im,tuple(d['shape'][1::-1]),interpolation=cv2.INTER_AREA)
    for index,row in enumerate(d['rows']):
        p=np.array(row['polygon']);a,b,c,e=p
        w=max(2,round(max(np.linalg.norm(a-b),np.linalg.norm(c-e))))
        h=max(2,round(max(np.linalg.norm(a-e),np.linalg.norm(b-c))))
        width=min(768,32*math.ceil(48*w/h/32))
        if not 320<width<=768 or w>=16*h:continue
        crop=warp(im,p,w,h)
        base, support=tokens(crop,320)
        before=''.join(t[0] for t in base)
        out, wide_support=tokens(crop,width); after=''.join(t[0] for t in out)
        if len(after)!=len(before)+1:continue
        for i,(sym,prob,step) in enumerate(out):
            if sym not in "'′" or prob<.5 or not 0<i<len(out)-1:continue
            if out[i-1][0] not in 'fFgGhH' or out[i+1][0]!='(' or after[:i]+after[i+1:]!=before:continue
            lo,hi=base[i-1][2],base[i][2]
            baseline=float(support[lo:hi+1].max())
            if baseline<.30:continue
            hits.append(dict(page=f.name,index=index,before=before,after=after,probability=prob,ctc_step=step,baseline_support=baseline))
Path(__file__).with_name('prime-candidates.json').write_text(json.dumps(hits,ensure_ascii=False,indent=2),encoding='utf8')
print('candidates',len(hits))


