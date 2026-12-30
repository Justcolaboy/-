from PIL import Image,ImageDraw
from pathlib import Path
import json,hashlib
out=Path('formula-eval')
sub=out/'isolated';sub.mkdir(exist_ok=True)
bounds={1:(78,150),2:(0,60),3:(199,316),4:(268,345),6:(81,323),7:(48,84),8:(0,103),10:(95,345),11:(234,345),12:(128,345),13:(204,345),14:(221,345),16:(254,345),17:(0,154),19:(77,306),20:(143,340),24:(21,220),25:(10,200)}
gold=['f′(x)','f′','f′(x)','f′(x)=0','f(x)=x²','f′(x)=2x','uₓ','f′(x)','(f+g)′(x)=f′(x)+g′(x)','f(x)=x²','f′(x)=0','f(b)=f(a)⇒∃x∈(a,b):f′(x)=0','f′(x)=0','f′(x)≥0','z=Aeᵗ','f′(x)<f′(y)','f(x)=ax+b','f(x)=xⁿ(n∈ℕ)','f′(x)=nxⁿ⁻¹','f′(x)=αxᵅ⁻¹','(f·g)′(x)=f′(x)g(x)+g′(x)f(x)','(g∘f)′(x)=g′(f(x))f′(x)','lim z→x uₓ(z)=0','3x₁+5x₂=b₁','7x₁+8x₂=b₂','a₁₁x₁+a₁₂x₂=b₁','a₂₁x₁+a₂₂x₂=b₂']
sheet=Image.new('RGB',(1050,9*112),'#eee');draw=ImageDraw.Draw(sheet);meta=[]
for idx,t in enumerate(gold,1):
 im=Image.open(out/'crops'/f'{idx:02}.png');s=min(345/im.width,89/im.height,1)
 l,r=bounds.get(idx,(0,im.width*s));a,b=round(l/s),min(im.width,round(r/s))
 pic=im.crop((a,0,b,im.height));f=sub/f'{idx:02}.png';pic.save(f)
 meta.append(dict(id=idx,left=a,right=b,ref=t,sha=hashlib.sha256(f.read_bytes()).hexdigest()))
 pic.thumbnail((345,89));x=(idx-1)%3*350;y=(idx-1)//3*112;sheet.paste(pic,(x,y));draw.text((x,y+89),str(idx),fill='black')
sheet.save(out/'iso.jpg',quality=95)
(out/'iso.json').write_text(json.dumps(meta,ensure_ascii=False),'utf8')

