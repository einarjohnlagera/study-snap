package com.studysnap.backend.benchmark;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Clock;
import org.junit.jupiter.api.Test;

/** Opt-in owner entry point: the ONLY place the real pilot key opener exists. */
class PilotEvaluationOperatorTest {
    private static final String MODE = "llm.benchmark.pilotevaluation.mode";

    @Test void ownerRun() {
        assumeTrue(System.getProperty(MODE) != null);
        // A lambda, never a method reference: the arm-key guard counts the call form only.
        PilotEvaluationOperator.run(PilotEvaluationOperator.systemProperties(), System.out, Clock.systemUTC(),
                sealedKeyPath -> PilotKey.load(sealedKeyPath));
    }
}
