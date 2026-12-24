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
    private boolean ready, assisted, preparingAssist, lab, shortLab;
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
    String testLabel() { return shortLab?"단음절 테스트":lab && assisted?"Lab 테스트":assisted?"Hybrid 테스트":"Vosk 테스트"; }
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
        ready=false; assisted=false; preparingAssist=false; lab=false; shortLab=false;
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
        startInternal(choice,config,dict,wantAssist,candidate,false,dispatch,submit);
    }

    void startShortLab(Path config,Names dict,Consumer<Runnable> dispatch) {
        // No external submit callback is accepted by this diagnostic entry point.
        startInternal(Mode.TEST,config,dict,false,false,true,dispatch,matches->{});
    }

    private void startInternal(Mode choice,Path config,Names dict,boolean wantAssist,boolean candidate,
                               boolean shortCandidate,Consumer<Runnable> dispatch,
                               Consumer<List<Names.Match>> submit) {
        stop();
        if (choice==Mode.OFF) return;
        mode=choice;
        final boolean experimental=choice==Mode.TEST && candidate && wantAssist;
        lab=experimental;
        final boolean narrowTest=choice==Mode.TEST && shortCandidate;
        shortLab=narrowTest;
        preparingAssist=wantAssist;
        long generation=epoch.get();
        Thread previous=worker;
        worker=Thread.ofPlatform().daemon().name("SayIt-microphone").start(()->{
            try {
                if (previous!=null) previous.join();
                if (epoch.get()!=generation) return;
                try (var speech=new KoreanSpeech(config,dict.words(),dict.fragments());
                     var assist=wantAssist?openAssist(config,generation,dispatch):null) {
                    boolean adaptive=choice==Mode.LIVE||(choice==Mode.TEST&&!experimental&&!narrowTest);
                    boolean liveShort=adaptive;
                    if(narrowTest) speech.prepareShortLab();
                    else if(liveShort) {
                        try { speech.prepareShortLab(); }
                        catch(Exception | LinkageError ex) {
                            liveShort=false;
                            org.slf4j.LoggerFactory.getLogger("SayIt").warn("Live short decoder unavailable; keeping Vosk active.",ex);
                        }
                    }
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
                        String lastPartial="";
                        boolean assistUsable=assist!=null;
                        var endpoint=new SpeechEndpoint((experimental && assist!=null)||narrowTest);
                        ShortSpeechAudio shortAudio=adaptive||(assist==null&&!narrowTest&&!liveShort)?null:new ShortSpeechAudio();
                        // Keep this worker's existing JVM class/lambda schema for FILAMENT hot reload.
                        // Adaptive gate, pre-roll and guarded consensus use bounded worker-local state.
                        int[] histogram=new int[48], history=new int[100];
                        int historyCount=0, historyCursor=0, onsetRun=0, voiceMs=0, strongMs=0, spanMs=0, quietMs=0;
                        boolean gateActive=false, overflow=false;
                        float onset=0, release=0, baseAtOnset=0;
                        byte[] pre=new byte[120*32], first=new byte[120*32+1280],
                            captured=new byte[(120+760+320+80)*32];
                        int preSize=0,capturedSize=0;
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
                                    java.util.Arrays.fill(histogram,0);
                                    historyCount=historyCursor=onsetRun=voiceMs=strongMs=spanMs=quietMs=0;
                                    gateActive=overflow=false;preSize=capturedSize=partialCounter=0;
                                    hasPartial=false;
                                    lastPartial="";
                                    lastReset=stamp;
                                }
                                continue;
                            }
                            float volume=AudioMeter.level(frame,n);
                            boolean complete=false;
                            List<Names.Match> matches=List.of();
                            String raw="";
                            if(adaptive){
                                // Causal 10 ms energy windows with a one-second lower-envelope floor.
                                boolean wasActive=gateActive;
                                for(int offset=0;offset+1<n;offset+=320){
                                    int size=Math.min(320,n-offset),ms=size/32;
                                    if(ms<=0)continue;
                                    float sample=AudioMeter.level(frame,offset,size);
                                    int bin=Math.min(47,Math.max(0,(int)(sample*47)));
                                    if(historyCount==100)histogram[history[historyCursor]]--;
                                    else historyCount++;
                                    history[historyCursor]=bin;histogram[bin]++;
                                    historyCursor=(historyCursor+1)%100;
                                    int rank=(historyCount-1)/3,total=0;
                                    float floor=0;
                                    for(int i=0;i<48;i++){
                                        total+=histogram[i];
                                        if(total>rank){floor=i/47f;break;}
                                    }
                                    if(!gateActive){
                                        float base=historyCount<8?Math.min(.22f,Math.max(.08f,floor)):floor;
                                        float trigger=Math.min(.92f,Math.max(.13f,base+.19f+Math.min(.08f,base*.5f)));
                                        if(sample>=trigger){
                                            onsetRun+=ms;
                                            if(onsetRun>=20){
                                                gateActive=true;onset=trigger;baseAtOnset=base;
                                                release=Math.min(.89f,Math.max(.06f,base+.12f+Math.min(.08f,base*.5f)));
                                                voiceMs=strongMs=spanMs=onsetRun;quietMs=0;
                                            }
                                        }else onsetRun=0;
                                    }else{
                                        float adjusted=Math.min(Math.max(.24f,baseAtOnset),floor);
                                        float base=Math.max(baseAtOnset,adjusted);
                                        release=Math.min(.89f,Math.max(.06f,base+.12f+Math.min(.08f,base*.5f)));
                                        if(sample>=release){
                                            spanMs+=quietMs+ms;quietMs=0;voiceMs+=ms;
                                            if(sample>=onset)strongMs+=ms;
                                        }else quietMs+=ms;
                                    }
                                }
                                if(!gateActive){
                                    // Preserve the consonant attack even before onset, without idle inference.
                                    int keep=Math.min(preSize,Math.max(0,pre.length-n));
                                    if(keep>0)System.arraycopy(pre,preSize-keep,pre,0,keep);
                                    int copy=Math.min(n,pre.length);
                                    System.arraycopy(frame,n-copy,pre,keep,copy);preSize=keep+copy;
                                }else{
                                    byte[] input=frame;int inputSize=n;
                                    if(!wasActive){
                                        System.arraycopy(pre,0,first,0,preSize);
                                        System.arraycopy(frame,0,first,preSize,n);
                                        input=first;inputSize=preSize+n;preSize=0;
                                    }
                                    if(overflow||capturedSize+inputSize>captured.length)overflow=true;
                                    else{
                                        System.arraycopy(input,0,captured,capturedSize,inputSize);
                                        capturedSize+=inputSize;
                                    }
                                    String result=speech.accept(input,inputSize);
                                    if(result==null&&++partialCounter%2==0){
                                        raw=readText(speech.partial(),"partial");
                                        if(!raw.isBlank())lastPartial=raw;
                                    }
                                    boolean valid=voiceMs>=50&&strongMs>=40;
                                    boolean shortHint=lastPartial.isBlank()||lastPartial.strip().matches("[가-힣]");
                                    if(result==null&&quietMs>=(!valid?120:spanMs<=760&&shortHint?220:320))
                                        result=speech.finish();
                                    complete=result!=null;
                                    if(complete){
                                        raw=readText(result,"text");
                                        if(valid && epoch.get()==generation && !muted && !paused && stamp==discontinuity){
                                            matches=dict.voice(result);
                                            boolean single=raw.strip().matches("[가-힣]");
                                            if(spanMs<=760&&(raw.isBlank()||single)&&(liveShort||assistUsable)&&!overflow){
                                                int end=capturedSize-Math.max(0,quietMs-120)*32;
                                                if(end>=50*32){
                                                    float[] sound=new float[end/2];
                                                    for(int i=0;i<sound.length;i++)
                                                        sound[i]=(short)((captured[2*i]&255)|(captured[2*i+1]<<8))/32768f;
                                                    double confidence=0;
                                                    try{
                                                        var obj=JsonParser.parseString(result).getAsJsonObject();
                                                        var words=obj.getAsJsonArray("result");
                                                        if(words!=null&&words.size()==1){
                                                            var word=words.get(0).getAsJsonObject();
                                                            double c=word.get("conf").getAsDouble();
                                                            if(raw.equals(word.get("word").getAsString())&&Double.isFinite(c)&&c>=0&&c<=1)
                                                                confidence=c;
                                                        }
                                                    }catch(RuntimeException ex){ /* unknown confidence */ }
                                                    var narrow=new ShortLabDecision.Reading("",0,false);
                                                    String second="";
                                                    if(liveShort&&(confidence<.88||LiveShortDecision.target(raw))
                                                            &&epoch.get()==generation&&!muted&&!paused&&stamp==discontinuity)try{
                                                        narrow=ShortLabDecision.read(speech.shortLab(sound));
                                                    }catch(RuntimeException|LinkageError ex){
                                                        liveShort=false;
                                                        org.slf4j.LoggerFactory.getLogger("SayIt").warn("Live short decoder failed; keeping Vosk active.",ex);
                                                    }
                                                    String broad=VoiceLabDecision.canonical(raw.strip());
                                                    String other=VoiceLabDecision.canonical(narrow.word().strip());
                                                    boolean agree=single&&broad.equals(other)&&narrow.confidence()>=.60&&confidence>=.40;
                                                    if(assistUsable&&(matches.isEmpty()||(confidence<.78&&!agree))
                                                            &&epoch.get()==generation&&!muted&&!paused&&stamp==discontinuity)try{
                                                        second=assist.transcribeSpeech(sound);
                                                    }catch(RuntimeException|LinkageError ex){
                                                        assistUsable=false;reportAssistFailure(generation,dispatch,ex);
                                                    }
                                                    String independent=VoiceLabDecision.canonical(second.strip());
                                                    String hint=VoiceLabDecision.canonical(lastPartial.strip());
                                                    boolean narrowTarget=LiveShortDecision.target(other);
                                                    // Never redirect an already matched word to a different deletion.
                                                    if(!matches.isEmpty()){
                                                        if((narrowTarget&&!broad.equals(other)&&narrow.confidence()>=.88)
                                                                ||!(confidence>=.78||agree||(single&&broad.equals(independent))))
                                                            matches=List.of();
                                                    }else if(LiveShortDecision.decide(raw,lastPartial,false,narrow)==LiveShortDecision.Action.RECOVER
                                                            ||(narrowTarget&&LiveShortDecision.target(independent)&&other.equals(independent)&&narrow.confidence()>=.60
                                                            &&(!LiveShortDecision.target(hint)||hint.equals(other))
                                                            &&(!LiveShortDecision.target(broad)||broad.equals(other)))){
                                                        matches=VoiceLabDecision.match(dict,other);
                                                        if(!matches.isEmpty())raw=other;
                                                    }
                                                }
                                            }
                                        }
                                        if(epoch.get()!=generation||muted||paused||stamp!=discontinuity)matches=List.of();
                                        speech.reset();
                                        onsetRun=voiceMs=strongMs=spanMs=quietMs=0;
                                        gateActive=overflow=false;preSize=capturedSize=partialCounter=0;lastPartial="";
                                    }
                                }
                            }else{
                                endpoint.update(frame,n,volume);
                                if(shortAudio!=null) shortAudio.accept(frame,n);
                                String result=speech.accept(frame,n), partial="";
                                // Partial text may accelerate the endpoint, never select a block to erase.
                                if (result==null && ++partialCounter%2==0) {
                                    partial=readText(speech.partial(),"partial");
                                    hasPartial=!partial.isBlank();
                                    if(hasPartial) lastPartial=partial;
                                }
                                if (result==null && endpoint.ready(hasPartial,liveShort && hasPartial && LiveShortDecision.target(lastPartial))) result=speech.finish();
                                complete=result!=null;
                                matches=complete?dict.voice(result):List.<Names.Match>of();
                                raw=complete?readText(result,"text"):partial;
                                if (complete) {
                                    if(narrowTest && shortAudio!=null){
                                        var clip=shortAudio.clip();
                                        shortAudio.reset();
                                        if(clip!=null && epoch.get()==generation && !muted && !paused && stamp==discontinuity){
                                            try{
                                                long begin=System.nanoTime();
                                                var narrow=ShortLabDecision.read(speech.shortLab(clip));
                                                long millis=(System.nanoTime()-begin)/1_000_000L;
                                                String broad=raw.isBlank()?"—":raw;
                                                raw=broad+" / "+narrow.display()+" ("+millis+"ms)";
                                                matches=narrow.accepted()?VoiceLabDecision.match(dict,narrow.word()):List.of();
                                            }catch(RuntimeException | LinkageError ex){
                                                raw="단음절 테스트 오류"; matches=List.of();
                                                org.slf4j.LoggerFactory.getLogger("SayIt").warn("Short lab failed",ex);
                                            }
                                        }else{
                                            raw=(raw.isBlank()?"—":raw)+" / 짧은 음성 없음";
                                            matches=List.of();
                                        }
                                    }else if (shortAudio!=null) {
                                        boolean useShort=liveShort && LiveShortDecision.needsSecond(raw,lastPartial,matches);
                                        boolean useAssist=assistUsable && (experimental?VoiceLabDecision.needsSecond(raw,matches):matches.isEmpty());
                                        float[] clip=(useShort||useAssist)?shortAudio.clip():null;
                                        shortAudio.reset();
                                        if(clip!=null && epoch.get()==generation && !muted && !paused && stamp==discontinuity) {
                                            boolean veto=false;
                                            if(useShort) {
                                                try {
                                                    var narrow=ShortLabDecision.read(speech.shortLab(clip));
                                                    switch(LiveShortDecision.decide(raw,lastPartial,!matches.isEmpty(),narrow)) {
                                                        case RECOVER -> {
                                                            var recovered=VoiceLabDecision.match(dict,narrow.word());
                                                            if(!recovered.isEmpty()) { matches=recovered; raw=narrow.word(); }
                                                        }
                                                        case REJECT -> { matches=List.of(); veto=true; }
                                                        case KEEP -> {}
                                                    }
                                                } catch(RuntimeException | LinkageError ex) {
                                                    liveShort=false;
                                                    org.slf4j.LoggerFactory.getLogger("SayIt").warn("Live short decoder failed; keeping Vosk active.",ex);
                                                }
                                            }
                                            // A rejected destructive conflict must not fall through to SenseVoice.
                                            if(useAssist && !veto && (experimental || matches.isEmpty())
                                                    && epoch.get()==generation && !muted && !paused && stamp==discontinuity) try {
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
                                                assistUsable=false;
                                                reportAssistFailure(generation,dispatch,ex);
                                            }
                                        }
                                        if(!liveShort && !assistUsable) shortAudio=null;
                                    }
                                    if (!raw.isBlank() && matches.isEmpty())
                                        org.slf4j.LoggerFactory.getLogger("SayIt").debug("Final speech had no accepted keyword");
                                    hasPartial=false; lastPartial=""; endpoint.reset();
                                }
                            }
                            String shown=raw;
                            boolean done=complete;
                            var accepted=matches;
                            dispatch.accept(()->{
                                if (epoch.get()!=generation || muted || paused || stamp!=discontinuity) return;
                                showFrame(volume,shown,done,!accepted.isEmpty());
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
