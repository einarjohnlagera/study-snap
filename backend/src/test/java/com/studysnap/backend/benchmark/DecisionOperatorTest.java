package com.studysnap.backend.benchmark;

import java.time.Clock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Opt-in owner entry point for the derived class-B reserve decision record. */
class DecisionOperatorTest {
    @Test void decide() {
        assumeTrue(System.getProperty("decision.operator.mode") != null);
        DecisionOperator.run(DecisionOperator.systemProperties(), System.out, Clock.systemUTC());
    }
}
