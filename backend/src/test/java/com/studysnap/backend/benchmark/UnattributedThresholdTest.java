package com.studysnap.backend.benchmark;

import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Calculator-only U5-b boundaries; flags are synthetic because U5-c has not wired a producer. */
class UnattributedThresholdTest {
    private static final String INTERACTIVE = "INTERACTIVE_QUIZ";
    private static final String CRITIQUE = "CRITIQUE";
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String ASK = "ASK_COMPANION";
    private static final String LONG = "LONG_EXAM";
    private static final String PARSE = "PARSE";
    private static final String ID_SEPARATOR = "-";
    private static final String ABSENT_NOTE_ID = NOTE + "-26";
    private static final String CAUSE = "SYSTEMATIC_FAILURE_UNATTRIBUTED";
    private static final String SUBGROUP_SHORTFALL = "SUBGROUP_SHORTFALL";
    private static final String MISSING = "MISSING";
    private static final String MISSING_RUN_DATA = "MISSING_RUN_DATA";
    private static final RouteVerdictCalculator.Tier T1 = RouteVerdictCalculator.Tier.T1;
    private static final RouteVerdictCalculator.Tier T3 = RouteVerdictCalculator.Tier.T3;
    @TempDir Path temp;

    private FrozenGateParameters loadCopy(Path source) throws Exception {
        Path target = temp.resolve("gates.json");
        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        Files.copy(source.resolveSibling(source.getFileName() + ".sha256"),
                target.resolveSibling(target.getFileName() + ".sha256"),
                StandardCopyOption.REPLACE_EXISTING);
        return FrozenGateParameters.load(target);
    }

    private FrozenGateParameters frb() throws Exception {
        return loadCopy(Path.of("src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json"));
    }

    private static RouteVerdictCalculator.ArmResult arm(boolean model, boolean unattributed,
            RouteVerdictCalculator.Evidence evidence) {
        return new RouteVerdictCalculator.ArmResult(evidence, Set.of(), false, null,
                List.of(), false, model, 0, 0, null, false, unattributed);
    }

    private static RouteVerdictCalculator.ArmResult clean() {
        return arm(false, false, RouteVerdictCalculator.Evidence.SCORED);
    }

    private static RouteVerdictCalculator.ArmResult model() {
        return arm(true, false, RouteVerdictCalculator.Evidence.SCORED);
    }

    private static RouteVerdictCalculator.ArmResult unknown() {
        return arm(false, true, RouteVerdictCalculator.Evidence.SCORED);
    }

    private static RouteVerdictCalculator.ArmResult operational() {
        return arm(false, true, RouteVerdictCalculator.Evidence.UNMETERED);
    }

    private static RouteVerdictCalculator.ArmResult recoveredRejection(boolean flagged) {
        var success = new RouteVerdictCalculator.Recheck(RouteVerdictCalculator.Evidence.SCORED,
                Set.of(), false, null);
        return new RouteVerdictCalculator.ArmResult(RouteVerdictCalculator.Evidence.SCORED,
                Set.of(), false, PARSE, List.of(success, success), true, false,
                0, 0, null, false, flagged);
    }

    private static Map<String, Set<String>> frozen(FrozenGateParameters p, String route) {
        Map<String, Set<String>> result = new LinkedHashMap<>();
        for (String workflow : p.routes.get(route).workflows()) {
            Set<String> ids = new LinkedHashSet<>();
            for (int i = 0; i < p.workflows.get(workflow).primarySize(); i++)
                ids.add(workflow + ID_SEPARATOR + i);
            result.put(workflow, ids);
        }
        return result;
    }

    private static List<RouteVerdictCalculator.CaseRecord> cases(FrozenGateParameters p, String route) {
        List<RouteVerdictCalculator.CaseRecord> result = new ArrayList<>();
        for (String workflow : p.routes.get(route).workflows()) {
            List<String> groups = new ArrayList<>();
            p.workflows.get(workflow).subgroups().forEach((name, size) -> {
                for (int i = 0; i < size; i++) groups.add(name);
            });
            int width = p.frbClassBWorkflows.contains(workflow) ? 1 : 4;
            for (int i = 0; i < p.workflows.get(workflow).primarySize(); i++) {
                String id = workflow + ID_SEPARATOR + i;
                result.add(new RouteVerdictCalculator.CaseRecord(id, workflow, route,
                        groups.isEmpty() ? null : groups.get(i), id, id, clean(), clean(), width));
            }
        }
        return result;
    }

    private static void set(List<RouteVerdictCalculator.CaseRecord> rows, String workflow, int ordinal,
            RouteVerdictCalculator.ArmResult baseline, RouteVerdictCalculator.ArmResult candidate) {
        String id = workflow + ID_SEPARATOR + ordinal;
        int at = -1;
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).id().equals(id)) at = i;
        if (at < 0) throw new RouteVerdictCalculator.InvalidCaseSet("Missing test case: " + id);
        var old = rows.get(at);
        rows.set(at, new RouteVerdictCalculator.CaseRecord(id, workflow, old.route(), old.subgroup(),
                old.baselineCaseId(), old.candidateCaseId(), baseline, candidate, old.requestedQuestions()));
    }

    private static RouteVerdictCalculator.RouteReport run(FrozenGateParameters p, String route,
            List<RouteVerdictCalculator.CaseRecord> rows) {
        Map<String, Boolean> suites = new HashMap<>();
        Map<String, Boolean> decisions = new HashMap<>();
        Map<String, Integer> widths = new HashMap<>();
        for (String workflow : p.routes.get(route).workflows()) {
            suites.put(workflow, true);
            if (p.frbClassBWorkflows.contains(workflow)) decisions.put(workflow, false);
            int width = p.frbClassBWorkflows.contains(workflow) ? 1 : 4;
            for (String id : frozen(p, route).get(workflow)) widths.put(id, width);
        }
        return RouteVerdictCalculator.calculate(p, route, frozen(p, route), rows,
                Map.of(), suites, List.of(), decisions, widths);
    }

    private static RouteVerdictCalculator.WorkflowReport workflow(
            RouteVerdictCalculator.RouteReport report, String name) {
        return report.workflows().get(name);
    }

    private static FrbClassificationInput input(FrozenGateParameters p, String route,
            Set<String> attested) {
        Map<String, String> expansion = new HashMap<>();
        for (String name : p.routes.get(route).workflows()) expansion.put(name, "NOT_TRIGGERED");
        return new FrbClassificationInput(Set.of(), Set.of(), Set.of(), Set.of(), attested,
                false, false, Set.of(), expansion, Map.of("safety", "0:head"));
    }

    /** 9/10 and 27/30 model-attributed candidates remain FAIL {T1}. */
    @Test void modelThresholdStillFailsAtBothSizes() throws Exception {
        var p = frb();
        var small = cases(p, CRITIQUE);
        small.removeIf(row -> row.workflow().equals(ASK) && Integer.parseInt(
                row.id().substring(row.id().lastIndexOf('-') + 1)) >= 10);
        for (int i = 0; i < 9; i++) set(small, ASK, i, clean(), model());
        assertThat(workflow(run(p, CRITIQUE, small), ASK).failedTiers()).isEqualTo(Set.of(T1));
        var large = cases(p, INTERACTIVE);
        for (int i = 0; i < 27; i++) set(large, NOTE, i, clean(), model());
        assertThat(workflow(run(p, INTERACTIVE, large), NOTE).failedTiers()).isEqualTo(Set.of(T1));
        set(large, NOTE, 27, clean(), unknown());
        var modelAlreadyReached = workflow(run(p, INTERACTIVE, large), NOTE);
        assertThat(modelAlreadyReached.failedTiers()).contains(T1);
        assertThat(modelAlreadyReached.causes()).isNull();
    }

    /** 26 model plus one unknown or operational signal out of 30 is INCONCLUSIVE with an owner cause. */
    @Test void mixedAttributionReachesBoundaryEvenWhenCandidateArmIsIncomplete() throws Exception {
        var p = frb();
        for (var signal : List.of(unknown(), operational())) {
            var rows = cases(p, INTERACTIVE);
            for (int i = 0; i < 26; i++) set(rows, NOTE, i, clean(), model());
            set(rows, NOTE, 26, clean(), signal);
            var report = run(p, INTERACTIVE, rows);
            var note = workflow(report, NOTE);
            assertThat(note.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
            assertThat(note.inconclusiveTiers()).contains(T1);
            assertThat(note.failedTiers()).doesNotContain(T1);
            assertThat(note.causes()).contains(CAUSE);
            assertThat(DeadlineRule.classifyFrb(report, input(p, INTERACTIVE, Set.of()))
                    .classification()).isEqualTo(DeadlineRule.Classification.RETURN_TO_OWNER);
        }
    }

    /** 25 model plus one unknown is below 0.9; no new cause or verdict change. */
    @Test void belowThresholdStaysPass() throws Exception {
        var p = frb();
        var rows = cases(p, INTERACTIVE);
        for (int i = 0; i < 25; i++) set(rows, NOTE, i, clean(), model());
        set(rows, NOTE, 25, clean(), unknown());
        var note = workflow(run(p, INTERACTIVE, rows), NOTE);
        assertThat(note.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.PASS);
        assertThat(note.causes()).isNull();
    }

    /** At the minimum n=10, 8 model plus one unknown reaches exactly 9/10 using present records. */
    @Test void minimumAndPresentDenominatorBoundary() throws Exception {
        var p = frb();
        var rows = cases(p, CRITIQUE);
        rows.removeIf(row -> row.workflow().equals(ASK) && Integer.parseInt(
                row.id().substring(row.id().lastIndexOf('-') + 1)) >= 10);
        for (int i = 0; i < 8; i++) set(rows, ASK, i, clean(), model());
        set(rows, ASK, 8, clean(), unknown());
        var ask = workflow(run(p, CRITIQUE, rows), ASK);
        assertThat(ask.paired()).isEqualTo(10);
        assertThat(ask.causes()).contains(CAUSE);
        assertThat(ask.inconclusiveTiers()).contains(T1);
    }

    /** An attested LONG_EXAM subgroup shortfall plus 26 model and one unknown returns to owner. */
    @Test void ownerCauseOverridesAttestedConditionalFallback() throws Exception {
        var p = frb();
        var rows = cases(p, INTERACTIVE);
        for (int i = 0; i < 26; i++) set(rows, LONG, i, clean(), model());
        set(rows, LONG, 26, operational(), unknown());
        var report = run(p, INTERACTIVE, rows);
        var longRow = workflow(report, LONG);
        assertThat(longRow.causes()).contains(CAUSE);
        assertThat(longRow.unresolvedCaseIdsByCause()).containsKey(SUBGROUP_SHORTFALL);
        var attested = longRow.unresolvedCaseIdsByCause().get(SUBGROUP_SHORTFALL);
        var classification = DeadlineRule.classifyFrb(report, input(p, INTERACTIVE, attested));
        assertThat(classification.causes()).contains(CAUSE, SUBGROUP_SHORTFALL);
        assertThat(classification.classification()).isEqualTo(DeadlineRule.Classification.RETURN_TO_OWNER);
    }

    /** 27 recovered rejections have complete arms and T3 alone; the flag forces INCONCLUSIVE and owner review. */
    @Test void recoveredRejectionsCannotOpenT3Fallback() throws Exception {
        var p = frb();
        var rows = cases(p, INTERACTIVE);
        for (int i = 0; i < 27; i++) set(rows, NOTE, i, clean(), recoveredRejection(false));
        var withoutFlag = run(p, INTERACTIVE, rows);
        assertThat(withoutFlag.failedTiers()).contains(T3);
        assertThat(DeadlineRule.classifyFrb(withoutFlag, input(p, INTERACTIVE, Set.of()))
                .classification()).isEqualTo(DeadlineRule.Classification.LUNA_FALLBACK_ELIGIBLE);
        for (int i = 0; i < 27; i++) set(rows, NOTE, i, clean(), recoveredRejection(true));
        var flagged = run(p, INTERACTIVE, rows);
        assertThat(flagged.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.FAIL);
        assertThat(workflow(flagged, NOTE).verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(workflow(flagged, NOTE).inconclusiveTiers()).contains(T1);
        assertThat(workflow(flagged, NOTE).causes()).contains(CAUSE);
        assertThat(DeadlineRule.classifyFrb(flagged, input(p, INTERACTIVE, Set.of()))
                .classification()).isEqualTo(DeadlineRule.Classification.RETURN_TO_OWNER);
    }

    /** Baseline flags, absent candidate rows, and fewer than ten present rows add no unattributed cause. */
    @Test void onlyPresentCandidateFlagsCountAndMinimumApplies() throws Exception {
        var p = frb();
        var rows = cases(p, INTERACTIVE);
        for (int i = 0; i < 27; i++) set(rows, NOTE, i, unknown(), clean());
        assertThat(workflow(run(p, INTERACTIVE, rows), NOTE).causes()).isNull();
        rows = cases(p, INTERACTIVE);
        for (int i = 0; i < 26; i++) set(rows, NOTE, i, clean(), model());
        set(rows, NOTE, 26, clean(), arm(false, false, RouteVerdictCalculator.Evidence.MISSING));
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).id().equals(ABSENT_NOTE_ID)) {
            var old = rows.get(i);
            rows.set(i, new RouteVerdictCalculator.CaseRecord(old.id(), old.workflow(), old.route(),
                    old.subgroup(), old.baselineCaseId(), null, old.baseline(), old.candidate(),
                    old.requestedQuestions()));
        }
        assertThat(workflow(run(p, INTERACTIVE, rows), NOTE).causes())
                .contains(MISSING).doesNotContain(CAUSE);
        rows = cases(p, INTERACTIVE);
        for (int i = 0; i < 26; i++) set(rows, NOTE, i, clean(), model());
        rows.removeIf(row -> row.id().equals(ABSENT_NOTE_ID));
        assertThat(workflow(run(p, INTERACTIVE, rows), NOTE).causes())
                .contains(MISSING_RUN_DATA).doesNotContain(CAUSE);
        var small = cases(p, CRITIQUE);
        small.removeIf(row -> row.workflow().equals(ASK) && Integer.parseInt(
                row.id().substring(row.id().lastIndexOf('-') + 1)) >= 9);
        for (int i = 0; i < 8; i++) set(small, ASK, i, clean(), model());
        set(small, ASK, 8, clean(), unknown());
        assertThat(workflow(run(p, CRITIQUE, small), ASK).causes())
                .contains(MISSING_RUN_DATA).doesNotContain(CAUSE);
    }

    /** The FRB flag has no effect on legacy parameters at 10 model plus one unknown of 12. */
    @Test void legacyParametersIgnoreUnattributedFlag() throws Exception {
        var p = loadCopy(GateTestFixture.SOURCE);
        var rows = cases(p, CRITIQUE);
        for (int i = 0; i < 10; i++) set(rows, ASK, i, clean(), model());
        set(rows, ASK, 10, clean(), unknown());
        var note = workflow(run(p, CRITIQUE, rows), ASK);
        assertThat(note.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.PASS);
        assertThat(note.causes()).isNull();
        set(rows, ASK, 10, null, model());
        var missingBaseline = workflow(run(p, CRITIQUE, rows), ASK);
        assertThat(missingBaseline.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(missingBaseline.failedTiers()).doesNotContain(T1);
    }

    /** With no new flag, a missing baseline keeps the pre-U5-b model count and remains inconclusive. */
    @Test void unflaggedFrbMissingBaselineKeepsExistingModelCount() throws Exception {
        var p = frb();
        var rows = cases(p, CRITIQUE);
        for (int i = 0; i < 10; i++) set(rows, ASK, i, clean(), model());
        set(rows, ASK, 10, null, model());
        var ask = workflow(run(p, CRITIQUE, rows), ASK);
        assertThat(ask.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        assertThat(ask.failedTiers()).doesNotContain(T1);
        assertThat(ask.causes()).contains(MISSING).doesNotContain(CAUSE);
    }

    /** Mutually exclusive attribution and structural success carriers reject both failure flags. */
    @Test void armResultRejectsConflictingFlags() {
        assertThatThrownBy(() -> arm(true, true, RouteVerdictCalculator.Evidence.SCORED))
                .isInstanceOf(RouteVerdictCalculator.InvalidCaseSet.class);
        assertThatThrownBy(() -> new RouteVerdictCalculator.ArmResult(
                RouteVerdictCalculator.Evidence.SCORED, Set.of(), false, null, List.of(),
                false, true, 0, 0, null, true, false))
                .isInstanceOf(RouteVerdictCalculator.InvalidCaseSet.class);
        assertThatThrownBy(() -> new RouteVerdictCalculator.ArmResult(
                RouteVerdictCalculator.Evidence.SCORED, Set.of(), false, null, List.of(),
                false, false, 0, 0, null, true, true))
                .isInstanceOf(RouteVerdictCalculator.InvalidCaseSet.class);
    }
}
