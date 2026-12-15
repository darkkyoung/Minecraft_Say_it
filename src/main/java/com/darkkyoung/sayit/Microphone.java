package com.darkkyoung.sayit;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.sound.sampled.*;
import com.google.gson.JsonParser;

/** One worker owns the native decoder and capture line. Stale callbacks cannot change a later world. */
final class Microphone {
    enum Mode { OFF, TEST, LIVE }
    private final AtomicLong epoch=new AtomicLong();
    private volatile TargetDataLine active;
    private volatile boolean paused, muted;
    private volatile long discontinuity;
    private Mode mode=Mode.OFF;
    private boolean ready, assisted, preparingAssist, lab;
    private Thread worker;
    private float level;
    private String transcript="", error="";
    private boolean finalized, rejected;
    private long transcriptAt, errorAt, frameAt;

    float level() { return mode==Mode.OFF || muted || paused || !ready || System.nanoTime()-frameAt>350_000_000L ? 0 : level; }
    boolean finalized() { return finalized; }
    boolean rejected() { return rejected; }
    String transcript() {
        if (mode==Mode.OFF || muted || paused || !ready || System.nanoTime()-transcriptAt>2_500_000_000L) return "";
        return transcript;
    }
    String error() { return System.nanoTime()-errorAt<5_000_000_000L?error:""; }
    boolean paused() { return paused; }
    boolean muted() { return muted; }
    void mute(boolean state) {
        if(muted!=state){muted=state; discontinuity++; clearVisual();}
    }
    boolean ready() { return ready; }
    String testLabel() { return lab && assisted?"Lab 테스트":assisted?"Hybrid 테스트":"Vosk 테스트"; }
    String preparingLabel() { return preparingAssist?"음성 모델 준비 중":"준비 중"; }
    String listeningLabel() { return "듣는 중"; }
    private void clearVisual() { level=0; transcript=""; finalized=false; rejected=false; frameAt=0; transcriptAt=0; }
    private void showFrame(float input,String raw,boolean complete,boolean accepted) {
        level=input>=level?input:level*0.72f+input*0.28f;
        frameAt=System.nanoTime();
        if (complete || !raw.isBlank()) { transcript=raw; finalized=complete&&accepted; rejected=complete&&!accepted&&!raw.isBlank(); transcriptAt=frameAt; }
    }

    Mode mode() { return mode; }
    String label() {
        if (mode==Mode.OFF || muted) return "꺼짐";
        return (!ready?"준비 중":paused?"일시 정지":mode==Mode.TEST?"테스트 · 삭제 없음":"켜짐 · 영구 삭제");
    }
    void pause(boolean state) {
        if (paused!=state) { paused=state; discontinuity++; clearVisual(); }
    }
    void stop() {
        epoch.incrementAndGet();
        mode=Mode.OFF;
        muted=false;
        ready=false; assisted=false; preparingAssist=false; lab=false;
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

    private SenseVoiceAssist openAssist(Path config,long generation,Consumer<Runnable> dispatch) {
        try { return SenseVoiceAssist.open(config,()->epoch.get()==generation); }
        catch(Exception | LinkageError ex) { reportAssistFailure(generation,dispatch,ex); return null; }
    }

    private void reportAssistFailure(long generation,Consumer<Runnable> dispatch,Throwable ex) {
        dispatch.accept(()->{
            if(epoch.get()!=generation) return;
            assisted=false;
            error="보조 모델 실패 · Vosk 사용"; errorAt=System.nanoTime();
            org.slf4j.LoggerFactory.getLogger("SayIt").warn("SenseVoice unavailable. Vosk is still active.",ex);
        });
    }

    void start(Mode choice,Path config,Names dict,boolean wantAssist,Consumer<Runnable> dispatch,
               Consumer<List<Names.Match>> submit) {
        start(choice,config,dict,wantAssist,false,dispatch,submit);
    }

    void start(Mode choice,Path config,Names dict,boolean wantAssist,boolean candidate,Consumer<Runnable> dispatch,
               Consumer<List<Names.Match>> submit) {
        stop();
        if (choice==Mode.OFF) return;
        mode=choice;
        final boolean experimental=choice==Mode.TEST && candidate && wantAssist;
        lab=experimental;
        preparingAssist=wantAssist;
        long generation=epoch.get();
        Thread previous=worker;
        worker=Thread.ofPlatform().daemon().name("SayIt-microphone").start(()->{
            try {
                if (previous!=null) previous.join();
                if (epoch.get()!=generation) return;
                try (var speech=new KoreanSpeech(config,dict.words(),dict.fragments());
                     var assist=wantAssist?openAssist(config,generation,dispatch):null) {
                    if (epoch.get()!=generation) return;
                    var fmt=new AudioFormat(16000,16,1,true,false);
                    try (var line=AudioSystem.getTargetDataLine(fmt)) {
                        line.open(fmt,5120);
                        active=line;
                        if (epoch.get()!=generation) return;
                        line.start();
                        dispatch.accept(()->{
                            if (epoch.get()==generation) { ready=true; assisted=assist!=null; preparingAssist=false; }
                        });
                        long lastReset=discontinuity;
                        byte[] frame=new byte[1280];
                        int partialCounter=0;
                        boolean hasPartial=false;
                        var endpoint=new SpeechEndpoint(experimental && assist!=null);
                        ShortSpeechAudio shortAudio=assist==null?null:new ShortSpeechAudio();
                        while (epoch.get()==generation && line.isOpen()) {
                            long beforeRead=discontinuity;
                            int n=line.read(frame,0,frame.length);
                            if (n<=0) break;
                            long stamp=discontinuity;
                            if (muted || paused || stamp!=lastReset || stamp!=beforeRead) {
                                if (stamp!=lastReset) {
                                    speech.reset();
                                    endpoint.resetInput();
                                    if(shortAudio!=null) shortAudio.reset();
                                    hasPartial=false;
                                    lastReset=stamp;
                                }
                                continue;
                            }
                            float volume=AudioMeter.level(frame,n);
                            endpoint.update(frame,n,volume);
                            if(shortAudio!=null) shortAudio.accept(frame,n);
                            String result=speech.accept(frame,n), partial="";
                            // Partial text may accelerate the endpoint, never select a block to erase.
                            if (result==null && ++partialCounter%2==0) {
                                partial=readText(speech.partial(),"partial");
                                hasPartial=!partial.isBlank();
                            }
                            if (result==null && endpoint.ready(hasPartial)) result=speech.finish();
                            boolean complete=result!=null;
                            var matches=complete?dict.voice(result):List.<Names.Match>of();
                            String raw=complete?readText(result,"text"):partial;
                            if (complete) {
                                if (shortAudio!=null) {
                                    float[] clip=(experimental?VoiceLabDecision.needsSecond(raw,matches):matches.isEmpty())?shortAudio.clip():null;
                                    shortAudio.reset();
                                    if(clip!=null && epoch.get()==generation && !muted && !paused && stamp==discontinuity) {
                                        try {
                                            if(experimental) {
                                                String heard=assist.transcribeSpeech(clip);
                                                matches=VoiceLabDecision.decide(dict,raw,matches,heard);
                                                if(!heard.isBlank())raw=raw.isBlank()?heard:raw+" / "+heard;
                                            }else {
                                                String heard=assist.transcribe(clip);
                                                if(!heard.isEmpty()) {
                                                    matches=dict.voice("{\"text\":\"흙\"}").stream()
                                                        .map(m->new Names.Match(heard,m.ids())).toList();
                                                    if(!matches.isEmpty()) raw=heard;
                                                }
                                            }
                                        } catch (RuntimeException | LinkageError ex) {
                                            shortAudio=null;
                                            reportAssistFailure(generation,dispatch,ex);
                                        }
                                    }
                                }
                                if (!raw.isBlank() && matches.isEmpty())
                                    org.slf4j.LoggerFactory.getLogger("SayIt").debug("Final speech had no accepted keyword");
                                hasPartial=false; endpoint.reset();
                            }
                            String shown=raw;
                            var accepted=matches;
                            dispatch.accept(()->{
                                if (epoch.get()!=generation || muted || paused || stamp!=discontinuity) return;
                                showFrame(volume,shown,complete,!accepted.isEmpty());
                                if (choice==Mode.LIVE && !accepted.isEmpty()) submit.accept(accepted);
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
