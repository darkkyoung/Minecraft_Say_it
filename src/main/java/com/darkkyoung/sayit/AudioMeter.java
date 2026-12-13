package com.darkkyoung.sayit;

/** Input loudness (not speaker volume), normalized from signed little-endian PCM RMS. */
final class AudioMeter {
    private AudioMeter() {}
    static float level(byte[] pcm,int size) {
        return level(pcm,0,size);
    }
    static float level(byte[] pcm,int offset,int size) {
        int samples=Math.min(pcm.length-offset,Math.max(0,size))/2;
        if(samples==0)return 0;
        double sum=0;
        for(int i=0;i<samples;i++){
            short v=(short)((pcm[offset+2*i]&255)|(pcm[offset+2*i+1]<<8));
            double a=v/32768.0;
            sum+=a*a;
        }
        double rms=Math.sqrt(sum/samples);
        if(rms==0)return 0;
        double db=20*Math.log10(rms);
        return (float)Math.max(0,Math.min(1,(db+55)/47));
    }
    static int bars(float level,int count){
        return Math.max(0,Math.min(count,Math.round(level*count)));
    }
}
