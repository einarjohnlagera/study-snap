package com.studysnap.backend.benchmark;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Test;

/** Opt-in owner entry point; key-free, label-free, never receives a key. */
class PilotReviewSheetOperatorTest {
    private static final String RUN = "llm.benchmark.pilotreview.run";

    @Test void ownerRun() {
        assumeTrue(System.getProperty(RUN) != null);
        PilotReviewSheetOperator.run(PilotReviewSheetOperator.systemProperties(), System.out);
    }
}
