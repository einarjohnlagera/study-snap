package com.studysnap.backend.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D = S_r disjoint-union Z_r: receipts, bundle parts and verdicts use D; provenance reserves,
 * locks, anchors, ledgers, opens, R28 and audits use S_r. Z_r requires a sealed CLASS_B_PRIMARY;
 * a zero-pair primary refuses every reserve declaration. These are post-verification route inputs.
 */
class ZeroPairReserveRouteTest {
    private static final String ROUTE = "CRITIQUE";
    private static final String WORKFLOW = "INTERVIEW_CRITIQUE";
    private static final String CAUSE = "RESERVE_EVIDENCE_UNRESOLVED";
    @TempDir Path temp;

    @Test void k2DrawnZeroPairReserveReturnsToOwnerAndCannotPassOrFallBack() throws Exception {
        Path source = Path.of("src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json");
        Path copy = temp.resolve("parameters.json");
        Files.copy(source, copy);
        Files.copy(source.resolveSibling(source.getFileName() + ".sha256"),
                copy.resolveSibling(copy.getFileName() + ".sha256"));
        FrozenGateParameters parameters = FrozenGateParameters.load(copy);
        var primary = ReceiptGapDrawnReserveTest.cases(parameters);
        ReceiptGapDrawnReserveTest.set(primary, WORKFLOW + "-0",
                ReceiptGapDrawnReserveTest.scored(0), ReceiptGapDrawnReserveTest.scored(1));
        List<RouteVerdictCalculator.ReserveCase> zeroPair = new ArrayList<>();
        for (int index = 0; index < 30; index++) zeroPair.add(new RouteVerdictCalculator.ReserveCase(
                "reserve-" + index, RouteVerdictCalculator.Evidence.MISSING,
                RouteVerdictCalculator.Evidence.MISSING, false, false));
        var disposition = new RouteVerdictCalculator.OwnerDisposition(WORKFLOW, WORKFLOW + "-0",
                RouteVerdictCalculator.DispositionValue.DEFECT_ACKNOWLEDGED,
                RouteVerdictCalculator.DispositionReason.ACKNOWLEDGED_FOR_MITIGATION);
        var report = RouteVerdictCalculator.calculate(parameters, ROUTE,
                ReceiptGapDrawnReserveTest.frozen(parameters), primary, Map.of(WORKFLOW, zeroPair),
                Map.of("ASK_COMPANION", true, WORKFLOW, true), List.of(disposition),
                ReceiptGapDrawnReserveTest.decisions(true), Map.of());
        assertThat(report.workflows().get(WORKFLOW).frb().reserveGate()).isEqualTo(Tri.INCONCLUSIVE);
        assertThat(report.workflows().get(WORKFLOW).causes()).contains(CAUSE);
        assertThat(report.verdict()).isEqualTo(RouteVerdictCalculator.Verdict.INCONCLUSIVE);
        var classification = DeadlineRule.classifyFrb(report, new FrbClassificationInput(
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), false, false,
                Set.of(), Map.of(), Map.of("safety", "0:head")));
        assertThat(classification.classification()).isEqualTo(DeadlineRule.Classification.RETURN_TO_OWNER);
        assertThat(classification.classification()).isNotIn(
                DeadlineRule.Classification.BENCHMARK_PASS,
                DeadlineRule.Classification.LUNA_FALLBACK_ELIGIBLE);
        assertThat(classification.causes()).contains(CAUSE);
    }
}
