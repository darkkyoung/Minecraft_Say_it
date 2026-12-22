package com.darkkyoung.sayit;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Guard the destructive live path. Scores are heuristics, not calibrated probabilities. */
final class LiveShortDecision {
    private static final double AGREEMENT_THRESHOLD=.95, CONFUSION_THRESHOLD=.98;
    // Exact, bounded confusions only; never substring-match conversational words.
    private static final Map<String,Set<String>> CONFUSIONS=Map.of(
        "돌",Set.of("돈","톨","둘","덜"),
        "문",Set.of("분","몸","먼"),
        "물",Set.of("울","뭘","묻"),
        "눈",Set.of("눌","늘","넌","누"),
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
