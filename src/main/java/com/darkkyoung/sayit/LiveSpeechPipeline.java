package com.darkkyoung.sayit;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import com.google.gson.JsonParser;

/** The actual LIVE decoder path, also used by local PCM replays. One capture
 * worker owns the native decoders; no game-thread inference or extra model. */
final class LiveSpeechPipeline {
    private static final int BYTES_PER_MS=32, CONTEXT=120*BYTES_PER_MS;
    private final KoreanSpeech speech;
    private final SenseVoiceAssist assist;
    private final Names names;
    private final AdaptiveSpeechGate gate=new AdaptiveSpeechGate();
    private final byte[] pre=new byte[CONTEXT], first=new byte[CONTEXT+1280],
        captured=new byte[(120+AdaptiveSpeechGate.MAX_SHORT_MS+320+80)*BYTES_PER_MS];
    private final Consumer<Throwable> narrowFailure, assistFailure;
    private boolean narrowUsable, assistUsable, overflow;
    private int preSize, capturedSize, partialCounter;
    private String lastPartial="";
    record Output(String raw,boolean complete,List<Names.Match> matches,String broad,
                  double confidence,String narrow,double narrowConfidence,String assist,
                  String decision,int spanMs,int quietMs,int clipMs,long narrowNanos,long assistNanos){}
    private static final Output IDLE=new Output("",false,List.of(),"",0,"",0,"","",0,0,0,0,0);
    LiveSpeechPipeline(KoreanSpeech speech,SenseVoiceAssist assist,Names names,boolean narrow,
                       Consumer<Throwable> narrowFailure,Consumer<Throwable> assistFailure){
        this.speech=speech;this.assist=assist;this.names=names;narrowUsable=narrow;assistUsable=assist!=null;
        this.narrowFailure=narrowFailure;this.assistFailure=assistFailure;
    }
    private static String read(String json,String field){
        try {var v=JsonParser.parseString(json).getAsJsonObject().get(field);return v==null?"":v.getAsString().strip();}
        catch(RuntimeException e){return "";}
    }
    private void remember(byte[] pcm,int n){
        int keep=Math.min(preSize,Math.max(0,pre.length-n));
        if(keep>0)System.arraycopy(pre,preSize-keep,pre,0,keep);
        int copy=Math.min(n,pre.length);
        System.arraycopy(pcm,n-copy,pre,keep,copy);preSize=keep+copy;
    }
    private void capture(byte[] pcm,int n){
        if(overflow||capturedSize+n>captured.length){overflow=true;return;}
        System.arraycopy(pcm,0,captured,capturedSize,n);capturedSize+=n;
    }
    private float[] clip(){
        if(!gate.shortClip()||overflow)return null;
        int end=capturedSize-Math.max(0,gate.quietMs()-120)*BYTES_PER_MS;
        if(end<50*BYTES_PER_MS)return null;
        var out=new float[end/2];
        for(int i=0;i<out.length;i++)out[i]=(short)((captured[2*i]&255)|(captured[2*i+1]<<8))/32768f;
        return out;
    }
    private void resetSegment(){
        speech.reset();gate.resetUtterance();preSize=capturedSize=partialCounter=0;lastPartial="";overflow=false;
    }
    void resetInput(){resetSegment();gate.resetInput();}
    Output accept(byte[] pcm,int size,BooleanSupplier current){
        boolean wasActive=gate.active();
        gate.update(pcm,size);
        if(!gate.active()){remember(pcm,size);return IDLE;}
        String result;
        if(!wasActive){
            // Keep the consonant attack, even when it preceded the VAD onset.
            System.arraycopy(pre,0,first,0,preSize);
            System.arraycopy(pcm,0,first,preSize,size);
            int n=preSize+size;capture(first,n);result=speech.accept(first,n);preSize=0;
        }else{capture(pcm,size);result=speech.accept(pcm,size);}
        String partial="";
        if(result==null&&++partialCounter%2==0){
            partial=read(speech.partial(),"partial");
            if(!partial.isBlank())lastPartial=partial;
        }
        if(result==null&&gate.ready(LiveShortConsensus.shortHint(lastPartial)))result=speech.finish();
        if(result==null)return partial.isBlank()?IDLE:new Output(partial,false,List.of(),"",0,"",0,"","",0,0,0,0,0);
        String raw=read(result,"text"), broad=raw;
        int span=gate.spanMs(),quiet=gate.quietMs();
        double confidence=LiveShortConsensus.confidence(result);
        if(!gate.valid()||!current.getAsBoolean()){
            resetSegment();return new Output(raw,true,List.of(),broad,confidence,"",0,"","HOLD",span,quiet,0,0,0);
        }
        List<Names.Match> matches=names.voice(result);
        boolean candidate=gate.shortClip()&&(raw.isBlank()||LiveShortConsensus.single(raw));
        float[] sound=candidate&&(narrowUsable||assistUsable)?clip():null;
        var narrow=LiveShortConsensus.NONE;String second="",decision="KEEP";long ntime=0,stime=0;
        if(sound!=null){
            if(narrowUsable&&LiveShortConsensus.needsNarrow(raw,confidence)&&current.getAsBoolean())try{
                long start=System.nanoTime();narrow=ShortLabDecision.read(speech.shortLab(sound));ntime=System.nanoTime()-start;
            }catch(RuntimeException|LinkageError ex){narrowUsable=false;narrowFailure.accept(ex);}
            if(assistUsable&&LiveShortConsensus.needsAssist(raw,!matches.isEmpty(),confidence,narrow)&&current.getAsBoolean())try{
                long start=System.nanoTime();second=assist.transcribeSpeech(sound);stime=System.nanoTime()-start;
            }catch(RuntimeException|LinkageError ex){assistUsable=false;assistFailure.accept(ex);}
            var d=LiveShortConsensus.decide(raw,lastPartial,!matches.isEmpty(),confidence,narrow,second);
            decision=d.action().name();
            switch(d.action()){
                case HOLD -> matches=List.of();
                case RECOVER -> {matches=VoiceLabDecision.match(names,d.word());if(!matches.isEmpty())raw=d.word();}
                case KEEP -> {}
            }
        }
        if(!current.getAsBoolean())matches=List.of();
        int clipMs=sound==null?0:sound.length/16;
        resetSegment();
        return new Output(raw,true,matches,broad,confidence,narrow.word(),narrow.confidence(),second,decision,span,quiet,clipMs,ntime,stime);
    }
}
