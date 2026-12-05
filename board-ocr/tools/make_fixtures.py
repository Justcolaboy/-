"""Deterministic protocol fixtures, never real model accuracy evidence."""
import sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from PIL import Image, ImageDraw, ImageFont
from boardocr.common import ROOT, save

def main():
    target=ROOT/'schema/samples'; target.mkdir(parents=True,exist_ok=True)
    cases=[('single','Board note',.98),('unicode','板书：x + y = 2',.62),('tilted','f(x) = x^2',.81),('multiline','First line',.91),('empty','',0)]
    font=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',28)
    for name,text,confidence in cases:
        image=Image.new('RGB',(640,360),'#1d3430'); draw=ImageDraw.Draw(image)
        blocks=[]
        if text:
            draw.text((50,60),text,font=font,fill='#f3f0df')
            bounds=draw.textbbox((50,60),text,font=font)
            x1,y1,x2,y2=bounds
            blocks=[dict(id='line-001',type='text',polygon=[[x1,y1],[x2,y1],[x2,y2],[x1,y2]],text=text,confidence=confidence,review_state='pending' if confidence<.9 else 'accepted',order=0)]
            if name=='multiline':
                draw.text((50,150),'Second line',font=font,fill='#f3f0df')
                x1,y1,x2,y2=draw.textbbox((50,150),'Second line',font=font)
                blocks.append(dict(id='line-002',type='text',polygon=[[x1,y1],[x2,y1],[x2,y2],[x1,y2]],text='Second line',confidence=.7,review_state='pending',order=1))
            if name=='tilted':
                # A genuine sloped quadrilateral tests non-axis-aligned overlays.
                image=image.transform(image.size,Image.Transform.AFFINE,(1,0,0,-.08,1,0))
                for block in blocks:
                    block['polygon']=[[x,y+.08*x] for x,y in block['polygon']]
        image.save(target/(name+'.png'))
        result=dict(schema_version='0.1',status='ok' if blocks else 'error',image=dict(id=name,path=name+'.png',width=640,height=360,orientation='upright'),blocks=blocks,error=None if blocks else dict(code='NO_TEXT',message='Empty protocol fixture',retryable=True))
        save(target/(name+'.json'),result)
        if name=='multiline': save(target/'result_v0.1.json',result)

if __name__=='__main__': main()
