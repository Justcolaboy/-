from pathlib import Path
import json
for f in sorted(Path('.').glob('1_*-960*')):
 d=json.loads(f.read_text('utf8'));print(f.name,' '.join(r['text'] for r in d['rows'])[:160])
