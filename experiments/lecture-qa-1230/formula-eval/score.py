from pathlib import Path
import hashlib,json,unicodedata as ud,re,statistics,math,sys,csv
from collections import Counter
sys.path.insert(0,'R:/a-publish-1218/board-ocr')
from boardocr.common import distance
wd=Path('formula-eval');models=Path('formula-models')
def load(p):return json.loads(p.read_text('utf-8-sig'))
meta=load(wd/'manifest.json');iso=load(wd/'iso.json')
subs=dict(zip('0123456789x','₀₁₂₃₄₅₆₇₈₉ₓ'));sups=dict(zip('0123456789-+αtn','⁰¹²³⁴⁵⁶⁷⁸⁹⁻⁺ᵅᵗⁿ'))
cmd=dict(alpha='α',ge='≥',geq='≥',geqslant='≥',le='≤',leq='≤',circ='∘',cdot='·',to='→',rightarrow='→',Rightarrow='⇒',Leftrightarrow='⇔',iff='⇔',implies='⇒',forall='∀',exists='∃',prime='′',in_='∈',lim='lim',bullet='•',times='×',ldots='…',colon=':',lt='<',gt='>',lparen='(',rparen=')',vert='|',mid='|')
cmd['in']='∈'
def canon(s):
 s=ud.normalize('NFC',s).translate(str.maketrans("’'−（）＋＝，：","′′-()+=,:"))
 s=s.strip()
 s=re.sub(r'\\(?:left|right|bigg?|Bigg?|mathrm|mathbf|mathit|mathnormal|operatorname|text|textrm|rm|quad|qquad|displaystyle|textstyle|limits|nolimits)\b','',s)
 s=re.sub(r'\\[,;:! ]','',s)
 s=re.sub(r'\\mathbb\s*\{\s*N\s*\}', 'ℕ',s)
 s=re.sub(r'\\[a-zA-Z]+',lambda m:cmd.get(m[0][1:],m[0]),s)
 s=''.join(s.split()).replace('$','')
 s=re.sub(r'\{([^{}])\}',r'\1',s)
 s=s.replace('^′','′').replace('^{′}','′')
 def script(m):
  op=m[1];body=m[2] or m[3];tab=subs if op=='_' else sups
  if body=='′' and op=='^':return '′'
  if op=='_' and body=='z→x':return body
  if all(c in tab for c in body):return ''.join(tab[c] for c in body)
  return op+'['+body+']'
 s=re.sub(r'([_^])(?:\{([^{}]+)\}|([^{}]))',script,s)
 return s.replace('{','').replace('}','')
def calc(path,group):
 rows=[json.loads(s) for s in path.read_text('utf-8-sig').splitlines() if s.strip()]
 assert len(rows)==27 and len(set(r['image'] for r in rows))==27
 result=[]
 for r in rows:
  idx=int(r['image'][:2])-1
  truth=(iso[idx]['ref'] if group=='isolated' else meta[idx]['reference'])
  digest=hashlib.sha256((wd/group/r['image']).read_bytes()).hexdigest()
  assert r['sha256']==digest==(iso if group=='isolated' else meta)[idx]['sha']
  assert r['threads']==4
  a,b=canon(truth),canon(r.get('text',''))
  result.append([idx+1,truth,r.get('text',''),a,b,int(a==b),distance(a,b),len(a),r['ms'],r.get('error','')])
 return result
def stats(rows):
 n=len(rows);t=sorted(r[8] for r in rows)
 return [n,sum(r[5] for r in rows),sum(r[6] for r in rows),sum(r[7] for r in rows),round(statistics.median(t),2),round(t[math.ceil(.95*n)-1],2),sum(bool(r[9]) for r in rows)]
def runs():
 for g in ['crops','isolated']:
  yield 'PP-OCRv6',g,'original',calc(wd/(g+'.jsonl'),g)
  for p in sorted((models/'measured').glob('*-'+g+'-*.jsonl')):
   if len(p.read_text('utf8').splitlines())!=27:continue
   model,mode=p.stem.split('-'+g+'-')
   yield model,g,mode,calc(p,g)
if __name__=='__main__':
 for m,g,v,rows in runs():print(m,g,v,stats(rows))

