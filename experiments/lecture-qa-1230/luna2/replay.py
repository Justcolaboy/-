import json,math,time,sys
from pathlib import Path
import cv2,numpy as np,onnxruntime as ort
ort.set_default_logger_severity(3)
sys.path.insert(0,'R:/a-publish-1218/board-ocr')
from boardocr.onnx_reference import DesktopOcr
from boardocr.inference import recognition_canvas
root=Path(__file__).resolve().parent.parent
models=Path('R:/ocr-stage1/model_package')
ocr=DesktopOcr(models/'det.onnx',models/'rec.onnx',models/'det.yml',models/'rec.yml')
def rec(im,w=320,details=False):
    a=recognition_canvas(im,48,w)
    output=ocr.rec(np.ascontiguousarray(((a.transpose(2,0,1)/255-.5)/.5)[None]))
    decoded=ocr.rec_profile.decode(output)
    if not details:return decoded
    q=output[0]; ids=q.argmax(axis=1); peaks=[]; i=0
    while i<len(ids):
        j=i+1
        while j<len(ids) and ids[j]==ids[i]:j+=1
        if ids[i]:peaks.append(i+int(q[i:j,ids[i]].argmax()))
        i=j
    mass=q[:,[ocr.rec_profile.labels.index(chr(39)),ocr.rec_profile.labels.index(chr(8242))]].sum(axis=1)
    return decoded,peaks,mass
def locate(stats,x,h,tolerance):
    options=[(a,b,c,d) for a,b,c,d,area in stats if c<=.9*h and .18*h<=d<=.90*h and area>=4 and
             (a-.06*h<=x<=a+c+.06*h or abs(a+c/2-x)<=tolerance)]
    return options[0] if len(options)==1 else None

def offset(letter,digit):
    lx,ly,lw,lh=letter; dx,dy,dw,dh=digit
    if dx<lx+lw-.10*lh or dx-(lx+lw)>.50*lh:return None
    shift=(dy+dh/2-ly-lh/2)/lh
    if .30*lh<=dh<=1.05*lh and dy+dh<=ly+.12*lh and shift<=-.45:return shift
    if .30*lh<=dh<=.86*lh and shift>=.25 and dy+dh>=ly+lh:return shift
    return None


def visual_digit(crop,text):
    import re
    match=re.search(r'[A-Za-z][0-9](?=[\s).,;]*$)',text)
    if '=' not in text or not match:return text
    h,w=crop.shape[:2]
    width=max(320,min(768,32*math.ceil(48*w/h/32)))
    (aligned,_),peaks,mass=rec(crop,width,True)
    other=re.search(r'[A-Za-z][0-9](?=[\s).,;]*$)',aligned)
    if '=' not in aligned or not other or aligned[other.start():]!=text[match.start():] or len(peaks)!=len(aligned):return text
    gray=cv2.cvtColor(crop,cv2.COLOR_BGR2GRAY)
    mask=cv2.threshold(gray,0,255,cv2.THRESH_BINARY|cv2.THRESH_OTSU)[1]
    if mask.mean()>127:mask=255-mask
    count,_,stats,_=cv2.connectedComponentsWithStats(mask)
    if count>5000:return text
    step=width/len(mass)*w/min(width,math.ceil(48*w/h))
    def glyph(i):return locate(stats[1:],(peaks[i]+.5)*step,h,min(.10*h,.25*step))
    letter,digit=glyph(other.start()),glyph(other.start()+1)
    shift=offset(letter,digit) if letter is not None and digit is not None else None
    if shift is None:return text
    i=match.start()+1
    alphabet='⁰¹²³⁴⁵⁶⁷⁸⁹' if shift<0 else '₀₁₂₃₄₅₆₇₈₉'
    return text[:i]+alphabet[int(text[i])]+text[i+1:]

def reread(im,p):
    a,b,c,d=p
    w=max(2,math.floor(max(np.linalg.norm(a-b),np.linalg.norm(c-d))+.5))
    h=max(2,math.floor(max(np.linalg.norm(a-d),np.linalg.norm(b-c))+.5))
    crop=warp(im,p,w,h)
    if w>=16*h:
        center=crop[math.floor(.08*h+.5):math.floor(.87*h+.5)]
        gray=cv2.cvtColor(center,cv2.COLOR_BGR2GRAY)
        ink=cv2.threshold(gray,0,1,cv2.THRESH_BINARY_INV|cv2.THRESH_OTSU)[1]
        density=cv2.GaussianBlur(ink.mean(axis=0).astype('float32')[None],(5,1),0)[0]
        count=min(8,math.ceil(w/(7*h))); cuts=[0]
        for i in range(1,count):
            target=i*w/count
            lo=max(cuts[-1]+h,math.floor(target-.6*h+.5))
            hi=min(w-h,math.floor(target+.6*h+.5))
            cuts.append(min(range(lo,hi+1),key=lambda x:density[x]+.12*abs(x-target)/h))
        cuts.append(w)
        parts=[rec(crop[:,a:b]) for a,b in zip(cuts,cuts[1:])]
        size=sum(len(t) for t,c in parts)
        return ''.join(t for t,c in parts),sum(len(t)*c for t,c in parts)/size if size and all(t for t,c in parts) else 0
    original,base_peaks,base_mass=rec(crop,details=True)
    best=original
    wide=min(768,32*math.ceil(48*w/h/32))
    if original[1]<.88 and wide>320:
        candidate,peaks,mass=rec(crop,wide,details=True)
        before,after=original[0],candidate[0]
        added=[i for i in range(1,len(after)-1) if after[i] in "'′" and after[i-1] in 'fFgGhH' and after[i+1]=='(' and after[:i]+after[i+1:]==before]
        prime=False
        if len(added)==1 and len(peaks)==len(after) and len(base_peaks)==len(before):
            i=added[0]
            prime=mass[peaks[i]]>=.50 and max(base_mass[base_peaks[i-1]:base_peaks[i]+1],default=0)>=.30
        if clearer(original,best,candidate) or prime:best=candidate
    operators='=+-−×÷<>≤≥∈∑∫'
    text=best[0]
    formula=any('a'<=c<='z' or 'A'<=c<='Z' or 'α'<=c<='ω' for c in text) and any(c in operators for c in text) and not any('一'<=c<='鿿' for c in text)
    if best[1]<.84 and 1.4*h<=w<=6*h and formula:
        margin=min(24,max(1,math.floor(.16*h+.5)))
        candidate=rec(warp(im,p,w,h,margin))
        important=operators+"→←⇒⇔↔≠'′″₀₁₂₃₄₅₆₇₈₉⁰¹²³⁴⁵⁶⁷⁸⁹^_0123456789"
        def protected(c): return c in important or c in ':：' or 'a'<=c<='z' or 'A'<=c<='Z' or 'α'<=c<='ω'
        found=iter(c for c in candidate[0] if protected(c))
        if all(c in found for c in text if protected(c)) and clearer(original,best,candidate):best=candidate
    return visual_digit(crop,best[0]),best[1]
def dims(p):
    a,b,c,d=p
    norm=np.linalg.norm
    return (norm(b-a)+norm(c-d))/2,(norm(d-a)+norm(c-b))/2,math.atan2(*((b-a+c-d)[::-1]))
def join(a,b,boxes):
    wa,ha,aa=dims(a); wb,hb,ab=dims(b); h=min(ha,hb)
    if h<4 or max(ha,hb)>1.48*h or wa<2.2*ha or wb<2.2*hb or max(abs(aa),abs(ab))>.30 or abs(aa-ab)>.125:return
    angle=(aa*wa+ab*wb)/(wa+wb)
    c,s=math.cos(angle),math.sin(angle)
    rot=np.array([[c,-s],[s,c]])
    def lane(p):
        q=p@rot
        x,y=q.min(axis=0); u,v=q.max(axis=0)
        return x,u,y,v,(y+v)/2
    l,r=lane(a),lane(b); gap=r[0]-l[1]
    if not -min(.23*h,.18*min(wa,wb))<=gap<=.72*h or abs(l[4]-r[4])>(.27 if gap>=0 else .18)*h:return
    top,bottom=min(l[2],r[2]),max(l[3],r[3])
    if bottom-top>1.25*max(ha,hb):return
    cut=(l[1]+r[0])/2; center=(l[4]+r[4])/2
    le=re=False; crossing=False
    for p in boxes:
        if p is a or p is b:continue
        n=lane(p)
        if any(.52*h<=abs(n[4]-z[4])<=1.6*h and abs(n[0]-z[0])<=.46*h and abs(n[1]-z[1])<=.46*h for z in (l,r)):return
        if dims(p)[0]<dims(p)[1] or not 1.2*h<=abs(n[4]-center)<=6*h:continue
        crossing |= n[0]<cut-.65*h and n[1]>cut+.65*h
        le |= cut-.9*h<=n[1]<=cut and n[0]<cut-h
        re |= cut<=n[0]<=cut+.9*h and n[1]>cut+h
    if le and re and not crossing:return
    return np.array([[l[0],top],[r[1],top],[r[1],bottom],[l[0],bottom]])@rot.T
def merge(boxes):
    if not 2<=len(boxes)<=420:
        yield from ((p,[i]) for i,p in enumerate(boxes))
        return
    order=sorted(range(len(boxes)),key=lambda i:boxes[i][:,0].mean()); b=[boxes[i] for i in order]
    prev=[-1]*len(b); following=prev.copy(); pairs={}
    for i,a in enumerate(b):
        wa,ha,_=dims(a); x,y=a.mean(axis=0)
        for j in range(i+1,len(b)):
            p=b[j]; wb,hb,_=dims(p); u,v=p.mean(axis=0)
            if u-x>(wa+wb)*.6+ha or abs(y-v)>(u-x)*.33+max(ha,hb):continue
            q=join(a,p,b)
            if q is None:continue
            if following[i]!=-1 or prev[j]!=-1:
                if following[i]>=0:prev[following[i]]=-2
                if prev[j]>=0:following[prev[j]]=-2
                following[i]=prev[j]=-2
            else:following[i]=j;prev[j]=i;pairs[i]=q
    used=set()
    for i,a in enumerate(b):
        if i in used:continue
        group=[order[i]]; j=following[i]
        if j>=0 and prev[j]==i:
            a=pairs[i]
            while True:
                used.add(j);group.append(order[j]); k=following[j]
                if k<0 or prev[k]!=j:break
                q=join(a,b[k],[])
                if q is None:break
                a=q;j=k
        yield a,group
def warp(im,p,w,h,m=0):
    dest=np.float32([[0,m],[w-1,m],[w-1,h-1+m],[0,h-1+m]])
    return cv2.warpPerspective(im,cv2.getPerspectiveTransform(p.astype('float32'),dest),(w,h+2*m),borderMode=cv2.BORDER_REPLICATE)
def clearer(orig,best,cand):
    return bool(cand[0].strip()) and len(cand[0])*5>=len(orig[0])*4 and cand[1]>=max(.50,best[1]+.06)
for f in sorted((root/'results').glob('*.json')):
    t=time.perf_counter(); data=json.loads(f.read_text('utf-8-sig')); rows=data['rows']
    im=cv2.imdecode(np.fromfile(data['file'],np.uint8),1)
    im=cv2.resize(im,tuple(data['shape'][1::-1]),interpolation=cv2.INTER_AREA)
    boxes=[np.array(r['polygon'],dtype=float) for r in rows]
    result=[]
    candidates=list(merge(boxes))
    for i,p in enumerate(boxes):
        ids=[i]
        best=reread(im,p)
        result.append(dict(polygon=p.tolist(),text=best[0],conf=float(best[1]),source_rows=ids))
    merges=[]
    for p,ids in sorted([x for x in candidates if len(x[1])>1],key=lambda row:(row[0][:,1].min(),row[0][:,0].min()))[:12]:
        if any(i not in ids and cv2.pointPolygonTest(p.astype('float32'),tuple(box.mean(axis=0)),False)>=0 for i,box in enumerate(boxes)):continue
        old=sorted([result[i] for i in ids],key=lambda r:np.mean(np.array(r['polygon'])[:,0]))
        if len(old)==2:
            l,r=old
            left,right=[np.asarray(z['polygon']) for z in old]
            gap=(right[:,0].min()-left[:,0].max())/min(np.linalg.norm(left[0]-left[3]),np.linalg.norm(right[0]-right[3]))
            def symbols(text):
                return sum(c in '=+−-×÷<>≤≥∈∉∃∀∑∏∫√' for c in text)
            lt,rt=l['text'],r['text']
            if max(l['conf'],r['conf'])<.83 and -.15<=gap<=.22 and min(len(lt),len(rt))>=6 and len(lt)+len(rt)>=24 and min(symbols(lt),symbols(rt))>=1 and symbols(lt)+symbols(rt)>=3:
                merges.append(dict(polygon=p.tolist(),text=l['text']+' '+r['text'],conf=min(l['conf'],r['conf']),source_rows=ids))
                continue
        if not any(not r['text'].strip() for r in old):continue
        text,conf=reread(im,p)
        offset=0
        for r in old:
            part=r['text']
            if not part.strip():continue
            at=text.find(part,offset)
            if at<0:break
            offset=at+len(part)
        else:
            if conf>=.88 and len(''.join(text.split()))>sum(len(''.join(r['text'].split())) for r in old):
                merges.append(dict(polygon=p.tolist(),text=text,conf=float(conf),source_rows=ids))
    used={i for r in merges for i in r['source_rows']}
    result=[r for i,r in enumerate(result) if i not in used]+merges
    result.sort(key=lambda r:min(r['source_rows']))
    data.update(rows=result,seconds=time.perf_counter()-t)
    (Path(__file__).parent/'results'/f.name).write_text(json.dumps(data,ensure_ascii=False),'utf8')
    print(f.name,len(rows),len(result),flush=True)




