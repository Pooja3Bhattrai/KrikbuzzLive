package com.krikbuzz.summary;

import java.util.List;

/** @param text the same facts as a short paragraph */
public record SummaryView(int innings, String battingTeam, int runs, int wickets, String overs, String topScorer,
                          String bestBowling, List<String> highlights, String text) { }
