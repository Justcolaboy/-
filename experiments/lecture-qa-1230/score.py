exec(open('alt.py',encoding='utf-8-sig').read().split('for part in sys.argv')[0])
def score(part,side):
 pairs=[]
 for key,gt in load(part).items():
  d=json.loads(Path(f'alt{key}-{side}-raw.json').read_text('utf8'));rows=d['rows']
  if part=='H':
   factor=Image.open(d['file']).width/d['shape'][1]
   for g in gt:g['polygon']=(np.array(g['polygon'])/factor).tolist()
  mm={i:j for i,j,v in match(gt,rows,.5)}
  for i,g in enumerate(gt):pairs.append((key,g['text'],rows[mm[i]] if i in mm else None))
 return pairs
def choose(r,modes):
 if not r:return ''
 best,conf=r['text'],r['conf']
 for m in modes:
  if m not in r['alt']:continue
  txt,c=r['alt'][m]
  if c>=max(.5,conf+.06) and len(norm(txt))>=.8*len(norm(r['text'])) and txt.strip():best,conf=txt,c
 return best
def calc(p,m):
 a=[(norm(g),norm(choose(r,m))) for _,g,r in p if r];return sum(distance(x,y) for x,y in a),sum(len(x) for x,y in a)
for part in sys.argv[1]:
 for side in ([960] if part=='H' else [960,1280]):
  p=score(part,side);print(part,side,len(p),sum(not r for _,_,r in p),calc(p,[]))
  for m in [['wide'],['inv'],['tight'],['bright'],['invwide'],['wide','invwide'],['wide','invwide','tight','bright']]:
   print(m,calc(p,m)[0])
  if part=='1' and side==960:
   for k,g,r in p:print(k,g,'=>',choose(r,[]))
