package com.darkkyoung.sayit;

import java.util.*;
import com.google.gson.Gson;

/** Experimental conservative short-word policy. No game/network side effects. */
final class VoiceLabDecision {
    static final Set<String> SHORT=Set.of("돌","문","물","눈","흙","철","금","잎","검","활","책","실","풀","불","꿀","빛");
    static List<Names.Match> match(Names dict,String text) {
        return dict.voice(new Gson().toJson(Map.of("text",text)));
    }
    static String canonical(String word) { return word.equals("흑")?"흙":word.equals("입")?"잎":word; }
    static boolean needsSecond(String raw,List<Names.Match> primary) {
        return primary.isEmpty() || SHORT.contains(canonical(raw.strip()));
    }
    static List<Names.Match> decide(Names dict,String raw,List<Names.Match> primary,String second) {
        String candidate=canonical(second.strip()), original=canonical(raw.strip());
        if(!SHORT.contains(candidate))return primary; // no forced nearest-neighbor match
        var other=match(dict,candidate);
        if(other.isEmpty())return primary;
        if(primary.isEmpty())return other;
        // Never select another destructive target when two recognizers disagree.
        if(SHORT.contains(original) && !candidate.equals(original))return List.of();
        return primary;
    }
}
