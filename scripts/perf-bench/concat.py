from pathlib import Path
import json,sys,wave
root=Path(sys.argv[1])
rows=json.loads((root/'samples.json').read_text())
engine='mimic' if any(r['source']=='mimic' and r['expected'] for r in rows) else 'espeak'
selected=[r for r in rows if r['source']==engine and r['variant']=='clean' and r['expected']][:24]
offset=0
with wave.open(str(root/'replay.wav'),'wb') as out:
    out.setparams((1,2,16000,0,'NONE','not compressed'))
    for r in selected:
        with wave.open(str(root/r['file']),'rb') as f: pcm=f.readframes(f.getnframes())
        r.update(start_ms=offset,speech_end_ms=offset+r['end_ms'],clip_end_ms=offset+len(pcm)/32)
        offset=r['clip_end_ms'];out.writeframes(pcm)
(root/'replay.json').write_text(json.dumps(selected,ensure_ascii=False))
print('REPLAY',engine,len(selected),offset)
