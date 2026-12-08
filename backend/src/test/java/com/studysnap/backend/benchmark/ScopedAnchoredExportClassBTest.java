package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.NullNode;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static com.studysnap.backend.benchmark.ScopedClassBFixtureBuilder.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScopedAnchoredExportClassBTest {
    @TempDir Path temp;
    private static final String PACKETS = "packets";
    private static final String KEY = "key.jsonl";
    private static final String REASON = PlacementSidecar.MISSING_ARM_OUTPUT;
    private static final String CLASS_A = "class-a-noise";
    private static final String ALT_CANDIDATE = "NOVA";
    private static final String JSONL = ".jsonl";
    private static final String LEFT_ANSWER = "left answer";
    private static final String MIDDLE_ANSWER = "middle answer";
    private static final String RIGHT_ANSWER = "right answer";
    private static final String FIRST_RECOVERY = "first recovery";
    private static final String LATER_RECOVERY = "later recovery";
    private static final String SECOND_RECOVERY = "second recovery";
    private static final String NOT_TEXT = "not text";
    private static final String LABELS = "labels";
    private static final String UNKNOWN_CANDIDATE = "SOL_UNKNOWN";
    private static final String BASELINE_SHAPED_CANDIDATE = "BASELINE_EXTRA";
    private static final String FIELD_CASE_ID = "caseId";
    private static final String FIELD_REASON = "reason";
    private static final String FIELD_ARMS = "arms";
    private static final String FIELD_EXCLUDED = "excluded";
    private static final String MISSING_CASE = "lacks case";

    private ScopedClassBFixtureBuilder.Fixture fixture(Map<String, Map<String, Spec>> changes) throws Exception {
        return ScopedClassBFixtureBuilder.build(Files.createDirectories(temp.resolve("fixture-" + System.nanoTime())), changes);
    }
    private ClassBBlindPacketExport.ScopedExport scoped(ScopedClassBFixtureBuilder.Fixture fixture,
            Path root, List<ClassABlindPacketExport.ArmSource> sources,
            Map<String, ClassBScoreAggregator.Arm> labels, Path manifest, PlacementSecret secret) throws Exception {
        return ClassBBlindPacketExport.exportScoped(sources, labels, root.resolve(PACKETS),
                root.resolve(KEY), fixture.freeze(), manifest, secret);
    }
    private ClassBBlindPacketExport.ScopedExport scoped(ScopedClassBFixtureBuilder.Fixture fixture,
            Path root) throws Exception {
        return scoped(fixture, root, fixture.arms(), fixture.labels(), fixture.manifest(), fixture.secret());
    }
    private static Set<String> packetIds(ClassBBlindPacketExport.ScopedExport result) {
        Set<String> ids = new HashSet<>();
        result.export().armKey().forEach(row -> ids.add(row.caseId()));
        return ids;
    }
    private static Set<String> fixtureIds(ScopedClassBFixtureBuilder.Fixture fixture) {
        Set<String> ids = new HashSet<>();
        fixture.cases().forEach(item -> ids.add(item.fixtureId()));
        return ids;
    }
    private static List<ClassABlindPacketExport.ArmSource> replace(
            ScopedClassBFixtureBuilder.Fixture fixture, String arm,
            ClassABlindPacketExport.ArmSource replacement) {
        List<ClassABlindPacketExport.ArmSource> sources = new ArrayList<>(fixture.arms());
        int index = arm.equals(MINI) ? 0 : arm.equals(PAID) ? 1 : 2;
        sources.set(index, replacement);
        return sources;
    }
    private static boolean differential(ScopedClassBFixtureBuilder.Fixture fixture, String arm,
            String id, boolean expected) throws Exception {
        Source source = fixture.sources().get(arm);
        String workflow = source.receipt().cases().stream().filter(row -> id.equals(row.id()))
                .findFirst().orElseThrow().workflow();
        DeliveredOutputs.Line selected = ScopedOutputSelector.select(source.receipt(), source.delivered(),
                source.rechecks(), source.recheckDirectory(), id, workflow, fixture.hashes().get(id), 1);
        Class<?> frozenType = Class.forName(ResultsPipeline.class.getName() + "$FrozenCase");
        var frozenConstructor = frozenType.getDeclaredConstructor(String.class, String.class, int.class, String.class);
        frozenConstructor.setAccessible(true);
        Object frozen = frozenConstructor.newInstance(workflow, null, 1, fixture.hashes().get(id));
        Class<?> evidenceType = Class.forName(ResultsPipeline.class.getName() + "$ArmEvidence");
        var evidenceConstructor = evidenceType.getDeclaredConstructor(Stage1Receipt.class, Map.class,
                Map.class, RecheckReceipt.class, Path.class);
        evidenceConstructor.setAccessible(true);
        Map<String, Stage1Receipt.CaseRow> rows = new HashMap<>();
        source.receipt().cases().forEach(row -> rows.put(row.id(), row));
        Map<String, DeliveredOutputs.Line> outputs = new HashMap<>();
        DeliveredOutputs.read(source.delivered(), source.receipt())
                .forEach(line -> outputs.put(line.caseId(), line));
        Object evidence = evidenceConstructor.newInstance(source.receipt(), rows, outputs,
                source.rechecks(), source.recheckDirectory());
        Method method = ResultsPipeline.class.getDeclaredMethod("usableOutput", String.class,
                frozenType, evidenceType);
        method.setAccessible(true);
        assertThat(selected != null).isEqualTo(method.invoke(null, id, frozen, evidence)).isEqualTo(expected);
        return selected != null;
    }
    private static Set<String> pipelinePairs(ScopedClassBFixtureBuilder.Fixture fixture) throws Exception {
        Set<String> expected = new HashSet<>();
        for (ClassBCaseManifest.Case item : fixture.cases()) {
            String id = item.fixtureId();
            String baseline = item.workflow().name().equals(ASK) ? PAID : MINI;
            boolean baselineUsable = differential(fixture, baseline, id,
                    ScopedOutputSelector.select(fixture.sources().get(baseline).receipt(),
                            fixture.sources().get(baseline).delivered(),
                            fixture.sources().get(baseline).rechecks(),
                            fixture.sources().get(baseline).recheckDirectory(), id,
                            item.workflow().name(), fixture.hashes().get(id), 1) != null);
            boolean candidateUsable = differential(fixture, LUNA, id,
                    ScopedOutputSelector.select(fixture.sources().get(LUNA).receipt(),
                            fixture.sources().get(LUNA).delivered(),
                            fixture.sources().get(LUNA).rechecks(),
                            fixture.sources().get(LUNA).recheckDirectory(), id,
                            item.workflow().name(), fixture.hashes().get(id), 1) != null);
            if (baselineUsable && candidateUsable) expected.add(id);
        }
        return expected;
    }
    private static void pairedSetDifferential(ScopedClassBFixtureBuilder.Fixture fixture,
            ClassBBlindPacketExport.ScopedExport result) throws Exception {
        assertThat(packetIds(result)).isEqualTo(pipelinePairs(fixture));
    }

    @Test void realShapedReceiptsPairOnlyPinnedFixturesAndEmptyArtifact() throws Exception {
        var fixture = fixture(Map.of());
        for (String id : fixtureIds(fixture)) {
            differential(fixture, id.equals(ASK_A) ? PAID : MINI, id, true);
            differential(fixture, LUNA, id, true);
        }
        Path root = temp.resolve("paired");
        var result = scoped(fixture, root);
        pairedSetDifferential(fixture, result);
        assertThat(packetIds(result)).isEqualTo(fixtureIds(fixture));
        assertThat(result.excludedArmsByCaseId()).isEmpty();
        assertThat(Files.readString(result.exclusionsFile())).isEmpty();
        assertThat(IntegritySupport.detachedHash(result.exclusionsFile())).isEqualTo(result.exclusionsSha256());
        assertThat(Files.readString(root.resolve(PACKETS).resolve(TIP + JSONL)))
                .contains(LEFT_ANSWER, RIGHT_ANSWER).doesNotContain(CLASS_A, MIDDLE_ANSWER);
        assertThat(Files.readString(root.resolve(PACKETS).resolve(ASK + JSONL)))
                .contains(MIDDLE_ANSWER, RIGHT_ANSWER).doesNotContain(LEFT_ANSWER);
        assertThat(result.export().armKey()).hasSize(8);
    }

    @Test void exclusionsSortAndCoverManifestWithSealedIdsAndAuditedPlacement() throws Exception {
        var fixture = ScopedClassBFixtureBuilder.buildWithReversedPrimary(
                Files.createDirectories(temp.resolve("reverse-primary")),
                Map.of(MINI, Map.of(TIP_B, Spec.failed()),
                        LUNA, Map.of(TIP_A, Spec.failed())));
        differential(fixture, MINI, TIP_B, false);
        differential(fixture, LUNA, TIP_A, false);
        Path root = temp.resolve("exclusions-result");
        var result = scoped(fixture, root);
        pairedSetDifferential(fixture, result);
        assertThat(packetIds(result)).containsExactlyInAnyOrder(ASK_A, TIP_C);
        assertThat(result.excludedArmsByCaseId()).containsEntry(TIP_A, new java.util.TreeSet<>(Set.of(LUNA)))
                .containsEntry(TIP_B, new java.util.TreeSet<>(Set.of(MINI)));
        Set<String> union = new HashSet<>(packetIds(result));
        union.addAll(result.excludedArmsByCaseId().keySet());
        assertThat(union).isEqualTo(fixtureIds(fixture));
        List<JsonNode> artifact = Files.readAllLines(result.exclusionsFile()).stream().map(line -> {
            try { return IntegritySupport.JSON.readTree(line); }
            catch (Exception exception) { throw new AssertionError(exception); }
        }).toList();
        assertThat(artifact).extracting(row -> row.path(FIELD_CASE_ID).asText()).containsExactly(TIP_A, TIP_B);
        assertThat(artifact).allSatisfy(row -> {
            assertThat(row.path(FIELD_REASON).asText()).isEqualTo(REASON);
            assertThat(row.properties().stream().map(Map.Entry::getKey).toList())
                    .containsExactly(FIELD_CASE_ID, FIELD_REASON, FIELD_ARMS);
        });
        assertThat(artifact.getFirst().path(FIELD_ARMS).get(0).asText()).isEqualTo(LUNA);
        assertThat(artifact.get(1).path(FIELD_ARMS).get(0).asText()).isEqualTo(MINI);
        assertThat(IntegritySupport.detachedHash(result.exclusionsFile())).isEqualTo(result.exclusionsSha256());
        Path sidecar = PlacementSidecar.beside(root.resolve(KEY));
        assertThat(PlacementSidecar.load(sidecar).excluded()).extracting(PlacementSidecar.Excluded::caseId)
                .containsExactly(TIP_A, TIP_B);
        Path seal = root.resolve("seal.json");
        var sealed = ArmKeySeal.seal(root.resolve(KEY), root.resolve(PACKETS), seal,
                ArmKeyGateFixtures.SEALED, sidecar);
        assertThat(sealed.placementSidecarSha256()).isEqualTo(FreezeRecord.sha256(sidecar));
        Path findings = ArmKeyGateFixtures.findings(root);
        Path lock = ArmKeyGateFixtures.lock(root, seal, findings, LockRecord.Kind.PRIMARY);
        var opened = ArmKeyAccess.open(root.resolve(KEY), seal,
                List.of(ArmKeyGateFixtures.binding(lock, seal, findings)), Set.of(LockRecord.Kind.PRIMARY),
                root.resolve("access.jsonl"), ArmKeyGateFixtures.OPENED, "synthetic scoped audit");
        var report = PlacementAudit.run(root.resolve(PACKETS), seal, null, opened,
                Rational.of(1, 20), "CLASS_B_PRIMARY",
                Map.of(TIP, Set.of(TIP_A, TIP_B, TIP_C), ASK, Set.of(ASK_A)), fixture.freeze());
        assertThat(report.seedCheck()).isEqualTo("VERIFIED");
        for (String workflow : List.of(TIP, ASK)) {
            String packetText = Files.readString(root.resolve(PACKETS).resolve(workflow + JSONL));
            assertThat(packetText).doesNotContain(LUNA, MINI, PAID, REASON,
                    FIELD_EXCLUDED, FIELD_ARMS, TIP_A, TIP_B);
        }
    }

    @Test void recheckFirstSuccessAndSecondFallbackBecomePairs() throws Exception {
        var fixture = fixture(Map.of(LUNA, Map.of(TIP_A, Spec.retried(
                        RepeatSpec.good(IntegritySupport.JSON.getNodeFactory().textNode(FIRST_RECOVERY)),
                        RepeatSpec.good(IntegritySupport.JSON.getNodeFactory().textNode(LATER_RECOVERY)))),
                MINI, Map.of(TIP_B, Spec.retried(RepeatSpec.bad(),
                        RepeatSpec.good(IntegritySupport.JSON.getNodeFactory().textNode(SECOND_RECOVERY))))));
        differential(fixture, LUNA, TIP_A, true);
        differential(fixture, MINI, TIP_B, true);
        var result = scoped(fixture, temp.resolve("rechecked"));
        pairedSetDifferential(fixture, result);
        assertThat(result.excludedArmsByCaseId()).isEmpty();
        String text = Files.readString(temp.resolve("rechecked/packets/STUDY_TIP.jsonl"));
        assertThat(text).contains(FIRST_RECOVERY, SECOND_RECOVERY)
                .doesNotContain(LATER_RECOVERY);
    }

    @Test void blankTextPairsAndNonTextualPairsRefuseWhileEmptyArrayExcludes() throws Exception {
        var blank = fixture(Map.of(LUNA, Map.of(TIP_A, Spec.good(""))));
        differential(blank, LUNA, TIP_A, true);
        var blankResult = scoped(blank, temp.resolve("blank"));
        pairedSetDifferential(blank, blankResult);
        assertThat(blankResult.excludedArmsByCaseId()).isEmpty();
        assertThat(Files.readString(temp.resolve("blank/packets/STUDY_TIP.jsonl")))
                .contains("\"output\":\"\"");
        var array = IntegritySupport.JSON.createArrayNode().add("answer");
        var nonempty = fixture(Map.of(LUNA, Map.of(TIP_A, Spec.content(array))));
        differential(nonempty, LUNA, TIP_A, true);
        assertThat(pipelinePairs(nonempty)).isEqualTo(fixtureIds(nonempty));
        assertThatThrownBy(() -> scoped(nonempty, temp.resolve("array")))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(NOT_TEXT);
        var empty = fixture(Map.of(LUNA, Map.of(TIP_A,
                Spec.content(IntegritySupport.JSON.createArrayNode()))));
        differential(empty, LUNA, TIP_A, false);
        var emptyResult = scoped(empty, temp.resolve("empty-array"));
        pairedSetDifferential(empty, emptyResult);
        assertThat(emptyResult.excludedArmsByCaseId())
                .containsKey(TIP_A);
        var nullNode = fixture(Map.of(LUNA, Map.of(TIP_A, Spec.content(NullNode.instance))));
        differential(nullNode, LUNA, TIP_A, true);
        assertThat(pipelinePairs(nullNode)).isEqualTo(fixtureIds(nullNode));
        assertThatThrownBy(() -> scoped(nullNode, temp.resolve("null-node")))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(NOT_TEXT);
        var unpaired = fixture(Map.of(LUNA, Map.of(TIP_A, Spec.content(array)),
                MINI, Map.of(TIP_A, Spec.failed())));
        differential(unpaired, LUNA, TIP_A, true);
        differential(unpaired, MINI, TIP_A, false);
        var unpairedResult = scoped(unpaired, temp.resolve("unpaired-array"));
        pairedSetDifferential(unpaired, unpairedResult);
        assertThat(unpairedResult.excludedArmsByCaseId())
                .containsEntry(TIP_A, new java.util.TreeSet<>(Set.of(MINI)));
    }

    @Test void whollyExcludedWorkflowExportsAndAllExcludedWritesOnlyTheExclusions() throws Exception {
        var both = fixture(Map.of(MINI, Map.of(TIP_A, Spec.failed()),
                LUNA, Map.of(TIP_A, Spec.failed())));
        differential(both, MINI, TIP_A, false);
        differential(both, LUNA, TIP_A, false);
        var bothResult = scoped(both, temp.resolve("both-failed"));
        pairedSetDifferential(both, bothResult);
        assertThat(bothResult.excludedArmsByCaseId())
                .containsEntry(TIP_A, new java.util.TreeSet<>(Set.of(MINI, LUNA)));
        var workflow = fixture(Map.of(LUNA, Map.of(TIP_A, Spec.failed(), TIP_B, Spec.failed(), TIP_C, Spec.failed())));
        assertThat(pipelinePairs(workflow)).containsExactlyInAnyOrder(ASK_A);
        Path workflowRoot = temp.resolve("workflow-zero");
        var workflowResult = scoped(workflow, workflowRoot);
        assertThat(packetIds(workflowResult)).containsExactlyInAnyOrder(ASK_A);
        assertThat(workflowResult.excludedArmsByCaseId().keySet())
                .containsExactlyInAnyOrder(TIP_A, TIP_B, TIP_C);
        assertThat(workflowResult.excludedArmsByCaseId().values())
                .allSatisfy(arms -> assertThat(arms).containsExactly(LUNA));
        assertThat(Files.exists(workflowRoot.resolve(PACKETS).resolve(TIP + JSONL))).isFalse();
        assertThat(Files.readString(workflowRoot.resolve(PACKETS).resolve(ASK + JSONL)))
                .contains(MIDDLE_ANSWER, RIGHT_ANSWER);
        List<JsonNode> missingRows = Files.readAllLines(workflowResult.exclusionsFile()).stream().map(line -> {
            try { return IntegritySupport.JSON.readTree(line); }
            catch (Exception exception) { throw new AssertionError(exception); }
        }).toList();
        assertThat(missingRows).extracting(row -> row.path(FIELD_CASE_ID).asText())
                .containsExactly(TIP_A, TIP_B, TIP_C);
        assertThat(missingRows).allSatisfy(row -> {
            assertThat(row.path(FIELD_REASON).asText()).isEqualTo(REASON);
            assertThat(row.path(FIELD_ARMS).get(0).asText()).isEqualTo(LUNA);
        });
        assertThat(PlacementSidecar.load(PlacementSidecar.beside(workflowRoot.resolve(KEY))).excluded())
                .extracting(PlacementSidecar.Excluded::caseId)
                .containsExactly(TIP_A, TIP_B, TIP_C);
        assertThat(PlacementSidecar.load(PlacementSidecar.beside(workflowRoot.resolve(KEY))).excluded())
                .extracting(PlacementSidecar.Excluded::reason)
                .containsOnly(REASON);
        var all = fixture(Map.of(LUNA, Map.of(TIP_A, Spec.failed(), TIP_B, Spec.failed(),
                TIP_C, Spec.failed(), ASK_A, Spec.failed())));
        assertThat(pipelinePairs(all)).isEmpty();
        Path allRoot = temp.resolve("all-zero");
        // ENG-25c-2a: an export with no paired fixture now writes only the exclusions artifact and its detached hash.
        var allResult = scoped(all, allRoot);
        assertThat(allResult.export().manifest()).isEmpty();
        assertThat(allResult.export().armKey()).isEmpty();
        assertThat(allResult.excludedArmsByCaseId().keySet()).containsExactlyInAnyOrder(TIP_A, TIP_B, TIP_C, ASK_A);
        assertThat(Files.isRegularFile(allResult.exclusionsFile())).isTrue();
        assertThat(Files.isRegularFile(IntegritySupport.detached(allResult.exclusionsFile()))).isTrue();
        assertThat(Files.exists(allRoot.resolve(KEY))).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(allRoot.resolve(KEY)))).isFalse();
        assertThat(Files.exists(allRoot.resolve(PACKETS))).isFalse();
        var oneCaseWorkflow = fixture(Map.of(LUNA, Map.of(ASK_A, Spec.failed())));
        assertThat(pipelinePairs(oneCaseWorkflow)).containsExactlyInAnyOrder(TIP_A, TIP_B, TIP_C);
        Path oneCaseRoot = temp.resolve("one-case-workflow-zero");
        var oneCaseResult = scoped(oneCaseWorkflow, oneCaseRoot);
        assertThat(packetIds(oneCaseResult)).containsExactlyInAnyOrder(TIP_A, TIP_B, TIP_C);
        assertThat(oneCaseResult.excludedArmsByCaseId()).containsKey(ASK_A);
        assertThat(Files.exists(oneCaseRoot.resolve(PACKETS).resolve(ASK + JSONL))).isFalse();
    }

    @Test void exactPinMissingRowsAndLabelsRefuse() throws Exception {
        var fixture = fixture(Map.of());
        Path root = temp.resolve("refusals");
        Path alias = fixture.manifest().getParent().resolve(".").resolve(fixture.manifest().getFileName());
        assertThatThrownBy(() -> scoped(fixture, root, fixture.arms(), fixture.labels(), alias, fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class).hasMessageContaining("exact path");
        List<ClassABlindPacketExport.ArmSource> missing = new ArrayList<>(fixture.arms());
        var mini = fixture.sources().get(MINI);
        Stage1Receipt receipt = mini.receipt();
        Stage1Receipt reduced = new Stage1Receipt(receipt.head(), receipt.freezeSha256(), receipt.arm(),
                receipt.model(), receipt.stage(), receipt.startedAt(), receipt.endedAt(), receipt.ledgerRecordCount(),
                receipt.unreconciled(), receipt.caseSetSha256(), receipt.cases().stream()
                        .filter(row -> !row.id().equals(TIP_A)).toList(), receipt.triggers(),
                receipt.deliveredOutputsFileSha256());
        missing.set(0, new ClassABlindPacketExport.ArmSource(reduced, mini.delivered(), null, null));
        assertThatThrownBy(() -> scoped(fixture, root, missing, fixture.labels(), fixture.manifest(), fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class).hasMessageContaining(MISSING_CASE);
        Source lunaSource = fixture.sources().get(LUNA);
        Stage1Receipt lunaReceipt = lunaSource.receipt();
        var candidateWithoutRow = new Stage1Receipt(lunaReceipt.head(), lunaReceipt.freezeSha256(),
                lunaReceipt.arm(), lunaReceipt.model(), lunaReceipt.stage(), lunaReceipt.startedAt(),
                lunaReceipt.endedAt(), lunaReceipt.ledgerRecordCount(), lunaReceipt.unreconciled(),
                lunaReceipt.caseSetSha256(), lunaReceipt.cases().stream()
                        .filter(row -> !row.id().equals(TIP_A)).toList(), lunaReceipt.triggers(),
                lunaReceipt.deliveredOutputsFileSha256());
        var candidateMissing = replace(fixture, LUNA, new ClassABlindPacketExport.ArmSource(
                candidateWithoutRow, lunaSource.delivered(), null, null));
        assertThatThrownBy(() -> scoped(fixture, root, candidateMissing, fixture.labels(),
                fixture.manifest(), fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class).hasMessageContaining(MISSING_CASE);
        assertThatThrownBy(() -> scoped(fixture, root, fixture.arms(), Map.of(LUNA,
                ClassBScoreAggregator.Arm.CANDIDATE), fixture.manifest(), fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class).hasMessageContaining(LABELS);
        assertThatThrownBy(() -> scoped(fixture, root, fixture.arms(), Map.of(MINI,
                ClassBScoreAggregator.Arm.BASELINE, PAID, ClassBScoreAggregator.Arm.CANDIDATE,
                LUNA, ClassBScoreAggregator.Arm.CANDIDATE), fixture.manifest(), fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        assertThatThrownBy(() -> scoped(fixture, root, List.of(fixture.sources().get(MINI).armSource(),
                fixture.sources().get(LUNA).armSource()), Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE,
                LUNA, ClassBScoreAggregator.Arm.CANDIDATE), fixture.manifest(), fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class).hasMessageContaining("lacks baseline");
        assertThat(Files.exists(root)).isFalse();
    }

    @Test void anchorCommitmentAndExistingTargetsRefuse() throws Exception {
        var fixture = fixture(Map.of());
        Path root = temp.resolve("anchor-refused");
        var changed = new PlacementSecret(new byte[32]);
        assertThatThrownBy(() -> scoped(fixture, root, fixture.arms(), fixture.labels(),
                fixture.manifest(), changed))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class).hasMessageContaining("secret");
        var original = fixture.sources().get(LUNA);
        Stage1Receipt receipt = original.receipt();
        var wrongReceipt = new Stage1Receipt(receipt.head(), "f".repeat(64), receipt.arm(), receipt.model(),
                receipt.stage(), receipt.startedAt(), receipt.endedAt(), receipt.ledgerRecordCount(),
                receipt.unreconciled(), receipt.caseSetSha256(), receipt.cases(), receipt.triggers(),
                receipt.deliveredOutputsFileSha256());
        List<ClassABlindPacketExport.ArmSource> sources = new ArrayList<>(fixture.arms());
        sources.set(2, new ClassABlindPacketExport.ArmSource(wrongReceipt, original.delivered(), null, null));
        assertThatThrownBy(() -> scoped(fixture, root, sources, fixture.labels(), fixture.manifest(), fixture.secret()))
                .isInstanceOf(InvalidPlacementSeal.class);
        for (String target : List.of(KEY, "key.jsonl.placement.json",
                "key.jsonl.exclusions.jsonl", "key.jsonl.exclusions.jsonl.sha256")) {
            Path targetRoot = temp.resolve("existing-" + target);
            Files.createDirectories(targetRoot);
            Files.writeString(targetRoot.resolve(target), "occupied");
            assertThatThrownBy(() -> scoped(fixture, targetRoot))
                    .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                    .hasMessageContaining("target already exists");
        }
    }

    @Test void scopedOverloadHasNoCallerFixturesOrOutputs() {
        assertThat(ClassBBlindPacketExport.class.getDeclaredMethods())
                .filteredOn(method -> method.getName().equals("exportScoped"))
                .singleElement().satisfies(method -> assertThat(method.getParameterTypes())
                        .containsExactly(List.class, Map.class, Path.class, Path.class, Path.class,
                                Path.class, PlacementSecret.class));
    }

    @Test void changedManifestAndReceiptRowHashRefuseBeforePackets() throws Exception {
        var fixture = fixture(Map.of());
        Path root = temp.resolve("hash-refused");
        Files.writeString(fixture.manifest(), "\n", java.nio.file.StandardOpenOption.APPEND);
        assertThatThrownBy(() -> scoped(fixture, root))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("pinned");
        var fresh = fixture(Map.of());
        Source mini = fresh.sources().get(MINI);
        Stage1Receipt old = mini.receipt();
        List<Stage1Receipt.CaseRow> rows = old.cases().stream().map(row -> row.id().equals(TIP_A)
                ? new Stage1Receipt.CaseRow(row.id(), row.workflow(), "f".repeat(64), row.state(),
                    row.firstAttemptClean(), row.finalSuccess(), row.failureClass(), row.conservativeUsd(),
                    row.billedUsd(), row.llmCalls(), row.attempt1BodyHashes(), row.deliveredOutputSha256(),
                    row.deliveredQuestionCount(), row.failureEvidence()) : row).toList();
        var changed = new Stage1Receipt(old.head(), old.freezeSha256(), old.arm(), old.model(),
                old.stage(), old.startedAt(), old.endedAt(), old.ledgerRecordCount(), old.unreconciled(),
                old.caseSetSha256(), rows, old.triggers(), old.deliveredOutputsFileSha256());
        var sources = replace(fresh, MINI, new ClassABlindPacketExport.ArmSource(changed,
                mini.delivered(), null, null));
        assertThatThrownBy(() -> scoped(fresh, root, sources, fresh.labels(), fresh.manifest(), fresh.secret()))
                .isInstanceOf(DeliveredOutputs.InvalidOutput.class)
                .hasMessageContaining("Receipt row differs");
        assertThat(Files.exists(root)).isFalse();
    }

    @Test void recheckManifestRowHashMismatchThrowsInsteadOfExcluding() throws Exception {
        var fixture = fixture(Map.of(LUNA, Map.of(TIP_A, Spec.retried(
                RepeatSpec.good(IntegritySupport.JSON.getNodeFactory().textNode("recovered answer")),
                RepeatSpec.bad()))));
        Source source = fixture.sources().get(LUNA);
        Path lineFile = source.recheckDirectory().resolve(TIP_A).resolve("recheck-1")
                .resolve("delivered-outputs.jsonl");
        String oldHash = fixture.hashes().get(TIP_A);
        String text = Files.readString(lineFile).replace(oldHash, "f".repeat(64));
        Files.writeString(lineFile, text);
        RecheckReceipt.Case oldCase = source.rechecks().cases().getFirst();
        RecheckReceipt.Repeat oldRepeat = oldCase.repeats().getFirst();
        String lineHash = FreezeRecord.sha256(text.stripTrailing().getBytes(StandardCharsets.UTF_8));
        var changedRepeat = new RecheckReceipt.Repeat(1, oldRepeat.finalFailureClass(),
                oldRepeat.evidence(), oldRepeat.protocolDeviation(), lineHash,
                FreezeRecord.sha256(lineFile), oldRepeat.providerRejected(), oldRepeat.rejectedCalls(),
                oldRepeat.failureEvidence());
        var changedCase = new RecheckReceipt.Case(TIP_A, oldCase.originalFailureClass(),
                List.of(changedRepeat, oldCase.repeats().get(1)));
        var rechecks = new RecheckReceipt(source.rechecks().head(), source.rechecks().freezeSha256(),
                source.rechecks().arm(), source.rechecks().model(),
                source.rechecks().recheckEligibleFailureClasses(), List.of(changedCase),
                source.rechecks().caseSetSha256());
        var sources = replace(fixture, LUNA, new ClassABlindPacketExport.ArmSource(source.receipt(),
                source.delivered(), rechecks, source.recheckDirectory()));
        Path root = temp.resolve("bad-recheck-row");
        assertThatThrownBy(() -> scoped(fixture, root, sources, fixture.labels(), fixture.manifest(), fixture.secret()))
                .isInstanceOf(DeliveredOutputs.InvalidOutput.class)
                .hasMessageContaining("Recheck row differs");
        assertThat(Files.exists(root)).isFalse();
    }

    @Test void duplicateArmsAndIllegalRolesRefuseBeforeWriting() throws Exception {
        var fixture = fixture(Map.of());
        Path root = temp.resolve("roles-refused");
        var mini = fixture.sources().get(MINI).armSource();
        var luna = fixture.sources().get(LUNA).armSource();
        assertThatThrownBy(() -> scoped(fixture, root, List.of(mini, mini, luna),
                fixture.labels(), fixture.manifest(), fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("duplicate arm");
        assertThatThrownBy(() -> scoped(fixture, root, fixture.arms(),
                Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE,
                        PAID, ClassBScoreAggregator.Arm.BASELINE,
                        LUNA, ClassBScoreAggregator.Arm.BASELINE), fixture.manifest(), fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(LABELS);
        assertThatThrownBy(() -> scoped(fixture, root, fixture.arms(),
                Map.of(MINI, ClassBScoreAggregator.Arm.CANDIDATE,
                        PAID, ClassBScoreAggregator.Arm.BASELINE,
                        LUNA, ClassBScoreAggregator.Arm.BASELINE), fixture.manifest(), fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(LABELS);
        Source source = fixture.sources().get(LUNA);
        Stage1Receipt old = source.receipt();
        var unknown = new Stage1Receipt(old.head(), old.freezeSha256(), UNKNOWN_CANDIDATE, old.model(),
                old.stage(), old.startedAt(), old.endedAt(), old.ledgerRecordCount(), old.unreconciled(),
                old.caseSetSha256(), old.cases(), old.triggers(), old.deliveredOutputsFileSha256());
        var sources = replace(fixture, LUNA, new ClassABlindPacketExport.ArmSource(unknown,
                source.delivered(), null, null));
        assertThatThrownBy(() -> scoped(fixture, root, sources,
                Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE,
                        PAID, ClassBScoreAggregator.Arm.BASELINE,
                        UNKNOWN_CANDIDATE, ClassBScoreAggregator.Arm.CANDIDATE),
                fixture.manifest(), fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(LABELS);
        assertThat(Files.exists(root)).isFalse();
    }

    @Test void candidateIsChosenByLabelRatherThanArmName() throws Exception {
        var fixture = ScopedClassBFixtureBuilder.build(
                Files.createDirectories(temp.resolve("alternate-candidate")), Map.of(), ALT_CANDIDATE);
        var result = fixture.export(temp.resolve("alternate-output"));
        assertThat(packetIds(result)).isEqualTo(fixtureIds(fixture));
        assertThat(result.excludedArmsByCaseId()).isEmpty();
    }

    @Test void candidateNameWithBaselinePrefixIsRefusedEvenWhenFrozen() throws Exception {
        var fixture = ScopedClassBFixtureBuilder.build(
                Files.createDirectories(temp.resolve("baseline-shaped-candidate")), Map.of(),
                BASELINE_SHAPED_CANDIDATE);
        Path output = temp.resolve("baseline-shaped-refused");
        assertThatThrownBy(() -> fixture.export(output))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(LABELS);
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void twoFrozenCandidateReceiptsRefuseWithExplicitCountMessage() throws Exception {
        var fixture = ScopedClassBFixtureBuilder.buildWithExtraCandidate(
                Files.createDirectories(temp.resolve("two-candidates")));
        List<ClassABlindPacketExport.ArmSource> sources = new ArrayList<>(fixture.arms());
        sources.add(fixture.sources().get(ALT_CANDIDATE).armSource());
        Map<String, ClassBScoreAggregator.Arm> labels = Map.of(
                MINI, ClassBScoreAggregator.Arm.BASELINE,
                PAID, ClassBScoreAggregator.Arm.BASELINE,
                LUNA, ClassBScoreAggregator.Arm.CANDIDATE,
                ALT_CANDIDATE, ClassBScoreAggregator.Arm.CANDIDATE);
        Path output = temp.resolve("candidate-count-refused");
        assertThatThrownBy(() -> scoped(fixture, output, sources, labels,
                fixture.manifest(), fixture.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("multiple candidates");
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void routeScopedSolCandidateWithoutOtherWorkflowsIsRefused() throws Exception {
        var fixture = ScopedClassBFixtureBuilder.buildSolShaped(
                Files.createDirectories(temp.resolve("sol-shaped")));
        Path output = temp.resolve("sol-refused");
        assertThatThrownBy(() -> fixture.export(output))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("lacks case " + ASK_A);
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void requiredBaselineAndCandidateMustBothExistInFreeze() throws Exception {
        var withoutPaid = ScopedClassBFixtureBuilder.buildWithoutFrozenArm(
                Files.createDirectories(temp.resolve("freeze-without-paid")), PAID);
        Path paidOutput = temp.resolve("paid-absent-refused");
        assertThatThrownBy(() -> withoutPaid.export(paidOutput))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(LABELS);
        assertThat(Files.exists(paidOutput)).isFalse();
        Path absentFromBoth = temp.resolve("paid-arm-absent-from-freeze-and-sources");
        var sourcesWithoutPaid = List.of(withoutPaid.sources().get(MINI).armSource(),
                withoutPaid.sources().get(LUNA).armSource());
        var labelsWithoutPaid = Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE,
                LUNA, ClassBScoreAggregator.Arm.CANDIDATE);
        assertThatThrownBy(() -> scoped(withoutPaid, absentFromBoth, sourcesWithoutPaid,
                labelsWithoutPaid, withoutPaid.manifest(), withoutPaid.secret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(LABELS);
        assertThat(Files.exists(absentFromBoth)).isFalse();
        var withoutCandidate = ScopedClassBFixtureBuilder.buildWithoutFrozenArm(
                Files.createDirectories(temp.resolve("freeze-without-candidate")), LUNA);
        Path candidateOutput = temp.resolve("candidate-absent-refused");
        assertThatThrownBy(() -> withoutCandidate.export(candidateOutput))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(LABELS);
        assertThat(Files.exists(candidateOutput)).isFalse();
    }

    /** Release-session audit addition (5h-3b-1a): a RESERVE row in the primary manifest must refuse before selection.
     *  Without the refusal an UNPAIRED reserve row would be silently recorded as a primary exclusion (only a PAIRED
     *  reserve row reaches the sealed path's own reserve refusal), so the reserve tip is left unpaired here. */
    @Test void reserveRowInPrimaryManifestRefusesEvenWhenUnpaired() throws Exception {
        var fixture = ScopedClassBFixtureBuilder.buildWithReserveRow(temp.resolve("reserve-fixture"),
                Map.of(LUNA, Map.of(TIP_A, Spec.failed())));
        assertThatThrownBy(() -> fixture.export(temp.resolve("reserve-export")))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("requires primary fixtures");
        assertThat(temp.resolve("reserve-export").resolve("key.jsonl")).doesNotExist();
    }
}
