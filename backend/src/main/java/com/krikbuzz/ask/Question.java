package com.krikbuzz.ask;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a fan wants to know, found with plain rules.
 *
 * @param topic  null when the rules cannot tell
 * @param player a player of this match who is named in the question, or null
 * @param over   a numbered over, such as "over 5", or null
 * @param answerable false when the question is about something this match's data can never contain
 */
record Question(Topic topic, String player, Integer over, Scope scope, boolean answerable) {
    enum Scope { CURRENT, PREVIOUS, FIRST, SECOND, GAME }

    /** The future, opinions, and other matches. Checked first, so that "how many runs will..." is not taken for the score. */
    private static final Pattern BEYOND = Pattern.compile("\\b(will|going to|predict\\w*|next (ball|over|match|game)|career|"
            + "last (match|game)|previous (match|game)|yesterday|tomorrow|last (year|season|week)|world cup|ever|history|weather|why|should)\\b");
    private static final Pattern OVER = Pattern.compile("\\b(?:over (?:number |no\\.? ?)?(\\d{1,2})|(\\d{1,2})(?:st|nd|rd|th) over)\\b");
    /** "did kohli hit", "has virat kohli scored": a subject that must be one of our players. */
    private static final Pattern SUBJECT = Pattern.compile("\\b(?:did|has|have|does|is|was)\\s+(\\p{L}+)(?:\\s+\\p{L}+)?\\s+"
            + "(?:hit|score|scored|make|made|take|taken|get|got|bowl|bowled|concede|conceded|batting|bowling|out)\\b");
    private static final Set<String> NOT_A_NAME = Set.of("the", "they", "we", "he", "she", "it", "this", "that", "a", "an",
            "any", "anyone", "either", "both", "each", "team", "been", "batter", "batters", "batsman", "bowler", "bowlers",
            "currently", "there", "who", "last", "out");

    private static final Map<Topic, Pattern> RULES = new LinkedHashMap<>();

    static {
        // Specific before general: "most sixes" before "sixes".
        rule(Topic.LAST_WICKET, "(last|latest|previous|recent) (wicket|dismissal)|who (just )?(got|is|was) (just )?(out|dismissed)|last (man|batter|batsman) out");
        rule(Topic.LAST_BALL, "(last|previous|latest|most recent) (ball|delivery)|what just happened");
        rule(Topic.LAST_OVER, "(last|previous|latest) (completed )?over\\b");
        rule(Topic.MOST_SIXES, "(most|highest|maximum|more).*(six|sixes|6s)\\b|(six|sixes|6s) the most");
        rule(Topic.MOST_FOURS, "(most|highest|maximum|more).*(fours|4s|boundaries)\\b");
        rule(Topic.TOP_BOWLER, "(best|top|leading) (bowl\\w*|wicket)|most wickets|best figures");
        rule(Topic.TOP_SCORER, "(top|highest|leading|best) (run )?(scor\\w*|bat\\w*)|most runs");
        rule(Topic.CHASE, "target|chas(e|ing)|needed|\\bneed\\b|required|to win\\b|runs? left");
        rule(Topic.RUN_RATE, "run ?-?rate");
        rule(Topic.SIXES, "how many (six|sixes|6s)|number of sixes");
        rule(Topic.FOURS, "how many (fours|4s|boundaries)|number of (fours|boundaries)");
        rule(Topic.WICKETS, "how many (wickets|batters are out|batsmen are out)|wickets? .*(fallen|fell|lost|down)|number of wickets");
        rule(Topic.EXTRAS, "extras|wides?\\b|no-? ?balls|byes");
        rule(Topic.BATTING_NOW, "who.*(batting|at the crease|on strike)|current (batters|batsmen)");
        rule(Topic.BOWLING_NOW, "who.*bowling|current bowler");
        rule(Topic.OVERS, "how many overs|overs? (left|remaining|bowled)|balls (left|remaining)");
        rule(Topic.SCORE, "\\bscore\\b|total runs|how many runs (have|has|are|were|did they)");
    }

    private static void rule(Topic topic, String regex) { RULES.put(topic, Pattern.compile(regex)); }

    static Question read(String text, List<String> players) {
        String q = text.toLowerCase(Locale.ROOT).replaceAll("[’`]", "'").replaceAll("\\s+", " ").strip();
        Matcher over = OVER.matcher(q);
        Integer number = over.find() ? Integer.valueOf(over.group(1) != null ? over.group(1) : over.group(2)) : null;
        String player = playerIn(q, players);
        Topic topic = RULES.entrySet().stream().filter(r -> r.getValue().matcher(q).find()).map(Map.Entry::getKey)
                .findFirst().orElse(null);
        boolean answerable = !BEYOND.matcher(q).find() && (player != null || !namesAStranger(q));
        return new Question(topic, player, number, scope(q), answerable);
    }

    Question withTopic(Topic t) { return new Question(t, player, over, scope, answerable); }

    private static Scope scope(String q) {
        if (q.matches(".*\\b(first|1st) innings.*")) return Scope.FIRST;
        if (q.matches(".*\\b(second|2nd) innings.*")) return Scope.SECOND;
        if (q.matches(".*\\b(last|previous) innings.*")) return Scope.PREVIOUS;
        if (q.matches(".*\\b(match|game|both innings|overall)\\b.*")) return Scope.GAME;
        return Scope.CURRENT;
    }

    /** By full name, or by a first or last name that belongs to only one player. */
    private static String playerIn(String q, List<String> players) {
        List<String> found = new ArrayList<>();
        for (String player : players) {
            if (containsWord(q, player.toLowerCase(Locale.ROOT))) {
                return player;
            }
            for (String part : player.toLowerCase(Locale.ROOT).split(" ")) {
                if (containsWord(q, part)) {
                    found.add(player);
                    break;
                }
            }
        }
        return found.size() == 1 ? found.getFirst() : null;
    }

    private static boolean namesAStranger(String q) {
        Matcher m = SUBJECT.matcher(q);
        return m.find() && !NOT_A_NAME.contains(m.group(1));
    }

    private static boolean containsWord(String text, String word) {
        return Pattern.compile("(?<!\\p{L})" + Pattern.quote(word) + "(?!\\p{L})").matcher(text).find();
    }
}
