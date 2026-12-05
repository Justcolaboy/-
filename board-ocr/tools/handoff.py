"""Pack reviewable A-to-B W1 deliverables and real model regression cases."""
import hashlib
import json
import shutil
import sys
import zipfile
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from boardocr.common import ROOT,load,save,validate

def main():
    target=ROOT/'data/golden'; target.mkdir(parents=True,exist_ok=True)
    records={r['id']:r for r in [json.loads(x) for x in (ROOT/'data/public/whiteboards/metadata.jsonl').read_text(encoding='utf-8').splitlines()]}
    entries=[]
    for i in range(1,6):
        sid=f'whiteboard-{i:02}'; folder=target/sid; folder.mkdir(exist_ok=True)
        src=ROOT/f'data/public/whiteboards/{i:02}.webp'
        shutil.copyfile(src,folder/'input.webp')
        expected=load(ROOT/f'outputs/whiteboards/h48/{sid}.json'); expected['image']['path']='input.webp'
        validate(expected); save(folder/'expected.json',expected)
        save(folder/'reference.json',records[f'{i:02}'])
        entries.append(dict(id=sid,input_sha256=hashlib.sha256(src.read_bytes()).hexdigest(),height=48))
    save(target/'manifest.json',dict(kind='observed_pipeline_regression',source_commit='c0e3455f7ea616894eabb24cd998f2a4173830a1',cases=entries))
    (target/'README.md').write_text('''# 五张真实白板回归快照

来源：danielrosehill/Whiteboard-OCR-Few-Shot-Learning，CC-BY-4.0。
https://github.com/danielrosehill/Whiteboard-OCR-Few-Shot-Learning/tree/c0e3455f7ea616894eabb24cd998f2a4173830a1/hf-dataset

input.webp 是真实输入，expected.json 是本次官方small权重H=48参考流水线的实际输出，包含模型错字；reference.json 为作者整页转写，不能把模型错字当人工真值。快照用于JSON解析、坐标叠层和流水线回归，不是人工审核后的准确性golden，也不包含DB/CTC原始张量。浮点置信度和框坐标跨后端可能轻微变化。
''',encoding='utf-8')
    shutil.copyfile(ROOT/'data/public/whiteboards/README.md',target/'UPSTREAM_README.md')
    files=[]
    for directory in ('board-ocr','schema','docs','eval','.github'):
        files.extend(p for p in (ROOT/directory).rglob('*') if p.is_file() and '__pycache__' not in p.parts and p.suffix!='.pyc')
    files.extend([ROOT/'README.md',ROOT/'.gitignore'])
    out=ROOT/'outputs/W1_A_handoff.zip'
    with zipfile.ZipFile(out,'w',zipfile.ZIP_DEFLATED) as z:
        for p in files:z.write(p,p.relative_to(ROOT))
        for p in target.rglob('*'):
            if p.is_file():z.write(p,Path('golden')/p.relative_to(target))
        # Twenty complete real whiteboards for B; expected results retain errors.
        for i in range(1,21):
            sid=f'whiteboard-{i:02}'; base=Path('real_samples20')/sid
            z.write(ROOT/f'data/public/whiteboards/{i:02}.webp',base/'input.webp')
            z.writestr((base/'reference.json').as_posix(),json.dumps(records[f'{i:02}'],ensure_ascii=False,indent=2))
            for h in (48,64):
                result=load(ROOT/f'outputs/whiteboards/h{h}/{sid}.json'); result['image']['path']='input.webp'
                validate(result)
                z.writestr((base/f'result_h{h}.json').as_posix(),json.dumps(result,ensure_ascii=False,indent=2))
            official=ROOT/f'outputs/official_default/results/{sid}.json'
            if official.exists():
                result=load(official);result['image']['path']='input.webp';validate(result)
                z.writestr((base/'result_official_default.json').as_posix(),json.dumps(result,ensure_ascii=False,indent=2))
        z.write(ROOT/'data/public/whiteboards/README.md','real_samples20/UPSTREAM_README.md')
        z.writestr('real_samples20/README.md','20张真实英文白板输入与48/64参考模型输出，CC-BY-4.0，作者和来源见UPSTREAM_README.md。result_h*.json是固定宽参考模型输出；如有result_official_default.json则为官方默认流水线输出。二者均包含模型错字；reference.json为作者整页转写，尚无人工行级框真值。image.path相对此JSON。')
        for folder in ('baseline','whiteboards','official_default'):
            for p in (ROOT/'outputs'/folder/'raw').rglob('*.json'):
                z.write(p,Path('raw_outputs')/folder/p.relative_to(ROOT/'outputs'/folder/'raw'))
            logfile=ROOT/'outputs'/folder/'inference.log'
            if logfile.exists():z.write(logfile,Path('raw_outputs')/folder/'inference.log')
        for p in (ROOT/'outputs/failure_cases').glob('*'):
            if p.is_file():z.write(p,Path('outputs/failure_cases')/p.name)
        for p in (ROOT/'outputs/eval').rglob('*'):
            if p.is_file():z.write(p,Path('evaluation')/p.relative_to(ROOT/'outputs/eval'))
        for p in (ROOT/'outputs').glob('pages_h*.*'):
            z.write(p,Path('evaluation')/p.name)
        for p in (ROOT/'outputs').glob('pages_official_default.*'):
            z.write(p,Path('evaluation')/p.name)
        z.writestr('ZIP_README.md','''# W1 A → B 交接包

先看docs/W1_checklist.md了解已完成与待验收项。G1尚未通过，schema待双方确认。

- real_samples20/：20张真实英文白板输入与模型结果，image.path相对同目录，B可直接读取作mock。
- schema/：v0.1定义及五组构造夹具；golden/：五组实际模型运行快照，尚未作为人工正确性真值。
- evaluation/：CSV、Markdown、JSON；匹配文本CER、扩展CER、英文整页CER分开命名。
- raw_outputs/：SDK原始det/rec字段、官方默认流水线JSON、运行日志；不是原始神经网络logits。
- outputs/failure_cases/：8例失败叠框截图和分析，docs/failure_analysis.md可直接跳转。
- eval/、board-ocr/：源码与一键入口；完整数据池和模型权重不随包分发。

要重跑：按README安装依赖并下载两份数据，再执行 `.venv/Scripts/python.exe eval/week1.py --infer`。已有本地数据和预测时可不加--infer重建报告。
''')
    print(out, out.stat().st_size,'bytes')

if __name__=='__main__':main()
