package com.studysnap.backend.benchmark;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import org.junit.jupiter.api.Test;

/** Opt-in owner entry point; never handles a key. */
class ClassBReviewSheetOperatorTest {
    private static final String RUN = "llm.benchmark.classbreview.run";
    @Test void ownerRun() {
        assumeTrue(System.getProperty(RUN) != null);
        ClassBReviewSheetOperator.run(ClassBReviewSheetOperator.systemProperties(), System.out);
    }
}
