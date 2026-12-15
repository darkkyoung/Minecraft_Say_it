package com.darkkyoung.sayit;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import javax.sound.sampled.AudioSystem;

/** Replays PCM through the actual Vosk decoder, dictionary, endpoint and SenseVoice clipper.
 *  This tool never instantiates a Minecraft world or sends a deletion packet. */
public final class VoiceBenchmark {
    record Clip(String file,String spoken,String expected,String category,String variant,String source,double end_ms){}
    record Row(String engine,String file,String source,String category,String spoken,String expected,String raw,
               int expected_ids,int actual_ids,String outcome,double decision_ms,double cpu_ms){}
    record Zip(String engine,String file,String raw,double cpu_ms,double endpoint_ms){}
    record Result(Set<String> ids,String raw,double endpoint,double cpu){}
    static final Gson GSON=new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    static Set<String> ids(List<Names.Match> matches) {
        var ids=new TreeSet<String>();
        for(var m:matches)ids.addAll(m.ids());
        return ids;
    }
    static Names dictionary(Path root)throws Exception{
        var n=new Names();
        var lang=JsonParser.parseString(Files.readString(root.resolve("ko_kr.json"))).getAsJsonObject();
        for(var e:lang.entrySet()){
            String key=e.getKey();
            if(key.startsWith("block.minecraft.")){
                String path=key.substring("block.minecraft.".length());
                if(path.matches("[a-z0-9_]+") && !path.equals("air")) n.add("minecraft:"+path,e.getValue().getAsString());
            }else if(key.startsWith("item.minecraft.")){
                String path=key.substring("item.minecraft.".length());
                if(path.matches("[a-z0-9_]+") && !path.equals("air")) n.add(Names.ITEM+"minecraft:"+path,e.getValue().getAsString());
            }
        }
        return n;
    }
    static Result replay(KoreanSpeech speech,SenseVoiceAssist assist,Names names,byte[] pcm,Clip clip,String engine) {
        boolean exp=engine.equals("fast-hybrid"), hybrid=!engine.equals("vosk");
        var endpoint=new SpeechEndpoint(exp); var shortAudio=new ShortSpeechAudio();
        speech.reset();
        int counter=0; boolean hasPartial=false;
        var all=new TreeSet<String>(); var raw=new ArrayList<String>();
        double decision=Double.NaN, cpu=0;
        for(int offset=0;offset<pcm.length;offset+=1280){
            byte[] frame=Arrays.copyOfRange(pcm,offset,Math.min(pcm.length,offset+1280));
            long begin=System.nanoTime();
            endpoint.update(frame,frame.length,AudioMeter.level(frame,frame.length));
            if(hybrid)shortAudio.accept(frame,frame.length);
            String json=speech.accept(frame,frame.length);
            if(json==null && ++counter%2==0)hasPartial=!Microphone.readText(speech.partial(),"partial").isBlank();
            if(json==null && endpoint.ready(hasPartial))json=speech.finish();
            if(json!=null){
                String heard=Microphone.readText(json,"text");
                var primary=names.voice(json);
                var matched=primary;
                if(hybrid && (exp?VoiceLabDecision.needsSecond(heard,primary):primary.isEmpty())){
                    float[] sound=shortAudio.clip();
                    if(sound!=null){
                        if(exp){
                            String second=assist.transcribeSpeech(sound);
                            matched=VoiceLabDecision.decide(names,heard,primary,second);
                            if(!second.isBlank())heard+=" | "+second;
                        }else{
                            String second=assist.transcribe(sound);
                            if(!second.isBlank()){matched=VoiceLabDecision.match(names,"흙");heard+=" | "+second;}
                        }
                    }
                }
                if(!heard.isBlank())raw.add(heard);
                if(!matched.isEmpty()){
                    all.addAll(ids(matched));
                    decision=(offset+frame.length)/32.0-clip.end_ms()+(System.nanoTime()-begin)/1e6;
                }
                shortAudio.reset();endpoint.reset();hasPartial=false;
            }
            cpu+=(System.nanoTime()-begin)/1e6;
        }
        return new Result(all,String.join(" / ",raw),decision,cpu);
    }
    static Row evaluate(String engine,Names names,Clip clip,Result result){
        var expected=ids(VoiceLabDecision.match(names,clip.expected()));
        String outcome;
        if(!clip.expected().isEmpty() && expected.isEmpty())outcome="unsupported-gold";
        else if(expected.equals(result.ids()))outcome=expected.isEmpty()?"true-negative":"correct";
        else if(result.ids().isEmpty())outcome="miss";
        else if(!expected.containsAll(result.ids()))outcome="wrong-target";
        else outcome="partial";
        return new Row(engine,clip.file(),clip.source(),clip.category(),clip.spoken(),clip.expected(),result.raw(),
            expected.size(),result.ids().size(),outcome,Double.isFinite(result.endpoint())?result.endpoint():-999,result.cpu());
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]).toAbsolutePath(),config=root.resolve("models");
        var names=dictionary(root);
        var clips=GSON.fromJson(Files.readString(root.resolve("samples.json")),Clip[].class);
        var rows=new ArrayList<Row>();
        try(var speech=new KoreanSpeech(config,names.words(),names.fragments());
            var assist=SenseVoiceAssist.open(config,()->true)){
            // Warm both recognizers with a real fixture, then reset for each measurement.
            byte[] warm;
            try(var wav=AudioSystem.getAudioInputStream(root.resolve(clips[0].file()).toFile())){warm=wav.readAllBytes();}
            replay(speech,assist,names,warm,clips[0],"fast-hybrid");
            for(var clip:clips){
                byte[] pcm;
                try(var wav=AudioSystem.getAudioInputStream(root.resolve(clip.file()).toFile())){pcm=wav.readAllBytes();}
                for(String engine:List.of("vosk","hybrid","fast-hybrid"))
                    rows.add(evaluate(engine,names,clip,replay(speech,assist,names,pcm,clip,engine)));
            }
        }
        if(Files.exists(root.resolve("zipformer.json"))){
            var lookup=new HashMap<String,Clip>();
            for(var clip:clips)lookup.put(clip.file(),clip);
            for(var z:GSON.fromJson(Files.readString(root.resolve("zipformer.json")),Zip[].class)){
                var selected=ids(VoiceLabDecision.match(names,z.raw()));
                rows.add(evaluate(z.engine(),names,lookup.get(z.file()),new Result(selected,z.raw(),z.endpoint_ms(),z.cpu_ms())));
            }
        }
        Files.writeString(root.resolve("report.json"),GSON.toJson(rows));
        for(String engine:rows.stream().map(Row::engine).distinct().toList())
          for(String source:rows.stream().map(Row::source).distinct().toList()){
            var r=rows.stream().filter(x->x.engine().equals(engine)&&x.source().equals(source)).toList();
            long total=r.stream().filter(x->x.category().equals("short")&&!x.outcome().equals("unsupported-gold")).count();
            long good=r.stream().filter(x->x.category().equals("short")&&x.outcome().equals("correct")).count();
            long wrong=r.stream().filter(x->x.outcome().equals("wrong-target")).count();
            var lat=r.stream().filter(x->x.outcome().equals("correct")&&x.decision_ms()!=-999).mapToDouble(Row::decision_ms).sorted().toArray();
            double p95=lat.length==0?-1:lat[(int)Math.ceil(lat.length*.95)-1];
            System.out.printf(Locale.ROOT,"VOICE-LAB %s/%s short=%d/%d wrong=%d/%d p95-decision-ms=%.1f mean-cpu-ms=%.1f%n",
                engine,source,good,total,wrong,r.size(),p95,r.stream().mapToDouble(Row::cpu_ms).average().orElse(0));
        }
    }
}
