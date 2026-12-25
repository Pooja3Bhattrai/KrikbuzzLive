package com.krikbuzz.ratelimit;

/** What is counted, such as "login:address:...", and how much of it is allowed. */
public record Counter(String key, Limit limit) { }
