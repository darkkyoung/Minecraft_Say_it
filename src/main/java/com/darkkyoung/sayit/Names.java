package com.darkkyoung.sayit;

import java.text.Normalizer;
import java.util.*;
import com.google.gson.JsonParser;

/** No substring or fuzzy matching for permanent edits. Ambiguous names fail closed. */
final class Names {
    private final Map<String,String> byName = new TreeMap<>();
    private final Set<String> ids = new HashSet<>();

    static String clean(String s) {
        return Normalizer.normalize(s,Normalizer.Form.NFC).replaceAll("[\\p{Z}\\s]+","").toLowerCase(Locale.ROOT);
    }
    void add(String id,String label) {
        ids.add(id);
        String key=clean(label);
        if (!key.isEmpty()) byName.merge(key,id,(a,b)->a.equals(b)?a:"");
    }
    String text(String s) {
        String id=s.contains(":")?s:"minecraft:"+s;
        return ids.contains(id) ? id : byName.getOrDefault(clean(s),"");
    }
    Set<String> words() {
        var names=new TreeSet<String>();
        byName.forEach((word,id)->{
            if (!id.isEmpty() && word.matches("[가-힣]{1,40}")) names.add(word);
        });
        return names;
    }
    String voice(String json) {
        var obj=JsonParser.parseString(json).getAsJsonObject();
        if (!obj.has("text") || !obj.has("result")) return "";
        String word=clean(obj.get("text").getAsString());
        if (word.endsWith("삭제")) word=word.substring(0,word.length()-2);
        if (word.equals("돌블록") && !byName.containsKey(word)) word="돌";
        var tokens=obj.getAsJsonArray("result");
        if (word.isEmpty() || tokens.isEmpty()) return "";
        for (var token:tokens) {
            double conf=token.getAsJsonObject().get("conf").getAsDouble();
            if (!Double.isFinite(conf) || conf < (word.length()==1 ? 0.90 : 0.76)) return "";
        }
        return byName.getOrDefault(word,"");
    }
}
