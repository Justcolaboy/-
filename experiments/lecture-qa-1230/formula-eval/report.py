from score import *
import html,base64,shutil
from collections import defaultdict
out=Path('Q:/课堂板书测试集-20261230/公式模型对照');out.mkdir(exist_ok=True)
allrows=list(runs())
files={};sizes={}
for m in set(a[0] for a in allrows):
 paths=[Path('R:/ocr-stage1/model_package/rec.onnx')] if m=='PP-OCRv6' else sorted((models/(m+'_infer')).glob('inference.*'))
 assert paths and all(x.is_file() for x in paths)
 files[m]=[(p.name,p.stat().st_size,hashlib.sha256(p.read_bytes()).hexdigest()) for p in paths]
 sizes[m]=sum(i[1] for i in files[m])
(out/'文件校验.json').write_text(json.dumps(files,indent=2),'utf8')
summary=[];details=[]
label={'isolated':'单独公式','crops':'原检测行','original':'原图','binary-pad':'二值补白','invert-stretch':'反色拉伸'}
def names(m):return 'PP-OCRv6 small' if m=='PP-OCRv6' else m
for m,g,v,rows in allrows:
 n,h,e,c,t,p,fail=stats(rows)
 summary.append([names(m),label[g],label[v],h,n,f'{100*h/n:.2f}%',f'{t:.1f}',f'{p:.1f}',f'{sizes[m]/1048576:.2f}',fail])
 for row in rows:
  i=row[0];details.append(dict(model=m,group=g,preprocess=v,id=i,page=meta[i-1]['page'],sha256=(meta if g=='crops' else iso)[i-1]['sha'],reference=row[1],prediction=row[2],refNorm=row[3],predNorm=row[4],correct=row[5],ms=row[8],error=row[9]))
(out/'逐项原始结果.json').write_text(json.dumps(details,ensure_ascii=False,indent=2),'utf8')
head=['模型','输入','预处理','全对','条数','完全正确率','中位毫秒','P95 毫秒','体积 MiB','失败']
with open(out/'对照汇总.csv','w',encoding='utf-8-sig',newline='') as f:
 w=csv.writer(f);w.writerow(head);w.writerows(summary)
def safe(x):return html.escape(str(x))
def tr(row):return '<tr>'+''.join('<td>'+safe(x)+'</td>' for x in row)+'</tr>'
h=['''<!doctype html><html lang="zh"><meta charset=utf-8><meta name=viewport content="width=device-width, initial-scale=1"><title>课堂学习助手 · 公式模型实测</title><style>body{background:#f4f7fb;color:#182f45;font:16px/1.6 system-ui;max-width:1080px;margin:auto;padding:3%}header,article{border-radius:18px;background:white;padding:22px;margin:16px 0}article{break-inside:avoid}h1{font-size:28px}h2{font-size:20px}small{color:#546477}a{color:#145dbf}table{border-collapse:collapse;width:100%;font-size:14px}td{border-bottom:1px solid #e1e7ef;padding:8px;vertical-align:top}code{white-space:pre-wrap;overflow-wrap:anywhere}div{overflow:auto}img{max-width:100%;max-height:175px}strong{color:#057252}nav{position:sticky;top:0;background:#f4f7fb;padding:10px}button{background:#155dbc;border:0;color:white;padding:10px 16px;border-radius:10px;cursor:pointer}.diff article[data-same="1"]{display:none}</style><header><small>课堂学习助手　/　2026.12.30　/　桌面 CPU</small><h1>同一批手写公式，三款模型逐条对照</h1><p>17 张板书，27 个原检测框。另从这 27 个框手工截取公式，模拟定位准确时的结果。两个分组不能合计为 54 个独立样本。</p><div><table>''',tr(head),*[tr(s) for s in summary],'''</table></div><p>✓ 表示规范化后整条与参考完全一致。对比保留变量大小写、上下标、导数和不等号。输出为原始识别文本，未替模型改字。耗时含预处理和解码，不含图片读取、模型加载、检测或选区操作。体积为本地识别权重或推理目录，未含运行库。</p></header><nav><a href="#isolated">单独公式</a>　<a href="#crops">原检测行</a>　<button onclick="document.body.classList.toggle('diff')">切换只看判分不同的样本</button></nav>''']
for g in ['isolated','crops']:
 h.append(f'<h1 id="{g}">{label[g]}</h1>')
 for i in range(1,28):
  rs=[r for r in details if r['group']==g and r['id']==i]
  same=int(len({r['correct'] for r in rs})==1)
  img=base64.b64encode((wd/g/f'{i:02}.png').read_bytes()).decode()
  h.append(f'<article data-same="{same}"><small>#{i:02}　{rs[0]["page"]}　原框 {meta[i-1]["row"]}</small><h2>参考　{safe(rs[0]["reference"])}</h2><img src="data:image/png;base64,{img}"><table>')
  for r in rs:
   mark='<strong>✓</strong>' if r['correct'] else '×'
   h.append(f'<tr><td style="width:30%">{safe(names(r["model"]))} · {label[r["preprocess"]]}</td><td>{mark} <code>{safe(r["prediction"])}</code></td><td style="width:12%">{r["ms"]:.1f} ms</td></tr>')
  h.append('</table></article>')
(out/'逐图核对.html').write_text(''.join(h)+'</html>','utf8')
print(*summary,sep='\n')
