package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * D = S_r disjoint-union Z_r: receipts, bundle reserve parts and verdicts use D; provenance reserves,
 * locks, anchors, ledgers, opens, R28 and audits use S_r. Z_r requires a sealed CLASS_B_PRIMARY;
 * a zero-pair primary refuses every reserve declaration.
 */
class ClassBReserveScopedExportTest {
    private static final String TIP = ScopedClassBReserveFixtures.TIP;
    private static final String COLLECTION = ScopedClassBReserveFixtures.COLLECTION;
    private static final String MINI = ScopedClassBReserveFixtures.MINI;
    private static final String PAID = ScopedClassBReserveFixtures.PAID;
    private static final String LUNA = ScopedClassBReserveFixtures.LUNA;
    private static final String A = ScopedClassBReserveFixtures.TIP_A;
    private static final String B = ScopedClassBReserveFixtures.TIP_B;
    private static final String C = ScopedClassBReserveFixtures.TIP_C;
    @TempDir Path temp;

    private ScopedClassBReserveFixtures.Fixture fixture(Map<String, Map<String, ScopedClassBReserveFixtures.Spec>> changes)
            throws Exception {
        return ScopedClassBReserveFixtures.build(temp.resolve("evidence-" + System.nanoTime()), changes);
    }
    private Path decision(ScopedClassBReserveFixtures.Fixture fixture, boolean tip, boolean collection)
            throws Exception {
        Path file = fixture.root().resolve("decision-" + System.nanoTime() + ".json");
        List<ReserveDecisionRecord.WorkflowDecision> decisions = List.of(
                new ReserveDecisionRecord.WorkflowDecision(ScopedClassBReserveFixtures.ASK, 1, false, false, "0".repeat(64)),
                new ReserveDecisionRecord.WorkflowDecision(COLLECTION, 1, collection, false, "1".repeat(64)),
                new ReserveDecisionRecord.WorkflowDecision(ScopedClassBReserveFixtures.INTERVIEW, 1, false, false, "2".repeat(64)),
                new ReserveDecisionRecord.WorkflowDecision(TIP, 1, tip, false, "3".repeat(64)));
        IntegritySupport.create(file, IntegritySupport.JSON.writeValueAsBytes(
                new ReserveDecisionRecord(1, decisions, "4".repeat(64), "5".repeat(64),
                        "2026-11-16T00:01:01Z")));
        ReserveDecisionRecord.load(file);
        return file;
    }
    private ClassBBlindPacketExport.ScopedExport export(ScopedClassBReserveFixtures.Fixture f,
            Path root, String workflow, Path record, boolean recheck) throws Exception {
        return ClassBBlindPacketExport.exportScopedReserve(f.arms(workflow, recheck), f.labels(workflow),
                root.resolve("packets"), root.resolve("key.jsonl"), f.freeze(), f.reserveManifest(),
                workflow.equals(COLLECTION) ? f.collectionSecret() : f.tipSecret(), workflow, record);
    }
    private static Set<String> ids(ClassBBlindPacketExport.ScopedExport result) {
        return result.export().armKey().stream().map(ClassBScoreAggregator.Key::caseId)
                .collect(java.util.stream.Collectors.toSet());
    }
    private static FreezeRecord pinned(FreezeRecord old, Path manifest) throws Exception {
        return new FreezeRecord(old.gitCommit(), old.preregistrationSha256(), old.parametersSha256(),
                Map.of(manifest.toAbsolutePath().toString(), FreezeRecord.sha256(manifest)),
                old.prompts(), old.arms(), old.baselineModelsByRoute(), old.ownerApprovalDate(),
                old.recheckEligibleFailureClasses(), old.evidenceMappingSha256(), old.compatibilitySuites(),
                old.costForecastUsdPerDeliveredCase(), old.placementCommitments());
    }
    private static Map<String, String> operator(ScopedClassBReserveFixtures.Fixture f,
            ClassBReserveChainTest.PrimaryChain chain, Path output, boolean recheck) throws Exception {
        Path secret = f.root().resolve("reserve-secret.bin");
        if (!Files.exists(secret)) Files.write(secret, f.tipSecret().raw());
        Map<String, String> props = new HashMap<>();
        props.put("repo", StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath().toString());
        props.put("mode", "class-b-reserve");
        props.put("freeze", f.freeze().toString());
        props.put("freezeSha256", FreezeRecord.sha256(f.freeze()));
        props.put("manifest", f.reserveManifest().toString());
        props.put("secret", secret.toString());
        props.put("packets", output.resolve("packets").toString());
        props.put("armKey", output.resolve("key.jsonl").toString());
        props.put("exportId", "CLASS_B_RESERVE:" + TIP);
        props.put("confirm", "CLASS_B_RESERVE-" + TIP);
        props.put("parameters", f.parameters().toString());
        props.put("mapping", f.mapping().toString());
        props.put("reserveDecisionRecord", chain.decision().toString());
        props.put("primaryPackets", chain.packets().toString());
        props.put("primarySeal", chain.seal().toString());
        props.put("primaryScores", chain.scores().toString());
        props.put("primaryLock", chain.lock().toString());
        props.put("scorer.HUMAN_OWNER", "HUMAN");
        props.put("armLabel." + MINI, "BASELINE");
        props.put("armLabel." + LUNA, "CANDIDATE");
        var sources = f.sources().get(TIP);
        for (int index = 1; index <= 2; index++) {
            var source = sources.get(index == 1 ? MINI : LUNA);
            props.put("receipt." + index, source.receiptFile().toString());
            props.put("delivered." + index, source.delivered().toString());
            if (recheck && source.recheckFile() != null) {
                props.put("recheck." + index, source.recheckFile().toString());
                props.put("recheckDir." + index, source.recheckDirectory().toString());
            }
        }
        return props;
    }
    private static String runOperator(Map<String, String> props) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try { ExportOperator.run(props, new PrintStream(bytes, true, StandardCharsets.UTF_8), Clock.systemUTC()); }
        catch (AssertionError error) { throw new AssertionError(bytes.toString(StandardCharsets.UTF_8), error); }
        return bytes.toString(StandardCharsets.UTF_8);
    }
    private static String refusedOperator(Map<String, String> props) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertThatThrownBy(() -> ExportOperator.run(props,
                new PrintStream(bytes, true, StandardCharsets.UTF_8), Clock.systemUTC()))
                .isInstanceOf(AssertionError.class);
        return bytes.toString(StandardCharsets.UTF_8);
    }
    private static boolean pipelineUsable(ScopedClassBReserveFixtures.Source source,
            String id, String workflow, String hash, boolean recheck) throws Exception {
        var selected = ScopedOutputSelector.select(source.receipt(), source.delivered(),
                recheck ? source.rechecks() : null, recheck ? source.recheckDirectory() : null,
                id, workflow, hash, 1);
        Class<?> frozenType = Class.forName(ResultsPipeline.class.getName() + "$FrozenCase");
        var frozenConstructor = frozenType.getDeclaredConstructor(String.class, String.class, int.class, String.class);
        frozenConstructor.setAccessible(true);
        Object frozen = frozenConstructor.newInstance(workflow, null, 1, hash);
        Class<?> evidenceType = Class.forName(ResultsPipeline.class.getName() + "$ArmEvidence");
        var evidenceConstructor = evidenceType.getDeclaredConstructor(Stage1Receipt.class, Map.class,
                Map.class, RecheckReceipt.class, Path.class);
        evidenceConstructor.setAccessible(true);
        Map<String, Stage1Receipt.CaseRow> rows = new HashMap<>();
        source.receipt().cases().forEach(row -> rows.put(row.id(), row));
        Map<String, DeliveredOutputs.Line> outputs = new HashMap<>();
        DeliveredOutputs.read(source.delivered(), source.receipt()).forEach(line -> outputs.put(line.caseId(), line));
        Object evidence = evidenceConstructor.newInstance(source.receipt(), rows, outputs,
                recheck ? source.rechecks() : null, recheck ? source.recheckDirectory() : null);
        Method method = ResultsPipeline.class.getDeclaredMethod("usableOutput", String.class,
                frozenType, evidenceType);
        method.setAccessible(true);
        assertThat(method.invoke(null, id, frozen, evidence)).isEqualTo(selected != null);
        return selected != null;
    }

    @Test void drawnAndOwnCommitmentSelectOnlyWorkflowAndWriteEmptyArtifact() throws Exception {
        var f = fixture(Map.of());
        Path root = temp.resolve("pass");
        var result = export(f, root, TIP, decision(f, true, false), true);
        assertThat(ids(result)).containsExactlyInAnyOrder(A, B, C);
        assertThat(result.export().armKey()).allSatisfy(row -> assertThat(row.workflow().name()).isEqualTo(TIP));
        assertThat(Files.readString(result.exclusionsFile())).isEmpty();
        assertThat(IntegritySupport.detachedHash(result.exclusionsFile())).isEqualTo(result.exclusionsSha256());
        var packetLines = Files.readAllLines(root.resolve("packets/STUDY_TIP.jsonl"));
        assertThat(packetLines).hasSize(3);
        for (String line : packetLines) {
            var packetFixture = IntegritySupport.JSON.readTree(line).path("fixture");
            assertThat(packetFixture.path("reserve").asBoolean()).isTrue();
            assertThat(packetFixture.path("workflow").asText()).isEqualTo(TIP);
            assertThat(packetFixture.properties().stream().map(Map.Entry::getKey).toList())
                    .containsExactly("workflow", "reserve", "incorrectQuestions");
        }
        assertThat(Files.exists(root.resolve("packets/COLLECTION_COMPANION.jsonl"))).isFalse();
        var sidecar = PlacementSidecar.load(PlacementSidecar.beside(root.resolve("key.jsonl")));
        assertThat(sidecar.exportId()).isEqualTo("CLASS_B_RESERVE:" + TIP);
        assertThat(sidecar.commitment()).isEqualTo(f.tipSecret().commitment());
        Path other = temp.resolve("collection-pass");
        var collectionExport = export(f, other, COLLECTION, decision(f, true, true), true);
        assertThat(ids(collectionExport))
                .containsExactly(ScopedClassBReserveFixtures.COLLECTION_A);
        var collectionFixture = IntegritySupport.JSON.readTree(Files.readString(
                other.resolve("packets/COLLECTION_COMPANION.jsonl"))).path("fixture");
        assertThat(collectionFixture.properties().stream().map(Map.Entry::getKey).toList())
                .containsExactly("workflow", "reserve", "companionContext", "requestedSections");
    }

    @Test void decisionMustBePresentIntactAndDrawnForThisWorkflow() throws Exception {
        var f = fixture(Map.of());
        Path falseRecord = decision(f, false, true);
        Path root = temp.resolve("undrawn");
        assertThatThrownBy(() -> export(f, root, TIP, falseRecord, true))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        assertThat(Files.exists(root)).isFalse();
        assertThatThrownBy(() -> export(f, temp.resolve("no-record"), TIP, null, true))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        Path broken = decision(f, true, false);
        Files.writeString(broken, Files.readString(broken).replace("primaryPairs\":1", "primaryPairs\":2"));
        assertThatThrownBy(() -> export(f, temp.resolve("tampered"), TIP, broken, true))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
    }

    @Test void wrongSecretAndPrimaryManifestRefuseWithoutWriting() throws Exception {
        var f = fixture(Map.of());
        Path record = decision(f, true, false);
        Path root = temp.resolve("wrong-secret");
        assertThatThrownBy(() -> ClassBBlindPacketExport.exportScopedReserve(f.arms(TIP, true), f.labels(TIP),
                root.resolve("packets"), root.resolve("key.jsonl"), f.freeze(), f.reserveManifest(),
                f.primarySecret(), TIP, record)).isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        assertThat(Files.exists(root)).isFalse();
        Path primary = temp.resolve("primary-manifest");
        assertThatThrownBy(() -> ClassBBlindPacketExport.exportScopedReserve(f.arms(TIP, true), f.labels(TIP),
                primary.resolve("packets"), primary.resolve("key.jsonl"), f.freeze(), f.primaryManifest(),
                f.tipSecret(), TIP, record)).isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        assertThat(Files.exists(primary)).isFalse();
    }

    @Test void wrongBaselinesAndArmCountsRefuse() throws Exception {
        var f = fixture(Map.of());
        Path record = decision(f, true, false);
        var good = f.arms(TIP, true);
        var wrong = List.of(f.sources().get("PRIMARY").get(PAID).armSource(false), good.get(1));
        assertThatThrownBy(() -> ClassBBlindPacketExport.selectReserve(
                ClassBBlindPacketExport.indexSources(wrong), Map.of(PAID, ClassBScoreAggregator.Arm.BASELINE,
                        LUNA, ClassBScoreAggregator.Arm.CANDIDATE), FreezeRecord.load(f.freeze()),
                f.reserveManifest(), TIP)).isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        assertThatThrownBy(() -> ClassBBlindPacketExport.selectReserve(
                ClassBBlindPacketExport.indexSources(List.of(good.getFirst())), Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE),
                FreezeRecord.load(f.freeze()), f.reserveManifest(), TIP))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        List<ClassABlindPacketExport.ArmSource> three = new ArrayList<>(good);
        three.add(wrong.getFirst());
        assertThatThrownBy(() -> ClassBBlindPacketExport.selectReserve(
                ClassBBlindPacketExport.indexSources(three), Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE,
                        PAID, ClassBScoreAggregator.Arm.BASELINE, LUNA, ClassBScoreAggregator.Arm.CANDIDATE),
                FreezeRecord.load(f.freeze()), f.reserveManifest(), TIP))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
    }

    @Test void twoCandidateArmsRefuseEvenWhenTheFirstCandidateIsValid() throws Exception {
        var f = fixture(Map.of());
        var good = f.arms(TIP, true);
        Map<String, ClassABlindPacketExport.ArmSource> twoCandidates = new LinkedHashMap<>();
        twoCandidates.put(MINI, good.getFirst());
        twoCandidates.put(LUNA, good.get(1));
        twoCandidates.put("CANDIDATE_EXTRA", good.get(1));
        assertThatThrownBy(() -> ClassBBlindPacketExport.selectReserve(twoCandidates,
                Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE,
                        LUNA, ClassBScoreAggregator.Arm.CANDIDATE,
                        "CANDIDATE_EXTRA", ClassBScoreAggregator.Arm.CANDIDATE),
                FreezeRecord.load(f.freeze()), f.reserveManifest(), TIP))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
    }

    @Test void exclusionsRecordEachMissingArmAndAgreeWithSidecar() throws Exception {
        var f = fixture(Map.of(MINI, Map.of(A, ScopedClassBReserveFixtures.Spec.failed(),
                C, ScopedClassBReserveFixtures.Spec.failed()), LUNA, Map.of(B, ScopedClassBReserveFixtures.Spec.failed(),
                C, ScopedClassBReserveFixtures.Spec.failed())));
        Path root = temp.resolve("all-excluded");
        var result = export(f, root, TIP, decision(f, true, false), true);
        assertThat(result.export().manifest()).isEmpty();
        assertThat(result.excludedArmsByCaseId()).containsEntry(A, new TreeSet<>(Set.of(MINI)))
                .containsEntry(B, new TreeSet<>(Set.of(LUNA)))
                .containsEntry(C, new TreeSet<>(Set.of(MINI, LUNA)));
        assertThat(Files.readString(result.exclusionsFile())).isEqualTo(
                "{\"caseId\":\"" + A + "\",\"reason\":\"MISSING_ARM_OUTPUT\",\"arms\":[\"" + MINI + "\"]}\n"
                + "{\"caseId\":\"" + B + "\",\"reason\":\"MISSING_ARM_OUTPUT\",\"arms\":[\"" + LUNA + "\"]}\n"
                + "{\"caseId\":\"" + C + "\",\"reason\":\"MISSING_ARM_OUTPUT\",\"arms\":[\""
                + MINI + "\",\"" + LUNA + "\"]}\n");
        assertThat(Files.exists(root.resolve("packets"))).isFalse();
        assertThat(Files.exists(root.resolve("key.jsonl"))).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(root.resolve("key.jsonl")))).isFalse();
        assertThat(Files.exists(BlindLeakRules.reportPath(root.resolve("key.jsonl")))).isFalse();
    }

    @Test void partialExclusionsCarryExactArmSetsAndSidecarIds() throws Exception {
        var f = fixture(Map.of(MINI, Map.of(A, ScopedClassBReserveFixtures.Spec.failed()),
                LUNA, Map.of(B, ScopedClassBReserveFixtures.Spec.failed())));
        Path root = temp.resolve("partial");
        var result = export(f, root, TIP, decision(f, true, false), false);
        assertThat(ids(result)).containsExactly(C);
        assertThat(result.excludedArmsByCaseId()).containsEntry(A, new TreeSet<>(Set.of(MINI)))
                .containsEntry(B, new TreeSet<>(Set.of(LUNA)));
        assertThat(Files.readString(result.exclusionsFile())).isEqualTo(
                "{\"caseId\":\"" + A + "\",\"reason\":\"MISSING_ARM_OUTPUT\",\"arms\":[\"" + MINI + "\"]}\n"
                + "{\"caseId\":\"" + B + "\",\"reason\":\"MISSING_ARM_OUTPUT\",\"arms\":[\"" + LUNA + "\"]}\n");
        assertThat(PlacementSidecar.load(PlacementSidecar.beside(root.resolve("key.jsonl"))).excluded())
                .extracting(PlacementSidecar.Excluded::caseId).containsExactly(A, B);
    }

    @Test void reservePairSetMatchesPipelineUsabilityAcrossFailuresAndRechecks() throws Exception {
        List<Map<String, Map<String, ScopedClassBReserveFixtures.Spec>>> scenarios = List.of(
                Map.of(),
                Map.of(MINI, Map.of(A, ScopedClassBReserveFixtures.Spec.failed())),
                Map.of(LUNA, Map.of(B, ScopedClassBReserveFixtures.Spec.failed())),
                Map.of(MINI, Map.of(A, ScopedClassBReserveFixtures.Spec.failed()),
                        LUNA, Map.of(A, ScopedClassBReserveFixtures.Spec.failed())),
                Map.of(LUNA, Map.of(A, ScopedClassBReserveFixtures.Spec.recovered())),
                Map.of(LUNA, Map.of(B, ScopedClassBReserveFixtures.Spec.mixed())),
                Map.of(MINI, Map.of(A, ScopedClassBReserveFixtures.Spec.failed(),
                        C, ScopedClassBReserveFixtures.Spec.failed()),
                        LUNA, Map.of(B, ScopedClassBReserveFixtures.Spec.failed(),
                                C, ScopedClassBReserveFixtures.Spec.failed())),
                Map.of(MINI, Map.of(A, ScopedClassBReserveFixtures.Spec.failed()),
                        LUNA, Map.of(B, ScopedClassBReserveFixtures.Spec.failed())),
                Map.of(LUNA, Map.of(A, ScopedClassBReserveFixtures.Spec.failed(),
                        B, ScopedClassBReserveFixtures.Spec.failed(),
                        C, ScopedClassBReserveFixtures.Spec.failed())));
        for (int index = 0; index < scenarios.size(); index++) {
            var f = fixture(scenarios.get(index));
            for (boolean recheck : List.of(false, true)) {
                Set<String> expected = new HashSet<>();
                for (String id : List.of(A, B, C)) {
                    boolean left = pipelineUsable(f.sources().get(TIP).get(MINI), id, TIP,
                            f.hashes().get(id), recheck);
                    boolean right = pipelineUsable(f.sources().get(TIP).get(LUNA), id, TIP,
                            f.hashes().get(id), recheck);
                    if (left && right) expected.add(id);
                }
                var selected = ClassBBlindPacketExport.selectReserve(
                        ClassBBlindPacketExport.indexSources(f.arms(TIP, recheck)), f.labels(TIP),
                        FreezeRecord.load(f.freeze()), f.reserveManifest(), TIP);
                assertThat(selected.paired().stream().map(ClassBCaseManifest.Case::fixtureId)
                        .collect(java.util.stream.Collectors.toSet()))
                        .as("scenario " + index + " recheck " + recheck).isEqualTo(expected);
            }
        }
    }

    @Test void recheckRecoveryPairsAndNonTextPairedOutputRefuses() throws Exception {
        var f = fixture(Map.of(LUNA, Map.of(A, ScopedClassBReserveFixtures.Spec.recovered())));
        Path record = decision(f, true, false);
        assertThat(ids(export(f, temp.resolve("recovered"), TIP, record, true))).contains(A);
        assertThat(ids(export(f, temp.resolve("unrecovered"), TIP, record, false))).doesNotContain(A);
        var nonText = fixture(Map.of(LUNA, Map.of(A, ScopedClassBReserveFixtures.Spec.content(
                IntegritySupport.JSON.createArrayNode().add("content")))));
        Path nonTextRecord = decision(nonText, true, false);
        assertThatThrownBy(() -> export(nonText, temp.resolve("non-text"), TIP, nonTextRecord, true))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
    }

    @Test void absentWorkflowAndMixedPrimaryRowsRefuseBeforeSelecting() throws Exception {
        var f = fixture(Map.of());
        Path record = decision(f, true, false);
        Path absent = f.root().resolve("absent.jsonl");
        Files.writeString(absent, Files.readAllLines(f.reserveManifest()).getLast() + "\n");
        assertThatThrownBy(() -> ClassBBlindPacketExport.selectReserve(
                ClassBBlindPacketExport.indexSources(f.arms(TIP, true)), f.labels(TIP),
                pinned(FreezeRecord.load(f.freeze()), absent), absent, TIP))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        Path mixed = f.root().resolve("mixed.jsonl");
        Files.writeString(mixed, Files.readString(f.reserveManifest()).replaceFirst("\\\"reserve\\\":true", "\"reserve\":false"));
        assertThatThrownBy(() -> ClassBBlindPacketExport.selectReserve(
                ClassBBlindPacketExport.indexSources(f.arms(TIP, true)), f.labels(TIP),
                pinned(FreezeRecord.load(f.freeze()), mixed), mixed, TIP))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        Path missing = f.root().resolve("missing-workflow.json");
        var original = ReserveDecisionRecord.load(record);
        var decisions = original.decisions().stream().filter(row -> !row.workflow().equals(TIP)).toList();
        IntegritySupport.create(missing, IntegritySupport.JSON.writeValueAsBytes(
                new ReserveDecisionRecord(1, decisions, original.findingsSha256(),
                        original.lockSha256(), original.createdAtUtc())));
        assertThatThrownBy(() -> export(f, temp.resolve("missing-workflow-output"), TIP, missing, true))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
    }

    @Test void missingReceiptRowRefusesAndCandidateCannotBeBaselinePrefixed() throws Exception {
        var f = fixture(Map.of());
        var first = f.arms(TIP, true).getFirst();
        Stage1Receipt receipt = first.receipt();
        var fewer = new Stage1Receipt(receipt.head(), receipt.freezeSha256(), receipt.arm(), receipt.model(),
                receipt.stage(), receipt.startedAt(), receipt.endedAt(), receipt.ledgerRecordCount(),
                receipt.unreconciled(), receipt.caseSetSha256(), receipt.cases().stream()
                        .filter(row -> !row.id().equals(A)).toList(), receipt.triggers(),
                receipt.deliveredOutputsFileSha256());
        var missing = new ClassABlindPacketExport.ArmSource(fewer, first.deliveredOutputs(), null, null);
        var sources = List.of(missing, f.arms(TIP, true).get(1));
        assertThatThrownBy(() -> ClassBBlindPacketExport.selectReserve(
                ClassBBlindPacketExport.indexSources(sources), f.labels(TIP),
                FreezeRecord.load(f.freeze()), f.reserveManifest(), TIP))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("lacks case");
        Map<String, ClassABlindPacketExport.ArmSource> badCandidate = Map.of(MINI, first,
                "BASELINE_EXTRA", f.arms(TIP, true).get(1));
        assertThatThrownBy(() -> ClassBBlindPacketExport.selectReserve(badCandidate,
                Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE,
                        "BASELINE_EXTRA", ClassBScoreAggregator.Arm.CANDIDATE),
                FreezeRecord.load(f.freeze()), f.reserveManifest(), TIP))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
    }

    @Test void operatorChecksPrimaryEvidenceAndParametersBeforeWriting() throws Exception {
        Path base = temp.toRealPath();
        var f = ScopedClassBReserveFixtures.build(base.resolve("operator-evidence"), Map.of());
        var chain = ClassBReserveChainTest.primary(base.resolve("operator-primary"), f);
        Path output = base.resolve("operator-valid");
        Map<String, String> props = operator(f, chain, output, false);
        assertThat(runOperator(props)).contains("class-b-reserve PASS items=", "pairs=3");
        assertThat(Files.isRegularFile(output.resolve("key.jsonl"))).isTrue();
        Path altered = f.root().resolve("decision-altered.json");
        ObjectNode tree = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(chain.decision()));
        tree.put("findingsSha256", "f".repeat(64));
        IntegritySupport.create(altered, IntegritySupport.JSON.writeValueAsBytes(tree));
        assertThat(ReserveDecisionRecord.load(altered).reserveDrawnByWorkflow()).containsEntry(TIP, true);
        Path direct = base.resolve("exporter-only");
        assertThat(export(f, direct, TIP, altered, false).export().manifest()).hasSize(6);
        Map<String, String> tampered = new HashMap<>(props);
        tampered.put("packets", base.resolve("operator-altered/packets").toString());
        tampered.put("armKey", base.resolve("operator-altered/key.jsonl").toString());
        tampered.put("reserveDecisionRecord", altered.toString());
        assertThat(refusedOperator(tampered)).contains("class-b-reserve FAIL ProtocolDeviation export refused")
                .doesNotContain("do not reuse");
        assertThat(Files.exists(base.resolve("operator-altered"))).isFalse();
        Map<String, String> wrongParams = new HashMap<>(props);
        wrongParams.put("packets", base.resolve("operator-params/packets").toString());
        wrongParams.put("armKey", base.resolve("operator-params/key.jsonl").toString());
        Path changedParameters = f.root().resolve("changed-parameters.json");
        Files.writeString(changedParameters, Files.readString(f.parameters()) + " ");
        Files.writeString(IntegritySupport.detached(changedParameters), FreezeRecord.sha256(changedParameters));
        wrongParams.put("parameters", changedParameters.toString());
        assertThat(refusedOperator(wrongParams)).contains("class-b-reserve FAIL InvalidExportOperation export refused")
                .doesNotContain("do not reuse");
        assertThat(Files.exists(base.resolve("operator-params"))).isFalse();
    }

    @Test void operatorRecheckAndZeroPairMessagesPreserveArtifacts() throws Exception {
        Path base = temp.toRealPath();
        var recovered = ScopedClassBReserveFixtures.build(base.resolve("recheck-evidence"),
                Map.of(LUNA, Map.of(A, ScopedClassBReserveFixtures.Spec.recovered())));
        var chain = ClassBReserveChainTest.primary(base.resolve("recheck-primary"), recovered);
        Path with = base.resolve("with-recheck");
        Path without = base.resolve("without-recheck");
        assertThat(runOperator(operator(recovered, chain, with, true))).contains("pairs=3");
        assertThat(runOperator(operator(recovered, chain, without, false))).contains("pairs=2");
        var allFailed = ScopedClassBReserveFixtures.build(base.resolve("zero-evidence"),
                Map.of(LUNA, Map.of(A, ScopedClassBReserveFixtures.Spec.failed(),
                        B, ScopedClassBReserveFixtures.Spec.failed(), C, ScopedClassBReserveFixtures.Spec.failed())));
        var zeroChain = ClassBReserveChainTest.primary(base.resolve("zero-primary"), allFailed);
        Path zero = base.resolve("zero-output");
        assertThat(runOperator(operator(allFailed, zeroChain, zero, false)))
                .contains("class-b-reserve ZERO_PAIR",
                        "record the digest and declare CLASS_B_RESERVE:W at the FRB run");
        assertThat(Files.exists(zero.resolve("packets"))).isFalse();
        assertThat(Files.exists(zero.resolve("key.jsonl"))).isFalse();
        Path artifact = zero.resolve("key.jsonl.exclusions.jsonl");
        assertThat(Files.isRegularFile(artifact)).isTrue();
        assertThat(IntegritySupport.detachedHash(artifact)).isEqualTo(FreezeRecord.sha256(artifact));
    }

    @Test void operatorRefusesBadIdsMissingRecordWrongLockAndThreeReceiptsBeforeExporter() throws Exception {
        Path base = temp.toRealPath();
        var f = ScopedClassBReserveFixtures.build(base.resolve("precheck-evidence"), Map.of());
        var chain = ClassBReserveChainTest.primary(base.resolve("precheck-primary"), f);
        Map<String, String> valid = operator(f, chain, base.resolve("precheck-valid"), false);
        Map<String, String> wrongConfirm = new HashMap<>(valid);
        wrongConfirm.put("confirm", "wrong");
        assertThat(refusedOperator(wrongConfirm))
                .startsWith("class-b-reserve FAIL InvalidExportOperation export refused")
                .doesNotContain("do not reuse");
        assertThat(Files.exists(base.resolve("precheck-valid"))).isFalse();
        List<String> ids = List.of("CLASS_B_RESERVE:", "CLASS_B_RESERVE:study_tip",
                "CLASS_B_RESERVE:" + ScopedClassBReserveFixtures.ASK);
        for (int index = 0; index < ids.size(); index++) {
            Map<String, String> props = new HashMap<>(valid);
            props.put("exportId", ids.get(index));
            props.put("confirm", ids.get(index).replace(':', '-'));
            props.put("packets", base.resolve("bad-id-" + index + "/packets").toString());
            props.put("armKey", base.resolve("bad-id-" + index + "/key.jsonl").toString());
            assertThat(refusedOperator(props)).contains("class-b-reserve FAIL")
                    .doesNotContain("do not reuse");
            assertThat(Files.exists(base.resolve("bad-id-" + index))).isFalse();
        }
        Map<String, String> noRecord = new HashMap<>(valid);
        noRecord.remove("reserveDecisionRecord");
        assertThat(refusedOperator(noRecord)).contains("class-b-reserve FAIL InvalidExportOperation export refused")
                .doesNotContain("do not reuse");
        Map<String, String> three = new HashMap<>(valid);
        three.put("receipt.3", f.sources().get("PRIMARY").get(PAID).receiptFile().toString());
        three.put("delivered.3", f.sources().get("PRIMARY").get(PAID).delivered().toString());
        three.put("armLabel." + PAID, "BASELINE");
        assertThat(refusedOperator(three)).contains("class-b-reserve FAIL InvalidExportOperation export refused")
                .doesNotContain("do not reuse");
        var primarySeal = ArmKeySeal.load(chain.seal());
        Path wrongLock = chain.lock().resolveSibling("wrong-kind-lock.json");
        LockRecord.create(wrongLock, LockRecord.Kind.RESERVE, primarySeal.workflowStems(),
                List.of(chain.scores()), primarySeal, chain.seal(), files -> {}, ArmKeyGateFixtures.LOCKED);
        Map<String, String> wrong = new HashMap<>(valid);
        wrong.put("primaryLock", wrongLock.toString());
        assertThat(refusedOperator(wrong)).contains("class-b-reserve FAIL ProtocolDeviation export refused")
                .doesNotContain("do not reuse");
        assertThat(Files.exists(base.resolve("precheck-valid"))).isFalse();
    }

    @Test void existingArmKeyAloneRefusesReserveBeforeWriting() throws Exception {
        var f = fixture(Map.of());
        Path record = decision(f, true, false);
        Path root = temp.resolve("existing-reserve-key");
        Files.createDirectories(root);
        Path key = root.resolve("key.jsonl");
        byte[] original = "occupied reserve key\n".getBytes(StandardCharsets.UTF_8);
        Files.write(key, original);
        assertThat(Files.exists(PlacementSidecar.beside(key))).isFalse();
        assertThat(Files.exists(root.resolve("key.jsonl.exclusions.jsonl"))).isFalse();
        assertThatThrownBy(() -> export(f, root, TIP, record, true))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessage("Scoped export target already exists");
        assertThat(Files.readAllBytes(key)).isEqualTo(original);
        assertThat(Files.exists(root.resolve("packets"))).isFalse();
        try (var children = Files.list(root)) {
            assertThat(children.toList()).containsExactly(key);
        }
    }

    @Test void reserveManifestMustBePinnedAtItsExactPathAndBytes() throws Exception {
        var f = fixture(Map.of());
        Path record = decision(f, true, false);
        var arms = f.arms(TIP, true);
        var labels = f.labels(TIP);
        Path freeze = f.freeze();
        PlacementSecret secret = f.tipSecret();
        Path copied = f.root().resolve("reserve-copy.jsonl");
        Files.copy(f.reserveManifest(), copied);
        assertThat(ClassBCaseManifest.loadRows(copied)).hasSize(4);
        Path copyOutput = temp.resolve("unpinned-copy-output");
        Path copyPackets = copyOutput.resolve("packets");
        Path copyKey = copyOutput.resolve("key.jsonl");
        assertThatThrownBy(() -> ClassBBlindPacketExport.exportScopedReserve(arms, labels,
                copyPackets, copyKey, freeze, copied, secret, TIP, record))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessage("Scoped export manifest is not pinned by exact path");
        assertThat(Files.exists(copyOutput)).isFalse();

        Files.writeString(f.reserveManifest(), Files.readString(f.reserveManifest())
                .replaceFirst("\\\"reserve\\\":true", "\"reserve\" : true"));
        assertThat(ClassBCaseManifest.loadRows(f.reserveManifest())).hasSize(4);
        Path changedOutput = temp.resolve("changed-manifest-output");
        Path changedPackets = changedOutput.resolve("packets");
        Path changedKey = changedOutput.resolve("key.jsonl");
        Path manifest = f.reserveManifest();
        assertThatThrownBy(() -> ClassBBlindPacketExport.exportScopedReserve(arms, labels,
                changedPackets, changedKey, freeze, manifest, secret, TIP, record))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessage("Scoped export manifest is not pinned by exact path");
        assertThat(Files.exists(changedOutput)).isFalse();
    }

    @Test void selectReserveRejectsInvalidWorkflowBeforeManifestSelection() throws Exception {
        var f = fixture(Map.of());
        var freeze = FreezeRecord.load(f.freeze());
        var sources = ClassBBlindPacketExport.indexSources(f.arms(TIP, true));
        var labels = f.labels(TIP);
        Path manifest = f.reserveManifest();
        assertThatThrownBy(() -> ClassBBlindPacketExport.selectReserve(
                sources, labels, freeze, manifest, "NOT_A_WORKFLOW"))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessage("Scoped reserve export workflow is invalid");
    }

    @Test void operatorRejectsScorerIdsWhosePrefixDisagreesWithKind() throws Exception {
        Path base = temp.toRealPath();
        var f = ScopedClassBReserveFixtures.build(base.resolve("scorer-evidence"), Map.of());
        var chain = ClassBReserveChainTest.primary(base.resolve("scorer-primary"), f);
        for (Map.Entry<String, String> mismatch : Map.of(
                "scorer.HUMAN_X", "MODEL", "scorer.MODEL_X", "HUMAN").entrySet()) {
            Path output = base.resolve("scorer-refused-" + mismatch.getKey());
            Map<String, String> props = operator(f, chain, output, false);
            props.put(mismatch.getKey(), mismatch.getValue());
            assertThat(refusedOperator(props))
                    .startsWith("class-b-reserve FAIL InvalidExportOperation export refused")
                    .doesNotContain("do not reuse");
            assertThat(Files.exists(output)).isFalse();
        }
    }

    @Test void operatorRefusesMissingReserveCommitmentWithItsOwnFailureClass() throws Exception {
        Path base = temp.toRealPath();
        var f = ScopedClassBReserveFixtures.build(base.resolve("commitment-evidence"), Map.of());
        var chain = ClassBReserveChainTest.primary(base.resolve("commitment-primary"), f);
        Path output = base.resolve("commitment-refused");
        Map<String, String> props = operator(f, chain, output, false);
        Path changedFreeze = f.root().resolve("no-reserve-commitment.json");
        ObjectNode freezeTree = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(f.freeze()));
        ((ObjectNode) freezeTree.path("placementCommitments")).remove("CLASS_B_RESERVE:" + TIP);
        Files.writeString(changedFreeze, freezeTree.toString());
        Files.writeString(IntegritySupport.detached(changedFreeze), FreezeRecord.sha256(changedFreeze));
        assertThat(FreezeRecord.load(changedFreeze).placementCommitments())
                .doesNotContainKey("CLASS_B_RESERVE:" + TIP);
        props.put("freeze", changedFreeze.toString());
        props.put("freezeSha256", FreezeRecord.sha256(changedFreeze));
        assertThat(refusedOperator(props))
                .isEqualTo("class-b-reserve FAIL InvalidExportOperation export refused\n");
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void operatorRefusesDisabledFrbWithItsOwnFailureClass() throws Exception {
        Path base = temp.toRealPath();
        var f = ScopedClassBReserveFixtures.build(base.resolve("disabled-frb-evidence"), Map.of());
        var chain = ClassBReserveChainTest.primary(base.resolve("disabled-frb-primary"), f);
        Path output = base.resolve("disabled-frb-refused");
        Map<String, String> props = operator(f, chain, output, false);
        Path parameters = f.root().resolve("without-frb.json");
        ObjectNode parametersTree = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(f.parameters()));
        parametersTree.remove("frb");
        Files.writeString(parameters, parametersTree.toString());
        Files.writeString(IntegritySupport.detached(parameters), FreezeRecord.sha256(parameters));
        assertThat(FrozenGateParameters.load(parameters).frbEnabled).isFalse();
        Path changedFreeze = f.root().resolve("without-frb-freeze.json");
        ObjectNode freezeTree = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(f.freeze()));
        freezeTree.put("parametersSha256", FreezeRecord.sha256(parameters));
        Files.writeString(changedFreeze, freezeTree.toString());
        Files.writeString(IntegritySupport.detached(changedFreeze), FreezeRecord.sha256(changedFreeze));
        props.put("parameters", parameters.toString());
        props.put("freeze", changedFreeze.toString());
        props.put("freezeSha256", FreezeRecord.sha256(changedFreeze));
        assertThat(refusedOperator(props))
                .isEqualTo("class-b-reserve FAIL InvalidExportOperation export refused\n");
        assertThat(Files.exists(output)).isFalse();
    }
}
