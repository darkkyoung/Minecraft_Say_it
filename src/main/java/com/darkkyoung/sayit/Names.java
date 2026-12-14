package com.darkkyoung.sayit;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;
import com.google.gson.JsonParser;

/** Resolve exact typed names separately from bounded Korean voice keyword matches. */
final class Names {
    static final String ITEM="item/";
    enum Sensitivity {
        LOW("낮음","정식 이름만 인식"), NORMAL("보통","이름·단어·유사 발음"), HIGH("높음","부분 문자열까지 넓게 인식");
        final String label, detail;
        Sensitivity(String label,String detail){this.label=label;this.detail=detail;}
    }
    private static final Set<String> FAMILIES=Set.of(
        "철","금","구리","석탄","레드스톤","청금석","에메랄드","다이아몬드","광석",
        "돌","흙","나무","참나무","가문비나무","자작나무","정글나무","아카시아나무",
        "짙은참나무","맹그로브나무","벚나무","창백한참나무","모래","유리","양털","콘크리트","잔디","횃불","상자","계단","울타리","문","판자","원목","화로","버튼","압력판","벽돌","슬래브","잎","나뭇잎","낙엽");
    private static final Set<String> NON_KEYWORDS=Set.of("키","큰","작은","있는","없는","왼쪽","오른쪽","위","아래","여기","저기","지금","뭐야","있네","없네","있어","없어","많네","많아","너무","별로","가자","아니","맞아","그래","돌아","철수","철학","처리");
    // Recognize these in speech without treating them as deletion commands.
    static final Set<String> NO_TARGET_WORDS=Set.of("블록","아몬드");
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
    private record Keyword(String key,Match match) {}
    private record Hit(Keyword keyword,int next) {}

    private final Map<String,String> byName=new TreeMap<>();
    private final Map<String,String> namesById=new TreeMap<>();
    private final Map<String,String> labels=new HashMap<>();
    private Map<Character,List<Keyword>> keywords;
    private Set<String> grammar, fragments;

    static String clean(String s) {
        return SPACES.matcher(Normalizer.normalize(s,Normalizer.Form.NFC)).replaceAll("").toLowerCase(Locale.ROOT);
    }
    void add(String id,String label) {
        String key=clean(label);
        namesById.put(id,key);
        if (!key.isEmpty()) {
            if(!id.startsWith(ITEM)) byName.merge(key,id,(a,b)->a.equals(b)?a:"");
            labels.putIfAbsent(key,SPACES.matcher(label.strip()).replaceAll(" "));
        }
        keywords=null;
    }
    String text(String s) {
        String id=s.contains(":")?s:"minecraft:"+s;
        return namesById.containsKey(id) ? id : byName.getOrDefault(clean(s),"");
    }
    Set<String> words() { initializeVoice(); return grammar; }
    Set<String> fragments() { initializeVoice(); return fragments; }
    Map<String,String> officialNames() { return Collections.unmodifiableMap(namesById); }
    static boolean category(String s) { return FAMILIES.contains(s); }
    static boolean validLabel(String s) {
        return !s.isEmpty() && s.length()<=MAX_LABEL && s.matches("[가-힣]+(?: [가-힣]+)*");
    }

    private static boolean noTargetKey(String key) {
        // A localized name can itself contain the ignored word with a particle
        // (e.g. 블록이 in 명령 블록이 실린 광산 수레).
        for(String word:NO_TARGET_WORDS) {
            if(key.equals(word) || (key.startsWith(word) && ENDINGS.contains(key.substring(word.length()))))
                return true;
        }
        return false;
    }

    private void initializeVoice() {
        if (keywords!=null) return;
        // Invert localized names for contains matching, with narrow gameplay exceptions.
        // The longest spoken key wins; shorter keys within that same spoken phrase do not fire.
        var targets=new TreeMap<String,SortedSet<String>>();
        var spoken=new TreeSet<String>();
        for(var entry:namesById.entrySet()) {
            String id=entry.getKey(), key=entry.getValue();
            if(key.isEmpty()) continue;
            if(KOREAN.matcher(key).matches()) spoken.add(key);
            for(String token:labels.get(key).split(" ")) {
                if(KOREAN.matcher(token).matches() && !NON_KEYWORDS.contains(token) && !ENDINGS.contains(token)
                    && (token.length()>=2 || token.equals(key) || FAMILIES.contains(token))) spoken.add(token);
            }
            // Every contiguous two-or-more-syllable fragment, including across spaces.
            // Single syllables are limited to real standalone names or explicit families.
            for(int i=0;i<key.length();i++) for(int j=i+2;j<=key.length();j++){
                String fragment=key.substring(i,j);
                if(!KOREAN.matcher(fragment).matches() || NON_KEYWORDS.contains(fragment) || ENDINGS.contains(fragment)) continue;
                targets.computeIfAbsent(fragment,k->new TreeSet<>()).add(id);
            }
        }
        spoken.addAll(FAMILIES);
        if(namesById.keySet().stream().anyMatch(id->id.startsWith(ITEM))) spoken.add("검");
        // Known standalone one-syllable labels and aliases also select all names containing them.
        for(String key:spoken) {
            var ids=targets.computeIfAbsent(key,k->new TreeSet<>());
            namesById.forEach((id,name)->{
                if(name.contains(key) || registryFamily(key,id)) ids.add(id);
            });
        }
        var entries=new TreeMap<String,Match>();
        targets.forEach((key,ids)->{
            if(key.equals("심층") || key.equals("심층암"))
                ids.removeIf(Names::isDeepslateOre);
            String label=labels.getOrDefault(key,key);
            if(!ids.isEmpty() && validLabel(label)) entries.put(key,new Match(label,List.copyOf(ids)));
        });
        // Preserve the old explicit stone alias if no localized name actually contains it.
        if(!entries.containsKey("돌블록") && namesById.containsKey("minecraft:stone")){
            entries.put("돌블록",new Match("돌",List.of("minecraft:stone")));
            spoken.add("돌블록");
        }
        // Short Korean words often have identical audible final consonants (흙/흑, 잎/입).
        // Expand pronunciation spellings only for real standalone names and explicit families.
        // Exact official names and existing fragments always win over approximate spellings.
        var pronunciation=new TreeMap<String,List<Match>>();
        for(String key:spoken){
            if(key.length()>3 || (!byName.containsKey(key) && !FAMILIES.contains(key))) continue;
            var original=entries.get(key);
            if(original==null) continue;
            for(String alias:pronunciationVariants(key)){
                if(entries.containsKey(alias) || NON_KEYWORDS.contains(alias) || ENDINGS.contains(alias)
                    || noTargetKey(alias)) continue;
                pronunciation.computeIfAbsent(alias,k->new ArrayList<>()).add(original);
            }
        }
        pronunciation.forEach((alias,candidates)->{
            var ids=new TreeSet<String>();
            candidates.forEach(m->ids.addAll(m.ids()));
            // Ambiguous sound selects the union instead of arbitrarily losing a target.
            String label=candidates.stream().map(Match::label).distinct().count()==1
                ? candidates.getFirst().label() : alias;
            entries.put(alias,new Match(label,List.copyOf(ids)));
            spoken.add(alias);
        });
        spoken.retainAll(entries.keySet());
        grammar=Collections.unmodifiableSet(spoken);
        var extra=new TreeSet<>(entries.keySet()); extra.removeAll(spoken);
        fragments=Collections.unmodifiableSet(extra);
        var index=new HashMap<Character,List<Keyword>>();
        for (var entry:entries.entrySet())
            index.computeIfAbsent(entry.getKey().charAt(0),k->new ArrayList<>()).add(new Keyword(entry.getKey(),entry.getValue()));

        index.values().forEach(list->list.sort(Comparator.comparingInt((Keyword k)->k.key.length()).reversed()));
        keywords=index;
    }

    // Unicode Hangul jongseong indexes grouped by approximate syllable-final sound.
    // Only the final syllable is changed; this is not general fuzzy edit distance.
    private static List<String> pronunciationVariants(String key) {
        int syllable=key.charAt(key.length()-1)-0xAC00;
        if(syllable<0 || syllable>=11172) return List.of();
        int tail=syllable%28;
        if(tail==0) return List.of();
        int[][] groups={
            {1,2,3,9,24},       // ㄱ, ㄲ, ㄳ, ㄺ, ㅋ
            {4,5,6},            // ㄴ, ㄵ, ㄶ
            {7,19,20,22,23,25,27}, // ㄷ, ㅅ, ㅆ, ㅈ, ㅊ, ㅌ, ㅎ
            {8,11,12,13,15},    // ㄹ, ㄼ, ㄽ, ㄾ, ㅀ
            {16,10},           // ㅁ, ㄻ
            {17,14,18,26},     // ㅂ, ㄿ, ㅄ, ㅍ
            {21}               // ㅇ
        };
        var aliases=new ArrayList<String>();
        for(int[] group:groups){
            if(java.util.Arrays.stream(group).noneMatch(x->x==tail)) continue;
            // Single syllables get all similar spellings; longer keys only the usual
            // neutralized final to avoid an unnecessarily large recognition grammar.
            for(int i=0;i<(key.length()==1?group.length:1);i++){
                int variant=group[i];
                if(variant!=tail) aliases.add(key.substring(0,key.length()-1)+(char)(0xAC00+syllable-tail+variant));
            }
            break;
        }
        return aliases;
    }

    private static boolean isDeepslateOre(String id) {
        String blockOrItem=id.startsWith(ITEM)?id.substring(ITEM.length()):id;
        return blockOrItem.startsWith("minecraft:deepslate_") && blockOrItem.endsWith("_ore");
    }

    // Common spoken names that need not occur verbatim in localized block names.
    private static boolean registryFamily(String key,String id) {
        if(id.startsWith(ITEM)) id=id.substring(ITEM.length());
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

    List<Match> voice(String json) { return voice(json,Sensitivity.HIGH); }

    private boolean accepts(Keyword keyword,Sensitivity sensitivity) {
        if(sensitivity==Sensitivity.HIGH) return true;
        if(noTargetKey(keyword.key)) return false;
        return sensitivity==Sensitivity.NORMAL ? grammar.contains(keyword.key) : labels.containsKey(keyword.key);
    }
    private Match selection(Keyword keyword,Sensitivity sensitivity) {
        if(sensitivity!=Sensitivity.LOW) return keyword.match;
        var ids=keyword.match.ids().stream().filter(id->keyword.key.equals(namesById.get(id))).toList();
        return ids.isEmpty()?null:new Match(keyword.match.label(),ids);
    }
    List<Match> voice(String json,Sensitivity sensitivity) {
        initializeVoice();
        var words=new ArrayList<String>();
        try {
            // Trust finalized text, not the decoder's separate word segmentation or scores.
            // A partial result has no text field and never causes permanent deletion.
            var obj=JsonParser.parseString(json).getAsJsonObject();
            if(!obj.has("text")) return List.of();
            var matcher=TOKEN.matcher(Normalizer.normalize(obj.get("text").getAsString(),Normalizer.Form.NFC));
            while(matcher.find()) words.add(matcher.group());
        } catch(RuntimeException invalid) { return List.of(); }

        var matches=new LinkedHashSet<Match>();
        for(int i=0;i<words.size() && matches.size()<MAX_GROUPS;) {
            Hit hit=null;
            String word=words.get(i);
            for(var keyword:keywords.getOrDefault(word.charAt(0),List.of())) {
                if(!accepts(keyword,sensitivity)) continue;
                hit=match(words,i,keyword);
                if(hit!=null) break;
            }
            if(hit!=null){
                var selected=selection(hit.keyword,sensitivity);
                if(selected!=null) matches.add(selected);
                i=hit.next;
                continue;
            }
            if(sensitivity!=Sensitivity.HIGH){i++;continue;}
            // Fused filler / imperfect spacing: accept known multi-syllable names inside a token.
            // Do not trigger one-syllable words (철 in 철수, 돌 in 돌아가자) or arbitrary
            // generated fragments inside unknown words. Longest match at each position wins.
            for(int offset=0;offset<word.length() && matches.size()<MAX_GROUPS;){
                Keyword found=null;
                for(var candidate:keywords.getOrDefault(word.charAt(offset),List.of())){
                    if(candidate.key.length()>=2 && grammar.contains(candidate.key)
                        && word.startsWith(candidate.key,offset)){found=candidate;break;}
                }
                if(found==null) offset++;
                else {
                    if(found.match!=null) matches.add(found.match);
                    offset+=found.key.length();
                }
            }
            i++;
        }
        return List.copyOf(matches);
    }

    private static Hit match(List<String> words,int start,Keyword keyword) {
        int offset=0;
        for(int i=start;i<words.size();i++){
            String word=words.get(i);
            int length=Math.min(word.length(),keyword.key.length()-offset);
            if(!keyword.key.regionMatches(offset,word,0,length)) return null;
            offset+=length;
            if(offset==keyword.key.length()){
                String rest=word.substring(length);
                if(!rest.isEmpty() && !ENDINGS.contains(rest)) return null;
                return new Hit(keyword,i+1);
            }
        }
        return null;
    }
}
