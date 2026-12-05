"""Official Paddle modules, shared detection and two recognition heights."""
import os
import time
import math
import hashlib
import shutil
import tempfile
from pathlib import Path
import numpy as np
from PIL import Image, ImageOps
from .common import ROOT, load, save, validate

class PipelineError(RuntimeError):
    def __init__(self,code,message):
        self.error=dict(code=code,message=message,retryable=code=='INFERENCE_FAILED')
        super().__init__(message)

def unpack(result):
    result = result.json
    return result.get('res', result)

def jsonable(value):
    if isinstance(value,np.ndarray):return value.tolist()
    if isinstance(value,np.generic):return value.item()
    if isinstance(value,dict):return {k:jsonable(v) for k,v in value.items()}
    if isinstance(value,(list,tuple)):return [jsonable(v) for v in value]
    return value

def crop(image, points):
    import cv2
    p = np.asarray(points, np.float32)
    w = max(1, round(max(np.linalg.norm(p[0]-p[1]), np.linalg.norm(p[2]-p[3]))))
    h = max(1, round(max(np.linalg.norm(p[0]-p[3]), np.linalg.norm(p[1]-p[2]))))
    target = np.float32([[0,0],[w-1,0],[w-1,h-1],[0,h-1]])
    return cv2.warpPerspective(image, cv2.getPerspectiveTransform(p,target),(w,h),borderMode=cv2.BORDER_REPLICATE)

def recognition_canvas(image, height, width=320):
    """Preserve short-line aspect ratio before SDK static input resizing."""
    import cv2
    scaled_width=min(width,max(1,math.ceil(height*image.shape[1]/image.shape[0])))
    canvas=np.full((height,width,3),127.5,dtype=np.float32)
    canvas[:,:scaled_width]=cv2.resize(image,(scaled_width,height))
    return canvas

def result_for(sample, image, blocks, error=None):
    return dict(schema_version='0.1', status='error' if error else 'ok',
                image=dict(id=sample['id'],path=sample['image'],width=image[0],height=image[1],orientation='upright'),
                blocks=blocks, error=error)

def run(manifest, out, heights=(48,64), threshold=.9, device='cpu'):
    if not 0 <= threshold <= 1:
        raise ValueError('Review threshold must be within [0,1]')
    # Paddle's native Windows loader cannot open some Unicode model paths.
    # Keep an ASCII runtime cache, then archive the exact downloaded artifacts.
    runtime_cache=Path(tempfile.gettempdir())/'boardocr_w1_models'
    os.environ['PADDLE_PDX_CACHE_HOME']=str(runtime_cache)
    archived=ROOT/'models/cache/official_models'
    if archived.exists():
        shutil.copytree(archived,runtime_cache/'official_models',dirs_exist_ok=True)
    try:
        from paddleocr import TextDetection, TextRecognition
    except Exception as exc:
        raise PipelineError('MODEL_LOAD_FAILED',str(exc)) from exc
    import cv2
    import importlib.metadata
    common = dict(device=device, enable_mkldnn=False, cpu_threads=4)
    try:
        det = TextDetection(model_name='PP-OCRv6_small_det', **common)
        recs = {h:TextRecognition(model_name='PP-OCRv6_small_rec', input_shape=(3,h,320), **common) for h in heights}
    except Exception as exc:
        raise PipelineError('MODEL_LOAD_FAILED',str(exc)) from exc
    shutil.copytree(runtime_cache/'official_models',archived,dirs_exist_ok=True)
    manifest = Path(manifest)
    samples = load(manifest)['samples']
    if not samples:
        raise ValueError('No samples')
    if len({s['id'] for s in samples})!=len(samples):
        raise ValueError('Duplicate manifest id')
    timings=[]
    # Synthetic warmup does not decode user images; even a corrupt first image
    # can therefore follow the normal INVALID_IMAGE path below.
    first=np.full((736,736,3),127,np.uint8)
    try:
        list(det.predict(first))
        for rec in recs.values():
            list(rec.predict(np.full((48,160,3),255,np.uint8)))
    except Exception as exc:
        raise PipelineError('INFERENCE_FAILED',str(exc)) from exc
    for sample in samples:
        start=time.perf_counter()
        try:
            with Image.open(manifest.parent/sample['image']) as src:
                rgb=ImageOps.exif_transpose(src).convert('RGB')
            size=rgb.size
            bgr=np.asarray(rgb)[:,:,::-1].copy()
        except (OSError, ValueError) as exc:
            for h in heights:
                save(Path(out)/f'h{h}'/(sample['id']+'.json'), result_for(sample,(1,1),[],dict(code='INVALID_IMAGE',message=str(exc),retryable=False)))
            continue
        try:
            detected=unpack(list(det.predict(bgr))[0])
        except Exception as exc:
            raise PipelineError('INFERENCE_FAILED',f"{sample['id']}: {exc}") from exc
        save(Path(out)/'raw/det'/(sample['id']+'.json'),jsonable(detected))
        polygons=detected['dt_polys']
        # Enforce canonical clockwise order starting at top-left for cropping.
        polygons=sorted(polygons,key=lambda p:(min(pt[1] for pt in p),min(pt[0] for pt in p)))
        crops=[crop(bgr,p) for p in polygons]
        det_ms=(time.perf_counter()-start)*1000
        for h,rec in recs.items():
            t=time.perf_counter()
            canvases=[recognition_canvas(c,h) for c in crops]
            try:
                predictions=[unpack(r) for r in rec.predict(canvases,batch_size=1)] if crops else []
            except Exception as exc:
                raise PipelineError('INFERENCE_FAILED',f"{sample['id']}: {exc}") from exc
            if len(predictions)!=len(polygons):
                raise PipelineError('INFERENCE_FAILED','Recognition result count mismatch')
            save(Path(out)/f'raw/rec_h{h}'/(sample['id']+'.json'),dict(
                image_id=sample['id'],input_shape=[3,h,320],
                ordered_polygons=jsonable(polygons),results=jsonable(predictions)))
            blocks=[]
            for i,(p,r) in enumerate(zip(polygons,predictions)):
                conf=float(r['rec_score'])
                points=[[max(0,min(size[0],float(x))),max(0,min(size[1],float(y)))] for x,y in p]
                blocks.append(dict(id=f'line-{i+1:03}',type='text',polygon=points,text=r['rec_text'],confidence=conf,
                                   review_state='accepted' if conf>=threshold else 'pending',order=i))
            error=None if blocks else dict(code='NO_TEXT',message='No text detected',retryable=True)
            result=validate(result_for(sample,size,blocks,error))
            save(Path(out)/f'h{h}'/(sample['id']+'.json'),result)
            timings.append(dict(id=sample['id'],height=h,det_decode_crop_ms=det_ms,rec_ms=(time.perf_counter()-t)*1000,lines=len(blocks)))
        print(sample['id'],len(polygons),'regions',flush=True)
    save(Path(out)/'run.json',dict(model_det='PP-OCRv6_small_det',model_rec='PP-OCRv6_small_rec',
        device=device,heights=list(heights),accept_threshold=threshold,manifest_sha256=hashlib.sha256(manifest.read_bytes()).hexdigest(),
        packages={p:importlib.metadata.version(p) for p in ('paddleocr','paddlepaddle','paddlex','numpy')},timings=timings,
        timing_note='Warmup excluded. Shared detection includes decode, crop and detection. rec_ms includes recognition, conversion and JSON write; not pure model latency.'))
