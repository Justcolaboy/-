from pathlib import Path
import os,sys
for name in ['OPENBLAS_NUM_THREADS','OMP_NUM_THREADS','MKL_NUM_THREADS']:os.environ[name]='4'
src=Path('luna2/replay.py')
exec(compile(src.read_text('utf-8-sig').split('for f in sorted((root/')[0].replace('crop=warp(im,p,w,h)','crop=im').replace('rec(warp(im,p,w,h,margin))','rec(cv2.copyMakeBorder(im,margin,margin,0,0,cv2.BORDER_REPLICATE))'),str(src),'exec'),globals())
cv2.setNumThreads(1)
import hashlib,statistics
out=Path('formula-eval')
for folder in ['crops','isolated']:
 a=[]
 for f in sorted((out/folder).glob('*.png')):
  im=cv2.imread(str(f));h,w=im.shape[:2]
  a.append((im,np.array([[0,0],[w,0],[w,h],[0,h]],float),f))
 for im,p,f in a[:2]:reread(im,p)
 rows=[]
 for im,p,f in a:
  t=time.perf_counter();txt,conf=reread(im,p);ms=(time.perf_counter()-t)*1000
  rows.append(dict(image=f.name,sha256=hashlib.sha256(f.read_bytes()).hexdigest(),model='PP-OCRv6 small',threads=4,preprocess='original',ms=round(ms,3),text=txt))
 print(folder,len(rows),statistics.median(r['ms'] for r in rows))
 if folder=='crops':
  meta=json.loads((out/'manifest.json').read_text('utf8'));print('vs previous',[(r['image'],m['baseline'],r['text']) for m,r in zip(meta,rows) if m['baseline']!=r['text']])
 (out/(folder+'.jsonl')).write_text(''.join(json.dumps(r,ensure_ascii=False)+'\n' for r in rows),'utf8')
