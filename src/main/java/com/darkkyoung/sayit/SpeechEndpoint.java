package com.darkkyoung.sayit;

/**
 * Two-path PCM endpoint detector. The ordinary 40ms path is unchanged.
 * A more sensitive 10ms path catches short, quiet syllables without changing
 * the recognition model, grammar, block matching or the audio sent to Vosk.
 */
final class SpeechEndpoint {
    static final int QUIET_MS=360, SHORT_FALLBACK_MS=520;
    private static final int SHORT_MIN_MS=20, SHORT_MAX_MS=400, WINDOW_BYTES=320;
    private final boolean experimental;
    SpeechEndpoint(){this(false);}
    // Diagnostic mode may opt in globally; live mode opts in only for a target partial.
    SpeechEndpoint(boolean experimental){this.experimental=experimental;}
    private int speechMs, quietMs;
    private final float[] history=new float[100];
    private int historySize, historyCursor;
    private int shortSpeechMs, shortQuietMs, shortSpanMs;
    private float shortRelease;
    private boolean shortActive, shortTooLong;

    // Retained for deterministic tests and callers with aggregated measurements.
    void update(float level,int frameMs) {
        normal(level,frameMs);
        sensitive(level,frameMs);
    }
    void update(byte[] pcm,int size,float level) {
        normal(level,size/32);
        for(int offset=0;offset+1<size;offset+=WINDOW_BYTES){
            int n=Math.min(WINDOW_BYTES,size-offset);
            sensitive(AudioMeter.level(pcm,offset,n),n/32);
        }
    }
    private void normal(float level,int frameMs){
        if(level>=0.20f) speechMs=Math.min(80,speechMs+frameMs);
        if(level>0.10f) quietMs=0;
        else quietMs=Math.min(SHORT_FALLBACK_MS,quietMs+frameMs);
    }

    private float noiseFloor(){
        // Lower quartile over recent idle windows; resist occasional clicks or peaks.
        if(historySize<20) return 0;
        int[] histogram=new int[21];
        for(int i=0;i<historySize;i++)
            histogram[Math.min(20,Math.max(0,(int)(history[i]*20)))]++;
        int count=0;
        for(int i=0;i<histogram.length;i++){
            count+=histogram[i];
            if(count>historySize/4) return i/20f;
        }
        return 0;
    }
    private void remember(float level){
        history[historyCursor]=level;
        historyCursor=(historyCursor+1)%history.length;
        historySize=Math.min(history.length,historySize+1);
    }
    private void sensitive(float level,int frameMs){
        if(frameMs<=0 || shortTooLong) return;
        if(!shortActive){
            float floor=noiseFloor();
            // Approximately 5.6dB over local background; allow quieter speech than
            // the original 0.20 threshold when the environment is quiet.
            float onset=Math.max(0.10f,floor+0.12f);
            if(level<onset){ remember(level); return; }
            shortActive=true;
            shortRelease=Math.max(0.04f,floor+0.05f);
            shortSpeechMs=frameMs;
            shortSpanMs=frameMs;
            shortQuietMs=0;
            return;
        }
        if(level>shortRelease){
            shortSpanMs+=shortQuietMs+frameMs;
            shortQuietMs=0;
            shortSpeechMs=Math.min(SHORT_MAX_MS,shortSpeechMs+frameMs);
            if(shortSpanMs>SHORT_MAX_MS) shortTooLong=true;
        } else {
            shortQuietMs=Math.min(SHORT_FALLBACK_MS,shortQuietMs+frameMs);
            // An isolated click shorter than the minimum cannot arm a later utterance.
            if(shortSpeechMs<SHORT_MIN_MS && shortQuietMs>=80){
                shortActive=false; shortSpeechMs=0; shortSpanMs=0; shortQuietMs=0;
                remember(level);
            }
        }
    }
    boolean ready(boolean hasPartial) { return ready(hasPartial,false); }
    boolean ready(boolean hasPartial,boolean fastTargetPartial) {
        // Preserve the ordinary build-10 timings. The added path only broadens
        // detection; finalized nonempty Vosk text is still required for deletion.
        boolean normalReady=hasPartial ? speechMs>=40 && quietMs>=QUIET_MS
            : speechMs>=80 && quietMs>=SHORT_FALLBACK_MS;
        boolean shortReady=shortActive && !shortTooLong && shortSpeechMs>=SHORT_MIN_MS
            && shortQuietMs>=((experimental||fastTargetPartial)?(hasPartial?200:240):(hasPartial?QUIET_MS:SHORT_FALLBACK_MS));
        return normalReady || shortReady;
    }
    void reset(){
        speechMs=0;quietMs=0;shortSpeechMs=0;shortQuietMs=0;shortSpanMs=0;
        shortActive=false;shortTooLong=false;shortRelease=0;
        // Keep idle noise history across utterances; capture session owns this object.
    }
    void resetInput(){
        reset(); historySize=0; historyCursor=0;
    }
}
