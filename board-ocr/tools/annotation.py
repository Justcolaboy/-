"""PPOCRLabel interchange and independent double-label quality report."""
import argparse
import json
import math
import sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from boardocr.common import load, save, normalize
from boardocr.metrics import match

def export(manifest,predictions,out,image_root=None):
    manifest=Path(manifest)
    rows=[]
    for sample in load(manifest)['samples']:
        result=load(Path(predictions)/(sample['id']+'.json'))
        if result['status']=='error' and result['error']['code']!='NO_TEXT':
            raise ValueError('Do not export failed predictions')
        labels=[dict(transcription=b['text'],points=b['polygon'],difficult=False) for b in result['blocks']]
        image_path=(manifest.parent/sample['image']).resolve()
        image=image_path.relative_to(Path(image_root).resolve()).as_posix() if image_root else image_path.as_posix()
        rows.append(image+'\t'+json.dumps(labels,ensure_ascii=False))
    Path(out).parent.mkdir(parents=True,exist_ok=True)
    Path(out).write_text('\n'.join(rows)+'\n',encoding='utf-8')

def import_labels(manifest,label_file,out,image_root=None):
    samples=load(manifest)['samples']
    mapping={str((Path(manifest).parent/s['image']).resolve()).replace('\\','/'):s for s in samples}
    seen=set()
    for row in Path(label_file).read_text(encoding='utf-8-sig').splitlines():
        name,raw=row.split('\t',1)
        path=Path(name)
        if not path.is_absolute():path=(Path(image_root) if image_root else Path(label_file).parent)/path
        key=path.resolve().as_posix()
        sample=mapping[key]
        if sample['id'] in seen: raise ValueError('Duplicate image in label file')
        seen.add(sample['id'])
        lines=[dict(id=str(i),polygon=x['points'],text=x['transcription'],ignore=bool(x.get('difficult',False))) for i,x in enumerate(json.loads(raw))]
        save(Path(out)/(sample['id']+'.json'),dict(image_id=sample['id'],annotation_level='line',lines=lines))
    if len(seen)!=len(samples): raise ValueError('Incomplete annotations')

def agreement(first,second,out,trial_images=None):
    first,second=Path(first),Path(second)
    files=sorted(first.glob('*.json'))
    if not files: raise ValueError('No annotations')
    if {p.name for p in files}!={p.name for p in second.glob('*.json')}: raise ValueError('Annotators must cover identical images')
    counts=dict(images=len(files),a_lines=0,b_lines=0,matched=0,text_equal=0)
    for path in files:
        a=[x for x in load(path)['lines'] if not x.get('ignore')]
        b=[x for x in load(second/path.name)['lines'] if not x.get('ignore')]
        pairs=match(a,b)
        counts['a_lines']+=len(a); counts['b_lines']+=len(b); counts['matched']+=len(pairs)
        counts['text_equal']+=sum(normalize(a[i]['text'])==normalize(b[j]['text']) for i,j,_ in pairs)
    denominator=counts['a_lines']+counts['b_lines']
    boundary=2*counts['matched']/denominator if denominator else None
    text=counts['text_equal']/counts['matched'] if counts['matched'] else None
    if trial_images is not None and (trial_images<counts['images'] or trial_images<1):
        raise ValueError('Trial image count must cover the double-label subset')
    required=math.ceil(.1*trial_images) if trial_images is not None else None
    coverage=trial_images is not None and trial_images>=50 and counts['images']>=required
    save(out,dict(**counts,boundary_agreement=boundary,text_agreement=text,
                  declared_trial_images=trial_images,required_double_images=required,coverage_pass=coverage,
                  double_label_quality_pass=coverage and boundary is not None and boundary>=.85 and text is not None and text>=.95,
                  note='Quality check only, not full G1. Trial count is caller-declared. Requires independent human labels; copied/model labels are not evidence.'))

if __name__=='__main__':
    p=argparse.ArgumentParser(); s=p.add_subparsers(dest='command',required=True)
    a=s.add_parser('export'); a.add_argument('manifest'); a.add_argument('predictions'); a.add_argument('out'); a.add_argument('--image-root')
    a=s.add_parser('import'); a.add_argument('manifest'); a.add_argument('labels'); a.add_argument('out'); a.add_argument('--image-root')
    a=s.add_parser('agreement'); a.add_argument('first'); a.add_argument('second'); a.add_argument('out'); a.add_argument('--trial-images',type=int)
    a=p.parse_args()
    if a.command=='export': export(a.manifest,a.predictions,a.out,a.image_root)
    elif a.command=='import': import_labels(a.manifest,a.labels,a.out,a.image_root)
    else: agreement(a.first,a.second,a.out,a.trial_images)
