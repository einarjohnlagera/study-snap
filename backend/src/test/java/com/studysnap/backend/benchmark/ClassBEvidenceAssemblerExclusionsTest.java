package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.assertj.core.api.Assertions.assertThat;

/** Exercises both exclusions handoffs through the file-backed assembler, rather than the converter alone. */
class ClassBEvidenceAssemblerExclusionsTest {
    private static final String WORKFLOW = "STUDY_TIP";
    private static final String PRIMARY_EXCLUDED = "primary-excluded";
    private static final String RESERVE_EXCLUDED = "reserve-0";
    private static final String REASON = PlacementSidecar.MISSING_ARM_OUTPUT;
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String OPENED = "2026-11-16T00:07:00Z";
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    @TempDir Path temp;

    private record ExportFiles(ClassBExport source, Path seal, Path lock) {}

    @Test void fileBackedPrimaryAndDrawnReserveCarryTheirOwnExclusions() throws Exception {
        FrbPipelineTest pipeline = new FrbPipelineTest();
        pipeline.temp = temp;
        FrbPipelineTest.Fixture fixture = pipeline.fixture(true, 0);
        ResultsPipeline.FrbRunInput run = fixture.run();
        Path primaryManifest = run.manifests().get("classB.primary");
        Files.writeString(primaryManifest, Files.readString(primaryManifest)
                + "{\"fixtureId\":\"" + PRIMARY_EXCLUDED + "\",\"workflow\":\"" + WORKFLOW + "\"}\n");
        ObjectNode freeze = (ObjectNode) IntegritySupport.JSON.readTree(run.freeze().toFile());
        ((ObjectNode) freeze.get("manifests")).put(primaryManifest.toAbsolutePath().toString(),
                FreezeRecord.sha256(primaryManifest));
        Files.writeString(run.freeze(), freeze.toString());
        resign(run.freeze());
        // Keep the fixture's frozen input faithful to the pinned primary manifest.
        assertThat(FreezeRecord.load(run.freeze()).manifests())
                .containsEntry(primaryManifest.toAbsolutePath().toString(), FreezeRecord.sha256(primaryManifest));

        ExportFiles primary = export(temp.resolve("excluded-primary"), false, List.of("tip"),
                PRIMARY_EXCLUDED, true);
        ClassBScoreFiles.Validated scores = ClassBScoreFiles.validate(primary.source().scoresFile(),
                ReserveDecisionRecord.manifestFromPackets(primary.source().packetDirectory()), SCORERS);
        var decisions = ReserveDecisionRecord.compute(primary.source().packetDirectory(), scores,
                EvidenceMapping.load(run.mapping()), Set.of(WORKFLOW));
        assertThat(decisions).singleElement().satisfies(decision -> assertThat(decision.reserveDrawn()).isTrue());
        Path decisionFile = temp.resolve("excluded-primary-decision.json");
        ReserveDecisionRecord.create(decisionFile, decisions, LockRecord.load(primary.lock()), primary.lock(),
                primary.source().scoresFile(), primary.source().packetDirectory(), primary.seal(),
                "2026-11-16T00:02:00Z");

        List<String> reserveIds = new ArrayList<>();
        for (int index = 1; index < 30; index++) reserveIds.add("reserve-" + index);
        ExportFiles reserve = export(temp.resolve("excluded-reserve"), true, reserveIds,
                RESERVE_EXCLUDED, false);
        ClassBSources sources = new ClassBSources(run.freeze(), run.parameters(), run.mapping(),
                run.candidate().receipt(), run.manifests(), primary.source(),
                Map.of(WORKFLOW, reserve.source()), decisionFile, primary.seal(), primary.lock());

        ClassBAssembly assembled = assertDoesNotThrow(() -> ClassBEvidenceAssembler.assemble(sources));
        assertThat(assembled.primary().excludedCaseIds()).containsExactly(PRIMARY_EXCLUDED);
        assertThat(assembled.primary().excludedReasons()).containsExactlyInAnyOrderEntriesOf(
                Map.of(PRIMARY_EXCLUDED, REASON));
        assertThat(assembled.primary().byCaseArm().keySet()).noneMatch(key -> key.startsWith(PRIMARY_EXCLUDED + "\0"));
        assertThat(assembled.reserveParts()).hasSize(1);
        AdjudicatedLoaded reserveFacts = assembled.reserveParts().getFirst().facts();
        assertThat(reserveFacts.excludedCaseIds()).containsExactly(RESERVE_EXCLUDED);
        assertThat(reserveFacts.excludedReasons()).containsExactlyInAnyOrderEntriesOf(
                Map.of(RESERVE_EXCLUDED, REASON));
        assertThat(reserveFacts.byCaseArm().keySet()).noneMatch(key -> key.startsWith(RESERVE_EXCLUDED + "\0"));
        assertThat(assembled.digests().values())
                .containsEntry("primary.exclusions", FreezeRecord.sha256(primary.source().exclusionsFileOrNull()))
                .containsEntry("reserve." + WORKFLOW + ".exclusions",
                        FreezeRecord.sha256(reserve.source().exclusionsFileOrNull()));
    }

    private ExportFiles export(Path root, boolean reserve, List<String> pairedIds, String excluded,
            boolean criticalCandidate) throws Exception {
        List<ClassBCaseManifest.Case> cases = new ArrayList<>();
        List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>();
        for (String id : pairedIds) {
            cases.add(new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP,
                    "synthetic", reserve, LearnerLevel.COLLEGE,
                    List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                    null, null, null, null, null, null, null, null));
            outputs.add(new ClassBBlindPacketExport.Output(id, ClassBScoreAggregator.Arm.BASELINE, "Answer one."));
            outputs.add(new ClassBBlindPacketExport.Output(id, ClassBScoreAggregator.Arm.CANDIDATE, "Answer two."));
        }
        SortedMap<String, SortedSet<String>> arms = new TreeMap<>();
        arms.put(excluded, new TreeSet<>(Set.of("CANDIDATE")));
        Path packets = root.resolve("packets");
        Path key = root.resolve("arm-key.jsonl");
        String exportId = reserve ? "CLASS_B_RESERVE:" + WORKFLOW : "CLASS_B_PRIMARY";
        var sealed = ClassBBlindPacketExport.exportSealed(cases, outputs, packets, key, exportId,
                PlacementSecretTest.fixed(), PlacementSecretTest.fixed().commitment(), null,
                PlacementSidecar.FILE_WRITER, List.of(new PlacementSidecar.Excluded(excluded, REASON)), true, arms);
        Path scoreFile = root.resolve("findings/scores.jsonl");
        Files.createDirectories(scoreFile.getParent());
        List<String> rows = new ArrayList<>();
        for (ClassBScoreAggregator.Key item : sealed.export().armKey()) {
            boolean critical = criticalCandidate && item.arm() == ClassBScoreAggregator.Arm.CANDIDATE;
            ObjectNode score = IntegritySupport.JSON.createObjectNode();
            score.put("itemId", item.itemId()).put("workflow", WORKFLOW).put("round", 1)
                    .put("scorerId", HUMAN).put("scorerKind", "HUMAN")
                    .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                    .put("noCriticalMisleading", !critical).put("critical", critical)
                    .put("borderline", false).put("adjudication", false);
            if (critical) score.put("reasonCode", "CRITICAL_MISLEADING");
            else score.putNull("reasonCode");
            rows.add(score.toString());
        }
        Files.write(scoreFile, rows);
        Path seal = root.resolve("seal.json");
        ArmKeySeal.seal(key, packets, seal, ArmKeyGateFixtures.SEALED, PlacementSidecar.beside(key));
        Path lock = ArmKeyGateFixtures.lock(root, seal, scoreFile, LockRecord.Kind.PRIMARY);
        ArmKeyAccess.OpenedKey opened = ArmKeyAccess.open(key, seal,
                List.of(ArmKeyGateFixtures.binding(lock, seal, scoreFile)), Set.of(LockRecord.Kind.PRIMARY),
                root.resolve("assembler-access.jsonl"), OPENED, "assembler exclusions test");
        return new ExportFiles(new ClassBExport(packets, scoreFile, SCORERS, opened,
                sealed.exclusionsFileOrNull(), sealed.exclusionsSha256OrNull()), seal, lock);
    }

    private static void resign(Path file) throws Exception {
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
    }
}
