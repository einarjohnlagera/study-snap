package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClassBReserveChainTest {
    private static final String TIP = ScopedClassBReserveFixtures.TIP;
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String DECIDED = "2026-11-16T00:01:01Z";
    @TempDir Path temp;

    record PrimaryChain(ScopedClassBReserveFixtures.Fixture fixture, Path packets, Path key,
            Path seal, Path scores, Path lock, Path decision, ClassBBlindPacketExport.ScopedExport result) {}

    static PrimaryChain primary(Path root, ScopedClassBReserveFixtures.Fixture fixture) throws Exception {
        Path packets = root.resolve("packets");
        Path key = root.resolve("key.jsonl");
        var result = ClassBBlindPacketExport.exportScoped(fixture.primaryArms(), fixture.primaryLabels(),
                packets, key, fixture.freeze(), fixture.primaryManifest(), fixture.primarySecret());
        Path seal = root.resolve("seal.json");
        ArmSealOperatorTest.realSeal(key, packets, seal, ArmKeyGateFixtures.SEALED,
                PlacementSidecar.beside(key));
        var manifest = ReserveDecisionRecord.manifestFromPackets(packets);
        Path findings = Files.createDirectories(root.resolve("findings"));
        Path scores = findings.resolve("scores.jsonl");
        String firstTip = manifest.stream().filter(item -> item.workflow().name().equals(TIP))
                .findFirst().orElseThrow().itemId();
        List<String> rows = new ArrayList<>();
        for (var item : manifest) {
            boolean critical = item.itemId().equals(firstTip);
            ObjectNode row = IntegritySupport.JSON.createObjectNode();
            row.put("itemId", item.itemId()).put("workflow", item.workflow().name())
                    .put("round", 1).put("scorerId", HUMAN).put("scorerKind", "HUMAN")
                    .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                    .put("noCriticalMisleading", !critical).put("critical", critical)
                    .put("borderline", false).put("adjudication", false);
            if (critical) row.put("reasonCode", "CRITICAL_MISLEADING");
            else row.putNull("reasonCode");
            rows.add(row.toString());
        }
        Files.write(scores, rows);
        var validated = ClassBScoreFiles.validate(scores, manifest,
                Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN));
        var mapping = EvidenceMapping.load(fixture.mapping());
        Set<String> workflows = FrozenGateParameters.load(fixture.parameters()).frbClassBWorkflows;
        var decisions = ReserveDecisionRecord.compute(packets, validated, mapping, workflows);
        Path lock = root.resolve("primary-lock.json");
        var madeSeal = ArmKeySeal.load(seal);
        var madeLock = LockRecord.create(lock, LockRecord.Kind.PRIMARY, madeSeal.workflowStems(),
                List.of(scores), madeSeal, seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        Path decision = root.resolve("decision.json");
        ReserveDecisionRecord.create(decision, decisions, madeLock, lock, scores, packets, seal, DECIDED);
        assertThat(ReserveDecisionRecord.load(decision).reserveDrawnByWorkflow()).containsEntry(TIP, true)
                .containsEntry(ScopedClassBReserveFixtures.ASK, false);
        return new PrimaryChain(fixture, packets, key, seal, scores, lock, decision, result);
    }

    @Test void sealedPrimaryAndReserveOpenWithDerivedLockKinds() throws Exception {
        var fixture = ScopedClassBReserveFixtures.build(temp.resolve("evidence"), Map.of());
        var primary = primary(temp.resolve("primary"), fixture);
        Path root = temp.resolve("reserve");
        Path packets = root.resolve("packets");
        Path key = root.resolve("key.jsonl");
        var result = ClassBBlindPacketExport.exportScopedReserve(fixture.arms(TIP, true), fixture.labels(TIP),
                packets, key, fixture.freeze(), fixture.reserveManifest(), fixture.tipSecret(), TIP, primary.decision());
        Path seal = root.resolve("seal.json");
        ArmSealOperatorTest.realSeal(key, packets, seal, ArmKeyGateFixtures.SEALED,
                PlacementSidecar.beside(key));
        var madeSeal = ArmKeySeal.load(seal);
        Path findings = Files.createDirectories(root.resolve("findings"));
        Path scores = findings.resolve("scores.jsonl");
        Files.writeString(scores, "");
        Path reserveLock = root.resolve("reserve-lock.json");
        Path primaryKindLock = root.resolve("primary-kind-lock.json");
        LockRecord.create(reserveLock, LockRecord.Kind.RESERVE, madeSeal.workflowStems(), List.of(scores),
                madeSeal, seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        LockRecord.create(primaryKindLock, LockRecord.Kind.PRIMARY, madeSeal.workflowStems(), List.of(scores),
                madeSeal, seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        Path primaryLog = temp.resolve("primary-access.jsonl");
        Path reserveLog = temp.resolve("reserve-access.jsonl");
        var provenance = new ResultsPipeline.ProvenanceLogs(
                List.of(new ResultsPipeline.PrimaryExport(primaryLog, primary.seal(), primary.lock(),
                        primary.scores().getParent(), primary.result().exclusionsFile(),
                        primary.result().exclusionsSha256())),
                Map.of(TIP, new ResultsPipeline.ReserveExport(TIP, reserveLog, seal, reserveLock,
                        primaryKindLock, findings, packets, scores,
                        Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN), result.exclusionsFile(),
                        result.exclusionsSha256())));
        var plan = FrbRunOperator.openPlan(provenance, Map.of(primaryLog, primary.key(), reserveLog, key),
                Instant.parse(ArmKeyGateFixtures.OPENED));
        assertThat(plan.requests()).hasSize(2);
        for (var request : plan.requests()) {
            var opened = ArmKeyAccess.open(request.key(), request.seal(), request.bindings(), request.kinds(),
                    request.accessLog(), plan.openedAtUtc(), request.purpose());
            assertThat(opened.placement()).isNotNull();
            if (request.key().equals(key)) {
                assertThat(request.kinds()).isEqualTo(Set.of(LockRecord.Kind.PRIMARY));
                assertThat(opened.placement().excluded()).extracting(PlacementSidecar.Excluded::caseId)
                        .containsExactlyElementsOf(result.excludedArmsByCaseId().keySet());
                assertThat(opened.rows()).allSatisfy(row -> assertThat(row.workflow()).isEqualTo(TIP));
            } else assertThat(request.kinds()).isEqualTo(Set.of(LockRecord.Kind.PRIMARY, LockRecord.Kind.RESERVE));
        }
        assertThatThrownBy(() -> ArmKeyAccess.open(key, seal,
                List.of(new ArmKeyAccess.LockBinding(reserveLock, seal, findings)),
                Set.of(LockRecord.Kind.PRIMARY, LockRecord.Kind.RESERVE), temp.resolve("bad-access.jsonl"),
                ArmKeyGateFixtures.OPENED, "negative"))
                .isInstanceOf(ArmKeyAccess.KeyLocked.class);
    }
}
