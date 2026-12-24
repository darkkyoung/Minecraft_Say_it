package com.darkkyoung.sayit;

import com.google.gson.JsonParser;

/** Confidence values are decoder heuristics, not calibrated probabilities.
 * Never turn an already-matched word into a different deletion command. */
final class LiveShortConsensus {
    private static final double STRONG=.88, PRIMARY=.78, AGREEMENT=.60, BROAD_HINT=.40;
    static String canonical(String text){return VoiceLabDecision.canonical(text.strip());}
    static boolean single(String text){return text.strip().matches("[가-힣]");}
    static boolean shortHint(String partial){return partial.isBlank()||single(partial);}
    static double confidence(String json){
        try{
            var obj=JsonParser.parseString(json).getAsJsonObject();
            var words=obj.getAsJsonArray("result");
            if(words==null||words.size()!=1)return 0;
            var word=words.get(0).getAsJsonObject();
            if(!obj.get("text").getAsString().strip().equals(word.get("word").getAsString()))return 0;
            double c=word.get("conf").getAsDouble();
            return Double.isFinite(c)&&c>=0&&c<=1?c:0;
        }catch(RuntimeException ex){return 0;}
    }
    static boolean needsNarrow(String raw,double confidence){
        return (raw.isBlank()||single(raw))&&
            (confidence<STRONG||LiveShortDecision.target(raw));
    }
    static boolean narrowAgrees(String raw,double confidence,ShortLabDecision.Reading narrow){
        return single(raw)&&canonical(raw).equals(canonical(narrow.word()))&&narrow.confidence()>=AGREEMENT&&confidence>=BROAD_HINT;
    }
    static boolean needsAssist(String raw,boolean matched,double confidence,ShortLabDecision.Reading narrow){
        if(!(raw.isBlank()||single(raw)))return false;
        if(matched&&(confidence>=PRIMARY||narrowAgrees(raw,confidence,narrow)))return false;
        return true;
    }
    enum Action { KEEP, HOLD, RECOVER }
    record Decision(Action action,String word){}
    static final ShortLabDecision.Reading NONE=new ShortLabDecision.Reading("",0,false);
    private static Decision keep(){return new Decision(Action.KEEP,"");}
    private static Decision hold(){return new Decision(Action.HOLD,"");}
    private static Decision recover(String word){return new Decision(Action.RECOVER,word);}
    static Decision decide(String raw,String partial,boolean matched,double confidence,
                           ShortLabDecision.Reading narrow,String assist){
        if(!(raw.isBlank()||single(raw)))return keep(); // compound/ordinary speech unchanged
        String broad=canonical(raw), other=canonical(narrow.word()), independent=canonical(assist), hint=canonical(partial);
        boolean narrowTarget=LiveShortDecision.target(other);
        boolean independentTarget=LiveShortDecision.target(independent);
        if(matched){
            if(narrowTarget&&!broad.equals(other)&&narrow.confidence()>=STRONG)return hold();
            if(confidence>=PRIMARY||narrowAgrees(raw,confidence,narrow))return keep();
            // An independent exact word can corroborate a low-confidence result.
            // It cannot redirect an already accepted different block/item.
            if(single(raw)&&broad.equals(independent))return keep();
            return hold();
        }
        // Retain the original conservative near-neighbor/partial recovery.
        if(LiveShortDecision.decide(raw,partial,false,narrow)==LiveShortDecision.Action.RECOVER)
            return recover(other);
        // Two acoustic models must agree on the exact target when the broad
        // decoder failed. A conflicting target partial vetoes recovery.
        if(narrowTarget&&independentTarget&&other.equals(independent)&&narrow.confidence()>=AGREEMENT
                &&(!LiveShortDecision.target(hint)||hint.equals(other))
                &&(!LiveShortDecision.target(broad)||broad.equals(other)))return recover(other);
        return hold();
    }
}
