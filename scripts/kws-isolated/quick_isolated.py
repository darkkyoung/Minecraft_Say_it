"""Small independent real isolated-word smoke check; no threshold tuning."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import sys
import urllib.parse
import urllib.request

import numpy as np
import soundfile as sf
from scipy.signal import resample
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'kws-mfa'))
from pretrained import spotter,replay
from experiment import RATE, TARGETS, UNKNOWN, CONFUSABLE, recognizer_result, write_json

# Real pronunciation files by HappyMidnight (CC BY-SA 4.0). Inference only.
FILES={'물':'Ko-물.ogg','눈':'Ko-눈.ogg','뒤':'Ko-뒤.ogg','거':'Ko-거.ogg',
       '원':'Ko-원.oga','각':'Ko-각.ogg','쪽':'Ko-쪽.ogg','안':'Ko-안.ogg'}

def main():
    p=argparse.ArgumentParser()
    p.add_argument('--out',type=Path,required=True)
    p.add_argument('--model',type=Path,required=True)
    p.add_argument('--vosk',type=Path,required=True)
    a=p.parse_args()
    a.out.mkdir(parents=True,exist_ok=True)
    audio={}
    report={'source':'HappyMidnight, Wiktionary/Wikimedia Commons, CC BY-SA 4.0',
            'scope':'two target types plus six unrelated spoken words, one speaker; smoke test only',
            'model_bytes':sum((a.model/f).stat().st_size for f in ('encoder.int8.onnx','decoder.int8.onnx','joiner.int8.onnx')),
            'download_errors':{},'sources':{},'thresholds':{}}
    for word,name in FILES.items():
        digest=hashlib.md5(name.encode()).hexdigest()
        url=f'https://upload.wikimedia.org/wikipedia/commons/{digest[0]}/{digest[:2]}/{urllib.parse.quote(name)}'
        report['sources'][word]='https://commons.wikimedia.org/wiki/File:'+urllib.parse.quote(name)
        try:
            req=urllib.request.Request(url,headers={'User-Agent':'SayItKwsLab/1.0 (speech recognition research, github.com/darkkyoung/Minecraft_Say_it)'})
            with urllib.request.urlopen(req,timeout=15) as resp:
                x,sr=sf.read(io.BytesIO(resp.read()),dtype='float32')
            if x.ndim>1:x=x.mean(axis=1)
            if sr!=RATE:x=resample(x,round(len(x)*RATE/sr)).astype(np.float32)
            audio[word]=x
        except Exception as e:
            report['download_errors'][word]=str(e)
    for t in (.35,.55,.75,.9,.95):
        s=spotter(a.model,a.out,t)
        rows=[]
        for word,x in audio.items():
            hits,elapsed=replay(s,x)
            rows.append(dict(word=word,expected=word if word in TARGETS else UNKNOWN,hits=hits,cpu_ms=elapsed))
        report['thresholds'][str(t)]=rows
    from vosk import Model, SetLogLevel
    SetLogLevel(-1)
    baseline=Model(str(a.vosk))
    report['vosk_proxy']={w:recognizer_result(baseline,np.pad(x,(0,4800)),[*TARGETS,*sorted(CONFUSABLE),'[unk]'])[0] for w,x in audio.items()}
    report['promotion']='blocked; no reliable rates from this tiny independent smoke check'
    write_json(a.out/'isolated-report.json',report)
    print(json.dumps(report,ensure_ascii=False),flush=True)

if __name__=='__main__': main()
