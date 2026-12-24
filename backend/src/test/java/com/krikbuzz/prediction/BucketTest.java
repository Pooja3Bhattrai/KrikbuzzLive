package com.krikbuzz.prediction;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BucketTest {
    @ParameterizedTest
    @CsvSource({
            // runs, points for 0-5, 6-10 and 11+
            "0,10,3,0", "5,10,3,0", "6,3,10,3", "10,3,10,3", "11,0,3,10", "36,0,3,10"})
    void pointsAtEveryBoundary(int runs, int low, int middle, int high) {
        assertThat(Bucket.ofLabel("0-5").pointsFor(runs)).isEqualTo(low);
        assertThat(Bucket.ofLabel("6-10").pointsFor(runs)).isEqualTo(middle);
        assertThat(Bucket.ofLabel("11+").pointsFor(runs)).isEqualTo(high);
    }
}
