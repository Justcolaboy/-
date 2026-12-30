import json,re
from pathlib import Path
p=Path(__file__)
exec(p.with_name('replay.py').read_text(encoding='utf8').split('for f in sorted((root/')[0])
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

assert offset((10,47,12,30),(23,22,10,25))<0
assert offset((10,7,12,29),(23,27,10,13))>0
assert offset((10,20,12,30),(23,20,10,30)) is None
assert offset((25,20,12,30),(10,2,10,22)) is None
assert locate([(20,10,13,25,20)],36,77,0)==(20,10,13,25)
assert locate([(20,10,13,25,20),(34,10,10,25,20)],36,77,0) is None
reports=[]
for f in sorted((root/'results').glob('*.json')):
    d=json.loads(f.read_text('utf8')); im=cv2.imdecode(np.fromfile(d['file'],np.uint8),1)
    im=cv2.resize(im,tuple(d['shape'][1::-1]),interpolation=cv2.INTER_AREA)
    for i,row in enumerate(d['rows']):
        if not re.search(r'[A-Za-z][0-9]',row.get('wide',row['text'])):continue
        a,b,c,e=np.array(row['polygon'])
        w=max(2,round(max(np.linalg.norm(a-b),np.linalg.norm(c-e))));h=max(2,round(max(np.linalg.norm(a-e),np.linalg.norm(b-c))))
        if w>=16*h:continue
        crop=warp(im,np.array(row['polygon']),w,h)
        width=max(320,min(768,32*math.ceil(48*w/h/32)))
        (text,_),peaks,mass=rec(crop,width,True)
        if len(peaks)!=len(text):continue
        gray=cv2.cvtColor(crop,cv2.COLOR_BGR2GRAY)
        ink=cv2.threshold(gray,0,255,cv2.THRESH_BINARY|cv2.THRESH_OTSU)[1]
        if np.mean(ink)>127:ink=255-ink
        _,_,stats,_=cv2.connectedComponentsWithStats(ink)
        used=min(width,math.ceil(48*w/h))
        def nearest(step):
            stride=width/len(mass)
            x=(step+.5)*stride*w/used
            tolerance=min(.10*h,.25*stride*w/used)
            return locate(stats[1:],x,h,tolerance)
        if not any(c in text for c in '=<>≤≥+−-×÷∑'):continue
        match=re.search(r'[A-Za-z][0-9](?=[\s).,;]*$)',text)
        if match:
            j=match.start()
            letter,digit=nearest(peaks[j]),nearest(peaks[j+1])
            shift=offset(letter,digit) if letter is not None and digit is not None else None
            if shift is not None:
                reports.append(dict(page=f.name,index=i,pair=match.group(),offset=shift,letter=tuple(map(int,letter)),digit=tuple(map(int,digit))))
p.with_name('digit-visual-candidates.json').write_text(json.dumps(reports,indent=2),encoding='utf8')
print(len(reports))



