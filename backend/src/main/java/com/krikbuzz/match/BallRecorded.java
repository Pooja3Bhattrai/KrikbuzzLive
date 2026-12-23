package com.krikbuzz.match;

/** Published inside the ingestion transaction. Handle it with @TransactionalEventListener, after commit. */
public record BallRecorded(String matchId, long seq) { }
