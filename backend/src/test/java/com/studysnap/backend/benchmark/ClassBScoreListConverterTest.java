package com.studysnap.backend.benchmark;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import org.junit.jupiter.api.Test;

/** Opt-in owner entry point; never handles a key. */
class ClassBScoreListConverterTest {
    private static final String RUN = "llm.benchmark.classbscores.run";
    @Test void ownerRun() {
        assumeTrue(System.getProperty(RUN) != null);
        ClassBScoreListConverter.run(ClassBScoreListConverter.systemProperties(), System.out);
    }
}
