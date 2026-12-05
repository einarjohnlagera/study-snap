package com.studysnap.backend.benchmark;

import java.time.Clock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Opt-in owner entry point. All three modes operate on sealed, blind, key-free evidence. */
class LockOperatorTest {
    private static final String MODE = "lock.operator.mode";

    @Test void lock() {
        assumeTrue(System.getProperty(MODE) != null);
        LockOperator.run(LockOperator.systemProperties(), System.out, LockRecord::create,
                Clock.systemUTC());
    }
}
