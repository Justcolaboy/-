from pathlib import Path
from .common import load, save, validate
from .metrics import score, aggregate

def evaluate(manifest, predictions, output):
    manifest = Path(manifest)
    dataset = load(manifest)
    if not dataset['samples']:
        raise ValueError('Empty evaluation set')
    if len({s['id'] for s in dataset['samples']})!=len(dataset['samples']):
        raise ValueError('Duplicate manifest id')
    levels={s['annotation_level'] for s in dataset['samples']}
    if len(levels)!=1 or not levels <= {'line','character'}:
        raise ValueError('Evaluate one spatial annotation level at a time')
    rows, groups = [], {}
    for sample in dataset['samples']:
        gt = load(manifest.parent / sample['annotation'])
        if gt['image_id']!=sample['id'] or gt['annotation_level']!=sample['annotation_level']:
            raise ValueError('Ground-truth identity or level mismatch')
        result = validate(load(Path(predictions) / (sample['id']+'.json')))
        if result['image']['id'] != sample['id']:
            raise ValueError('Prediction image id mismatch')
        if result['status'] == 'error' and result['error']['code'] != 'NO_TEXT':
            raise ValueError(f"Inference failed: {sample['id']}: {result['error']}")
        row = score(gt['lines'], result['blocks'])
        row.update(id=sample['id'], scenes=sample['scenes'], annotation_level=sample['annotation_level'])
        rows.append(row)
        for scene in sample['scenes']:
            groups.setdefault(scene, []).append(row)
    report = dict(dataset=dataset['name'], annotation_levels=sorted({r['annotation_level'] for r in rows}),
                  images=len(rows), overall=aggregate(rows),
                  by_scene={k:aggregate(v) for k,v in groups.items()}, per_image=rows)
    save(output, report)
    return report
