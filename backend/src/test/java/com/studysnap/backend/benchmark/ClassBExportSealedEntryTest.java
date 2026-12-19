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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClassBExportSealedEntryTest {
    private static final String EXPORT_ID = "CLASS_B_PRIMARY";
    private static final String COMMITMENT = "96338e3030a7a3c8f41ff582863afe9256a88c89821cc0669203dddd91a083e7";
    private static final String WORKFLOW = "STUDY_TIP";
    private static final String REASON = PlacementSidecar.MISSING_ARM_OUTPUT;
    private static final String CASE_TEN = "case-10";
    private static final String CASE_ELEVEN = "case-11";
    private static final String PACKET_GOLDEN = "d50d5acef167e97c420ea9ff6b5a0219a1ab7b46e753af4e0e74fe35b0c0c8a6";
    private static final String KEY_GOLDEN = "dd71117459ed0dd1329096a805dc882a1ce4103625bb546e1fa8fcb63715f4e5";
    private static final String SIDECAR_GOLDEN = "1cbc54ec87186c83ae1a049fe342c26b07a2bc4306b9d6223d59e9cd9db8ea68";
    @TempDir Path temp;

    private record Input(List<ClassBCaseManifest.Case> fixtures, List<ClassBBlindPacketExport.Output> outputs) {}
    private Input input() {
        List<ClassBCaseManifest.Case> fixtures = new ArrayList<>();
        List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String id = "case-" + i;
            fixtures.add(new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP,
                    "synthetic", false, LearnerLevel.COLLEGE,
                    List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                    null, null, null, null, null, null, null, null));
            outputs.add(new ClassBBlindPacketExport.Output(id, ClassBScoreAggregator.Arm.BASELINE, "Answer one."));
            outputs.add(new ClassBBlindPacketExport.Output(id, ClassBScoreAggregator.Arm.CANDIDATE, "Answer two."));
        }
        return new Input(fixtures, outputs);
    }
    private ClassBBlindPacketExport.SealedResult entry(Path root, Input input,
            List<PlacementSidecar.Excluded> excluded, boolean flag,
            SortedMap<String, SortedSet<String>> arms, String freezeSha, PlacementSidecar.Writer writer) {
        return ClassBBlindPacketExport.exportSealed(input.fixtures(), input.outputs(), root.resolve("packets"),
                root.resolve("key.jsonl"), EXPORT_ID, PlacementSecretTest.fixed(), COMMITMENT,
                freezeSha, writer, excluded, flag, arms);
    }
    private ClassBBlindPacketExport.Export existing(Path root, Input input) {
        return ClassBBlindPacketExport.export(input.fixtures(), input.outputs(), root.resolve("packets"),
                root.resolve("key.jsonl"), EXPORT_ID, PlacementSecretTest.fixed(), COMMITMENT);
    }
    private SortedMap<String, SortedSet<String>> arms() {
        SortedMap<String, SortedSet<String>> arms = new TreeMap<>();
        arms.put(CASE_TEN, new TreeSet<>(List.of("ZETA", "ALPHA")));
        arms.put(CASE_ELEVEN, new TreeSet<>(List.of("CANDIDATE")));
        return arms;
    }
    private List<PlacementSidecar.Excluded> reverseRows() {
        return List.of(new PlacementSidecar.Excluded(CASE_ELEVEN, REASON),
                new PlacementSidecar.Excluded(CASE_TEN, REASON));
    }

    @Test void existingOverloadMatchesProjectedPacketGoldenAndIgnoresStrayExclusions() throws Exception {
        Path root = temp.resolve("golden");
        Input input = input();
        existing(root, input);
        assertThat(FreezeRecord.sha256(root.resolve("packets/STUDY_TIP.jsonl"))).isEqualTo(PACKET_GOLDEN);
        assertThat(FreezeRecord.sha256(root.resolve("key.jsonl"))).isEqualTo(KEY_GOLDEN);
        ObjectNode sidecar = (ObjectNode) IntegritySupport.JSON.readTree(
                Files.readAllBytes(PlacementSidecar.beside(root.resolve("key.jsonl"))));
        sidecar.remove("javaVersion");
        assertThat(FreezeRecord.sha256(IntegritySupport.JSON.writeValueAsBytes(sidecar))).isEqualTo(SIDECAR_GOLDEN);
        try (var paths = Files.list(root)) {
            assertThat(paths.map(path -> path.getFileName().toString()).toList())
                    .containsExactlyInAnyOrder("key.jsonl", "key.jsonl.placement.json", "packets");
        }
        Path stray = temp.resolve("stray");
        Files.createDirectories(stray);
        Path artifact = stray.resolve("key.jsonl.exclusions.jsonl");
        Files.writeString(artifact, "occupied");
        Files.writeString(IntegritySupport.detached(artifact), "occupied");
        existing(stray, input);
        assertThat(Files.readString(artifact)).isEqualTo("occupied");
    }

    @Test void exclusionsArtifactIsCanonicalAndAuditIncludesExcludedIds() throws Exception {
        Path root = temp.resolve("included");
        Input input = input();
        Path freeze = PlacementFreezeRecordTest.write(root,
                PlacementFreezeRecordTest.record(Map.of(EXPORT_ID, COMMITMENT)));
        assertThat(FreezeRecord.load(freeze).placementCommitments()).containsEntry(EXPORT_ID, COMMITMENT);
        var result = entry(root, input, reverseRows(), true, arms(), FreezeRecord.sha256(freeze),
                PlacementSidecar.FILE_WRITER);
        Path artifact = result.exclusionsFileOrNull();
        assertThat(artifact).isEqualTo(root.resolve("key.jsonl.exclusions.jsonl"));
        assertThat(Files.readString(artifact)).isEqualTo("{\"caseId\":\"case-10\",\"reason\":\"MISSING_ARM_OUTPUT\",\"arms\":[\"ALPHA\",\"ZETA\"]}\n"
                + "{\"caseId\":\"case-11\",\"reason\":\"MISSING_ARM_OUTPUT\",\"arms\":[\"CANDIDATE\"]}\n");
        assertThat(result.exclusionsSha256OrNull()).isEqualTo(IntegritySupport.detachedHash(artifact));
        Path key = root.resolve("key.jsonl");
        Path sidecar = PlacementSidecar.beside(key);
        assertThat(PlacementSidecar.load(sidecar).excluded()).containsExactly(
                new PlacementSidecar.Excluded(CASE_TEN, REASON),
                new PlacementSidecar.Excluded(CASE_ELEVEN, REASON));
        assertThat(Files.readString(root.resolve("packets/STUDY_TIP.jsonl"))).doesNotContain(CASE_TEN, CASE_ELEVEN);
        try (var paths = Files.list(root.resolve("packets"))) {
            assertThat(paths.map(path -> path.getFileName().toString()).toList()).containsExactly("STUDY_TIP.jsonl");
        }
        Path seal = root.resolve("seal.json");
        var sealed = ArmKeySeal.seal(key, root.resolve("packets"), seal, ArmKeyGateFixtures.SEALED, sidecar);
        assertThat(sealed.placementSidecarSha256()).isEqualTo(FreezeRecord.sha256(sidecar));
        Path finding = ArmKeyGateFixtures.findings(root);
        Path lock = ArmKeyGateFixtures.lock(root, seal, finding, LockRecord.Kind.PRIMARY);
        var opened = ArmKeyAccess.open(key, seal, List.of(ArmKeyGateFixtures.binding(lock, seal, finding)),
                Set.of(LockRecord.Kind.PRIMARY), root.resolve("access.jsonl"), ArmKeyGateFixtures.OPENED,
                "sealed exclusion audit");
        Set<String> frozen = new java.util.HashSet<>(input.fixtures().stream()
                .map(ClassBCaseManifest.Case::fixtureId).toList());
        frozen.addAll(List.of(CASE_TEN, CASE_ELEVEN));
        var report = PlacementAudit.run(root.resolve("packets"), seal, null, opened, Rational.of(1, 20),
                EXPORT_ID, Map.of(WORKFLOW, frozen), freeze);
        assertThat(report.seedCheck()).isEqualTo("VERIFIED");
    }

    @Test void emptyArtifactAndInvalidDeclarations() throws Exception {
        Input input = input();
        Path empty = temp.resolve("empty");
        var result = entry(empty, input, List.of(), true, new TreeMap<>(), null, PlacementSidecar.FILE_WRITER);
        assertThat(Files.readString(result.exclusionsFileOrNull())).isEmpty();
        assertThat(result.exclusionsSha256OrNull()).isEqualTo(IntegritySupport.detachedHash(result.exclusionsFileOrNull()));
        List<Runnable> invalid = List.of(
                () -> entry(temp.resolve("false-list"), input, reverseRows(), false, null, null, PlacementSidecar.FILE_WRITER),
                () -> entry(temp.resolve("false-arms"), input, List.of(), false, new TreeMap<>(), null, PlacementSidecar.FILE_WRITER),
                () -> entry(temp.resolve("null-arms"), input, reverseRows(), true, null, null, PlacementSidecar.FILE_WRITER),
                () -> entry(temp.resolve("wrong-keys"), input, reverseRows(), true, new TreeMap<>(), null, PlacementSidecar.FILE_WRITER),
                () -> { var arms = arms(); arms.put(CASE_TEN, new TreeSet<>());
                    entry(temp.resolve("empty-arms"), input, reverseRows(), true, arms, null, PlacementSidecar.FILE_WRITER); },
                () -> { var arms = arms(); arms.put(CASE_TEN, new TreeSet<>(List.of(" ")));
                    entry(temp.resolve("blank-arm"), input, reverseRows(), true, arms, null, PlacementSidecar.FILE_WRITER); });
        for (Runnable attempt : invalid) assertThatThrownBy(attempt::run).isInstanceOf(InvalidPlacementSeal.class);
        for (String name : List.of("false-list", "false-arms", "null-arms", "wrong-keys", "empty-arms", "blank-arm"))
            assertThat(Files.exists(temp.resolve(name))).isFalse();
        Path collision = temp.resolve("group-collision");
        SortedMap<String, SortedSet<String>> collided = new TreeMap<>();
        collided.put("case-0", new TreeSet<>(List.of("BASELINE")));
        assertThatThrownBy(() -> entry(collision, input,
                List.of(new PlacementSidecar.Excluded("case-0", REASON)), true, collided, null,
                PlacementSidecar.FILE_WRITER)).isInstanceOf(InvalidPlacementSeal.class);
        assertThat(Files.exists(collision)).isFalse();
    }

    @Test void invalidDeclarationsAreRejectedBeforePacketInspection() {
        Input normal = input();
        List<ClassBBlindPacketExport.Output> leaking = new ArrayList<>(normal.outputs());
        ClassBBlindPacketExport.Output first = leaking.getFirst();
        leaking.set(0, new ClassBBlindPacketExport.Output(first.caseId(), first.arm(), "gpt-4.1-mini"));
        Input input = new Input(normal.fixtures(), leaking);
        SortedMap<String, SortedSet<String>> wrongKeys = new TreeMap<>();
        SortedMap<String, SortedSet<String>> emptyArmSet = arms();
        emptyArmSet.put(CASE_TEN, new TreeSet<>());
        List<Runnable> attempts = List.of(
                () -> entry(temp.resolve("preflight-false"), input, reverseRows(), false, null, null,
                        PlacementSidecar.FILE_WRITER),
                () -> entry(temp.resolve("preflight-null"), input, reverseRows(), true, null, null,
                        PlacementSidecar.FILE_WRITER),
                () -> entry(temp.resolve("preflight-keys"), input, reverseRows(), true, wrongKeys, null,
                        PlacementSidecar.FILE_WRITER),
                () -> entry(temp.resolve("preflight-empty"), input, reverseRows(), true, emptyArmSet, null,
                        PlacementSidecar.FILE_WRITER));
        for (Runnable attempt : attempts)
            assertThatThrownBy(attempt::run).isInstanceOf(InvalidPlacementSeal.class);
        for (String name : List.of("preflight-false", "preflight-null", "preflight-keys", "preflight-empty"))
            assertThat(Files.exists(temp.resolve(name))).isFalse();
    }

    @Test void preexistingTargetsAndLateWriterFailureRollback() throws Exception {
        Input input = input();
        for (String name : List.of("key.jsonl.exclusions.jsonl", "key.jsonl.exclusions.jsonl.sha256",
                "key.jsonl", "key.jsonl.placement.json")) {
            Path root = Files.createTempDirectory(temp, "preexisting-");
            Path occupied = root.resolve(name);
            Files.writeString(occupied, "occupied");
            assertThatThrownBy(() -> entry(root, input, reverseRows(), true, arms(), null,
                    PlacementSidecar.FILE_WRITER)).isInstanceOf(InvalidPlacementSeal.class);
            assertThat(Files.readString(occupied)).isEqualTo("occupied");
            try (var paths = Files.list(root)) { assertThat(paths.toList()).containsExactly(occupied); }
        }
        Path root = temp.resolve("rollback");
        Files.createDirectories(root);
        Path marker = root.resolve("existing-marker");
        Files.writeString(marker, "keep");
        PlacementSidecar.Writer failing = (path, bytes) -> {
            Path artifact = root.resolve("key.jsonl.exclusions.jsonl");
            assertThat(Files.isRegularFile(artifact)).isTrue();
            assertThat(Files.isRegularFile(IntegritySupport.detached(artifact))).isTrue();
            assertThat(IntegritySupport.detachedHash(artifact)).isEqualTo(FreezeRecord.sha256(artifact));
            Files.write(path, bytes);
            throw new java.io.IOException("fail");
        };
        assertThatThrownBy(() -> entry(root, input, reverseRows(), true, arms(), null, failing))
                .isInstanceOf(InvalidPlacementSeal.class);
        try (var paths = Files.list(root)) { assertThat(paths.toList()).containsExactly(marker); }
    }
}
