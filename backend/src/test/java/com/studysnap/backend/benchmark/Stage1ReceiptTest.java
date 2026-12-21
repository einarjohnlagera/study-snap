package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Sections 5, 7 and 10 paired-body and content-free receipt mutants. */
class Stage1ReceiptTest {
    private static final String CASE = "synthetic-case";
    private static final String HASH = "a".repeat(64);
    private static final String FREEZE = "b".repeat(64);
    private static final String HEAD = "c".repeat(40);
    private static final String CASE_SET = "d".repeat(64);
    private static final String MINI = "gpt-4.1-mini";
    private static final String LUNA = "gpt-6-luna";
    private static final String BASELINE_MINI = "BASELINE_MINI";
    private static final String WORKFLOW = "NOTE_ADAPTIVE";
    private static final String LUNA_ARM = "LUNA";
    private static final String CALL_INDEX_ZERO = "call index 0";
    private static final String FAKE_KEY = "fake-secret-key";
    private static final String CELL = "synthetic-cell";
    private static final String NOTE = "note";
    private static final String BASE_BODY = "{\"model\":\"gpt-4.1-mini\",\"input\":\"note\"}";
    @TempDir Path temp;
    private final ObjectMapper json = new ObjectMapper();

    private Stage1Receipt receipt(String arm, String model, String bodyHash) {
        Stage1Receipt.CaseRow row = new Stage1Receipt.CaseRow(CASE, WORKFLOW, HASH,
                CaseArmOutcome.State.COMPLETE, true, true, null, BigDecimal.ONE, BigDecimal.ONE,
                List.of(new Stage1Receipt.Signal("OK", 1, 4)), List.of(bodyHash));
        return new Stage1Receipt(HEAD, FREEZE, arm, model, StageCapLedger.Stage.STAGE_1,
                Instant.now(), Instant.now(), 3, false, CASE_SET, List.of(row), Map.of());
    }

    @Test void modelFieldAloneDoesNotChangeForwardedInputHash() throws Exception {
        String baseline = ArmAssertingInterceptor.modelRemovedDigest(
                json.readTree(BASE_BODY));
        String candidate = ArmAssertingInterceptor.modelRemovedDigest(
                json.readTree("{\"model\":\"gpt-6-luna\",\"input\":\"note\"}"));
        assertThat(baseline).isEqualTo(candidate);
        assertThat(Stage1Receipt.compare(receipt(BASELINE_MINI, MINI, baseline),
                receipt(LUNA_ARM, LUNA, candidate)).getFirst().result())
                .isEqualTo(Stage1Receipt.Comparison.MATCH);
    }

    @Test void oneCharacterInputDifferenceIsInconclusiveAndNamesCallIndex() throws Exception {
        String baseline = ArmAssertingInterceptor.modelRemovedDigest(
                json.readTree(BASE_BODY));
        String candidate = ArmAssertingInterceptor.modelRemovedDigest(
                json.readTree("{\"model\":\"gpt-6-luna\",\"input\":\"notf\"}"));
        Stage1Receipt.CaseComparison result = Stage1Receipt.compare(
                receipt(BASELINE_MINI, MINI, baseline), receipt(LUNA_ARM, LUNA, candidate)).getFirst();
        assertThat(result.result()).isEqualTo(Stage1Receipt.Comparison.INCONCLUSIVE);
        assertThat(result.deviation()).isInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessageContaining(CASE).hasMessageContaining(CALL_INDEX_ZERO);
    }

    @Test void stubbedForwardedRequestsCompareAfterRemovingOnlyModel() throws Exception {
        Stage1Receipt baseline = forwarded(MINI, NOTE, "baseline");
        Stage1Receipt.Signal signal = baseline.cases().getFirst().llmCalls().getFirst();
        assertThat(signal.groupId()).isEqualTo(CASE);
        String signalJson = json.writeValueAsString(signal);
        assertThat(signalJson).contains("\"groupId\":\"" + CASE + "\"")
                .doesNotContain("\"input\"", "\"body\"", BASE_BODY);
        Stage1Receipt modelOnly = forwarded(LUNA, NOTE, "candidate-same");
        Stage1Receipt oneCharacter = forwarded(LUNA, "notf", "candidate-different");
        assertThat(Stage1Receipt.compare(baseline, modelOnly).getFirst().result())
                .isEqualTo(Stage1Receipt.Comparison.MATCH);
        Stage1Receipt.CaseComparison mismatch = Stage1Receipt.compare(baseline, oneCharacter).getFirst();
        assertThat(mismatch.result()).isEqualTo(Stage1Receipt.Comparison.INCONCLUSIVE);
        assertThat(mismatch.deviation()).hasMessageContaining(CASE).hasMessageContaining(CALL_INDEX_ZERO);
    }

    private Stage1Receipt forwarded(String model, String inputText, String folder) throws Exception {
        var input = new StageRunner.RunInput(model, FAKE_KEY, StageCapLedger.Stage.STAGE_1,
                Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN),
                Map.of(CELL, new ForecastReservation(1_000, 1_000,
                        BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE)),
                BigDecimal.ONE, BigDecimal.ONE, null, temp.resolve(folder));
        var factory = (org.springframework.http.client.ClientHttpRequestFactory) (uri, method) ->
                new MockClientHttpRequest(method, uri) {
                    @Override protected org.springframework.http.client.ClientHttpResponse executeInternal() {
                        String response = "{\"output_text\":\"ok\",\"usage\":{\"input_tokens\":1,\"output_tokens\":1}}";
                        return new MockClientHttpResponse(response.getBytes(java.nio.charset.StandardCharsets.UTF_8), 200);
                    }
                };
        StageRunner.CaseCall call = new StageRunner.CaseCall() {
            @Override public String id() { return CASE; }
            @Override public String cellId() { return CELL; }
            @Override public String generationId() { return CASE; }
            @Override public StageRunner.CallResult execute(org.springframework.web.client.RestClient client,
                    com.studysnap.backend.config.StudySnapProperties properties,
                    ArmAssertingInterceptor path) {
                client.post().uri("/responses").body(Map.of("model", model, "input", inputText))
                        .retrieve().toBodilessEntity();
                return new StageRunner.CallResult(true, Set.of(), null);
            }
        };
        StageRunner.RunSummary run = StageRunner.run(input, factory, List.of(call));
        var freeze = new FreezeRecord(HEAD, HASH, HASH, Map.of(), Map.of(), Map.of(), Map.of(),
                java.time.LocalDate.of(2026, 11, 14));
        return Stage1Receipt.fromRun(FreezeGuard.dryEvidence(freeze, FREEZE, HEAD), BASELINE_MINI,
                model, StageCapLedger.Stage.STAGE_1, Instant.now(), CASE_SET,
                Map.of(CASE, HASH), Map.of(CASE, WORKFLOW), run);
    }

    @Test void missingAttemptOneHashCannotPass() {
        Stage1Receipt baseline = receipt(BASELINE_MINI, MINI, HASH);
        Stage1Receipt.CaseRow row = new Stage1Receipt.CaseRow(CASE, WORKFLOW, HASH,
                CaseArmOutcome.State.COMPLETE, true, true, null, BigDecimal.ONE, BigDecimal.ONE,
                List.of(), List.of());
        Stage1Receipt candidate = new Stage1Receipt(HEAD, FREEZE, LUNA_ARM, LUNA,
                StageCapLedger.Stage.STAGE_1, Instant.now(), Instant.now(), 3, false,
                CASE_SET, List.of(row), Map.of());
        assertThat(Stage1Receipt.compare(baseline, candidate).getFirst().result())
                .isEqualTo(Stage1Receipt.Comparison.INCONCLUSIVE);
    }

    @Test void retryBodiesStayInCallsButOutOfFrozenAttemptOneHashes() {
        Stage1Receipt noRetry = syntheticRetryReceipt(false, "original");
        Stage1Receipt retried = syntheticRetryReceipt(true, "rejected answer A");
        Stage1Receipt recheck = syntheticRetryReceipt(true, "different rejected answer B");
        assertThat(retried.cases().getFirst().attempt1BodyHashes())
                .isEqualTo(noRetry.cases().getFirst().attempt1BodyHashes());
        assertThat(retried.cases().getFirst().llmCalls()).extracting(Stage1Receipt.Signal::groupId)
                .containsExactly(CASE + "-seq-1", CASE + "-cretry-1", CASE + "-cretry-2");
        assertThat(Stage1Receipt.compare(retried, recheck).getFirst().result())
                .isEqualTo(Stage1Receipt.Comparison.MATCH);
    }

    private Stage1Receipt syntheticRetryReceipt(boolean retries, String retryBody) {
        List<ArmAssertingInterceptor.CallReceipt> calls = new java.util.ArrayList<>();
        List<AttemptOutcome> attempts = new java.util.ArrayList<>();
        calls.add(syntheticCall(CASE + "-seq-1", "frozen-main"));
        attempts.add(new AttemptOutcome(CASE + "-seq-1", 1, AttemptOutcome.Kind.OK, true,
                BigDecimal.ONE, BigDecimal.ONE));
        if (retries) {
            for (int index = 1; index <= 2; index++) {
                String group = CASE + "-cretry-" + index;
                calls.add(syntheticCall(group, retryBody + index));
                attempts.add(new AttemptOutcome(group, 1, AttemptOutcome.Kind.OK, index == 1,
                        BigDecimal.ONE, BigDecimal.ONE));
            }
        }
        var outcome = CaseArmOutcome.classify(CASE, attempts, true, false, null);
        var run = new StageRunner.RunSummary(List.of(outcome),
                new StageCapLedger(Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN)),
                Map.of(CASE, calls));
        var freeze = new FreezeRecord(HEAD, HASH, HASH, Map.of(), Map.of(), Map.of(), Map.of(),
                java.time.LocalDate.of(2026, 11, 14));
        return Stage1Receipt.fromRun(FreezeGuard.dryEvidence(freeze, FREEZE, HEAD), BASELINE_MINI,
                MINI, StageCapLedger.Stage.STAGE_1, Instant.now(), CASE_SET,
                Map.of(CASE, HASH), Map.of(CASE, WORKFLOW), run);
    }

    private ArmAssertingInterceptor.CallReceipt syntheticCall(String group, String body) {
        var call = new MeteringInterceptor.Call(group, WORKFLOW + ":synthetic", 1, 1, 200,
                null, 0, List.of(), 0, true, 1, 1, 0, BigDecimal.ONE, BigDecimal.ONE, null, false);
        return new ArmAssertingInterceptor.CallReceipt(call, 1, HASH,
                ArmAssertingInterceptor.digest(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test void lunaNeedsMatchingBaselineCoverage() {
        Stage1Receipt baseline = receipt(BASELINE_MINI, MINI, HASH);
        var freeze = new FreezeRecord(HEAD, HASH, HASH, Map.of(), Map.of(),
                Map.of(BASELINE_MINI, new FreezeRecord.Arm(MINI, List.of(WORKFLOW))),
                Map.of("INTERACTIVE_QUIZ", MINI),
                java.time.LocalDate.of(2026, 11, 14));
        List<Stage1Receipt> none = List.of();
        List<Stage1Receipt> one = List.of(baseline);
        Map<String, String> hashes = Map.of(CASE, HASH);
        assertThatThrownBy(() -> Stage1Receipt.requireCompleteBaselines(none, CASE_SET,
                hashes, freeze, FREEZE, HEAD))
                .isInstanceOf(Stage1Receipt.ProtocolDeviation.class);
        assertThatThrownBy(() -> Stage1Receipt.requireCompleteBaselines(one, "wrong",
                hashes, freeze, FREEZE, HEAD))
                .isInstanceOf(Stage1Receipt.ProtocolDeviation.class);
        Stage1Receipt.requireCompleteBaselines(one, CASE_SET, hashes, freeze, FREEZE, HEAD);
    }

    private Stage1Receipt.CaseRow coverageRow(String id, CaseArmOutcome.State state,
            boolean success, String failure) {
        return new Stage1Receipt.CaseRow(id, WORKFLOW, HASH, state, success, success,
                failure, BigDecimal.ONE, BigDecimal.ONE,
                List.of(new Stage1Receipt.Signal(failure == null ? "SUCCESS" : failure, 1, 4)),
                List.of(HASH), null, null,
                failure == null ? null : "thrown=none;terminals=" + failure + ":1;rule=R1;delivered=0/1");
    }

    private Stage1Receipt coverageReceipt(String arm, String model, List<Stage1Receipt.CaseRow> rows,
            boolean unreconciled, String head, String freezeHash) {
        return new Stage1Receipt(head, freezeHash, arm, model, StageCapLedger.Stage.STAGE_1,
                Instant.EPOCH, Instant.EPOCH, rows.size(), unreconciled, CASE_SET, rows, Map.of());
    }

    private FreezeRecord coverageFreeze() {
        return new FreezeRecord(HEAD, HASH, HASH, Map.of(), Map.of(),
                Map.of(BASELINE_MINI, new FreezeRecord.Arm(MINI, List.of(WORKFLOW)),
                        "BASELINE_41", new FreezeRecord.Arm("gpt-4.1", List.of(WORKFLOW))),
                Map.of(WORKFLOW, MINI), java.time.LocalDate.of(2026, 11, 14));
    }

    private void requireCoverage(List<Stage1Receipt> receipts, Map<String, String> planned) {
        Stage1Receipt.requireCompleteBaselines(receipts, CASE_SET, planned, coverageFreeze(), FREEZE, HEAD);
    }

    @Test void completeAndFailedParseAndTimeoutCoverPlannedCasesWithoutChangingComplete() {
        List<Stage1Receipt.CaseRow> rows = List.of(
                coverageRow("ok", CaseArmOutcome.State.COMPLETE, true, null),
                coverageRow("parse", CaseArmOutcome.State.FAILED, false, "SCHEMA_OR_PARSE"),
                coverageRow("timeout", CaseArmOutcome.State.FAILED, false, "TIMEOUT"));
        Stage1Receipt baseline = coverageReceipt(BASELINE_MINI, MINI, rows, false, HEAD, FREEZE);
        assertThat(baseline.complete()).isFalse();
        assertThat(baseline.coversPlannedCases()).isTrue();
        requireCoverage(List.of(baseline), Map.of("ok", HASH, "parse", HASH, "timeout", HASH));
    }

    @Test void failedBaselineComparisonMatchesFrozenInputOnly() {
        Stage1Receipt failed = coverageReceipt(BASELINE_MINI, MINI,
                List.of(coverageRow(CASE, CaseArmOutcome.State.FAILED, false, "TIMEOUT")),
                false, HEAD, FREEZE);
        Stage1Receipt candidate = receipt(LUNA_ARM, LUNA, HASH);
        Stage1Receipt.CaseComparison comparison = Stage1Receipt.compare(failed, candidate).getFirst();
        assertThat(comparison.result()).isEqualTo(Stage1Receipt.Comparison.MATCH);
        assertThat(comparison.deviation()).isNull();
    }

    @Test void inconclusiveAndUnreconciledReceiptsNeverCoverPlannedCases() {
        Stage1Receipt.CaseRow inconclusive = coverageRow(CASE, CaseArmOutcome.State.INCONCLUSIVE,
                false, "TIMEOUT");
        Stage1Receipt badState = coverageReceipt(BASELINE_MINI, MINI, List.of(inconclusive), false, HEAD, FREEZE);
        Stage1Receipt unreconciled = coverageReceipt(BASELINE_MINI, MINI,
                List.of(coverageRow(CASE, CaseArmOutcome.State.FAILED, false, "TIMEOUT")), true, HEAD, FREEZE);
        for (Stage1Receipt baseline : List.of(badState, unreconciled)) {
            assertThat(baseline.coversPlannedCases()).isFalse();
            assertThatThrownBy(() -> requireCoverage(List.of(baseline), Map.of(CASE, HASH)))
                    .isInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                    .hasMessage("LUNA requires complete matching baseline receipt");
        }
    }

    @Test void failedRowRequiresFailureClassAndFalseFinalSuccess() {
        Stage1Receipt.CaseRow missingClass = coverageRow(CASE, CaseArmOutcome.State.FAILED, false, null);
        Stage1Receipt.CaseRow success = coverageRow(CASE, CaseArmOutcome.State.FAILED, true, "TIMEOUT");
        for (Stage1Receipt.CaseRow row : List.of(missingClass, success)) {
            Stage1Receipt baseline = coverageReceipt(BASELINE_MINI, MINI, List.of(row), false, HEAD, FREEZE);
            assertThatThrownBy(() -> requireCoverage(List.of(baseline), Map.of(CASE, HASH)))
                    .isInstanceOf(Stage1Receipt.ProtocolDeviation.class);
        }
    }

    @Test void coverageStillRequiresThePlannedSetAndNoDuplicateAcrossReceipts() {
        Stage1Receipt baseline = coverageReceipt(BASELINE_MINI, MINI,
                List.of(coverageRow(CASE, CaseArmOutcome.State.FAILED, false, "TIMEOUT")), false, HEAD, FREEZE);
        assertThatThrownBy(() -> requireCoverage(List.of(baseline), Map.of(CASE, HASH, "missing", HASH)))
                .isInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessage("LUNA baseline receipts do not cover the planned case set");
        Stage1Receipt second = coverageReceipt("BASELINE_41", "gpt-4.1", baseline.cases(), false, HEAD, FREEZE);
        assertThatThrownBy(() -> requireCoverage(List.of(baseline, second), Map.of(CASE, HASH)))
                .isInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessage("Duplicate baseline case " + CASE);
    }

    @Test void coverageStillRequiresMatchingHeadFreezeAndModel() {
        Stage1Receipt.CaseRow row = coverageRow(CASE, CaseArmOutcome.State.FAILED, false, "TIMEOUT");
        for (Stage1Receipt baseline : List.of(
                coverageReceipt(BASELINE_MINI, MINI, List.of(row), false, "wrong", FREEZE),
                coverageReceipt(BASELINE_MINI, MINI, List.of(row), false, HEAD, "wrong"),
                coverageReceipt(BASELINE_MINI, "wrong", List.of(row), false, HEAD, FREEZE)))
            assertThatThrownBy(() -> requireCoverage(List.of(baseline), Map.of(CASE, HASH)))
                    .isInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                    .hasMessage("LUNA requires complete matching baseline receipt");
    }

    @Test void receiptContainsRequiredProvenanceAndNoPrivateMarkers() throws Exception {
        String privateBody = "{\"model\":\"gpt-4.1-mini\",\"input\":\"request-body-marker private-note-marker fake-secret-key\"}";
        String normalized = ArmAssertingInterceptor.modelRemovedDigest(json.readTree(privateBody));
        MeteringInterceptor.Call raw = new MeteringInterceptor.Call(CASE, WORKFLOW + ":synthetic",
                1, 4, 200, json.readTree("{\"input_tokens\":1,\"output_tokens\":1}"),
                0, List.of(), 0, true, 1, 1, 0, BigDecimal.ONE, BigDecimal.ONE,
                FAKE_KEY + " private-note-marker request-body-marker", false);
        var call = new ArmAssertingInterceptor.CallReceipt(raw, 1,
                ArmAssertingInterceptor.digest(privateBody.getBytes(java.nio.charset.StandardCharsets.UTF_8)), normalized);
        var attempt = new AttemptOutcome(CASE, 1, AttemptOutcome.Kind.OK, false,
                BigDecimal.ONE, BigDecimal.ONE);
        var outcome = CaseArmOutcome.classify(CASE, List.of(attempt), true, false, null);
        var freeze = new FreezeRecord(HEAD, HASH, HASH, Map.of(), Map.of(), Map.of(), Map.of(),
                java.time.LocalDate.of(2026, 11, 14));
        var run = new StageRunner.RunSummary(List.of(outcome),
                new StageCapLedger(Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.TEN)),
                Map.of(CASE, List.of(call)));
        Stage1Receipt receipt = Stage1Receipt.fromRun(FreezeGuard.dryEvidence(freeze, FREEZE, HEAD),
                BASELINE_MINI, MINI, StageCapLedger.Stage.STAGE_1, Instant.now(), CASE_SET,
                Map.of(CASE, HASH), Map.of(CASE, WORKFLOW), run);
        Path file = temp.resolve("receipt.json");
        receipt.write(file);
        String written = Files.readString(file);
        assertThat(written).contains(HEAD, FREEZE, "ledgerRecordCount", "manifestRowSha256",
                "attempt1BodyHashes", "firstAttemptClean", "conservativeUsd", "billedUsd");
        assertThat(written).doesNotContain(FAKE_KEY, "request-body-marker", "private-note-marker");
        assertThat(Stage1Receipt.read(file)).isEqualTo(receipt);
    }

    @Test void receiptRejectsUnknownField() throws Exception {
        Path file = temp.resolve("unknown-receipt.json");
        receipt(BASELINE_MINI, MINI, HASH).write(file);
        String content = Files.readString(file);
        Files.writeString(file, content.substring(0, content.length() - 1) + ",\"unknown\":true}");
        assertThatThrownBy(() -> Stage1Receipt.read(file))
                .isInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessageContaining("malformed baseline receipt");
    }
}
