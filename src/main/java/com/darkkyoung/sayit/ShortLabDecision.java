package com.darkkyoung.sayit;

import com.google.gson.JsonParser;
import java.util.*;

/** Read one finalized word. LiveShortDecision applies a separate, more conservative policy. */
final class ShortLabDecision {
    static final Set<String> TARGETS=Set.of("돌","문","물","눈","흙","철","금","잎");
    static final Set<String> VOCABULARY;
    static {
        var words=new TreeSet<>(TARGETS);
        words.addAll(List.of("돈","톨","둘","덜","분","몸","먼","온","운","넌","눌","늘","누","울","뭘","묻","군","은","근",
                "흑","국","후","틀","털","칠","전","급","굼","검","김","힘","입","잇","일","이","빛","말","불","풀",
                "네","어","음","아","안","왜","뭐","쪽","뒤","원","각","거","몰","멍","논","놀","널","들","달","독","동","무","몬","뮬","[unk]"));
        VOCABULARY=Set.copyOf(words);
    }

    record Reading(String word,double confidence,boolean accepted) {
        String display(){
            if(word.isBlank())return "미인식";
            return word+" "+Math.round(confidence*100)+"%"+(accepted?"":" 보류");
        }
    }

    static Reading read(String json) {
        try{
            var object=JsonParser.parseString(json).getAsJsonObject();
            String text=object.get("text").getAsString().strip();
            var words=object.getAsJsonArray("result");
            if(words==null||words.size()!=1)return new Reading(text,0,false);
            var word=words.get(0).getAsJsonObject();
            String token=word.get("word").getAsString();
            double confidence=word.get("conf").getAsDouble();
            if(!Double.isFinite(confidence)||confidence<0||confidence>1)return new Reading(text,0,false);
            String canonical=VoiceLabDecision.canonical(text);
            return new Reading(canonical,confidence,text.equals(token)&&TARGETS.contains(canonical)&&confidence>=.80);
        }catch(RuntimeException ex){return new Reading("",0,false);}
    }
}
