package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ENG-25c-2b (B6): a WHOLE run, every export zero-pair (both class-A exports and the class-B primary), through
 * FrbOperator.run end to end. No seal, lock, key, access log, score file or ledger exists, so the operator is
 * given empty notes, empty ledgers and empty heads. A pipeline exception or any failed step fails each test.
 */
class WholeRunZeroPairOperatorTest {
    private static final String NOTE = WholeRunZeroPairFixtures.NOTE;
    private static final String TEACHER = WholeRunZeroPairFixtures.TEACHER;
    private static final String TIP = WholeRunZeroPairFixtures.TIP;
    private static final String ROUTE = WholeRunZeroPairFixtures.ROUTE;
    private static final String SECOND_ROUTE = WholeRunZeroPairFixtures.SECOND_ROUTE;
    private static final String OWNER_CLASSIFICATION = "RETURN_TO_OWNER";
    private static final String MISSING = "MISSING";
    private static final String FIRST_TIER = "T1";
    private static final String NOT_SUPPLIED = "EXPANSION_OUTCOME_NOT_SUPPLIED";
    private static final String LEDGER_INTEGRITY = "LEDGER_INTEGRITY_FAILURE";
    private static final String LEDGER_MISSING = "LEDGER_NOT_SUPPLIED";
    private static final String REVIEW_MISSING = "REVIEW_RECORD_MISSING";
    private static final String UNATTRIBUTED = "SYSTEMATIC_FAILURE_UNATTRIBUTED";
    private static final String EVALUATION_FAILED = "EVALUATION_FAILED";
    private static final String PER_LOCK = "per provenance lock required";
    private static final int FULL = 10;
    private static final List<FrbOperator.Step> ALL_STEPS = List.of(FrbOperator.Step.values());
    @TempDir Path temp;

    private record Whole(WholeRunZeroPairFixtures.Built built, WholeRunZeroPairFixtures.Exports exports,
            FrbOperator.Outcome outcome, ResultsPipeline.Result result) {
        JsonNode report() throws Exception { return IntegritySupport.JSON.readTree(built.run.report().toFile()); }
    }

    private Whole whole(WholeRunZeroPairFixtures.Sizes sizes, WholeRunZeroPairFixtures.Plan plan) throws Exception {
        var built = WholeRunZeroPairFixtures.build(temp, sizes, true, true, plan);
        var exports = built.export(Files.createDirectories(built.root.resolve("exports")));
        AtomicReference<ResultsPipeline.Result> captured = new AtomicReference<>();
        FrbOperator.FrbRunner runner = (runInput, frbInput) -> {
            ResultsPipeline.Result result = ResultsPipeline.runFrb(runInput, frbInput);
            captured.set(result);
            return result;
        };
        FrbOperator.Outcome outcome = FrbOperator.run(built.operatorSources(exports), runner,
                ProductionSwitchEligibility::checkWithOptions);
        return new Whole(built, exports, outcome, captured.get());
    }

    private static void assertCompleted(FrbOperator.Outcome outcome) {
        assertThat(outcome.failure()).as("failure").isNull();
        assertThat(outcome.failedStep()).as("failed step").isNull();
        assertThat(outcome.completedSteps()).containsExactlyElementsOf(ALL_STEPS);
        assertThat(outcome.report()).isNotNull();
    }

    private static Set<String> causes(FrbOperator.Outcome outcome, String route) {
        return new TreeSet<>(outcome.classifications().get(route).causes());
    }

    // ---- B6 (a): the new arm fails every case ----

    @Test void aWholeRunWhereTheNewArmFailsEverythingCompletesEveryStepAndFailsTheFirstTier() throws Exception {
        Whole run = whole(new WholeRunZeroPairFixtures.Sizes(FULL, FULL, FULL), WholeRunZeroPairFixtures.FRESH_FAILS);
        FrbOperator.Outcome outcome = run.outcome();
        assertCompleted(outcome);
        assertThat(outcome.assembled().classAAssemblies()).isEmpty();
        assertThat(outcome.assembled().zeroPairs()).hasSize(2);
        assertThat(outcome.report()).isEqualTo(run.built().run.report());
        assertThat(Files.exists(run.built().run.report())).isTrue();
        JsonNode report = run.report();
        assertThat(report.path("zeroPairExports")).extracting(node -> node.path("exportId").asText())
                .containsExactlyInAnyOrder(run.exports().all().stream()
                        .map(item -> item.exportId()).toArray(String[]::new));
        assertThat(report.path("frb").path("minimumPrimaryOpenedAtUtc").isNull()).isTrue();
        assertThat(report.path("frb").path("reserveRecordCreatedAtUtc").isNull()).isTrue();
        assertThat(report.path("frb").path("reserveRecordSha256").isNull()).isTrue();
        assertThat(report.path("ledgerHeadHashes").isNull()).isTrue();
        JsonNode decisions = report.path("reserveDecisions");
        assertThat(decisions.path(TIP).path("primaryPairs").asInt()).isZero();
        assertThat(decisions.path(TIP).path("reserveDrawn").asBoolean(true)).isFalse();
        assertThat(decisions.path(TIP).path("primaryUnresolved").asBoolean(false)).isTrue();
        assertThat(outcome.built().reports()).containsOnlyKeys(ROUTE, SECOND_ROUTE);
        for (String route : List.of(ROUTE, SECOND_ROUTE)) {
            var routeReport = outcome.built().reports().get(route);
            assertThat(routeReport.failedTiers()).as(route).contains(RouteVerdictCalculator.Tier.T1);
            routeReport.workflows().values().forEach(row -> assertThat(row.unresolvedCaseIdsByCause()).isNotNull());
            var classified = outcome.classifications().get(route);
            assertThat(classified.classification().name()).as(route).isEqualTo(OWNER_CLASSIFICATION);
            assertThat(causes(outcome, route)).as(route).contains(FIRST_TIER, MISSING, REVIEW_MISSING,
                    LEDGER_INTEGRITY, LEDGER_MISSING);
            assertThat(classified.blocksProductionSwitch()).as(route).isTrue();
            var notes = outcome.built().notes().get(route);
            assertThat(notes.composed()).as(route).isFalse();
            assertThat(notes.compositionFailure()).as(route).contains(PER_LOCK);
            assertThat(notes.operationalCauseFailure()).as(route).isNotNull();
            var decision = outcome.decisions().get(route);
            assertThat(decision.eligible()).as(route).isFalse();
            assertThat(decision.reasons()).as(route).anyMatch(reason -> reason.contains(EVALUATION_FAILED));
        }
        for (String workflow : List.of(NOTE, TEACHER, TIP))
            assertThat(run.result().caseRecords().values().stream().flatMap(List::stream)
                    .filter(record -> record.workflow().equals(workflow) && record.candidate().unusable()).count())
                    .as(workflow).isEqualTo(FULL);
        assertThat(causes(outcome, SECOND_ROUTE)).contains(NOT_SUPPLIED);
        assertThat(causes(outcome, ROUTE)).contains(NOT_SUPPLIED);
        assertThat(outcome.built().reports().get(ROUTE).workflows()).containsOnlyKeys(NOTE, TIP);
        assertThat(outcome.built().reports().get(SECOND_ROUTE).workflows()).containsOnlyKeys(TEACHER);
        for (var route : outcome.built().reports().values())
            route.workflows().forEach((workflow, row) -> assertThat(row.unresolvedCaseIdsByCause().get(MISSING))
                    .as(workflow).hasSize(FULL));
    }

    // ---- B6 (b), (c): no new-arm failure ----

    @Test void aWholeRunWhereOnlyTheReferenceArmFailsIsInconclusiveWithoutATierFailure() throws Exception {
        Whole run = whole(new WholeRunZeroPairFixtures.Sizes(FULL, FULL, FULL),
                WholeRunZeroPairFixtures.REFERENCE_FAILS);
        FrbOperator.Outcome outcome = run.outcome();
        assertCompleted(outcome);
        for (String route : List.of(ROUTE, SECOND_ROUTE)) {
            var routeReport = outcome.built().reports().get(route);
            assertThat(routeReport.verdict()).as(route).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
            assertThat(routeReport.failedTiers()).as(route).doesNotContain(RouteVerdictCalculator.Tier.T1);
            routeReport.workflows().forEach((workflow, row) -> assertThat(row.unresolvedCaseIdsByCause())
                    .as(workflow).containsKey(MISSING));
            assertThat(outcome.classifications().get(route).classification().name()).as(route)
                    .isEqualTo(OWNER_CLASSIFICATION);
            assertThat(outcome.classifications().get(route).blocksProductionSwitch()).as(route).isTrue();
            assertThat(causes(outcome, route)).as(route).contains(MISSING).doesNotContain(FIRST_TIER);
            assertThat(outcome.decisions().get(route).eligible()).as(route).isFalse();
            assertThat(outcome.decisions().get(route).reasons()).as(route)
                    .anyMatch(reason -> reason.contains(EVALUATION_FAILED));
        }
        assertThat(outcome.built().reports().values()).noneMatch(item ->
                item.verdict() == RouteVerdictCalculator.Verdict.PASS);
        assertThat(outcome.classifications().values()).noneMatch(item ->
                item.classification().name().equals("BENCHMARK_PASS"));
    }

    @Test void aWholeRunWhereTheNewArmFailsByAnUnknownClassIsUnattributedNeverATierFailure() throws Exception {
        Whole run = whole(new WholeRunZeroPairFixtures.Sizes(FULL, FULL, FULL),
                WholeRunZeroPairFixtures.FRESH_UNKNOWN);
        FrbOperator.Outcome outcome = run.outcome();
        assertCompleted(outcome);
        for (String route : List.of(ROUTE, SECOND_ROUTE)) {
            var routeReport = outcome.built().reports().get(route);
            assertThat(routeReport.failedTiers()).as(route).doesNotContain(RouteVerdictCalculator.Tier.T1);
            assertThat(routeReport.workflows().values()).as(route)
                    .allSatisfy(row -> assertThat(row.causes()).contains(UNATTRIBUTED));
            assertThat(outcome.classifications().get(route).classification().name()).as(route)
                    .isEqualTo(OWNER_CLASSIFICATION);
            assertThat(causes(outcome, route)).as(route).doesNotContain(FIRST_TIER);
        }
    }

    // ---- B6 (d): U5 is per workflow ----

    @Test void aSmallWorkflowIsInconclusiveWhileALargeOneFailsTheFirstTier() throws Exception {
        Whole run = whole(new WholeRunZeroPairFixtures.Sizes(FULL, 3, FULL), WholeRunZeroPairFixtures.FRESH_FAILS);
        FrbOperator.Outcome outcome = run.outcome();
        assertCompleted(outcome);
        var interactive = outcome.built().reports().get(ROUTE);
        assertThat(interactive.failedTiers()).contains(RouteVerdictCalculator.Tier.T1);
        var small = outcome.built().reports().get(SECOND_ROUTE);
        assertThat(small.failedTiers()).doesNotContain(RouteVerdictCalculator.Tier.T1);
        assertThat(small.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(small.workflows().get(TEACHER).unresolvedCaseIdsByCause().get(MISSING)).hasSize(3);
        assertThat(causes(outcome, SECOND_ROUTE)).contains(MISSING).doesNotContain(FIRST_TIER);
        assertThat(causes(outcome, ROUTE)).contains(FIRST_TIER);
        assertThat(outcome.classifications().get(SECOND_ROUTE).classification().name())
                .isEqualTo(OWNER_CLASSIFICATION);
    }
}
