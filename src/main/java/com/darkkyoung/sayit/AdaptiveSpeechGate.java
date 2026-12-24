package com.darkkyoung.sayit;

/** Causal 10 ms energy gate. A rolling lower-envelope histogram estimates the local floor,
 * so room noise no longer extends a short utterance indefinitely. No model,
 * per-window allocation or lookahead is required. */
final class AdaptiveSpeechGate {
    static final int SHORT_END_MS=220, PHRASE_END_MS=320, MAX_SHORT_MS=760;
    private static final int WINDOW=320, BINS=48, HISTORY=100;
    private final int[] histogram=new int[BINS], history=new int[HISTORY];
    private int count, cursor, onsetRun, voiceMs, strongMs, spanMs, quietMs;
    private boolean active;
    private float onset, release, baseAtOnset;

    private void remember(float level) {
        int bin=Math.min(BINS-1,Math.max(0,(int)(level*47)));
        if(count==HISTORY) histogram[history[cursor]]--;
        else count++;
        history[cursor]=bin; histogram[bin]++;
        cursor=(cursor+1)%HISTORY;
    }
    float floor() {
        if(count==0)return .06f;
        int rank=(count-1)/3, total=0;
        for(int i=0;i<BINS;i++){
            total+=histogram[i];
            if(total>rank)return i/47f;
        }
        return 0;
    }

    void update(byte[] pcm,int size) {
        for(int offset=0;offset+1<size;offset+=WINDOW){
            int n=Math.min(WINDOW,size-offset),ms=n/32;
            if(ms<=0)continue;
            float level=AudioMeter.level(pcm,offset,n);
            // Include the lower envelope of the stream even during speech.
            // Otherwise an early false onset freezes a nearly silent floor.
            remember(level);
            if(!active){
                // At session entry avoid treating an immediate spoken syllable as
                // the background. Once idle samples exist use the rolling lower quantile.
                float base=count<8?Math.min(.22f,Math.max(.08f,floor())):floor();
                float trigger=Math.min(.92f,Math.max(.13f,base+.19f+Math.min(.08f,base*.5f)));
                if(level>=trigger){
                    onsetRun+=ms;
                    if(onsetRun>=20){
                        active=true; onset=trigger;
                        baseAtOnset=base;
                        release=Math.min(.89f,Math.max(.06f,base+.12f+Math.min(.08f,base*.5f)));
                        voiceMs=strongMs=spanMs=onsetRun; quietMs=0;
                    }
                }else{
                    onsetRun=0;
                }
            }else{
                // Permit the floor to settle after an initial noise burst, but
                // never chase a sustained loud vowel upward without bound.
                float adjusted=Math.min(Math.max(.24f,baseAtOnset),floor());
                float base=Math.max(baseAtOnset,adjusted);
                release=Math.min(.89f,Math.max(.06f,base+.12f+Math.min(.08f,base*.5f)));
                if(level>=release){
                    spanMs+=quietMs+ms;quietMs=0;voiceMs+=ms;
                    if(level>=onset)strongMs+=ms;
                }else quietMs+=ms;
            }
        }
    }
    boolean active(){return active;}
    int quietMs(){return quietMs;}
    int spanMs(){return spanMs;}
    boolean valid(){return active&&voiceMs>=50&&strongMs>=40;}
    boolean shortClip(){return valid()&&spanMs<=MAX_SHORT_MS;}
    boolean ready(boolean shortHint){
        if(!active)return false;
        if(!valid())return quietMs>=120; // isolated click, no deletion
        return quietMs>=(spanMs<=MAX_SHORT_MS&&shortHint?SHORT_END_MS:PHRASE_END_MS);
    }
    void resetUtterance(){onsetRun=voiceMs=strongMs=spanMs=quietMs=0;active=false;}
    void resetInput(){
        resetUtterance();java.util.Arrays.fill(histogram,0);count=cursor=0;
    }
}
