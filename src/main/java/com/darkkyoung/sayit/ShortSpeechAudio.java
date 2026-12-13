package com.darkkyoung.sayit;

/** Keeps only recent in-memory PCM. A click, a long phrase or ambient silence cannot arm the assist. */
final class ShortSpeechAudio {
    private static final int BYTES_PER_MS=32, WINDOW=10*BYTES_PER_MS;
    private static final int MIN_VOICE=50*BYTES_PER_MS, MAX_SPAN=640*BYTES_PER_MS;
    private static final int CONTEXT=120*BYTES_PER_MS;
    private static final float VOICE_LEVEL=0.13f;
    private final byte[] ring=new byte[2048*BYTES_PER_MS];
    private long position, first=-1, last;
    private int voiced;

    void accept(byte[] pcm,int size) {
        for(int offset=0;offset+1<size;offset+=WINDOW) {
            int length=Math.min(size-offset,WINDOW)&~1;
            if(AudioMeter.level(pcm,offset,length)>=VOICE_LEVEL) {
                if(first<0) first=position;
                last=position+length;
                voiced=Math.min(MIN_VOICE,voiced+length);
            }
            int dest=(int)(position%ring.length);
            int direct=Math.min(length,ring.length-dest);
            System.arraycopy(pcm,offset,ring,dest,direct);
            if(direct<length) System.arraycopy(pcm,offset+direct,ring,0,length-direct);
            position+=length;
        }
    }

    float[] clip() {
        if(first<0 || voiced<MIN_VOICE || last-first>MAX_SPAN) return null;
        long start=Math.max(0,first-CONTEXT), end=Math.min(last+CONTEXT,position);
        if(position-start>ring.length) return null;
        var samples=new float[(int)(end-start)/2];
        for(int i=0;i<samples.length;i++) {
            int index=(int)((start+2L*i)%ring.length);
            samples[i]=(short)((ring[index]&255)|(ring[index+1]<<8))/32768f;
        }
        return samples;
    }

    void reset() { position=0; first=-1; last=0; voiced=0; }
}
