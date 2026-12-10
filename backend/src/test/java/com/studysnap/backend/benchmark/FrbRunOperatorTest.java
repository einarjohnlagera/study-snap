package com.studysnap.backend.benchmark;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.Test;

/** The owner-only entry point. Its single logged opener is used by synthetic logic tests too. */
class FrbRunOperatorTest {
    private static final String MODE = "llm.benchmark.frbrun.mode";

    @Test void ownerRun() {
        assumeTrue(System.getProperty(MODE) != null);
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
        int code = FrbRunOperator.execute(FrbRunOperator.systemProperties(), System.out,
                FrbRunOperator.real(repo, Clock.systemUTC(), FrbRunOperatorTest::realOpen));
        if (code != 0) throw new AssertionError("FRB run failed");
    }

    static ArmKeyAccess.OpenedKey realOpen(FrbRunOperator.OpenRequest request, String openedAtUtc) {
        return ArmKeyAccess.open(request.key(), request.seal(), request.bindings(), request.kinds(),
                request.accessLog(), openedAtUtc, request.purpose());
    }
}
