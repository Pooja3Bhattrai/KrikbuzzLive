package com.krikbuzz.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Checks that a rephrased text states the same facts as the original. We do not trust the model to follow its
 * instructions; whatever it returns has to pass here, or the original is used.
 */
public final class Grounding {
    private static final Pattern TOKEN = Pattern.compile("\\d+(?:\\.\\d+)?|\\p{L}+(?:'\\p{L}+)?");
    /** Words that would change or add a fact without using a digit or a name. */
    private static final Set<String> SENSITIVE = Set.of("not", "no", "never", "nobody", "none", "without", "zero", "two",
            "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "twenty", "thirty", "forty",
            "fifty", "hundred", "century", "half-century", "double", "triple", "dozen", "duck", "record", "won", "lost", "win", "wins", "tied");

    private static final Pattern NAME_FOLLOWS = Pattern.compile("\\s+(?:\\p{Lu}\\p{Ll}+|(?:is|are|has|have|had|was|were|leads?|tops?|and|made|scored|hit|took|now|just"
            + "|needs?|needed|requires?|won|wins?|lost|lose|finish(?:ed)?|ended|chas(?:e|ed|ing)|reached|posted|batted)\\b)");
    private static final Set<String> OPENERS = Set.of("the", "their", "it", "there", "that", "this", "these", "they", "he", "she", "who", "what",
            "with", "leading", "currently", "so", "right", "after", "here", "over", "nobody");

    private Grounding() { }

    /**
     * Numbers, names and sensitive words must be the same and in the same order. Order matters: "Vale 45, Frost 30" and
     * "Vale 30, Frost 45" contain the same tokens.
     */
    public static boolean sameFacts(String original, String rephrased) {
        return rephrased.length() <= original.length() * 2 + 80 && !rephrased.contains("\n")
                && keyTokens(original, original).equals(keyTokens(rephrased, original));
    }

    private static List<String> keyTokens(String text, String original) {
        Set<String> known = Set.copyOf(names(original));
        List<String> keys = new ArrayList<>();
        var m = TOKEN.matcher(text);
        while (m.find()) {
            String word = m.group();
            String lower = word.toLowerCase(Locale.ROOT);
            boolean name = isName(text, m.start(), m.end()) || known.contains(word);
            if (Character.isDigit(word.charAt(0)) || name || SENSITIVE.contains(lower)) {
                keys.add(lower);
            }
        }
        return keys;
    }

    /** Every word starts a sentence with a capital, so there a name shows only by what follows: "Arin Vale", "King need". */
    private static boolean isName(String text, int start, int end) {
        return Character.isUpperCase(text.charAt(start))
                && (!startsSentence(text, start) || NAME_FOLLOWS.matcher(text).region(end, text.length()).lookingAt()
                        && !OPENERS.contains(text.substring(start, end).toLowerCase(Locale.ROOT)));
    }

    private static List<String> names(String text) {
        List<String> names = new ArrayList<>();
        var m = TOKEN.matcher(text);
        while (m.find()) {
            if (isName(text, m.start(), m.end())) {
                names.add(m.group());
            }
        }
        return names;
    }

    private static boolean startsSentence(String text, int at) {
        String before = text.substring(0, at).stripTrailing();
        return before.isEmpty() || ".!?".indexOf(before.charAt(before.length() - 1)) >= 0;
    }
}
