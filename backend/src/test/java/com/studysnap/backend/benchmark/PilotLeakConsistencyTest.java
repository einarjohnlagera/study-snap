package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** ENG-31: the pilot leak scan and the pilot exporter apply the same corrected rules. */
class PilotLeakConsistencyTest {
    private static final String SOURCE = "The cell membrane surrounds the cell.";
    private static final String CANARY = PilotPacketExportTest.CANARY;
    private static final String KEY_FILE = "sealed-key.jsonl";
    private static final String CLEAN_PROMPT = "Read the questions and source.";
    private static final String CLEAN_PACKET = "What surrounds the cell?";
    private static final String CLEAN_OUTPUT = "The answer is the membrane.";
    private static final String LONG_EXTRA = "This is a forbidden rationale sentence that is deliberately longer than sixty-four characters.";
    private static final String MULTI = "MATERIAL_AMBIGUITY_MULTI";
    private static final String WRONG_KEY = "WRONG_KEY";
    private static final String DEBUSSY = "Claude Debussy";
    private static final List<String> PILOT_POSITIVES = List.of("Bohr model", "token economy",
            "baseline vital signs", "Juan Luna", "colloid sol", "candidate", "usage", "philanthropic",
            "clean water", "planted seeds");
    private static final List<String> IDENTITY_NEGATIVES = List.of("gpt-4.1-mini-2025-04-14", "gpt-6-luna",
            "gpt-6.1-sol", "ChatGPT-4", "GPT‑4.1", "gpt−4", "gpt 4", "ｇｐｔ－４", "g‍p‍t-4",
            "BASELINE_41", "baseline_41", "BASELINE_MINI", "LUNA", "SOL_INTERACTIVE_QUIZ", "SOL_2",
            "costUsd", "inputTokens", "input_tokens", "reasoning_tokens", "prompt_tokens", "modelName",
            "\"arm\":\"LUNA\"", "\"arm\":\"candidate\"");
    private static final PilotLeakCheck.ArtifactClass PROMPT = PilotLeakCheck.ArtifactClass.PROMPT;
    private static final PilotLeakCheck.ArtifactClass PACKET = PilotLeakCheck.ArtifactClass.PACKET;
    private static final PilotLeakCheck.ArtifactClass OUTPUT = PilotLeakCheck.ArtifactClass.OUTPUT;
    @TempDir Path temp;
    private int serial;

    private PilotKey key() throws Exception { return PilotLeakCheckTest.exportedKey(temp.resolve("k")); }
    private Path keyPath() { return temp.resolve("k").resolve(KEY_FILE); }
    private Map<PilotLeakCheck.ArtifactClass, List<Path>> artifacts(String prompt, String packet, String output)
            throws Exception {
        Path dir = Files.createDirectories(temp.resolve("artifacts-" + ++serial));
        Map<PilotLeakCheck.ArtifactClass, List<Path>> map = new EnumMap<>(PilotLeakCheck.ArtifactClass.class);
        map.put(PROMPT, List.of(Files.writeString(dir.resolve("prompt.txt"), prompt)));
        map.put(PACKET, List.of(Files.writeString(dir.resolve("packet.txt"), packet)));
        map.put(OUTPUT, List.of(Files.writeString(dir.resolve("output.txt"), output)));
        return map;
    }
    private Map<PilotLeakCheck.ArtifactClass, List<Path>> only(PilotLeakCheck.ArtifactClass type, String text)
            throws Exception {
        return artifacts(type == PROMPT ? text : CLEAN_PROMPT, type == PACKET ? text : CLEAN_PACKET,
                type == OUTPUT ? text : CLEAN_OUTPUT);
    }
    private Path fixtureWith(String note) throws Exception {
        Path fixture = PilotPacketExportTest.fixture(temp.resolve("fixture-" + ++serial), "alpha", 1);
        ObjectNode root = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(fixture));
        root.putArray("sourceNoteTexts").add(SOURCE + " " + note);
        Files.writeString(fixture, IntegritySupport.JSON.writeValueAsString(root));
        return fixture;
    }
    private boolean exportRefused(Path fixture) {
        int run = ++serial;
        try {
            PilotPacketExport.export(List.of(fixture), temp.resolve("packets-" + run),
                    temp.resolve("sealed-" + run + ".jsonl"), CANARY, 1L);
            return false;
        } catch (PilotFixtureSource.InvalidPilotFixture exception) {
            assertThat(exception).hasMessage("Pilot packet leaks metadata: alpha");
            return true;
        }
    }
    private List<String> kinds(List<PilotLeakCheck.Hit> hits) {
        return hits.stream().map(PilotLeakCheck.Hit::kind).toList();
    }
    private Set<String> listing(Path dir) throws Exception {
        try (Stream<Path> files = Files.list(dir)) {
            return new TreeSet<>(files.map(path -> path.getFileName().toString()).toList());
        }
    }

    @Test void pilotPositivesPassScanKeyFreeScanAndExportInEveryClass() throws Exception {
        PilotKey key = key();
        for (String positive : PILOT_POSITIVES) {
            var artifacts = artifacts(positive, positive, positive);
            assertThat(PilotLeakCheck.scan(artifacts, key, keyPath(), Set.of())).as(positive).isEmpty();
            assertThat(PilotLeakCheck.scanKeyFree(artifacts, keyPath(), Set.of())).as(positive).isEmpty();
            assertThat(exportRefused(fixtureWith(positive))).as(positive).isFalse();
        }
    }

    @Test void identityNegativesHitInEveryClassAndAreRefusedByTheExport() throws Exception {
        PilotKey key = key();
        for (String negative : IDENTITY_NEGATIVES) {
            for (PilotLeakCheck.ArtifactClass type : PilotLeakCheck.ArtifactClass.values()) {
                var artifacts = only(type, negative);
                assertThat(PilotLeakCheck.scan(artifacts, key, keyPath(), Set.of())).as(negative + " " + type)
                        .extracting(PilotLeakCheck.Hit::artifactClass, PilotLeakCheck.Hit::kind)
                        .contains(tuple(type, "CONTENT_IDENTITY"));
                assertThat(PilotLeakCheck.scanKeyFree(artifacts, null, Set.of())).as(negative + " " + type)
                        .extracting(PilotLeakCheck.Hit::artifactClass, PilotLeakCheck.Hit::kind)
                        .contains(tuple(type, "CONTENT_IDENTITY"));
            }
            assertThat(exportRefused(fixtureWith(negative))).as(negative).isTrue();
        }
    }

    @Test void exportRefusesPlantedTypeAndSeverityQuestionKeys() throws Exception {
        for (String field : List.of("plantedType", "severity", "usage")) {
            Path fixture = PilotPacketExportTest.fixture(temp.resolve("keys-" + field), "alpha", 1);
            ObjectNode root = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(fixture));
            ((ObjectNode) root.path("questions").get(0).path("question")).put(field, "plain value");
            Files.writeString(fixture, IntegritySupport.JSON.writeValueAsString(root));
            assertThat(exportRefused(fixture)).as(field).isTrue();
        }
    }

    @Test void exportRefusesTheCanaryAndTheKeyPathInPacketText() throws Exception {
        assertThat(exportRefused(fixtureWith("see " + CANARY))).isTrue();
        Path fixture = fixtureWith("see " + temp.resolve("path-sealed.jsonl").toAbsolutePath());
        Path packets = temp.resolve("path-packets");
        Path sealed = temp.resolve("path-sealed.jsonl");
        List<Path> files = List.of(fixture);
        assertThatThrownBy(() -> PilotPacketExport.export(files, packets, sealed, CANARY, 1L))
                .isInstanceOf(PilotFixtureSource.InvalidPilotFixture.class)
                .hasMessage("Pilot packet leaks metadata: alpha");
        assertThat(packets).doesNotExist();
    }

    @Test void keyNeedlesStillHitAndOnlyPlantOnlyNamesArePlantedTypes() throws Exception {
        PilotKey key = key();
        Map<String, String> cases = Map.of(CANARY, "CANARY", "canary-0123*456789$abcdef", "CANARY",
                keyPath().toAbsolutePath().toString(), "KEY_PATH", KEY_FILE, "KEY_NAME");
        for (var entry : cases.entrySet())
            for (PilotLeakCheck.ArtifactClass type : PilotLeakCheck.ArtifactClass.values())
                assertThat(PilotLeakCheck.scan(only(type, entry.getKey()), key, keyPath(), Set.of()))
                        .as(entry.getKey() + " " + type)
                        .extracting(PilotLeakCheck.Hit::artifactClass, PilotLeakCheck.Hit::kind)
                        .contains(tuple(type, entry.getValue()));
        assertThat(PilotLeakCheck.scan(only(PACKET, MULTI), key, keyPath(), Set.of()))
                .extracting(PilotLeakCheck.Hit::artifactClass, PilotLeakCheck.Hit::kind, PilotLeakCheck.Hit::evidence)
                .containsExactly(tuple(PACKET, "PLANTED_TYPE", MULTI));
        assertThat(PilotLeakCheck.scan(only(PACKET, WRONG_KEY), key, keyPath(), Set.of())).isEmpty();
    }

    @Test void plantOnlyNamesArePlantedTypeMinusTheScorerVocabulary() {
        Set<String> scorer = new HashSet<>(QualityScoreFiles.TYPES);
        scorer.addAll(ClassAScoreSchemaV2.ALL_TYPES);
        scorer.addAll(List.of("NONE", "MINOR_WORDING", "MATERIAL"));
        for (ClassAScoreSchemaV2.Verdict verdict : ClassAScoreSchemaV2.Verdict.values()) scorer.add(verdict.name());
        List<String> expected = Arrays.stream(PlantedType.values()).map(Enum::name)
                .filter(name -> !scorer.contains(name)).toList();
        assertThat(PilotLeakCheck.plantOnlyTypeNames()).containsExactlyElementsOf(expected)
                .containsExactly(MULTI, "MATERIAL_AMBIGUITY_ZERO", "SOURCE_CONTRADICTION",
                        "NUMERIC_INCONSISTENCY", "WEAK_DISTRACTOR", "UNHELPFUL_EXPLANATION");
    }

    @Test void leakDetectedMessageIsACountAndAssertCleanWritesNothing() throws Exception {
        PilotKey key = key();
        var artifacts = artifacts(CLEAN_PROMPT, CANARY + " " + MULTI, LONG_EXTRA);
        Set<String> extras = Set.of(LONG_EXTRA);
        List<PilotLeakCheck.Hit> expected = PilotLeakCheck.scan(artifacts, key, keyPath(), extras);
        Set<String> before = listing(temp.resolve("k"));
        Path keyPath = keyPath();
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> PilotLeakCheck.assertClean(artifacts, key, keyPath, extras));
        assertThat(thrown).isInstanceOf(PilotLeakCheck.LeakDetected.class)
                .hasMessage("Pilot leak hits: " + expected.size());
        assertThat(expected).hasSize(3);
        assertThat(thrown.getMessage()).doesNotContain(CANARY, MULTI, LONG_EXTRA.substring(0, 20));
        assertThat(((PilotLeakCheck.LeakDetected) thrown).hits()).containsExactlyElementsOf(expected);
        assertThat(listing(temp.resolve("k"))).isEqualTo(before);
    }

    @Test void scanAndPersistReturnsScanHitsWritesThemAndNeverOverwrites() throws Exception {
        PilotKey key = key();
        var artifacts = artifacts(CLEAN_PROMPT, CANARY + " " + MULTI, LONG_EXTRA);
        Path unnormalized = artifacts.get(OUTPUT).getFirst().getParent().resolve("../"
                + artifacts.get(OUTPUT).getFirst().getParent().getFileName() + "/output.txt");
        artifacts.put(OUTPUT, List.of(unnormalized));
        Set<String> extras = Set.of(LONG_EXTRA);
        Path hits = Files.createDirectories(temp.resolve("private")).resolve("hits.jsonl");
        Set<String> beside = listing(temp.resolve("k"));
        List<PilotLeakCheck.Hit> expected = PilotLeakCheck.scan(artifacts, key, keyPath(), extras);
        List<PilotLeakCheck.Hit> returned = PilotLeakCheck.scanAndPersist(artifacts, key, keyPath(), extras, hits);
        assertThat(returned).containsExactlyElementsOf(expected);
        assertThat(returned).extracting(PilotLeakCheck.Hit::artifactClass, PilotLeakCheck.Hit::kind)
                .containsExactly(tuple(PACKET, "CANARY"), tuple(PACKET, "PLANTED_TYPE"),
                        tuple(OUTPUT, "FORBIDDEN_EXTRA"));
        byte[] body = Files.readAllBytes(hits);
        List<String> lines = new String(body, StandardCharsets.UTF_8).lines().toList();
        assertThat(new String(body, StandardCharsets.UTF_8)).endsWith("\n");
        assertThat(lines).hasSize(expected.size());
        for (int i = 0; i < lines.size(); i++) {
            JsonNode row = IntegritySupport.JSON.readTree(lines.get(i));
            List<String> fields = new ArrayList<>();
            row.fieldNames().forEachRemaining(fields::add);
            assertThat(fields).containsExactly("path", "artifactClass", "kind", "evidence");
            PilotLeakCheck.Hit hit = expected.get(i);
            assertThat(row.path("path").asText()).isEqualTo(hit.path().toAbsolutePath().normalize().toString());
            assertThat(row.path("artifactClass").asText()).isEqualTo(hit.artifactClass().name());
            assertThat(row.path("kind").asText()).isEqualTo(hit.kind());
        }
        assertThat(IntegritySupport.JSON.readTree(lines.get(2)).path("path").asText()).doesNotContain("..");
        assertThat(IntegritySupport.JSON.readTree(lines.get(2)).path("evidence").asText())
                .isEqualTo(LONG_EXTRA.substring(0, 64));
        assertThat(IntegritySupport.JSON.readTree(lines.get(0)).path("evidence").asText()).isEqualTo(CANARY);
        Path sidecar = IntegritySupport.detached(hits);
        assertThat(Files.readString(sidecar)).isEqualTo(FreezeRecord.sha256(body) + "\n");
        assertThat(IntegritySupport.detachedHash(hits)).isEqualTo(FreezeRecord.sha256(body));
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(hits))).isEqualTo("rw-------");
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(sidecar))).isEqualTo("rw-------");
        byte[] sidecarBytes = Files.readAllBytes(sidecar);
        var other = artifacts("ANTHROPIC", CLEAN_PACKET, "gpt-4.1");
        Path keyPath = keyPath();
        Set<String> none = Set.of();
        assertThatThrownBy(() -> PilotLeakCheck.scanAndPersist(other, key, keyPath, none, hits))
                .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class).hasMessage("Cannot write leak hits file");
        assertThat(Files.readAllBytes(hits)).isEqualTo(body);
        assertThat(Files.readAllBytes(sidecar)).isEqualTo(sidecarBytes);
        assertThat(listing(temp.resolve("k"))).isEqualTo(beside);
        assertThat(listing(temp.resolve("private"))).containsExactly("hits.jsonl", "hits.jsonl.sha256");
    }

    @Test void scanAndPersistOnACleanFixtureLeavesAnEmptyBodyAndItsSidecar() throws Exception {
        PilotKey key = key();
        Path hits = Files.createDirectories(temp.resolve("private")).resolve("clean-hits.jsonl");
        assertThat(PilotLeakCheck.scanAndPersist(artifacts(CLEAN_PROMPT, CLEAN_PACKET, CLEAN_OUTPUT), key,
                keyPath(), Set.of(), hits)).isEmpty();
        assertThat(Files.size(hits)).isZero();
        assertThat(Files.readString(IntegritySupport.detached(hits))).isEqualTo(FreezeRecord.sha256(new byte[0]) + "\n");
    }

    @Test void scanAndPersistWriteFailuresThrowAndKeepWhatWasThere() throws Exception {
        PilotKey key = key();
        var artifacts = artifacts("ANTHROPIC", CLEAN_PACKET, CLEAN_OUTPUT);
        Path keyPath = keyPath();
        Set<String> none = Set.of();
        Path dir = Files.createDirectories(temp.resolve("private"));
        Path orphanBody = Files.writeString(dir.resolve("orphan-body.jsonl"), "pre-existing body\n");
        assertThatThrownBy(() -> PilotLeakCheck.scanAndPersist(artifacts, key, keyPath, none, orphanBody))
                .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class).hasMessage("Cannot write leak hits file");
        assertThat(Files.readString(orphanBody)).isEqualTo("pre-existing body\n");
        assertThat(IntegritySupport.detached(orphanBody)).doesNotExist();
        Path withSidecar = dir.resolve("orphan-sidecar.jsonl");
        Files.writeString(IntegritySupport.detached(withSidecar), "pre-existing sidecar\n");
        assertThatThrownBy(() -> PilotLeakCheck.scanAndPersist(artifacts, key, keyPath, none, withSidecar))
                .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class).hasMessage("Cannot write leak hits file");
        assertThat(withSidecar).doesNotExist();
        assertThat(Files.readString(IntegritySupport.detached(withSidecar))).isEqualTo("pre-existing sidecar\n");
        Path locked = Files.createDirectories(temp.resolve("locked"));
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("r-x------"));
        Path inLocked = locked.resolve("hits.jsonl");
        try {
            assertThatThrownBy(() -> PilotLeakCheck.scanAndPersist(artifacts, key, keyPath, none, inLocked))
                    .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class).hasMessage("Cannot write leak hits file");
        } finally {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
        }
        assertThat(listing(locked)).isEmpty();
    }

    @Test void scanAndPersistRefusesKeyAliasesNullInRepoAndMissingParentBeforeCreatingAnything() throws Exception {
        PilotKey key = key();
        var artifacts = artifacts(CLEAN_PROMPT, CLEAN_PACKET, CLEAN_OUTPUT);
        Set<String> none = Set.of();
        Path ghostDir = Files.createDirectories(temp.resolve("ghost"));
        Path ghostKey = ghostDir.resolve("ghost-key.jsonl");
        Path link = Files.createSymbolicLink(temp.resolve("ghost-link"), ghostDir);
        Map<Path, String> refusals = new java.util.LinkedHashMap<>();
        refusals.put(ghostKey, "Hits file must not be the key");
        refusals.put(ghostDir.resolve("./ghost-key.jsonl"), "Hits file must not be the key");
        refusals.put(ghostDir.resolve("sub/../ghost-key.jsonl"), "Hits file must not be the key");
        refusals.put(link.resolve("ghost-key.jsonl"), "Hits file must not be the key");
        refusals.put(IntegritySupport.detached(ghostKey), "Hits file must not be the key sidecar");
        refusals.put(link.resolve("./ghost-key.jsonl.sha256"), "Hits file must not be the key sidecar");
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
        Path inRepo = repo.resolve("eng31-never-created").resolve("hits.jsonl");
        refusals.put(inRepo, "Hits file must be outside the repository");
        Path missingParent = temp.resolve("missing-dir").resolve("hits.jsonl");
        refusals.put(missingParent, "Hits file parent directory missing");
        for (var entry : refusals.entrySet()) {
            Path hits = entry.getKey();
            assertThatThrownBy(() -> PilotLeakCheck.scanAndPersist(artifacts, key, ghostKey, none, hits))
                    .as(hits.toString()).isInstanceOf(PilotLeakCheck.InvalidLeakScan.class)
                    .hasMessage(entry.getValue());
        }
        assertThatThrownBy(() -> PilotLeakCheck.scanAndPersist(artifacts, key, ghostKey, none, null))
                .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class).hasMessage("Hits file required");
        assertThat(listing(ghostDir)).isEmpty();
        assertThat(inRepo.getParent()).doesNotExist();
        assertThat(missingParent.getParent()).doesNotExist();
        Path ok = Files.createDirectories(temp.resolve("private")).resolve("ghost-hits.jsonl");
        assertThat(PilotLeakCheck.scanAndPersist(artifacts, key, ghostKey, none, ok)).isEmpty();
        assertThat(ok).exists();
    }

    @Test void scanAndPersistValidatesBeforeScanningAndScanPreconditionStillHolds() throws Exception {
        PilotKey key = key();
        var artifacts = artifacts(CLEAN_PROMPT, CLEAN_PACKET, CLEAN_OUTPUT);
        artifacts.put(OUTPUT, List.of());
        Path keyPath = keyPath();
        Set<String> none = Set.of();
        Path hits = Files.createDirectories(temp.resolve("private")).resolve("empty-output-hits.jsonl");
        assertThatThrownBy(() -> PilotLeakCheck.scanAndPersist(artifacts, key, keyPath, none, hits))
                .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class).hasMessage("Missing or empty artifact class OUTPUT");
        assertThat(listing(temp.resolve("private"))).isEmpty();
        assertThatThrownBy(() -> PilotLeakCheck.scan(artifacts, key, keyPath, none))
                .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class);
    }

    @Test void scanKeyFreeFlagsEveryKeyFreeRuleButNotTheCanaryValue() throws Exception {
        PilotKey key = key();
        Set<String> extras = Set.of(LONG_EXTRA);
        Map<String, List<Object>> cases = new java.util.LinkedHashMap<>();
        cases.put("gpt-4.1", List.of(OUTPUT, "CONTENT_IDENTITY"));
        cases.put("OPENAI", List.of(PROMPT, "AUTHOR"));
        cases.put(MULTI, List.of(PACKET, "PLANTED_TYPE"));
        cases.put("{\"authoringFamily\": 1}", List.of(OUTPUT, "PLANTED_FIELD"));
        cases.put("the plantedType field", List.of(PROMPT, "PLANTED_FIELD"));
        cases.put(LONG_EXTRA, List.of(PACKET, "FORBIDDEN_EXTRA"));
        cases.put(DEBUSSY, List.of(OUTPUT, "BRAND"));
        cases.put(CANARY, List.of(OUTPUT, "CANARY_FORMAT"));
        for (var entry : cases.entrySet()) {
            PilotLeakCheck.ArtifactClass type = (PilotLeakCheck.ArtifactClass) entry.getValue().get(0);
            assertThat(PilotLeakCheck.scanKeyFree(only(type, entry.getKey()), null, extras)).as(entry.getKey())
                    .extracting(PilotLeakCheck.Hit::artifactClass, PilotLeakCheck.Hit::kind)
                    .contains(tuple(type, entry.getValue().get(1)));
        }
        var normalizedCanary = only(OUTPUT, "canary-0123*456789$abcdef");
        assertThat(PilotLeakCheck.scan(normalizedCanary, key, keyPath(), Set.of())).extracting(PilotLeakCheck.Hit::kind)
                .containsExactly("CANARY");
        assertThat(PilotLeakCheck.scanKeyFree(normalizedCanary, keyPath(), Set.of())).isEmpty();
        assertThat(PilotLeakCheck.scanKeyFree(normalizedCanary, null, Set.of())).isEmpty();
        var exactCanary = only(PROMPT, CANARY);
        assertThat(PilotLeakCheck.scanKeyFree(exactCanary, keyPath(), Set.of()))
                .extracting(PilotLeakCheck.Hit::kind, PilotLeakCheck.Hit::evidence)
                .containsExactly(tuple("CANARY_FORMAT", CANARY));
        var keyText = only(PACKET, keyPath().toAbsolutePath().toString());
        assertThat(PilotLeakCheck.scanKeyFree(keyText, null, Set.of())).isEmpty();
        assertThat(PilotLeakCheck.scanKeyFree(keyText, keyPath(), Set.of())).extracting(PilotLeakCheck.Hit::kind)
                .containsExactly("KEY_PATH", "KEY_NAME");
        assertThat(PilotLeakCheck.scanKeyFree(only(PROMPT, "CANARY-0123456789ABCDE"), null, Set.of())).isEmpty();
    }

    @Test void caseAndBoundaryVariantsDoNotHit() throws Exception {
        for (String variant : List.of("Authoringfamily", "\"Planted\": 1", "plantedtype", "Anthropic Society")) {
            assertThat(PilotLeakCheck.scanKeyFree(only(PACKET, variant), null, Set.of())).as(variant)
                    .extracting(PilotLeakCheck.Hit::kind).doesNotContain("PLANTED_FIELD", "AUTHOR");
        }
        assertThat(PilotLeakCheck.scanKeyFree(only(PACKET, "material_ambiguity_multi"), null, Set.of())).isEmpty();
        assertThat(PilotLeakCheck.scanKeyFree(only(PACKET, "xMATERIAL_AMBIGUITY_MULTI"), null, Set.of())).isEmpty();
        assertThat(PilotLeakCheck.scanKeyFree(only(PACKET, "Anthropic Society"), null, Set.of()))
                .extracting(PilotLeakCheck.Hit::kind).containsExactly("BRAND");
        assertThat(PilotLeakCheck.scanKeyFree(only(PACKET, "AUTHOR_ANTHROPIC"), null, Set.of()))
                .extracting(PilotLeakCheck.Hit::kind).containsExactly("AUTHOR");
    }

    @Test void plantedTypeRuleAppliesToPlantOnlyNamesInPacketsOnly() throws Exception {
        PilotKey key = key();
        ObjectNode wrongKey = ClassAScoreSchemaV2Test.scorer("pilot-00001", "P");
        ClassAScoreSchemaV2Test.defect(wrongKey, WRONG_KEY, 1);
        ClassAScoreSchemaV2Test.valid(wrongKey, ClassAScoreSchemaV2Test.packet("MCQ"));
        ObjectNode minor = ClassAScoreSchemaV2Test.scorer("pilot-00002", "S");
        minor.put("ambiguityClass", "MINOR_WORDING");
        ClassAScoreSchemaV2Test.evidence(minor);
        ClassAScoreSchemaV2Test.valid(minor, ClassAScoreSchemaV2Test.packet("MCQ"));
        assertThat(wrongKey.path("criticalType").asText()).isEqualTo(WRONG_KEY);
        String output = wrongKey + "\n" + minor + "\n";
        String prompt = "criticalType is one of " + new TreeSet<>(ClassAScoreSchemaV2.ALL_TYPES)
                + "; ambiguityClass is one of NONE, MINOR_WORDING, MATERIAL; verdicts "
                + Arrays.toString(ClassAScoreSchemaV2.Verdict.values());
        var scorerArtifacts = artifacts(prompt, CLEAN_PACKET, output);
        assertThat(PilotLeakCheck.scan(scorerArtifacts, key, keyPath(), Set.of())).isEmpty();
        assertThat(PilotLeakCheck.scanKeyFree(scorerArtifacts, keyPath(), Set.of())).isEmpty();
        for (PilotLeakCheck.ArtifactClass type : List.of(OUTPUT, PROMPT)) {
            assertThat(PilotLeakCheck.scan(only(type, MULTI), key, keyPath(), Set.of())).as(type.name()).isEmpty();
            assertThat(PilotLeakCheck.scanKeyFree(only(type, MULTI), null, Set.of())).as(type.name()).isEmpty();
        }
        assertThat(PilotLeakCheck.scanKeyFree(only(PACKET, MULTI), null, Set.of()))
                .extracting(PilotLeakCheck.Hit::kind).containsExactly("PLANTED_TYPE");
        assertThat(PilotLeakCheck.scanKeyFree(only(PACKET, WRONG_KEY), null, Set.of())).isEmpty();
        assertThat(PilotLeakCheck.scan(only(PACKET, WRONG_KEY + " " + output), key, keyPath(), Set.of())).isEmpty();
    }

    @Test void scanKeyFreeIsScanWithTheCanaryValueSwappedForItsFormat() throws Exception {
        PilotKey key = key();
        Set<String> extras = Set.of(LONG_EXTRA);
        var mixed = artifacts(keyPath().toAbsolutePath() + " ANTHROPIC",
                MULTI + " " + DEBUSSY + " " + LONG_EXTRA, CANARY + " gpt-4.1");
        List<PilotLeakCheck.Hit> keyed = PilotLeakCheck.scan(mixed, key, keyPath(), extras);
        assertThat(keyed).extracting(PilotLeakCheck.Hit::artifactClass, PilotLeakCheck.Hit::kind).containsExactly(
                tuple(PROMPT, "KEY_PATH"), tuple(PROMPT, "KEY_NAME"), tuple(PROMPT, "AUTHOR"), tuple(PROMPT, "BRAND"),
                tuple(PACKET, "PLANTED_TYPE"), tuple(PACKET, "BRAND"), tuple(PACKET, "FORBIDDEN_EXTRA"),
                tuple(OUTPUT, "CANARY"), tuple(OUTPUT, "CONTENT_IDENTITY"), tuple(OUTPUT, "BRAND"));
        List<List<Object>> expected = keyed.stream().map(hit -> List.<Object>of(hit.artifactClass(),
                "CANARY".equals(hit.kind()) ? "CANARY_FORMAT" : hit.kind(), hit.path())).toList();
        List<List<Object>> keyFree = PilotLeakCheck.scanKeyFree(mixed, keyPath(), extras).stream()
                .map(hit -> List.<Object>of(hit.artifactClass(), hit.kind(), hit.path())).toList();
        assertThat(keyFree).containsExactlyElementsOf(expected);
        List<List<Object>> pathless = expected.stream()
                .filter(row -> !"KEY_PATH".equals(row.get(1)) && !"KEY_NAME".equals(row.get(1))).toList();
        List<List<Object>> noPath = PilotLeakCheck.scanKeyFree(mixed, null, extras).stream()
                .map(hit -> List.<Object>of(hit.artifactClass(), hit.kind(), hit.path())).toList();
        assertThat(noPath).containsExactlyElementsOf(pathless);
        assertThat(keyed).containsAll(PilotLeakCheck.scanKeyFree(mixed, keyPath(), extras).stream()
                .filter(hit -> !"CANARY_FORMAT".equals(hit.kind())).toList());
    }

    @Test void scanKeyFreeAcceptsAnEmptyOutputButNothingElseMissing() throws Exception {
        var dirty = artifacts("ANTHROPIC", CLEAN_PACKET, CLEAN_OUTPUT);
        dirty.put(OUTPUT, List.of());
        assertThat(PilotLeakCheck.scanKeyFree(dirty, null, Set.of()))
                .extracting(PilotLeakCheck.Hit::artifactClass, PilotLeakCheck.Hit::kind)
                .containsExactly(tuple(PROMPT, "AUTHOR"), tuple(PROMPT, "BRAND"));
        Set<String> none = Set.of();
        for (PilotLeakCheck.ArtifactClass type : PilotLeakCheck.ArtifactClass.values()) {
            var missing = artifacts(CLEAN_PROMPT, CLEAN_PACKET, CLEAN_OUTPUT);
            missing.remove(type);
            assertThatThrownBy(() -> PilotLeakCheck.scanKeyFree(missing, null, none)).as("missing " + type)
                    .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class);
            var nullList = artifacts(CLEAN_PROMPT, CLEAN_PACKET, CLEAN_OUTPUT);
            nullList.put(type, null);
            assertThatThrownBy(() -> PilotLeakCheck.scanKeyFree(nullList, null, none)).as("null " + type)
                    .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class);
        }
        for (PilotLeakCheck.ArtifactClass type : List.of(PROMPT, PACKET)) {
            var empty = artifacts(CLEAN_PROMPT, CLEAN_PACKET, CLEAN_OUTPUT);
            empty.put(type, List.of());
            assertThatThrownBy(() -> PilotLeakCheck.scanKeyFree(empty, null, none)).as("empty " + type)
                    .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class)
                    .hasMessage("Missing or empty artifact class " + type);
        }
        var shortExtra = artifacts(CLEAN_PROMPT, CLEAN_PACKET, CLEAN_OUTPUT);
        Set<String> tooShort = Set.of("short");
        assertThatThrownBy(() -> PilotLeakCheck.scanKeyFree(shortExtra, null, tooShort))
                .isInstanceOf(PilotLeakCheck.InvalidLeakScan.class);
    }

    @Test void brandRuleHitsInScanKeyFreeAndExportAndSparesContentWords() throws Exception {
        PilotKey key = key();
        var brand = only(PACKET, DEBUSSY);
        assertThat(PilotLeakCheck.scan(brand, key, keyPath(), Set.of())).extracting(PilotLeakCheck.Hit::kind)
                .containsExactly("BRAND");
        assertThat(PilotLeakCheck.scanKeyFree(brand, null, Set.of())).extracting(PilotLeakCheck.Hit::kind)
                .containsExactly("BRAND");
        assertThat(exportRefused(fixtureWith(DEBUSSY))).isTrue();
        for (String word : List.of("Gemini", "Codex Justinian", "OpenAI", "ChatGPT", "GPT")) {
            assertThat(PilotLeakCheck.scanKeyFree(only(OUTPUT, word), null, Set.of())).as(word)
                    .extracting(PilotLeakCheck.Hit::kind).contains("BRAND");
            assertThat(exportRefused(fixtureWith(word))).as(word).isTrue();
        }
        for (String word : List.of("philanthropic", "Bohr model")) {
            assertThat(PilotLeakCheck.scan(only(OUTPUT, word), key, keyPath(), Set.of())).as(word).isEmpty();
            assertThat(exportRefused(fixtureWith(word))).as(word).isFalse();
        }
    }

    @Test void exportedPacketBytesAreOrderedAndTheExporterHasNoMapOf() throws Exception {
        Path fixture = PilotPacketExportTest.fixture(temp.resolve("ordered"), "alpha", 2);
        PilotPacketExport.Export exported = PilotPacketExport.export(List.of(fixture), temp.resolve("ordered-packets"),
                temp.resolve("ordered-sealed.jsonl"), CANARY, 1L);
        String line = Files.readString(exported.packets().getFirst());
        assertThat(line).startsWith("{\"requestedQuestionCount\":");
        assertThat(line.indexOf("\"itemId\"")).isPositive().isLessThan(line.indexOf("\"question\""));
        assertThat(line.indexOf("\"placement\"")).isPositive().isLessThan(line.indexOf("\"items\""));
        assertThat(line).contains("\"items\":[{\"itemId\":\"pilot-0000");
        assertThat(count(source("PilotPacketExport.java"), "Map.of(")).isZero();
    }

    @Test void leakCheckRuleTextExistsOnce() throws Exception {
        String source = source("PilotLeakCheck.java");
        for (String token : List.of("ModelFamily.values()", "PlantedType.values()", "Files.readString(",
                "\"AUTHOR\"", "\"PLANTED_TYPE\"", "\"PLANTED_FIELD\"", "\"FORBIDDEN_EXTRA\"",
                "\"CONTENT_IDENTITY\"", "\"BRAND\""))
            assertThat(count(source, token)).as(token).isEqualTo(1);
        assertThat(count(source, "\"" + ModelFamilyRenameTest.OLD_OPENAI + "\"")).isEqualTo(1);
        assertThat(count(source, "\"" + ModelFamilyRenameTest.OLD_ANTHROPIC + "\"")).isEqualTo(1);
        assertThat(count("a(\"BRAND\"); // \"BRAND\"\n b(\"BRAND\");", "\"BRAND\"")).isEqualTo(2);
        assertThat(count("Map.of(1, 2)", "Map.of(")).isEqualTo(1);
    }

    private static String source(String file) throws Exception {
        Path dir = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())
                .resolve("backend/src/test/java/com/studysnap/backend/benchmark");
        return Files.readString(dir.resolve(file));
    }
    private static int count(String source, String token) {
        String code = ModelFamilyRenameTest.stripComments(source);
        int found = 0;
        for (int at = code.indexOf(token); at >= 0; at = code.indexOf(token, at + token.length())) found++;
        return found;
    }
}
