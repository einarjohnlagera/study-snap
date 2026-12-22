package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Opt-in initial spot draw. The registry is owner-created and pinned before scoring. */
class RealRunClassADrawOperatorTest {
    private static final String PREFIX = "llm.benchmark.realrun.classa.";
    @TempDir Path temp;

    @Test void drawWhenPropertiesArePresent() throws Exception {
        if (System.getProperty(PREFIX + "draw") == null) return;
        Path packets = Path.of(required("packets"));
        Path mapping = Path.of(required("mapping"));
        Path p = Path.of(required("p"));
        Path s = Path.of(required("s"));
        Path registry = Path.of(required("registry"));
        Path log = Path.of(required("invocations"));
        Path plan = Path.of(required("plan"));
        Path draw = Path.of(required("draw"));
        String digest = required("registrySha256");
        String clock = required("clockUtc");
        draw(packets, mapping, p, s, registry, digest, log, plan, draw, clock,
                RealRunDeclaredMissing.load(System.getProperty(PREFIX + "missing")));
    }

    private static String required(String name) {
        String value = System.getProperty(PREFIX + name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing class-A draw input");
        return value;
    }

    static void draw(Path packets, Path mappingFile, Path p, Path s, Path registryFile,
                     String expectedDigest, Path invocationLog, Path planFile, Path drawFile,
                     String clockUtc) throws Exception {
        draw(packets, mappingFile, p, s, registryFile, expectedDigest, invocationLog, planFile, drawFile,
                clockUtc, RealRunDeclaredMissing.NONE);
    }

    static void draw(Path packets, Path mappingFile, Path p, Path s, Path registryFile,
                     String expectedDigest, Path invocationLog, Path planFile, Path drawFile,
                     String clockUtc, RealRunDeclaredMissing missing) throws Exception {
        if (Files.exists(drawFile)) throw new IllegalArgumentException("Draw log must be new");
        if (!FreezeRecord.sha256(registryFile).equals(expectedDigest))
            throw new IllegalArgumentException("Registry pin differs");
        SeedStreamRegistry registry = SeedStreamRegistry.load(registryFile);
        if (!registry.sha256().equals(expectedDigest)) throw new IllegalArgumentException("Registry sidecar differs");
        Instant registryModified = Files.getLastModifiedTime(registryFile).toInstant();
        if (!Files.getLastModifiedTime(p).toInstant().isAfter(registryModified)
                || !Files.getLastModifiedTime(s).toInstant().isAfter(registryModified))
            throw new IllegalArgumentException("Verdict files predate registry pin");
        verifyChronology(invocationLog, expectedDigest, registryModified);
        ClassAPacketIndex index = ClassAPacketIndex.load(packets);
        PairMap pairs = PairMap.fromPackets(packets);
        EvidenceMapping mapping = EvidenceMapping.load(mappingFile);
        Path emptyH = Files.createTempFile(drawFile.toAbsolutePath().getParent(),
                "real-run-classa-empty-h-", ".jsonl");
        try {
            Map<String, ClassAScoreFilesV2.ItemScores> scores =
                    ClassAScoreFilesV2.loadBlind(index, p, s, emptyH, mapping);
            if (!missing.coversClassA(scores))
                throw new IllegalArgumentException("Scorer coverage incomplete");
            ReviewSets sets = ReviewSets.compute(pairs, scores, mapping);
            ClassAEvidenceAssembler.SpotPlan plan = ClassAEvidenceAssembler.spotPlan(planFile);
            if (plan.stems().size() != 8 || plan.stems().values().stream().mapToInt(Integer::intValue).sum() != 18)
                throw new IllegalArgumentException("Frozen spot plan must contain eight stems and 18 pairs");
            for (String stem : plan.stems().keySet())
                if (plan.stems().get(stem) != requiredCount(stem)
                        || !registry.isDeclared(stem, SeedStreamRegistry.SPOT_CHECK, 1)
                        || !registry.isDeclared(stem, SeedStreamRegistry.EXPANSION, 1)
                        || registry.isDeclared(stem, SeedStreamRegistry.SPOT_CHECK, 2)
                        || registry.isDeclared(stem, SeedStreamRegistry.EXPANSION, 2))
                    throw new IllegalArgumentException("Frozen spot count or stream differs");
            if (!plan.stems().keySet().containsAll(sets.frameByStem().keySet())
                    || !plan.stems().keySet().containsAll(sets.mandatoryByStem().keySet()))
                throw new IllegalArgumentException("Plan omits packet stem");
            DrawLog log = new DrawLog(drawFile);
            int selected = 0;
            for (String stem : new java.util.TreeSet<>(sets.frameByStem().keySet())) {
                int count = plan.stems().get(stem);
                if (count != requiredCount(stem))
                    throw new IllegalArgumentException("Spot plan or seed stream differs");
                selected += ReviewSets.spotCheck(sets, registry, log, pairs, stem, 1, count, clockUtc).size();
            }
            ClassAEvidenceAssembler.verifyDraws(log.entries(),
                    plan.stems().entrySet().stream().filter(e -> sets.frameByStem().containsKey(e.getKey()))
                            .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)),
                    sets, pairs, registry, sets.frameByStem().keySet());
            System.out.println("real-run class-A draw PASS stems=" + sets.frameByStem().size()
                    + " pairs=" + selected);
        } finally { Files.deleteIfExists(emptyH); }
    }

    private static int requiredCount(String stem) {
        if (stem.startsWith("LONG_EXAM_") && Set.of("LONG_EXAM_DIRECT",
                "LONG_EXAM_LONG_EXAM_POOL", "LONG_EXAM_BOARD_EXAM_POOL").contains(stem)) return 1;
        if (Set.of("NOTE_ADAPTIVE", "PLAN_ADAPTIVE", "TEACHER_QUIZ",
                "BOARD_EXAM_DIRECT", "INTERVIEW_PRACTICE").contains(stem)) return 3;
        throw new IllegalArgumentException("Unknown frozen stem");
    }

    private static void verifyChronology(Path log, String digest, Instant registryModified) throws Exception {
        List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
        if (lines.isEmpty()) throw new IllegalArgumentException("Invocation log required");
        Set<String> roles = new HashSet<>();
        for (String line : lines) {
            JsonNode row = ClassAScoreSchemaV2.JSON.readTree(line);
            if (row == null || !digest.equals(row.path("registrySha256").asText()))
                throw new IllegalArgumentException("Registry invocation provenance differs");
            String role = row.path("role").asText();
            if (!Set.of("P", "S").contains(role)) throw new IllegalArgumentException("Invocation role differs");
            roles.add(role);
            Instant started = Instant.parse(row.path("startedAt").asText());
            if (!registryModified.isBefore(started))
                throw new IllegalArgumentException("Registry was not pinned before verdict");
        }
        if (!roles.equals(Set.of("P", "S"))) throw new IllegalArgumentException("Both scorers required");
    }

    private record Inputs(Path packets, Path mapping, Path p, Path s, Path registry,
                          String digest, Path invocations, Path plan) {}
    private Inputs inputs(int count) throws Exception {
        Path registry = RealRunClassAFixtures.registry(temp);
        String digest = FreezeRecord.sha256(registry);
        return new Inputs(RealRunClassAFixtures.dump().resolve("packets"), RealRunClassAFixtures.mapping(),
                RealRunClassAFixtures.scores(temp, "P"), RealRunClassAFixtures.scores(temp, "S"),
                registry, digest, RealRunClassAFixtures.invocations(temp, digest),
                RealRunClassAFixtures.plan(temp, count));
    }
    private void run(Inputs i, Path output, String digest) throws Exception {
        draw(i.packets(), i.mapping(), i.p(), i.s(), i.registry(), digest,
                i.invocations(), i.plan(), output, RealRunClassAFixtures.CLOCK);
    }

    @Test void syntheticDrawReplaysAndIsDeterministic() throws Exception {
        Inputs i = inputs(3);
        Path first = temp.resolve("first.jsonl"), second = temp.resolve("second.jsonl");
        run(i, first, i.digest());
        run(i, second, i.digest());
        assertThat(Files.readAllBytes(first)).isEqualTo(Files.readAllBytes(second));
        List<DrawLog.Entry> entries = new DrawLog(first).entries();
        assertThat(entries).hasSize(1);
        assertThat(entries.getFirst().selectedPairIds()).containsExactly("NOTE_ADAPTIVE#1");
        assertThat(entries.getFirst().exhausted()).isTrue();
        assertThat(entries.getFirst().count()).isEqualTo(3);
        PairMap pairs = PairMap.fromPackets(i.packets());
        Path h = temp.resolve("H.jsonl");
        Files.writeString(h, "");
        var mapping = EvidenceMapping.load(i.mapping());
        var scores = ClassAScoreFilesV2.loadBlind(ClassAPacketIndex.load(i.packets()), i.p(), i.s(), h, mapping);
        var sets = ReviewSets.compute(pairs, scores, mapping);
        ClassAEvidenceAssembler.verifyDraws(entries, Map.of(RealRunClassAFixtures.STEM, 3),
                sets, pairs, SeedStreamRegistry.load(i.registry()), Set.of(RealRunClassAFixtures.STEM));
    }

    @Test void registryPinAndChronologyAreRequired() throws Exception {
        Inputs i = inputs(3);
        assertThatThrownBy(() -> run(i, temp.resolve("wrong.jsonl"), "0".repeat(64)))
                .isInstanceOf(IllegalArgumentException.class);
        Files.writeString(i.invocations(), Files.readString(i.invocations()).replace(i.digest(), "0".repeat(64)));
        assertThatThrownBy(() -> run(i, temp.resolve("late.jsonl"), i.digest()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void registryMustExistBeforeVerdictTimestamps() throws Exception {
        Inputs i = inputs(3);
        String old = Files.readString(i.invocations());
        var root = ClassAScoreSchemaV2.JSON.readTree(old.lines().findFirst().orElseThrow());
        String started = root.path("startedAt").asText();
        Files.writeString(i.invocations(), old.replace(started, "2000-01-01T00:00:00Z"));
        assertThatThrownBy(() -> run(i, temp.resolve("after-verdict.jsonl"), i.digest()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void verdictFilesMustPostdateRegistry() throws Exception {
        Inputs i = inputs(3);
        Files.setLastModifiedTime(i.p(), java.nio.file.attribute.FileTime.from(
                Files.getLastModifiedTime(i.registry()).toInstant().minusSeconds(1)));
        assertThatThrownBy(() -> run(i, temp.resolve("early-verdict.jsonl"), i.digest()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void spotCountAndDeclaredStreamAreRequired() throws Exception {
        Inputs i = inputs(2);
        Files.writeString(i.plan(), Files.readString(i.plan())
                .replace("\"stem\":\"LONG_EXAM_DIRECT\",\"count\":1",
                         "\"stem\":\"LONG_EXAM_DIRECT\",\"count\":2"));
        assertThatThrownBy(() -> run(i, temp.resolve("count.jsonl"), i.digest()))
                .isInstanceOf(IllegalArgumentException.class);
        RealRunClassAFixtures.plan(temp, 3);
        Files.writeString(i.registry(), Files.readString(i.registry()).replace("\"EXPANSION\"", "\"SPOT_CHECK\""));
        String changed = FreezeRecord.sha256(i.registry());
        Files.writeString(i.registry().resolveSibling("registry.json.sha256"), changed + "\n");
        Files.writeString(i.invocations(), Files.readString(i.invocations()).replace(i.digest(), changed));
        assertThatThrownBy(() -> run(i, temp.resolve("stream.jsonl"), changed))
                .isInstanceOfAny(SeedStreamRegistry.InvalidSeedRegistry.class, IllegalArgumentException.class);
    }

    @Test void longExamSubgroupCountMustBeOne() throws Exception {
        Inputs i = inputs(3);
        Files.writeString(i.plan(), Files.readString(i.plan())
                .replace("\"stem\":\"NOTE_ADAPTIVE\",\"count\":3",
                         "\"stem\":\"NOTE_ADAPTIVE\",\"count\":2")
                .replace("\"stem\":\"LONG_EXAM_DIRECT\",\"count\":1",
                         "\"stem\":\"LONG_EXAM_DIRECT\",\"count\":2"));
        assertThatThrownBy(() -> run(i, temp.resolve("long-count.jsonl"), i.digest()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void seedRoundTwoIsNotAnInitialDrawStream() throws Exception {
        Inputs i = inputs(3);
        Files.writeString(i.registry(), Files.readString(i.registry()).replaceFirst("\"rounds\":1", "\"rounds\":2"));
        String changed = FreezeRecord.sha256(i.registry());
        Files.writeString(i.registry().resolveSibling("registry.json.sha256"), changed + "\n");
        Files.writeString(i.invocations(), Files.readString(i.invocations()).replace(i.digest(), changed));
        assertThatThrownBy(() -> run(i, temp.resolve("extra-round.jsonl"), changed))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void assemblerReplayRejectsChangedDraw() throws Exception {
        Inputs i = inputs(3);
        Path log = temp.resolve("original.jsonl");
        run(i, log, i.digest());
        Files.writeString(log, Files.readString(log)
                .replaceFirst("\"frameSha256\":\"[0-9a-f]{64}\"",
                        "\"frameSha256\":\"" + "0".repeat(64) + "\""));
        PairMap pairs = PairMap.fromPackets(i.packets());
        Path h = temp.resolve("H.jsonl");
        Files.writeString(h, "");
        var mapping = EvidenceMapping.load(i.mapping());
        var scores = ClassAScoreFilesV2.loadBlind(ClassAPacketIndex.load(i.packets()), i.p(), i.s(), h, mapping);
        var sets = ReviewSets.compute(pairs, scores, mapping);
        assertThatThrownBy(() -> ClassAEvidenceAssembler.verifyDraws(new DrawLog(log).entries(),
                Map.of(RealRunClassAFixtures.STEM, 3), sets, pairs,
                SeedStreamRegistry.load(i.registry()), Set.of(RealRunClassAFixtures.STEM)))
                .isInstanceOf(InvalidClassAAssembly.class);
    }

    @Test void declaredMissingPairIsMandatoryAndNotSpotChecked() throws Exception {
        Inputs i = inputs(3);
        Files.writeString(i.s(), Files.readAllLines(i.s()).getFirst() + "\n");
        Path undeclared = temp.resolve("undeclared.jsonl");
        assertThatThrownBy(() -> run(i, undeclared, i.digest())).isInstanceOf(IllegalArgumentException.class);
        Path declared = temp.resolve("declared.jsonl");
        draw(i.packets(), i.mapping(), i.p(), i.s(), i.registry(), i.digest(), i.invocations(), i.plan(),
                declared, RealRunClassAFixtures.CLOCK,
                new RealRunDeclaredMissing(Set.of(), Set.of("blind-00002")));
        Path h = temp.resolve("H.jsonl");
        Files.writeString(h, "");
        var scores = ClassAScoreFilesV2.loadBlind(ClassAPacketIndex.load(i.packets()), i.p(), i.s(), h,
                EvidenceMapping.load(i.mapping()));
        var sets = ReviewSets.compute(PairMap.fromPackets(i.packets()), scores, EvidenceMapping.load(i.mapping()));
        assertThat(sets.mandatoryByStem().get(RealRunClassAFixtures.STEM).toString()).contains("NOTE_ADAPTIVE#1");
        assertThat(sets.frameByStem().get(RealRunClassAFixtures.STEM)).isEmpty();
        assertThat(new DrawLog(declared).entries()).allSatisfy(entry -> assertThat(entry.selectedPairIds()).isEmpty());
    }

    @Test void sourceHasNoDirectKeyReaderReference() throws Exception {
        Path source = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).resolve(
                "backend/src/test/java/com/studysnap/backend/benchmark/RealRunClassADrawOperatorTest.java");
        String forbidden = "Arm" + "Key" + "Access";
        assertThat(Files.readString(source)).doesNotContain(forbidden);
    }
}
