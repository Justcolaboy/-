from pathlib import Path
from PIL import Image,ImageDraw
for n in [1,2]:
 for i,f in enumerate(sorted(next(Path('Q:/课堂板书测试集-20261230/多校板书测试集').glob('0'+str(n)+'_*')).glob('*.*'))):
  im=Image.open(f);im.draft('RGB',(640,480));im=im.resize((640,480));d=ImageDraw.Draw(im)
  for x in range(0,640,50):d.text((x,0),str(x),fill='red')
  for y in range(50,480,50):d.text((0,y),str(y),fill='red')
  im.save(f'{n}_{i+1:02}.jpg',quality=93)
