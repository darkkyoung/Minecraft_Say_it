package com.darkkyoung.sayit;

import java.nio.file.*;
import java.util.*;
import java.lang.reflect.*;
import javax.sound.sampled.*;
import javax.sound.sampled.spi.MixerProvider;

/** Replay the production Microphone LIVE worker through a private virtual
 * JavaSound capture line. No model shortcut, game world, or deletion packet. */
public final class LivePcmReplay {
    private static final class Info extends Mixer.Info {
        Info(){super("SayIt local PCM replay","SayIt","Private capture fixture","1");}
    }
    private static final Mixer.Info INFO=new Info();
    private static final AudioFormat FORMAT=new AudioFormat(16000,16,1,true,false);
    private static final DataLine.Info LINE_INFO=new DataLine.Info(TargetDataLine.class,FORMAT);
    private static byte[] pcm;
    private static int offset;
    private static long frameAt;
    private static volatile boolean open, exhausted;
    private static Runnable eof;

    /** Registered only in the voiceLab source set, never in the shipped mod. */
    public static final class ReplayMixerProvider extends MixerProvider {
        public ReplayMixerProvider(){}
        @Override public Mixer.Info[] getMixerInfo(){return new Mixer.Info[]{INFO};}
        @Override public Mixer getMixer(Mixer.Info info){
            if(info!=null&&!info.equals(INFO))throw new IllegalArgumentException("Unknown replay mixer");
            var line=(TargetDataLine)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{TargetDataLine.class},
                (proxy,method,args)->switch(method.getName()){
                    case "open" -> {open=true;yield null;}
                    case "close" -> {open=false;yield null;}
                    case "isOpen","isRunning","isActive" -> open;
                    case "getLineInfo" -> LINE_INFO;
                    case "getFormat" -> FORMAT;
                    case "getControls" -> new Control[0];
                    case "getBufferSize","available" -> 5120;
                    case "read" -> {
                        int n=Math.min((int)args[2],pcm.length-offset);
                        if(n<=0){exhausted=true;eof.run();yield 0;}
                        System.arraycopy(pcm,offset,(byte[])args[0],(int)args[1],n);offset+=n;frameAt=System.nanoTime();yield n;
                    }
                    default -> defaultValue(proxy,method,args);
                });
            return (Mixer)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Mixer.class},
                (proxy,method,args)->switch(method.getName()){
                    case "getMixerInfo" -> INFO;
                    case "getLine" -> line;
                    case "isLineSupported" -> ((Line.Info)args[0]).getLineClass().isAssignableFrom(TargetDataLine.class);
                    case "getTargetLineInfo" -> new Line.Info[]{LINE_INFO};
                    case "getSourceLineInfo","getLineInfo" -> method.getReturnType().isArray()?new Line.Info[0]:new Line.Info(Mixer.class);
                    case "getTargetLines","getSourceLines" -> new Line[0];
                    case "getControls" -> new Control[0];
                    case "getMaxLines" -> 1;
                    default -> defaultValue(proxy,method,args);
                });
        }
    }
    private static Object defaultValue(Object proxy,Method method,Object[] args){
        if(method.getName().equals("equals"))return proxy==args[0];
        if(method.getName().equals("hashCode"))return System.identityHashCode(proxy);
        if(method.getName().equals("toString"))return INFO.getName();
        Class<?> type=method.getReturnType();
        if(type==boolean.class)return false;
        if(type==int.class)return 0;
        if(type==long.class)return 0L;
        if(type==float.class)return 0f;
        if(type==double.class)return 0d;
        return null;
    }

    public static void main(String[] args)throws Exception{
        if(args.length!=3)throw new IllegalArgumentException("Usage: <voice-lab-dir> <16kHz-mono-PCM.wav> <hybrid|vosk>");
        Path root=Path.of(args[0]).toAbsolutePath(),wav=Path.of(args[1]).toAbsolutePath();
        if(!Set.of("hybrid","vosk").contains(args[2]))throw new IllegalArgumentException("hybrid or vosk required");
        var names=VoiceBenchmark.dictionary(root);
        try(var sound=AudioSystem.getAudioInputStream(wav.toFile())){
            var fmt=sound.getFormat();
            if(!FORMAT.matches(fmt)||fmt.isBigEndian())
                throw new IllegalArgumentException("Expected little-endian 16kHz mono signed PCM WAV");
            pcm=sound.readAllBytes();
        }
        System.setProperty("javax.sound.sampled.TargetDataLine",ReplayMixerProvider.class.getName()+"#"+INFO.getName());
        var microphone=new Microphone();eof=microphone::stop;offset=0;exhausted=false;open=false;
        var gson=new com.google.gson.GsonBuilder().disableHtmlEscaping().create();
        int[] accepted={0};
        long start=System.nanoTime();
        microphone.prepareLive(root.resolve("models"),names,args[2].equals("hybrid"),Runnable::run,matches->{
            accepted[0]++;
            System.out.println(gson.toJson(Map.of("end_ms",offset/32.0,"frame_cpu_ms",(System.nanoTime()-frameAt)/1e6,"raw",microphone.transcript(),
                "selected",matches.stream().map(m->m.label()+"("+m.ids().size()+")").toList())));
        });
        long limit=System.nanoTime()+120_000_000_000L;
        while(!microphone.prepared()&&!microphone.preparationFailed()&&System.nanoTime()<limit)Thread.sleep(10);
        if(!microphone.prepared()||open||offset!=0||microphone.ready())
            throw new IllegalStateException("World preflight failed or opened the microphone early: "+microphone.error());
        System.out.println("PREFLIGHT model_ms="+(System.nanoTime()-start)/1e6+" device_open="+open);
        if(!microphone.activateLive(names))throw new IllegalStateException("Prepared decoder could not activate");
        var worker=Microphone.class.getDeclaredField("worker");
        worker.setAccessible(true);
        ((Thread)worker.get(microphone)).join();
        if(!exhausted)throw new IllegalStateException("Capture replay did not complete: "+microphone.error());
        System.out.println("LIVE_REPLAY audio_ms="+offset/32.0+" accepted="+accepted[0]+" wall_ms="+(System.nanoTime()-start)/1e6);
    }
}
