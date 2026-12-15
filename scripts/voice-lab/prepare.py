"""Generate an explicitly synthetic, repeatable benchmark; never send microphone audio."""
import argparse
import hashlib
import json
import pathlib
import urllib.request
import wave
import subprocess
import tempfile

import numpy as np
from scipy.signal import resample_poly

WORDS = ["돌","문","물","눈","흙","철","금","잎","검","활","책","실","풀","불","꿀","빛"]
PHRASES = [("돌 블록","돌 블록"), ("문이 있네","문"), ("물 좀 봐","물"),
           ("눈이 많네","눈"), ("나뭇잎","나뭇잎"), ("철 광석","철 광석"),
           ("다이아몬드","다이아몬드"), ("가문비나무 원목","가문비나무 원목"),
           ("돌아가자",""), ("문제야",""), ("물론이지",""), ("눈치 봐",""),
           ("안녕하세요",""), ("그렇구나",""), ("뭐야",""), ("좋아",""),
           ("흑요석","흑요석"), ("물고기","물고기")]
# The translations asset is a close approximation to the live registry (no custom mods).
def get(url):
    with urllib.request.urlopen(url, timeout=90) as r:
        return r.read()
def translations(root, version):
    manifest = json.loads(get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))
    v = next(x for x in manifest["versions"] if x["id"] == version)
    meta = json.loads(get(v["url"]))
    idx = json.loads(get(meta["assetIndex"]["url"]))
    h = idx["objects"]["minecraft/lang/ko_kr.json"]["hash"]
    raw = get(f"https://resources.download.minecraft.net/{h[:2]}/{h}")
    assert hashlib.sha1(raw).hexdigest() == h
    (root/"ko_kr.json").write_bytes(raw)

def main():
    p=argparse.ArgumentParser()
    p.add_argument("root", type=pathlib.Path)
    p.add_argument("--mc", required=True)
    p.add_argument("--engine", choices=["mms","espeak","mimic"], default="espeak")
    p.add_argument("--tts-dir",type=pathlib.Path)
    p.add_argument("--append",action="store_true")
    o=p.parse_args(); root=o.root
    root.mkdir(parents=True,exist_ok=True)
    if not (root/"ko_kr.json").exists():translations(root,o.mc)
    if o.engine=="mms":
        import torch
        from transformers import AutoTokenizer,VitsModel
        model_id="facebook/mms-tts-kor"
        torch.set_num_threads(2); torch.manual_seed(412)
        tokenizer=AutoTokenizer.from_pretrained(model_id)
        model=VitsModel.from_pretrained(model_id).eval()
        print("Synthetic MMS TTS revision:",model.config._commit_hash,flush=True)
        def synth(text):
            with torch.no_grad():
                a=model(**tokenizer(text,return_tensors="pt")).waveform[0].numpy()
            return a,model.config.sampling_rate
    elif o.engine=="mimic":
        import sherpa_onnx
        d=o.tts_dir
        if d is None:raise ValueError("--tts-dir required")
        v=sherpa_onnx.OfflineTtsVitsModelConfig(
            model=str(d/"ko_KO-kss_low.onnx"),tokens=str(d/"tokens.txt"),data_dir=str(d/"espeak-ng-data"))
        config=sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(vits=v,num_threads=2,debug=False))
        if not config.validate():raise RuntimeError("Invalid Korean Mimic3 TTS model")
        tts=sherpa_onnx.OfflineTts(config)
        def synth(text):
            audio=tts.generate(text,sid=0,speed=1.0)
            a=np.asarray(audio.samples,dtype=np.float32)
            if not len(a) or float(np.max(np.abs(a)))<.002:
                audio=tts.generate(text+".",sid=0,speed=.85)
                a=np.asarray(audio.samples,dtype=np.float32)
            return a,audio.sample_rate
    else:
        print(subprocess.check_output(["espeak-ng","--version"],text=True),flush=True)
        def synth(text):
            with tempfile.TemporaryDirectory() as folder:
                path=pathlib.Path(folder)/"speech.wav"
                subprocess.run(["espeak-ng","-v","ko","-s","145","-w",str(path),text],check=True)
                with wave.open(str(path),"rb") as f:
                    return np.frombuffer(f.readframes(f.getnframes()),dtype="<i2").astype(np.float32)/32768, f.getframerate()
    rng=np.random.default_rng(412)
    rows=json.loads((root/"samples.json").read_text()) if o.append else []
    initial=len(rows); skipped=[]
    def write(spoken,expected,audio,variant,category):
        audio=np.asarray(audio,dtype=np.float32)
        first=2400
        padded=np.concatenate((np.zeros(first,dtype=np.float32),audio,np.zeros(16000,dtype=np.float32)))
        pcm=np.clip(padded*32767,-32768,32767).astype("<i2")
        name=f"{len(rows):03d}-{variant}.wav"
        with wave.open(str(root/name),"wb") as f:
            f.setparams((1,2,16000,0,"NONE","not compressed")); f.writeframes(pcm.tobytes())
        rows.append(dict(file=name,spoken=spoken,expected=expected,category=category,variant=variant,source=o.engine,
                         end_ms=(first+len(audio))/16))
    for spoken,expected in [(w,w) for w in WORDS]+PHRASES:
        a,rate=synth(spoken)
        if rate!=16000:a=resample_poly(a,16000,rate)
        # Trim synthetic silence (not real-world VAD). Preserve 30 ms at each end.
        valid=np.flatnonzero(np.abs(a)>max(.002,float(np.max(np.abs(a)))*.015)) if len(a) else []
        if not len(valid):
            skipped.append(dict(source=o.engine,spoken=spoken,reason="TTS emitted no usable audio"))
            print("Skipped unusable TTS waveform:",o.engine,spoken,flush=True)
            continue
        a=a[max(0,valid[0]-480):min(len(a),valid[-1]+481)]
        a=a/max(.01,float(np.max(np.abs(a))))*.45
        category="short" if spoken in WORDS else "phrase" if expected else "negative"
        write(spoken,expected,a,"clean",category)
        b=resample_poly(a,5,6).astype(np.float32)*.40
        b+=rng.normal(0,.0015,len(b))
        write(spoken,expected,b,"fast-quiet",category)
    write("","",np.zeros(4800),"silence","negative")
    click=np.zeros(4800);click[1200:1240]=.4
    write("","",click,"click","negative")
    if len(rows)-initial<=2:raise RuntimeError("No usable speech generated")
    (root/f"skipped-{o.engine}.json").write_text(json.dumps(skipped,ensure_ascii=False),encoding="utf-8")
    (root/"samples.json").write_text(json.dumps(rows,ensure_ascii=False,indent=2),encoding="utf-8")
    print("Prepared",len(rows),"total clips; synthetic engine:",o.engine,"two conditions; skipped",len(skipped))
if __name__=="__main__": main()
