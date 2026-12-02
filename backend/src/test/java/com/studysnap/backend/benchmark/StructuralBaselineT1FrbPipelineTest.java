package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StructuralBaselineT1FrbPipelineTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String CASE = "a-three";
    private static final String WORKFLOW = "NOTE_ADAPTIVE";
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String ARM = "LUNA";
    private static final String SHORT = "SHORT_DELIVERY";
    private static final String SCHEMA = "SCHEMA_OR_PARSE";
    private static final String HTTP = "HTTP_ERROR";
    private static final String CASES_FIELD = "cases";
    private static final String OUTCOME_FIELD = "outcome";
    private static final String CASE_ID_FIELD = "caseId";
    private static final String ID_FIELD = "id";
    private static final String STATE_FIELD = "state";
    private static final String CALLS_FIELD = "llmCalls";
    private static final String MANIFEST_HASH_FIELD = "manifestRowSha256";
    private static final String OUTPUT_HASH_FIELD = "deliveredOutputSha256";
    private static final String FAILED_VALUE = "FAILED";
    private static final String FINAL_SUCCESS_FIELD = "finalSuccess";
    private static final String FAILURE_CLASS_FIELD = "failureClass";
    private static final String ARM_FIELD = "arm";
    private static final String FILE_HASH_FIELD = "deliveredOutputsFileSha256";
    private static final String HASH_SUFFIX = ".sha256";
    private static final String FIRST_CLEAN_FIELD = "firstAttemptClean";
    private static final String HTTP_STATUS_FIELD = "httpStatus";
    private static final String TIP_CASE = "tip";
    private static final String TIP_WORKFLOW = "STUDY_TIP";
    private static final String ERROR_CODE = "C";
    private static final String ERROR_TYPE = "T";
    private static final String ATTEMPT_FIELD = "attempt";
    private static final String LATENCY_FIELD = "latencyMs";
    private static final String UNKNOWN_CLASS = "UNKNOWN";
    private static final String LONG_WORKFLOW = "LONG_EXAM";
    private static final String RECHECK_PREFIX = "recheck-";
    private static final String DELIVERED_FILE = "delivered-outputs.jsonl";
    private static final String RECHECK_RECEIPT_FILE = "recheck-receipt.json";
    private static final String NEWLINE = "\n";
    private static final String EXTRA = "extra";
    private static final String SUCCESS = "SUCCESS";
    @TempDir Path temp;
    private int fixtureIndex;

    private enum BaselineDefect {
        TRUNCATED, OVER_DELIVERY, FAILED_LINE, UNMETERED, NO_SUCCESS_CALL, NOT_FINAL_SUCCESS,
        FAILED_ROW, FAILED_BASELINE, STRAY_CLASS, ABSENT_ROW, INCONCLUSIVE_ROW
    }

    private FrbPipelineTest.Fixture fixture(int width) throws Exception {
        FrbPipelineTest builder = new FrbPipelineTest();
        Field directory = FrbPipelineTest.class.getDeclaredField("temp");
        directory.setAccessible(true);
        directory.set(builder, temp.resolve("fixture-" + ++fixtureIndex));
        return builder.fixture(false, 0, width, false, false, true);
    }

    private static void freezeFailure(ResultsPipeline.FrbRunInput run, String failure) throws Exception {
        FreezeRecord old = FreezeRecord.load(run.freeze());
        Set<String> eligible = Set.of(HTTP.equals(failure) ? RecheckPlan.PROVIDER_REJECTION : failure);
        FreezeRecord changed = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(),
                old.parametersSha256(), old.manifests(), old.prompts(), old.arms(),
                old.baselineModelsByRoute(), old.ownerApprovalDate(), eligible,
                old.evidenceMappingSha256(), old.compatibilitySuites(), old.costForecastUsdPerDeliveredCase());
        JSON.writeValue(run.freeze().toFile(), changed);
        Files.writeString(run.freeze().resolveSibling(run.freeze().getFileName() + HASH_SUFFIX),
                FreezeRecord.sha256(run.freeze()));
        String hash = FreezeRecord.sha256(run.freeze());
        for (ResultsPipeline.ArmFiles arm : List.of(run.baselineMini(), run.baseline41(), run.candidate())) {
            ObjectNode receipt = (ObjectNode) JSON.readTree(arm.receipt().toFile());
            receipt.put("freezeSha256", hash);
            JSON.writeValue(arm.receipt().toFile(), receipt);
        }
    }

    private static void failCandidate(ResultsPipeline.ArmFiles files, String failure) throws Exception {
        ObjectNode receipt = (ObjectNode) JSON.readTree(files.receipt().toFile());
        List<String> lines = new ArrayList<>(Files.readAllLines(files.delivered()));
        for (JsonNode item : receipt.path(CASES_FIELD)) {
            ObjectNode row = (ObjectNode) item;
            if (!CASE.equals(row.path(ID_FIELD).asText())) continue;
            row.put(STATE_FIELD, FAILED_VALUE).put(FINAL_SUCCESS_FIELD, false).put(FIRST_CLEAN_FIELD, false)
                    .put(FAILURE_CLASS_FIELD, failure);
            if (SHORT.equals(failure)) row.put("deliveredQuestionCount", 0);
            ObjectNode signal = (ObjectNode) row.path(CALLS_FIELD).get(0);
            if (HTTP.equals(failure)) {
                signal.put(OUTCOME_FIELD, HTTP).put(HTTP_STATUS_FIELD, 400).put("errorCode", ERROR_CODE)
                        .put("errorType", ERROR_TYPE)
                        .put("modelRemovedDigest", row.path("attempt1BodyHashes").get(0).asText());
            } else if (SCHEMA.equals(failure)) signal.put(OUTCOME_FIELD, SCHEMA);
            for (int i = 0; i < lines.size(); i++) {
                JsonNode line = JSON.readTree(lines.get(i));
                if (!CASE.equals(line.path(CASE_ID_FIELD).asText())) continue;
                String failed = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, WORKFLOW,
                        receipt.path(ARM_FIELD).asText(), row.path(MANIFEST_HASH_FIELD).asText(), 0,
                        CaseArmOutcome.State.FAILED, failure, null));
                lines.set(i, failed);
                row.put(OUTPUT_HASH_FIELD, FreezeRecord.sha256(failed.getBytes(StandardCharsets.UTF_8)));
            }
        }
        Files.write(files.delivered(), lines);
        receipt.put(FILE_HASH_FIELD, FreezeRecord.sha256(files.delivered()));
        JSON.writeValue(files.receipt().toFile(), receipt);
    }

    private ResultsPipeline.FrbRunInput failedRun(FrbPipelineTest.Fixture fixture, String failure)
            throws Exception {
        return failedRun(fixture, failure, failure);
    }

    private ResultsPipeline.FrbRunInput failedRun(FrbPipelineTest.Fixture fixture, String failure,
            String secondFailure) throws Exception {
        ResultsPipeline.FrbRunInput original = fixture.run();
        freezeFailure(original, failure);
        failCandidate(original.candidate(), failure);
        Stage1Receipt receipt = Stage1Receipt.read(original.candidate().receipt());
        Stage1Receipt.CaseRow row = receipt.cases().stream().filter(item -> CASE.equals(item.id()))
                .findFirst().orElseThrow();
        Path root = temp.resolve("rechecks");
        List<RecheckReceipt.Repeat> repeats = new ArrayList<>();
        for (int index = 1; index <= 2; index++) {
            String repeatedFailure = index == 2 ? secondFailure : failure;
            String line = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, WORKFLOW, ARM,
                    row.manifestRowSha256(), index, CaseArmOutcome.State.FAILED, repeatedFailure, null));
            Path output = root.resolve(CASE).resolve(RECHECK_PREFIX + index).resolve(DELIVERED_FILE);
            Files.createDirectories(output.getParent());
            Files.writeString(output, line + NEWLINE);
            List<RecheckReceipt.RejectedCall> rejected = HTTP.equals(failure)
                    ? List.of(new RecheckReceipt.RejectedCall(1, 400, ERROR_CODE, ERROR_TYPE,
                        row.attempt1BodyHashes().getFirst())) : List.of();
            repeats.add(new RecheckReceipt.Repeat(index, repeatedFailure, RouteVerdictCalculator.Evidence.SCORED,
                    null, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)),
                    FreezeRecord.sha256(output), HTTP.equals(failure), rejected));
        }
        Path check = root.resolve(RECHECK_RECEIPT_FILE);
        new RecheckReceipt(receipt.head(), receipt.freezeSha256(), ARM, receipt.model(),
                Set.of(HTTP.equals(failure) ? RecheckPlan.PROVIDER_REJECTION : failure),
                List.of(new RecheckReceipt.Case(CASE, failure, repeats)), receipt.caseSetSha256()).write(check);
        ResultsPipeline.ArmFiles candidate = new ResultsPipeline.ArmFiles(original.candidate().receipt(),
                original.candidate().delivered(), check, root);
        return new ResultsPipeline.FrbRunInput(original.repoRoot(), original.freeze(), original.parameters(),
                original.mapping(), original.manifests(), original.baselineMini(), original.baseline41(),
                candidate, original.reserves(), original.compatibilityReports(), original.headCommitTime(),
                original.ownerDispositions(), original.report(), original.synthetic());
    }

    private static RouteVerdictCalculator.CaseRecord target(ResultsPipeline.Result result) {
        return result.caseRecords().get(ROUTE).stream().filter(row -> CASE.equals(row.id()))
                .findFirst().orElseThrow();
    }

    private static void editBaseline(ResultsPipeline.ArmFiles files, BaselineDefect defect) throws Exception {
        ObjectNode receipt = (ObjectNode) JSON.readTree(files.receipt().toFile());
        List<String> lines = new ArrayList<>(Files.readAllLines(files.delivered()));
        for (int i = 0; i < receipt.path(CASES_FIELD).size(); i++) {
            ObjectNode row = (ObjectNode) receipt.path(CASES_FIELD).get(i);
            if (!CASE.equals(row.path(ID_FIELD).asText())) continue;
            switch (defect) {
                case ABSENT_ROW -> {
                    ((com.fasterxml.jackson.databind.node.ArrayNode) receipt.path(CASES_FIELD)).remove(i);
                    lines.removeIf(line -> {
                        try { return CASE.equals(JSON.readTree(line).path(CASE_ID_FIELD).asText()); }
                        catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
                    });
                }
                case UNMETERED -> ((com.fasterxml.jackson.databind.node.ArrayNode) row.path(CALLS_FIELD))
                        .addObject().put(OUTCOME_FIELD, "UNMETERED").put(ATTEMPT_FIELD, 2)
                        .put(LATENCY_FIELD, 1).put(HTTP_STATUS_FIELD, 0);
                case NO_SUCCESS_CALL -> ((ObjectNode) row.path(CALLS_FIELD).get(0)).put(OUTCOME_FIELD, SCHEMA);
                case NOT_FINAL_SUCCESS -> row.put(FINAL_SUCCESS_FIELD, false);
                case FAILED_ROW -> row.put(STATE_FIELD, FAILED_VALUE);
                case FAILED_BASELINE -> {
                    row.put(STATE_FIELD, FAILED_VALUE).put(FINAL_SUCCESS_FIELD, false).put(FAILURE_CLASS_FIELD, SCHEMA);
                    for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
                        JsonNode line = JSON.readTree(lines.get(lineIndex));
                        if (!CASE.equals(line.path(CASE_ID_FIELD).asText())) continue;
                        String revised = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, WORKFLOW,
                                receipt.path(ARM_FIELD).asText(), row.path(MANIFEST_HASH_FIELD).asText(), 0,
                                CaseArmOutcome.State.FAILED, SCHEMA, null));
                        lines.set(lineIndex, revised);
                        row.put(OUTPUT_HASH_FIELD,
                                FreezeRecord.sha256(revised.getBytes(StandardCharsets.UTF_8)));
                    }
                }
                case STRAY_CLASS -> row.put(FAILURE_CLASS_FIELD, SCHEMA);
                case INCONCLUSIVE_ROW -> row.put(STATE_FIELD, "INCONCLUSIVE");
                case TRUNCATED, OVER_DELIVERY, FAILED_LINE -> {
                    for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
                        JsonNode line = JSON.readTree(lines.get(lineIndex));
                        if (!CASE.equals(line.path(CASE_ID_FIELD).asText())) continue;
                        JsonNode content = line.path("content").deepCopy();
                        if (defect == BaselineDefect.TRUNCATED)
                            ((com.fasterxml.jackson.databind.node.ArrayNode) content).remove(1);
                        if (defect == BaselineDefect.OVER_DELIVERY)
                            ((com.fasterxml.jackson.databind.node.ArrayNode) content).addObject()
                                    .put("question", EXTRA).put("answer", EXTRA);
                        String revised = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, WORKFLOW,
                                receipt.path(ARM_FIELD).asText(), row.path(MANIFEST_HASH_FIELD).asText(), 0,
                                defect == BaselineDefect.FAILED_LINE ? CaseArmOutcome.State.FAILED
                                        : CaseArmOutcome.State.COMPLETE,
                                defect == BaselineDefect.FAILED_LINE ? SCHEMA : null,
                                content));
                        lines.set(lineIndex, revised);
                        row.put(OUTPUT_HASH_FIELD,
                                FreezeRecord.sha256(revised.getBytes(StandardCharsets.UTF_8)));
                    }
                }
            }
            break;
        }
        Files.write(files.delivered(), lines);
        receipt.put(FILE_HASH_FIELD, FreezeRecord.sha256(files.delivered()));
        JSON.writeValue(files.receipt().toFile(), receipt);
    }

    private static void recoveredBaseline(ResultsPipeline.ArmFiles files) throws Exception {
        ObjectNode receipt = (ObjectNode) JSON.readTree(files.receipt().toFile());
        for (JsonNode item : receipt.path(CASES_FIELD)) {
            ObjectNode row = (ObjectNode) item;
            if (!CASE.equals(row.path(ID_FIELD).asText())) continue;
            row.put(FIRST_CLEAN_FIELD, false);
            ((ObjectNode) row.path(CALLS_FIELD).get(0)).put(OUTCOME_FIELD, SCHEMA);
            ((com.fasterxml.jackson.databind.node.ArrayNode) row.path(CALLS_FIELD))
                    .addObject().put(OUTCOME_FIELD, SUCCESS).put(ATTEMPT_FIELD, 1)
                    .put(LATENCY_FIELD, 1).put(HTTP_STATUS_FIELD, 200)
                    .put("groupId", CASE + "-cretry-1");
        }
        JSON.writeValue(files.receipt().toFile(), receipt);
    }

    private void assertConfirmed(String failure) throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(2);
        ResultsPipeline.FrbRunInput run = failedRun(fixture, failure);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        var baseline = target(result).baseline();
        var workflow = result.routes().get(ROUTE).workflows().get(WORKFLOW);
        assertThat(baseline.structuralSuccess()).isTrue();
        assertThat(baseline.evidence()).isEqualTo(RouteVerdictCalculator.Evidence.UNSCORABLE);
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.FAIL);
        assertThat(result.routes().get(ROUTE).failedTiers()).containsExactly(RouteVerdictCalculator.Tier.T1);
        assertThat(workflow.inconclusiveTiers()).containsExactlyInAnyOrder(
                RouteVerdictCalculator.Tier.T1, RouteVerdictCalculator.Tier.T2);
        assertThat(workflow.candidateOnlyT1()).isEqualTo(1);
        assertThat(workflow.candidateOnlyT2()).isZero();
        assertThat(workflow.candidateOnlyT3()).isZero();
        assertThat(workflow.missingPairs()).isEqualTo(1);
        assertThat(result.routes().get(ROUTE).frb().candidateCriticalLowByCaseId()).containsEntry(CASE, 0);
        assertThat(result.routes().get(ROUTE).frb().candidateCriticalHighByCaseId()).containsEntry(CASE, 2);
        assertThat(fixture.frb().bundle().evidence().excludedCaseIds()).contains(CASE);
        assertThat(fixture.frb().bundle().toLoaded(Map.of()).get(CASE, "BASELINE_MINI")).isNull();
        assertThat(ClassABlindPacketExport.loadScored(Stage1Receipt.read(run.candidate().receipt()),
                run.candidate().delivered(), RecheckReceipt.read(run.candidate().recheckReceipt()),
                run.candidate().recheckDirectory())).extracting(ClassABlindPacketExport.Output::caseId)
                .doesNotContain(CASE);
    }

    @Test void reproducedShortHasStructurallySuccessfulUnscoredBaseline() throws Exception {
        assertConfirmed(SHORT);
    }

    @Test void reproducedSchemaFailureHasStructurallySuccessfulUnscoredBaseline() throws Exception {
        assertConfirmed(SCHEMA);
    }

    @Test void reproducedProviderRejectionHasStructurallySuccessfulUnscoredBaseline() throws Exception {
        assertConfirmed(HTTP);
    }

    @Test void recoveredConsistencyRetryBaselineStillConfirmsT1() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(2);
        ResultsPipeline.FrbRunInput run = failedRun(fixture, SCHEMA);
        recoveredBaseline(run.baselineMini());
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        assertThat(target(result).baseline().structuralSuccess()).isTrue();
        assertThat(Stage1Receipt.read(run.baselineMini().receipt()).cases().stream()
                .filter(row -> CASE.equals(row.id())).findFirst().orElseThrow().firstAttemptClean()).isFalse();
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.FAIL);
        assertThat(result.routes().get(ROUTE).workflows().get(WORKFLOW).candidateOnlyT1()).isEqualTo(1);
    }

    @ParameterizedTest @EnumSource(BaselineDefect.class)
    void defectiveOrUnverifiableBaselineDoesNotConfirmCandidateOnlyT1(BaselineDefect defect)
            throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(2);
        ResultsPipeline.FrbRunInput run = failedRun(fixture, SCHEMA);
        editBaseline(run.baselineMini(), defect);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        assertThat(target(result).baseline().structuralSuccess()).isFalse();
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(WORKFLOW).candidateOnlyT1()).isZero();
    }

    @Test void mixedRechecksDoNotConfirmT1EvenWithStructuralBaseline() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(2);
        ResultsPipeline.FrbRunInput run = failedRun(fixture, SCHEMA, SHORT);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        assertThat(target(result).baseline().structuralSuccess()).isTrue();
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(WORKFLOW).candidateOnlyT1()).isZero();
    }

    @Test void candidateFailureOutsideFreezeLeavesBothArmsUnresolved() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(2);
        ResultsPipeline.FrbRunInput run = failedRun(fixture, SCHEMA);
        freezeFailure(run, SHORT);
        RecheckReceipt old = RecheckReceipt.read(run.candidate().recheckReceipt());
        new RecheckReceipt(old.head(), FreezeRecord.sha256(run.freeze()), old.arm(), old.model(),
                Set.of(SHORT), old.cases(), old.caseSetSha256()).write(run.candidate().recheckReceipt());
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        assertThat(target(result).baseline().structuralSuccess()).isFalse();
        assertThat(target(result).baseline().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.MISSING);
        assertThat(target(result).candidate().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.MISSING);
        assertThat(result.routes().get(ROUTE).workflows().get(WORKFLOW).candidateOnlyT1()).isZero();
    }

    @Test void unknownCandidateWithRecheckReceiptLeavesBothArmsUnresolved() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(2);
        ResultsPipeline.FrbRunInput run = failedRun(fixture, SCHEMA);
        failCandidate(run.candidate(), UNKNOWN_CLASS);
        RecheckReceipt old = RecheckReceipt.read(run.candidate().recheckReceipt());
        new RecheckReceipt(old.head(), old.freezeSha256(), old.arm(), old.model(),
                old.recheckEligibleFailureClasses(),
                List.of(new RecheckReceipt.Case(CASE, UNKNOWN_CLASS, old.cases().getFirst().repeats())),
                old.caseSetSha256()).write(run.candidate().recheckReceipt());
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        assertThat(target(result).baseline().structuralSuccess()).isFalse();
        assertThat(target(result).candidate().evidence()).isEqualTo(RouteVerdictCalculator.Evidence.MISSING);
        assertThat(result.routes().get(ROUTE).workflows().get(WORKFLOW).candidateOnlyT1()).isZero();
    }

    @Test void scalarOutputDoesNotSupplyStructuralBaselineForArrayRequest() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(1);
        ResultsPipeline.FrbRunInput run = failedRun(fixture, SCHEMA);
        ResultsPipeline.ArmFiles baseline = run.baselineMini();
        ObjectNode receipt = (ObjectNode) JSON.readTree(baseline.receipt().toFile());
        List<String> lines = new ArrayList<>(Files.readAllLines(baseline.delivered()));
        for (JsonNode item : receipt.path(CASES_FIELD)) {
            ObjectNode row = (ObjectNode) item;
            if (!CASE.equals(row.path(ID_FIELD).asText())) continue;
            for (int i = 0; i < lines.size(); i++) {
                if (!CASE.equals(JSON.readTree(lines.get(i)).path(CASE_ID_FIELD).asText())) continue;
                String line = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, WORKFLOW,
                        receipt.path(ARM_FIELD).asText(), row.path(MANIFEST_HASH_FIELD).asText(), 0,
                        CaseArmOutcome.State.COMPLETE, null, JSON.valueToTree("one answer")));
                lines.set(i, line);
                row.put(OUTPUT_HASH_FIELD, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
            }
        }
        Files.write(baseline.delivered(), lines);
        receipt.put(FILE_HASH_FIELD, FreezeRecord.sha256(baseline.delivered()));
        JSON.writeValue(baseline.receipt().toFile(), receipt);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        assertThat(target(result).baseline().structuralSuccess()).isFalse();
        assertThat(result.routes().get(ROUTE).workflows().get(WORKFLOW).candidateOnlyT1()).isZero();
    }

    @Test void classBOneUsableArmFailsClosedBeforeVerdict() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(2);
        ResultsPipeline.ArmFiles candidate = fixture.run().candidate();
        ObjectNode receipt = (ObjectNode) JSON.readTree(candidate.receipt().toFile());
        List<String> lines = new ArrayList<>(Files.readAllLines(candidate.delivered()));
        for (JsonNode item : receipt.path(CASES_FIELD)) {
            ObjectNode row = (ObjectNode) item;
            if (!TIP_CASE.equals(row.path(ID_FIELD).asText())) continue;
            row.put(STATE_FIELD, FAILED_VALUE).put(FINAL_SUCCESS_FIELD, false).put(FIRST_CLEAN_FIELD, false)
                    .put(FAILURE_CLASS_FIELD, SCHEMA);
            for (int i = 0; i < lines.size(); i++) {
                if (!TIP_CASE.equals(JSON.readTree(lines.get(i)).path(CASE_ID_FIELD).asText())) continue;
                String line = JSON.writeValueAsString(new DeliveredOutputs.Line(TIP_CASE, TIP_WORKFLOW, ARM,
                        row.path(MANIFEST_HASH_FIELD).asText(), 0, CaseArmOutcome.State.FAILED,
                        SCHEMA, null));
                lines.set(i, line);
                row.put(OUTPUT_HASH_FIELD, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
            }
        }
        Files.write(candidate.delivered(), lines);
        receipt.put(FILE_HASH_FIELD, FreezeRecord.sha256(candidate.delivered()));
        JSON.writeValue(candidate.receipt().toFile(), receipt);
        assertThatThrownBy(() -> ResultsPipeline.runFrb(fixture.run(), fixture.frb()))
                .isInstanceOf(ResultsPipeline.InvalidInput.class)
                .hasMessageContaining("Unpaired FRB class-B fact");
    }

    @Test void rejectionRebuildPreservesStructuralFlagOnRecoveredCandidate() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(2);
        ResultsPipeline.FrbRunInput original = fixture.run();
        freezeFailure(original, SCHEMA);
        failCandidate(original.baselineMini(), SCHEMA);
        Stage1Receipt receipt = Stage1Receipt.read(original.baselineMini().receipt());
        Stage1Receipt.CaseRow row = receipt.cases().stream().filter(item -> CASE.equals(item.id()))
                .findFirst().orElseThrow();
        Path root = temp.resolve("baseline-rechecks");
        List<RecheckReceipt.Repeat> repeats = new ArrayList<>();
        for (int index = 1; index <= 2; index++) {
            String line = JSON.writeValueAsString(new DeliveredOutputs.Line(CASE, WORKFLOW, receipt.arm(),
                    row.manifestRowSha256(), index, CaseArmOutcome.State.FAILED, SCHEMA, null));
            Path output = root.resolve(CASE).resolve(RECHECK_PREFIX + index).resolve(DELIVERED_FILE);
            Files.createDirectories(output.getParent());
            Files.writeString(output, line + NEWLINE);
            repeats.add(new RecheckReceipt.Repeat(index, SCHEMA, RouteVerdictCalculator.Evidence.SCORED,
                    null, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)),
                    FreezeRecord.sha256(output)));
        }
        Path recheckReceipt = root.resolve(RECHECK_RECEIPT_FILE);
        new RecheckReceipt(receipt.head(), receipt.freezeSha256(), receipt.arm(), receipt.model(),
                Set.of(SCHEMA), List.of(new RecheckReceipt.Case(CASE, SCHEMA, repeats)),
                receipt.caseSetSha256()).write(recheckReceipt);
        ResultsPipeline.ArmFiles baseline = new ResultsPipeline.ArmFiles(original.baselineMini().receipt(),
                original.baselineMini().delivered(), recheckReceipt, root);
        ObjectNode candidateReceipt = (ObjectNode) JSON.readTree(original.candidate().receipt().toFile());
        for (JsonNode item : candidateReceipt.path(CASES_FIELD)) {
            ObjectNode candidateRow = (ObjectNode) item;
            if (!CASE.equals(candidateRow.path(ID_FIELD).asText())) continue;
            candidateRow.put(FIRST_CLEAN_FIELD, false);
            ((ObjectNode) candidateRow.path(CALLS_FIELD).get(0)).put(OUTCOME_FIELD, HTTP)
                    .put(HTTP_STATUS_FIELD, 400);
            ((com.fasterxml.jackson.databind.node.ArrayNode) candidateRow.path(CALLS_FIELD))
                    .addObject().put(OUTCOME_FIELD, SUCCESS).put(ATTEMPT_FIELD, 2)
                    .put(LATENCY_FIELD, 1).put(HTTP_STATUS_FIELD, 200);
        }
        JSON.writeValue(original.candidate().receipt().toFile(), candidateReceipt);
        ResultsPipeline.FrbRunInput run = new ResultsPipeline.FrbRunInput(original.repoRoot(),
                original.freeze(), original.parameters(), original.mapping(), original.manifests(),
                baseline, original.baseline41(), original.candidate(), original.reserves(),
                original.compatibilityReports(), original.headCommitTime(), original.ownerDispositions(),
                original.report(), original.synthetic());
        ResultsPipeline.Result result = ResultsPipeline.runFrb(run, fixture.frb());
        assertThat(target(result).candidate().providerRejected()).isFalse();
        assertThat(target(result).candidate().structuralSuccess()).isTrue();
    }

    @Test void successfulUnscoredCandidateDoesNotConfirmT1() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(2);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(target(result).baseline().structuralSuccess()).isFalse();
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(WORKFLOW).candidateOnlyT1()).isZero();
    }

    @Test void invalidStructuralSuccessCarriersAreRejected() {
        for (RouteVerdictCalculator.Evidence evidence : List.of(RouteVerdictCalculator.Evidence.MISSING,
                RouteVerdictCalculator.Evidence.UNMETERED)) {
            assertThatThrownBy(() -> new RouteVerdictCalculator.ArmResult(evidence, Set.of(), false,
                    null, List.of(), false, false, 0, 0, null, true))
                    .isInstanceOf(RouteVerdictCalculator.InvalidCaseSet.class);
        }
        assertThatThrownBy(() -> new RouteVerdictCalculator.ArmResult(
                RouteVerdictCalculator.Evidence.UNSCORABLE, Set.of(), false, SCHEMA,
                List.of(), false, false, 0, 0, null, true))
                .isInstanceOf(RouteVerdictCalculator.InvalidCaseSet.class);
    }

    private static RouteVerdictCalculator.RouteReport calculateFlagged(FrozenGateParameters parameters,
            String workflowName) {
        String route = parameters.workflows.get(workflowName).route();
        Map<String, Set<String>> frozen = new LinkedHashMap<>();
        List<RouteVerdictCalculator.CaseRecord> records = new ArrayList<>();
        Map<String, Boolean> suites = new LinkedHashMap<>();
        Map<String, Boolean> decisions = new LinkedHashMap<>();
        Map<String, Integer> widths = new LinkedHashMap<>();
        for (String workflow : parameters.routes.get(route).workflows()) {
            Set<String> ids = new LinkedHashSet<>();
            suites.put(workflow, true);
            boolean classB = parameters.frbClassBWorkflows.contains(workflow);
            if (classB) decisions.put(workflow, false);
            List<String> groups = new ArrayList<>();
            parameters.workflows.get(workflow).subgroups().forEach((name, count) -> {
                for (int i = 0; i < count; i++) groups.add(name);
            });
            for (int i = 0; i < parameters.workflows.get(workflow).primarySize(); i++) {
                String id = workflow + "-" + i;
                ids.add(id);
                int width = classB ? 1 : 4;
                widths.put(id, width);
                var scored = new RouteVerdictCalculator.ArmResult(RouteVerdictCalculator.Evidence.SCORED,
                        Set.of(), false, null, List.of(), false, false, 0, 0);
                RouteVerdictCalculator.ArmResult baseline = scored;
                RouteVerdictCalculator.ArmResult candidate = scored;
                if (workflow.equals(workflowName) && i == 0) {
                    baseline = new RouteVerdictCalculator.ArmResult(
                            RouteVerdictCalculator.Evidence.UNSCORABLE, Set.of(), false, null,
                            List.of(), false, false, 0, width, null, true);
                    var repeat = new RouteVerdictCalculator.Recheck(RouteVerdictCalculator.Evidence.SCORED,
                            Set.of(), false, SCHEMA);
                    candidate = new RouteVerdictCalculator.ArmResult(
                            RouteVerdictCalculator.Evidence.UNSCORABLE, Set.of(), false, SCHEMA,
                            List.of(repeat, repeat), false, true, 0, width);
                }
                records.add(new RouteVerdictCalculator.CaseRecord(id, workflow, route,
                        groups.isEmpty() ? null : groups.get(i), id, id, baseline, candidate, width));
            }
            frozen.put(workflow, ids);
        }
        return RouteVerdictCalculator.calculate(parameters, route, frozen, records, Map.of(), suites,
                List.of(), decisions, widths);
    }

    private FrozenGateParameters parameters(String name) throws Exception {
        Path source = Path.of("src/test/java/com/studysnap/backend/benchmark/" + name);
        Path copy = temp.resolve(name);
        Files.copy(source, copy);
        Files.copy(source.resolveSibling(name + HASH_SUFFIX), copy.resolveSibling(name + HASH_SUFFIX));
        return FrozenGateParameters.load(copy);
    }

    @Test void classBFlagCannotConfirmCandidateOnlyT1() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(2);
        FrozenGateParameters p = FrozenGateParameters.load(fixture.run().parameters());
        var workflow = calculateFlagged(p, TIP_WORKFLOW).workflows().get(TIP_WORKFLOW);
        assertThat(workflow.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(workflow.candidateOnlyT1()).isZero();
    }

    @Test void legacyParametersIgnoreStructuralFlag() throws Exception {
        FrozenGateParameters p = parameters("frozen-route-gates.json");
        var workflow = calculateFlagged(p, WORKFLOW).workflows().get(WORKFLOW);
        assertThat(workflow.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(workflow.candidateOnlyT1()).isZero();
    }

    @Test void longExamSubgroupCountsCandidateOnlyT1() throws Exception {
        FrozenGateParameters p = parameters("frozen-route-gates-frb.json");
        var workflow = calculateFlagged(p, LONG_WORKFLOW).workflows().get(LONG_WORKFLOW);
        assertThat(workflow.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.FAIL);
        assertThat(workflow.candidateOnlyT1()).isEqualTo(1);
        assertThat(workflow.subgroups().get("DIRECT").candidateOnlyT1()).isEqualTo(1);
        assertThat(workflow.subgroups().get("LONG_EXAM_POOL").candidateOnlyT1()).isZero();
    }
}
