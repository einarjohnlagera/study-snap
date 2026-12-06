package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FrozenInputLeakScreenTest {
    @TempDir Path temp;
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    private record Input(Path parameters, Map<String, Path> manifests, FreezeRecord dryRecord, Path receipt) {}
    private Input input(String note, String fixtureText, String stratum) throws Exception {
        Path parameters = temp.resolve("gates.json");
        byte[] bytes = Files.readAllBytes(GateTestFixture.SOURCE);
        Files.write(parameters, bytes);
        Files.writeString(IntegritySupport.detached(parameters), FreezeRecord.sha256(bytes));
        FrozenGateParameters gates = FrozenGateParameters.load(parameters);
        var source = new ClassACaseManifest.Source("Cells", note, "Summary", List.of("cells"),
                List.of("biology"), "Biology", "Biology", null, LearnerLevel.COLLEGE);
        var a = new ClassACaseManifest.Case("a-1", ClassACaseManifest.Workflow.NOTE_ADAPTIVE,
                "synthetic", LearnerLevel.COLLEGE, null, "Biology", false,
                List.of(source), 1, null, false);
        var b = new ClassBCaseManifest.Case("b-1", ClassBCaseManifest.Workflow.STUDY_TIP,
                stratum, false, LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest(fixtureText, "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null);
        Path primaryA = temp.resolve("a-primary.jsonl");
        Path primaryB = temp.resolve("b-primary.jsonl");
        Path reserveA = temp.resolve("a-reserve.jsonl");
        Path reserveB = temp.resolve("b-reserve.jsonl");
        Files.writeString(primaryA, json.writeValueAsString(a) + "\n");
        Files.writeString(primaryB, json.writeValueAsString(b) + "\n");
        Files.writeString(reserveA, "");
        Files.writeString(reserveB, "");
        FreezeRecord freeze = new FreezeRecord("a".repeat(40), "b".repeat(64), gates.sha256,
                Map.of(), Map.of(), Map.of(
                    "BASELINE_MINI", new FreezeRecord.Arm("gpt-4.1-mini",
                            java.util.stream.Stream.concat(gates.routes.get("INTERACTIVE_QUIZ").workflows().stream(),
                                    gates.routes.get("CRITIQUE").workflows().stream()).toList()),
                    "BASELINE_41", new FreezeRecord.Arm("gpt-4.1",
                            gates.routes.get("PAID_INTERACTIVE").workflows()),
                    "LUNA", new FreezeRecord.Arm("gpt-6-luna", List.copyOf(gates.workflows.keySet())),
                    "SOL_PAID_INTERACTIVE", new FreezeRecord.Arm("gpt-6.1-sol",
                            gates.routes.get("PAID_INTERACTIVE").workflows())),
                Map.of("INTERACTIVE_QUIZ", "gpt-4.1-mini", "PAID_INTERACTIVE", "gpt-4.1",
                        "CRITIQUE", "gpt-4.1-mini"),
                LocalDate.of(2026, 11, 14), RecheckPlan.RECHECK_ALLOWLIST);
        return new Input(parameters, Map.of("classA.primary", primaryA, "classB.primary", primaryB,
                "classA.reserve", reserveA, "classB.reserve", reserveB), freeze, temp.resolve("receipt.json"));
    }
    private Stage1RunPlan plan(Input input, boolean dry) {
        var run = new StageRunner.RunInput("gpt-4.1-mini", "fake-secret-key", StageCapLedger.Stage.STAGE_1,
                Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN), Map.of(
                        "NOTE_ADAPTIVE:synthetic", new ForecastReservation(1000, 1000,
                                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE),
                        "STUDY_TIP:synthetic", new ForecastReservation(1000, 1000,
                                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE)), BigDecimal.ONE,
                BigDecimal.ONE, null, temp.resolve("output"));
        return new Stage1RunPlan(new Stage1RunPlan.Config(run, "BASELINE_MINI",
                dry ? null : temp.resolve("stale-freeze.json"), input.parameters(), input.manifests(),
                null, false, List.of(), input.receipt(), dry ? input.dryRecord() : null));
    }
    private void refusesDry(Input input, String expected) throws Exception {
        AtomicBoolean invoked = new AtomicBoolean();
        try (StageCapLedger ledger = StageCapLedger.open(Files.createTempDirectory(temp, "ledger-").resolve("ledger.jsonl"),
                Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN), true)) {
            assertThatThrownBy(() -> plan(input, true).dryRun((uri, method) -> {
                invoked.set(true);
                throw new java.io.IOException("transport called");
            }, ledger)).isExactlyInstanceOf(Stage1RunPlan.InvalidRunPlan.class).hasMessage(expected);
        }
        assertThat(invoked).isFalse();
        assertThat(Files.exists(input.receipt())).isFalse();
        assertThat(Files.exists(temp.resolve("output/delivered-outputs.jsonl"))).isFalse();
    }

    @Test void dryClassANoteTextRefusesBeforeSpend() throws Exception {
        refusesDry(input("gpt-4.1", "Question?", "synthetic"),
                "Frozen input fails the leak screen: classA.primary a-1 sources[0].noteText CONTENT_IDENTITY");
    }
    @Test void dryClassBFixtureTextAndStrictStratumRefuse() throws Exception {
        refusesDry(input("Cells", "BASELINE_41", "synthetic"),
                "Frozen input fails the leak screen: classB.primary b-1 fixture.incorrectQuestions[0].question CONTENT_IDENTITY");
        Path other = temp.resolve("other");
        Files.createDirectories(other);
        // Reuse the same fixture root after the first refusal; no delivery artifact was created.
        refusesDry(input("Cells", "Question?", "candidate pool"),
                "Frozen input fails the leak screen: classB.primary b-1 fixture.stratum STRICT_VALUE");
    }
    @Test void realRunScreensBeforeFrozenCountValidation() throws Exception {
        Input input = input("gpt-4.1", "Question?", "synthetic");
        assertThatThrownBy(() -> plan(input, false).verify())
                .isExactlyInstanceOf(Stage1RunPlan.InvalidRunPlan.class)
                .hasMessage("Frozen input fails the leak screen: classA.primary a-1 sources[0].noteText CONTENT_IDENTITY");
    }
    @Test void educationalWordsPassScreens() throws Exception {
        Input input = input("Bohr model; Juan Luna; token economy", "Claude Debussy; baseline vital signs", "synthetic");
        assertThat(BlindLeakRules.screenClassAFrozenInput(json.readValue(
                Files.readAllLines(input.manifests().get("classA.primary")).getFirst(), ClassACaseManifest.Case.class)))
                .isEmpty();
        assertThat(BlindLeakRules.screenClassBFrozenInput(json.readValue(
                Files.readAllLines(input.manifests().get("classB.primary")).getFirst(), ClassBCaseManifest.Case.class)))
                .isEmpty();
        AtomicBoolean invoked = new AtomicBoolean();
        Exception failure = null;
        try (StageCapLedger ledger = StageCapLedger.open(temp.resolve("positive-ledger.jsonl"),
                Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN), true)) {
            try {
                plan(input, true).dryRun((uri, method) -> {
                    invoked.set(true);
                    throw new java.io.IOException("transport called");
                }, ledger);
            } catch (Exception exception) {
                failure = exception;
                assertThat(exception).hasMessageNotContaining("Frozen input fails the leak screen");
            }
        }
        assertThat(invoked).as(String.valueOf(failure)).isTrue();
    }
}
