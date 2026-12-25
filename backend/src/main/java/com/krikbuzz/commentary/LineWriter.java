package com.krikbuzz.commentary;

import java.util.List;

/** Commentary without AI. The same ball always gets the same line, and every line is true for its ball. */
final class LineWriter {
    private LineWriter() { }

    static String write(BallFacts b) {
        if (b.wicket()) {
            String how = switch (b.dismissal()) {
                case "BOWLED" -> "Bowled! That is the end of the innings for the batter.";
                case "CAUGHT" -> "Out, caught! The batter has to go.";
                case "LBW" -> "Out, LBW! The batter has to go.";
                case "RUN_OUT" -> "Run out! A wicket falls.";
                case "STUMPED" -> "Stumped! Another wicket goes down.";
                default -> "Out, hit wicket! The batter has to go.";
            };
            return b.runs() == 0 ? how : how + " " + added(b.runs());
        }
        if (b.deliveryType().equals("WIDE")) {
            return b.runs() == 1 ? pick(b, "Wide. One extra run.", "That one is called wide, a free run.")
                    : "Wide, and they run. " + added(b.runs());
        }
        if (b.deliveryType().equals("NO_BALL")) {
            return b.runs() == 1 ? "No-ball. One extra run." : "No-ball, and more runs with it. " + added(b.runs());
        }
        if (b.byes() + b.legByes() > 0) {
            return (b.byes() > 0 ? "Byes. " : "Leg byes. ") + added(b.runs());
        }
        return switch (b.batterRuns()) {
            case 0 -> pick(b, "Dot ball. No run.", "No run from that one.", "A dot ball for the bowler.");
            case 1 -> pick(b, "They take a single.", "Just the one run.", "A single, and the batters change ends.");
            case 2 -> pick(b, "Two runs added to the total.", "They come back for the second run.");
            case 3 -> pick(b, "Three runs, all run between the wickets.", "They run three.");
            case 4 -> pick(b, "Four! That races away to the boundary.", "That is a boundary! Four runs added to the total.");
            case 6 -> pick(b, "That is a massive six! Six runs added to the total.", "Six! All the way over the rope.");
            default -> added(b.runs());
        };
    }

    private static String added(int runs) {
        List<String> words = List.of("No runs", "One run", "Two runs", "Three runs", "Four runs", "Five runs", "Six runs", "Seven runs");
        return (runs < words.size() ? words.get(runs) : runs + " runs") + " added to the total.";
    }

    /** Different lines for neighbouring balls, but always the same one for the same ball. */
    private static String pick(BallFacts b, String... lines) {
        return lines[(int) (b.seq() % lines.length)];
    }
}
