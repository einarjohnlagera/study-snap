package com.studysnap.backend.benchmark;

import java.time.Clock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Opt-in owner entry point for freeze-anchored scoped packet exports. */
class ExportOperatorTest {
    @Test void export() {
        assumeTrue(System.getProperty("export.operator.mode") != null);
        ExportOperator.run(ExportOperator.systemProperties(), System.out, Clock.systemUTC());
    }
}
