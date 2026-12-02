package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.studysnap.backend.exception.AppException;
import com.studysnap.backend.dto.QuizItem;
import com.studysnap.backend.entity.LearnerLevel;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Receipt-only evidence: producer grammar, old rows, and the reporting-reader boundary. */
class FailureEvidenceReceiptTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String CASE = "synthetic-evidence";
    private static final String FAILURE = "UNKNOWN";
    private static final String ZERO = "thrown=none;terminals=none;rule=ZERO;delivered=0/1";
    private static final String HARNESS = "thrown=SyntheticHarnessFailure;rule=HARNESS";
    private static final String SOURCE_DIRECTORY = "backend/src/test/java/com/studysnap/backend/benchmark";
    @TempDir Path temp;

    private static final class SyntheticHarnessFailure extends RuntimeException {}
    private static final class Dollar$Failure extends RuntimeException {}
    private record Reader(int count, String reason) {}

    private static Stage1Receipt.CaseRow row(CaseArmOutcome.State state, String failure, String evidence) {
        return new Stage1Receipt.CaseRow(CASE, "NOTE_ADAPTIVE", "hash", state, false, false,
                failure, BigDecimal.ZERO, BigDecimal.ZERO, List.of(), List.of(), null, null, evidence);
    }

    private static RecheckReceipt.Repeat repeat(String failure, String evidence) {
        return new RecheckReceipt.Repeat(1, failure, RouteVerdictCalculator.Evidence.SCORED,
                null, null, null, false, null, evidence);
    }

    private static Stage1Receipt stage(Stage1Receipt.CaseRow row) {
        return new Stage1Receipt("head", "freeze", "BASELINE_MINI", "model",
                StageCapLedger.Stage.STAGE_1, Instant.EPOCH, Instant.EPOCH, 0, false,
                "set", List.of(row), Map.of(), null);
    }

    private static RecheckReceipt recheck(String evidence) {
        return new RecheckReceipt("head", "freeze", "LUNA", "model", Set.of(FAILURE),
                List.of(new RecheckReceipt.Case(CASE, FAILURE,
                        List.of(repeat(FAILURE, evidence), new RecheckReceipt.Repeat(2, FAILURE,
                                RouteVerdictCalculator.Evidence.SCORED, null, null, null)))), "set");
    }

    private Stage1Receipt fromClassification(ClassAFailureClassifier.Classification classification,
            List<ArmAssertingInterceptor.CallReceipt> calls, List<AttemptOutcome> attempts) {
        CaseArmOutcome outcome = CaseArmOutcome.classify(CASE, attempts, false, false,
                classification.failureClass(), classification.deliveredCount(), classification.sourceEvidence());
        StageRunner.RunSummary run = new StageRunner.RunSummary(List.of(outcome),
                new StageCapLedger(Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.ONE)),
                Map.of(CASE, calls));
        return Stage1Receipt.fromRun(FreezeGuard.dryEvidence(null, "hash", "head"),
                "BASELINE_MINI", "model", StageCapLedger.Stage.STAGE_1, Instant.EPOCH,
                "set", Map.of(CASE, "hash"), Map.of(CASE, "NOTE_ADAPTIVE"), run);
    }

    private static ClassAFailureClassifier.Classification zero(RuntimeException thrown) {
        return ClassAFailureClassifier.classify(thrown, List.of(),
                new StageRunner.CallResult(false, Set.of(), FAILURE), 0, false, 1, true, CASE, false);
    }

    @Test void realClassifierZeroAndExceptionNamesSurviveFromRunAndRoundTrip() throws Exception {
        for (RuntimeException thrown : List.of(new RuntimeException() {}, new Dollar$Failure(),
                new AppException(null, "synthetic", HttpStatus.BAD_GATEWAY))) {
            Stage1Receipt receipt = fromClassification(zero(thrown), List.of(), List.of());
            String evidence = receipt.cases().getFirst().failureEvidence();
            assertThat(evidence).isEqualTo(zero(thrown).sourceEvidence());
            Path file = temp.resolve("producer-" + thrown.getClass().getName().replace('$', '_') + ".json");
            receipt.write(file);
            assertThat(Stage1Receipt.read(file).cases().getFirst().failureEvidence()).isEqualTo(evidence);
        }
        assertThat(fromClassification(zero(null), List.of(), List.of()).cases().getFirst().failureEvidence())
                .isEqualTo(ZERO);
    }

    @Test void realClassifierWithSixtyFourTerminalsSurvivesFromRun() {
        List<ArmAssertingInterceptor.CallReceipt> calls = new ArrayList<>();
        List<AttemptOutcome> attempts = new ArrayList<>();
        List<String> groups = new ArrayList<>();
        List<AttemptOutcome.Kind> kinds = new ArrayList<>();
        List<Integer> numbers = new ArrayList<>();
        for (int index = 0; index < 64; index++) {
            String group = CASE + "-seq-" + (index + 1);
            var call = new MeteringInterceptor.Call(group, "synthetic", 1, 0, 0, null, 0,
                    List.of(), 0, false, 0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO,
                    "", false, null, null);
            calls.add(new ArmAssertingInterceptor.CallReceipt(call, 1, "digest"));
            attempts.add(new AttemptOutcome(group, 1, AttemptOutcome.Kind.OK, false,
                    BigDecimal.ZERO, BigDecimal.ZERO));
            groups.add(group);
            kinds.add(AttemptOutcome.Kind.OK);
            numbers.add(1);
        }
        StageRunner.CallResult signals = new StageRunner.CallResult(false, Set.of(), null,
                groups, Set.of(), kinds, numbers);
        var classification = ClassAFailureClassifier.classify(null, calls, signals,
                0, false, 64, true, CASE, false);
        Stage1Receipt receipt = fromClassification(classification, calls, attempts);
        assertThat(receipt.cases().getFirst().failureEvidence()).isEqualTo(classification.sourceEvidence());
        assertThat(receipt.cases().getFirst().failureEvidence().split("SUCCESS:0", -1)).hasSize(65);
    }

    @Test void inconclusiveEvidenceAndNullableRowsAreAccepted() {
        CaseArmOutcome stopped = CaseArmOutcome.classify(CASE, List.of(), false, true,
                FAILURE, null, ZERO);
        StageRunner.RunSummary run = new StageRunner.RunSummary(List.of(stopped),
                new StageCapLedger(Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.ONE)), Map.of());
        Stage1Receipt receipt = Stage1Receipt.fromRun(FreezeGuard.dryEvidence(null, "hash", "head"),
                "BASELINE_MINI", "model", StageCapLedger.Stage.STAGE_1, Instant.EPOCH,
                "set", Map.of(CASE, "hash"), Map.of(CASE, "NOTE_ADAPTIVE"), run);
        assertThat(receipt.cases().getFirst().state()).isEqualTo(CaseArmOutcome.State.INCONCLUSIVE);
        assertThat(receipt.cases().getFirst().failureEvidence()).isEqualTo(ZERO);
        assertThat(row(CaseArmOutcome.State.FAILED, FAILURE, null).failureEvidence()).isNull();
        assertThat(repeat(FAILURE, null).failureEvidence()).isNull();
    }

    @Test void realClassBAdapterLeavesReceiptEvidenceNull() throws Exception {
        var item = new ClassBCaseManifest.Case(CASE, ClassBCaseManifest.Workflow.STUDY_TIP,
                "synthetic", false, null, null, null, null, null, null, null,
                null, null, null);
        AbstractClassBAdapter adapter = new AbstractClassBAdapter(item, item.workflow()) {
            @Override protected void prepare(ClassBServiceHarness harness) {}
            @Override protected String invoke(ClassBServiceHarness harness) {
                throw new SyntheticHarnessFailure();
            }
        };
        StageRunner.RunInput input = new StageRunner.RunInput("model", "synthetic-token",
                StageCapLedger.Stage.STAGE_1, Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.ONE),
                Map.of(adapter.cellId(), new ForecastReservation(1_000, 1_000,
                        BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE)),
                BigDecimal.ONE, BigDecimal.ONE, null, temp.resolve("class-b-run"));
        StageRunner.RunSummary run = StageRunner.run(input,
                (uri, method) -> new MockClientHttpRequest(method, uri), List.of(adapter));
        assertThat(run.outcomes().getFirst().failureClass()).isEqualTo("SyntheticHarnessFailure");
        assertThat(run.outcomes().getFirst().failureEvidence()).isNull();
        Stage1Receipt receipt = Stage1Receipt.fromRun(FreezeGuard.dryEvidence(null, "hash", "head"),
                "BASELINE_MINI", "model", StageCapLedger.Stage.STAGE_1, Instant.EPOCH,
                "set", Map.of(CASE, "hash"), Map.of(CASE, "STUDY_TIP"), run);
        assertThat(receipt.cases().getFirst().failureEvidence()).isNull();
    }

    @Test void realAdapterHarnessEvidenceSurvivesFromRun() throws Exception {
        var source = new ClassACaseManifest.Source("Cells", "Synthetic source", "Cell boundary",
                List.of("membrane"), List.of("cells"), "Biology", "Biology", null,
                LearnerLevel.COLLEGE);
        var item = new ClassACaseManifest.Case(CASE, ClassACaseManifest.Workflow.NOTE_ADAPTIVE,
                "synthetic", LearnerLevel.COLLEGE, null, "Biology", false,
                List.of(source), 1, null, false);
        AbstractClassAAdapter adapter = new AbstractClassAAdapter(item, item.workflow()) {
            @Override protected List<QuizItem> invoke(ClassAServiceHarness harness) { return List.of(); }
            @Override protected boolean requestCountsMatch(List<ArmAssertingInterceptor.CallReceipt> receipts,
                    StageRunner.CallResult result) { throw new SyntheticHarnessFailure(); }
        };
        StageRunner.RunInput input = new StageRunner.RunInput("model", "synthetic-token",
                StageCapLedger.Stage.STAGE_1, Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.ONE),
                Map.of(adapter.cellId(), new ForecastReservation(1_000, 1_000,
                        BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE)),
                BigDecimal.ONE, BigDecimal.ONE, null, temp.resolve("harness-run"));
        StageRunner.RunSummary run = StageRunner.run(input,
                (uri, method) -> new MockClientHttpRequest(method, uri), List.of(adapter));
        assertThat(run.outcomes().getFirst().failureEvidence()).isEqualTo(HARNESS);
        Stage1Receipt receipt = Stage1Receipt.fromRun(FreezeGuard.dryEvidence(null, "hash", "head"),
                "BASELINE_MINI", "model", StageCapLedger.Stage.STAGE_1, Instant.EPOCH,
                "set", Map.of(CASE, "hash"), Map.of(CASE, "NOTE_ADAPTIVE"), run);
        assertThat(receipt.cases().getFirst().failureEvidence()).isEqualTo(HARNESS);
    }

    @Test void canonicalConstructorsRejectStateClassAndContentViolations() {
        assertThatThrownBy(() -> row(CaseArmOutcome.State.COMPLETE, FAILURE, ZERO))
                .isInstanceOf(Stage1Receipt.InvalidFailureEvidence.class);
        assertThatThrownBy(() -> row(CaseArmOutcome.State.FAILED, null, ZERO))
                .isInstanceOf(Stage1Receipt.InvalidFailureEvidence.class);
        assertThatThrownBy(() -> repeat(null, ZERO))
                .isInstanceOf(Stage1Receipt.InvalidFailureEvidence.class);
        for (String evidence : List.of("", HARNESS + ";msg=x", ZERO + ";other=1", "content")) {
            assertThatThrownBy(() -> row(CaseArmOutcome.State.FAILED, FAILURE, evidence))
                    .isInstanceOf(Stage1Receipt.InvalidFailureEvidence.class);
            assertThatThrownBy(() -> repeat(FAILURE, evidence))
                    .isInstanceOf(Stage1Receipt.InvalidFailureEvidence.class);
        }
        assertThat(row(CaseArmOutcome.State.FAILED, FAILURE, HARNESS).failureEvidence())
                .isEqualTo(HARNESS);
    }

    private static String capped(int length) {
        String suffix = ";rule=R1;delivered=0/1";
        for (int nameLength = 0; nameLength <= 128; nameLength++) {
            String prefix = "thrown=" + "A".repeat(nameLength) + ";terminals=";
            int first = prefix.length() + "SUCCESS:0".length() + suffix.length();
            if (length >= first && (length - first) % ",SUCCESS:0".length() == 0)
                return prefix + "SUCCESS:0" + ",SUCCESS:0".repeat((length - first) / ",SUCCESS:0".length()) + suffix;
        }
        throw new AssertionError("No grammar-valid length " + length);
    }

    @Test void exactCapBoundaryAccepts8192AndRejects8193() {
        String atCap = capped(8192);
        String overCap = capped(8193);
        assertThat(atCap).hasSize(8192);
        assertThat(overCap).hasSize(8193);
        assertThat(row(CaseArmOutcome.State.FAILED, FAILURE, atCap).failureEvidence()).isEqualTo(atCap);
        assertThat(repeat(FAILURE, atCap).failureEvidence()).isEqualTo(atCap);
        assertThatThrownBy(() -> row(CaseArmOutcome.State.FAILED, FAILURE, overCap))
                .isInstanceOf(Stage1Receipt.InvalidFailureEvidence.class);
        assertThatThrownBy(() -> repeat(FAILURE, overCap))
                .isInstanceOf(Stage1Receipt.InvalidFailureEvidence.class);
    }

    @Test void grammarTokenBoundsAreExact() {
        String longName = "A".repeat(128);
        String longCode = "B".repeat(64);
        String valid = "thrown=" + longName + ";code=" + longCode
                + ";terminals=SUCCESS:999;rule=R5;delivered=999999/999999;retries=999999";
        assertThat(row(CaseArmOutcome.State.FAILED, FAILURE, valid).failureEvidence()).isEqualTo(valid);
        assertThat(repeat(FAILURE, valid).failureEvidence()).isEqualTo(valid);
        for (String invalid : List.of(
                valid.replace(longName, longName + "A"),
                valid.replace(longCode, longCode + "B"),
                valid.replace("SUCCESS:999", "SUCCESS:1000"),
                valid.replace("delivered=999999/999999", "delivered=1000000/999999"),
                valid.replace("retries=999999", "retries=0"))) {
            assertThatThrownBy(() -> row(CaseArmOutcome.State.FAILED, FAILURE, invalid))
                    .isInstanceOf(Stage1Receipt.InvalidFailureEvidence.class);
            assertThatThrownBy(() -> repeat(FAILURE, invalid))
                    .isInstanceOf(Stage1Receipt.InvalidFailureEvidence.class);
        }
    }

    @Test void invalidEvidenceIsRefusedOnReadByBothReceiptWrappers() throws Exception {
        Path stageFile = temp.resolve("stage-invalid.json");
        Files.writeString(stageFile, JSON.writeValueAsString(stage(row(CaseArmOutcome.State.FAILED,
                FAILURE, ZERO))).replace(ZERO, HARNESS + ";msg=x"));
        assertThatThrownBy(() -> Stage1Receipt.read(stageFile))
                .isInstanceOf(Stage1Receipt.ProtocolDeviation.class);
        Path recheckFile = temp.resolve("recheck-invalid.json");
        Files.writeString(recheckFile, JSON.writeValueAsString(recheck(ZERO))
                .replace(ZERO, HARNESS + ";msg=x"));
        assertThatThrownBy(() -> RecheckReceipt.read(recheckFile))
                .isInstanceOf(DeliveredOutputs.InvalidOutput.class);
    }

    @Test void onlyThreeHarnessSitesReadTheOutcomeEvidence() throws Exception {
        Map<String, Reader> allowed = Map.of(
                "StageRunner.java", new Reader(1, "Carries adapter evidence into the in-memory outcome"),
                "Stage1Receipt.java", new Reader(1, "Persists stage outcome evidence in its private receipt"),
                "RecheckRunner.java", new Reader(1, "Persists repeat outcome evidence in its private receipt"));
        Path directory = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())
                .resolve(SOURCE_DIRECTORY);
        int inspected = 0;
        try (var files = Files.list(directory)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")
                    && !path.toString().endsWith("Test.java")).toList()) {
                inspected++;
                String source = Files.readString(file);
                int count = source.split("\\.failureEvidence\\(\\)", -1).length - 1;
                Reader reader = allowed.get(file.getFileName().toString());
                assertThat(count).as(file.getFileName().toString())
                        .isEqualTo(reader == null ? 0 : reader.count());
            }
        }
        assertThat(inspected).isPositive();
        for (var entry : allowed.entrySet()) {
            assertThat(Files.isRegularFile(directory.resolve(entry.getKey()))).isTrue();
            assertThat(entry.getValue().reason()).isNotBlank();
        }
    }

    /** Release-session audit addition (AX-2): two surviving mutants (dropping the CONSISTENCY_UNSEPARATED rule
     *  alternative; dropping the UNKNOWN terminal outcome). EVERY rule token and EVERY terminal outcome the
     *  classifier can emit must be accepted, and an unknown token refused. */
    @Test void everyClassifierRuleAndTerminalOutcomeIsAccepted() {
        for (String rule : java.util.List.of("ZERO", "ALIGNMENT", "REJECTION", "COUNT", "THROWN",
                "CONSISTENCY_UNSEPARATED", "CONSISTENCY", "R1", "R2", "R3", "R4", "R5", "SUCCESS"))
            Stage1Receipt.validateFailureEvidence(CaseArmOutcome.State.FAILED, "UNKNOWN",
                    "thrown=none;terminals=HTTP_ERROR:503;rule=" + rule + ";delivered=0/5;retries=1");
        for (String outcome : java.util.List.of("HTTP_ERROR", "TIMEOUT", "SCHEMA_OR_PARSE", "SUCCESS", "UNKNOWN"))
            Stage1Receipt.validateFailureEvidence(CaseArmOutcome.State.FAILED, "UNKNOWN",
                    "thrown=none;terminals=" + outcome + ":200;rule=R1;delivered=0/5");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> Stage1Receipt.validateFailureEvidence(
                CaseArmOutcome.State.FAILED, "UNKNOWN", "thrown=none;terminals=none;rule=R6;delivered=0/5"))
                .isInstanceOf(Stage1Receipt.InvalidFailureEvidence.class);
    }
}
