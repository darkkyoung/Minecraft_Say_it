"""Prepare and consume MFA word alignments using the same speaker split.
All input speech stays in runner scratch. Only aggregate results are uploaded.
"""
import argparse
from collections import Counter, defaultdict
import io
import json
from pathlib import Path
import sys

import numpy as np
import pyarrow.parquet as pq
import soundfile as sf
from scipy.signal import resample

sys.path.insert(0, str(Path(__file__).resolve().parents[1]/'kws'))
from experiment import TARGETS, UNKNOWN, SPLITS, RATE, SEED, CONFUSABLE, candidates, select, words, partition, train, write_json

def prepare(parquet, out):
    files=sorted(parquet.glob('*.parquet'))
    if len(files)!=7:
        raise ValueError('Expected all seven shards')
    groups, coverage, speakers=candidates(files)
    selected=select(groups)
    corpus=out/'speech'
    corpus.mkdir(parents=True,exist_ok=True)
    manifest=[]
    for path in files:
        pf=pq.ParquetFile(path)
        for group in range(pf.num_row_groups):
            requested=selected.get((str(path),group))
            if not requested:
                continue
            rows=pf.read_row_group(group,columns=['speaker_id','text','audio'])
            for rownum,wanted in requested.items():
                row={k:rows[k][rownum].as_py() for k in rows.column_names}
                speaker=str(row['speaker_id'])
                ref=words(row['text'])
                x,sr=sf.read(io.BytesIO(row['audio']['bytes']),dtype='float32')
                if x.ndim>1:
                    x=x.mean(axis=1)
                if sr!=RATE:
                    x=resample(x,round(len(x)*RATE/sr)).astype(np.float32)
                if len(x)>25*RATE or not np.isfinite(x).all() or not ref:
                    continue
                rel=f'{speaker}/clip-{len(manifest):05d}'
                filename=corpus/rel
                filename.parent.mkdir(exist_ok=True)
                sf.write(str(filename)+'.wav',x,RATE,subtype='PCM_16')
                filename.with_suffix('.lab').write_text(' '.join(ref),encoding='utf-8')
                manifest.append(dict(file=rel,speaker=speaker,reference=ref,wanted=sorted(wanted)))
    write_json(out/'private-manifest.json',manifest)
    stats=dict(transcript_occurrences={s:{w:coverage[s,w] for w in TARGETS} for s in SPLITS},
               corpus_speakers={s:len(speakers[s]) for s in SPLITS},
               selected_utterances=len(manifest))
    write_json(out/'coverage.json',stats)
    print(json.dumps(stats,ensure_ascii=False),flush=True)

def consume(out, vosk, pretrained=None):
    from praatio import textgrid
    manifest=json.loads((out/'private-manifest.json').read_text())
    rng=np.random.default_rng(SEED)
    clips, meta=[],[]
    records=Counter()
    for row in manifest:
        path=out/'aligned'/f'{row["file"]}.TextGrid'
        if not path.is_file():
            records['missing_textgrid']+=1
            continue
        tg=textgrid.openTextgrid(str(path),includeEmptyIntervals=False)
        names=[n for n in tg.tierNames if n.lower().split(' - ')[-1]=='words']
        if len(names)!=1:
            records['missing_word_tier']+=1
            continue
        intervals=list(tg.getTier(names[0]).entries)
        # MFA alignment may use <unk>; reject unknown label and require
        # the exact aligned spelling to exist in the human transcript.
        ref=row['reference']
        wanted=set(row['wanted'])
        x,sr=sf.read(out/'speech'/f'{row["file"]}.wav',dtype='float32')
        assert sr==RATE
        # Reject unmatched aligned words; repeated labels are real occurrences.
        used=set()
        rng.shuffle(intervals)
        for start,end,label in intervals:
            word=label.strip()
            if word not in ref or not .09<=end-start<=.76:
                continue
            if word in TARGETS and word in wanted:
                kind=word
                target=word
            elif word not in TARGETS and 'hard' in wanted and (word in CONFUSABLE or (len(word)<=3 and any(t in word for t in TARGETS))):
                kind,target='hard',UNKNOWN
            elif word not in TARGETS and 'other' in wanted and 1<=len(word)<=3 and not any(t in word for t in TARGETS):
                kind,target='other',UNKNOWN
            else:
                continue
            if kind in used:
                continue
            clip=x[max(0,int(start*RATE)):min(len(x),int(end*RATE))]
            if len(clip)<1440 or np.max(np.abs(clip))<.008:
                continue
            clips.append(np.pad(clip,(0,max(0,12800-len(clip))))[:12800])
            meta.append(dict(split=partition(row['speaker']),speaker=row['speaker'],label=target,kind=kind,duration_samples=len(clip)))
            used.add(kind)
        records['aligned_utterance']+=1
    stats=json.loads((out/'coverage.json').read_text())
    stats['alignment']=dict(records)
    stats['aligned_clips']={s:{w:sum(m['split']==s and m['kind']==w for m in meta) for w in (*TARGETS,'hard','other')} for s in SPLITS}
    stats['aligned_speakers']={s:{w:len({m['speaker'] for m in meta if m['split']==s and m['kind']==w}) for w in (*TARGETS,'hard','other')} for s in SPLITS}
    write_json(out/'coverage.json',stats)
    print(json.dumps(stats,ensure_ascii=False),flush=True)
    if not clips:
        raise RuntimeError('No forced-aligned clips')
    train(clips,meta,out,vosk)
    if pretrained is not None:
        from pretrained import screen_clips
        screen_clips(clips,meta,out,pretrained)

if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('stage',choices=['prepare','consume'])
    p.add_argument('--out',type=Path,required=True)
    p.add_argument('--parquet',type=Path)
    p.add_argument('--vosk',type=Path)
    p.add_argument('--pretrained',type=Path)
    a=p.parse_args()
    a.out.mkdir(parents=True,exist_ok=True)
    if a.stage=='prepare':
        prepare(a.parquet,a.out)
    else:
        consume(a.out,a.vosk,a.pretrained)
