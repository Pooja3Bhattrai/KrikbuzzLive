package com.krikbuzz.commentary;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Does an AI line claim anything that its ball does not say? Strict on purpose: refusing a good line costs nothing,
 * because the rule-based line takes its place, while accepting a false one breaks the promise.
 */
final class LineCheck {
    private static final int MAX_LENGTH = 160;
    private static final List<String> NUMBERS = List.of("zero", "one", "two", "three", "four", "five", "six", "seven",
            "eight", "nine", "ten", "eleven", "twelve");
    private static final Pattern WORD = Pattern.compile("\\d+|\\p{L}+");
    private static final Pattern NAME = Pattern.compile("(?<![.!?])\\s\\p{Lu}\\p{Ll}+"); // a capital inside a sentence
    /** A name at the start of a sentence has a normal capital, so it is recognised by what follows it. */
    private static final Pattern SUBJECT = Pattern.compile("(?:^|[.!?]\\s+)(?!It|That|This|He|She|There|The|One|And|What|Ball)\\p{Lu}\\p{Ll}+\\s"
            + "(?:is|has|hits?|smash\\w*|scores?|takes?|strikes?|launch\\w*|sends?|goes|bowls?|gets?|makes?|cracks?|blasts?|finds?)\\b");
    private static final Pattern OUT = Pattern.compile("\\b(out|wickets?|dismiss\\w*|departs?|gone|walks? back|falls?)\\b");
    private static final Pattern BOUNDARY = Pattern.compile("\\b(boundary|boundaries|rope|maximum|fours?|six(es)?)\\b");
    private static final Pattern SCORELESS = Pattern.compile("\\b(dot|no runs?|nothing|scoreless|defen[cds]\\w*)\\b");
    /** How the shot or the field looked, and the state of the match. The ball record says nothing about them. */
    private static final Pattern INVENTED = Pattern.compile("\\b(covers?|point|slips?|gully|mid|midwicket|square|fine leg|third|"
            + "long|deep|fielders?|keeper|umpire|crowd|stands?|driv\\w+|pull\\w*|cut\\w*|sweep\\w*|sw[ie]p\\w*|hook\\w*|flick\\w*|loft\\w*|edge\\w*|"
            + "yorkers?|bouncers?|spin\\w*|seam\\w*|pace|googly|full toss|captain|record|milestone|century|fifty|hundred|"
            + "hat|partnership|target|chase|win\\w*|last|final|first|second|double|triple|dozen|consecutive|again|another)\\b");
    private static final Pattern DISMISSALS = Pattern.compile("\\b(bowled|caught|catch|lbw|run out|stump\\w*|hit wicket)\\b");

    private LineCheck() { }

    static boolean isTrue(String line, BallFacts b) {
        String lower = line.toLowerCase(Locale.ROOT);
        if (line.isBlank() || line.length() > MAX_LENGTH || NAME.matcher(line.replaceAll("\\b(LBW|OUT|SIX|FOUR)\\b", "x")).find()
                || SUBJECT.matcher(line).find() || INVENTED.matcher(lower).find()) {
            return false;
        }
        var words = WORD.matcher(lower);
        while (words.find()) {
            String word = words.group();
            int number = Character.isDigit(word.charAt(0)) ? (word.length() > 3 ? -1 : Integer.parseInt(word))
                    : NUMBERS.contains(word) ? NUMBERS.indexOf(word) : -2;
            boolean pronoun = word.equals("one"); // "that one"
            if (number != -2 && !pronoun && number != b.runs() && number != b.batterRuns() && number != b.runs() - b.batterRuns()) {
                return false;
            }
        }
        boolean toTheRope = b.batterRuns() == 4 || b.batterRuns() == 6;
        return dismissalIsRight(lower, b)
                && (toTheRope || !BOUNDARY.matcher(lower).find())
                && !(b.batterRuns() == 6 && lower.matches(".*\\bfours?\\b.*"))
                && (b.runs() == 0 || !SCORELESS.matcher(lower).find())
                && lower.contains("wide") == b.deliveryType().equals("WIDE")
                && lower.matches(".*\\bno[- ]ball\\b.*") == b.deliveryType().equals("NO_BALL")
                && (b.byes() + b.legByes() > 0 == lower.matches(".*\\bbyes?\\b.*"));
    }

    private static boolean dismissalIsRight(String lower, BallFacts b) {
        if (!b.wicket()) {
            return !OUT.matcher(lower).find() && !DISMISSALS.matcher(lower).find();
        }
        String how = b.dismissal().toLowerCase(Locale.ROOT).replace('_', ' ');
        boolean onlyTheRealOne = DISMISSALS.matcher(lower).results()
                .allMatch(m -> how.equals(m.group()) || (how.equals("caught") && m.group().equals("catch")));
        return onlyTheRealOne && (OUT.matcher(lower).find() || lower.contains(how));
    }
}
