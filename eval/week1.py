"""Rebuild W1 deliverables, optionally rerunning all model inference."""
import argparse
import os
from pathlib import Path
import subprocess
import sys

ROOT=Path(__file__).resolve().parents[1]

def call(args,log=None):
    env=os.environ.copy(); env['PYTHONPATH']=str(ROOT/'board-ocr'); env['PYTHONIOENCODING']='utf-8'
    process=subprocess.Popen([sys.executable,*args],cwd=ROOT,env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,encoding='utf-8',errors='replace')
    stream=None
    if log:
        log.parent.mkdir(parents=True,exist_ok=True); stream=log.open('w',encoding='utf-8')
        stream.write('Command: '+repr(args)+'\n')
    try:
        for line in process.stdout:
            print(line,end='',flush=True)
            if stream:stream.write(line); stream.flush()
        code=process.wait()
        if code:raise subprocess.CalledProcessError(code,args)
    finally:
        if stream:stream.close()

def main():
    p=argparse.ArgumentParser(); p.add_argument('--infer',action='store_true'); a=p.parse_args()
    for manifest,folder in [('data/baseline20.json','outputs/baseline'),('data/whiteboards20.json','outputs/whiteboards')]:
        if a.infer:
            call(['-m','boardocr','run',manifest,'--out',folder],ROOT/folder/'inference.log')
    if a.infer:
        call(['board-ocr/tools/official_demo.py'],ROOT/'outputs/official_default/inference.log')
    if (ROOT/'outputs/official_default/results').exists():
        call(['board-ocr/tools/eval_pages.py','outputs/official_default/results','--out','outputs/pages_official_default.json'])
    for h in (48,64):
        call(['eval/run.py','--predictions',f'outputs/baseline/h{h}','--out',f'outputs/eval/character_h{h}'])
        # Preserve the original report paths for reproducible historical links.
        call(['-m','boardocr','eval','data/baseline20.json',f'outputs/baseline/h{h}','--out',f'outputs/eval_h{h}.json'])
        call(['board-ocr/tools/eval_pages.py',f'outputs/whiteboards/h{h}','--out',f'outputs/pages_h{h}.json'])
    for script in ('report','archive_run','failure_cases','handoff'):
        call([f'board-ocr/tools/{script}.py'])

if __name__=='__main__':main()
