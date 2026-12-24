package com.darkkyoung.sayit;

import java.nio.file.*;
import java.util.*;
import javax.sound.sampled.AudioSystem;

/** Private/offline replay of the exact production LIVE path; no deletion,
 * upload, synthetic reference labels, or Minecraft world. */
public final class LivePcmReplay {
    public static void main(String[] args)throws Exception{
        if(args.length!=3)throw new IllegalArgumentException("Usage: <voice-lab-dir> <16kHz-mono-PCM.wav> <hybrid|vosk>");
        Path root=Path.of(args[0]).toAbsolutePath(),wav=Path.of(args[1]).toAbsolutePath();
        if(!Set.of("hybrid","vosk").contains(args[2]))throw new IllegalArgumentException("hybrid or vosk required");
        var names=VoiceBenchmark.dictionary(root);
        var hybrid=args[2].equals("hybrid");
        try(var sound=AudioSystem.getAudioInputStream(wav.toFile());
            var speech=new KoreanSpeech(root.resolve("models"),names.words(),names.fragments());
            var assist=hybrid?SenseVoiceAssist.open(root.resolve("models"),()->true):null){
            var fmt=sound.getFormat();
            if(fmt.getSampleRate()!=16000||fmt.getSampleSizeInBits()!=16||fmt.getChannels()!=1
                    ||fmt.isBigEndian()||!fmt.getEncoding().equals(javax.sound.sampled.AudioFormat.Encoding.PCM_SIGNED))
                throw new IllegalArgumentException("Expected little-endian 16kHz mono signed PCM WAV");
            speech.prepareShortLab();
            if(assist!=null)assist.transcribeSpeech(new float[16000]); // warm native inference before measuring
            var pipeline=new LiveSpeechPipeline(speech,assist,names,true,
                e->{throw new IllegalStateException("Short decoder failed",e);},
                e->{throw new IllegalStateException("Assist failed",e);});
            byte[] frame=new byte[1280];
            long bytes=0,compute=0;int finalCount=0,narrowCalls=0,assistCalls=0;
            for(int n;(n=sound.readNBytes(frame,0,frame.length))>0;){
                long start=System.nanoTime();
                var result=pipeline.accept(frame,n,()->true);
                compute+=System.nanoTime()-start;bytes+=n;
                if(!result.complete())continue;
                finalCount++;if(result.narrowNanos()>0)narrowCalls++;if(result.assistNanos()>0)assistCalls++;
                var row=new LinkedHashMap<String,Object>();
                row.put("end_ms",bytes/32.0);row.put("result",result);
                System.out.println(new com.google.gson.GsonBuilder().disableHtmlEscaping().create().toJson(row));
            }
            System.out.println("LIVE_REPLAY audio_ms="+bytes/32.0+" finals="+finalCount+" narrow="+narrowCalls
                +" assist="+assistCalls+" processing_wall_ms="+compute/1e6);
        }
    }
}
