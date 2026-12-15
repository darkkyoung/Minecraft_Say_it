"""Independent CPU candidate. Fixed 240ms trailing context, no claim of live endpointer equivalence."""
import argparse,json,pathlib,time,wave
import numpy as np
import sherpa_onnx

p=argparse.ArgumentParser()
p.add_argument("root",type=pathlib.Path); p.add_argument("model",type=pathlib.Path)
a=p.parse_args()
def path(name): return str(a.model/name)
model=sherpa_onnx.OnlineRecognizer.from_transducer(
    tokens=path("tokens.txt"),encoder=path("encoder-epoch-99-avg-1.int8.onnx"),
    decoder=path("decoder-epoch-99-avg-1.onnx"),joiner=path("joiner-epoch-99-avg-1.int8.onnx"),
    num_threads=2,sample_rate=16000,feature_dim=80,
    decoding_method="greedy_search", enable_endpoint_detection=False)
rows=json.loads((a.root/"samples.json").read_text())
result=[]
for row in rows:
    with wave.open(str(a.root/row["file"]),"rb") as f:
        pcm=np.frombuffer(f.readframes(f.getnframes()),dtype="<i2").astype(np.float32)/32768
    # Use known synthetic speech end only for this screening experiment; no oracle in production.
    pcm=pcm[:int((row["end_ms"]+240)*16)]
    stream=model.create_stream()
    start=time.perf_counter()
    for i in range(0,len(pcm),640):
        stream.accept_waveform(16000,pcm[i:i+640])
        while model.is_ready(stream): model.decode_stream(stream)
    stream.input_finished()
    while model.is_ready(stream): model.decode_stream(stream)
    result.append(dict(file=row["file"],raw=model.get_result(stream),cpu_ms=(time.perf_counter()-start)*1000,
                       endpoint_ms=240))
(a.root/"zipformer.json").write_text(json.dumps(result,ensure_ascii=False),encoding="utf-8")
print("Zipformer results:",len(result))
