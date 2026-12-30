import json,shutil
from pathlib import Path
from PIL import Image
work=Path.cwd()
out=work/'dataset';out.mkdir(exist_ok=True)
main=Path(r'Q:\A阶段1-板书标注\新增样本与首批标注\原图核对初稿')
def rect(l,t,r,b):return [[l,t],[r,t],[r,b],[l,b]]
dataset=[]
for id,folder,group in [('classroom-01',r'R:\annotation-phase1\upright','G01'),('supplement-12',r'R:\annotation-phase2','N02')]:
 p=Path(folder)/(id+'.png')
 shutil.copyfile(p,out/p.name)
 j=json.loads((main/(id+'.json')).read_text('utf8'))
 dataset.append(dict(id=id,image=p.name,group=group,split='train',lines=j['lines']))
def board(id,group,split,size,entries):
 p=Path(r'R:\annotation-phase1\upright')/(id+'.png')
 with Image.open(p) as im:w,h=im.size
 lines=[]
 for i,(text,l,t,r,b) in enumerate(entries):
  assert 0<=l<r<=size[0] and 0<=t<b<=size[1]
  pts=[[round(x*w/size[0]),round(y*h/size[1])] for x,y in rect(l,t,r,b)]
  lines.append(dict(id=str(i+1),polygon=pts,text=text,ignore=not text))
 shutil.copyfile(p,out/p.name)
 dataset.append(dict(id=id,image=p.name,group=group,split=split,lines=lines))
board('classroom-11','G04','train',(1440,966),[
 ('§17.1 可微性',219,410,500,482),('z=f(x,y),(x₀,y₀) z₀=f(x₀,y₀)',95,483,618,552),
 ('Δz=AΔx+BΔy+o(ρ)',94,550,529,617),('A=fₓ(x₀,y₀),B=fᵧ(x₀,y₀)',99,626,548,693),
 ('dz=fₓ(x₀,y₀)dx+fᵧ(x₀,y₀)dy',88,699,553,773),('z−z₀≈fₓ(x₀,y₀)(x−x₀)+fᵧ(x₀,y₀)(y−y₀)',73,773,673,848),
 ('',70,847,479,966),('§17.2 复合函数微分法',781,414,1190,487),('复习：复合函数',721,488,983,555),
 ('z=f(u,v)',727,565,931,635),('dz=?',963,556,1084,618),('u=u(x,y),v=v(x,y)',719,639,1034,691),
 ('例 z=sin(u+v)',705,697,957,754),('u=x+y',979,695,1086,739),('v=xy',980,751,1073,791),
 ('z=sin(x+y+xy)',699,774,951,827),('本质：z是关于x,y的函数',708,824,1125,899),
 ('dz=zₓdx+zᵧdy',1122,803,1347,858),('z',1175,504,1206,535),('u',1137,619,1166,653),
 ('v',1210,618,1232,651),('x',1104,721,1133,758),('y',1149,722,1176,773),('x',1187,723,1217,756),('y',1229,714,1259,776),
 ('',1397,468,1440,951)])
board('classroom-19','G06','test',(1440,586),[
 ('§2.1 二阶和三阶行列式',444,20,951,95),
 ('一、二阶行列式',46,69,352,123),('引例',52,137,130,180),
 ('3x₁+5x₂=b₁',154,122,356,173),('7x₁+8x₂=b₂',166,175,363,213),
 ('',365,122,662,207),('一般',47,216,130,269),('a₁₁x₁+a₁₂x₂=b₁',159,221,374,267),
 ('a₂₁x₁+a₂₂x₂=b₂',164,268,386,310),('',386,216,752,304),('1. 定义',33,309,124,367),
 ('',139,297,513,381),('',537,316,737,386),('2. 计算',37,376,147,428),('对角线法则',161,378,326,431),
 ('3. 应用解方程组',41,441,288,502),('克拉默法则',299,436,461,496),('',81,484,709,559),
 ('二、三阶行列式',798,86,1091,150),('1. 定义',805,147,889,192),('',905,131,1129,314),
 ('',1099,124,1440,226),('2. 计算',792,270,899,309),('对角线法则',912,278,1062,326),
 ('3. 应用解方程组',794,330,1029,385),('克拉默法则',1074,331,1235,382),
 ('',843,382,1440,502),('',817,494,1432,577)])
# Secondary stress case added after the weights were frozen. Only clearly
# transcribable portions are scored. The remaining formula areas are ignored.
board('classroom-15','G05','test',(1244,1000),[
 ('二 Lagrange中值Th',34,146,312,196),
 ('1.Th 若f(x)满足',52,175,251,232),
 ('①在[a,b]上连续',257,192,432,244),
 ('②在(a,b)内可导',443,207,626,259),
 ('',148,226,622,306),('',34,249,678,355),('',56,297,453,384),
 ('在(a,b)内可导',99,349,274,393),
 ('',284,335,674,454),
 ('',45,475,662,608),
 ('若a<b',139,601,228,640),
 ('即 a<ξ<b',348,594,492,631),
 ('b<a',172,633,228,668),
 ('b<ξ<a',409,636,492,667),
 ('a与b大小无关',173,663,340,698),
 ('',338,653,621,703),
 ('',106,687,679,792),
 ('',715,228,1244,489),
 ('',721,501,1244,777)])
assert len({d['group'] for d in dataset})==len(dataset)
(out/'boards.json').write_text(json.dumps(dataset,ensure_ascii=False,indent=2),'utf8')
for d in dataset:
 print(d['id'],d['split'],sum(not l['ignore'] for l in d['lines']),len(d['lines']),flush=True)
