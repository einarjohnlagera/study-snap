package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AX-4b: persistence of the reporting-only event counts in the Stage 1 row and each recheck repeat.
 * Old bytes read as not recorded, a null-count row keeps the golden bytes, a malformed counts record is
 * refused on read, and no comparison, completeness, baseline, recheck-plan or FRB result changes. */
class EventCountsReceiptTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String DEDUP = "deduplication:NOT_OBSERVABLE";
    private static final String THREW = "shortDelivery:WORKFLOW_THREW";
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String TIP = "STUDY_TIP";
    private static final String PARSE = "SCHEMA_OR_PARSE";
    private static final String UNKNOWN = "UNKNOWN";
    private static final String BASELINE = "BASELINE_MINI";
    private static final String LUNA = "LUNA";
    private static final String MODEL = "synthetic-baseline-model";
    private static final String HEAD = "head";
    private static final String FREEZE = "freeze";
    private static final String CASE_SET = "set";
    private static final String COMPLETE_ID = "a-complete";
    private static final String FAILED_ID = "a-failed";
    private static final String THROWN_ID = "a-thrown";
    private static final String CLASS_B_ID = "b-tip";
    private static final String EVENT_COUNTS = "eventCounts";
    private static final String CASES = "cases";
    private static final String HASH_COMPLETE = "h-complete";
    private static final String HASH_TIP = "h-tip";
    private static final String DELIVERED_FILE = "delivered-outputs.jsonl";
    private static final String GOLDEN_MODEL = "model";
    private static final String GOLDEN_CASE = "case";
    private static final String GOLDEN_PARSE = "PARSE";
    private static final String GOLDEN_FILE = "file";
    private static final String SOURCE_DIRECTORY = "backend/src/test/java/com/studysnap/backend/benchmark";
    /** An absorbed omission on a COMPLETE row: omissions and rejections above zero, so a rule that
     * treated either as a failure would change a state, a comparison or a verdict. */
    private static final EventCounts ABSORBED = new EventCounts(2, 1, 1, 1, 1, 0, null, List.of(DEDUP));
    private static final EventCounts OMITTED = new EventCounts(2, 0, 1, 0, 1, 1, null, List.of(DEDUP));
    private static final EventCounts THROWN = new EventCounts(2, 1, 1, 0, 1, null, null, List.of(DEDUP, THREW));
    private static final EventCounts OTHER = new EventCounts(5, 2, 3, 2, 4, 0, null, List.of(DEDUP));
    // Printed by the pre-edit serializer on 2026-11-18; copied verbatim from ReceiptCompatibilityTest.
    private static final String OLD_STAGE = """
            {"head":"head","freezeSha256":"freeze","arm":"LUNA","model":"model","stage":"STAGE_1","startedAt":0.0,"endedAt":0.0,"ledgerRecordCount":1,"unreconciled":false,"caseSetSha256":"set","cases":[{"id":"case","workflow":"workflow","manifestRowSha256":"hash","state":"COMPLETE","firstAttemptClean":true,"finalSuccess":true,"failureClass":null,"conservativeUsd":1,"billedUsd":1,"llmCalls":[{"outcome":"SUCCESS","attempt":1,"latencyMs":2,"httpStatus":200,"groupId":"group"}],"attempt1BodyHashes":["digest"],"deliveredOutputSha256":null}],"triggers":{},"deliveredOutputsFileSha256":null}
            """.strip();
    private static final String OLD_RECHECK = """
            {"head":"head","freezeSha256":"freeze","arm":"LUNA","model":"model","recheckEligibleFailureClasses":["PARSE"],"cases":[{"caseId":"case","originalFailureClass":"PARSE","repeats":[{"recheckIndex":1,"finalFailureClass":"PARSE","evidence":"SCORED","protocolDeviation":null,"deliveredOutputSha256":null,"deliveredOutputsFileSha256":"file","providerRejected":false},{"recheckIndex":2,"finalFailureClass":"PARSE","evidence":"SCORED","protocolDeviation":null,"deliveredOutputSha256":null,"deliveredOutputsFileSha256":"file","providerRejected":false}]}],"caseSetSha256":"set"}
            """.strip();
    private static final String THROWN_JSON = "{\"validatorRejections\":2,\"providerRejections\":1,"
            + "\"consistencyRetries\":1,\"wrapperRetries\":0,\"omissions\":1,\"shortDelivery\":null,"
            + "\"deduplication\":null,\"unavailable\":[\"" + DEDUP + "\",\"" + THREW + "\"]}";
    @TempDir Path temp;

    private record Reader(int count, String reason) {}
    private record Pair(Stage1Receipt populated, Stage1Receipt stripped, Path outputs) {}

    private static Stage1Receipt.CaseRow goldenRow(EventCounts counts) {
        return new Stage1Receipt.CaseRow(GOLDEN_CASE, "workflow", "hash", CaseArmOutcome.State.COMPLETE, true, true,
                null, BigDecimal.ONE, BigDecimal.ONE, List.of(new Stage1Receipt.Signal("SUCCESS", 1, 2, 200, "group")),
                List.of("digest"), null, null, null, counts);
    }

    private static RecheckReceipt.Repeat goldenRepeat(int index, EventCounts counts) {
        return new RecheckReceipt.Repeat(index, GOLDEN_PARSE, RouteVerdictCalculator.Evidence.SCORED, null, null,
                GOLDEN_FILE, false, null, null, counts);
    }

    private static Stage1Receipt stage(List<Stage1Receipt.CaseRow> rows) {
        return new Stage1Receipt(HEAD, FREEZE, LUNA, GOLDEN_MODEL, StageCapLedger.Stage.STAGE_1, Instant.EPOCH,
                Instant.EPOCH, 1, false, CASE_SET, rows, Map.of(), null);
    }

    private static RecheckReceipt recheck(EventCounts first, EventCounts second) {
        return new RecheckReceipt(HEAD, FREEZE, LUNA, GOLDEN_MODEL, Set.of(GOLDEN_PARSE), List.of(new RecheckReceipt.Case(
                GOLDEN_CASE, GOLDEN_PARSE, List.of(goldenRepeat(1, first), goldenRepeat(2, second)))), CASE_SET);
    }

    /** Copies a row through the pre-counts constructor: the stripped twin of a populated row. */
    private static Stage1Receipt.CaseRow strip(Stage1Receipt.CaseRow row) {
        return new Stage1Receipt.CaseRow(row.id(), row.workflow(), row.manifestRowSha256(), row.state(),
                row.firstAttemptClean(), row.finalSuccess(), row.failureClass(), row.conservativeUsd(),
                row.billedUsd(), row.llmCalls(), row.attempt1BodyHashes(), row.deliveredOutputSha256(),
                row.deliveredQuestionCount(), row.failureEvidence());
    }

    private static Stage1Receipt.CaseRow recount(Stage1Receipt.CaseRow row, EventCounts counts) {
        return new Stage1Receipt.CaseRow(row.id(), row.workflow(), row.manifestRowSha256(), row.state(),
                row.firstAttemptClean(), row.finalSuccess(), row.failureClass(), row.conservativeUsd(),
                row.billedUsd(), row.llmCalls(), row.attempt1BodyHashes(), row.deliveredOutputSha256(),
                row.deliveredQuestionCount(), row.failureEvidence(), counts);
    }

    private static Stage1Receipt withRows(Stage1Receipt receipt, List<Stage1Receipt.CaseRow> rows) {
        return new Stage1Receipt(receipt.head(), receipt.freezeSha256(), receipt.arm(), receipt.model(),
                receipt.stage(), receipt.startedAt(), receipt.endedAt(), receipt.ledgerRecordCount(),
                receipt.unreconciled(), receipt.caseSetSha256(), rows, receipt.triggers(),
                receipt.deliveredOutputsFileSha256());
    }

    private static Stage1Receipt stripped(Stage1Receipt receipt) {
        return withRows(receipt, receipt.cases().stream().map(EventCountsReceiptTest::strip).toList());
    }

    // ---- Compatibility: old bytes, golden bytes, determinism ----

    @Test void aNullCountRowAndRepeatKeepTheGoldenBytesAndOldBytesReadAsNotRecorded() throws Exception {
        assertThat(JSON.writeValueAsString(stage(List.of(goldenRow(null))))).isEqualTo(OLD_STAGE);
        assertThat(JSON.writeValueAsString(recheck(null, null))).isEqualTo(OLD_RECHECK);
        Path oldStage = Files.writeString(temp.resolve("old-stage.json"), OLD_STAGE);
        Path oldRecheck = Files.writeString(temp.resolve("old-recheck.json"), OLD_RECHECK);
        Stage1Receipt stage = Stage1Receipt.read(oldStage);
        assertThat(stage.cases().getFirst().eventCounts()).isNull();
        assertThat(stage).isEqualTo(stage(List.of(goldenRow(null))));
        assertThat(RecheckReceipt.read(oldRecheck).cases().getFirst().repeats())
                .allSatisfy(repeat -> assertThat(repeat.eventCounts()).isNull());
        assertThat(RecheckReceipt.read(oldRecheck)).isEqualTo(recheck(null, null));
    }

    @Test void populatedCountsAreTheLastKeyWithEveryInnerKeyAndRoundTrip() throws Exception {
        String row = JSON.writeValueAsString(goldenRow(THROWN));
        assertThat(row).isEqualTo("{\"id\":\"case\",\"workflow\":\"workflow\",\"manifestRowSha256\":\"hash\","
                + "\"state\":\"COMPLETE\",\"firstAttemptClean\":true,\"finalSuccess\":true,\"failureClass\":null,"
                + "\"conservativeUsd\":1,\"billedUsd\":1,\"llmCalls\":[{\"outcome\":\"SUCCESS\",\"attempt\":1,"
                + "\"latencyMs\":2,\"httpStatus\":200,\"groupId\":\"group\"}],\"attempt1BodyHashes\":[\"digest\"],"
                + "\"deliveredOutputSha256\":null,\"eventCounts\":" + THROWN_JSON + "}");
        assertThat(JSON.readValue(row, Stage1Receipt.CaseRow.class)).isEqualTo(goldenRow(THROWN));
        String repeat = JSON.writeValueAsString(goldenRepeat(1, THROWN));
        assertThat(repeat).isEqualTo("{\"recheckIndex\":1,\"finalFailureClass\":\"PARSE\",\"evidence\":\"SCORED\","
                + "\"protocolDeviation\":null,\"deliveredOutputSha256\":null,\"deliveredOutputsFileSha256\":\"file\","
                + "\"providerRejected\":false,\"eventCounts\":" + THROWN_JSON + "}");
        assertThat(JSON.readValue(repeat, RecheckReceipt.Repeat.class)).isEqualTo(goldenRepeat(1, THROWN));
        Path stageFile = temp.resolve("stage.json");
        stage(List.of(goldenRow(THROWN))).write(stageFile);
        assertThat(Stage1Receipt.read(stageFile).cases().getFirst().eventCounts()).isEqualTo(THROWN);
        Path recheckFile = temp.resolve("recheck.json");
        recheck(OMITTED, THROWN).write(recheckFile);
        assertThat(RecheckReceipt.read(recheckFile).cases().getFirst().repeats())
                .extracting(RecheckReceipt.Repeat::eventCounts).containsExactly(OMITTED, THROWN);
    }

    @Test void identicalReceiptsGiveIdenticalBytes() throws Exception {
        EventCounts copy = new EventCounts(2, 1, 1, 0, 1, null, null, new ArrayList<>(List.of(DEDUP, THREW)));
        assertThat(JSON.writeValueAsBytes(stage(List.of(goldenRow(THROWN)))))
                .isEqualTo(JSON.writeValueAsBytes(stage(List.of(goldenRow(copy)))));
        assertThat(JSON.writeValueAsBytes(recheck(THROWN, OMITTED)))
                .isEqualTo(JSON.writeValueAsBytes(recheck(copy, OMITTED)));
        assertThat(JSON.writeValueAsString(recheck(OMITTED, THROWN)))
                .isNotEqualTo(JSON.writeValueAsString(recheck(THROWN, OMITTED)));
    }

    // ---- Read-side refusal: a malformed counts record never reads as a count ----

    private static final List<String[]> TAMPERS = List.of(
            new String[] {"\"omissions\":1,", ""},
            new String[] {"\"validatorRejections\":2,", ""},
            new String[] {"\"omissions\":1", "\"omissions\":-1"},
            new String[] {"\"omissions\":1", "\"omissions\":null"},
            new String[] {"\"deduplication\":null", "\"deduplication\":0"},
            new String[] {"\"shortDelivery\":null", "\"shortDelivery\":0"},
            new String[] {"[\"" + DEDUP + "\",\"" + THREW + "\"]", "[\"" + THREW + "\",\"" + DEDUP + "\"]"},
            new String[] {DEDUP, "deduplication:NO_PRODUCTION_EVENT"},
            new String[] {THREW, "shortDelivery:HARNESS_FAILURE_X"},
            new String[] {"[\"" + DEDUP + "\",\"" + THREW + "\"]", "null"},
            new String[] {"\"wrapperRetries\":0", "\"wrapperRetries\":0,\"extra\":1"});

    @Test void aMalformedCountsRecordIsRefusedOnReadByBothReceipts() throws Exception {
        String stageText = JSON.writeValueAsString(stage(List.of(goldenRow(THROWN))));
        String recheckText = JSON.writeValueAsString(recheck(THROWN, THROWN));
        Path control = Files.writeString(temp.resolve("control-stage.json"), stageText);
        Path recheckControl = Files.writeString(temp.resolve("control-recheck.json"), recheckText);
        assertThat(Stage1Receipt.read(control).cases().getFirst().eventCounts()).isEqualTo(THROWN);
        assertThat(RecheckReceipt.read(recheckControl).cases().getFirst().repeats().getFirst().eventCounts())
                .isEqualTo(THROWN);
        int index = 0;
        for (String[] tamper : TAMPERS) {
            String fragment = THROWN_JSON.replace(tamper[0], tamper[1]);
            assertThat(fragment).as(tamper[0]).isNotEqualTo(THROWN_JSON);
            // The receipt readers are asserted first, so a validation mutant dies on the READ path itself.
            Path stageFile = Files.writeString(temp.resolve("stage-" + index + ".json"),
                    stageText.replace(THROWN_JSON, fragment));
            assertThatThrownBy(() -> Stage1Receipt.read(stageFile)).as(fragment)
                    .isInstanceOf(Stage1Receipt.ProtocolDeviation.class);
            Path recheckFile = Files.writeString(temp.resolve("recheck-" + index++ + ".json"),
                    recheckText.replaceFirst(Pattern.quote(THROWN_JSON), java.util.regex.Matcher.quoteReplacement(fragment)));
            assertThatThrownBy(() -> RecheckReceipt.read(recheckFile)).as(fragment)
                    .isInstanceOf(DeliveredOutputs.InvalidOutput.class);
            assertThatThrownBy(() -> JSON.readValue(fragment, EventCounts.class)).as(fragment)
                    .isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
        }
        // The validation cause is the counts record itself, not an incidental parse failure.
        String missingKey = THROWN_JSON.replace("\"omissions\":1,", "");
        String oldReason = THROWN_JSON.replace(DEDUP, "deduplication:NO_PRODUCTION_EVENT");
        assertThatThrownBy(() -> JSON.readValue(missingKey, EventCounts.class))
                .hasRootCauseInstanceOf(EventCounts.InvalidEventCounts.class);
        assertThatThrownBy(() -> JSON.readValue(oldReason, EventCounts.class))
                .hasRootCauseInstanceOf(EventCounts.InvalidEventCounts.class);
    }

    @Test void observedZeroAndNullWithItsReasonAreBothAcceptedOnRead() throws Exception {
        EventCounts zeros = new EventCounts(0, 0, 0, 0, 0, 0, null, List.of(DEDUP));
        Path file = temp.resolve("zeros.json");
        stage(List.of(goldenRow(zeros), goldenRow(EventCounts.harnessFailure()))).write(file);
        assertThat(Stage1Receipt.read(file).cases()).extracting(Stage1Receipt.CaseRow::eventCounts)
                .containsExactly(zeros, EventCounts.harnessFailure());
        assertThat(zeros).isNotEqualTo(EventCounts.harnessFailure());
    }

    // ---- fromRun writes the outcome's counts per row; nothing else in the row depends on them ----

    private static ArmAssertingInterceptor.CallReceipt call(String id) {
        var metered = new MeteringInterceptor.Call(id, "cell", 1, 1, 200, null, 0, List.of(), 0, true,
                0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, null, false);
        return new ArmAssertingInterceptor.CallReceipt(metered, 1, "digest-" + id);
    }

    private static List<AttemptOutcome> attempts(String id) {
        return List.of(new AttemptOutcome(id + "-seq-1", 1, AttemptOutcome.Kind.OK, false,
                BigDecimal.ONE, BigDecimal.ONE));
    }

    private static List<CaseArmOutcome> outcomes(boolean counted) {
        List<CaseArmOutcome> outcomes = new ArrayList<>();
        outcomes.add(CaseArmOutcome.classify(COMPLETE_ID, attempts(COMPLETE_ID), true, false, null, null, null,
                counted ? ABSORBED : null));
        outcomes.add(CaseArmOutcome.classify(FAILED_ID, attempts(FAILED_ID), false, false, PARSE, null, null,
                counted ? OMITTED : null));
        outcomes.add(CaseArmOutcome.classify(THROWN_ID, attempts(THROWN_ID), false, false, UNKNOWN, null, null,
                counted ? THROWN : null));
        outcomes.add(CaseArmOutcome.classify(CLASS_B_ID, attempts(CLASS_B_ID), true, false, null));
        return outcomes;
    }

    private static Map<String, String> workflows() {
        return Map.of(COMPLETE_ID, NOTE, FAILED_ID, NOTE, THROWN_ID, NOTE, CLASS_B_ID, TIP);
    }

    private static Map<String, String> hashes() {
        return Map.of(COMPLETE_ID, HASH_COMPLETE, FAILED_ID, "h-failed", THROWN_ID, "h-thrown", CLASS_B_ID, HASH_TIP);
    }

    private Stage1Receipt fromRun(List<CaseArmOutcome> outcomes, String arm, Path directory) throws Exception {
        Files.createDirectories(directory);
        Map<String, List<ArmAssertingInterceptor.CallReceipt>> calls = new LinkedHashMap<>();
        for (CaseArmOutcome outcome : outcomes) calls.put(outcome.caseArmId(), List.of(call(outcome.caseArmId())));
        StageRunner.RunSummary run = new StageRunner.RunSummary(outcomes,
                new StageCapLedger(Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.ONE)), calls);
        Map<String, Object> content = new LinkedHashMap<>();
        for (CaseArmOutcome outcome : outcomes) content.put(outcome.caseArmId(), List.of("delivered"));
        DeliveredOutputs.Written written = DeliveredOutputs.write(directory.resolve(DELIVERED_FILE),
                arm, 0, outcomes, workflows(), hashes(), content);
        return Stage1Receipt.fromRun(FreezeGuard.dryEvidence(null, FREEZE, HEAD), arm, MODEL,
                StageCapLedger.Stage.STAGE_1, Instant.EPOCH, CASE_SET, hashes(), workflows(), run, written);
    }

    private Pair pair(String arm, String name) throws Exception {
        Stage1Receipt populated = fromRun(outcomes(true), arm, temp.resolve(name));
        return new Pair(populated, stripped(populated), temp.resolve(name).resolve(DELIVERED_FILE));
    }

    private static JsonNode withoutCountsOrEndTime(Stage1Receipt receipt) {
        ObjectNode tree = JSON.valueToTree(receipt);
        tree.remove("endedAt");
        for (JsonNode row : tree.path(CASES)) ((ObjectNode) row).remove(EVENT_COUNTS);
        return tree;
    }

    @Test void fromRunPersistsEachRowsOwnCountsAndChangesNothingElse() throws Exception {
        Stage1Receipt populated = fromRun(outcomes(true), LUNA, temp.resolve("populated"));
        Stage1Receipt bare = fromRun(outcomes(false), LUNA, temp.resolve("bare"));
        assertThat(populated.cases()).extracting(Stage1Receipt.CaseRow::eventCounts)
                .containsExactly(ABSORBED, OMITTED, THROWN, null);
        assertThat(bare.cases()).allSatisfy(row -> assertThat(row.eventCounts()).isNull());
        assertThat(withoutCountsOrEndTime(populated)).isEqualTo(withoutCountsOrEndTime(bare));
        assertThat(populated.cases()).extracting(EventCountsReceiptTest::strip).isEqualTo(bare.cases());
        Path file = temp.resolve("populated-receipt.json");
        populated.write(file);
        String text = Files.readString(file);
        assertThat(text.split("\"" + EVENT_COUNTS + "\"", -1)).hasSize(4);
        assertThat(Stage1Receipt.read(file).cases()).isEqualTo(populated.cases());
        CaseArmOutcome stopped = CaseArmOutcome.classify("a-stopped", attempts("a-stopped"), false, true,
                "INCONCLUSIVE", null, null, ABSORBED);
        assertThat(stopped.eventCounts()).isNull();
    }

    private record Compared(String caseId, Stage1Receipt.Comparison result, String deviation) {}

    private static List<Compared> compared(Stage1Receipt baseline, Stage1Receipt candidate) {
        return Stage1Receipt.compare(baseline, candidate).stream().map(item -> new Compared(item.caseId(),
                item.result(), item.deviation() == null ? null : item.deviation().getMessage())).toList();
    }

    @Test void compareAndCompleteIgnoreTheCounts() throws Exception {
        Pair pair = pair(LUNA, "compare");
        Stage1Receipt otherCounts = withRows(pair.populated(), pair.populated().cases().stream()
                .map(row -> recount(row, OTHER)).toList());
        List<Compared> expected = compared(pair.stripped(), pair.stripped());
        assertThat(expected).extracting(Compared::result).containsOnly(Stage1Receipt.Comparison.MATCH).hasSize(4);
        assertThat(compared(pair.populated(), otherCounts)).isEqualTo(expected);
        assertThat(compared(pair.stripped(), pair.populated())).isEqualTo(expected);
        assertThat(compared(pair.populated(), pair.stripped())).isEqualTo(expected);
        Stage1Receipt changed = withRows(pair.stripped(), List.of(pair.stripped().cases().getFirst()));
        assertThat(compared(pair.populated(), withRows(otherCounts, List.of(otherCounts.cases().getFirst()))))
                .isEqualTo(compared(pair.stripped(), changed));
        Stage1Receipt completeOnly = withRows(pair.populated(), List.of(pair.populated().cases().getFirst(),
                pair.populated().cases().getLast()));
        assertThat(completeOnly.cases().getFirst().eventCounts().omissions()).isPositive();
        assertThat(completeOnly.complete()).isTrue();
        assertThat(stripped(completeOnly).complete()).isTrue();
        assertThat(pair.populated().complete()).isFalse();
        assertThat(pair.stripped().complete()).isFalse();
    }

    private static FreezeRecord freeze() {
        return new FreezeRecord(HEAD, FREEZE, FREEZE, Map.of(), Map.of(),
                Map.of(BASELINE, new FreezeRecord.Arm(MODEL, List.of(NOTE, TIP))), Map.of(NOTE, MODEL),
                LocalDate.of(2026, 12, 9), Set.of(PARSE));
    }

    private static String baselineOutcome(List<Stage1Receipt> baselines, Map<String, String> planned) {
        try {
            Stage1Receipt.requireCompleteBaselines(baselines, CASE_SET, planned, freeze(), FREEZE, HEAD);
            return "accepted";
        } catch (Stage1Receipt.ProtocolDeviation deviation) {
            return deviation.getMessage();
        }
    }

    @Test void requireCompleteBaselinesIgnoresTheCounts() throws Exception {
        Pair pair = pair(BASELINE, "baselines");
        Stage1Receipt completePopulated = withRows(pair.populated(), List.of(pair.populated().cases().getFirst(),
                pair.populated().cases().getLast()));
        Map<String, String> planned = Map.of(COMPLETE_ID, HASH_COMPLETE, CLASS_B_ID, HASH_TIP);
        assertThat(baselineOutcome(List.of(completePopulated), planned)).isEqualTo("accepted");
        assertThat(baselineOutcome(List.of(stripped(completePopulated)), planned)).isEqualTo("accepted");
        for (Map<String, String> wrong : List.of(Map.of(COMPLETE_ID, HASH_COMPLETE), hashes()))
            assertThat(baselineOutcome(List.of(completePopulated), wrong))
                    .isEqualTo(baselineOutcome(List.of(stripped(completePopulated)), wrong))
                    .isNotEqualTo("accepted");
        // Recorded final failures still cover their planned cases; event counts remain irrelevant.
        assertThat(baselineOutcome(List.of(pair.populated()), hashes()))
                .isEqualTo(baselineOutcome(List.of(pair.stripped()), hashes())).isEqualTo("accepted");
    }

    @Test void recheckPlanBuildIgnoresTheCounts() throws Exception {
        Pair pair = pair(LUNA, "plan");
        RecheckPlan.Decision populated = RecheckPlan.build(pair.populated(), pair.outputs(), freeze(), hashes());
        RecheckPlan.Decision stripped = RecheckPlan.build(pair.stripped(), pair.outputs(), freeze(), hashes());
        assertThat(populated).isEqualTo(stripped);
        assertThat(populated.eligible()).extracting(RecheckPlan.Eligible::caseId).containsExactly(FAILED_ID);
        assertThat(populated.refused()).extracting(RecheckPlan.Refused::caseId)
                .containsExactly(COMPLETE_ID, THROWN_ID, CLASS_B_ID);
    }

    // ---- FRB differential: populated versus stripped receipts on one fixture ----

    private static final Set<String> RECEIPT_DIGEST_KEYS = Set.of("/receiptSha256/BASELINE_MINI",
            "/receiptSha256/LUNA");

    private static void diff(String path, JsonNode left, JsonNode right, Set<String> out) {
        if (left != null && right != null && left.isObject() && right.isObject()) {
            Set<String> names = new TreeSet<>();
            left.fieldNames().forEachRemaining(names::add);
            right.fieldNames().forEachRemaining(names::add);
            for (String name : names) diff(path + "/" + name, left.get(name), right.get(name), out);
        } else if (left != null && right != null && left.isArray() && right.isArray() && left.size() == right.size()) {
            for (int index = 0; index < left.size(); index++)
                diff(path + "/" + index, left.get(index), right.get(index), out);
        } else if (left == null || !left.equals(right)) out.add(path);
    }

    private static void rewrite(Path file, boolean counted) {
        Stage1Receipt receipt = Stage1Receipt.read(file);
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        for (Stage1Receipt.CaseRow row : receipt.cases())
            rows.add(!counted || !NOTE.equals(row.workflow()) ? strip(row)
                    : recount(row, BASELINE.equals(receipt.arm()) ? OTHER : ABSORBED));
        try {
            withRows(receipt, rows).write(file);
        } catch (java.io.IOException exception) {
            throw new AssertionError(exception);
        }
    }

    @Test void frbResultsAndReportAreUnchangedExceptTheEnumeratedReceiptDigests() throws Exception {
        Path base = Files.createTempDirectory(temp, "frb-");
        FrbPipelineTest pipeline = new FrbPipelineTest();
        pipeline.temp = base;
        FrbPipelineTest.Fixture fixture = pipeline.fixture(false, 0);
        Path mini = fixture.run().baselineMini().receipt();
        Path candidate = fixture.run().candidate().receipt();
        byte[] miniBytes = Files.readAllBytes(mini);
        byte[] candidateBytes = Files.readAllBytes(candidate);
        ResultsPipeline.Result first = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        byte[] firstReport = Files.readAllBytes(first.report());
        ResultsPipeline.Result again = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(Files.readAllBytes(again.report())).isEqualTo(firstReport);
        assertThat(again).isEqualTo(first);
        rewrite(mini, false);
        rewrite(candidate, false);
        assertThat(Files.readAllBytes(mini)).isEqualTo(miniBytes);
        assertThat(Files.readAllBytes(candidate)).isEqualTo(candidateBytes);
        rewrite(mini, true);
        rewrite(candidate, true);
        assertThat(Stage1Receipt.read(candidate).cases()).filteredOn(row -> NOTE.equals(row.workflow()))
                .hasSize(2).allSatisfy(row -> assertThat(row.eventCounts()).isEqualTo(ABSORBED));
        assertThat(Stage1Receipt.read(candidate).cases()).filteredOn(row -> TIP.equals(row.workflow()))
                .isNotEmpty().allSatisfy(row -> assertThat(row.eventCounts()).isNull());
        assertThat(Stage1Receipt.read(mini).cases()).allSatisfy(row -> assertThat(row.eventCounts()).isEqualTo(OTHER));
        ResultsPipeline.Result populated = ResultsPipeline.runFrb(fixture.run(), fixture.frb());
        assertThat(populated.routes()).isEqualTo(first.routes());
        assertThat(populated.triggers()).isEqualTo(first.triggers());
        assertThat(populated.caseRecords()).isEqualTo(first.caseRecords());
        assertThat(populated.triggerRecord()).isEqualTo(first.triggerRecord());
        Set<String> differing = new TreeSet<>();
        diff("", JSON.readTree(firstReport), JSON.readTree(populated.report().toFile()), differing);
        assertThat(differing).isEqualTo(RECEIPT_DIGEST_KEYS);
    }

    // ---- Reader guards ----

    private static Path directory() {
        return StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).resolve(SOURCE_DIRECTORY);
    }

    /** After AX-4b the persisted rows carry the type; every reader outside the three harness sites stays 0
     * (pinned by EventCountsTest.onlyTheStageRunnerReadsTheOutcomeCounts). The row accessor is also never
     * read through a CaseRow or Repeat variable in a non-test harness file. */
    @Test void theReceiptsCarryTheTypeAndNoHarnessFileReadsAPersistedCount() throws Exception {
        Map<String, Reader> allowed = Map.of(
                "StageRunner.java", new Reader(1, "In-memory carry"),
                "Stage1Receipt.java", new Reader(1, "fromRun persists the outcome counts"),
                "RecheckRunner.java", new Reader(1, "The Repeat construction persists the outcome counts"));
        Pattern token = Pattern.compile("\\bEventCounts\\b");
        int inspected = 0;
        try (var files = Files.list(directory())) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")
                    && !path.toString().endsWith("Test.java")).toList()) {
                inspected++;
                String name = file.getFileName().toString();
                String source = Files.readString(file);
                int count = source.split("\\.eventCounts\\(\\)", -1).length - 1;
                Reader reader = allowed.get(name);
                assertThat(count).as(name).isEqualTo(reader == null ? 0 : reader.count());
                assertThat(source).as(name).doesNotContain("::eventCounts").doesNotContain("eventCounts()::");
                if (Set.of("Stage1Receipt.java", "RecheckReceipt.java").contains(name))
                    assertThat(token.matcher(source).find()).as(name).isTrue();
            }
        }
        assertThat(inspected).isPositive();
        String fromRun = Files.readString(directory().resolve("Stage1Receipt.java"));
        assertThat(fromRun).contains("outcome.eventCounts()");
        assertThat(Files.readString(directory().resolve("RecheckRunner.java"))).contains("outcome.eventCounts()");
        for (Reader reader : allowed.values()) assertThat(reader.reason()).isNotBlank();
    }

    @Test void theNewComponentIsLastNullableAndBoxedOnBothRecords() {
        var row = Stage1Receipt.CaseRow.class.getRecordComponents();
        var repeat = RecheckReceipt.Repeat.class.getRecordComponents();
        assertThat(row).hasSize(15);
        assertThat(repeat).hasSize(10);
        assertThat(row[14].getName()).isEqualTo(EVENT_COUNTS);
        assertThat(repeat[9].getName()).isEqualTo(EVENT_COUNTS);
        assertThat(row[14].getType()).isEqualTo(EventCounts.class);
        assertThat(repeat[9].getType()).isEqualTo(EventCounts.class);
        for (var component : List.of(row[14], repeat[9]))
            assertThat(component.getAccessor().getAnnotation(com.fasterxml.jackson.annotation.JsonInclude.class).value())
                    .isEqualTo(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL);
        Iterator<String> names = List.of("validatorRejections", "providerRejections", "consistencyRetries",
                "wrapperRetries", "omissions", "shortDelivery", "deduplication", "unavailable").iterator();
        JSON.valueToTree(OMITTED).fieldNames().forEachRemaining(name -> assertThat(name).isEqualTo(names.next()));
        assertThat(names.hasNext()).isFalse();
    }
}
