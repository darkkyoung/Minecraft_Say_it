package com.darkkyoung.sayit;

/** A short, conservative PCM silence gate; Vosk still validates and supplies the final words. */
final class SpeechEndpoint {
    static final int QUIET_MS=360;
    private int speechMs, quietMs;

    void update(float level,int frameMs) {
        if (level>=0.20f) speechMs=Math.min(120,speechMs+frameMs);
        if (level>0.10f) quietMs=0;
        else quietMs=Math.min(QUIET_MS,quietMs+frameMs);
    }
    boolean ready(boolean hasPartial) { return hasPartial && speechMs>=120 && quietMs>=QUIET_MS; }
    void reset() { speechMs=0; quietMs=0; }
}
