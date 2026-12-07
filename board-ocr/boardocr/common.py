import json
from pathlib import Path
import unicodedata

ROOT = Path(__file__).resolve().parents[2]

def load(path):
    return json.loads(Path(path).read_text(encoding='utf-8-sig'))

def save(path, obj):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, ensure_ascii=False, indent=2, allow_nan=False) + '\n', encoding='utf-8')

def normalize(text):
    # NFC only: retain whitespace, case, punctuation and mathematical symbols.
    return unicodedata.normalize('NFC', text)

def distance(a, b):
    a, b = normalize(a), normalize(b)
    row = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        nxt = [i]
        for j, cb in enumerate(b, 1):
            nxt.append(min(nxt[-1]+1, row[j]+1, row[j-1]+(ca != cb)))
        row = nxt
    return row[-1]

def validate(result):
    import jsonschema
    from shapely.geometry import Polygon
    jsonschema.validate(result, load(ROOT / 'schema/result_v0.1.json'))
    blocks = result['blocks']
    if sorted(block['order'] for block in blocks) != list(range(len(blocks))):
        raise ValueError('Reading order must be consecutive and zero-based')
    ids = set()
    image = result['image']
    for block in blocks:
        if block['id'] in ids:
            raise ValueError('Duplicate block id')
        ids.add(block['id'])
        if not Polygon(block['polygon']).is_valid or Polygon(block['polygon']).area <= 0:
            raise ValueError('Invalid polygon')
        for x, y in block['polygon']:
            if not (0 <= x <= image['width'] and 0 <= y <= image['height']):
                raise ValueError('Polygon outside upright image')
    if result['status'] == 'ok' and not result['blocks']:
        raise ValueError('Use NO_TEXT for empty results')
    return result
