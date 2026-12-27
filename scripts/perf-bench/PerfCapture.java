package com.darkkyoung.sayit;

import java.nio.file.*;
import java.util.*;
import java.lang.reflect.*;
import javax.sound.sampled.*;
import javax.sound.sampled.spi.MixerProvider;

/** Replay the production Microphone LIVE worker through a private virtual
 * JavaSound capture line. No model shortcut, game world, or deletion packet. */
public final class PerfCapture {
    private static final class Info extends Mixer.Info {
        Info(){super("SayIt local PCM replay","SayIt","Private capture fixture","1");}
    }
    private static final Mixer.Info INFO=new Info();
    private static final AudioFormat FORMAT=new AudioFormat(16000,16,1,true,false);
    private static final DataLine.Info LINE_INFO=new DataLine.Info(TargetDataLine.class,FORMAT);
    static final java.util.concurrent.atomic.AtomicLong reads=new java.util.concurrent.atomic.AtomicLong();
    private static int offset;
    private static long frameAt;
    private static volatile boolean open, exhausted;
    private static Runnable eof;

    /** Registered only in the voiceLab source set, never in the shipped mod. */
    public static final class Provider extends MixerProvider {
        public Provider(){}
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
                        int n=(int)args[2];
                        java.util.concurrent.locks.LockSupport.parkNanos(n*1_000_000_000L/32000L);
                        if(!open)yield 0;
                        Arrays.fill((byte[])args[0],(int)args[1],(int)args[1]+n,(byte)0);
                        reads.incrementAndGet();yield n;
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

    static void configure(){System.setProperty("javax.sound.sampled.TargetDataLine",Provider.class.getName()+"#"+INFO.getName());}
}
