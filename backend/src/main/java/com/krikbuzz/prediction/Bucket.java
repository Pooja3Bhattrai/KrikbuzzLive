package com.krikbuzz.prediction;

import java.util.Arrays;

/** Ranges of runs in one over, in increasing order. */
public enum Bucket {
    LOW("0-5"), MIDDLE("6-10"), HIGH("11+");

    static final String PATTERN = "0-5|6-10|11\\+";

    private final String label;

    Bucket(String label) {
        this.label = label;
    }

    public String label() { return label; }

    static Bucket ofRuns(int runs) {
        return runs <= 5 ? LOW : runs <= 10 ? MIDDLE : HIGH;
    }

    static Bucket ofLabel(String label) {
        return Arrays.stream(values()).filter(b -> b.label.equals(label)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown bucket " + label));
    }

    /** 10 for the right bucket, 3 for the one next to it, otherwise 0. */
    int pointsFor(int actualRuns) {
        return switch (Math.abs(ordinal() - ofRuns(actualRuns).ordinal())) {
            case 0 -> 10;
            case 1 -> 3;
            default -> 0;
        };
    }
}
