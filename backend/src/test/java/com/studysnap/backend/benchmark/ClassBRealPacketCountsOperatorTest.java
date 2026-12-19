package com.studysnap.backend.benchmark;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Owner-only entry point. It deliberately makes no assertion about real fixture results. */
class ClassBRealPacketCountsOperatorTest {
    @Test void printCountsWhenExplicitlyEnabled() {
        String fixture = System.getProperty("eng50c.fixtures");
        assumeTrue(fixture != null);
        String parameters = System.getProperty("eng50c.parameters");
        ClassBRealPacketCountsOperator.runConfigured(fixture, System.getProperty("eng50c.sha256"),
                System.getProperty("eng50c.work"), parameters, System.out);
    }
}
