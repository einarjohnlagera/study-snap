package com.studysnap.backend.benchmark;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ENG-25c-2a B1 (operator) and B2: a zero-pair class-B primary has no seal, lock, scores or record, so nothing can
 * decide, trigger or export a reserve for it.
 */
class ZeroPairClassBNoReserveTest {
    private static final String WORKFLOW = ZeroPairClassBFixtures.WORKFLOW;
    @TempDir Path temp;

    private static String run(Map<String, String> props) {
        var bytes = new ByteArrayOutputStream();
        ExportOperator.run(props, new PrintStream(bytes), Clock.systemUTC());
        return bytes.toString(StandardCharsets.UTF_8);
    }

    @Test void theOperatorPrintsZeroPairNeverPassAndLeavesOnlyTheExclusionsAndItsHash() throws Exception {
        var built = ZeroPairClassBFixtures.build(temp, 3, ZeroPairClassBFixtures.FRESH_FAILS);
        Path out = built.root.resolve("operator-out");
        String output = run(built.operatorProperties(out));
        assertThat(output).contains("class-b-primary ZERO_PAIR excluded=3 exclusions file written beside the key (hash it from inside the mounted volume)")
                .doesNotContain("PASS").doesNotContain(built.root.toString());
        Path exclusions = out.resolve("arm.jsonl.exclusions.jsonl");
        assertThat(Files.isRegularFile(exclusions)).isTrue();
        assertThat(output).doesNotContain(IntegritySupport.detachedHash(exclusions));
        assertThat(Files.exists(out.resolve("arm.jsonl"))).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(out.resolve("arm.jsonl")))).isFalse();
        assertThat(Files.exists(out.resolve("packets"))).isFalse();
    }

    @Test void theDecisionOperatorRefusesBecauseThereIsNoSealAndWritesNoRecord() throws Exception {
        var built = ZeroPairClassBFixtures.build(temp, 2, ZeroPairClassBFixtures.FRESH_FAILS);
        Map<String, String> props = new HashMap<>();
        props.put("mode", "decision-record");
        props.put("repo", StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath().toString());
        props.put("freeze", built.run.freeze().toString());
        props.put("parameters", built.run.parameters().toString());
        props.put("mapping", built.run.mapping().toString());
        props.put("primaryPackets", built.root.resolve("no-packets").toString());
        props.put("scores", built.root.resolve("no-scores.jsonl").toString());
        props.put("primaryLock", built.root.resolve("no-lock.json").toString());
        props.put("seal", built.root.resolve("no-seal.json").toString());
        Path record = built.root.resolve("decision.json");
        props.put("record", record.toString());
        props.put("freezeSha256", FreezeRecord.sha256(built.run.freeze()));
        props.put("confirm", "decision-no-lock");
        var bytes = new ByteArrayOutputStream();
        assertThatThrownBy(() -> DecisionOperator.run(props, new PrintStream(bytes), Clock.systemUTC()))
                .isInstanceOf(AssertionError.class);
        // The seal is loaded first; a missing seal file is an IO-class failure, not a policy refusal further on.
        assertThat(bytes.toString(StandardCharsets.UTF_8)).startsWith("decision-record FAIL ")
                .contains("SealBroken").doesNotContain("InvalidDecisionOperation");
        assertThat(Files.exists(record)).isFalse();
        assertThat(Files.exists(IntegritySupport.detached(record))).isFalse();
    }

    @Test void theReserveTriggerRefusesEveryClassBWorkflowWithoutARecord() throws Exception {
        var built = ZeroPairClassBFixtures.build(temp, 2, ZeroPairClassBFixtures.FRESH_FAILS);
        FreezeRecord freeze = FreezeRecord.load(built.run.freeze());
        FrozenGateParameters parameters = FrozenGateParameters.load(built.run.parameters());
        var trigger = new Stage1RunPlan.ReserveTrigger(null, built.root.resolve("no-packets"),
                built.root.resolve("no-seal.json"), built.root.resolve("no-scores.jsonl"),
                Map.of("HUMAN_OWNER", ClassBScoreFiles.ScorerKind.HUMAN), built.root.resolve("no-lock.json"),
                built.run.mapping());
        for (String workflow : parameters.frbClassBWorkflows)
            assertThatThrownBy(() -> Stage1RunPlan.verifyFrbReserveTrigger(trigger, freeze, parameters, workflow))
                    .isInstanceOf(Stage1RunPlan.InvalidRunPlan.class)
                    .hasMessageContaining("Incomplete FRB reserve trigger inputs");
        assertThat(parameters.frbClassBWorkflows).contains(WORKFLOW);
    }

    @Test void theReserveExportModeRefusesWithoutReserveInputsAndWritesNothing() throws Exception {
        var built = ZeroPairClassBFixtures.build(temp, 2, ZeroPairClassBFixtures.FRESH_FAILS);
        Map<String, String> props = built.operatorProperties(built.root.resolve("reserve-out"));
        props.put("mode", "class-b-reserve");
        var bytes = new ByteArrayOutputStream();
        assertThatThrownBy(() -> ExportOperator.run(props, new PrintStream(bytes), Clock.systemUTC()))
                .isInstanceOf(AssertionError.class);
        assertThat(bytes.toString(StandardCharsets.UTF_8))
                .startsWith("class-b-reserve FAIL InvalidExportOperation export refused")
                .doesNotContain("CLASS_B_RESERVE_SCOPED_EXPORT_NOT_AVAILABLE")
                .doesNotContain(props.get("secret"), props.get("armKey"));
        assertThat(Files.exists(built.root.resolve("reserve-out"))).isFalse();
    }
}
