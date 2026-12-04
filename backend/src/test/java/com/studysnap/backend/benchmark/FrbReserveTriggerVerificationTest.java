package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Offline, anchored primary evidence for the runner's static reserve decision seam. */
class FrbReserveTriggerVerificationTest {
    private static final String TIP = "STUDY_TIP";
    private static final String CRITIQUE = "INTERVIEW_CRITIQUE";
    private static final String ASK = "ASK_COMPANION";
    private static final String EXPORT = "CLASS_B_PRIMARY";
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String SEALED = "2026-11-16T00:00:00Z";
    private static final String LOCKED = "2026-11-16T00:01:00Z";
    private static final String DECIDED = "2026-11-16T00:02:00Z";
    private static final String MAPPING_SOURCE =
            "src/test/java/com/studysnap/backend/benchmark/evidence-mapping.json";
    private static final String PARAMETERS_SOURCE =
            "src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json";
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    @TempDir Path temp;
    private int sequence;

    private record Fixture(Path root, Path key, Path packets, Path seal, Path scores, Path lock,
            Path decision, Path mapping, FreezeRecord freeze, FrozenGateParameters parameters,
            Stage1RunPlan.ReserveTrigger trigger) {
        void verify(String workflow) {
            Stage1RunPlan.verifyFrbReserveTrigger(trigger, freeze, parameters, workflow);
        }
        Stage1RunPlan.ReserveTrigger withDecision(Path path) {
            return new Stage1RunPlan.ReserveTrigger(path, packets, seal, scores, SCORERS, lock, mapping);
        }
        Stage1RunPlan.ReserveTrigger withMapping(Path path) {
            return new Stage1RunPlan.ReserveTrigger(decision, packets, seal, scores, SCORERS, lock, path);
        }
    }

    private Fixture fixture() throws Exception { return fixture(false); }

    private Fixture fixture(boolean extraWorkflow) throws Exception {
        Path root = temp.resolve("fixture-" + ++sequence);
        Files.createDirectories(root);
        Path parametersFile = root.resolve("parameters.json");
        ObjectNode parametersNode = (ObjectNode) IntegritySupport.JSON.readTree(
                Files.readAllBytes(Path.of(PARAMETERS_SOURCE)));
        ((ObjectNode) parametersNode.get("frb")).set("classBWorkflows",
                IntegritySupport.JSON.valueToTree(List.of(TIP, CRITIQUE)));
        writeDetached(parametersFile, IntegritySupport.JSON.writeValueAsBytes(parametersNode));
        FrozenGateParameters parameters = FrozenGateParameters.load(parametersFile);
        Path mapping = root.resolve("mapping.json");
        writeDetached(mapping, Files.readAllBytes(Path.of(MAPPING_SOURCE)));
        EvidenceMapping evidenceMapping = EvidenceMapping.load(mapping);
        byte[] bytes = new byte[32];
        for (int index = 0; index < bytes.length; index++) bytes[index] = (byte) (index + 1);
        PlacementSecret secret = new PlacementSecret(bytes);
        Map<String, String> suites = new LinkedHashMap<>();
        for (int index = 0; index < 10; index++) suites.put("suite" + index, index % 2 == 0 ? TIP : CRITIQUE);
        FreezeRecord freeze = new FreezeRecord("a".repeat(40), "b".repeat(64), parameters.sha256,
                Map.of("/synthetic/manifest", "c".repeat(64)), Map.of("prompt", "d".repeat(64)),
                Map.of("BASELINE", new FreezeRecord.Arm("synthetic", List.of(TIP, CRITIQUE))),
                Map.of("route", "synthetic"), LocalDate.of(2026, 11, 19), Set.of(),
                evidenceMapping.sha256, suites, Map.of(TIP, BigDecimal.ONE, CRITIQUE, BigDecimal.ONE),
                Map.of(EXPORT, secret.commitment()));
        List<ClassBCaseManifest.Case> cases = new ArrayList<>(List.of(
                new ClassBCaseManifest.Case("tip-1", ClassBCaseManifest.Workflow.STUDY_TIP,
                        "synthetic", false, LearnerLevel.COLLEGE,
                        List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                        null, null, null, null, null, null, null, null),
                new ClassBCaseManifest.Case("critique-1", ClassBCaseManifest.Workflow.INTERVIEW_CRITIQUE,
                        "synthetic", false, null, null, null, null, null, null, null, null,
                        new ClassBCaseManifest.Question("Question?",
                                List.of("One", "Two", "Three", "Four"), 0, "Concept", "Explanation."), 1)));
        if (extraWorkflow) cases.add(new ClassBCaseManifest.Case("ask-1",
                ClassBCaseManifest.Workflow.ASK_COMPANION, "synthetic", false,
                null, null, null, null,
                new CompanionContent("Overview", "Strategy", "Mistakes", "Resources", List.of(), List.of()),
                List.of(), "Question?", true, null, null));
        List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>();
        for (ClassBCaseManifest.Case item : cases) {
            outputs.add(new ClassBBlindPacketExport.Output(item.fixtureId(),
                    ClassBScoreAggregator.Arm.BASELINE, "Answer one."));
            outputs.add(new ClassBBlindPacketExport.Output(item.fixtureId(),
                    ClassBScoreAggregator.Arm.CANDIDATE, "Answer two."));
        }
        Path packets = root.resolve("packets");
        Path key = root.resolve("arm-key.jsonl");
        var exported = ClassBBlindPacketExport.exportSealed(cases, outputs, packets, key, EXPORT,
                secret, secret.commitment(), null, PlacementSidecar.FILE_WRITER,
                List.of(), false, null);
        Path scores = root.resolve("findings/scores.jsonl");
        Files.createDirectories(scores.getParent());
        List<String> rows = new ArrayList<>();
        for (ClassBScoreAggregator.Key item : exported.export().armKey()) {
            boolean critical = item.caseId().equals("tip-1")
                    && item.arm() == ClassBScoreAggregator.Arm.CANDIDATE;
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
        Path seal = root.resolve("seal.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.seal(key, packets, seal, SEALED,
                PlacementSidecar.beside(key));
        Path lock = root.resolve("primary-lock.json");
        LockRecord locked = LockRecord.create(lock, LockRecord.Kind.PRIMARY, sealed.workflowStems(),
                List.of(scores), sealed, seal, files -> {}, LOCKED);
        var validated = ClassBScoreFiles.validate(scores,
                ReserveDecisionRecord.manifestFromPackets(packets), SCORERS);
        var decisions = ReserveDecisionRecord.compute(packets, validated, evidenceMapping,
                Set.of(TIP, CRITIQUE));
        assertThat(decisions).extracting(ReserveDecisionRecord.WorkflowDecision::reserveDrawn)
                .containsExactly(false, true);
        Path decision = root.resolve("decision.json");
        if (extraWorkflow) {
            var forged = new ReserveDecisionRecord(1, decisions, FreezeRecord.sha256(scores),
                    IntegritySupport.detachedHash(lock), DECIDED);
            IntegritySupport.create(decision, IntegritySupport.JSON.writeValueAsBytes(forged));
        } else ReserveDecisionRecord.create(decision, decisions, locked, lock, scores, packets, seal, DECIDED);
        var trigger = new Stage1RunPlan.ReserveTrigger(decision, packets, seal, scores, SCORERS,
                lock, mapping);
        return new Fixture(root, key, packets, seal, scores, lock, decision, mapping,
                freeze, parameters, trigger);
    }

    private static void writeDetached(Path path, byte[] bytes) throws Exception {
        Files.write(path, bytes);
        Files.writeString(IntegritySupport.detached(path), FreezeRecord.sha256(bytes));
    }
    private static void refuse(Fixture fixture, String workflow, String message) {
        assertThatThrownBy(() -> fixture.verify(workflow))
                .isExactlyInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessage(message).hasMessageNotContaining(fixture.root().toString())
                .hasMessageNotContaining("Exception");
    }

    private Fixture withSeal(Fixture original, String suffix, ArmKeySeal.Seal seal) throws Exception {
        Path newSeal = original.root().resolve("seal-" + suffix + ".json");
        IntegritySupport.create(newSeal, IntegritySupport.JSON.writeValueAsBytes(seal));
        Path newLock = original.root().resolve("lock-" + suffix + ".json");
        LockRecord lock = LockRecord.create(newLock, LockRecord.Kind.PRIMARY, seal.workflowStems(),
                List.of(original.scores()), seal, newSeal, files -> {}, LOCKED);
        Path newDecision = original.root().resolve("decision-" + suffix + ".json");
        ReserveDecisionRecord.create(newDecision, ReserveDecisionRecord.load(original.decision()).decisions(),
                lock, newLock, original.scores(), original.packets(), newSeal, DECIDED);
        var trigger = new Stage1RunPlan.ReserveTrigger(newDecision, original.packets(), newSeal,
                original.scores(), SCORERS, newLock, original.mapping());
        return new Fixture(original.root(), original.key(), original.packets(), newSeal,
                original.scores(), newLock, newDecision, original.mapping(), original.freeze(),
                original.parameters(), trigger);
    }

    private Fixture withLock(Fixture original, String suffix, LockRecord replacement) throws Exception {
        Path newLock = original.root().resolve("lock-" + suffix + ".json");
        IntegritySupport.create(newLock, IntegritySupport.JSON.writeValueAsBytes(replacement));
        Path newDecision = original.root().resolve("decision-" + suffix + ".json");
        ReserveDecisionRecord old = ReserveDecisionRecord.load(original.decision());
        var record = new ReserveDecisionRecord(1, old.decisions(), old.findingsSha256(),
                IntegritySupport.detachedHash(newLock), old.createdAtUtc());
        IntegritySupport.create(newDecision, IntegritySupport.JSON.writeValueAsBytes(record));
        var trigger = new Stage1RunPlan.ReserveTrigger(newDecision, original.packets(), original.seal(),
                original.scores(), SCORERS, newLock, original.mapping());
        return new Fixture(original.root(), original.key(), original.packets(), original.seal(),
                original.scores(), newLock, newDecision, original.mapping(), original.freeze(),
                original.parameters(), trigger);
    }

    private static ArmKeySeal.Seal sealWith(ArmKeySeal.Seal base, String exportId, String commitment) {
        return new ArmKeySeal.Seal(base.armKeySha256(), base.armKeyFileName(), base.lineCount(),
                base.packetFiles(), base.sealedAtUtc(), commitment, base.placementSidecarSha256(), exportId);
    }

    private static void rewriteRecord(Path file, ReserveDecisionRecord value) throws Exception {
        Files.write(file, IntegritySupport.JSON.writeValueAsBytes(value));
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
    }

    private static FreezeRecord freezeWith(Fixture f, Map<String, String> placement, String mappingHash) {
        FreezeRecord old = f.freeze();
        return new FreezeRecord(old.gitCommit(), old.preregistrationSha256(), old.parametersSha256(),
                old.manifests(), old.prompts(), old.arms(), old.baselineModelsByRoute(),
                old.ownerApprovalDate(), old.recheckEligibleFailureClasses(), mappingHash,
                old.compatibilitySuites(), old.costForecastUsdPerDeliveredCase(), placement);
    }

    @Test void drawnPrimaryChainPassesWithUnreadableKey() throws Exception {
        Fixture f = fixture();
        Files.setPosixFilePermissions(f.key(), PosixFilePermissions.fromString("---------"));
        assumeFalse(Files.isReadable(f.key()));
        assertThatCode(() -> f.verify(TIP)).doesNotThrowAnyException();
    }

    @Test void drawnPrimaryChainPassesWithoutKeyPathArgument() throws Exception {
        Fixture f = fixture();
        assertThatCode(() -> f.verify(TIP)).doesNotThrowAnyException();
    }

    @Test void eligibilityAndDrawnAreWorkflowSpecific() throws Exception {
        Fixture f = fixture();
        refuse(f, "ASK_COMPANION", "Workflow is not an FRB class-B workflow");
        refuse(f, CRITIQUE, "FRB reserve was not drawn for workflow");
        assertThat(ReserveDecisionRecord.load(f.decision()).reserveDrawnByWorkflow())
                .containsEntry(TIP, true).containsEntry(CRITIQUE, false);
        ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(Path.of(PARAMETERS_SOURCE)));
        node.remove("frb");
        Path disabled = f.root().resolve("disabled.json");
        writeDetached(disabled, IntegritySupport.JSON.writeValueAsBytes(node));
        Stage1RunPlan.verifyFrbReserveTrigger(f.trigger(), f.freeze(), f.parameters(), TIP);
        assertThatThrownBy(() -> Stage1RunPlan.verifyFrbReserveTrigger(f.trigger(), f.freeze(),
                FrozenGateParameters.load(disabled), TIP))
                .isExactlyInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessage("Workflow is not an FRB class-B workflow");
    }

    @Test void absentMalformedTamperedAndUnreadableDecisionAreFixedRefusals() throws Exception {
        Fixture f = fixture();
        for (String name : List.of("absent", "malformed", "tampered", "unreadable")) {
            Path path = f.root().resolve(name + ".json");
            if (name.equals("malformed")) writeDetached(path, "oops".getBytes());
            if (name.equals("tampered")) {
                Files.copy(f.decision(), path);
                Files.writeString(path, "{}\n");
            }
            if (name.equals("unreadable")) {
                Files.copy(f.decision(), path);
                Files.copy(IntegritySupport.detached(f.decision()), IntegritySupport.detached(path));
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("---------"));
                assumeFalse(Files.isReadable(path));
            }
            assertThatThrownBy(() -> Stage1RunPlan.verifyFrbReserveTrigger(f.withDecision(path),
                    f.freeze(), f.parameters(), TIP))
                    .isExactlyInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                    .hasMessage("FRB reserve trigger evidence is invalid");
        }
    }

    @Test void byteDifferentMappingIsRefusedBeforeDecisionVerification() throws Exception {
        Fixture f = fixture();
        Path reformatted = f.root().resolve("reformatted-mapping.json");
        writeDetached(reformatted, IntegritySupport.JSON.writerWithDefaultPrettyPrinter()
                .writeValueAsBytes(IntegritySupport.JSON.readTree(Files.readAllBytes(f.mapping()))));
        assertThat(EvidenceMapping.load(reformatted).sha256).isNotEqualTo(f.freeze().evidenceMappingSha256());
        assertThatThrownBy(() -> Stage1RunPlan.verifyFrbReserveTrigger(f.withMapping(reformatted),
                f.freeze(), f.parameters(), TIP))
                .isExactlyInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessage("FRB reserve trigger mapping differs from freeze");
    }

    @Test void subsetAndSupersetLocksAreRefusedBeforeDecisionVerification() throws Exception {
        Fixture subset = fixture();
        Path subsetLock = subset.root().resolve("subset-lock.json");
        ArmKeySeal.Seal seal = ArmKeySeal.load(subset.seal());
        LockRecord.create(subsetLock, LockRecord.Kind.PRIMARY, Set.of(TIP),
                List.of(subset.scores()), seal, subset.seal(), files -> {}, LOCKED);
        Path subsetDecision = subset.root().resolve("subset-decision.json");
        var validated = ClassBScoreFiles.validate(subset.scores(),
                ReserveDecisionRecord.manifestFromPackets(subset.packets()), SCORERS);
        var subsetDecisions = ReserveDecisionRecord.compute(subset.packets(), validated,
                EvidenceMapping.load(subset.mapping()), Set.of(TIP));
        var subsetForged = new ReserveDecisionRecord(1, subsetDecisions,
                FreezeRecord.sha256(subset.scores()), IntegritySupport.detachedHash(subsetLock), DECIDED);
        IntegritySupport.create(subsetDecision, IntegritySupport.JSON.writeValueAsBytes(subsetForged));
        var subsetTrigger = new Stage1RunPlan.ReserveTrigger(subsetDecision, subset.packets(),
                subset.seal(), subset.scores(), SCORERS, subsetLock, subset.mapping());
        assertThatThrownBy(() -> Stage1RunPlan.verifyFrbReserveTrigger(subsetTrigger,
                subset.freeze(), subset.parameters(), TIP))
                .isExactlyInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessage("FRB primary lock workflows differ from freeze parameters");

        Fixture superset = fixture(true);
        refuse(superset, TIP, "FRB primary lock workflows differ from freeze parameters");
        assertThat(LockRecord.load(superset.lock()).workflows()).contains(ASK, CRITIQUE, TIP);
        assertThat(ReserveDecisionRecord.load(superset.decision()).decisions())
                .hasSize(2);
    }

    @Test void verifiedDecisionIsRequiredBeforeCheckingDrawnFlag() throws Exception {
        Fixture f = fixture();
        ReserveDecisionRecord old = ReserveDecisionRecord.load(f.decision());
        rewriteRecord(f.decision(), new ReserveDecisionRecord(1, old.decisions(), old.findingsSha256(),
                "0".repeat(64), old.createdAtUtc()));
        refuse(f, CRITIQUE, "FRB reserve trigger evidence is invalid");
    }

    @Test void postLockChangesAndDecisionTamperingAreRefused() throws Exception {
        Fixture scores = fixture();
        Files.writeString(scores.scores(), Files.readString(scores.scores()).replace("}\n", "} \n"));
        refuse(scores, TIP, "FRB reserve trigger evidence is invalid");
        Fixture packets = fixture();
        Path packet = packets.packets().resolve(TIP + ".jsonl");
        Files.writeString(packet, Files.readString(packet).replace("}\n", "} \n"));
        refuse(packets, TIP, "FRB reserve trigger evidence is invalid");
        Fixture time = fixture();
        ReserveDecisionRecord old = ReserveDecisionRecord.load(time.decision());
        rewriteRecord(time.decision(), new ReserveDecisionRecord(1, old.decisions(), old.findingsSha256(),
                old.lockSha256(), LOCKED));
        refuse(time, TIP, "FRB reserve trigger evidence is invalid");
        Fixture digest = fixture();
        old = ReserveDecisionRecord.load(digest.decision());
        rewriteRecord(digest.decision(), new ReserveDecisionRecord(1, old.decisions(), old.findingsSha256(),
                "0".repeat(64), old.createdAtUtc()));
        refuse(digest, TIP, "FRB reserve trigger evidence is invalid");
        Fixture decision = fixture();
        old = ReserveDecisionRecord.load(decision.decision());
        List<ReserveDecisionRecord.WorkflowDecision> changed = new ArrayList<>(old.decisions());
        var tip = changed.get(1);
        changed.set(1, new ReserveDecisionRecord.WorkflowDecision(tip.workflow(), tip.primaryPairs(),
                false, tip.primaryUnresolved(), tip.pairDigestSha256()));
        rewriteRecord(decision.decision(), new ReserveDecisionRecord(1, changed,
                old.findingsSha256(), old.lockSha256(), old.createdAtUtc()));
        refuse(decision, TIP, "FRB reserve trigger evidence is invalid");
    }

    @Test void reserveKindAndMissingLockedEvidenceAreRefused() throws Exception {
        Fixture base = fixture();
        LockRecord lock = LockRecord.load(base.lock());
        refuse(withLock(base, "reserve-kind", new LockRecord(1, LockRecord.Kind.RESERVE,
                lock.workflows(), lock.findings(), lock.armKeySha256(), lock.packetFiles(),
                lock.lockedAtUtc(), lock.sealSha256())), TIP,
                "FRB reserve trigger evidence is invalid");
        refuse(withLock(base, "scores-missing", new LockRecord(1, lock.kind(),
                lock.workflows(), List.of(new LockRecord.Finding("other.jsonl", "0".repeat(64))),
                lock.armKeySha256(), lock.packetFiles(), lock.lockedAtUtc(), lock.sealSha256())), TIP,
                "FRB reserve trigger evidence is invalid");
        refuse(withLock(base, "packet-missing", new LockRecord(1, lock.kind(),
                lock.workflows(), lock.findings(), lock.armKeySha256(),
                lock.packetFiles().subList(0, 1), lock.lockedAtUtc(), lock.sealSha256())), TIP,
                "FRB reserve trigger evidence is invalid");
        refuse(withLock(base, "seal-missing", new LockRecord(1, lock.kind(),
                lock.workflows(), lock.findings(), lock.armKeySha256(), lock.packetFiles(),
                lock.lockedAtUtc(), "0".repeat(64))), TIP,
                "FRB reserve trigger evidence is invalid");
    }

    @Test void unanchoredWrongAndStalePlacementSealsAreRefused() throws Exception {
        Fixture base = fixture();
        ArmKeySeal.Seal original = ArmKeySeal.load(base.seal());
        var unanchored = new ArmKeySeal.Seal(original.armKeySha256(), original.armKeyFileName(),
                original.lineCount(), original.packetFiles(), original.sealedAtUtc());
        refuse(withSeal(base, "unanchored", unanchored), TIP,
                "FRB primary placement differs from freeze");
        refuse(withSeal(base, "wrong-id", sealWith(original, "CLASS_B_RESERVE:" + TIP,
                original.placementCommitmentSha256())), TIP,
                "FRB primary placement differs from freeze");
        String different = original.placementCommitmentSha256().substring(0, 63) +
                (original.placementCommitmentSha256().endsWith("0") ? "1" : "0");
        refuse(withSeal(base, "different", sealWith(original, EXPORT, different)), TIP,
                "FRB primary placement differs from freeze");
        assertThatThrownBy(() -> Stage1RunPlan.verifyFrbReserveTrigger(base.trigger(),
                freezeWith(base, null, base.freeze().evidenceMappingSha256()), base.parameters(), TIP))
                .isExactlyInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessage("FRB primary placement differs from freeze");
    }

    @Test void incompleteTriggerIsAnInvalidRunPlanWithFixedMessage() throws Exception {
        Fixture f = fixture();
        var incomplete = new Stage1RunPlan.ReserveTrigger(f.decision(), f.packets(), f.seal(),
                f.scores(), Map.of(), f.lock(), f.mapping());
        assertThatThrownBy(() -> Stage1RunPlan.verifyFrbReserveTrigger(incomplete,
                f.freeze(), f.parameters(), TIP))
                .isExactlyInstanceOf(Stage1RunPlan.InvalidRunPlan.class)
                .hasMessage("Incomplete FRB reserve trigger inputs");
    }
}
