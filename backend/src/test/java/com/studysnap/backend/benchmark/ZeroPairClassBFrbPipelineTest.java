package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/** ENG-25c-2a B2, B4, B5: a declared zero-pair class-B primary reaches the FRB calculator with class A sealed. */
class ZeroPairClassBFrbPipelineTest {
    private static final String ROUTE = ZeroPairClassBFixtures.ROUTE;
    private static final String WORKFLOW = ZeroPairClassBFixtures.WORKFLOW;
    private static final String MISSING = "MISSING";
    private static final String OWNER = "RETURN_TO_OWNER";
    private static final String SEALED_WORKFLOW = "NOTE_ADAPTIVE";
    private static final String UNATTRIBUTED = "UNATTRIBUTED_INCONCLUSIVE";
    private static final String SYSTEMATIC = "SYSTEMATIC_FAILURE_UNATTRIBUTED";
    private static final String GENESIS = "2026-11-16T00:05:00Z";
    private static final String REVIEWED = "2026-11-16T00:07:00Z";
    @TempDir Path temp;

    private record Run(ZeroPairClassBFixtures.Built built, ResultsPipeline.FrbInput frb, ResultsPipeline.Result result) {}

    private Run run(int cases, ZeroPairClassBFixtures.Plan plan) throws Exception {
        var built = ZeroPairClassBFixtures.build(temp, cases, plan);
        var exported = built.export(built.root.resolve("out"));
        var frb = built.frb(built.bundle(), List.of(built.declare(exported)), Map.of());
        return new Run(built, frb, ResultsPipeline.runFrb(built.run, frb));
    }

    private static JsonNode report(Run run) throws Exception {
        return IntegritySupport.JSON.readTree(run.result().report().toFile());
    }

    @Test void theRunReachesTheCalculatorWithEveryClassBCaseExcludedAndMissing() throws Exception {
        Run run = run(3, ZeroPairClassBFixtures.FRESH_FAILS);
        var route = run.result().routes().get(ROUTE);
        assertThat(route.verdict()).isNotEqualTo(RouteVerdictCalculator.Verdict.PASS);
        assertThat(report(run).path("zeroPairExports")).hasSize(1);
        assertThat(report(run).path("zeroPairExports").get(0).path("exportId").asText())
                .isEqualTo(ZeroPairClassBFixtures.EXPORT_ID);
        JsonNode frb = report(run).path("frb");
        assertThat(frb.path("reserveRecordCreatedAtUtc").isNull()).isTrue();
        JsonNode decision = report(run).path("reserveDecisions").path(WORKFLOW);
        assertThat(decision.path("primaryPairs").asInt()).isZero();
        assertThat(decision.path("reserveDrawn").asBoolean()).isFalse();
        assertThat(decision.path("primaryUnresolved").asBoolean()).isTrue();
        assertThat(decision.path("excludedPrimaryCount").asInt()).isEqualTo(3);
        assertThat(route.workflows()).containsKey(WORKFLOW);
    }

    private static FrbClassificationInput input(Set<String> established) {
        return new FrbClassificationInput(Set.of(), Set.of(), Set.of(), Set.of(), established, false, false,
                Set.of(), Map.of(SEALED_WORKFLOW, "NOT_TRIGGERED"), Map.of());
    }

    private static JsonNode classification(Run run, Set<String> established) throws Exception {
        var classified = new ResultsPipeline.FrbInput(run.frb().bundle(), run.frb().reserveRecordFile(),
                run.frb().verification(), run.frb().provenance(), Map.of(ROUTE, input(established)));
        ResultsPipeline.runFrb(run.built().run, classified);
        return IntegritySupport.JSON.readTree(run.built().run.report().toFile()).path("classification").path(ROUTE);
    }

    @Test void everyClassBWorkflowIsMissingWithTheFixedDecisionsAndNoReserve() throws Exception {
        Run run = run(3, ZeroPairClassBFixtures.FRESH_FAILS);
        var route = run.result().routes().get(ROUTE);
        assertThat(route.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(route.workflows().get(WORKFLOW).unresolvedCaseIdsByCause())
                .containsEntry(MISSING, new TreeSet<>(run.built().ids));
        JsonNode report = report(run);
        JsonNode decision = report.path("reserveDecisions").path(WORKFLOW);
        assertThat(decision.path("primaryPairs").asInt()).isZero();
        assertThat(decision.path("reserveDrawn").asBoolean()).isFalse();
        assertThat(decision.path("primaryUnresolved").asBoolean()).isTrue();
        assertThat(decision.path("excludedPrimaryCount").asInt()).isEqualTo(run.built().ids.size());
        JsonNode flags = report.path("frb").path("reserveDrawnByWorkflow");
        assertThat(flags.has(WORKFLOW)).isTrue();
        assertThat(flags.path(WORKFLOW).isBoolean()).isTrue();
        assertThat(flags.path(WORKFLOW).asBoolean()).isFalse();
        assertThat(report.path("frb").path("reserveRecordSha256").isNull()).isTrue();
        assertThat(report.path("frb").path("reserveRecordCreatedAtUtc").isNull()).isTrue();
        assertThat(report.path("frb").has("minimumPrimaryOpenedAtUtc")).isTrue();
        assertThat(route.workflows().get(WORKFLOW).frb()).isNotNull();
        assertThat(route.workflows().get(WORKFLOW).frb().reserveGate()).isNull();
        assertThat(route.workflows().get(WORKFLOW).frb().reserveCause()).isNull();
        run.built().ids.forEach(id -> assertThat(report.path("excludedFixtureEvidence").path(id).asText())
                .isEqualTo(MISSING));
    }

    @Test void returnToOwnerEvenWhenEstablishedIdsCoverEveryConditionalIdAndNeverPass() throws Exception {
        Run run = run(3, ZeroPairClassBFixtures.FRESH_FAILS);
        FrbClassification classified = DeadlineRule.classifyFrb(run.result().routes().get(ROUTE),
                input(new TreeSet<>(run.built().ids)));
        assertThat(classified.classification()).isEqualTo(DeadlineRule.Classification.RETURN_TO_OWNER);
        assertThat(classified.causes()).contains(MISSING).doesNotContain(UNATTRIBUTED);
        JsonNode viaReport = classification(run, new TreeSet<>(run.built().ids));
        assertThat(viaReport.path("classification").asText()).isEqualTo(OWNER);
        assertThat(viaReport.path("causes").toString()).contains(MISSING).doesNotContain(UNATTRIBUTED);
        assertThat(run.result().routes().values()).noneMatch(item ->
                item.verdict() == RouteVerdictCalculator.Verdict.PASS && item.workflows().containsKey(WORKFLOW));
    }

    @Test void receiptFailuresOnEveryFixtureFailTheFirstTierAndReturnToOwner() throws Exception {
        Run run = run(10, ZeroPairClassBFixtures.FRESH_FAILS);
        assertThat(run.result().routes().get(ROUTE).failedTiers()).contains(RouteVerdictCalculator.Tier.T1);
        assertThat(run.result().caseRecords().get(ROUTE).stream()
                .filter(item -> WORKFLOW.equals(item.workflow()))
                .filter(item -> item.candidate().unusable())).hasSize(10);
        JsonNode classified = classification(run, Set.of());
        assertThat(classified.path("classification").asText()).isEqualTo(OWNER);
        assertThat(classified.path("causes").toString()).contains("T1");
    }

    @Test void unknownOrOperationalFailuresAreInconclusiveAndNeverATierFailure() throws Exception {
        for (ZeroPairClassBFixtures.Kind kind : List.of(ZeroPairClassBFixtures.Kind.UNKNOWN_FAILED,
                ZeroPairClassBFixtures.Kind.OPERATIONAL_FAILED)) {
            Run run = run(10, (fresh, index) -> fresh ? kind : ZeroPairClassBFixtures.Kind.GOOD);
            var route = run.result().routes().get(ROUTE);
            assertThat(route.verdict()).as(kind.name()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
            assertThat(route.workflows().get(WORKFLOW).causes()).as(kind.name()).contains(SYSTEMATIC);
            assertThat(route.failedTiers()).as(kind.name()).doesNotContain(RouteVerdictCalculator.Tier.T1);
            assertThat(classification(run, Set.of()).path("classification").asText()).isEqualTo(OWNER);
        }
    }

    @Test void aFailureOnlyOnTheReferenceArmIsNotCounted() throws Exception {
        Run run = run(10, ZeroPairClassBFixtures.REFERENCE_FAILS);
        assertThat(run.result().routes().get(ROUTE).workflows().get(WORKFLOW).candidateOnlyT1()).isZero();
        assertThat(run.result().routes().get(ROUTE).failedTiers()).doesNotContain(RouteVerdictCalculator.Tier.T1);
    }

    @Test void aMixedRouteWhoseClassBWorkflowIsZeroPairComposesFromTheClassALocksAlone() throws Exception {
        Run run = run(1, ZeroPairClassBFixtures.FRESH_FAILS);
        Map<String, FindingsLedger> ledgers = new HashMap<>();
        Map<String, FindingsLedger.ExternalHeads> heads = new HashMap<>();
        int index = 0;
        for (ResultsPipeline.PrimaryExport export : run.frb().provenance().primaries()) {
            PostLockContext context = new PostLockContext(export.lockFile(), export.findingsDirectory(),
                    export.sealFile().getParent().resolve("packets"), export.sealFile(),
                    run.built().run.parameters());
            String hash = context.verify().lockSha256();
            Path root = Files.createDirectories(temp.resolve("ledger-" + index++));
            SafetyFindingStore safety = SafetyFindingStore.init(root.resolve("safety"), context, GENESIS);
            EvidenceDisputeStore disputes = EvidenceDisputeStore.init(root.resolve("disputes"), context, GENESIS);
            ReviewRecordStore reviews = ReviewRecordStore.init(root.resolve("reviews"), context, GENESIS);
            if (LockRecord.load(export.lockFile()).workflows().contains(SEALED_WORKFLOW)) {
                reviews.create(new ReviewRecord("no_veto_note", REVIEWED, hash, ReviewRecord.Kind.NO_VETO,
                        SEALED_WORKFLOW, ROUTE, ReviewRecord.Outcome.COMPLETE, "owner",
                        ReviewRecord.SignerRole.OWNER, "a".repeat(64)));
                // The owner's attestation for the wholly excluded class-B workflow is credited to a class-A lock:
                // no lock carries a class-B workflow in this run.
                reviews.create(new ReviewRecord("no_veto_tip", REVIEWED, hash, ReviewRecord.Kind.NO_VETO,
                        WORKFLOW, ROUTE, ReviewRecord.Outcome.COMPLETE, "owner",
                        ReviewRecord.SignerRole.OWNER, "a".repeat(64)));
            }
            ledgers.put(hash, new FindingsLedger(root.resolve("safety"), root.resolve("disputes"),
                    root.resolve("reviews"), context));
            heads.put(hash, new FindingsLedger.ExternalHeads(
                    new FindingsLedger.ExternalHead(safety.headSha256().seq(), safety.headSha256().sha256()),
                    new FindingsLedger.ExternalHead(disputes.headSha256().seq(), disputes.headSha256().sha256()),
                    new FindingsLedger.ExternalHead(reviews.headSha256().seq(), reviews.headSha256().sha256())));
        }
        String nextArm = Stage1Receipt.read(run.built().run.candidate().receipt()).arm();
        String freeArm = Stage1Receipt.read(run.built().run.baselineMini().receipt()).arm();
        String paidArm = Stage1Receipt.read(run.built().run.baseline41().receipt()).arm();
        RouteClassificationInputs.OwnerFacts owner = new RouteClassificationInputs.OwnerFacts(
                new KeyDefectWorkload.Parameters(BigDecimal.valueOf(30), BigDecimal.ONE,
                        BigDecimal.TEN, BigDecimal.valueOf(4)), Set.of(nextArm), Set.of(freeArm, paidArm), false);
        RouteClassificationInputs.RouteInput routed = RouteClassificationInputs.routeInput(ROUTE,
                run.result().routes().get(ROUTE), run.built().run, run.frb(),
                new RouteClassificationInputs.RouteLedgers(ledgers, heads), owner,
                Map.of(), new RouteClassificationInputs.CostFacts(Set.of(), null));
        assertThat(routed.notes().compositionFailure()).isNull();
        assertThat(routed.notes().composed()).isTrue();
        RouteClassificationInputs.Built built = new RouteClassificationInputs.Built(
                Map.of(ROUTE, run.result().routes().get(ROUTE)), Map.of(ROUTE, routed.input()),
                Set.of(), Map.of(), Map.of(ROUTE, routed.notes()));
        FrbClassification classified = RouteClassificationInputs.classify(built).get(ROUTE);
        assertThat(classified.classification()).isEqualTo(DeadlineRule.Classification.RETURN_TO_OWNER);
        assertThat(classified.causes()).contains(MISSING).doesNotContain(UNATTRIBUTED);
    }
}
