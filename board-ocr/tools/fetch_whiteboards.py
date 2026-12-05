"""Small author-published CC-BY-4.0 corpus with page transcriptions."""
import concurrent.futures
import hashlib
import json
import sys
import urllib.request
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from boardocr.common import ROOT,save

REPO='danielrosehill/Whiteboard-OCR-Few-Shot-Learning'
SHA='c0e3455f7ea616894eabb24cd998f2a4173830a1'

def main():
    folder=ROOT/'data/public/whiteboards'; folder.mkdir(parents=True,exist_ok=True)
    opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))
    def get(name):
        target=folder/name
        if not target.exists():
            target.write_bytes(opener.open(f'https://raw.githubusercontent.com/{REPO}/{SHA}/hf-dataset/data/{name}',timeout=60).read())
        return target
    records=[json.loads(x) for x in get('metadata.jsonl').read_text(encoding='utf-8').splitlines()]
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        list(pool.map(get,[r['file_name'] for r in records]))
    readme=opener.open(f'https://raw.githubusercontent.com/{REPO}/{SHA}/hf-dataset/README.md',timeout=60).read()
    (folder/'README.md').write_bytes(readme)
    samples=[]
    for r in records:
        samples.append(dict(id='whiteboard-'+r['id'],image='public/whiteboards/'+r['file_name'],
            annotation='public/whiteboards/metadata.jsonl',scenes=['whiteboard','english',r['category']],
            annotation_level='page_transcription',split='public_dev'))
    save(ROOT/'data/whiteboards20.json',dict(name='english_whiteboards20',samples=samples[:20]))
    save(ROOT/'docs/sources/whiteboards_inventory.json',dict(repo=REPO,commit=SHA,license='CC-BY-4.0 (hf-dataset README)',images=len(records),
        limitation='Single author, English, page transcription only; no line boxes. Not Chinese G1 evidence.',
        files=[dict(file=r['file_name'],sha256=hashlib.sha256(get(r['file_name']).read_bytes()).hexdigest()) for r in records]))
    print('Downloaded',len(records),'English whiteboards; 20 selected for page transcription experiment.')

if __name__=='__main__':main()
