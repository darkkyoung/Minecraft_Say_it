from pathlib import Path
import sys, shutil, json
root=Path(sys.argv[1])
here=Path(__file__).resolve().parent
dest=root/'src/gametest/java/com/darkkyoung/sayit'
for n in ('PerfGameTest.java','PerfCapture.java'):shutil.copy(here/n,dest/n)
res=root/'src/gametest/resources'
(res/'fabric.mod.json').write_text(json.dumps({'schemaVersion':1,'id':'sayit-gametest','version':'1.0.0','entrypoints':{'fabric-client-gametest':['com.darkkyoung.sayit.PerfGameTest']},'depends':{'sayit':'*'}}))
services=res/'META-INF/services';services.mkdir(parents=True,exist_ok=True)
(services/'javax.sound.sampled.spi.MixerProvider').write_text('com.darkkyoung.sayit.PerfCapture$Provider\n')
with (root/'build.gradle').open('a') as f:
    f.write("""
tasks.named('runClientGameTest') {
    dependsOn(tasks.named('prepareVoiceRuntime'))
    classpath(files(layout.buildDirectory.dir('voice-runtime').map { d -> ['sherpa-onnx-v1.13.2.jar','sherpa-onnx-native-lib-linux-x64-v1.13.2.jar'].collect { d.file(it) } }))
}
""")
p=root/'src/voiceLab/java/com/darkkyoung/sayit/LivePcmReplay.java'
s=p.read_text().replace('private static long frameAt;', 'private static long frameAt,streamAt;')
s=s.replace('System.arraycopy(pcm,offset,','if(offset==0)streamAt=System.nanoTime();long due=streamAt+(offset+n)*1_000_000_000L/32000L;for(long left;(left=due-System.nanoTime())>0;)java.util.concurrent.locks.LockSupport.parkNanos(left);System.arraycopy(pcm,offset,')
s=s.replace('"frame_cpu_ms",(System.nanoTime()-frameAt)/1e6','"wall_ms",(System.nanoTime()-streamAt)/1e6,"frame_cpu_ms",(System.nanoTime()-frameAt)/1e6')
s=s.replace('System.out.println("PREFLIGHT model_ms="','var assist=Microphone.class.getDeclaredField("assisted");assist.setAccessible(true);System.out.println("PREFLIGHT hybrid="+assist.getBoolean(microphone)+" model_ms="')
p.write_text(s)
