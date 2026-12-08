package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ENG-25c-1a: a declared zero-pair class-A export reaches the FRB calculator as excluded, unresolved cases,
 * through ResultsPipeline.runFrb and DeadlineRule.classifyFrb. The sealed class-A workflow and class B in the
 * same run are unchanged. Assembly of the declaration from files is ENG-25c-1b and is not exercised here.
 */
class ZeroPairFrbPipelineTest {
    private static final String ROUTE = ZeroPairFixtures.ROUTE;
    private static final String WORKFLOW = ZeroPairFixtures.WORKFLOW;
    private static final String OWNER = "RETURN_TO_OWNER";
    private static final String MISSING = "MISSING";
    private static final String UNATTRIBUTED = "UNATTRIBUTED_INCONCLUSIVE";
    private static final String NOT_SUPPLIED = "EXPANSION_OUTCOME_NOT_SUPPLIED";
    private static final String SYSTEMATIC = "SYSTEMATIC_FAILURE_UNATTRIBUTED";
    private static final String SEALED_WORKFLOW = "NOTE_ADAPTIVE";
    @TempDir Path temp;

    private record Run(ZeroPairFixtures.Built built, ResultsPipeline.FrbInput frb, ResultsPipeline.Result result) {}

    private Run run(int cases, ZeroPairFixtures.Plan plan) throws Exception {
        var built = ZeroPairFixtures.build(temp, cases, 2, plan);
        var exported = built.export(built.root.resolve("out"));
        assertThat(exported.itemCount()).isZero();
        var frb = built.frb(built.bundle(built.missingReasons()), List.of(built.declare(exported)), null);
        return new Run(built, frb, ResultsPipeline.runFrb(built.run, frb));
    }

    private static FrbClassificationInput input(Set<String> established) {
        return new FrbClassificationInput(Set.of(), Set.of(), Set.of(), Set.of(), established, false, false,
                Set.of(), Map.of(SEALED_WORKFLOW, "NOT_TRIGGERED"), Map.of());
    }

    private static JsonNode report(Run run) throws Exception {
        return IntegritySupport.JSON.readTree(run.result().report().toFile());
    }

    private static JsonNode classification(Run run, Set<String> established) throws Exception {
        var classified = new ResultsPipeline.FrbInput(run.frb().bundle(), run.frb().reserveRecordFile(),
                run.frb().verification(), run.frb().provenance(), Map.of(ROUTE, input(established)));
        ResultsPipeline.runFrb(run.built().run, classified);
        return IntegritySupport.JSON.readTree(run.built().run.report().toFile()).path("classification").path(ROUTE);
    }

    @Test void everyScopeCaseIsUnresolvedMissingAndNoRoutePassesEvenWhenEveryConditionalIdIsEstablished()
            throws Exception {
        Run run = run(3, ZeroPairFixtures.FRESH_FAILS);
        var route = run.result().routes().get(ROUTE);
        assertThat(route.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(route.workflows().get(WORKFLOW).unresolvedCaseIdsByCause())
                .containsEntry(MISSING, new java.util.TreeSet<>(run.built().ids));
        assertThat(run.result().routes().values()).noneMatch(item ->
                item.verdict() == RouteVerdictCalculator.Verdict.PASS && item.workflows().containsKey(WORKFLOW));
        var records = run.result().caseRecords().get(ROUTE);
        assertThat(records).extracting(RouteVerdictCalculator.CaseRecord::id)
                .containsExactlyInAnyOrderElementsOf(run.built().ids);
        assertThat(records).allSatisfy(item -> {
            assertThat(item.baseline().unresolvedQuestions()).isEqualTo(2);
            assertThat(item.candidate().unresolvedQuestions()).isEqualTo(2);
        });
        JsonNode report = report(run);
        run.built().ids.forEach(id -> assertThat(report.path("excludedFixtureEvidence").path(id).asText())
                .isEqualTo(MISSING));

        FrbClassificationInput established = input(new java.util.TreeSet<>(run.built().ids));
        FrbClassification classified = DeadlineRule.classifyFrb(route, established);
        assertThat(classified.classification()).isEqualTo(DeadlineRule.Classification.RETURN_TO_OWNER);
        assertThat(classified.causes()).contains(MISSING, NOT_SUPPLIED).doesNotContain(UNATTRIBUTED);
        JsonNode viaReport = classification(run, new java.util.TreeSet<>(run.built().ids));
        assertThat(viaReport.path("classification").asText()).isEqualTo(OWNER);
        assertThat(viaReport.path("causes").toString()).contains(MISSING, NOT_SUPPLIED)
                .doesNotContain(UNATTRIBUTED);
    }

    @Test void theReportCarriesTheZeroPairExportAndTheWhollyExcludedWorkflow() throws Exception {
        Run run = run(2, ZeroPairFixtures.FRESH_FAILS);
        JsonNode report = report(run);
        assertThat(report.path("zeroPairExports")).hasSize(1);
        JsonNode entry = report.path("zeroPairExports").get(0);
        assertThat(entry.path("exportId").asText()).isEqualTo(run.built().exportId);
        assertThat(entry.path("frozenCaseIds")).extracting(JsonNode::asText)
                .containsExactlyElementsOf(run.built().ids);
        assertThat(entry.path("reasonsByCaseId").fieldNames()).toIterable().containsExactlyElementsOf(run.built().ids);
        assertThat(entry.path("reasonsByCaseId").path(run.built().ids.getFirst()).asText())
                .isEqualTo(PlacementSidecar.MISSING_ARM_OUTPUT);
        assertThat(entry.has("arms") || entry.has("armRole")).isFalse();
        JsonNode groups = report.path("whollyExcludedGroups");
        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).path("level").asText()).isEqualTo("WORKFLOW");
        assertThat(groups.get(0).path("workflow").asText()).isEqualTo(WORKFLOW);
        assertThat(groups.get(0).path("frozenCaseIds")).extracting(JsonNode::asText)
                .containsExactlyElementsOf(run.built().ids);
        assertThat(report.path("frb").path("provenanceSha256")
                .path("zeroPair[" + run.built().exportId + "].exclusions").asText())
                .isEqualTo(run.frb().provenance().zeroPairs().getFirst().expectedExclusionsSha256());
    }

    @Test void theSealedWorkflowAndClassBAreUnchangedByTheDeclaration() throws Exception {
        Run run = run(2, ZeroPairFixtures.FRESH_FAILS);
        var sealed = run.result().routes().get("INTERACTIVE_QUIZ");
        assertThat(sealed.workflows()).containsKeys(SEALED_WORKFLOW, "STUDY_TIP");
        var unresolved = sealed.workflows().get(SEALED_WORKFLOW).unresolvedCaseIdsByCause();
        assertThat(unresolved == null || !unresolved.containsKey(MISSING)).isTrue();
        assertThat(sealed.workflows().get("STUDY_TIP").verdict()).isNotEqualTo(RouteVerdictCalculator.Verdict.FAIL);
        assertThat(run.result().caseRecords().get("INTERACTIVE_QUIZ")).extracting(RouteVerdictCalculator.CaseRecord::id)
                .doesNotContainAnyElementsOf(run.built().ids);
    }

    @Test void aMalformedReferenceOutputOnTheUnpairedArmRunsThroughTheCalculator() throws Exception {
        Run run = run(2, (fresh, index) -> fresh ? ZeroPairFixtures.Kind.FAILED
                : index == 0 ? ZeroPairFixtures.Kind.MALFORMED : ZeroPairFixtures.Kind.GOOD);
        assertThat(Files.isRegularFile(run.result().report())).isTrue();
        assertThat(report(run).path("zeroPairExports").get(0).path("frozenCaseIds")).hasSize(2);
        assertThat(run.result().routes().get(ROUTE).workflows().get(WORKFLOW).unresolvedCaseIdsByCause())
                .containsKey(MISSING);
    }

    @Test void freshArmReceiptFailuresOnEveryCaseFailTheFirstTierAndReturnToOwner() throws Exception {
        Run run = run(10, ZeroPairFixtures.FRESH_FAILS);
        assertThat(run.result().routes().get(ROUTE).failedTiers()).contains(RouteVerdictCalculator.Tier.T1);
        assertThat(run.result().caseRecords().get(ROUTE)).filteredOn(item -> item.candidate().unusable()).hasSize(10);
        JsonNode classified = classification(run, Set.of());
        assertThat(classified.path("classification").asText()).isEqualTo(OWNER);
        assertThat(classified.path("causes").toString()).contains("T1");
    }

    @Test void unknownOrOperationalFailuresAreInconclusiveAndUnattributedNeverATierFailure() throws Exception {
        for (ZeroPairFixtures.Kind kind : List.of(ZeroPairFixtures.Kind.UNKNOWN_FAILED,
                ZeroPairFixtures.Kind.OPERATIONAL_FAILED)) {
            Run run = run(10, (fresh, index) -> fresh ? kind : ZeroPairFixtures.Kind.GOOD);
            var route = run.result().routes().get(ROUTE);
            assertThat(route.verdict()).as(kind.name()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
            assertThat(route.workflows().get(WORKFLOW).causes()).as(kind.name()).contains(SYSTEMATIC);
            assertThat(route.failedTiers()).as(kind.name()).doesNotContain(RouteVerdictCalculator.Tier.T1);
            assertThat(classification(run, Set.of()).path("classification").asText()).isEqualTo(OWNER);
        }
    }

    @Test void aFailureOnlyOnTheReferenceArmIsNotCounted() throws Exception {
        Run run = run(10, (fresh, index) -> fresh ? ZeroPairFixtures.Kind.GOOD : ZeroPairFixtures.Kind.FAILED);
        assertThat(run.result().routes().get(ROUTE).workflows().get(WORKFLOW).candidateOnlyT1()).isZero();
        assertThat(run.result().routes().get(ROUTE).failedTiers()).doesNotContain(RouteVerdictCalculator.Tier.T1);
    }

    @Test void aDeclarationWhoseDigestDiffersIsRefusedThroughTheProvenanceStep() throws Exception {
        var built = ZeroPairFixtures.build(temp, 2, 2, ZeroPairFixtures.FRESH_FAILS);
        var exported = built.export(built.root.resolve("out"));
        var wrong = new ZeroPairExports.Declaration(built.exportId, exported.exclusions(), "0".repeat(64));
        var frb = built.frb(built.bundle(built.missingReasons()), List.of(wrong), null);
        assertThatThrownBy(() -> ResultsPipeline.runFrb(built.run, frb))
                .isInstanceOf(ResultsPipeline.InvalidInput.class)
                .hasMessageContaining("FRB provenance refused").hasMessageContaining("hash differs");
        assertThat(Files.exists(built.run.report())).isFalse();
    }

    @Test void theProvenanceStepReturnsTheVerifiedDeclarationsAndTheirDigests() throws Exception {
        var built = ZeroPairFixtures.build(temp, 2, 2, ZeroPairFixtures.FRESH_FAILS);
        var exported = built.export(built.root.resolve("out"));
        var frb = built.frb(built.bundle(built.missingReasons()), List.of(built.declare(exported)), null);
        FrbProvenance.Verified verified = FrbProvenance.verify(built.run, frb);
        assertThat(verified.zeroPairs()).singleElement().satisfies(item -> {
            assertThat(item.exportId()).isEqualTo(built.exportId);
            assertThat(item.exclusionsSha256()).isEqualTo(exported.exclusionsSha256());
        });
        assertThat(verified.hashes()).containsEntry("zeroPair[" + built.exportId + "].exclusions",
                exported.exclusionsSha256());
    }
}
