"""Offline real-speech feasibility experiment, never a game deletion path."""
import argparse
from collections import Counter, defaultdict
from difflib import SequenceMatcher
import hashlib
import io
import json
from pathlib import Path
import re
import time
import warnings

import numpy as np
from scipy.signal import resample
from sklearn.neural_network import MLPClassifier

TARGETS = ('돌', '문', '물', '눈', '흙', '철', '금', '잎')
UNKNOWN = 'unknown'
RATE = 16000
SEED = 42
SPLITS = ('train', 'validation', 'test')
WORDS = re.compile(r'[가-힣]+')
CONFUSABLE = set('돈 톨 둘 덜 분 몸 먼 온 운 넌 눌 늘 누 군 은 근 흑 국 후 틀 털 칠 전 급 굼 검 김 힘 입 잇 일 이 빛 말 불 풀'.split())

def partition(speaker):
    # Globally deterministic speaker assignment, independent of label/audio.
    n = int(hashlib.sha256(f'sayit-kws-v1:{speaker}'.encode()).hexdigest()[:8], 16) % 100
    return 'train' if n < 65 else 'validation' if n < 82 else 'test'

def words(text):
    return WORDS.findall(text)

def align_spans(reference, decoded):
    """Only use transcript words with corroborating ASR character spans.
    Not a manual or forced alignment; selection favors easy-to-align speech.
    """
    expected = ''.join(reference)
    tokens = [words(w['word']) for w in decoded]
    actual = [''.join(t) for t in tokens]
    observed = ''.join(actual)
    positions = np.cumsum([0] + [len(t) for t in actual])
    spans = {}
    for i, token in enumerate(actual):
        if token:
            spans[int(positions[i])] = i
    ends = {int(positions[i+1]): i for i, token in enumerate(actual) if token}
    blocks = SequenceMatcher(None, expected, observed, autojunk=False).get_matching_blocks()
    offset = 0
    for idx, word in enumerate(reference):
        end = offset + len(word)
        for a, b, size in blocks:
            if a <= offset and end <= a + size and size >= len(word) + 2:
                j = spans.get(b + offset - a)
                k = ends.get(b + end - a)
                if j is not None and k is not None and j <= k:
                    window = decoded[j:k+1]
                    if all(float(x.get('conf', 0)) >= .65 for x in window):
                        yield idx, float(window[0]['start']), float(window[-1]['end'])
                break
        offset = end

def pcm_bytes(x):
    return np.asarray(np.clip(x * 32768, -32768, 32767), dtype='<i2').tobytes()

def recognizer_result(model, x, grammar=None, words_enabled=False):
    from vosk import KaldiRecognizer
    rec = KaldiRecognizer(model, RATE) if grammar is None else KaldiRecognizer(model, RATE, json.dumps(grammar, ensure_ascii=False))
    rec.SetWords(words_enabled)
    output = []
    pcm = pcm_bytes(x)
    for i in range(0, len(pcm), 12800):
        if rec.AcceptWaveform(pcm[i:i+12800]):
            output.append(json.loads(rec.Result()))
    output.append(json.loads(rec.FinalResult()))
    return ' '.join(x.get('text', '') for x in output).strip(), [w for x in output for w in x.get('result', [])]

def candidates(files):
    import pyarrow.parquet as pq
    result = defaultdict(list)
    counts = Counter()
    speakers = defaultdict(set)
    for path in files:
        pf = pq.ParquetFile(path)
        for group in range(pf.num_row_groups):
            rows = pf.read_row_group(group, columns=['speaker_id', 'text', 'id']).to_pylist()
            for rownum, row in enumerate(rows):
                if row['speaker_id'] is None:
                    raise ValueError('missing speaker identity')
                speaker = str(row['speaker_id'])
                split = partition(speaker)
                speakers[split].add(speaker)
                ref = words(row['text'])
                found = set(ref) & set(TARGETS)
                for label in found:
                    counts[split, label] += sum(w == label for w in ref)
                    result[split, label].append((str(path), group, rownum, speaker))
                if not found:
                    # Include confusable real one-syllable words and compounds;
                    # for other negatives prefer short unrelated words.
                    negatives = [w for w in ref if w in CONFUSABLE or (len(w) <= 3 and any(t in w for t in TARGETS))]
                    key = 'hard' if negatives else 'other'
                    if negatives or any(1 <= len(w) <= 3 for w in ref):
                        result[split, key].append((str(path), group, rownum, speaker))
    assert not any(speakers[x] & speakers[y] for i,x in enumerate(SPLITS) for y in SPLITS[i+1:])
    return result, counts, speakers

def select(candidates_by_group):
    rng = np.random.default_rng(SEED)
    selected = defaultdict(dict)
    for (split, label), values in sorted(candidates_by_group.items()):
        # Bound wall-clock, while limiting repeated recordings per speaker.
        limit = (180 if split == 'train' else 90) if label in TARGETS else (260 if split == 'train' else 130)
        seen = Counter()
        count = 0
        for pos in rng.permutation(len(values)):
            path, group, row, speaker = values[pos]
            if seen[speaker] >= 10:
                continue
            selected[path, group].setdefault(row, set()).add(label)
            seen[speaker] += 1
            count += 1
            if count >= limit:
                break
    return selected

def mine(files, vosk_dir, out):
    import pyarrow.parquet as pq
    import soundfile as sf
    from vosk import Model, SetLogLevel
    SetLogLevel(-1)
    cand, coverage, speakers = candidates(files)
    print('Transcript coverage:', {f'{s}/{w}': coverage[s,w] for s in SPLITS for w in TARGETS}, flush=True)
    selected = select(cand)
    print('Selected utterances:', sum(len(x) for x in selected.values()), flush=True)
    model = Model(str(vosk_dir))
    rng = np.random.default_rng(SEED)
    clips, meta = [], []
    attempts = Counter()
    for path in files:
        pf = pq.ParquetFile(path)
        for group in range(pf.num_row_groups):
            requested = selected.get((str(path), group))
            if not requested:
                continue
            rows = pf.read_row_group(group, columns=['speaker_id','text','audio','id'])
            for rownum, wanted in requested.items():
                row = {name: rows[name][rownum].as_py() for name in rows.column_names}
                x, sr = sf.read(io.BytesIO(row['audio']['bytes']), dtype='float32')
                if x.ndim > 1:
                    x = x.mean(axis=1)
                if sr != RATE:
                    x = resample(x, round(len(x)*RATE/sr)).astype(np.float32)
                if len(x) > RATE * 25 or not np.isfinite(x).all():
                    continue
                ref = words(row['text'])
                speaker = str(row['speaker_id'])
                split = partition(speaker)
                for label in wanted:
                    attempts[split,label] += 1
                _, decoded = recognizer_result(model, x, words_enabled=True)
                matches = list(align_spans(ref, decoded))
                used = set()
                rng.shuffle(matches)
                for idx, start, end in matches:
                    word = ref[idx]
                    if word in TARGETS:
                        if word not in wanted:
                            continue
                        label = word
                        group_label = word
                    elif 'hard' in wanted and (word in CONFUSABLE or (len(word) <= 3 and any(t in word for t in TARGETS))):
                        label, group_label = UNKNOWN, 'hard'
                    elif 'other' in wanted and 1 <= len(word) <= 3 and not any(t in word for t in TARGETS):
                        label, group_label = UNKNOWN, 'other'
                    else:
                        continue
                    if group_label in used or not .09 <= end-start <= .76:
                        continue
                    # Avoid extra neighbouring speech; no oracle silence inserted inside the word.
                    clip = x[max(0,int(start*RATE)):min(len(x),int(end*RATE))]
                    if len(clip) < 1440 or np.max(np.abs(clip)) < .008:
                        continue
                    padded = np.pad(clip, (0, max(0, 12800-len(clip))))[:12800]
                    clips.append(padded.astype(np.float32))
                    meta.append(dict(split=split, speaker=speaker, label=label, kind=group_label, duration_samples=len(clip)))
                    used.add(group_label)
            print(f'Mined {Path(path).name} group {group}: clips={len(clips)}', flush=True)
    report = dict(transcript_occurrences={s:{w:coverage[s,w] for w in TARGETS} for s in SPLITS},
                  speakers={s:len(speakers[s]) for s in SPLITS},
                  attempted={s:{w:attempts[s,w] for w in (*TARGETS,'hard','other')} for s in SPLITS},
                  aligned={s:{w:sum(m['split']==s and m['kind']==w for m in meta) for w in (*TARGETS,'hard','other')} for s in SPLITS})
    write_json(out/'coverage.json', report)
    if not clips:
        raise RuntimeError('no corpus clips passed alignment; see coverage.json')
    # Local CI scratch only: never upload recordings or individual speaker IDs.
    np.savez_compressed(out/'private-clips.npz', clips=np.stack(clips), meta=np.array(json.dumps(meta,ensure_ascii=False)))
    return clips, meta

def mel_bank():
    hz = np.linspace(0, RATE/2, 257)
    mel = lambda f: 2595*np.log10(1+np.asarray(f)/700)
    cut = 700*(10**(np.linspace(mel(80),mel(7600),26)/2595)-1)
    return np.stack([np.maximum(0,np.minimum((hz-a)/(b-a),(c-hz)/(c-b))) for a,b,c in zip(cut,cut[1:],cut[2:])]).astype(np.float32)

BANK = mel_bank()
WINDOW = np.hanning(400).astype(np.float32)

def features(x):
    x = np.asarray(x, np.float32)
    # Retain duration information; resample only time grid, not waveform pitch.
    dur = len(x)/RATE
    x = x / max(.02, float(np.max(np.abs(x))))
    x = np.pad(x, (200,200))
    frames = np.lib.stride_tricks.sliding_window_view(x, 400)[::160] * WINDOW
    spec = np.abs(np.fft.rfft(frames, n=512))**2
    f = np.log(np.maximum(spec @ BANK.T, 1e-5))
    f -= f.max()
    grid = np.linspace(0,len(f)-1,24)
    f = np.stack([np.interp(grid,np.arange(len(f)),col) for col in f.T],axis=1)
    return np.concatenate((np.clip(f,-14,0).ravel(),[dur])).astype(np.float32)

def augment(x, rng):
    factor = rng.uniform(.88,1.12)
    x = resample(x, max(1, round(len(x)*factor))).astype(np.float32)
    rms = np.sqrt(np.mean(x*x))
    noise = rng.normal(0, rms*10**(-rng.uniform(12,25)/20), len(x))
    return (x + noise).astype(np.float32)

def softmax(logits):
    ex = np.exp(logits-logits.max(axis=-1, keepdims=True))
    return ex/ex.sum(axis=-1,keepdims=True)

def predict(features_, arrays):
    z = np.clip((features_ - arrays['mean']) / arrays['scale'], -8,8)
    hidden = np.maximum(0, z @ arrays['w1'] + arrays['b1'])
    return softmax(hidden @ arrays['w2'] + arrays['b2'])

def decisions(p, labels, threshold, margin=.25):
    ranks = np.argsort(p,axis=1)
    top = ranks[:,-1]
    return np.array([labels[k] if p[i,k] >= threshold and p[i,k]-p[i,ranks[i,-2]] >= margin else UNKNOWN for i,k in enumerate(top)])

def metrics(gold, pred):
    counts = Counter((a,b) for a,b in zip(gold,pred))
    positive = sum(x != UNKNOWN for x in gold)
    negative = len(gold)-positive
    return dict(n=len(gold), positive=positive, negative=negative,
        correct=sum(a==b and a!=UNKNOWN for a,b in zip(gold,pred)),
        wrong_target=sum(a!=UNKNOWN and b!=UNKNOWN and a!=b for a,b in zip(gold,pred)),
        missed=sum(a!=UNKNOWN and b==UNKNOWN for a,b in zip(gold,pred)),
        false_accept=sum(a==UNKNOWN and b!=UNKNOWN for a,b in zip(gold,pred)),
        per_word={w:dict(total=sum(a==w for a in gold),correct=counts[w,w],missed=counts[w,UNKNOWN],wrong=sum(a==w and b not in (w,UNKNOWN) for a,b in zip(gold,pred))) for w in TARGETS},
        confusion={a:{b:n for (aa,b),n in counts.items() if aa==a} for a in (*TARGETS,UNKNOWN)})

def write_json(path, obj):
    path.write_text(json.dumps(obj,ensure_ascii=False,indent=2),encoding='utf-8')

def train(clips, meta, out, vosk_dir):
    rng = np.random.default_rng(SEED)
    # Split before augmentation; all clips from a speaker remain together.
    data = defaultdict(list)
    for clip, m in zip(clips, meta):
        data[m['split']].append((clip[:m['duration_samples']],m))
    counts = {s:Counter(m['label'] for _,m in data[s]) for s in SPLITS}
    # Research coverage floor, not a deployment gate.
    labels = sorted(w for w in TARGETS if counts['train'][w]>=12 and counts['validation'][w]>=3)
    # Unsupported words are never relabelled as unknown in training/evaluation.
    report = dict(counts={s:dict(counts[s]) for s in SPLITS}, trained_words=labels,
                  unsupported_words=[w for w in TARGETS if w not in labels])
    if not labels or min(counts[s][UNKNOWN] for s in SPLITS)<10:
        report['status']='insufficient_aligned_data'
        report['promotion']='blocked'
        write_json(out/'report.json',report)
        print(json.dumps(report,ensure_ascii=False),flush=True)
        return
    labels = np.array(sorted([*labels,UNKNOWN]))
    if len(labels)==2:
        # sklearn MLP outputs one sigmoid for binary classes; no special case exported.
        report['status']='insufficient_multiclass_coverage'
        report['promotion']='blocked'
        write_json(out/'report.json',report)
        return
    grouped = defaultdict(list)
    for x,m in data['train']:
        if m['label'] in labels:
            grouped[m['label']].append(x)
    X,y = [],[]
    # Equal class draws, augmented only on training speakers.
    for word, items in grouped.items():
        for x in items:
            X.append(features(x)); y.append(word)
        for idx in rng.integers(0,len(items),size=max(180,3*len(items))-len(items)):
            X.append(features(augment(items[idx],rng))); y.append(word)
    X=np.stack(X)
    mean=X.mean(axis=0); scale=np.maximum(X.std(axis=0),.1)
    with warnings.catch_warnings():
        warnings.simplefilter('ignore')
        clf=MLPClassifier(hidden_layer_sizes=(32,),activation='relu',max_iter=180,random_state=SEED,
                          batch_size=64,alpha=.02,learning_rate_init=.002)
        clf.fit(np.clip((X-mean)/scale,-8,8),y)
    labels=clf.classes_
    arrays=dict(mean=mean,scale=scale,w1=clf.coefs_[0],b1=clf.intercepts_[0],w2=clf.coefs_[1],b2=clf.intercepts_[1])
    arrays={k:np.asarray(v,dtype=np.float32) for k,v in arrays.items()}
    subsets={}
    for s in ('validation','test'):
        # Include unsupported target words in evaluation as explicitly missed/wrong, not negatives.
        xs,gs,ms=zip(*[(x,m['label'],m) for x,m in data[s]])
        f=np.stack([features(x) for x in xs])
        subsets[s]=(xs,np.array(gs),ms,predict(f,arrays))
    _,vg,_,vp=subsets['validation']
    options=[]
    for threshold in (.70,.75,.80,.85,.90,.93,.95,.97,.98,.99,.995,1.0):
        result=metrics(vg,decisions(vp,labels,threshold))
        if result['wrong_target']==0 and result['false_accept']==0:
            options.append((result['correct'],-threshold))
    threshold=-max(options)[1] if options else 1.0
    report.update(status='evaluated_research_candidate',threshold=threshold, margin=.25)
    report['validation']=metrics(vg,decisions(vp,labels,threshold))
    xs,tg,ms,tp=subsets['test']
    report['test']=metrics(tg,decisions(tp,labels,threshold))
    # Real held-out speech + synthetic noise robustness challenge, reported separately.
    noise_rng=np.random.default_rng(111)
    noisy=[x+noise_rng.normal(0,np.sqrt(np.mean(x*x))*10**(-15/20),len(x)) for x in xs]
    report['test_15db_white_noise']=metrics(tg,decisions(predict(np.stack([features(x) for x in noisy]),arrays),labels,threshold))
    # Baseline is a small grammar proxy, NOT production's full Java vocabulary.
    from vosk import Model, SetLogLevel
    SetLogLevel(-1)
    baseline=Model(str(vosk_dir))
    raw_preds=[]
    baseline_ms=[]
    grammar=[*TARGETS,*sorted(CONFUSABLE),'[unk]']
    for x in xs:
        start=time.perf_counter()
        raw,_=recognizer_result(baseline,np.pad(x,(1920,4800)),grammar=grammar)
        raw_preds.append(raw if raw in TARGETS else UNKNOWN)
        baseline_ms.append((time.perf_counter()-start)*1000)
    report['vosk_small_grammar_proxy_test']=metrics(tg,raw_preds)
    # Single-thread feature + MLP runtime, excludes mic capture and endpoint.
    runtime=[]
    for x in xs[:100]:
        features(x)
    for x in (list(xs)*max(1,500//len(xs)))[:500]:
        start=time.perf_counter()
        decisions(predict(features(x)[None,:],arrays),labels,threshold)
        runtime.append((time.perf_counter()-start)*1000)
    model_file=out/'research-model.npz'
    np.savez_compressed(model_file, labels=labels, threshold=np.float32(threshold),**arrays)
    report['runtime']={'float32_parameter_bytes':sum(a.nbytes for a in arrays.values()),
                       'compressed_model_bytes':model_file.stat().st_size,
                       'feature_and_inference_p50_ms':float(np.percentile(runtime,50)),
                       'feature_and_inference_p95_ms':float(np.percentile(runtime,95)),
                       'vosk_proxy_p95_ms':float(np.percentile(baseline_ms,95)),
                       'cpu_threads':1}
    report['promotion']='blocked: mined sentence clips, not independent isolated commands or live gameplay'
    write_json(out/'report.json',report)
    print(json.dumps(report,ensure_ascii=False),flush=True)

def main():
    p=argparse.ArgumentParser()
    p.add_argument('--parquet-dir',type=Path, required=True)
    p.add_argument('--vosk',type=Path,required=True)
    p.add_argument('--out',type=Path,required=True)
    a=p.parse_args()
    a.out.mkdir(parents=True,exist_ok=True)
    files=sorted(a.parquet_dir.glob('*.parquet'))
    if len(files)!=7:
        raise RuntimeError(f'expected 7 fixed dataset shards, got {len(files)}')
    clips,meta=mine(files,a.vosk,a.out)
    train(clips,meta,a.out,a.vosk)

if __name__=='__main__':
    main()
