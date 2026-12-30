from score import *
import base64
out=Path('Q:/课堂板书测试集-20261230/公式模型对照')
data=load(out/'逐项原始结果.json')
assert len(data)==216 and len(set(r['page'] for r in data))==17 and not any(r['error'] for r in data)
assert len({(r['model'],r['group'],r['preprocess'],r['id']) for r in data})==216
assert [m['baseline'] for m in meta]==[r['prediction'] for r in data if r['model']=='PP-OCRv6' and r['group']=='crops']
doc=(out/'逐图核对.html').read_text('utf8')
png=re.findall('data:image/png;base64,([^"]+)',doc)
assert len(png)==54 and [hashlib.sha256(base64.b64decode(img)).hexdigest() for img in png]==[r['sha'] for r in iso+meta]
assert all(canon(a)==canon(b) for a,b in [(r"f^{\prime}(x)=x^{2}",'f′(x)=x²'),(r'a_{12}x_{1}', 'a₁₂x₁')])
assert all(canon(a)!=canon(b) for a,b in [('x2','x²'),('f(x)','f′(x)'),('x>0','x≥0'),('a','A'),('N','ℕ')])
for m,g,v,rows in runs():
 print(m,g,v,'correct',[r[0] for r in rows if r[5]])
print('ok',len(data),len(png))
