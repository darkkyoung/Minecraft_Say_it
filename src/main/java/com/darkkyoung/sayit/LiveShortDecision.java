package com.darkkyoung.sayit;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Guard the destructive live path. Scores are heuristics, not calibrated probabilities. */
final class LiveShortDecision {
    private static final double AGREEMENT_THRESHOLD=.95, CONFUSION_THRESHOLD=.98;
    // Exact, bounded confusions only; never substring-match conversational words.
    private static final Map<String,Set<String>> CONFUSIONS=Map.of(
        "돌",Set.of("돈","톨","둘","덜","달","독","동"),
        "문",Set.of("분","몸","먼","온","운"),
        "물",Set.of("울","뭘","묻","불","풀","몰"),
        "눈",Set.of("눌","늘","넌","누","논","놀"),
        "흙",Set.of("흑"),
        "철",Set.of("틀","털","칠"),
        "금",Set.of("급","굼","검","김"),
        "잎",Set.of("입","잇"));

    enum Action { KEEP, RECOVER, REJECT }

    static boolean target(String text) {
        return ShortLabDecision.TARGETS.contains(VoiceLabDecision.canonical(text.strip()));
    }

    static boolean needsSecond(String raw, String partial, List<Names.Match> primary) {
        if (target(raw)) return true;
        if (!primary.isEmpty()) return false;
        if (raw.isBlank()) return target(partial);
        return CONFUSIONS.values().stream().anyMatch(words->words.contains(raw.strip()));
    }

    private static boolean neighbor(String text) {
        return CONFUSIONS.values().stream().anyMatch(words->words.contains(text.strip()));
    }

    // A constrained grammar can emit 1.0 for a wrong word. Never skip the independent
    // acoustic model just because either Vosk decoder reports high confidence.
    static boolean verify(String raw,String partial,ShortLabDecision.Reading narrow,boolean matched,double confidence) {
        return target(raw)||target(partial)||target(narrow.word())||neighbor(raw)
                || !matched || confidence<.78;
    }

    /** Exact independent confirmation or conservative abstention; never fuzzy-match a second model. */
    static String select(String raw,String partial,boolean matched,double confidence,
                         ShortLabDecision.Reading narrow,String second,boolean independentAvailable) {
        if(matched && soil(raw)) return "흙";
        String broad=VoiceLabDecision.canonical(raw.strip());
        String other=VoiceLabDecision.canonical(narrow.word().strip());
        String independent=VoiceLabDecision.canonical(second.strip());
        boolean reliableNarrow=narrow.confidence()>=.60;
        boolean narrowTarget=target(other)&&reliableNarrow;
        boolean broadTarget=target(broad);
        boolean agree=broad.equals(other)&&reliableNarrow&&confidence>=.40;
        if(independentAvailable && independent.matches("[가-힣]+(?: [가-힣]+)*")) {
            if(target(independent) && narrowTarget && independent.equals(other)) {
                // Two acoustically different models agree; can correct even a high-confidence
                // wrong broad single-syllable match, provided this is the bounded short-word path.
                return independent.equals(broad)&&matched?raw:independent;
            }
            if(matched && broad.equals(independent)) return raw;
            // Independent Korean speech contradicts the proposed deletion. Don't erase the
            // competing word merely because Vosk's constrained grammar is confident.
            if(broadTarget || narrowTarget || target(independent)) return "";
        }
        // No usable independent speech (offline, unsupported platform, timeout, non-Korean).
        // Preserve strong original matches, but do not choose between conflicting target decodes.
        if(matched) {
            if(narrowTarget && !broad.equals(other) && narrow.confidence()>=.88)return "";
            return confidence>=.78||agree?raw:"";
        }
        // A single recognizer cannot recover a competing word from a blank input.
        return decide(raw,partial,false,narrow)==Action.RECOVER?other:"";
    }

    /** Only called for a <=650ms, 2–3 syllable single token; preserve ordinary words
     * unless the narrow and independent models agree it was a different single syllable. */
    static String selectBriefFragment(String raw,boolean matched,ShortLabDecision.Reading narrow,
                                      String second,boolean independentAvailable) {
        String other=VoiceLabDecision.canonical(narrow.word().strip());
        String independent=VoiceLabDecision.canonical(second.strip());
        if(independentAvailable && independent.matches("[가-힣]")){
            if(other.equals(independent)&&narrow.confidence()>=.60)
                return target(independent)?independent:"";
            if(target(independent)) return ""; // ambiguous potential destructive mismatch
        }
        return matched?raw:"";
    }

    static boolean soil(String text){return VoiceLabDecision.canonical(text.strip()).equals("흙");}

    // A clipped, very short utterance can be inspected only for dirt. Ordinary
    // deletion and the spoken restart command still require the original gate.
    static boolean quietSoil(int voiceMs,int strongMs,int spanMs){
        return voiceMs>=30 && strongMs>=20 && spanMs<=650;
    }
    static String selectQuietSoil(String raw,ShortLabDecision.Reading narrow,String second,boolean independentAvailable){
        if(!raw.isBlank() && (!raw.strip().matches("[가-힣]") || (target(raw)&&!soil(raw))))return "";
        return independentAvailable && soil(second)
            && (soil(raw) || (soil(narrow.word()) && narrow.confidence()>=.60))?"흙":"";
    }
    // The small grammar can report a confident non-target phonetic neighbor
    // even for a genuine isolated dirt syllable. Require a second independent
    // view, never override an actual competing registry match or target.
    static boolean soilRecoveryCandidate(String raw,boolean matched,ShortLabDecision.Reading narrow,String second){
        return !matched && (raw.isBlank()||Set.of("국","후","훅","흑").contains(raw.strip()))
            && soil(second) && (!target(narrow.word())||soil(narrow.word()));
    }
    static boolean sameShort(String first,String second){
        return VoiceLabDecision.canonical(first.strip()).equals(VoiceLabDecision.canonical(second.strip()));
    }
    // A second view is a last resort when BOTH Vosk readings are weak.
    // It now also covers the difficult isolated dirt pronunciation.
    static boolean weakRecoveryCandidate(String raw,double broadConfidence,ShortLabDecision.Reading narrow,String second) {
        return (raw.isBlank() || raw.strip().matches("[가-힣]{1,3}"))
                && broadConfidence<.65 && narrow.confidence()<.60
                && Set.of("돌","물","문","눈","흙").contains(VoiceLabDecision.canonical(second.strip()));
    }

    static boolean repeatedShortVeto(String raw,ShortLabDecision.Reading narrow,String second) {
        return raw.strip().matches("[가-힣]{2,3}") && narrow.confidence()<.60
                && neighbor(second) && !target(second);
    }

    static Action decide(String raw, String partial, boolean primaryMatched, ShortLabDecision.Reading narrow) {
        if (!narrow.accepted() || !target(narrow.word()) || narrow.confidence()<AGREEMENT_THRESHOLD)
            return Action.KEEP;
        String word=narrow.word(), broad=VoiceLabDecision.canonical(raw.strip());
        String hint=VoiceLabDecision.canonical(partial.strip());
        if (primaryMatched) {
            // Disagreement between two accepted actual targets must not redirect deletion.
            return target(raw) && !broad.equals(word) ? Action.REJECT : Action.KEEP;
        }
        if (target(partial) && !hint.equals(word)) return Action.KEEP;
        // Empty finals are only recoverable when the primary previously heard this exact word.
        // The partial by itself is never enough to submit a deletion.
        if (broad.equals(word) || (raw.isBlank() && hint.equals(word))) return Action.RECOVER;
        // Explicit near-neighbor correction is allowed only when the normal matcher found nothing.
        if (narrow.confidence()>=CONFUSION_THRESHOLD && CONFUSIONS.getOrDefault(word,Set.of()).contains(raw.strip()))
            return Action.RECOVER;
        return Action.KEEP;
    }
}
