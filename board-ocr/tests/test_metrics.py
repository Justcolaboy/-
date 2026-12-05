import unittest
from boardocr.metrics import score, aggregate, match
from boardocr.common import distance, validate, load, ROOT

def line(x=0,text='一'):
    return dict(polygon=[[x,0],[x+10,0],[x+10,10],[x,10]],text=text)

class MetricsTest(unittest.TestCase):
    def test_identity(self):
        r=aggregate([score([line()],[line()])]); self.assertEqual((r['f1'],r['cer']),(1,0))
    def test_missing_and_hallucinated(self):
        r=score([line(text='二三')],[line(30,text='一')]); self.assertEqual((r['fn'],r['fp'],r['edits']),(1,1,3))
    def test_duplicate_is_false_positive(self):
        r=score([line()],[line(),line()]); self.assertEqual((r['tp'],r['fp']),(1,1))
    def test_maximum_cardinality(self):
        # Two GTs and two predictions; matching must not reuse either.
        self.assertEqual(len(match([line(),line(30)],[line(30),line()])),2)
    def test_ignored_area(self):
        g=line(); g['ignore']=True
        self.assertEqual(score([g],[line()])['fp'],0)
    def test_nfc_and_case(self):
        self.assertEqual(distance('é','e\u0301'),0); self.assertEqual(distance('A','a'),1)
    def test_empty_denominator(self):
        self.assertIsNone(aggregate([score([],[])])['cer'])
    def test_samples(self):
        for path in (ROOT/'schema/samples').glob('*.json'): validate(load(path))
    def test_recognition_aspect_ratio(self):
        import numpy as np
        from boardocr.inference import recognition_canvas
        x=recognition_canvas(np.full((100,50,3),255,np.uint8),48)
        self.assertEqual(x.shape,(48,320,3))
        self.assertTrue(np.all(x[:,:24]==255))
        self.assertTrue(np.all(x[:,24:]==127.5))

if __name__=='__main__': unittest.main()
