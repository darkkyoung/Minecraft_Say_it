package com.darkkyoung.sayit;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;
import com.google.gson.JsonParser;

/** Resolve exact typed names separately from bounded Korean voice keyword matches. */
final class Names {
    private static final Set<String> FAMILIES=Set.of(
        "철","금","구리","석탄","레드스톤","청금석","에메랄드","다이아몬드","광석",
        "돌","흙","나무","참나무","가문비나무","자작나무","정글나무","아카시아나무",
        "짙은참나무","맹그로브나무","벚나무","창백한참나무","모래","유리","양털","콘크리트","잔디","횃불","상자","계단","울타리","문","판자","원목","화로","버튼","압력판","벽돌","슬래브","잎","나뭇잎","낙엽");
    private static final Set<String> NON_KEYWORDS=Set.of("키","큰","작은","있는","없는","깎은","가공된","왼쪽","오른쪽","위","아래","블록");
    static final Set<String> ENDINGS=Set.of("이","가","은","는","을","를","이랑","랑","하고","과","와",
        "도","만","에","에서","에도","으로","로","부터","까지","보다","이나","나","이든","든",
        "인데","이다","이야","입니다","이네","이구나","이었어","이었다","야","네","뿐");
    private static final Pattern KOREAN=Pattern.compile("[가-힣]{1,40}");
    private static final Pattern SPACES=Pattern.compile("[\\p{Z}\\s]+");
    private static final Pattern TOKEN=Pattern.compile("[\\p{L}\\p{N}]+");
    static final int MAX_GROUPS=8, MAX_IDS=2048, MAX_LABEL=64, MAX_PAYLOAD_BYTES=28_000;

    record Match(String label,List<String> ids) {
        Match { ids=List.copyOf(ids); }
        int packetBytes() { return 7+3*label.length()+ids.stream().mapToInt(id->2+id.length()).sum(); }
    }
    private record Word(String term,double confidence) {}
    private record Keyword(String key,Match match) {}
    private record Hit(Keyword keyword,int next,double confidence) {}

    private final Map<String,String> byName=new TreeMap<>();
    private final Map<String,String> namesById=new TreeMap<>();
    private final Map<String,String> labels=new HashMap<>();
    private Map<Character,List<Keyword>> keywords;
    private Set<String> grammar;

    static String clean(String s) {
        return SPACES.matcher(Normalizer.normalize(s,Normalizer.Form.NFC)).replaceAll("").toLowerCase(Locale.ROOT);
    }
    void add(String id,String label) {
        String key=clean(label);
        namesById.put(id,key);
        if (!key.isEmpty()) {
            byName.merge(key,id,(a,b)->a.equals(b)?a:"");
            labels.putIfAbsent(key,SPACES.matcher(label.strip()).replaceAll(" "));
        }
        keywords=null;
    }
    String text(String s) {
        String id=s.contains(":")?s:"minecraft:"+s;
        return namesById.containsKey(id) ? id : byName.getOrDefault(clean(s),"");
    }
    Set<String> words() { initializeVoice(); return grammar; }
    static boolean category(String s) { return FAMILIES.contains(s); }
    static boolean validLabel(String s) {
        return !s.isEmpty() && s.length()<=MAX_LABEL && s.matches("[가-힣]+(?: [가-힣]+)*");
    }

    private void initializeVoice() {
        if (keywords!=null) return;
        var entries=new TreeMap<String,Match>();
        // Identical Korean names can legitimately describe multiple registry IDs (wall/floor variants).
        var exact=new TreeMap<String,List<String>>();
        namesById.forEach((id,key)->{
            if (KOREAN.matcher(key).matches() && validLabel(labels.get(key)))
                exact.computeIfAbsent(key,k->new ArrayList<>()).add(id);
        });
        exact.forEach((key,ids)->entries.put(key,new Match(labels.get(key),ids)));
        // Generate reusable whole-word keywords from official names, not arbitrary syllable substrings.
        var families=new TreeSet<>(FAMILIES);
        for (String label:labels.values()) {
            String[] tokens=label.split(" ");
            for (int i=0;i<tokens.length;i++) {
                String token=tokens[i];
                if(token.length()>=2 && KOREAN.matcher(token).matches() && !NON_KEYWORDS.contains(token))
                    families.add(token);
            }
        }
        for (String key:families) {
            if (entries.containsKey(key) && !FAMILIES.contains(key)) continue;
            var ids=namesById.entrySet().stream().filter(e->e.getValue().contains(key) || registryFamily(key,e.getKey())).map(Map.Entry::getKey).toList();
            if (!ids.isEmpty()) entries.put(key,new Match(labels.getOrDefault(key,key),ids));
        }
        // A familiar explicit command remains narrower than the generic keyword.
        if (!entries.containsKey("돌블록") && namesById.containsKey("minecraft:stone"))
            entries.put("돌블록",new Match("돌",List.of("minecraft:stone")));
        var index=new HashMap<Character,List<Keyword>>();
        for (var entry:entries.entrySet())
            index.computeIfAbsent(entry.getKey().charAt(0),k->new ArrayList<>()).add(new Keyword(entry.getKey(),entry.getValue()));
        index.values().forEach(list->list.sort(Comparator.comparingInt((Keyword k)->k.key.length()).reversed()));
        grammar=Collections.unmodifiableSet(entries.navigableKeySet());
        keywords=index;
    }

    // Common spoken names that need not occur verbatim in localized block names.
    private static boolean registryFamily(String key,String id) {
        if (!id.startsWith("minecraft:")) return false;
        String path=id.substring("minecraft:".length());
        return switch(key) {
            case "잎","나뭇잎","낙엽" -> path.endsWith("_leaves") || path.equals("leaf_litter");
            case "잔디" -> path.equals("grass_block") || path.equals("short_grass") || path.equals("tall_grass");
            case "횃불" -> path.equals("torch") || path.endsWith("_torch");
            case "상자" -> path.equals("chest") || path.endsWith("_chest") || path.endsWith("shulker_box");
            default -> false;
        };
    }

    List<Match> voice(String json) {
        initializeVoice();
        List<Word> words=new ArrayList<>();
        try {
            var obj=JsonParser.parseString(json).getAsJsonObject();
            if (obj.get("text").getAsString().isBlank() || !obj.has("result")) return List.of();
            for (var token:obj.getAsJsonArray("result")) {
                var word=token.getAsJsonObject();
                double conf=word.get("conf").getAsDouble();
                String term=Normalizer.normalize(word.get("word").getAsString(),Normalizer.Form.NFC);
                var matcher=TOKEN.matcher(term);
                if (matcher.matches() && Double.isFinite(conf)) words.add(new Word(term,conf));
                else words.add(new Word("?",0)); // Unknown words cannot bridge a compound keyword.
            }
        } catch (RuntimeException invalid) { return List.of(); }

        var matches=new LinkedHashSet<Match>();
        int total=0, packetBytes=1;
        for (int i=0;i<words.size() && matches.size()<MAX_GROUPS;) {
            Hit hit=null;
            for (var keyword:keywords.getOrDefault(words.get(i).term.charAt(0),List.of())) {
                hit=match(words,i,keyword);
                if (hit!=null) break; // A longer name blocks its overlapping shorter names, even at low confidence.
            }
            if (hit==null) { i++; continue; }
            i=hit.next;
            var match=hit.keyword.match;
            double threshold=hit.keyword.key.length()==1 ? 0.80 : 0.76;
            if (hit.confidence>=threshold && total+match.ids.size()<=MAX_IDS
                    && packetBytes+match.packetBytes()<=MAX_PAYLOAD_BYTES && matches.add(match)) {
                total+=match.ids.size();
                packetBytes+=match.packetBytes();
            }
        }
        return List.copyOf(matches);
    }

    private static Hit match(List<Word> words,int start,Keyword keyword) {
        int offset=0;
        double confidence=1;
        for (int i=start;i<words.size();i++) {
            var word=words.get(i);
            int length=Math.min(word.term.length(),keyword.key.length()-offset);
            if (!keyword.key.regionMatches(offset,word.term,0,length)) return null;
            offset+=length;
            confidence=Math.min(confidence,word.confidence);
            if (offset==keyword.key.length()) {
                String rest=word.term.substring(length);
                if (!rest.isEmpty() && !ENDINGS.contains(rest)) return null;
                return new Hit(keyword,i+1,confidence);
            }
        }
        return null;
    }
}
