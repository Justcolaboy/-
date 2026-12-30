exec(open('score.py',encoding='utf-8-sig').read().rsplit('for part in sys.argv',1)[0])
exec('def rec_input'+Path('R:/ocr-finetune-01/evaluate.py').read_text('utf8').split('def rec_input')[1].split('def model')[0])
import csv;app=o
for part in '12H':
 p=score(part,960);results=[];calls=0;changed=0
 for key in load(part):
  d=json.loads(Path(f'alt{key}-960-raw.json').read_text('utf8'));im=cv2.imdecode(np.fromfile(d['file'],np.uint8),1);im=cv2.resize(im,tuple(d['shape'][1::-1]),interpolation=cv2.INTER_AREA)
  for r in d['rows']:
   c=crop(im,r['polygon']);h,w=c.shape[:2];r['before']=r['text'];r['after']=r['text']
   if w>=16*h:r['before']=r['after']=rec_on(o.rec,im,r['polygon'])
   elif w*48>320*h and r['conf']<.88:
    calls+=1;r['after']=choose(r,['wide']);changed+=int(r['before']!=r['after'])
  for k,g,r in p:
   if k!=key:continue
   a=next((x for x in d['rows'] if r and x['polygon']==r['polygon']),None)
   b,e=(a['before'],a['after']) if a else ('','')
   results.append([k,g,b,e,int(a is not None),len(norm(g)),distance(norm(g),norm(b)),distance(norm(g),norm(e))])
   if b!=e:print(k,b,' -> ',e)
  Path(key+'.replay.json').write_text(json.dumps(d,ensure_ascii=False),'utf8')
 with open(part+'.csv','w',encoding='utf-8-sig',newline='') as f:
  w=csv.writer(f);w.writerow(['页','人工转写','原策略','宽行重试','匹配','字数','原错误','新错误']);w.writerows(results)
 print(part,calls,changed,np.array([r[4:] for r in results]).sum(axis=0),np.array([r[4:] for r in results if r[4]]).sum(axis=0))


