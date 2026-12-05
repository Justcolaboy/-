"""Fetch pinned, attributed public blackboard data; never overwrite local labels."""
import concurrent.futures
import hashlib
import json
from pathlib import Path
import urllib.request
import time
from PIL import Image

ROOT=Path(__file__).resolve().parents[2]
REPO='Cute-Cube/blackboard-zhnum-datasets'
SHA='e9d4a3c6a0f3ae0566cea9b0850fb7930b358769'
OPENER=urllib.request.build_opener(urllib.request.ProxyHandler({}))

def fetch(path):
    target=ROOT/'data/public/zhnum'/path
    if not target.exists():
        target.parent.mkdir(parents=True,exist_ok=True)
        for attempt in range(3):
            try:
                content=OPENER.open(f'https://raw.githubusercontent.com/{REPO}/{SHA}/{path}',timeout=60).read()
                target.write_bytes(content)
                break
            except Exception:
                if attempt==2: raise
                time.sleep(attempt+1)
    return target

def main():
    tree=json.loads((ROOT/'docs/sources/github_trees.json').read_text(encoding='utf-8'))[REPO]['tree']
    images=sorted(x['path'] for x in tree if x['path'].startswith('data/C_blackboard_1280/images/val/') and x['path'].endswith('.jpg'))[:100]
    paths=['LICENSE','README.md','docs/data-cards.md']+images+[p.replace('/images/','/labels/').replace('.jpg','.txt') for p in images]
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        list(pool.map(fetch,paths))
    samples=[]; hashes=[]
    for i,path in enumerate(images):
        image=fetch(path)
        with Image.open(image) as img: w,h=img.size
        label=fetch(path.replace('/images/','/labels/').replace('.jpg','.txt'))
        lines=[]
        for n,line in enumerate(label.read_text().splitlines()):
            cls,x,y,bw,bh=map(float,line.split())
            x1,y1=max(0,(x-bw/2)*w),max(0,(y-bh/2)*h)
            x2,y2=min(w,(x+bw/2)*w),min(h,(y+bh/2)*h)
            lines.append(dict(id=str(n),polygon=[[x1,y1],[x2,y1],[x2,y2],[x1,y2]],text=list('一二三四五六七八九十')[int(cls)],ignore=False))
        sid='zhnum-'+image.stem
        annotation=ROOT/'data/annotations'/f'{sid}.json'
        annotation.parent.mkdir(parents=True,exist_ok=True)
        if not annotation.exists():
            annotation.write_text(json.dumps(dict(image_id=sid,annotation_level='character',lines=lines),ensure_ascii=False,indent=2),encoding='utf-8')
        samples.append(dict(id=sid,image=image.relative_to(ROOT/'data').as_posix(),annotation=annotation.relative_to(ROOT/'data').as_posix(),scenes=['chinese_numeral','blackboard'],annotation_level='character',source=f'https://github.com/{REPO}/tree/{SHA}',split='public_dev'))
        hashes.append(dict(id=sid,sha256=hashlib.sha256(image.read_bytes()).hexdigest()))
    for name,subset in [('public_pool',samples),('baseline20',samples[:20])]:
        (ROOT/f'data/{name}.json').write_text(json.dumps(dict(name=name,samples=subset),ensure_ascii=False,indent=2),encoding='utf-8')
    (ROOT/'docs/sources/public_data_inventory.json').write_text(json.dumps(dict(repo=REPO,commit=SHA,images=len(samples),unique_images=len({h['sha256'] for h in hashes}),license='CC BY-NC 4.0',annotation_level='character',hashes=hashes),indent=2),encoding='utf-8')
    print('Downloaded',len(samples),'real blackboard images; 20 selected for CHARACTER proxy baseline, not G1 line evaluation.')

if __name__=='__main__': main()
