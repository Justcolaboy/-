from score import *
for m,g,v,rows in runs():
 if g!='isolated' or v=='binary-pad':continue
 print(m)
 for kind,pat in [('derivative',r'′'),('sub',r'[₀₁₂₃ₓ]'),('super',r'[⁰¹²³⁴⁵⁶⁷⁸⁹ᵅⁿᵗ⁻]')]:
  z=[r for r in rows if re.search(pat,r[3])]
  print(kind,len(z),sum(r[5] for r in z))
 for r in rows:
  if r[5]: assert len(r[4]) and r[4]==r[3]
 print('all',sum(r[5] for r in rows))
