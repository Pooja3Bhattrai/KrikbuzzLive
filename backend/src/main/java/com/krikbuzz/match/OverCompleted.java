package com.krikbuzz.match;

/** Published inside the ingestion transaction. Only a hint: the over_results row is the durable record. */
public record OverCompleted(String matchId, int innings, int over) { }
