from score import *
tables={}
for m,g,v,rows in runs():
 if g!='isolated':continue
 print(m,v,[r[0] for r in rows if r[5]])
 tables[m,v]=rows
for a,b in [('PP-FormulaNet-S','PP-FormulaNet_plus-S'),('PP-FormulaNet-S','PP-FormulaNet-S'),('PP-FormulaNet_plus-S','PP-FormulaNet_plus-S')]:
 if (b,'binary-pad') not in tables: continue
 x=tables[a,'invert-stretch'];y=tables[b,'binary-pad' if a==b else 'invert-stretch']
 z=[r for r,s in zip(x,y) if r[4]==s[4]]
 print(a,b,'agree',len(z),'right',sum(r[5] for r in z),[r[0] for r in z if not r[5]])
