package com.darkkyoung.sayit;

/** A short, conservative PCM silence gate; Vosk still validates and supplies the final words. */
final class SpeechEndpoint {
    static final int QUIET_MS=360, SHORT_FALLBACK_MS=520;
    private int speechMs, quietMs;

    void update(float level,int frameMs) {
        if (level>=0.20f) speechMs=Math.min(80,speechMs+frameMs);
        if (level>0.10f) quietMs=0;
        else quietMs=Math.min(SHORT_FALLBACK_MS,quietMs+frameMs);
    }
    boolean ready(boolean hasPartial) {
        // Very short utterances may never produce an intermediate token. Give the decoder
        // a chance to finalize after silence rather than requiring partial text first.
        return hasPartial ? speechMs>=40 && quietMs>=QUIET_MS
            : speechMs>=80 && quietMs>=SHORT_FALLBACK_MS;
    }
    void reset() { speechMs=0; quietMs=0; }
}
