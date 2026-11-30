package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Synthetic receipts copied from FrbPipelineTest.fixture; row mutations model non-success states. */
class CostReportTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String TIP = "STUDY_TIP";
    private static final String BILLED = "billedUsd";
    private static final String CONSERVATIVE = "conservativeUsd";
    private static final String CASES = "cases";
    private static final String A_ONE = "a-one";
    private static final String A_TWO = "a-two";
    private static final String SUCCESS = "SUCCESS";
    private static final String HTTP_ERROR = "HTTP_ERROR";
    private static final String MINI_ARM = "BASELINE_MINI";
    private static final String PAID_ARM = "BASELINE_41";
    private static final String TEXT_EMPTY = " ";
    private static final String TEXT_1 = "-1";
    private static final String TEXT_0 = "0";
    private static final String TEXT_0_01 = "0.01";
    private static final String TEXT_0_02 = "0.02";
    private static final String TEXT_0_03 = "0.03";
    private static final String TEXT_0_030000 = "0.030000";
    private static final String TEXT_0_05 = "0.05";
    private static final String TEXT_0_15 = "0.15";
    private static final String TEXT_0_20 = "0.20";
    private static final String TEXT_0_30 = "0.30";
    private static final String TEXT_0_4 = "0.4";
    private static final String TEXT_0_5 = "0.5";
    private static final String TEXT_1_2 = "1";
    private static final String TEXT_100 = "100";
    private static final String TEXT_2 = "2";
    private static final String TEXT_CANDIDATE_1 = ":CANDIDATE:1";
    private static final String TEXT_COST_CAPS_DIFFER_FROM_APPROVAL_STAG = "COST_CAPS_DIFFER_FROM_APPROVAL:STAGE_1";
    private static final String TEXT_EMPTY_WORKFLOW = "EMPTY_WORKFLOW";
    private static final String TEXT_FAILED = "FAILED";
    private static final String TEXT_MINI = "MINI";
    private static final String TEXT_MISSING = "MISSING:";
    private static final String TEXT_SCHEMA_OR_PARSE = "SCHEMA_OR_PARSE";
    private static final String TEXT_SHORT_DELIVERY = "SHORT_DELIVERY";
    private static final String TEXT_UNMETERED = "UNMETERED";
    private static final String TEXT_UNEXPECTED_JSON_FIELDS = "Unexpected JSON fields";
    private static final String TEXT_N = "\n";
    private static final String TEXT_A = "a";
    private static final String TEXT_ARM = "arm";
    private static final String TEXT_ATTEMPT = "attempt";
    private static final String TEXT_ATTEMPTED = "attempted";
    private static final String TEXT_BASELINE = "baseline";
    private static final String TEXT_CANDIDATE = "candidate";
    private static final String TEXT_CANDIDATEUSD = "candidateUsd";
    private static final String TEXT_CASEID = "caseId";
    private static final String TEXT_COSTPERATTEMPTEDCASEUSD = "costPerAttemptedCaseUsd";
    private static final String TEXT_DELIVERED = "delivered";
    private static final String TEXT_DELIVEREDBILLEDUSD = "deliveredBilledUsd";
    private static final String TEXT_FAILED_2 = "failed";
    private static final String TEXT_FAILURECLASS = "failureClass";
    private static final String TEXT_FINALSUCCESS = "finalSuccess";
    private static final String TEXT_FRESH_REPORT_JSON = "fresh-report.json";
    private static final String TEXT_FROZEN = "frozen";
    private static final String TEXT_GROUPID = "groupId";
    private static final String TEXT_HTTPSTATUS = "httpStatus";
    private static final String TEXT_ID = "id";
    private static final String TEXT_INCONCLUSIVE = "inconclusive";
    private static final String TEXT_LATENCYMS = "latencyMs";
    private static final String TEXT_LEDGERFLAGS = "ledgerFlags";
    private static final String TEXT_LEDGERS = "ledgers";
    private static final String TEXT_LLMCALLS = "llmCalls";
    private static final String TEXT_MANIFESTROWSHA256 = "manifestRowSha256";
    private static final String TEXT_MISSING_2 = "missing";
    private static final String TEXT_MODEL = "model";
    private static final String TEXT_NAME = "name";
    private static final String TEXT_NONDELIVEREDBILLEDUSD = "nonDeliveredBilledUsd";
    private static final String TEXT_OUTCOME = "outcome";
    private static final String TEXT_OUTCOMES = "outcomes";
    private static final String TEXT_OWNER_USAGE_ESTIMATE = "owner usage estimate";
    private static final String TEXT_PROJECTION = "projection";
    private static final String TEXT_RATE = "rate";
    private static final String TEXT_REVIEW = "review";
    private static final String TEXT_SHA256 = "sha256";
    private static final String TEXT_SHORTDELIVERED = "shortDelivered";
    private static final String TEXT_SHORTDELIVEREDNULLCOUNT = "shortDeliveredNullCount";
    private static final String TEXT_STATE = "state";
    private static final String TEXT_STATUS = "status";
    private static final String TEXT_TIP = "tip";
    private static final String TEXT_TOTALBILLEDUSD = "totalBilledUsd";
    private static final String TEXT_TWO = "two";
    private static final String TEXT_UNCERTAINTIES = "uncertainties";
    private static final String TEXT_USAGE = "usage";
    private static final String TEXT_WORKFLOW = "workflow";
    private static final String TEXT_WORKFLOWS = "workflows";
    @TempDir Path temp;

    private FrbPipelineTest.Fixture fixture() throws Exception {
        FrbPipelineTest builder = new FrbPipelineTest();
        builder.temp = temp;
        return builder.fixture(false, 0);
    }

    private static ObjectNode receipt(Path path) throws Exception {
        return (ObjectNode) JSON.readTree(Files.readAllBytes(path));
    }

    private static ObjectNode row(ObjectNode receipt, String id) {
        for (JsonNode candidate : receipt.withArray(CASES))
            if (id.equals(candidate.path(TEXT_ID).asText())) return (ObjectNode) candidate;
        throw new AssertionError(id);
    }

    private static void save(Path path, ObjectNode receipt) throws Exception {
        Files.write(path, JSON.writeValueAsBytes(receipt));
    }

    private static void syncOutputs(ResultsPipeline.ArmFiles files, ObjectNode receipt) throws Exception {
        Map<String, ObjectNode> original = new LinkedHashMap<>();
        for (String line : Files.readAllLines(files.delivered())) {
            ObjectNode parsed = (ObjectNode) JSON.readTree(line);
            original.put(parsed.path(TEXT_CASEID).asText(), parsed);
        }
        List<String> lines = new ArrayList<>();
        for (JsonNode item : receipt.withArray(CASES)) {
            ObjectNode value = (ObjectNode) item;
            ObjectNode output = original.getOrDefault(value.path(TEXT_ID).asText(),
                    original.values().iterator().next()).deepCopy();
            output.put(TEXT_CASEID, value.path(TEXT_ID).asText());
            output.put(TEXT_ARM, receipt.path(TEXT_ARM).asText());
            output.put(TEXT_WORKFLOW, value.path(TEXT_WORKFLOW).asText());
            output.put(TEXT_MANIFESTROWSHA256, value.path(TEXT_MANIFESTROWSHA256).asText());
            String line = JSON.writeValueAsString(output);
            lines.add(line);
            value.put("deliveredOutputSha256", FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(files.delivered(), String.join(TEXT_N, lines) + TEXT_N);
        receipt.put("deliveredOutputsFileSha256", FreezeRecord.sha256(files.delivered()));
        save(files.receipt(), receipt);
    }

    private static JsonNode workflow(CostReport.Rendered rendered, String name) throws Exception {
        for (JsonNode item : JSON.readTree(rendered.bytes()).path(TEXT_WORKFLOWS))
            if (name.equals(item.path(TEXT_NAME).asText())) return item;
        throw new AssertionError(name);
    }

    private static CostReport.Assumptions assumptions(Map<String, BigDecimal> volumes) {
        return new CostReport.Assumptions("owner quoted rate", new BigDecimal("56.25"),
                TEXT_OWNER_USAGE_ESTIMATE, volumes);
    }

    private static Set<String> temporaryEvidenceDirectories() throws Exception {
        try (var entries = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return entries.map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith("cost-evidence-"))
                    .collect(java.util.stream.Collectors.toSet());
        }
    }

    private static void resign(Path file) throws Exception {
        Files.writeString(file.resolveSibling(file.getFileName() + ".sha256"), FreezeRecord.sha256(file));
    }

    private static void updateFreezeHash(ResultsPipeline.FrbRunInput run, ObjectNode freeze) throws Exception {
        save(run.freeze(), freeze);
        resign(run.freeze());
        String hash = FreezeRecord.sha256(run.freeze());
        for (ResultsPipeline.ArmFiles files : List.of(run.baselineMini(), run.baseline41(), run.candidate())) {
            ObjectNode receipt = receipt(files.receipt());
            receipt.put("freezeSha256", hash);
            save(files.receipt(), receipt);
        }
    }

    @Test void deterministicDigestAndExactReviewRoundTrip() throws Exception {
        var run = fixture().run();
        CostReport.Rendered first = CostReport.render(run, null, null);
        CostReport.Rendered second = CostReport.render(run, List.of(), null);
        assertThat(second.bytes()).isEqualTo(first.bytes());
        assertThat(first.sha256()).isEqualTo(FreezeRecord.sha256(first.bytes()));
        String content = new String(first.bytes(), StandardCharsets.UTF_8);
        assertThat(content).doesNotContain(temp.toString(), System.getProperty("user.name"), "key",
                "\"timestamp\"", "\"host\"");
        assertThat(content).contains("no projection assumptions supplied", "no ledger evidence supplied");
        assertThat(workflow(first, NOTE).path(TEXT_PROJECTION).isNull()).isTrue();
        assertThat(content.indexOf("\"reliability\"")).isLessThan(content.indexOf("\"costPerDeliveredCaseUsd\""));
        Path file = temp.resolve("cost-report.json");
        CostReport.writeNew(file, first);
        CostReport.Verified verified = CostReport.verify(file, first.sha256());
        assertThat(verified.reviewFigures()).isEqualTo(ResultsPipeline.operationalCostReview(run));
        assertThat(verified.reviewFigures()).hasSize(2);
        assertThat(verified.costFigureByWorkflow()).containsEntry(NOTE, BILLED).containsEntry(TIP, BILLED);
        assertThat(verified.baselineChoiceByWorkflow()).containsEntry(NOTE, TEXT_MINI).containsEntry(TIP, "PAID");
        assertThat(verified.freezeSha256()).isEqualTo(FreezeRecord.sha256(run.freeze()));
        assertThat(verified.parametersSha256()).isEqualTo(FreezeRecord.sha256(run.parameters()));
        assertThat(verified.mappingSha256()).isEqualTo(FreezeRecord.sha256(run.mapping()));
        Map<String, BigDecimal> forward = new LinkedHashMap<>();
        forward.put(NOTE, BigDecimal.ONE);
        forward.put(TIP, BigDecimal.TEN);
        Map<String, BigDecimal> reverse = new LinkedHashMap<>();
        reverse.put(TIP, BigDecimal.TEN);
        reverse.put(NOTE, BigDecimal.ONE);
        assertThat(CostReport.render(run, null, assumptions(forward)).bytes())
                .isEqualTo(CostReport.render(run, null, assumptions(reverse)).bytes());
    }

    @Test void partitionTotalsRetriesAndUncertainUsageUseAllPrimaryAttempts() throws Exception {
        var run = fixture().run();
        ObjectNode candidate = receipt(run.candidate().receipt());
        ObjectNode one = row(candidate, A_ONE);
        one.put(BILLED, TEXT_0_03);
        one.put(CONSERVATIVE, TEXT_0_05);
        ArrayNode signals = one.withArray(TEXT_LLMCALLS);
        signals.addObject().put(TEXT_OUTCOME, TEXT_UNMETERED).put(TEXT_ATTEMPT, 2).put(TEXT_LATENCYMS, 1)
                .put(TEXT_HTTPSTATUS, 200).put(TEXT_GROUPID, "one");
        ObjectNode two = row(candidate, A_TWO);
        two.put(TEXT_STATE, TEXT_FAILED).put(TEXT_FINALSUCCESS, false).put(TEXT_FAILURECLASS, TEXT_SHORT_DELIVERY)
                .put(BILLED, TEXT_0_20).put(CONSERVATIVE, TEXT_0_30);
        two.withArray(TEXT_LLMCALLS).removeAll();
        two.withArray(TEXT_LLMCALLS).addObject().put(TEXT_OUTCOME, "TIMEOUT").put(TEXT_ATTEMPT, 1)
                .put(TEXT_LATENCYMS, 1).put(TEXT_HTTPSTATUS, 0).put(TEXT_GROUPID, TEXT_TWO);
        two.withArray(TEXT_LLMCALLS).addObject().put(TEXT_OUTCOME, HTTP_ERROR).put(TEXT_ATTEMPT, 2)
                .put(TEXT_LATENCYMS, 1).put(TEXT_HTTPSTATUS, 0).put(TEXT_GROUPID, TEXT_TWO);
        two.withArray(TEXT_LLMCALLS).addObject().put(TEXT_OUTCOME, HTTP_ERROR).put(TEXT_ATTEMPT, 1)
                .put(TEXT_LATENCYMS, 1).put(TEXT_HTTPSTATUS, 500).put(TEXT_GROUPID, "other");
        syncOutputs(run.candidate(), candidate);
        CostReport.Rendered rendered = CostReport.render(run, null, null);
        JsonNode arm = workflow(rendered, NOTE).path(TEXT_CANDIDATE);
        assertThat(arm.path(TEXT_FROZEN).asInt()).isEqualTo(2);
        assertThat(arm.path(TEXT_ATTEMPTED).asInt()).isEqualTo(2);
        assertThat(arm.path(TEXT_DELIVERED).asInt()).isEqualTo(1);
        assertThat(arm.path(TEXT_SHORTDELIVERED).asInt()).isEqualTo(1);
        assertThat(arm.path(TEXT_SHORTDELIVEREDNULLCOUNT).asInt()).isEqualTo(1);
        assertThat(arm.path(TEXT_FAILED_2).asInt() + arm.path(TEXT_SHORTDELIVERED).asInt()
                + arm.path(TEXT_INCONCLUSIVE).asInt() + arm.path(TEXT_DELIVERED).asInt()).isEqualTo(2);
        assertThat(arm.path(TEXT_DELIVEREDBILLEDUSD).asText()).isEqualTo(TEXT_0_03);
        assertThat(arm.path(TEXT_NONDELIVEREDBILLEDUSD).asText()).isEqualTo(TEXT_0_20);
        assertThat(arm.path(TEXT_TOTALBILLEDUSD).asText()).isEqualTo("0.23");
        assertThat(arm.path("deliveredConservativeUsd").asText()).isEqualTo(TEXT_0_05);
        assertThat(arm.path("nonDeliveredConservativeUsd").asText()).isEqualTo(TEXT_0_30);
        assertThat(arm.path("totalConservativeUsd").asText()).isEqualTo("0.35");
        assertThat(arm.path("costPerDeliveredCaseUsd").asText()).isEqualTo(TEXT_0_030000);
        assertThat(arm.path(TEXT_COSTPERATTEMPTEDCASEUSD).asText()).isEqualTo("0.115000");
        assertThat(arm.path("deliveryRate").asText()).isEqualTo("0.500000");
        assertThat(arm.path(TEXT_LLMCALLS).asInt()).isEqualTo(5);
        assertThat(arm.path("retries").asInt()).isEqualTo(2);
        assertThat(arm.path(TEXT_OUTCOMES).path(SUCCESS).asInt()).isEqualTo(1);
        assertThat(arm.path(TEXT_OUTCOMES).path(TEXT_UNMETERED).asInt()).isEqualTo(1);
        assertThat(arm.path(TEXT_OUTCOMES).path(HTTP_ERROR).asInt()).isEqualTo(2);
        assertThat(arm.path("unmetered").asInt()).isEqualTo(1);
        assertThat(arm.path("timeout").asInt()).isEqualTo(1);
        assertThat(arm.path("transportFailure").asInt()).isEqualTo(1);
        assertThat(arm.path("otherHttpError").asInt()).isEqualTo(1);
        assertThat(new String(rendered.bytes(), StandardCharsets.UTF_8))
                .contains("UNCERTAIN_USAGE:" + NOTE + ":CANDIDATE:3");
        Path file = temp.resolve("partition-report.json");
        CostReport.writeNew(file, rendered);
        assertThat(CostReport.verify(file, rendered.sha256()).reviewFigures())
                .isEqualTo(ResultsPipeline.operationalCostReview(run));
    }

    @Test void missingPrimaryAndExtraArmRowAreSeparated() throws Exception {
        var run = fixture().run();
        ObjectNode candidate = receipt(run.candidate().receipt());
        ArrayNode rows = candidate.withArray(CASES);
        ObjectNode extra = row(candidate, A_ONE).deepCopy();
        extra.put(TEXT_ID, "reserve-extra");
        rows.add(extra);
        for (int index = rows.size() - 1; index >= 0; index--)
            if (A_TWO.equals(rows.get(index).path(TEXT_ID).asText())) rows.remove(index);
        syncOutputs(run.candidate(), candidate);
        CostReport.Rendered rendered = CostReport.render(run, null, null);
        JsonNode arm = workflow(rendered, NOTE).path(TEXT_CANDIDATE);
        assertThat(arm.path(TEXT_FROZEN).asInt()).isEqualTo(2);
        assertThat(arm.path(TEXT_ATTEMPTED).asInt()).isEqualTo(1);
        assertThat(arm.path(TEXT_MISSING_2).asInt()).isEqualTo(1);
        assertThat(arm.path(TEXT_DELIVERED).asInt()).isEqualTo(1);
        assertThat(new String(rendered.bytes(), StandardCharsets.UTF_8))
                .contains(TEXT_MISSING + NOTE + TEXT_CANDIDATE_1);
    }

    @Test void everyMissingPrimaryCaseGetsAnUncertaintyEntry() throws Exception {
        var run = fixture().run();
        ObjectNode candidate = receipt(run.candidate().receipt());
        ArrayNode rows = candidate.withArray(CASES);
        for (int index = rows.size() - 1; index >= 0; index--)
            if (A_ONE.equals(rows.get(index).path(TEXT_ID).asText())
                    || A_TWO.equals(rows.get(index).path(TEXT_ID).asText())) rows.remove(index);
        syncOutputs(run.candidate(), candidate);
        CostReport.Rendered rendered = CostReport.render(run, null, null);
        assertThat(workflow(rendered, NOTE).path(TEXT_CANDIDATE).path(TEXT_MISSING_2).asInt()).isEqualTo(2);
        JsonNode uncertainties = JSON.readTree(rendered.bytes()).path(TEXT_UNCERTAINTIES);
        assertThat(uncertainties.toString()).contains(TEXT_MISSING + NOTE + TEXT_CANDIDATE_1,
                TEXT_MISSING + NOTE + ":CANDIDATE:2");
    }

    @Test void baselineUsesOnlyTheFrozenChoiceEvenWhenTheOtherArmHasRows() throws Exception {
        var run = fixture().run();
        ObjectNode mini = receipt(run.baselineMini().receipt());
        ObjectNode paid = receipt(run.baseline41().receipt());
        for (String id : List.of(A_ONE, A_TWO)) {
            ObjectNode extra = row(mini, id).deepCopy();
            extra.put(BILLED, "9");
            paid.withArray(CASES).add(extra);
        }
        syncOutputs(run.baseline41(), paid);
        JsonNode note = workflow(CostReport.render(run, null, null), NOTE);
        assertThat(note.path("baselineChoice").asText()).isEqualTo(TEXT_MINI);
        assertThat(note.path(TEXT_BASELINE).path(TEXT_TOTALBILLEDUSD).asText()).isEqualTo(TEXT_0_02);
        assertThat(note.path(TEXT_REVIEW).path("baselineMeanUsd").asText()).isEqualTo(TEXT_0_01);
    }

    @Test void inconsistentStateIsRefused() throws Exception {
        var run = fixture().run();
        ObjectNode candidate = receipt(run.candidate().receipt());
        row(candidate, A_ONE).put(TEXT_STATE, TEXT_FAILED);
        save(run.candidate().receipt(), candidate);
        assertThatThrownBy(() -> CostReport.render(run, null, null))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
    }

    @Test void projectionUsesAttemptedCostAndOwnerAssumptions() throws Exception {
        var run = fixture().run();
        ObjectNode candidate = receipt(run.candidate().receipt());
        row(candidate, A_ONE).put(BILLED, TEXT_0_03);
        row(candidate, A_TWO).put(BILLED, TEXT_0_05);
        row(candidate, A_TWO).put(TEXT_STATE, TEXT_FAILED).put(TEXT_FINALSUCCESS, false)
                .put(TEXT_FAILURECLASS, TEXT_SCHEMA_OR_PARSE);
        save(run.candidate().receipt(), candidate);
        CostReport.Rendered plain = CostReport.render(run, null, null);
        CostReport.Rendered projected = CostReport.render(run, null,
                assumptions(Map.of(NOTE, new BigDecimal(TEXT_100))));
        JsonNode p = workflow(projected, NOTE).path(TEXT_PROJECTION);
        assertThat(p.path("baselineUsd").asText()).isEqualTo("1.000000");
        assertThat(p.path(TEXT_CANDIDATEUSD).asText()).isEqualTo("4.000000");
        assertThat(p.path("differenceUsd").asText()).isEqualTo("3.000000");
        assertThat(p.path("candidatePhp").asText()).isEqualTo("225.00");
        assertThat(p.path("baselinePhp").asText()).isEqualTo("56.25");
        assertThat(p.path("differencePhp").asText()).isEqualTo("168.75");
        assertThat(p.path("usageSource").asText()).isEqualTo(TEXT_OWNER_USAGE_ESTIMATE);
        assertThat(workflow(projected, TIP).path("projectionNote").asText()).isEqualTo("no usage assumption supplied");
        assertThat(workflow(projected, NOTE).path(TEXT_REVIEW))
                .isEqualTo(workflow(plain, NOTE).path(TEXT_REVIEW));
        assertThat(workflow(projected, NOTE).path(TEXT_STATUS))
                .isEqualTo(workflow(plain, NOTE).path(TEXT_STATUS));
        CostReport.Rendered both = CostReport.render(run, null,
                assumptions(Map.of(NOTE, new BigDecimal(TEXT_100), TIP, BigDecimal.ONE)));
        assertThat(workflow(both, TIP).path(TEXT_STATUS)).isEqualTo(workflow(plain, TIP).path(TEXT_STATUS));
        assertThat(workflow(both, TIP).path(TEXT_PROJECTION).isObject()).isTrue();
    }

    /** Release-session audit addition: pins HALF_UP at two PHP places (a DOWN mutant survived). */
    @Test void phpRoundingIsHalfUpAtTwoDecimalPlaces() throws Exception {
        var run = fixture().run();
        ObjectNode candidate = receipt(run.candidate().receipt());
        row(candidate, A_ONE).put(BILLED, TEXT_0_03);
        row(candidate, A_TWO).put(BILLED, TEXT_0_05);
        row(candidate, A_TWO).put(TEXT_STATE, TEXT_FAILED).put(TEXT_FINALSUCCESS, false)
                .put(TEXT_FAILURECLASS, TEXT_SCHEMA_OR_PARSE);
        save(run.candidate().receipt(), candidate);
        CostReport.Assumptions halfCent = new CostReport.Assumptions("owner quoted rate", new BigDecimal("56.255"),
                "owner usage estimate", Map.of(NOTE, new BigDecimal(TEXT_100)));
        JsonNode p = workflow(CostReport.render(run, null, halfCent), NOTE).path(TEXT_PROJECTION);
        assertThat(p.path("baselineUsd").asText()).isEqualTo("1.000000");
        assertThat(p.path("baselinePhp").asText()).isEqualTo("56.26");
        assertThat(p.path("candidatePhp").asText()).isEqualTo("225.02");
        assertThat(p.path("differencePhp").asText()).isEqualTo("168.76");
    }

    @Test void invalidAssumptionsAreRefusedAtBoundaries() throws Exception {
        var run = fixture().run();
        List<CostReport.Assumptions> invalid = List.of(
                new CostReport.Assumptions(TEXT_RATE, BigDecimal.ZERO, TEXT_USAGE, Map.of()),
                new CostReport.Assumptions(TEXT_RATE, new BigDecimal(TEXT_1), TEXT_USAGE, Map.of()),
                new CostReport.Assumptions(TEXT_EMPTY, BigDecimal.ONE, TEXT_USAGE, Map.of()),
                new CostReport.Assumptions("é", BigDecimal.ONE, TEXT_USAGE, Map.of()),
                new CostReport.Assumptions("rate\nsource", BigDecimal.ONE, TEXT_USAGE, Map.of()),
                new CostReport.Assumptions(TEXT_A.repeat(201), BigDecimal.ONE, TEXT_USAGE, Map.of()),
                assumptions(Map.of(NOTE, new BigDecimal(TEXT_1))),
                assumptions(Map.of("UNKNOWN", BigDecimal.ONE)));
        for (CostReport.Assumptions item : invalid)
            assertThatThrownBy(() -> CostReport.render(run, null, item))
                    .isInstanceOf(CostReport.InvalidCostReportInput.class);
        CostReport.Rendered zero = CostReport.render(run, null, assumptions(Map.of(NOTE, BigDecimal.ZERO)));
        assertThat(workflow(zero, NOTE).path(TEXT_PROJECTION).path(TEXT_CANDIDATEUSD).asText())
                .isEqualTo("0.000000");
        assertThat(CostReport.render(run, null, new CostReport.Assumptions(TEXT_A.repeat(200),
                BigDecimal.ONE, TEXT_USAGE, Map.of())).bytes()).isNotEmpty();
    }

    @Test void verifyRejectsDigestAndNoncanonicalBytes() throws Exception {
        var run = fixture().run();
        CostReport.Rendered rendered = CostReport.render(run, null, null);
        Path path = temp.resolve("verify.json");
        CostReport.writeNew(path, rendered);
        assertThatThrownBy(() -> CostReport.verify(path, rendered.sha256().toUpperCase()))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        assertThatThrownBy(() -> CostReport.verify(path, rendered.sha256().substring(1)))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        String changed = TEXT_0.equals(rendered.sha256().substring(0, 1)) ? TEXT_1_2 : TEXT_0;
        assertThatThrownBy(() -> CostReport.verify(path, changed + rendered.sha256().substring(1)))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        String original = Files.readString(path);
        String reordered = original.replaceFirst("\\{\\\"schema\\\":1,\\\"inputs\\\":",
                "{\"inputs\":").replaceFirst("\\\"workflows\\\":", "\"schema\":1,\"workflows\":");
        Files.writeString(path, reordered);
        assertThatThrownBy(() -> CostReport.verify(path, FreezeRecord.sha256(path)))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Files.writeString(path, original + TEXT_EMPTY);
        assertThatThrownBy(() -> CostReport.verify(path, FreezeRecord.sha256(path)))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Files.writeString(path, original.replaceFirst("\\\"schema\\\":1", "\"schema\":1,\"unknown\":1"));
        assertThatThrownBy(() -> CostReport.verify(path, FreezeRecord.sha256(path)))
                .isInstanceOf(CostReport.InvalidCostReportInput.class)
                .hasRootCauseMessage(TEXT_UNEXPECTED_JSON_FIELDS);
        Files.writeString(path, original.replaceFirst("\\\"candidateMeanUsd\\\":\\\"0.01\\\"",
                "\"candidateMeanUsd\":0.01"));
        assertThatThrownBy(() -> CostReport.verify(path, FreezeRecord.sha256(path)))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Files.writeString(path, original.replaceFirst("\\\"reliability\\\":\\{",
                "\"reliability\":{\"unknown\":1,"));
        assertThatThrownBy(() -> CostReport.verify(path, FreezeRecord.sha256(path)))
                .isInstanceOf(CostReport.InvalidCostReportInput.class)
                .hasRootCauseMessage(TEXT_UNEXPECTED_JSON_FIELDS);
        Files.writeString(path, original.replaceFirst("\\\"reliability\\\":", "\"removedReliability\":"));
        assertThatThrownBy(() -> CostReport.verify(path, FreezeRecord.sha256(path)))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Files.write(path, Arrays.copyOf(rendered.bytes(), rendered.bytes().length - 1));
        assertThatThrownBy(() -> CostReport.verify(path, FreezeRecord.sha256(path)))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Files.writeString(path, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(JSON.readTree(original)));
        assertThatThrownBy(() -> CostReport.verify(path, FreezeRecord.sha256(path)))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Path missing = temp.resolve("missing-report.json");
        assertThatThrownBy(() -> CostReport.verify(missing, rendered.sha256()))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        assertThatThrownBy(() -> CostReport.verify(temp, rendered.sha256()))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
    }

    @Test void externalPathAndCreateNewAreEnforced() throws Exception {
        var run = fixture().run();
        CostReport.Rendered rendered = CostReport.render(run, null, null);
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath());
        Path inside = repo.resolve("backend/target/classes/report.json");
        assertThatThrownBy(() -> CostReport.requireOutside(inside, repo))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Path unresolvedRoot = temp.resolve("repo-alias");
        Files.createSymbolicLink(unresolvedRoot, repo);
        assertThatThrownBy(() -> CostReport.requireOutside(inside, unresolvedRoot))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Path insideAlias = temp.resolve("inside-alias");
        Files.createSymbolicLink(insideAlias, repo.resolve("backend/target/classes"));
        assertThatThrownBy(() -> CostReport.requireOutside(insideAlias.resolve("report.json"), repo))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Path traversal = temp.resolve("..").resolve(temp.getFileName()).resolve(TEXT_FRESH_REPORT_JSON);
        assertThatThrownBy(() -> CostReport.requireOutside(traversal, repo))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Path path = temp.resolve(TEXT_FRESH_REPORT_JSON);
        CostReport.writeNew(path, rendered);
        byte[] original = Files.readAllBytes(path);
        assertThatThrownBy(() -> CostReport.writeNew(path, rendered))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        assertThat(Files.readAllBytes(path)).isEqualTo(original);
        Path symlink = temp.resolve("dangling-report.json");
        Files.createSymbolicLink(symlink, temp.resolve("absent.json"));
        assertThatThrownBy(() -> CostReport.writeNew(symlink, rendered))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        Path failed = temp.resolve("failed-report.json");
        assertThatThrownBy(() -> CostReport.writeNew(failed, rendered, () -> {
            throw new CostReport.InvalidCostReportInput("forced verification failure");
        })).isInstanceOf(CostReport.InvalidCostReportInput.class);
        assertThat(Files.exists(failed)).isFalse();
    }

    @Test void swappedReceiptFilesAndOtherFailedPartitionAreVisible() throws Exception {
        var run = fixture().run();
        var swapped = new ResultsPipeline.FrbRunInput(run.repoRoot(), run.freeze(), run.parameters(),
                run.mapping(), run.manifests(), run.baseline41(), run.baselineMini(), run.candidate(),
                run.reserves(), run.compatibilityReports(), run.headCommitTime(),
                run.ownerDispositions(), run.report(), run.synthetic());
        assertThatThrownBy(() -> CostReport.render(swapped, null, null))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        ObjectNode candidate = receipt(run.candidate().receipt());
        row(candidate, TEXT_TIP).put(TEXT_STATE, TEXT_FAILED).put(TEXT_FINALSUCCESS, false)
                .put(TEXT_FAILURECLASS, TEXT_SCHEMA_OR_PARSE).put(BILLED, TEXT_0_15);
        save(run.candidate().receipt(), candidate);
        JsonNode arm = workflow(CostReport.render(run, null, null), TIP).path(TEXT_CANDIDATE);
        assertThat(arm.path(TEXT_FAILED_2).asInt()).isEqualTo(1);
        assertThat(arm.path(TEXT_NONDELIVEREDBILLEDUSD).asText()).isEqualTo(TEXT_0_15);
        assertThat(arm.path(TEXT_DELIVERED).asInt()).isZero();
    }

    @Test void wrongArmModelAndManifestHashAreRefused() throws Exception {
        var run = fixture().run();
        ObjectNode mini = receipt(run.baselineMini().receipt());
        mini.put(TEXT_ARM, PAID_ARM);
        syncOutputs(run.baselineMini(), mini);
        assertThatThrownBy(() -> CostReport.render(run, null, null))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        mini.put(TEXT_ARM, MINI_ARM);
        syncOutputs(run.baselineMini(), mini);
        ObjectNode paid = receipt(run.baseline41().receipt());
        paid.put(TEXT_ARM, MINI_ARM);
        syncOutputs(run.baseline41(), paid);
        assertThatThrownBy(() -> CostReport.render(run, null, null))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        paid.put(TEXT_ARM, PAID_ARM);
        syncOutputs(run.baseline41(), paid);
        ObjectNode candidate = receipt(run.candidate().receipt());
        candidate.put(TEXT_MODEL, "wrong-model");
        save(run.candidate().receipt(), candidate);
        assertThatThrownBy(() -> CostReport.render(run, null, null))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
        candidate.put(TEXT_MODEL, "gpt-6-luna");
        row(candidate, A_ONE).put(TEXT_MANIFESTROWSHA256, "bad");
        syncOutputs(run.candidate(), candidate);
        assertThatThrownBy(() -> CostReport.render(run, null, null))
                .isInstanceOf(ResultsPipeline.InvalidInput.class);
    }

    @Test void exactNegativeScaleAndThirtyFourDigitMeanSurviveVerification() throws Exception {
        FrbPipelineTest builder = new FrbPipelineTest();
        builder.temp = temp;
        var run = builder.fixture(false, 0, 1, false, false, false, 3).run();
        ObjectNode candidate = receipt(run.candidate().receipt());
        row(candidate, TEXT_TIP).put(BILLED, TEXT_1_2);
        row(candidate, "tip-1").put(BILLED, TEXT_0);
        row(candidate, "tip-2").put(BILLED, TEXT_0);
        save(run.candidate().receipt(), candidate);
        CostReport.Rendered rendered = CostReport.render(run, null, null);
        Path file = temp.resolve("scale-report.json");
        CostReport.writeNew(file, rendered);
        var figures = CostReport.verify(file, rendered.sha256()).reviewFigures();
        assertThat(figures).isEqualTo(ResultsPipeline.operationalCostReview(run));
        assertThat(figures.get(TIP).candidateMeanUsd().precision()).isEqualTo(34);
        ObjectNode paid = receipt(run.baseline41().receipt());
        for (JsonNode item : paid.withArray(CASES)) ((ObjectNode) item).put(BILLED, TEXT_0_01);
        save(run.baseline41().receipt(), paid);
        for (JsonNode item : candidate.withArray(CASES))
            if (item.path(TEXT_ID).asText().startsWith(TEXT_TIP)) ((ObjectNode) item).put(BILLED, TEXT_2);
        save(run.candidate().receipt(), candidate);
        CostReport.Rendered negative = CostReport.render(run, null, null);
        Path negativeFile = temp.resolve("negative-scale-report.json");
        CostReport.writeNew(negativeFile, negative);
        var negativeFigures = CostReport.verify(negativeFile, negative.sha256()).reviewFigures();
        assertThat(negativeFigures).isEqualTo(ResultsPipeline.operationalCostReview(run));
        assertThat(negativeFigures.get(TIP).ratio().scale()).isNegative();
    }

    @Test void ledgersAreSortedAndFlagsAndBothCapsAreDisclosed() throws Exception {
        var run = fixture().run();
        StageCapLedger.Stage first = StageCapLedger.Stage.STAGE_1;
        StageCapLedger.Stage second = StageCapLedger.Stage.STAGE_2;
        Map<StageCapLedger.Stage, BigDecimal> caps = new LinkedHashMap<>();
        caps.put(second, new BigDecimal(TEXT_2));
        caps.put(first, new BigDecimal(TEXT_1_2));
        Path approvedFile = temp.resolve("approved.json");
        Files.writeString(approvedFile, "{\"schema\":1,\"caps\":{\"STAGE_1\":\"1.5\",\"STAGE_2\":\"2\"}}");
        ApprovedCaps approved = ApprovedCaps.load(approvedFile);
        Path firstFile = temp.resolve("ledger-one.jsonl");
        try (StageCapLedger ledger = StageCapLedger.open(firstFile, caps, true)) {
            ledger.reserve(first, "synthetic", new BigDecimal(TEXT_0_5))
                    .settle(new BigDecimal(TEXT_0_5), new BigDecimal(TEXT_0_4));
        }
        Path secondFile = temp.resolve("ledger-two.jsonl");
        try (StageCapLedger ignored = StageCapLedger.open(secondFile, caps, true)) { }
        var one = new ProductionSwitchEligibility.CostLedgerInput(firstFile, approved);
        var two = new ProductionSwitchEligibility.CostLedgerInput(secondFile, approved);
        Map<Path, byte[]> inputBytes = new LinkedHashMap<>();
        for (Path path : List.of(run.freeze(), run.parameters(), run.mapping(),
                run.baselineMini().receipt(), run.baseline41().receipt(), run.candidate().receipt(),
                run.baselineMini().delivered(), run.baseline41().delivered(), run.candidate().delivered(),
                firstFile, secondFile, approvedFile)) inputBytes.put(path, Files.readAllBytes(path));
        for (Path path : run.manifests().values()) inputBytes.put(path, Files.readAllBytes(path));
        Set<String> temporaryBefore = temporaryEvidenceDirectories();
        CostReport.Rendered left = CostReport.render(run, List.of(one, two), null);
        CostReport.Rendered right = CostReport.render(run, List.of(two, one), null);
        assertThat(left.bytes()).isEqualTo(right.bytes());
        for (var input : inputBytes.entrySet()) {
            Path path = input.getKey();
            assertThat(Files.readAllBytes(path)).isEqualTo(input.getValue());
        }
        assertThat(temporaryEvidenceDirectories()).isEqualTo(temporaryBefore);
        JsonNode root = JSON.readTree(left.bytes());
        assertThat(root.path(TEXT_LEDGERS).size()).isEqualTo(2);
        assertThat(root.path(TEXT_LEDGERS).get(0).path(TEXT_SHA256).asText())
                .isLessThan(root.path(TEXT_LEDGERS).get(1).path(TEXT_SHA256).asText());
        JsonNode firstLedger = root.path(TEXT_LEDGERS).get(0).path(TEXT_SHA256).asText()
                .equals(FreezeRecord.sha256(firstFile)) ? root.path(TEXT_LEDGERS).get(0) : root.path(TEXT_LEDGERS).get(1);
        JsonNode stages = firstLedger.path("stages");
        assertThat(stages.get(0).path(TEXT_NAME).asText()).isEqualTo("STAGE_1");
        assertThat(stages.get(0).path("approvedCapUsd").asText()).isEqualTo("1.5");
        assertThat(stages.get(0).path("finalCapUsd").asText()).isEqualTo("1.0");
        assertThat(new BigDecimal(stages.get(0).path("spentUsd").asText())).isEqualByComparingTo(TEXT_0_5);
        assertThat(new BigDecimal(stages.get(0).path(BILLED).asText())).isEqualByComparingTo(TEXT_0_4);
        assertThat(root.path(TEXT_LEDGERFLAGS).toString()).contains(TEXT_COST_CAPS_DIFFER_FROM_APPROVAL_STAG);
        assertThat(root.path(TEXT_UNCERTAINTIES).toString())
                .contains("LEDGER_FLAG:COST_CAPS_DIFFER_FROM_APPROVAL:STAGE_1");
        assertThat(root.path("disclosures").path(TEXT_LEDGERFLAGS).asText())
                .contains("not approvable by a financial approval");
        Path file = temp.resolve("ledger-report.json");
        CostReport.writeNew(file, left);
        assertThat(CostReport.verify(file, left.sha256()).ledgerFlags())
                .containsExactly(TEXT_COST_CAPS_DIFFER_FROM_APPROVAL_STAG);
        byte[] capturedLedger = Files.readAllBytes(firstFile);
        CostReport.Rendered captured = CostReport.render(run, List.of(one), null);
        try {
            CostReport.Rendered afterChange = CostReport.render(run, List.of(one), null,
                    source -> Files.writeString(source, "changed after capture"));
            assertThat(afterChange.bytes()).isEqualTo(captured.bytes());
        } finally {
            Files.write(firstFile, capturedLedger);
        }
        assertThatThrownBy(() -> CostReport.render(run, List.of(one, one), null))
                .isInstanceOf(CostReport.InvalidCostReportInput.class);
    }

    @Test void oneNonDeliveredCaseAndZeroAttemptedCaseRemainVisible() throws Exception {
        var run = fixture().run();
        ObjectNode candidate = receipt(run.candidate().receipt());
        row(candidate, TEXT_TIP).put(TEXT_STATE, "INCONCLUSIVE").put(TEXT_FINALSUCCESS, false)
                .put(TEXT_FAILURECLASS, TEXT_SHORT_DELIVERY);
        save(run.candidate().receipt(), candidate);
        JsonNode tip = workflow(CostReport.render(run, null, null), TIP);
        assertThat(tip.path(TEXT_CANDIDATE).path(TEXT_INCONCLUSIVE).asInt()).isEqualTo(1);
        assertThat(tip.path(TEXT_CANDIDATE).path(TEXT_DELIVERED).asInt()).isZero();
        assertThat(tip.path(TEXT_CANDIDATE).path(TEXT_SHORTDELIVEREDNULLCOUNT).asInt()).isEqualTo(1);
        assertThat(tip.path(TEXT_REVIEW).path("candidateMeanUsd").isNull()).isTrue();
        ArrayNode rows = candidate.withArray(CASES);
        for (int index = rows.size() - 1; index >= 0; index--)
            if (TEXT_TIP.equals(rows.get(index).path(TEXT_ID).asText())) rows.remove(index);
        syncOutputs(run.candidate(), candidate);
        JsonNode empty = workflow(CostReport.render(run, null, null), TIP).path(TEXT_CANDIDATE);
        assertThat(empty.path(TEXT_ATTEMPTED).asInt()).isZero();
        assertThat(empty.path(TEXT_COSTPERATTEMPTEDCASEUSD).isNull()).isTrue();
    }

    @Test void conservativeMappingChangesSelectedPerCaseCostWithoutChangingRawTotals() throws Exception {
        var run = fixture().run();
        ObjectNode candidate = receipt(run.candidate().receipt());
        row(candidate, A_ONE).put(CONSERVATIVE, "0.10").put(BILLED, TEXT_0_02);
        row(candidate, A_TWO).put(CONSERVATIVE, TEXT_0_20).put(BILLED, "0.04");
        save(run.candidate().receipt(), candidate);
        CostReport.Rendered billed = CostReport.render(run, null, null);
        assertThat(workflow(billed, NOTE).path(TEXT_CANDIDATE).path(TEXT_COSTPERATTEMPTEDCASEUSD).asText())
                .isEqualTo(TEXT_0_030000);
        ObjectNode mapping = (ObjectNode) JSON.readTree(Files.readAllBytes(run.mapping()));
        mapping.put("costFigure", CONSERVATIVE);
        save(run.mapping(), mapping);
        resign(run.mapping());
        ObjectNode freeze = (ObjectNode) JSON.readTree(Files.readAllBytes(run.freeze()));
        freeze.put("evidenceMappingSha256", FreezeRecord.sha256(run.mapping()));
        updateFreezeHash(run, freeze);
        CostReport.Rendered conservative = CostReport.render(run, null, null);
        JsonNode arm = workflow(conservative, NOTE).path(TEXT_CANDIDATE);
        assertThat(arm.path(TEXT_COSTPERATTEMPTEDCASEUSD).asText()).isEqualTo("0.150000");
        assertThat(arm.path(TEXT_DELIVEREDBILLEDUSD).asText()).isEqualTo("0.06");
        Path file = temp.resolve("conservative-report.json");
        CostReport.writeNew(file, conservative);
        var verified = CostReport.verify(file, conservative.sha256());
        assertThat(verified.reviewFigures()).isEqualTo(ResultsPipeline.operationalCostReview(run));
        assertThat(verified.costFigureByWorkflow()).containsEntry(NOTE, CONSERVATIVE);
    }

    @Test void frozenWorkflowWithoutManifestCaseIsUndeterminedAndUncertain() throws Exception {
        var run = fixture().run();
        ObjectNode parameters = (ObjectNode) JSON.readTree(Files.readAllBytes(run.parameters()));
        ObjectNode workflows = (ObjectNode) parameters.path(TEXT_WORKFLOWS);
        ObjectNode added = ((ObjectNode) workflows.path(NOTE)).deepCopy();
        added.put("primarySize", 1);
        added.set("subgroups", JSON.createObjectNode());
        workflows.set(TEXT_EMPTY_WORKFLOW, added);
        ((ArrayNode) parameters.path("routes").path("INTERACTIVE_QUIZ").path(TEXT_WORKFLOWS))
                .add(TEXT_EMPTY_WORKFLOW);
        save(run.parameters(), parameters);
        resign(run.parameters());
        ObjectNode freeze = (ObjectNode) JSON.readTree(Files.readAllBytes(run.freeze()));
        freeze.put("parametersSha256", FreezeRecord.sha256(run.parameters()));
        ((ObjectNode) freeze.path("costForecastUsdPerDeliveredCase")).put(TEXT_EMPTY_WORKFLOW, 1);
        ((ArrayNode) freeze.path("arms").path("LUNA").path(TEXT_WORKFLOWS)).add(TEXT_EMPTY_WORKFLOW);
        ((ObjectNode) freeze.path("compatibilitySuites")).put("SyntheticSuite0", TEXT_EMPTY_WORKFLOW);
        updateFreezeHash(run, freeze);
        CostReport.Rendered rendered = CostReport.render(run, null, null);
        JsonNode empty = workflow(rendered, TEXT_EMPTY_WORKFLOW);
        assertThat(empty.path(TEXT_STATUS).asText()).isEqualTo("UNDETERMINED");
        assertThat(empty.path(TEXT_BASELINE).path(TEXT_FROZEN).asInt()).isZero();
        assertThat(empty.path(TEXT_REVIEW).path("ratio").isNull()).isTrue();
        assertThat(JSON.readTree(rendered.bytes()).path(TEXT_UNCERTAINTIES).toString())
                .contains("UNDETERMINED:EMPTY_WORKFLOW");
        Path file = temp.resolve("empty-workflow-report.json");
        CostReport.writeNew(file, rendered);
        assertThat(CostReport.verify(file, rendered.sha256()).reviewFigures())
                .isEqualTo(ResultsPipeline.operationalCostReview(run));
    }
}
