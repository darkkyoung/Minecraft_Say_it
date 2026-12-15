"""Independent CPU candidate; real streaming endpoint and oracle-tail diagnostic."""
import argparse,json,pathlib,time,wave
import numpy as np
import sherpa_onnx

p=argparse.ArgumentParser()
p.add_argument("root",type=pathlib.Path); p.add_argument("model",type=pathlib.Path)
a=p.parse_args()
def path(name): return str(a.model/name)
def recognizer(endpoint):
    return sherpa_onnx.OnlineRecognizer.from_transducer(
        tokens=path("tokens.txt"),encoder=path("encoder-epoch-99-avg-1.int8.onnx"),
        decoder=path("decoder-epoch-99-avg-1.onnx"),joiner=path("joiner-epoch-99-avg-1.int8.onnx"),
        num_threads=2,sample_rate=16000,feature_dim=80,
        decoding_method="greedy_search",enable_endpoint_detection=endpoint,
        rule1_min_trailing_silence=1.2,rule2_min_trailing_silence=.24,
        rule3_min_utterance_length=15)
rows=json.loads((a.root/"samples.json").read_text())
result=[]
for endpoint in (True,False):
    model=recognizer(endpoint)
    for row in rows:
        with wave.open(str(a.root/row["file"]),"rb") as f:
            pcm=np.frombuffer(f.readframes(f.getnframes()),dtype="<i2").astype(np.float32)/32768
        if not endpoint: pcm=pcm[:int((row["end_ms"]+240)*16)]
        stream=model.create_stream()
        cpu=0.; texts=[]; delay=-999.
        for i in range(0,len(pcm),640):
            start=time.perf_counter()
            stream.accept_waveform(16000,pcm[i:i+640])
            while model.is_ready(stream): model.decode_stream(stream)
            if endpoint and model.is_endpoint(stream):
                raw=model.get_result(stream)
                if raw.strip():
                    texts.append(raw)
                    delay=min(i+640,len(pcm))/16-row["end_ms"]+(time.perf_counter()-start)*1000
                model.reset(stream)
            cpu+=(time.perf_counter()-start)*1000
        if not endpoint:
            start=time.perf_counter()
            stream.input_finished()
            while model.is_ready(stream): model.decode_stream(stream)
            raw=model.get_result(stream)
            if raw.strip():texts.append(raw)
            cpu+=(time.perf_counter()-start)*1000
            delay=240+(time.perf_counter()-start)*1000 if texts else -999.
        result.append(dict(engine="zipformer" if endpoint else "zipformer-oracle-end",
                           file=row["file"],raw=" ".join(texts),cpu_ms=cpu,endpoint_ms=delay))
    del model
(a.root/"zipformer.json").write_text(json.dumps(result,ensure_ascii=False),encoding="utf-8")
print("Zipformer results:",len(result))
