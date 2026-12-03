package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/** Synthetic receipt-to-FRB coverage for Revision 2.3 Part A's absolute numerator. */
class SystematicNumeratorFrbPipelineTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String TIP = "STUDY_TIP";
    private static final String LUNA = "LUNA";
    private static final String FIRST = "a-one";
    private static final String SECOND = "a-two";
    private static final String SHORT = "SHORT_DELIVERY";
    private static final String PARSE = "SCHEMA_OR_PARSE";
    private static final String HTTP = "HTTP_ERROR";
    private static final String SUCCESS = "SUCCESS";
    private static final String UNMETERED = "UNMETERED";
    private static final String UNKNOWN = "INPUT_COUNT_MISMATCH";
    private static final String TIP_CASE = "tip";
    private static final String EXCLUDED_CASE = "a-excluded";
    private static final String EMPTY_DELIVERED_OUTPUT = "EMPTY_DELIVERED_OUTPUT";
    private static final String EMPTY = "EMPTY";
    private static final String CASES_FIELD = "cases";
    private static final String CALLS_FIELD = "llmCalls";
    private static final String OUTPUT_HASH_FIELD = "deliveredOutputsFileSha256";
    private static final String MANIFEST_HASH_FIELD = "manifestRowSha256";
    private static final String ID_FIELD = "id";
    private static final String FAILURE_CLASS_FIELD = "failureClass";
    private static final String CASE_ID_FIELD = "caseId";
    private static final String EQUIVALENT = "EQUIVALENT";
    private static final String NEWLINE = "\n";
    private static final String ERROR_CODE = "C";
    private static final String ERROR_TYPE = "T";
    @TempDir Path temp;
    private int fixtureIndex;

    private record Signal(String outcome, int status, String group) {}

    private FrbPipelineTest.Fixture fixture(List<String> excluded) throws Exception {
        FrbPipelineTest harness = new FrbPipelineTest();
        Field path = FrbPipelineTest.class.getDeclaredField("temp");
        path.setAccessible(true);
        path.set(harness, temp.resolve("fixture-" + ++fixtureIndex));
        return harness.fixture(false, 0, 1, false, false, 1, excluded);
    }

    private static Signal signal(String outcome, int status) {
        return new Signal(outcome, status, "source");
    }

    private static void change(ResultsPipeline.ArmFiles arm, String id, CaseArmOutcome.State state,
            String failure, Integer count, Signal... signals) throws Exception {
        ObjectNode receipt = (ObjectNode) JSON.readTree(arm.receipt().toFile());
        ArrayNode cases = (ArrayNode) receipt.path(CASES_FIELD);
        List<String> outputs = new ArrayList<>(Files.readAllLines(arm.delivered()));
        boolean found = false;
        for (int index = 0; index < cases.size(); index++) {
            ObjectNode row = (ObjectNode) cases.get(index);
            if (!id.equals(row.path(ID_FIELD).asText())) continue;
            found = true;
            row.put("state", state.name()).put("finalSuccess", state == CaseArmOutcome.State.COMPLETE)
                    .put("firstAttemptClean", state == CaseArmOutcome.State.COMPLETE);
            if (failure == null) row.putNull(FAILURE_CLASS_FIELD);
            else row.put(FAILURE_CLASS_FIELD, failure);
            if (count != null) row.put("deliveredQuestionCount", count);
            ArrayNode calls = (ArrayNode) row.path(CALLS_FIELD);
            calls.removeAll();
            for (Signal item : signals) calls.addObject().put("outcome", item.outcome())
                    .put("attempt", 1).put("latencyMs", 1).put("httpStatus", item.status())
                    .put("groupId", item.group());
            if (state != CaseArmOutcome.State.COMPLETE) {
                String workflow = row.path("workflow").asText();
                String line = JSON.writeValueAsString(new DeliveredOutputs.Line(id, workflow,
                        receipt.path("arm").asText(), row.path(MANIFEST_HASH_FIELD).asText(), 0,
                        state, failure, null));
                for (int outputIndex = 0; outputIndex < outputs.size(); outputIndex++)
                    if (id.equals(JSON.readTree(outputs.get(outputIndex)).path(CASE_ID_FIELD).asText())) {
                        outputs.set(outputIndex, line);
                        break;
                    }
                row.put("deliveredOutputSha256", FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
            }
            break;
        }
        if (!found) throw new ResultsPipeline.InvalidInput("Synthetic receipt row missing: " + id);
        Files.writeString(arm.delivered(), String.join(NEWLINE, outputs) + NEWLINE);
        receipt.put(OUTPUT_HASH_FIELD, FreezeRecord.sha256(arm.delivered()));
        JSON.writeValue(arm.receipt().toFile(), receipt);
    }

    private static RouteVerdictCalculator.CaseRecord record(ResultsPipeline.Result result, String id) {
        return result.caseRecords().get(ROUTE).stream().filter(row -> id.equals(row.id()))
                .findFirst().orElseThrow();
    }

    private static void flags(RouteVerdictCalculator.CaseRecord row, boolean model, boolean unknown) {
        assertThat(row.candidate().unusable()).as(row.id() + " model numerator").isEqualTo(model);
        assertThat(row.candidate().unattributedFailure()).as(row.id() + " uncertainty numerator")
                .isEqualTo(unknown);
        assertThat(row.baseline().unusable()).isFalse();
        assertThat(row.baseline().unattributedFailure()).isFalse();
    }

    @Test void modelShortDeliveryWithSuccessCallIsCounted() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(List.of());
        change(fixture.run().candidate(), FIRST, CaseArmOutcome.State.FAILED, SHORT, 0,
                signal(SUCCESS, 200));
        flags(record(ResultsPipeline.runFrb(fixture.run(), fixture.frb()), FIRST), true, false);
    }

    @Test void parseSignalAndClassBEmptySignalAreModelFailures() throws Exception {
        FrbPipelineTest.Fixture parse = fixture(List.of());
        change(parse.run().candidate(), FIRST, CaseArmOutcome.State.FAILED, PARSE, null,
                signal(PARSE, 200));
        flags(record(ResultsPipeline.runFrb(parse.run(), parse.frb()), FIRST), true, false);

        FrbPipelineTest.Fixture tip = fixture(List.of());
        change(tip.run().candidate(), TIP_CASE, CaseArmOutcome.State.FAILED,
                EMPTY_DELIVERED_OUTPUT, null, signal(EMPTY, 200));
        change(tip.run().baseline41(), TIP_CASE, CaseArmOutcome.State.FAILED,
                EMPTY_DELIVERED_OUTPUT, null, signal(EMPTY, 200));
        flags(record(ResultsPipeline.runFrb(tip.run(), tip.frb()), TIP_CASE), true, false);
    }

    @Test void terminal503IsOperationalAndUnknownShapesStayUnattributed() throws Exception {
        List<Signal[]> shapes = List.of(
                new Signal[]{signal(HTTP, 503)},
                new Signal[]{},
                new Signal[]{signal(UNMETERED, 200)},
                new Signal[]{signal(HTTP, 503), signal(SUCCESS, 200)});
        for (int index = 0; index < shapes.size(); index++) {
            FrbPipelineTest.Fixture fixture = fixture(List.of());
            change(fixture.run().candidate(), FIRST, CaseArmOutcome.State.FAILED,
                    index == 0 ? HTTP : UNKNOWN, null, shapes.get(index));
            flags(record(ResultsPipeline.runFrb(fixture.run(), fixture.frb()), FIRST), false, true);
        }
        FrbPipelineTest.Fixture recovered = fixture(List.of());
        change(recovered.run().candidate(), FIRST, CaseArmOutcome.State.FAILED, SHORT, 0,
                signal(HTTP, 503), signal(SUCCESS, 200));
        flags(record(ResultsPipeline.runFrb(recovered.run(), recovered.frb()), FIRST), false, true);
    }

    @Test void unrecheckedRejectionIsUnknown() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(List.of());
        change(fixture.run().candidate(), FIRST, CaseArmOutcome.State.FAILED,
                HTTP, null, signal(HTTP, 400));
        flags(record(ResultsPipeline.runFrb(fixture.run(), fixture.frb()), FIRST), false, true);
    }

    @Test void twoEquivalentRejectionsUseOriginalCandidateRechecks() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(List.of());
        ResultsPipeline.FrbRunInput original = fixture.run();
        FreezeRecord old = FreezeRecord.load(original.freeze());
        FreezeRecord changed = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(),
                old.parametersSha256(), old.manifests(), old.prompts(), old.arms(),
                old.baselineModelsByRoute(), old.ownerApprovalDate(), Set.of(RecheckPlan.PROVIDER_REJECTION),
                old.evidenceMappingSha256(), old.compatibilitySuites(), old.costForecastUsdPerDeliveredCase());
        JSON.writeValue(original.freeze().toFile(), changed);
        Files.writeString(original.freeze().resolveSibling(original.freeze().getFileName() + ".sha256"),
                FreezeRecord.sha256(original.freeze()));
        String freezeHash = FreezeRecord.sha256(original.freeze());
        for (ResultsPipeline.ArmFiles arm : List.of(original.baselineMini(), original.baseline41(),
                original.candidate())) {
            ObjectNode receipt = (ObjectNode) JSON.readTree(arm.receipt().toFile());
            receipt.put("freezeSha256", freezeHash);
            JSON.writeValue(arm.receipt().toFile(), receipt);
        }
        change(original.candidate(), FIRST, CaseArmOutcome.State.FAILED,
                HTTP, null, signal(HTTP, 400));
        ObjectNode receipt = (ObjectNode) JSON.readTree(original.candidate().receipt().toFile());
        ObjectNode row = (ObjectNode) receipt.path(CASES_FIELD).get(0);
        ObjectNode call = (ObjectNode) row.path(CALLS_FIELD).get(0);
        call.put("errorCode", ERROR_CODE).put("errorType", ERROR_TYPE)
                .put("modelRemovedDigest", row.path("attempt1BodyHashes").get(0).asText());
        JSON.writeValue(original.candidate().receipt().toFile(), receipt);
        Stage1Receipt parsed = Stage1Receipt.read(original.candidate().receipt());
        String hash = row.path(MANIFEST_HASH_FIELD).asText();
        Path root = temp.resolve("rechecks");
        List<RecheckReceipt.Repeat> repeats = new ArrayList<>();
        for (int index = 1; index <= 2; index++) {
            String line = JSON.writeValueAsString(new DeliveredOutputs.Line(FIRST, NOTE, LUNA,
                    hash, index, CaseArmOutcome.State.FAILED, HTTP, null));
            Path output = root.resolve(FIRST).resolve("recheck-" + index)
                    .resolve("delivered-outputs.jsonl");
            Files.createDirectories(output.getParent());
            Files.writeString(output, line + NEWLINE);
            repeats.add(new RecheckReceipt.Repeat(index, HTTP, RouteVerdictCalculator.Evidence.SCORED,
                    null, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)),
                    FreezeRecord.sha256(output), true,
                    List.of(new RecheckReceipt.RejectedCall(1, 400, ERROR_CODE, ERROR_TYPE,
                            parsed.cases().getFirst().attempt1BodyHashes().getFirst()))));
        }
        Path checkFile = root.resolve("recheck-receipt.json");
        new RecheckReceipt(parsed.head(), parsed.freezeSha256(), LUNA, parsed.model(),
                Set.of(RecheckPlan.PROVIDER_REJECTION),
                List.of(new RecheckReceipt.Case(FIRST, HTTP, repeats)), parsed.caseSetSha256())
                .write(checkFile);
        ResultsPipeline.ArmFiles candidate = new ResultsPipeline.ArmFiles(original.candidate().receipt(),
                original.candidate().delivered(), checkFile, root);
        ResultsPipeline.FrbRunInput run = new ResultsPipeline.FrbRunInput(original.repoRoot(),
                original.freeze(), original.parameters(), original.mapping(), original.manifests(),
                original.baselineMini(), original.baseline41(), candidate, original.reserves(),
                original.compatibilityReports(), original.headCommitTime(), original.ownerDispositions(),
                original.report(), original.synthetic());
        RouteVerdictCalculator.CaseRecord result = record(ResultsPipeline.runFrb(run, fixture.frb()), FIRST);
        assertThat(result.candidate().rechecks()).hasSize(2);
        assertThat(result.candidate().rechecks()).extracting(RouteVerdictCalculator.Recheck::rejectionEquivalence)
                .containsExactly(EQUIVALENT, EQUIVALENT);
        flags(result, true, false);
    }

    @Test void inconclusiveAndCompleteWithoutSuccessAreFailClosed() throws Exception {
        FrbPipelineTest.Fixture inconclusive = fixture(List.of());
        change(inconclusive.run().candidate(), FIRST, CaseArmOutcome.State.INCONCLUSIVE,
                UNKNOWN, null, signal(PARSE, 200));
        flags(record(ResultsPipeline.runFrb(inconclusive.run(), inconclusive.frb()), FIRST), false, true);

        FrbPipelineTest.Fixture complete = fixture(List.of());
        change(complete.run().candidate(), FIRST, CaseArmOutcome.State.COMPLETE, null, null);
        flags(record(ResultsPipeline.runFrb(complete.run(), complete.frb()), FIRST), false, true);
    }

    @Test void originalExcludedFailureIsCountedButCompleteExcludedIsNot() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(List.of(EXCLUDED_CASE));
        change(fixture.run().candidate(), EXCLUDED_CASE, CaseArmOutcome.State.FAILED,
                SHORT, 0, signal(SUCCESS, 200));
        RouteVerdictCalculator.CaseRecord failed = record(
                ResultsPipeline.runFrb(fixture.run(), fixture.frb()), EXCLUDED_CASE);
        flags(failed, true, false);
        assertThat(failed.candidate().unresolvedCause()).isEqualTo("SHORT_DELIVERY_CANDIDATE");

        FrbPipelineTest.Fixture complete = fixture(List.of(EXCLUDED_CASE));
        flags(record(ResultsPipeline.runFrb(complete.run(), complete.frb()), EXCLUDED_CASE), false, false);
    }

    @Test void absentCandidateRowHasNeitherNumeratorFlag() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(List.of());
        ResultsPipeline.ArmFiles arm = fixture.run().candidate();
        ObjectNode receipt = (ObjectNode) JSON.readTree(arm.receipt().toFile());
        ArrayNode cases = (ArrayNode) receipt.path(CASES_FIELD);
        for (int index = 0; index < cases.size(); index++)
            if (FIRST.equals(cases.get(index).path(ID_FIELD).asText())) {
                cases.remove(index);
                break;
            }
        List<String> outputs = new ArrayList<>(Files.readAllLines(arm.delivered()));
        for (int index = 0; index < outputs.size(); index++)
            if (FIRST.equals(JSON.readTree(outputs.get(index)).path(CASE_ID_FIELD).asText())) {
                outputs.remove(index);
                break;
            }
        Files.writeString(arm.delivered(), String.join(NEWLINE, outputs) + NEWLINE);
        receipt.put(OUTPUT_HASH_FIELD, FreezeRecord.sha256(arm.delivered()));
        JSON.writeValue(arm.receipt().toFile(), receipt);
        RouteVerdictCalculator.CaseRecord row = record(ResultsPipeline.runFrb(fixture.run(), fixture.frb()), FIRST);
        assertThat(row.candidateCaseId()).isNull();
        flags(row, false, false);
    }

    @Test void baselineOnlyModelFailureNeverSetsBaselineFlagsOrCandidateFlags() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(List.of());
        change(fixture.run().baselineMini(), FIRST, CaseArmOutcome.State.FAILED, SHORT, 0,
                signal(SUCCESS, 200));
        flags(record(ResultsPipeline.runFrb(fixture.run(), fixture.frb()), FIRST), false, false);
    }

    @Test void baselineWithoutSuccessCallStillHasNoNumeratorFlags() throws Exception {
        FrbPipelineTest.Fixture fixture = fixture(List.of());
        change(fixture.run().baselineMini(), FIRST, CaseArmOutcome.State.FAILED,
                HTTP, null, signal(HTTP, 503));
        flags(record(ResultsPipeline.runFrb(fixture.run(), fixture.frb()), FIRST), false, false);
    }

    @Test void nineOfTenModelFailuresFailT1() throws Exception {
        FrbPipelineTest.Fixture fixture = tenCaseFixture();
        for (String id : nineFailedIds()) change(fixture.run().candidate(), id,
                CaseArmOutcome.State.FAILED, SHORT, 0, signal(SUCCESS, 200));
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(result.routes().get(ROUTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.FAIL);
        assertThat(result.routes().get(ROUTE).failedTiers()).contains(RouteVerdictCalculator.Tier.T1);
        assertThat(result.routes().get(ROUTE).workflows().get(NOTE).failedTiers())
                .contains(RouteVerdictCalculator.Tier.T1);
        assertThat(result.caseRecords().get(ROUTE).stream().filter(row -> NOTE.equals(row.workflow()))
                .filter(row -> row.candidate().unusable())).hasSize(9);
    }

    @Test void nineOfTenUnknownFailuresReturnToOwner() throws Exception {
        FrbPipelineTest.Fixture fixture = tenCaseFixture();
        for (String id : nineFailedIds()) change(fixture.run().candidate(), id,
                CaseArmOutcome.State.FAILED, UNKNOWN, null);
        ResultsPipeline.Result result = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(result.routes().get(ROUTE).verdict())
                .isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(result.routes().get(ROUTE).workflows().get(NOTE).causes())
                .contains("SYSTEMATIC_FAILURE_UNATTRIBUTED");
        JsonNode report = JSON.readTree(result.report().toFile());
        assertThat(report.path("deadlineClassification").path(ROUTE).asText())
                .isEqualTo("RETURN_TO_OWNER");
        assertThat(report.toString()).doesNotContain("LUNA_FALLBACK_ELIGIBLE");
    }

    private FrbPipelineTest.Fixture tenCaseFixture() throws Exception {
        return fixture(excludedIds());
    }

    private static List<String> excludedIds() {
        List<String> ids = new ArrayList<>();
        for (int index = 0; index < 8; index++) ids.add("a-excluded-" + index);
        return ids;
    }

    private static List<String> nineFailedIds() {
        List<String> ids = new ArrayList<>();
        ids.add(FIRST);
        ids.addAll(excludedIds());
        return ids;
    }
}
