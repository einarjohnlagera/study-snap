package com.studysnap.backend.benchmark;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Clock;
import org.junit.jupiter.api.Test;

/** Opt-in owner entry point; never receives a key. */
class PilotScoringOperatorTest {
    private static final String MODE = "llm.benchmark.pilotscoring.mode";

    @Test void ownerRun() {
        assumeTrue(System.getProperty(MODE) != null);
        PilotScoringOperator.run(PilotScoringOperator.systemProperties(), System.out, Clock.systemUTC());
    }
}
