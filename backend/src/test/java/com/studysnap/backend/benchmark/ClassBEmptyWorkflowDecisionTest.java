package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClassBEmptyWorkflowDecisionTest {
    private static final String TIP = "STUDY_TIP";
    private static final String ASK = "ASK_COMPANION";
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String DECIDED = "2026-11-16T00:02:00Z";
    private static final String EMPTY_ID = "ask-0";
    private static final String PAIRED_ID = "case-0";
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    @TempDir Path temp;

    private record Setup(Path packets, Path seal, Path scores, Path lockFile, LockRecord lock,
                         ClassBScoreFiles.Validated scoresChecked,
                         List<ReserveDecisionRecord.WorkflowDecision> decisions) {}

    private Setup setup() throws Exception {
        ClassBBlindPacketExport.Export exported = BlindReviewFixtures.classB(temp, 1);
        Path packets = temp.resolve("packets");
        Path scores = temp.resolve("findings").resolve("scores.jsonl");
        Files.createDirectories(scores.getParent());
        for (ClassBScoreFiles.BlindItem item : exported.manifest()) {
            ObjectNode row = IntegritySupport.JSON.createObjectNode();
            row.put("itemId", item.itemId()).put("workflow", item.workflow().name())
                    .put("round", 1).put("scorerId", HUMAN).put("scorerKind", "HUMAN")
                    .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                    .put("noCriticalMisleading", true).put("critical", false)
                    .put("borderline", false).put("adjudication", false).putNull("reasonCode");
            Files.writeString(scores, row + "\n", StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        }
        ClassBScoreFiles.Validated checked = ClassBScoreFiles.validate(scores,
                ReserveDecisionRecord.manifestFromPackets(packets), SCORERS);
        Path seal = temp.resolve("seal.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.seal(temp.resolve("arm-key.jsonl"), packets, seal,
                ArmKeyGateFixtures.SEALED);
        Path lockFile = temp.resolve("lock.json");
        LockRecord lock = LockRecord.create(lockFile, LockRecord.Kind.PRIMARY, Set.of(TIP),
                List.of(scores), sealed, seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        List<ReserveDecisionRecord.WorkflowDecision> decisions = ReserveDecisionRecord.compute(packets,
                checked, ClassAScoreSchemaV2Test.MAPPING, Set.of(TIP, ASK));
        return new Setup(packets, seal, scores, lockFile, lock, checked, decisions);
    }

    private ReserveDecisionRecord create(Setup setup, String name,
            List<ReserveDecisionRecord.WorkflowDecision> decisions) {
        return ReserveDecisionRecord.create(temp.resolve(name), decisions, setup.lock(), setup.lockFile(),
                setup.scores(), setup.packets(), setup.seal(), DECIDED);
    }

    @Test void emptyRowUsesEmptyDigestAndRoundTripsWithSubsetLock() throws Exception {
        Setup setup = setup();
        String emptyDigest = FreezeRecord.sha256(new byte[0]);
        assertThat(setup.decisions()).contains(new ReserveDecisionRecord.WorkflowDecision(
                ASK, 0, false, true, emptyDigest));
        assertThat(setup.decisions().stream().filter(item -> item.primaryPairs() > 0)
                .map(ReserveDecisionRecord.WorkflowDecision::workflow).toList()).containsExactly(TIP);
        assertThat(ReserveDecisionRecord.compute(setup.packets(), setup.scoresChecked(),
                ClassAScoreSchemaV2Test.MAPPING, Set.of(TIP))).containsExactly(
                        setup.decisions().stream().filter(item -> item.workflow().equals(TIP)).findFirst().orElseThrow());
        ReserveDecisionRecord created = create(setup, "decision.json", setup.decisions());
        assertThat(ReserveDecisionRecord.load(temp.resolve("decision.json"))).isEqualTo(created);
        ReserveDecisionRecord.verify(created, setup.packets(), setup.seal(), setup.scoresChecked(),
                ClassAScoreSchemaV2Test.MAPPING, Set.of(TIP, ASK), setup.scores(), setup.lock(), setup.lockFile());
    }

    @Test void zeroRowMustStayUnresolvedAndUndrawnAndNegativeCountRefuses() throws Exception {
        Setup setup = setup();
        ReserveDecisionRecord.WorkflowDecision zero = setup.decisions().stream()
                .filter(item -> item.workflow().equals(ASK)).findFirst().orElseThrow();
        for (ReserveDecisionRecord.WorkflowDecision changed : List.of(
                new ReserveDecisionRecord.WorkflowDecision(ASK, 0, true, true, zero.pairDigestSha256()),
                new ReserveDecisionRecord.WorkflowDecision(ASK, 0, false, false, zero.pairDigestSha256()),
                new ReserveDecisionRecord.WorkflowDecision(ASK, -1, false, true, zero.pairDigestSha256()))) {
            List<ReserveDecisionRecord.WorkflowDecision> rows = List.of(changed,
                    setup.decisions().stream().filter(item -> item.workflow().equals(TIP)).findFirst().orElseThrow());
            assertThatThrownBy(() -> create(setup, "invalid-" + changed.primaryPairs() + "-"
                    + changed.reserveDrawn() + "-" + changed.primaryUnresolved() + ".json", rows))
                    .isExactlyInstanceOf(InvalidReserveRecord.class);
        }
        ReserveDecisionRecord good = create(setup, "decision.json", setup.decisions());
        ObjectNode root = (ObjectNode) IntegritySupport.JSON.valueToTree(good);
        ((ObjectNode) root.path("decisions").get(0)).put("primaryPairs", -1);
        Path malformed = temp.resolve("negative.json");
        Files.writeString(malformed, root.toString());
        Files.writeString(IntegritySupport.detached(malformed), FreezeRecord.sha256(malformed));
        assertThatThrownBy(() -> ReserveDecisionRecord.load(malformed))
                .isExactlyInstanceOf(InvalidReserveRecord.class);
        for (String field : List.of("reserveDrawn", "primaryUnresolved")) {
            ObjectNode bad = (ObjectNode) IntegritySupport.JSON.valueToTree(good);
            ObjectNode row = (ObjectNode) bad.path("decisions").get(0);
            row.put(field, field.equals("reserveDrawn"));
            Path file = temp.resolve(field + ".json");
            Files.writeString(file, bad.toString());
            Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
            assertThatThrownBy(() -> ReserveDecisionRecord.load(file))
                    .isExactlyInstanceOf(InvalidReserveRecord.class);
        }
    }

    @Test void positiveDecisionWithoutItsLockWorkflowRefuses() throws Exception {
        Setup setup = setup();
        ReserveDecisionRecord.WorkflowDecision empty = setup.decisions().stream()
                .filter(item -> item.workflow().equals(ASK)).findFirst().orElseThrow();
        ReserveDecisionRecord.WorkflowDecision claimedPair = new ReserveDecisionRecord.WorkflowDecision(
                ASK, 1, false, false, empty.pairDigestSha256());
        List<ReserveDecisionRecord.WorkflowDecision> changed = List.of(claimedPair,
                setup.decisions().stream().filter(item -> item.workflow().equals(TIP)).findFirst().orElseThrow());
        assertThatThrownBy(() -> create(setup, "unlocked-positive.json", changed))
                .isExactlyInstanceOf(InvalidReserveRecord.class)
                .hasMessageContaining("Decision workflows differ from primary lock");
    }

    @Test void emptyWorkflowNeverAwaitsOrAcceptsReserve() throws Exception {
        Setup setup = setup();
        ReserveDecisionRecord record = create(setup, "decision.json", setup.decisions());
        AdjudicatedFacts fact = new AdjudicatedFacts(1, 0, 0, 0, 0, 0, 0, 0, null);
        AdjudicatedLoaded primary = new AdjudicatedLoaded(Map.of(PAIRED_ID + "\0A", fact,
                PAIRED_ID + "\0B", fact), Set.of(EMPTY_ID), Map.of(PAIRED_ID, 1, EMPTY_ID, 1),
                Map.of(EMPTY_ID, PlacementSidecar.MISSING_ARM_OUTPUT));
        FrbEvidenceBundle bundle = FrbEvidenceBundle.assemble(List.of(), primary, List.of(), Set.of(),
                Set.of(PAIRED_ID, EMPTY_ID), record, Set.of(TIP, ASK));
        assertThat(bundle.workflowsAwaitingReserve()).isEmpty();
        assertThat(bundle.reserveDrawnByWorkflow()).containsEntry(ASK, false);
        FrbEvidenceBundle.ReservePart extra = new FrbEvidenceBundle.ReservePart(ASK, primary,
                Set.of(PAIRED_ID, EMPTY_ID));
        assertThatThrownBy(() -> FrbEvidenceBundle.assemble(List.of(), primary, List.of(extra), Set.of(),
                Set.of(PAIRED_ID, EMPTY_ID), record, Set.of(TIP, ASK)))
                .isExactlyInstanceOf(InvalidEvidence.class).hasMessageContaining("Undrawn");
    }

    @Test void excludedPeerLeavesPairedDecisionUnchanged() throws Exception {
        byte[] bytes = new byte[32];
        java.util.Arrays.fill(bytes, (byte) 7);
        PlacementSecret secret = new PlacementSecret(bytes);
        ClassBCaseManifest.Case kept = tipCase(PAIRED_ID);
        ClassBCaseManifest.Case omitted = tipCase("case-1");
        List<ClassBBlindPacketExport.Output> outputs = List.of(
                new ClassBBlindPacketExport.Output(PAIRED_ID, ClassBScoreAggregator.Arm.BASELINE, "Answer one."),
                new ClassBBlindPacketExport.Output(PAIRED_ID, ClassBScoreAggregator.Arm.CANDIDATE, "Answer two."));
        Path pairedRoot = temp.resolve("paired-only");
        Path omittedRoot = temp.resolve("one-excluded");
        var paired = ClassBBlindPacketExport.exportSealed(List.of(kept), outputs,
                pairedRoot.resolve("packets"), pairedRoot.resolve("key.jsonl"), "CLASS_B_PRIMARY",
                secret, secret.commitment(), null, PlacementSidecar.FILE_WRITER,
                List.of(), true, new java.util.TreeMap<>());
        java.util.SortedMap<String, java.util.SortedSet<String>> arms = new java.util.TreeMap<>();
        arms.put(omitted.fixtureId(), new java.util.TreeSet<>(Set.of("NEW_ARM")));
        var partial = ClassBBlindPacketExport.exportSealed(List.of(kept), outputs,
                omittedRoot.resolve("packets"), omittedRoot.resolve("key.jsonl"), "CLASS_B_PRIMARY",
                secret, secret.commitment(), null, PlacementSidecar.FILE_WRITER,
                List.of(new PlacementSidecar.Excluded(omitted.fixtureId(), PlacementSidecar.MISSING_ARM_OUTPUT)),
                true, arms);
        assertThat(Files.readString(partial.exclusionsFileOrNull())).contains(omitted.fixtureId());
        assertThat(decisionFor(pairedRoot, paired.export())).isEqualTo(decisionFor(omittedRoot, partial.export()));
    }

    private static ClassBCaseManifest.Case tipCase(String id) {
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP,
                "synthetic", false, LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null);
    }

    private static ReserveDecisionRecord.WorkflowDecision decisionFor(Path root,
            ClassBBlindPacketExport.Export export) throws Exception {
        Path scores = root.resolve("scores.jsonl");
        List<String> rows = new java.util.ArrayList<>();
        for (ClassBScoreFiles.BlindItem item : export.manifest()) {
            ObjectNode row = IntegritySupport.JSON.createObjectNode();
            row.put("itemId", item.itemId()).put("workflow", TIP)
                    .put("round", 1).put("scorerId", HUMAN).put("scorerKind", "HUMAN")
                    .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                    .put("noCriticalMisleading", true).put("critical", false)
                    .put("borderline", false).put("adjudication", false).putNull("reasonCode");
            rows.add(row.toString());
        }
        Files.write(scores, rows);
        ClassBScoreFiles.Validated checked = ClassBScoreFiles.validate(scores,
                ReserveDecisionRecord.manifestFromPackets(root.resolve("packets")), SCORERS);
        return ReserveDecisionRecord.compute(root.resolve("packets"), checked,
                ClassAScoreSchemaV2Test.MAPPING, Set.of(TIP)).getFirst();
    }
}
