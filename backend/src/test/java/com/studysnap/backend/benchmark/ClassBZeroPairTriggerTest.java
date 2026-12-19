package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClassBZeroPairTriggerTest {
    private static final String TIP = "STUDY_TIP";
    private static final String CRITIQUE = "INTERVIEW_CRITIQUE";
    private static final String EXPORT = "CLASS_B_PRIMARY";
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String DECIDED = "2026-11-16T00:02:00Z";
    private static final String PARAMETERS_SOURCE =
            "src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json";
    private static final String MAPPING_SOURCE =
            "src/test/java/com/studysnap/backend/benchmark/evidence-mapping.json";
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    @TempDir Path temp;

    private static void detached(Path file) throws Exception {
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
    }

    @Test void drawnWorkflowVerifiesBesideUndrawnEmptyWorkflow() throws Exception {
        Path parametersFile = temp.resolve("parameters.json");
        ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(Path.of(PARAMETERS_SOURCE)));
        ((ObjectNode) node.get("frb")).set("classBWorkflows",
                IntegritySupport.JSON.valueToTree(List.of(TIP, CRITIQUE)));
        Files.write(parametersFile, IntegritySupport.JSON.writeValueAsBytes(node));
        detached(parametersFile);
        FrozenGateParameters parameters = FrozenGateParameters.load(parametersFile);
        Path mappingFile = temp.resolve("mapping.json");
        Files.copy(Path.of(MAPPING_SOURCE), mappingFile);
        detached(mappingFile);
        EvidenceMapping mapping = EvidenceMapping.load(mappingFile);
        PlacementSecret secret = PlacementSecretTest.fixed();
        FreezeRecord base = PlacementFreezeRecordTest.record(Map.of(EXPORT, secret.commitment()));
        FreezeRecord freeze = new FreezeRecord(base.gitCommit(), base.preregistrationSha256(),
                parameters.sha256, base.manifests(), base.prompts(), base.arms(),
                base.baselineModelsByRoute(), base.ownerApprovalDate(), base.recheckEligibleFailureClasses(),
                mapping.sha256, base.compatibilitySuites(),
                Map.of(TIP, BigDecimal.ONE, CRITIQUE, BigDecimal.ONE), base.placementCommitments());
        ClassBBlindPacketExport.Export exported = BlindReviewFixtures.classB(temp, 1);
        Path key = temp.resolve("arm-key.jsonl");
        var reveal = new PlacementSidecar.Reveal(1, PlacementSidecar.CLASS_B, EXPORT,
                secret.commitment(), secret, "21", ClassBScoreAggregator.Arm.BASELINE.name(),
                ClassBScoreAggregator.Arm.CANDIDATE.name(), List.of(), List.of(), null);
        PlacementSidecar.write(PlacementSidecar.beside(key), reveal, PlacementSidecar.FILE_WRITER);
        Path packets = temp.resolve("packets");
        assertThat(Files.readString(packets.resolve("INTERVIEW_CRITIQUE.jsonl"))).isEmpty();
        var tipFixture = IntegritySupport.JSON.readTree(Files.readString(packets.resolve("STUDY_TIP.jsonl")))
                .path("fixture");
        assertThat(tipFixture.properties().stream().map(Map.Entry::getKey).toList())
                .containsExactly("workflow", "reserve", "incorrectQuestions");
        Path sealFile = temp.resolve("seal.json");
        ArmKeySeal.Seal seal = ArmKeySeal.seal(key, packets, sealFile, ArmKeyGateFixtures.SEALED,
                PlacementSidecar.beside(key));
        Path scoresFile = temp.resolve("findings").resolve("scores.jsonl");
        Files.createDirectories(scoresFile.getParent());
        List<String> scoreRows = new java.util.ArrayList<>();
        for (ClassBScoreAggregator.Key item : exported.armKey()) {
            boolean critical = item.arm() == ClassBScoreAggregator.Arm.CANDIDATE;
            ObjectNode score = IntegritySupport.JSON.createObjectNode();
            score.put("itemId", item.itemId()).put("workflow", item.workflow().name())
                    .put("round", 1).put("scorerId", HUMAN).put("scorerKind", "HUMAN")
                    .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                    .put("noCriticalMisleading", !critical).put("critical", critical)
                    .put("borderline", false).put("adjudication", false);
            if (critical) score.put("reasonCode", "CRITICAL_MISLEADING");
            else score.putNull("reasonCode");
            scoreRows.add(score.toString());
        }
        Files.write(scoresFile, scoreRows);
        Path lockFile = temp.resolve("lock.json");
        LockRecord lock = LockRecord.create(lockFile, LockRecord.Kind.PRIMARY, seal.workflowStems(),
                List.of(scoresFile), seal, sealFile, files -> {}, ArmKeyGateFixtures.LOCKED);
        ClassBScoreFiles.Validated checked = ClassBScoreFiles.validate(scoresFile,
                ReserveDecisionRecord.manifestFromPackets(packets), SCORERS);
        List<ReserveDecisionRecord.WorkflowDecision> decisions = ReserveDecisionRecord.compute(
                packets, checked, mapping, Set.of(TIP, CRITIQUE));
        assertThat(decisions.stream().filter(item -> item.workflow().equals(TIP))
                .findFirst().orElseThrow().reserveDrawn()).isTrue();
        assertThat(decisions).contains(new ReserveDecisionRecord.WorkflowDecision(CRITIQUE, 0, false,
                true, FreezeRecord.sha256(new byte[0])));
        Path decisionFile = temp.resolve("decision.json");
        ReserveDecisionRecord.create(decisionFile, decisions, lock, lockFile, scoresFile, packets,
                sealFile, DECIDED);
        Stage1RunPlan.ReserveTrigger trigger = new Stage1RunPlan.ReserveTrigger(decisionFile,
                packets, sealFile, scoresFile, SCORERS, lockFile, mappingFile);
        assertThat(Stage1RunPlan.verifyFrbReserveTrigger(trigger, freeze, parameters, TIP).decisions())
                .isEqualTo(decisions);
        assertThatThrownBy(() -> Stage1RunPlan.verifyFrbReserveTrigger(trigger, freeze, parameters, CRITIQUE))
                .isExactlyInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessageContaining("not drawn");
        Stage1RunPlan plan = new Stage1RunPlan(new Stage1RunPlan.Config(null, null, null, null,
                Map.of(), CRITIQUE, false, null, null, null, null, trigger));
        var field = Stage1RunPlan.class.getDeclaredField("parameters");
        field.setAccessible(true);
        field.set(plan, parameters);
        var method = Stage1RunPlan.class.getDeclaredMethod("requireTrigger", String.class,
                FreezeRecord.class, boolean.class, List.class);
        method.setAccessible(true);
        assertThatThrownBy(() -> method.invoke(plan, CRITIQUE, freeze, false, List.of()))
                .hasCauseInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasRootCauseMessage("FRB reserve was not drawn for workflow");
    }
}
