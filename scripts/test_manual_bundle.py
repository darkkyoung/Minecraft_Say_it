import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile
from manual_bundle import build, sha, verify

class ManualBundleTests(unittest.TestCase):
    def test_exact_payloads_and_version_rejection(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cache = root / 'validation-cache'
            cache.mkdir()
            mc = '26.4.1'
            paths = []
            for i, meta in enumerate((
                {'id':'sayit','version':'1.0.0+'+mc,'depends':{'minecraft':'='+mc}},
                {'id':'fabric-api','version':'0.170.1+'+mc},
            )):
                p = cache / f'payload-{i}.bin'
                with zipfile.ZipFile(p,'w') as z:
                    z.writestr('fabric.mod.json', json.dumps(meta))
                paths.append(p)
            model = cache / 'payload-2.bin'
            with zipfile.ZipFile(model,'w') as z:
                z.writestr('vosk-model-small-ko-0.22/am/final.mdl', b'fixture')
                z.writestr('vosk-model-small-ko-0.22/graph/Gr.fst', b'fixture')
            paths.append(model)
            payloads = [dict(role=role,name=name,sha256=sha(p),size=p.stat().st_size) for role,name,p in zip(
                ['sayit','fabricApi','model'], ['sayit-'+mc+'.jar','fabric-api-0.170.1+'+mc+'.jar','vosk-model-small-ko-0.22.zip'], paths)]
            m = dict(minecraftVersion=mc,modVersion='1.0.0+'+mc,loaderVersion='0.20.1',
                fabricApiVersion='0.170.1+'+mc,channel='stable',commit='a'*40,files=payloads)
            (root/'manifest.json').write_text(json.dumps(m))
            with patch('manual_bundle.MODEL_SHA',sha(model)):
                bundle = build(root,root/'out')
                self.assertTrue(verify(bundle,m))
                with zipfile.ZipFile(bundle) as z:
                    self.assertEqual(z.read('mods/sayit-'+mc+'.jar'),paths[0].read_bytes())
                    self.assertEqual(z.read('config/sayit/vosk-model-small-ko-0.22.zip'),model.read_bytes())
                paths[0].write_bytes(b'corrupt')
                with self.assertRaises(ValueError): build(root,root/'out')
                m['modVersion']='1.0.0+26.4'
                (root/'manifest.json').write_text(json.dumps(m))
                with self.assertRaises(ValueError): build(root,root/'out')

if __name__ == '__main__':
    unittest.main()
