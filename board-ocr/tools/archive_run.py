"""Archive lightweight evidence; keep original data/models out of Git."""
import hashlib
import importlib.metadata
import json
import sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from boardocr.common import ROOT,save

def main():
    packages=sorted(f'{d.metadata["Name"]}=={d.version}' for d in importlib.metadata.distributions())
    (ROOT/'board-ocr/requirements-lock.txt').write_text('\n'.join(packages)+'\n',encoding='utf-8')
    hashes=[]
    for model in ('PP-OCRv6_small_det','PP-OCRv6_small_rec'):
        for name in ('inference.json','inference.pdiparams','inference.yml'):
            p=ROOT/'models/cache/official_models'/model/name
            hashes.append(dict(model=model,file=name,bytes=p.stat().st_size,sha256=hashlib.sha256(p.read_bytes()).hexdigest()))
    save(ROOT/'docs/sources/model_hashes.json',hashes)
    for name in ('eval_h48.json','eval_h64.json','pages_h48.json','pages_h64.json','pages_official_default.json'):
        source=ROOT/'outputs'/name
        if source.exists(): (ROOT/'docs/sources'/name).write_bytes(source.read_bytes())
    for source,dest in [('baseline/run.json','numeric_run.json'),('whiteboards/run.json','whiteboards_run.json'),('official_default/run.json','official_default_run.json')]:
        path=ROOT/'outputs'/source
        if path.exists(): (ROOT/'docs/sources'/dest).write_bytes(path.read_bytes())

if __name__=='__main__':main()
