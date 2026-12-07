import json
import tempfile
import unittest
import csv
import importlib.util
from pathlib import Path
from boardocr.common import load,save,ROOT,validate
from boardocr.evaluate import evaluate

class WorkflowTest(unittest.TestCase):
    def test_perfect_and_missing_prediction(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)
            result=load(ROOT/'schema/samples/single.json')
            gt=dict(image_id='single',annotation_level='line',lines=[dict(polygon=result['blocks'][0]['polygon'],text=result['blocks'][0]['text'],ignore=False)])
            save(p/'gt.json',gt)
            save(p/'manifest.json',dict(name='test',samples=[dict(id='single',annotation='gt.json',annotation_level='line',scenes=['test'])]))
            save(p/'pred/single.json',result)
            report=evaluate(p/'manifest.json',p/'pred',p/'report.json')
            self.assertEqual(report['overall']['cer'],0)
            self.assertEqual(report['by_scene']['test']['f1'],1)
            with self.assertRaises(FileNotFoundError):evaluate(p/'manifest.json',p/'missing',p/'bad.json')
    def test_outside_polygon_rejected(self):
        result=load(ROOT/'schema/samples/single.json')
        result['blocks'][0]['polygon'][0][0]=9999
        with self.assertRaises(ValueError):validate(result)
    def test_reading_order_requires_consecutive_zero_based_values(self):
        result = load(ROOT / 'schema/samples/multiline.json')
        result['blocks'].reverse()
        validate(result)
        result['blocks'][0]['order'] = result['blocks'][1]['order']
        with self.assertRaisesRegex(ValueError, 'Reading order'):
            validate(result)
    def test_error_is_not_valid_success(self):
        import jsonschema
        result=load(ROOT/'schema/samples/empty.json'); result['status']='ok'
        with self.assertRaises(jsonschema.ValidationError):validate(result)
    def test_csv_does_not_confuse_matched_cer_with_missed_text(self):
        from boardocr.metrics import score,aggregate
        spec=importlib.util.spec_from_file_location('w1_eval',ROOT/'eval/run.py')
        module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
        with tempfile.TemporaryDirectory() as directory:
            line=dict(polygon=[[0,0],[10,0],[10,10],[0,10]],text='一')
            missed=dict(polygon=[[30,0],[40,0],[40,10],[30,10]],text='二')
            row=score([line,missed],[line]);row.update(id='case',scenes=['test'])
            module.write_report(dict(dataset='test',images=1,annotation_levels=['line'],overall=aggregate([row]),by_scene={'test':aggregate([row])},per_image=[row]),directory)
            with (Path(directory)/'metrics.csv').open(encoding='utf-8-sig',newline='') as f:
                result=list(csv.DictReader(f))[0]
            self.assertEqual(float(result['cer_matched']),0)
            self.assertEqual(float(result['cer_with_detection_errors']),.5)
            self.assertEqual(float(result['recall']),.5)
    def test_sdk_raw_json_can_be_saved_without_numpy_loss(self):
        import numpy as np
        from boardocr.inference import jsonable
        value=dict(dt_polys=np.array([[[1,2],[3,4]]]),dt_scores=[np.float32(.5)])
        result=json.loads(json.dumps(jsonable(value),allow_nan=False))
        self.assertEqual(result,dict(dt_polys=[[[1,2],[3,4]]],dt_scores=[.5]))
    def test_trial50_requires_five_independent_review_files(self):
        spec=importlib.util.spec_from_file_location('w1_annotation',ROOT/'board-ocr/tools/annotation.py')
        module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
        with tempfile.TemporaryDirectory() as directory:
            folder=Path(directory); a=folder/'a'; b=folder/'b'
            line=dict(polygon=[[0,0],[10,0],[10,10],[0,10]],text='一')
            # Synthetic fixtures only: verify sampling arithmetic, not human QA.
            for i in range(5):
                save(a/f'{i}.json',dict(lines=[line]));save(b/f'{i}.json',dict(lines=[line]))
            module.agreement(a,b,folder/'quality.json',50)
            self.assertTrue(load(folder/'quality.json')['double_label_quality_pass'])
            module.agreement(a,b,folder/'quality.json',51)
            self.assertFalse(load(folder/'quality.json')['coverage_pass'])
            module.agreement(a,b,folder/'quality.json')
            self.assertFalse(load(folder/'quality.json')['double_label_quality_pass'])
    def test_prelabels_roundtrip_relative_paths(self):
        spec=importlib.util.spec_from_file_location('w1_annotation',ROOT/'board-ocr/tools/annotation.py')
        module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
        with tempfile.TemporaryDirectory() as directory:
            folder=Path(directory); manifest=folder/'manifest.json'
            save(manifest,dict(samples=[dict(id='single',image='images/single.png')]))
            result=load(ROOT/'schema/samples/single.json');save(folder/'pred/single.json',result)
            module.export(manifest,folder/'pred',folder/'labels/Label.txt',folder)
            self.assertTrue((folder/'labels/Label.txt').read_text(encoding='utf-8').startswith('images/single.png\t'))
            module.import_labels(manifest,folder/'labels/Label.txt',folder/'reviewed',folder)
            self.assertEqual(load(folder/'reviewed/single.json')['lines'][0]['text'],result['blocks'][0]['text'])

if __name__=='__main__':unittest.main()
