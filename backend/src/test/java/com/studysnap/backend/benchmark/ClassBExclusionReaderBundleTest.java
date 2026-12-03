package com.studysnap.backend.benchmark;

import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClassBExclusionReaderBundleTest {
    private static final String WORKFLOW = "STUDY_TIP";
    private static final String PAIRED = "paired";
    private static final String EXCLUDED = "excluded";
    private static final String RESERVE_PAIRED = "reserve-paired";
    private static final String RESERVE_EXCLUDED = "reserve-excluded";
    private static final String CANDIDATE = "CANDIDATE";
    private static final String REASON = PlacementSidecar.MISSING_ARM_OUTPUT;
    private static final String COMMITMENT = "96338e3030a7a3c8f41ff582863afe9256a88c89821cc0669203dddd91a083e7";
    private static final String DIGEST = "0".repeat(64);
    private static final EvidenceMapping MAPPING = ClassAScoreSchemaV2Test.MAPPING;
    private static final ClassBAdjudicatedConverter.ArmLabels LABELS =
            new ClassBAdjudicatedConverter.ArmLabels("LUNA", ignored -> "BASELINE_MINI");
    @TempDir Path temp;

    private record Fixture(ArmKeyAccess.OpenedKey key, PairMap pairs,
            ClassBScoreFiles.Validated scores, Path artifact, String hash, boolean reserve) {
        AdjudicatedLoaded convert(Set<String> frozen) {
            return convert(key, frozen, artifact, hash);
        }
        AdjudicatedLoaded convert(ArmKeyAccess.OpenedKey opened, Set<String> frozen,
                Path file, String sha) {
            return ClassBAdjudicatedConverter.classB(opened, reserve
                            ? ClassBAdjudicatedConverter.ExportKind.RESERVE
                            : ClassBAdjudicatedConverter.ExportKind.PRIMARY,
                    scores, MAPPING, pairs, Set.of(WORKFLOW), frozen, LABELS,
                    new ClassBAdjudicatedConverter.Exclusions(file, sha));
        }
    }

    private Fixture fixture(Path root, boolean reserve) throws Exception {
        Files.createDirectories(root);
        String paired = reserve ? RESERVE_PAIRED : PAIRED;
        String excluded = reserve ? RESERVE_EXCLUDED : EXCLUDED;
        List<ClassBCaseManifest.Case> cases = List.of(new ClassBCaseManifest.Case(paired,
                ClassBCaseManifest.Workflow.STUDY_TIP, "synthetic", reserve, LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null));
        List<ClassBBlindPacketExport.Output> outputs = List.of(
                new ClassBBlindPacketExport.Output(paired, ClassBScoreAggregator.Arm.BASELINE, "Answer one."),
                new ClassBBlindPacketExport.Output(paired, ClassBScoreAggregator.Arm.CANDIDATE, "Answer two."));
        SortedMap<String, SortedSet<String>> arms = new TreeMap<>();
        arms.put(excluded, new TreeSet<>(Set.of(CANDIDATE)));
        Path keyPath = root.resolve("key.jsonl");
        String exportId = reserve ? "CLASS_B_RESERVE:" + WORKFLOW : "CLASS_B_PRIMARY";
        var exported = ClassBBlindPacketExport.exportSealed(cases, outputs, root.resolve("packets"),
                keyPath, exportId, PlacementSecretTest.fixed(), COMMITMENT, null,
                PlacementSidecar.FILE_WRITER, List.of(new PlacementSidecar.Excluded(excluded, REASON)), true, arms);
        Path seal = root.resolve("seal.json");
        ArmKeySeal.seal(keyPath, root.resolve("packets"), seal, ArmKeyGateFixtures.SEALED,
                PlacementSidecar.beside(keyPath));
        Path findings = ArmKeyGateFixtures.findings(root);
        Path lock = ArmKeyGateFixtures.lock(root, seal, findings, LockRecord.Kind.PRIMARY);
        ArmKeyAccess.OpenedKey opened = ArmKeyAccess.open(keyPath, seal,
                List.of(ArmKeyGateFixtures.binding(lock, seal, findings)), Set.of(LockRecord.Kind.PRIMARY),
                root.resolve("access.jsonl"), ArmKeyGateFixtures.OPENED, "class-B exclusion reader test");
        return new Fixture(opened, PairMap.fromPackets(root.resolve("packets")),
                new ClassBScoreFiles.Validated(exported.export().manifest(), List.of()),
                exported.exclusionsFileOrNull(), exported.exclusionsSha256OrNull(), reserve);
    }

    private static ReserveDecisionRecord decision(boolean drawn) {
        return new ReserveDecisionRecord(1, List.of(new ReserveDecisionRecord.WorkflowDecision(
                WORKFLOW, 1, drawn, false, DIGEST)), DIGEST, DIGEST, "2026-11-16T00:02:00Z");
    }

    private static FrbEvidenceBundle bundle(AdjudicatedLoaded primary,
            List<FrbEvidenceBundle.ReservePart> reserves, boolean drawn) {
        AdjudicatedLoaded classA = new AdjudicatedLoaded(Map.of(), Set.of("a"), Map.of("a", 1),
                Map.of("a", "SHORT_DELIVERY"));
        return FrbEvidenceBundle.assemble(List.of(classA), primary, reserves, Set.of("a"),
                Set.of(PAIRED, EXCLUDED), decision(drawn), Set.of(WORKFLOW));
    }

    @Test void primaryAndReserveExclusionsReachBundleAndWidths() throws Exception {
        Fixture primary = fixture(temp.resolve("primary"), false);
        Fixture reserve = fixture(temp.resolve("reserve"), true);
        AdjudicatedLoaded primaryFacts = primary.convert(Set.of(PAIRED, EXCLUDED));
        AdjudicatedLoaded reserveFacts = reserve.convert(Set.of(RESERVE_PAIRED, RESERVE_EXCLUDED));
        assertThat(primaryFacts.excludedReasons()).containsEntry(EXCLUDED, REASON);
        assertThat(reserveFacts.excludedReasons()).containsEntry(RESERVE_EXCLUDED, REASON);
        assertThat(primaryFacts.requestedQuestionsByCaseId()).containsEntry(EXCLUDED, 1);
        FrbEvidenceBundle both = bundle(primaryFacts,
                List.of(new FrbEvidenceBundle.ReservePart(WORKFLOW, reserveFacts,
                        Set.of(RESERVE_PAIRED, RESERVE_EXCLUDED))), true);
        assertThat(both.evidence().excludedCaseIds())
                .containsExactlyInAnyOrder("a", EXCLUDED, RESERVE_EXCLUDED);
        assertThat(both.requestedQuestionsByCaseId()).containsEntry(RESERVE_EXCLUDED, 1);
        assertThatThrownBy(() -> bundle(primaryFacts,
                List.of(new FrbEvidenceBundle.ReservePart(WORKFLOW, primaryFacts,
                        Set.of(PAIRED, EXCLUDED))), true)).isInstanceOf(InvalidEvidence.class);
        FrbEvidenceBundle primaryOnly = bundle(primaryFacts, List.of(), false);
        assertThat(primaryOnly.evidence().excludedCaseIds()).containsExactlyInAnyOrder("a", EXCLUDED);
    }

    @Test void artifactIntegritySchemaReconciliationAndSidecarBinding() throws Exception {
        Fixture f = fixture(temp.resolve("checks"), false);
        assertThat(f.convert(Set.of(PAIRED, EXCLUDED)).excludedCaseIds()).containsExactly(EXCLUDED);
        assertThatThrownBy(() -> f.convert(Set.of(PAIRED))).isInstanceOf(InvalidEvidence.class);
        assertThatThrownBy(() -> f.convert(Set.of(PAIRED, EXCLUDED, "absent")))
                .isInstanceOf(InvalidEvidence.class);
        assertThatThrownBy(() -> f.convert(f.key(), Set.of(PAIRED, EXCLUDED), f.artifact(), null))
                .isInstanceOf(InvalidEvidence.class);
        assertThatThrownBy(() -> f.convert(f.key(), Set.of(PAIRED, EXCLUDED), null, f.hash()))
                .isInstanceOf(InvalidEvidence.class);
        assertThatThrownBy(() -> f.convert(f.key(), Set.of(PAIRED, EXCLUDED), null, null))
                .isInstanceOf(InvalidEvidence.class);
        // Release-session audit addition: an UNCHANGED, otherwise valid artifact with a wrong expected digest must
        // refuse on the digest itself (the tampered-content cases below are also refused by other checks).
        assertThatThrownBy(() -> f.convert(f.key(), Set.of(PAIRED, EXCLUDED), f.artifact(), DIGEST))
                .isInstanceOf(InvalidEvidence.class).hasMessageContaining("SHA-256 differs");
        String original = Files.readString(f.artifact());
        Files.writeString(f.artifact(), original.replace(REASON, "SHORT_DELIVERY"));
        assertThatThrownBy(() -> f.convert(Set.of(PAIRED, EXCLUDED))).isInstanceOf(InvalidEvidence.class);
        assertThatThrownBy(() -> f.convert(f.key(), Set.of(PAIRED, EXCLUDED), f.artifact(),
                FreezeRecord.sha256(f.artifact()))).isInstanceOf(InvalidEvidence.class);
        Files.writeString(f.artifact(), original.replace("\"arms\"", "\"extra\""));
        assertThatThrownBy(() -> f.convert(f.key(), Set.of(PAIRED, EXCLUDED), f.artifact(),
                FreezeRecord.sha256(f.artifact()))).isInstanceOf(InvalidEvidence.class);
        Files.writeString(f.artifact(), original + original);
        assertThatThrownBy(() -> f.convert(f.key(), Set.of(PAIRED, EXCLUDED), f.artifact(),
                FreezeRecord.sha256(f.artifact()))).isInstanceOf(InvalidEvidence.class);
        Files.writeString(f.artifact(), original.replace(EXCLUDED, "outside"));
        assertThatThrownBy(() -> f.convert(f.key(), Set.of(PAIRED, EXCLUDED), f.artifact(),
                FreezeRecord.sha256(f.artifact()))).isInstanceOf(InvalidEvidence.class);
        assertThatThrownBy(() -> f.convert(f.key(), Set.of(PAIRED, "outside"), f.artifact(),
                FreezeRecord.sha256(f.artifact()))).isInstanceOf(InvalidEvidence.class);
    }

    @Test void converterRejectsMissingAndMismatchedPlacement() throws Exception {
        Fixture f = fixture(temp.resolve("placement"), false);
        Constructor<ArmKeyAccess.OpenedKey> constructor = ArmKeyAccess.OpenedKey.class
                .getDeclaredConstructor(List.class, PlacementSidecar.Reveal.class);
        constructor.setAccessible(true);
        ArmKeyAccess.OpenedKey noPlacement = constructor.newInstance(f.key().rows(), null);
        assertThatThrownBy(() -> f.convert(noPlacement, Set.of(PAIRED, EXCLUDED), f.artifact(), f.hash()))
                .isInstanceOf(InvalidEvidence.class);
        PlacementSidecar.Reveal reveal = f.key().placement();
        PlacementSidecar.Reveal wrongId = new PlacementSidecar.Reveal(reveal.schemaVersion(), reveal.kind(),
                "CLASS_B_RESERVE:" + WORKFLOW, reveal.commitment(), reveal.secret(), reveal.javaVersion(),
                reveal.firstArm(), reveal.secondArm(), reveal.groups(), reveal.excluded(), reveal.freezeSha256());
        ArmKeyAccess.OpenedKey wrong = constructor.newInstance(f.key().rows(), wrongId);
        assertThatThrownBy(() -> f.convert(wrong, Set.of(PAIRED, EXCLUDED), f.artifact(), f.hash()))
                .isInstanceOf(InvalidEvidence.class);
        PlacementSidecar.Reveal wrongKind = new PlacementSidecar.Reveal(reveal.schemaVersion(),
                PlacementSidecar.CLASS_A, reveal.exportId(), reveal.commitment(), reveal.secret(),
                reveal.javaVersion(), reveal.firstArm(), reveal.secondArm(), reveal.groups(),
                reveal.excluded(), reveal.freezeSha256());
        ArmKeyAccess.OpenedKey mismatchedKind = constructor.newInstance(f.key().rows(), wrongKind);
        assertThatThrownBy(() -> f.convert(mismatchedKind, Set.of(PAIRED, EXCLUDED), f.artifact(), f.hash()))
                .isInstanceOf(InvalidEvidence.class);
        PlacementSidecar.Reveal overlapping = new PlacementSidecar.Reveal(reveal.schemaVersion(), reveal.kind(),
                reveal.exportId(), reveal.commitment(), reveal.secret(), reveal.javaVersion(),
                reveal.firstArm(), reveal.secondArm(), reveal.groups(),
                List.of(new PlacementSidecar.Excluded(PAIRED, REASON)), reveal.freezeSha256());
        ArmKeyAccess.OpenedKey keyedAndExcluded = constructor.newInstance(f.key().rows(), overlapping);
        Files.writeString(f.artifact(), "{\"caseId\":\"" + PAIRED + "\",\"reason\":\""
                + REASON + "\",\"arms\":[\"" + CANDIDATE + "\"]}\n");
        assertThatThrownBy(() -> f.convert(keyedAndExcluded, Set.of(PAIRED), f.artifact(),
                FreezeRecord.sha256(f.artifact()))).isInstanceOf(InvalidEvidence.class);
        PlacementSidecar.Reveal empty = new PlacementSidecar.Reveal(reveal.schemaVersion(), reveal.kind(),
                reveal.exportId(), reveal.commitment(), reveal.secret(), reveal.javaVersion(),
                reveal.firstArm(), reveal.secondArm(), reveal.groups(), List.of(), reveal.freezeSha256());
        ArmKeyAccess.OpenedKey noExclusions = constructor.newInstance(f.key().rows(), empty);
        assertThat(f.convert(noExclusions, Set.of(PAIRED), null, null).excludedCaseIds()).isEmpty();
        assertThatThrownBy(() -> f.convert(noExclusions, Set.of(PAIRED), null, f.hash()))
                .isInstanceOf(InvalidEvidence.class);
        assertThatThrownBy(() -> f.convert(f.key(), Set.of(PAIRED), null, null))
                .isInstanceOf(InvalidEvidence.class);
    }

    @Test void bundleRequiresMatchingReasonsAndDisjointFacts() throws Exception {
        Fixture f = fixture(temp.resolve("parts"), false);
        AdjudicatedLoaded valid = f.convert(Set.of(PAIRED, EXCLUDED));
        AdjudicatedLoaded noReason = new AdjudicatedLoaded(valid.byCaseArm(), valid.excludedCaseIds(),
                valid.requestedQuestionsByCaseId(), Map.of());
        assertThatThrownBy(() -> bundle(noReason, List.of(), false)).isInstanceOf(InvalidEvidence.class);
        AdjudicatedLoaded wrongReason = new AdjudicatedLoaded(valid.byCaseArm(), valid.excludedCaseIds(),
                valid.requestedQuestionsByCaseId(), Map.of(EXCLUDED, "SHORT_DELIVERY"));
        assertThatThrownBy(() -> bundle(wrongReason, List.of(), false)).isInstanceOf(InvalidEvidence.class);
        Map<String, AdjudicatedFacts> overlap = new java.util.LinkedHashMap<>(valid.byCaseArm());
        overlap.put(EXCLUDED + "\u0000LUNA", new AdjudicatedFacts(1, 0, 0, 0, 0, 0, 0, 0, null));
        AdjudicatedLoaded keyedAndExcluded = new AdjudicatedLoaded(overlap, valid.excludedCaseIds(),
                valid.requestedQuestionsByCaseId(), valid.excludedReasons());
        assertThatThrownBy(() -> bundle(keyedAndExcluded, List.of(), false))
                .isInstanceOf(InvalidEvidence.class);
    }

    @Test void fourArgumentExportConstructorAndDigestRolesRemainUsable() throws Exception {
        Fixture f = fixture(temp.resolve("compat"), false);
        ClassBExport legacy = new ClassBExport(temp.resolve("packets"), temp.resolve("scores"),
                Map.of(), f.key());
        assertThat(legacy.exclusionsFileOrNull()).isNull();
        SourceDigests.Builder digests = new SourceDigests.Builder();
        digests.file("primary.exclusions", f.artifact(), () -> null);
        assertThat(digests.build().values()).containsEntry("primary.exclusions", f.hash())
                .containsKey("primary.exclusions.sha256");
        Method method = FrbBundleAssembler.class.getDeclaredMethod("mergeDigests",
                SortedMap.class, SortedMap.class, String.class, boolean.class);
        method.setAccessible(true);
        SortedMap<String, String> target = new TreeMap<>();
        SortedMap<String, String> source = new TreeMap<>(Map.of("freeze", DIGEST,
                "parameters", DIGEST, "mapping", DIGEST,
                "primary.exclusions", DIGEST, "primary.exclusions.sha256", DIGEST,
                "reserve.STUDY_TIP.exclusions", DIGEST,
                "reserve.STUDY_TIP.exclusions.sha256", DIGEST));
        method.invoke(null, target, source, null, false);
        assertThat(target).containsAllEntriesOf(source);
    }

    @Test void assemblerRequiresArtifactAndExpectedHashTogetherOutsidePackets() throws Exception {
        Fixture f = fixture(temp.resolve("export-path"), false);
        Path packets = temp.resolve("export-path/packets");
        Path scores = temp.resolve("export-path/scores.jsonl");
        Method require = ClassBEvidenceAssembler.class.getDeclaredMethod("requireExport", ClassBExport.class);
        require.setAccessible(true);
        ClassBExport good = new ClassBExport(packets, scores, Map.of(), f.key(), f.artifact(), f.hash());
        assertThat(require.invoke(null, good)).isSameAs(good);
        ClassBExport noHash = new ClassBExport(packets, scores, Map.of(), f.key(), f.artifact(), null);
        assertThatThrownBy(() -> require.invoke(null, noHash)).isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(InvalidClassBAssembly.class);
        ClassBExport noArtifact = new ClassBExport(packets, scores, Map.of(), f.key(), null, f.hash());
        assertThatThrownBy(() -> require.invoke(null, noArtifact)).isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(InvalidClassBAssembly.class);
        ClassBExport insidePackets = new ClassBExport(packets, scores, Map.of(), f.key(),
                packets.resolve("exclusions.jsonl"), f.hash());
        assertThatThrownBy(() -> require.invoke(null, insidePackets)).isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(InvalidPlacementSeal.class);
    }
}
