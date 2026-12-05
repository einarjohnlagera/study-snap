package com.studysnap.backend.benchmark;

import java.time.Clock;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Opt-in owner entry point. Sealing reads the named key bytes to hash them; it does not open them. */
class ArmSealOperatorTest {
    private static final String MODE = "llm.benchmark.armseal.mode";

    @Test void seal() {
        assumeTrue(System.getProperty(MODE) != null);
        ArmSealOperator.run(ArmSealOperator.systemProperties(), System.out,
                ArmSealOperatorTest::realSeal, Clock.systemUTC());
    }

    static ArmKeySeal.Seal realSeal(Path key, Path packets, Path seal, String utc, Path sidecar) {
        return ArmKeySeal.seal(key, packets, seal, utc, sidecar);
    }
}
