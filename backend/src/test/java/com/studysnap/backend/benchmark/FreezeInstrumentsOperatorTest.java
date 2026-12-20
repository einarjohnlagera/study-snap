package com.studysnap.backend.benchmark;

import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Owner-only entry point; the real result is intentionally not asserted here. */
class FreezeInstrumentsOperatorTest {
    @Test void printInventoryWhenExplicitlyEnabled() {
        String freeze = System.getProperty("llm.benchmark.freezeinstruments.freeze");
        assumeTrue(freeze != null);
        FreezeInstrumentsOperator.run(Map.of("freeze", freeze,
                "repo", System.getProperty("llm.benchmark.freezeinstruments.repo", ""),
                "classaDir", System.getProperty("llm.benchmark.freezeinstruments.classaDir", "")), System.out);
    }
}
