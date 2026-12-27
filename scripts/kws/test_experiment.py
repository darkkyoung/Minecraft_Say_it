import unittest
import numpy as np
from experiment import align_spans, features, metrics, partition, decisions, UNKNOWN, predict

class TestKws(unittest.TestCase):
    def test_alignment_requires_matching_reference_and_neighbour(self):
        decoded=[dict(word=w, start=i*.2,end=(i+1)*.2,conf=.95) for i,w in enumerate(['아주','물','많다'])]
        self.assertEqual(list(align_spans(['아주','물','많다'],decoded))[1],(1,.2,.4))
        self.assertFalse(any(i==1 for i,*_ in align_spans(['아주','문','많다'],decoded)))
        self.assertFalse(list(align_spans(['물'],[decoded[1]])))
    def test_reject_low_confidence(self):
        decoded=[dict(word=w,start=i*.2,end=(i+1)*.2,conf=.5) for i,w in enumerate(['아주','문','많다'])]
        self.assertFalse(list(align_spans(['아주','문','많다'],decoded)))
    def test_features(self):
        rng=np.random.default_rng(42)
        for n in (1440,3200,11520):
            f=features(rng.normal(0,.1,n))
            self.assertEqual(f.shape,(577,))
            self.assertTrue(np.isfinite(f).all())
    def test_decision(self):
        labels=np.array(['문','물',UNKNOWN])
        p=np.array([[.05,.91,.04],[.48,.49,.03],[.01,.01,.98]])
        self.assertEqual(decisions(p,labels,.8).tolist(),['물',UNKNOWN,UNKNOWN])
        m=metrics(['문','물',UNKNOWN],['물',UNKNOWN,'문'])
        self.assertEqual((m['wrong_target'],m['missed'],m['false_accept']),(1,1,1))
    def test_splits(self):
        a=[partition(i) for i in range(115)]
        self.assertEqual(a,[partition(i) for i in range(115)])
        self.assertEqual(set(a),{'train','validation','test'})

if __name__=='__main__':
    unittest.main()
