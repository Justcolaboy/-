import sys,json
from pathlib import Path
sys.path.insert(0,'Q:/board-note-handoff-2026-11-25/board-note')
from server.study_tools import study_result
pages=[json.loads(Path(f'results/1_{i:02}.json').read_text('utf8')) for i in range(1,9)]
blocks=[dict(ref=i,text='\n'.join(r['wide'] for r in d['rows'])) for i,d in enumerate(pages,1)]
ev=[dict(ref=4,quote='Mean value theorems')]
ev8=[dict(ref=8,quote='Darboux')]
nodes=[dict(id=1,parent=0,title='中值定理',text='第4张板书的主题',evidence=ev),dict(id=2,parent=1,title='达布定理',text='第8张板书中的定理',evidence=ev8)]
q=dict(type='single',stem='第4张板书的主题是什么？',choices=['中值定理','矩阵','行列式','概率'],answer='A',topic='微积分',explanation='原文标题为 Mean value theorems。',evidence=ev)
for kind,body,opts in [('framework',dict(nodes=nodes),dict(scope='course')),('quiz',dict(questions=[q]),dict(type='single',count='1',difficulty='normal')),('explain',dict(text='第八页写有达布定理。',evidence=ev8),dict(mode='plain'))]:
 assert study_result(kind,body,opts,blocks)==body
 print(kind,'ok')
for bad in [dict(ref=1,quote='Mean value theorems'),dict(ref=4,quote='unrelated quote')]:
 try:study_result('explain',dict(text='test',evidence=[bad]),dict(mode='plain'),blocks)
 except ValueError as e:assert 'unverified evidence' in str(e);print('rejected')
 else:raise AssertionError()
