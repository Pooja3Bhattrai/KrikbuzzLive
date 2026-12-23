package com.krikbuzz.match.scoring;

import java.util.EnumSet;
import java.util.Set;

public enum Dismissal {
    BOWLED, CAUGHT, LBW, RUN_OUT, STUMPED, HIT_WICKET;

    /** The Laws limit how a batter can be out on an illegal delivery. */
    static Set<Dismissal> allowedOn(DeliveryType type) {
        return switch (type) {
            case LEGAL -> EnumSet.allOf(Dismissal.class);
            case WIDE -> EnumSet.of(RUN_OUT, STUMPED, HIT_WICKET);
            case NO_BALL -> EnumSet.of(RUN_OUT);
        };
    }
}
