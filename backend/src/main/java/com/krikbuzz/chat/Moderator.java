package com.krikbuzz.chat;

/** Decides whether a message may be shown. */
public interface Moderator {
    /** @param decidedBy stored with an approved message, so that it is always known who approved it */
    record Verdict(boolean allowed, String decidedBy) { }

    Verdict check(String text);
}
