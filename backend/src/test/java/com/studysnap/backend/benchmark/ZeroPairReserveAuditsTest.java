package com.studysnap.backend.benchmark;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reuses the existing real-shaped audit fixture while the allowed edit scope keeps its helpers private.
 * D = S_r disjoint-union Z_r: receipts, bundle parts and verdicts use D; provenance reserves, locks,
 * anchors, ledgers, opens, R28 and audits use S_r. Z_r requires sealed CLASS_B_PRIMARY; a zero-pair
 * primary refuses every reserve declaration.
 */
class ZeroPairReserveAuditsTest {
    private static final String A_MINI = "CLASS_A:BASELINE_MINI-LUNA";
    private static final String A_PAID = "CLASS_A:BASELINE_41-LUNA";
    private static final String PRIMARY = "CLASS_B_PRIMARY";
    private static final String TIP = "CLASS_B_RESERVE:STUDY_TIP";
    private static final String WORKFLOW = "STUDY_TIP";
    @TempDir Path temp;

    private record AuditRig(EvaluationAuditsTest owner, Object rig) {
        EvaluationAudits.ExportAudit seal(String id) throws Exception {
            Object sealed = call(owner, "sealed", new Class<?>[] {rig.getClass(), String.class}, rig, id);
            Object audit = call(sealed, "audit", new Class<?>[0]);
            return call(audit, "asInput", new Class<?>[0]);
        }
        ZeroPairExports.Declaration declare(String id) throws Exception {
            return call(owner, "zeroPair", new Class<?>[] {rig.getClass(), String.class}, rig, id);
        }
        Path record(Set<String> drawn) throws Exception {
            return call(owner, "decisions", new Class<?>[] {rig.getClass(), Set.class, boolean.class},
                    rig, drawn, false);
        }
        Path out() throws Exception { return call(owner, "out", new Class<?>[] {rig.getClass()}, rig); }
        EvaluationAudits.Summary gate(List<EvaluationAudits.ExportAudit> sealed,
                List<ZeroPairExports.Declaration> zero, Path record) throws Exception {
            return gateAt(sealed, zero, record, out());
        }
        EvaluationAudits.Summary gateAt(List<EvaluationAudits.ExportAudit> sealed,
                List<ZeroPairExports.Declaration> zero, Path record, Path output) throws Exception {
            Set<String> ids = new TreeSet<>();
            sealed.forEach(item -> ids.add(item.exportId()));
            FreezeInventory.Verified verified = call(rig, "verified", new Class<?>[0]);
            Path freeze = call(rig, "freeze", new Class<?>[0]);
            Map<String, Path> manifests = call(rig, "manifests", new Class<?>[0]);
            Path tree = call(rig, "tree", new Class<?>[0]);
            return EvaluationAudits.run(sealed, ids, zero, record, verified, freeze, manifests, output,
                    Rational.of(1, 100), tree);
        }
        EvaluationAudits.Verified verify(Path output, EvaluationAudits.Summary summary,
                List<EvaluationAudits.ExportAudit> sealed, List<ZeroPairExports.Declaration> zero,
                Path record) throws Exception {
            Set<String> ids = new TreeSet<>();
            Map<String, EvaluationAudits.ExportMaterial> material = new LinkedHashMap<>();
            for (EvaluationAudits.ExportAudit item : sealed) {
                ids.add(item.exportId());
                material.put(item.exportId(), new EvaluationAudits.ExportMaterial(item.packets(), item.seal()));
            }
            FreezeInventory.Verified verified = call(rig, "verified", new Class<?>[0]);
            Path freeze = call(rig, "freeze", new Class<?>[0]);
            Map<String, Path> manifests = call(rig, "manifests", new Class<?>[0]);
            Path tree = call(rig, "tree", new Class<?>[0]);
            return EvaluationAudits.verifySummary(output.resolve(EvaluationAudits.SUMMARY_FILE), summary.sha256(),
                    verified, ids, zero, record, freeze, manifests, material, tree);
        }
    }

    private AuditRig rig() throws Exception {
        EvaluationAuditsTest owner = new EvaluationAuditsTest();
        Field field = EvaluationAuditsTest.class.getDeclaredField("temp");
        field.setAccessible(true);
        field.set(owner, temp);
        Object rig = call(owner, "rig", new Class<?>[0]);
        return new AuditRig(owner, rig);
    }

    @SuppressWarnings("unchecked")
    private static <T> T call(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return (T) method.invoke(target, args);
    }

    @Test void k13DrawnZeroPairReserveIsRecordedInTheSameSummaryAsASealedPrimary() throws Exception {
        AuditRig f = rig();
        var sealed = List.of(f.seal(A_MINI), f.seal(A_PAID), f.seal(PRIMARY));
        var declared = f.declare(TIP);
        Path record = f.record(Set.of(WORKFLOW));
        Path output = f.out();
        var summary = f.gateAt(sealed, List.of(declared), record, output);
        assertThat(summary.drawnWorkflows()).containsExactly(WORKFLOW);
        assertThat(summary.zeroPair()).containsEntry(TIP, declared.expectedExclusionsSha256());
        assertThat(summary.exports()).containsOnlyKeys(A_MINI, A_PAID, PRIMARY);
        assertThat(f.verify(output, summary, sealed, List.of(declared), record).drawnWorkflows())
                .containsExactly(WORKFLOW);
    }

    @Test void drawnReserveMustBeEitherSealedOrDeclared() throws Exception {
        AuditRig f = rig();
        var sealed = List.of(f.seal(A_MINI), f.seal(A_PAID), f.seal(PRIMARY));
        Path record = f.record(Set.of(WORKFLOW));
        assertThatThrownBy(() -> f.gate(sealed, List.of(), record))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessage("The sealed reserve exports differ from the drawn reserves");
    }

    @Test void k5UndrawnReserveDeclarationIsRefusedByTheAuditGate() throws Exception {
        AuditRig f = rig();
        var sealed = List.of(f.seal(A_MINI), f.seal(A_PAID), f.seal(PRIMARY));
        var declared = f.declare(TIP);
        Path record = f.record(Set.of());
        assertThatThrownBy(() -> f.gate(sealed, List.of(declared), record))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessage("A zero-pair reserve export is not drawn: " + WORKFLOW);
    }

    @Test void k6ZeroPairPrimaryRefusesAnyReserveDeclaration() throws Exception {
        AuditRig f = rig();
        var sealed = List.of(f.seal(A_MINI), f.seal(A_PAID));
        var declarations = List.of(f.declare(PRIMARY), f.declare(TIP));
        assertThatThrownBy(() -> f.gate(sealed, declarations, null))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessage("A reserve zero-pair declaration cannot exist beside a zero-pair class-B primary");
    }

    @Test void k7SealedAndDeclaredReserveIsRefusedByTheAuditGate() throws Exception {
        AuditRig f = rig();
        List<EvaluationAudits.ExportAudit> sealed = new ArrayList<>(List.of(
                f.seal(A_MINI), f.seal(A_PAID), f.seal(PRIMARY), f.seal(TIP)));
        var declared = f.declare(TIP);
        Path record = f.record(Set.of(WORKFLOW));
        assertThatThrownBy(() -> f.gate(sealed, List.of(declared), record))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessage("An export is both sealed and declared zero-pair");
    }
}
