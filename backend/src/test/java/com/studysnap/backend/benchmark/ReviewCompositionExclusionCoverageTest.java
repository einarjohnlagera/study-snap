package com.studysnap.backend.benchmark;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewCompositionExclusionCoverageTest {
    @TempDir Path temp;
    private static final String ASK = "ASK_COMPANION";
    private static final String CRITIQUE = "INTERVIEW_CRITIQUE";
    private static final String ROUTE = "CRITIQUE";
    private static final String FIRST = "crit-1";
    private static final String SECOND = "crit-2";
    private static final String FREEZE_FILE =
            "src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json";

    private FrozenGateParameters parameters() throws Exception {
        Path copy = temp.resolve("parameters.json");
        Files.copy(Path.of(FREEZE_FILE), copy);
        Files.writeString(IntegritySupport.detached(copy), FreezeRecord.sha256(copy));
        return FrozenGateParameters.load(copy);
    }

    private static LockRecord lock() {
        return new LockRecord(1, LockRecord.Kind.PRIMARY, List.of(ASK), List.of(),
                "0".repeat(64), List.of(), ArmKeyGateFixtures.LOCKED, "0".repeat(64));
    }

    private static Map<String, ResultsPipeline.FrozenCase> cases() {
        return Map.of(FIRST, new ResultsPipeline.FrozenCase(CRITIQUE, null, 1, "0".repeat(64)),
                SECOND, new ResultsPipeline.FrozenCase(CRITIQUE, null, 1, "0".repeat(64)));
    }

    @Test void completeExclusionCoversAbsentWorkflow() throws Exception {
        FrozenGateParameters parameters = parameters();
        Set<String> covered = ReviewComposition.covered(lock(), parameters.routes.get(ROUTE),
                parameters, cases(), Set.of(FIRST, SECOND));
        assertThat(covered).containsExactlyInAnyOrder(ASK, CRITIQUE);
        ReviewComposition.requireCoverage(covered, Set.of(ASK, CRITIQUE));
    }

    @Test void partialOrAbsentExclusionCannotCoverAbsentWorkflow() throws Exception {
        FrozenGateParameters parameters = parameters();
        for (Set<String> excluded : List.of(Set.of(FIRST), Set.<String>of())) {
            Set<String> covered = ReviewComposition.covered(lock(), parameters.routes.get(ROUTE),
                    parameters, cases(), excluded);
            assertThat(covered).containsExactly(ASK);
            assertThatThrownBy(() -> ReviewComposition.requireCoverage(covered, Set.of(ASK, CRITIQUE)))
                    .isExactlyInstanceOf(ReviewComposition.InvalidComposition.class)
                    .hasMessageContaining("lack lock coverage");
        }
    }

    @Test void completeSubgroupExclusionCoversItsAbsentStem() throws Exception {
        FrozenGateParameters parameters = parameters();
        String workflow = "LONG_EXAM";
        Map<String, ResultsPipeline.FrozenCase> frozen = Map.of(
                "direct", new ResultsPipeline.FrozenCase(workflow, "DIRECT", 1, "0".repeat(64)),
                "pool", new ResultsPipeline.FrozenCase(workflow, "LONG_EXAM_POOL", 1, "0".repeat(64)),
                "board-a", new ResultsPipeline.FrozenCase(workflow, "BOARD_EXAM_POOL", 1, "0".repeat(64)),
                "board-b", new ResultsPipeline.FrozenCase(workflow, "BOARD_EXAM_POOL", 1, "0".repeat(64)));
        LockRecord lock = new LockRecord(1, LockRecord.Kind.PRIMARY,
                List.of("LONG_EXAM_DIRECT", "LONG_EXAM_LONG_EXAM_POOL"), List.of(),
                "0".repeat(64), List.of(), ArmKeyGateFixtures.LOCKED, "0".repeat(64));
        FrozenGateParameters.Route route = parameters.routes.get("INTERACTIVE_QUIZ");
        assertThat(ReviewComposition.covered(lock, route, parameters, frozen,
                Set.of("board-a", "board-b"))).contains(workflow);
        assertThat(ReviewComposition.covered(lock, route, parameters, frozen,
                Set.of("board-a"))).doesNotContain(workflow);
    }
}
