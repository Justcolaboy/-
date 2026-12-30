exec(open('score.py',encoding='utf-8-sig').read().rsplit("for part in sys.argv",1)[0])
import csv,statistics
path=Path('results')
docs={f.stem:json.loads(f.read_text('utf8')) for f in path.glob('*.json')}
assert len(docs)==40
out=Path('Q:/课堂板书测试集-20261230/桌面评测');out.mkdir(exist_ok=True)
methods=['base','wide','tuned']
with open(out/'逐行对照.csv','w',encoding='utf-8-sig',newline='') as f:
 w=csv.writer(f);w.writerow(['图片','参考文本','匹配','原版','加宽','加宽加微调','原版错字','加宽错字','微调错字'])
 for part in '12H':
  scores=[]
  for key,g,r in score(part,960):
   t=next((i for i in docs[key]['rows'] if r and i['polygon']==r['polygon']),None)
   preds=[t[m] if t else '' for m in methods];err=[distance(norm(g),norm(x)) for x in preds]
   w.writerow([key,g,bool(t),*preds,*err]);scores.append([int(bool(t)),len(norm(g)),*err])
   if err[1]!=err[2]:print(key,g,preds[1:],err)
  print(part,len(scores),np.sum(scores,axis=0),np.sum([s for s in scores if s[0]],axis=0))
with open(out/'整批推理.csv','w',encoding='utf-8-sig',newline='') as f:
 w=csv.writer(f);w.writerow(['图片','框数','重试后改变文本数','原版识别耗时秒','加宽耗时秒','加宽加微调耗时秒'])
 for k,d in sorted(docs.items()):w.writerow([Path(d['file']).parent.name+'/'+Path(d['file']).name,len(d['rows']),sum(r['base']!=r['wide'] for r in d['rows']),*[d[m] for m in methods]])
for part in ['1','2','34567','1234567']:
 subset=[d for k,d in docs.items() if k[0] in part]
 print(part,len(subset),sum(len(d['rows']) for d in subset),[round(statistics.median(d[m] for d in subset),3) for m in methods])
for grp in '12':
 with open(out/(('第八讲' if grp=='1' else '第七讲')+'识别对照.html'),'w',encoding='utf8') as f:
  import html
  f.write('<meta charset=utf-8><title>逐页核对</title><style>body{margin:4%;font:16px/1.5 system-ui}img{width:100%}table{width:100%;table-layout:fixed}td,th{overflow-wrap:anywhere;border-bottom:1px solid #ddd;padding:6px}tr.diff{background:#e2f3ff}</style><h1>板书识别逐页核对</h1>蓝底为文字改变的行，含误识别，需结合原图核对。')
  for k,d in sorted(docs.items()):
   if k[0]!=grp:continue
   rel='../多校板书测试集/'+Path(d['file']).parent.name+'/'+Path(d['file']).name
   f.write(f'<h2>第 {k[-2:]} 页</h2><a href="{rel}"><img loading=lazy src="{rel}"></a><table><tr><th>原版</th><th>加宽重试</th><th>微调候选</th></tr>')
   for r in d['rows']:f.write('<tr class="'+('diff' if r['base']!=r['wide'] else '')+'">'+''.join('<td>'+html.escape(r[m])+'</td>' for m in methods)+'</tr>')
   f.write('</table>')

