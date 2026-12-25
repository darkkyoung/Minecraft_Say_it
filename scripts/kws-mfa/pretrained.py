"""Research-only screen of a compact pretrained Korean streaming KWS model."""
import argparse
from collections import Counter
import json
from pathlib import Path
import sys
import time

import numpy as np
from scipy.signal import resample
import soundfile as sf
import sentencepiece as spm
import sherpa_onnx

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'kws'))
from experiment import TARGETS, UNKNOWN, RATE, partition, metrics, write_json, recognizer_result, CONFUSABLE

THRESHOLDS = (.35,.55,.75,.90,.95)

def spotter(model, out, threshold):
    bpe=spm.SentencePieceProcessor(model_file=str(model/'bpe.model'))
    keyword_file=out/f'keywords-{threshold}.txt'
    lines=[]
    for word in TARGETS:
        pieces=bpe.encode(word,out_type=str)
        if any(p=='<unk>' for p in pieces):
            raise ValueError(f'Unknown BPE: {word}')
        lines.append(f"{' '.join(pieces)} :1.0 #{threshold} @{word}")
    keyword_file.write_text('\n'.join(lines)+'\n',encoding='utf-8')
    return sherpa_onnx.KeywordSpotter(tokens=str(model/'tokens.txt'),
        encoder=str(model/'encoder.int8.onnx'), decoder=str(model/'decoder.int8.onnx'),
        joiner=str(model/'joiner.int8.onnx'), keywords_file=str(keyword_file),
        num_threads=1, keywords_score=1.0, keywords_threshold=threshold,
        num_trailing_blanks=1, provider='cpu')

def replay(model, x):
    stream=model.create_stream()
    pcm=np.pad(np.asarray(x,np.float32),(0,9600))
    hits=[]
    start=time.perf_counter()
    for i in range(0,len(pcm),640):
        stream.accept_waveform(RATE,pcm[i:i+640])
        while model.is_ready(stream):
            model.decode_stream(stream)
            word=model.get_result(stream)
            if word:
                hits.append((word,min(i+640,len(pcm))/RATE))
                model.reset_stream(stream)
    stream.input_finished()
    while model.is_ready(stream):
        model.decode_stream(stream)
        word=model.get_result(stream)
        if word:
            hits.append((word,len(pcm)/RATE))
            model.reset_stream(stream)
    return hits, (time.perf_counter()-start)*1000

def screen_sentences(out, model):
    manifest=json.loads((out/'private-manifest.json').read_text())
    # Native utterances, not isolated commands; model training may include this corpus.
    examples={s:[] for s in ('validation','test')}
    for row in manifest:
        split=partition(row['speaker'])
        if split not in examples:
            continue
        x,sr=sf.read(out/'speech'/f'{row["file"]}.wav',dtype='float32')
        assert sr==RATE
        examples[split].append((x,set(row['reference'])&set(TARGETS)))
    report=dict(kind='whole read-speech utterances, not isolated command clips',
                weights_bytes=sum((model/f).stat().st_size for f in ('encoder.int8.onnx','decoder.int8.onnx','joiner.int8.onnx')),
                thresholds={})
    # Threshold selected on validation only; evaluate test once.
    options=[]
    for t in THRESHOLDS:
        s=spotter(model,out,t)
        val=sentence_metrics(s,examples['validation'])
        report['thresholds'][str(t)]={'validation':val}
        if val['unexpected_keywords']==0:
            options.append((val['correct_keywords'],-t))
        del s
    # If all thresholds allow errors, choose fewest on validation, then highest recall.
    if options:
        t=-max(options)[1]
    else:
        t=min(THRESHOLDS,key=lambda t:(report['thresholds'][str(t)]['validation']['unexpected_keywords'],-report['thresholds'][str(t)]['validation']['correct_keywords'],-t))
    s=spotter(model,out,t)
    report['selected_threshold']=t
    report['held_out_test']=sentence_metrics(s,examples['test'])
    report['promotion']='blocked: read speech and possible pretrained corpus overlap; requires real isolated commands'
    write_json(out/'pretrained-sentence.json',report)
    print('PRETRAINED_SENTENCE',json.dumps(report,ensure_ascii=False),flush=True)

def sentence_metrics(s, examples):
    total=correct=unexpected=negative=negative_fp=0
    lat=[]; rtf=[]
    per=Counter()
    for x,gold in examples:
        hits, elapsed=replay(s,x)
        predicted={word for word,_ in hits}
        total+=len(gold)
        correct+=len(gold&predicted)
        unexpected+=len(predicted-gold)
        negative+=not gold
        negative_fp+=not gold and bool(predicted)
        lat.append(elapsed)
        rtf.append(elapsed/1000/(len(x)/RATE+.6))
        for w in gold: per[w,'total']+=1
        for w in gold&predicted: per[w,'correct']+=1
    return dict(utterances=len(examples),expected_keywords=total,correct_keywords=correct,
                unexpected_keywords=unexpected,negative_utterances=negative,negative_false_accept=negative_fp,
                processing_p95_ms=float(np.percentile(lat,95)) if lat else None,
                realtime_factor_p95=float(np.percentile(rtf,95)) if rtf else None,
                per_word={w:dict(total=per[w,'total'],correct=per[w,'correct']) for w in TARGETS})

def screen_clips(clips, meta, out, model, vosk):
    examples={s:[] for s in ('validation','test')}
    for x,m in zip(clips,meta):
        if m['split'] in examples:
            examples[m['split']].append((np.pad(x[:m['duration_samples']],(1920,0)),m['label']))
    report={'kind':'forced-aligned sentence word excerpts, not real isolated commands','thresholds':{}}
    options=[]
    for t in THRESHOLDS:
        s=spotter(model,out,t)
        result=clip_metrics(s,examples['validation'])
        report['thresholds'][str(t)]=result
        options.append((result['wrong_target']+result['false_accept'],-result['correct'],-t))
    _,_,neg_t=min(options)
    t=-neg_t
    report['selected_threshold']=t
    report['test']=clip_metrics(spotter(model,out,t),examples['test'])
    from vosk import Model, SetLogLevel
    SetLogLevel(-1)
    baseline=Model(str(vosk))
    preds=[]
    gold=[]
    timing=[]
    grammar=[*TARGETS,*sorted(CONFUSABLE),'[unk]']
    for x,label in examples['test']:
        begin=time.perf_counter()
        raw,_=recognizer_result(baseline,np.pad(x,(0,4800)),grammar)
        timing.append((time.perf_counter()-begin)*1000)
        preds.append(raw if raw in TARGETS else UNKNOWN); gold.append(label)
    report['vosk_proxy']=metrics(gold,preds)
    report['vosk_proxy']['cpu_p95_ms']=float(np.percentile(timing,95)) if timing else None
    report['promotion']='blocked: limited target coverage, no real isolated-command accuracy'
    write_json(out/'pretrained-clips.json',report)
    print('PRETRAINED_CLIPS',json.dumps(report,ensure_ascii=False),flush=True)

def clip_metrics(s, examples):
    gold=[]; pred=[]; cpu=[]; delays=[]; ambiguity=0
    for x,label in examples:
        hits,elapsed=replay(s,x)
        unique={w for w,_ in hits}
        p=next(iter(unique)) if len(unique)==1 else UNKNOWN
        gold.append(label); pred.append(p); cpu.append(elapsed)
        ambiguity+=len(unique)>1
        if p==label and p!=UNKNOWN:
            delays.append((next(at for w,at in hits if w==p)-len(x)/RATE)*1000)
    r=metrics(gold,pred)
    r.update(ambiguous=ambiguity,cpu_p95_ms=float(np.percentile(cpu,95)) if cpu else None,
        virtual_post_word_detection_p95_ms=float(np.percentile(delays,95)) if delays else None)
    return r

def isolated(model,out):
    # Public dictionary recordings by HappyMidnight (CC BY-SA 4.0), inference only.
    import urllib.request
    files={'물':'https://upload.wikimedia.org/wikipedia/commons/f/f5/Ko-%EB%AC%BC.ogg',
           '눈':'https://upload.wikimedia.org/wikipedia/commons/b/bb/Ko-%EB%88%88.ogg'}
    t=json.loads((out/'pretrained-sentence.json').read_text())['selected_threshold']
    s=spotter(model,out,t)
    rows=[]
    for word,url in files.items():
        try:
            req=urllib.request.Request(url,headers={'User-Agent':'SayItResearch/1.0 (offline speech model evaluation)'})
            import io
            with urllib.request.urlopen(req,timeout=20) as response:
                x,sr=sf.read(io.BytesIO(response.read()),dtype='float32')
            if x.ndim>1: x=x.mean(axis=1)
            if sr!=RATE: x=resample(x,round(len(x)*RATE/sr)).astype(np.float32)
            hits,ms=replay(s,x)
            rows.append(dict(word=word,url=url,hits=hits,cpu_ms=ms))
        except Exception as e:
            rows.append(dict(word=word,url=url,error=str(e)))
    write_json(out/'pretrained-isolated-smoke.json',dict(threshold=t,source='HappyMidnight CC BY-SA 4.0; two clips, one speaker',rows=rows))
    print('ISOLATED_SMOKE',json.dumps(rows,ensure_ascii=False),flush=True)

if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('--out',type=Path,required=True)
    p.add_argument('--model',type=Path,required=True)
    a=p.parse_args()
    screen_sentences(a.out,a.model)
    isolated(a.model,a.out)
