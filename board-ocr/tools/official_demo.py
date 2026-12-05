"""Unmodified official OCR pipeline with explicit PP-OCRv6 small models."""
import os
from pathlib import Path
import tempfile
import sys
import time
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from boardocr.common import ROOT,load,save,validate
from boardocr.inference import unpack,jsonable,result_for
from PIL import Image,ImageOps
import numpy as np

def main():
    os.environ['PADDLE_PDX_CACHE_HOME']=str(Path(tempfile.gettempdir())/'boardocr_w1_models')
    from paddleocr import PaddleOCR
    ocr=PaddleOCR(text_detection_model_name='PP-OCRv6_small_det',text_recognition_model_name='PP-OCRv6_small_rec',
        use_doc_orientation_classify=False,use_doc_unwarping=False,use_textline_orientation=False,
        device='cpu',enable_mkldnn=False,cpu_threads=4)
    target=ROOT/'outputs/official_default'; timings=[]
    for sample in load(ROOT/'data/whiteboards20.json')['samples']:
        with Image.open(ROOT/'data'/sample['image']) as source:image=ImageOps.exif_transpose(source).convert('RGB')
        bgr=np.asarray(image)[:,:,::-1].copy(); start=time.perf_counter()
        raw=unpack(list(ocr.predict(bgr))[0]); elapsed=(time.perf_counter()-start)*1000
        save(target/'raw'/(sample['id']+'.json'),jsonable(raw))
        blocks=[]
        for i,(polygon,text,confidence) in enumerate(zip(raw['rec_polys'],raw['rec_texts'],raw['rec_scores'])):
            points=[[max(0,min(image.width,float(x))),max(0,min(image.height,float(y)))] for x,y in polygon]
            blocks.append(dict(id=f'line-{i+1:03}',type='text',polygon=points,text=text,confidence=float(confidence),review_state='pending',order=i))
        error=None if blocks else dict(code='NO_TEXT',message='No text',retryable=True)
        save(target/'results'/(sample['id']+'.json'),validate(result_for(sample,image.size,blocks,error)))
        timings.append(dict(id=sample['id'],pipeline_ms=elapsed,lines=len(blocks)))
        print(sample['id'],len(blocks),'official pipeline lines',flush=True)
    save(target/'run.json',dict(mode='official PaddleOCR default preprocessing; explicit small det/rec; optional orientation/unwarping disabled',
        rec_input='Official model configuration: height48 with dynamic width; not fixed320 reference experiment',
        timings=timings,timing_scope='First sample includes warmup. Host reference only; no phone performance claims.'))

if __name__=='__main__':main()
