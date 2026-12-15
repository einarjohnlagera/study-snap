package com.studysnap.backend.benchmark;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Test;

/** Opt-in owner entry point; label-free, reads only the filled list and the unfilled template. */
class PilotRatingsListConverterTest {
    private static final String LIST = "llm.benchmark.pilotratings.list";

    @Test void ownerRun() {
        assumeTrue(System.getProperty(LIST) != null);
        PilotRatingsListConverter.run(PilotRatingsListConverter.systemProperties(), System.out);
    }
}
