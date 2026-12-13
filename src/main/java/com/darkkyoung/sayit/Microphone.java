package com.darkkyoung.sayit;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.sound.sampled.*;
import com.google.gson.JsonParser;

/** One worker owns the native decoder and capture line. Stale callbacks cannot change a later world. */
final class Microphone {
    enum Mode { OFF, TEST, LIVE }
    private final AtomicLong epoch=new AtomicLong();
    private volatile TargetDataLine active;
    private volatile boolean paused;
    private volatile long discontinuity;
    private Mode mode=Mode.OFF;
    private boolean ready;
    private Thread worker;

    Mode mode() { return mode; }
    String label() {
        if (mode==Mode.OFF) return "꺼짐";
        return (!ready?"준비 중":paused?"일시 정지":mode==Mode.TEST?"테스트 · 삭제 없음":"켜짐 · 영구 삭제");
    }
    void pause(boolean state) {
        if (paused!=state) { paused=state; discontinuity++; }
    }
    void stop() {
        epoch.incrementAndGet();
        mode=Mode.OFF;
        ready=false;
        var line=active;
        if (line!=null) line.close();
    }

    void start(Mode choice,Path config,Names dict,Consumer<Runnable> dispatch,
               Consumer<String> notice,Consumer<String> submit) {
        stop();
        if (choice==Mode.OFF) return;
        mode=choice;
        long generation=epoch.get();
        Thread previous=worker;
        worker=Thread.ofPlatform().daemon().name("SayIt-microphone").start(()->{
            try {
                if (previous!=null) previous.join();
                if (epoch.get()!=generation) return;
                try (var speech=new KoreanSpeech(config,dict.words())) {
                    if (epoch.get()!=generation) return;
                    var fmt=new AudioFormat(16000,16,1,true,false);
                    try (var line=AudioSystem.getTargetDataLine(fmt)) {
                        line.open(fmt,6400);
                        active=line;
                        if (epoch.get()!=generation) return;
                        line.start();
                        dispatch.accept(()->{
                            if (epoch.get()==generation) { ready=true; notice.accept("마이크 "+label()); }
                        });
                        long lastReset=discontinuity;
                        byte[] frame=new byte[1600];
                        while (epoch.get()==generation && line.isOpen()) {
                            int n=line.read(frame,0,frame.length);
                            if (n<=0) break;
                            long stamp=discontinuity;
                            if (paused || stamp!=lastReset) {
                                if (stamp!=lastReset) { speech.reset(); lastReset=stamp; }
                                continue;
                            }
                            String result=speech.accept(frame,n);
                            if (result==null) continue;
                            String id=dict.voice(result);
                            dispatch.accept(()->{
                                if (epoch.get()!=generation || paused || stamp!=discontinuity) return;
                                if (choice==Mode.TEST) {
                                    String raw=JsonParser.parseString(result).getAsJsonObject().get("text").getAsString();
                                    notice.accept("테스트  "+raw+" → "+(id.isEmpty()?"인식 보류":id));
                                } else if (!id.isEmpty()) submit.accept(id);
                            });
                        }
                        if (epoch.get()==generation) throw new IllegalStateException("입력 장치 연결 끊김");
                    } finally { active=null; }
                }
            } catch (Exception | LinkageError ex) {
                dispatch.accept(()->{
                    if (epoch.get()!=generation) return;
                    stop();
                    notice.accept("마이크를 열지 못했습니다. "+ex.getClass().getSimpleName()+" · "+ex.getMessage());
                });
            }
        });
    }
}
