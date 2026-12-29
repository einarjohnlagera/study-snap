package com.studysnap.backend.benchmark;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Opt-in owner entry point; never runs during the ordinary test suite. */
class AskRecheckOperatorTest {
    @Test void ownerRun() {
        assumeTrue(System.getProperty(AskRecheck.PREFIX + "mode") != null);
        assertEquals(0, AskRecheck.execute(AskRecheck.systemProperties(), System.out,
                () -> System.getenv("LLM_API_KEY")));
    }
}
