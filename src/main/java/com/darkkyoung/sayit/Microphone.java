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
    private float level;
    private String transcript="", error="";
    private boolean finalized;
    private long transcriptAt, errorAt, frameAt;

    float level() { return mode==Mode.OFF || paused || !ready || System.nanoTime()-frameAt>350_000_000L ? 0 : level; }
    boolean finalized() { return finalized; }
    String transcript() {
        if (mode==Mode.OFF || paused || !ready || System.nanoTime()-transcriptAt>2_500_000_000L) return "";
        return transcript;
    }
    String error() { return System.nanoTime()-errorAt<5_000_000_000L?error:""; }
    boolean paused() { return paused; }
    boolean ready() { return ready; }
    private void clearVisual() { level=0; transcript=""; finalized=false; frameAt=0; transcriptAt=0; }
    private void showFrame(float input,String raw,boolean complete,boolean accepted) {
        level=input>=level?input:level*0.72f+input*0.28f;
        frameAt=System.nanoTime();
        if (!raw.isBlank()) { transcript=raw; finalized=complete&&accepted; transcriptAt=frameAt; }
    }

    Mode mode() { return mode; }
    String label() {
        if (mode==Mode.OFF) return "꺼짐";
        return (!ready?"준비 중":paused?"일시 정지":mode==Mode.TEST?"테스트 · 삭제 없음":"켜짐 · 영구 삭제");
    }
    void pause(boolean state) {
        if (paused!=state) { paused=state; discontinuity++; clearVisual(); }
    }
    void stop() {
        epoch.incrementAndGet();
        mode=Mode.OFF;
        ready=false;
        clearVisual(); error=""; errorAt=0;
        var line=active;
        if (line!=null) line.close();
    }

    static String readText(String json,String field) {
        try {
            var value=JsonParser.parseString(json).getAsJsonObject().get(field);
            return value==null?"":value.getAsString().strip();
        } catch(RuntimeException e){return "";}
    }

    void start(Mode choice,Path config,Names dict,Consumer<Runnable> dispatch,
               Consumer<String> submit) {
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
                            if (epoch.get()==generation) ready=true;
                        });
                        long lastReset=discontinuity;
                        byte[] frame=new byte[1600];
                        int partialCounter=0;
                        while (epoch.get()==generation && line.isOpen()) {
                            int n=line.read(frame,0,frame.length);
                            if (n<=0) break;
                            long stamp=discontinuity;
                            if (paused || stamp!=lastReset) {
                                if (stamp!=lastReset) { speech.reset(); lastReset=stamp; }
                                continue;
                            }
                            float volume=AudioMeter.level(frame,n);
                            String result=speech.accept(frame,n);
                            boolean complete=result!=null;
                            String id=complete?dict.voice(result):"";
                            // Partial text is display-only; only a final validated result can erase.
                            String raw=complete?readText(result,"text"):
                                (++partialCounter%2==0?readText(speech.partial(),"partial"):"");
                            dispatch.accept(()->{
                                if (epoch.get()!=generation || paused || stamp!=discontinuity) return;
                                showFrame(volume,raw,complete,!id.isEmpty());
                                if (choice==Mode.LIVE && complete && !id.isEmpty()) submit.accept(id);
                            });
                        }
                        if (epoch.get()==generation) throw new IllegalStateException("입력 장치 연결 끊김");
                    } finally { active=null; }
                }
            } catch (Exception | LinkageError ex) {
                dispatch.accept(()->{
                    if (epoch.get()!=generation) return;
                    stop();
                    error="마이크 오류"; errorAt=System.nanoTime();
                    org.slf4j.LoggerFactory.getLogger("SayIt").warn("Microphone failed",ex);
                });
            }
        });
    }
}
