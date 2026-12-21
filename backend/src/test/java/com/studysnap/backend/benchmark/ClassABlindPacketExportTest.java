package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.entity.LearnerLevel;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Answer-key, format, placement and strict-score mutants for preregistration section 7. */
class ClassABlindPacketExportTest {
    private static final String BASELINE = "BASELINE_MINI";
    private static final String CANDIDATE = "LUNA";
    private static final String CASE = "case-1";
    private static final String NOTE = "Membranes surround cells.";
    private static final String EXPLANATION = "The membrane is the boundary.";
    private static final String QUESTION = "What surrounds cells?";
    private static final String MCQ = "MCQ";
    @TempDir Path temp;
    private final ObjectMapper json = new ObjectMapper();

    private ClassACaseManifest.Case fixture(String id, ClassACaseManifest.Subgroup subgroup) {
        var source = new ClassACaseManifest.Source("Cells", NOTE, "Boundary", List.of("membrane"),
                List.of("cells"), "Biology", "Biology", null, LearnerLevel.COLLEGE);
        return new ClassACaseManifest.Case(id,
                subgroup == null ? ClassACaseManifest.Workflow.NOTE_ADAPTIVE
                        : ClassACaseManifest.Workflow.LONG_EXAM,
                "synthetic", LearnerLevel.COLLEGE, null, "Biology", false,
                List.of(source), 1, null, false, subgroup);
    }

    private JsonNode question(String format) {
        ObjectNode row = json.createObjectNode();
        row.put("question", QUESTION);
        row.put("questionFormat", format);
        row.put("explanation", EXPLANATION);
        if (List.of("IDENTIFICATION", "SHORT_ANSWER", "FILL_IN_THE_BLANK", "FREE_TEXT").contains(format)) {
            row.putArray("choices");
            row.putArray("acceptableAnswers").add("membrane");
        } else if ("ENUMERATION".equals(format)) {
            row.putArray("choices");
            row.putArray("acceptableAnswerGroups").addArray().add("membrane");
        } else {
            var choices = row.putArray("choices").add("membrane").add("nucleus");
            if (!"TRUE_FALSE".equals(format)) choices.add("cytoplasm").add("cell wall");
            row.put("correctIndex", 0);
            if ("MULTI_SELECT".equals(format)) row.putArray("correctIndices").add(0).add(2);
        }
        return row;
    }

    private List<ClassABlindPacketExport.Output> outputs(String id, String format) {
        JsonNode questions = json.createArrayNode().add(question(format));
        return List.of(new ClassABlindPacketExport.Output(id, BASELINE, questions),
                new ClassABlindPacketExport.Output(id, CANDIDATE, questions));
    }

    @Test void whollyExcludedSubgroupHasNoPacketAndIsSealedInPlacement() throws Exception {
        verifyOmittedGroup(List.of(fixture("gone-1", ClassACaseManifest.Subgroup.DIRECT),
                fixture("gone-2", ClassACaseManifest.Subgroup.DIRECT),
                fixture("kept", ClassACaseManifest.Subgroup.LONG_EXAM_POOL)),
                "LONG_EXAM_DIRECT", "LONG_EXAM_LONG_EXAM_POOL", List.of("gone-1", "gone-2"));
    }

    @Test void whollyExcludedWorkflowHasNoPacketAndIsSealedInPlacement() throws Exception {
        verifyOmittedGroup(List.of(fixture("gone-1", null),
                fixture("kept", ClassACaseManifest.Subgroup.LONG_EXAM_POOL)),
                "NOTE_ADAPTIVE", "LONG_EXAM_LONG_EXAM_POOL", List.of("gone-1"));
    }

    private void verifyOmittedGroup(List<ClassACaseManifest.Case> cases, String absent,
            String present, List<String> excludedIds) throws Exception {
        PlacementSecret secret = PlacementSecretTest.fixed();
        var exported = ClassABlindPacketExport.export(cases, outputs("kept", MCQ), BASELINE, CANDIDATE,
                temp.resolve("whole-packets"), temp.resolve("whole-key.jsonl"),
                "CLASS_A:" + BASELINE + "-" + CANDIDATE, secret, secret.commitment());
        assertThat(Files.exists(temp.resolve("whole-packets").resolve(absent + ".jsonl"))).isFalse();
        assertThat(Files.exists(temp.resolve("whole-packets").resolve(present + ".jsonl"))).isTrue();
        assertThat(exported.excluded()).containsOnlyKeys(excludedIds.toArray(String[]::new));
        assertThat(exported.excluded().values()).containsOnly("MISSING_ARM_OUTPUT");
        PlacementSidecar.Reveal placement = PlacementSidecar.load(PlacementSidecar.beside(exported.armKey()));
        assertThat(placement.groups()).extracting(PlacementSidecar.Group::groupKey).containsExactly(present);
        assertThat(placement.excluded()).extracting(PlacementSidecar.Excluded::caseId)
                .containsExactlyElementsOf(excludedIds);
        assertThat(placement.excluded()).extracting(PlacementSidecar.Excluded::reason)
                .containsOnly(PlacementSidecar.MISSING_ARM_OUTPUT);
        List<String> exclusionLines = Files.readAllLines(exported.exclusions());
        assertThat(exclusionLines).hasSize(excludedIds.size());
        for (int index = 0; index < excludedIds.size(); index++) {
            JsonNode row = json.readTree(exclusionLines.get(index));
            assertThat(row.path("caseId").asText()).isEqualTo(excludedIds.get(index));
            assertThat(row.path("reason").asText()).isEqualTo(PlacementSidecar.MISSING_ARM_OUTPUT);
        }
    }

    @ParameterizedTest @ValueSource(strings = {MCQ, "MULTI_SELECT", "MATCHING", "ASSERTION_REASON",
            "TRUE_FALSE", "IDENTIFICATION", "ENUMERATION", "SHORT_ANSWER", "FILL_IN_THE_BLANK", "FREE_TEXT"})
    void everyDeliveredQuestionFormatKeepsItsKeyAndExplanationVisible(String format) throws Exception {
        Path packetDir = temp.resolve("packets-" + format);
        Path keyPath = temp.resolve("keys-" + format + ".jsonl");
        var exported = ClassABlindPacketExport.export(List.of(fixture(CASE, null)), outputs(CASE, format),
                BASELINE, CANDIDATE, packetDir, keyPath, 7L);
        String body = Files.readString(exported.packets().getFirst());
        assertThat(body).contains(NOTE, QUESTION, EXPLANATION, "keyedAnswer", format);
        assertThat(body).doesNotContain(BASELINE, CANDIDATE, "gpt-", "tokenCount");
        assertThat(Files.readString(keyPath)).contains(BASELINE, CANDIDATE, format);
        assertThat(exported.itemCount()).isEqualTo(2);
    }

    @Test void aFailedOrShortArmIsExcludedAndRecordedWithoutAbortingTheOtherPairs() throws Exception {
        List<ClassACaseManifest.Case> fixtures = List.of(fixture("ok-1", null), fixture("failed-2", null), fixture("short-3", null));
        List<ClassABlindPacketExport.Output> outputs = new ArrayList<>(outputs("ok-1", MCQ));
        outputs.add(new ClassABlindPacketExport.Output("failed-2", BASELINE, json.createArrayNode().add(question(MCQ))));
        outputs.add(new ClassABlindPacketExport.Output("short-3", BASELINE, json.createArrayNode().add(question(MCQ))));
        outputs.add(new ClassABlindPacketExport.Output("short-3", CANDIDATE, json.createArrayNode()));
        var exported = ClassABlindPacketExport.export(fixtures, outputs, BASELINE, CANDIDATE,
                temp.resolve("excl"), temp.resolve("excl-key.jsonl"), 9L);
        assertThat(exported.excluded()).containsEntry("failed-2", "MISSING_ARM_OUTPUT").containsEntry("short-3", "SHORT_DELIVERY");
        assertThat(exported.itemCount()).isEqualTo(2);
        String packet = Files.readString(exported.packets().getFirst());
        assertThat(packet).doesNotContain("failed-2", "short-3");
        String exclusions = Files.readString(exported.exclusions());
        assertThat(exclusions).isEqualTo("{\"caseId\":\"failed-2\",\"reason\":\"MISSING_ARM_OUTPUT\"}\n"
                + "{\"caseId\":\"short-3\",\"reason\":\"SHORT_DELIVERY\"}\n");
        assertThat(exported.exclusions().getParent()).isEqualTo(exported.armKey().getParent());
        assertThat(exported.exclusions().startsWith(temp.resolve("excl"))).isFalse();
    }

    @Test void scopedExportWritesOrderedExclusionsBytes() throws Exception {
        Path root = Files.createDirectories(temp.resolve("scoped"));
        Path manifest = root.resolve("class-a.jsonl");
        List<ClassACaseManifest.Case> cases = List.of(
                scopedFixture("ok-1"), scopedFixture("failed-2"), scopedFixture("short-3"));
        Map<String, String> hashes = new LinkedHashMap<>();
        List<String> raw = new ArrayList<>();
        for (ClassACaseManifest.Case item : cases) {
            String line = IntegritySupport.JSON.writeValueAsString(item);
            raw.add(line);
            hashes.put(item.caseId(), FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(manifest, String.join("\n", raw) + "\n");
        String exportId = "CLASS_A:BASELINE_MINI-LUNA";
        PlacementSecret secret = PlacementSecretTest.fixed();
        FreezeRecord base = PlacementFreezeRecordTest.record(Map.of(exportId, secret.commitment()));
        Map<String, String> suites = new LinkedHashMap<>();
        for (int index = 0; index < 10; index++) suites.put("suite" + index,
                index % 2 == 0 ? "NOTE_ADAPTIVE" : "TEACHER_QUIZ");
        FreezeRecord freezeRecord = new FreezeRecord(base.gitCommit(), base.preregistrationSha256(),
                base.parametersSha256(), Map.of(manifest.toAbsolutePath().toString(), FreezeRecord.sha256(manifest)),
                base.prompts(), Map.of(BASELINE, new FreezeRecord.Arm("synthetic", List.of("NOTE_ADAPTIVE")),
                        "BASELINE_41", new FreezeRecord.Arm("synthetic", List.of("TEACHER_QUIZ")),
                        CANDIDATE, new FreezeRecord.Arm("synthetic", List.of("NOTE_ADAPTIVE"))),
                Map.of("interactive", "synthetic"), base.ownerApprovalDate(), base.recheckEligibleFailureClasses(),
                base.evidenceMappingSha256(), suites, Map.of("NOTE_ADAPTIVE", BigDecimal.ONE,
                        "TEACHER_QUIZ", BigDecimal.ONE),
                base.placementCommitments());
        Path freeze = PlacementFreezeRecordTest.write(root.resolve("freeze"), freezeRecord);
        String freezeHash = FreezeRecord.sha256(freeze);
        ClassABlindPacketExport.ArmSource baseline = scopedSource(root, BASELINE, freezeHash, hashes);
        ClassABlindPacketExport.ArmSource candidate = scopedSource(root, CANDIDATE, freezeHash, hashes);
        Stage1Receipt.CaseRow failedBaseline = baseline.receipt().cases().stream()
                .filter(row -> row.id().equals("failed-2")).findFirst().orElseThrow();
        assertThat(failedBaseline.state()).isEqualTo(CaseArmOutcome.State.FAILED);
        assertThat(failedBaseline.failureClass()).isEqualTo("SCHEMA_OR_PARSE");
        assertThat(DeliveredOutputs.read(baseline.deliveredOutputs(), baseline.receipt()).stream()
                .filter(line -> line.caseId().equals("failed-2")).findFirst().orElseThrow()
                .content().isNull()).isTrue();
        assertThat(candidate.receipt().cases().stream().filter(row -> row.id().equals("failed-2"))
                .findFirst().orElseThrow().finalSuccess()).isTrue();
        var exported = ClassABlindPacketExport.exportScoped(baseline, candidate, BASELINE, CANDIDATE,
                root.resolve("packets"), root.resolve("arm.jsonl"), freeze, manifest, exportId, secret);
        assertThat(exported.excluded()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "failed-2", "MISSING_ARM_OUTPUT", "short-3", "MISSING_ARM_OUTPUT"));
        assertThat(Files.readString(exported.exclusions())).isEqualTo(
                "{\"caseId\":\"failed-2\",\"reason\":\"MISSING_ARM_OUTPUT\"}\n"
                + "{\"caseId\":\"short-3\",\"reason\":\"MISSING_ARM_OUTPUT\"}\n");
    }

    private ClassACaseManifest.Case scopedFixture(String id) {
        var source = new ClassACaseManifest.Source("Cells", NOTE, "Boundary", List.of("membrane"),
                List.of("cells"), "Biology", "Biology", null, LearnerLevel.COLLEGE);
        return new ClassACaseManifest.Case(id, ClassACaseManifest.Workflow.NOTE_ADAPTIVE,
                "synthetic", LearnerLevel.COLLEGE, null, "Biology", false,
                List.of(source), 2, null, false, null);
    }

    private ClassABlindPacketExport.ArmSource scopedSource(Path root, String arm, String freezeHash,
            Map<String, String> hashes) throws Exception {
        Path delivered = root.resolve(arm + "-delivered.jsonl");
        List<String> lines = new ArrayList<>();
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        for (String id : List.of("ok-1", "failed-2", "short-3")) {
            String failure = BASELINE.equals(arm) && "failed-2".equals(id) ? "SCHEMA_OR_PARSE"
                    : CANDIDATE.equals(arm) && "short-3".equals(id) ? "SHORT_DELIVERY" : null;
            CaseArmOutcome.State state = failure == null
                    ? CaseArmOutcome.State.COMPLETE : CaseArmOutcome.State.FAILED;
            JsonNode content = failure == null
                    ? json.createArrayNode().add(question(MCQ)).add(question(MCQ)) : null;
            String line = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(id,
                    "NOTE_ADAPTIVE", arm, hashes.get(id), 0, state, failure, content));
            lines.add(line);
            rows.add(new Stage1Receipt.CaseRow(id, "NOTE_ADAPTIVE", hashes.get(id), state,
                    failure == null, failure == null, failure, BigDecimal.ONE, BigDecimal.ONE,
                    List.of(new Stage1Receipt.Signal(failure == null ? "SUCCESS" : failure, 1, 1, 200)),
                    List.of("e".repeat(64)), FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)),
                    "SHORT_DELIVERY".equals(failure) ? 1 : null, null));
        }
        Files.writeString(delivered, String.join("\n", lines) + "\n");
        Stage1Receipt receipt = new Stage1Receipt("a".repeat(40), freezeHash, arm, "synthetic",
                StageCapLedger.Stage.STAGE_1, Instant.EPOCH, Instant.EPOCH, 1, false, "c".repeat(64),
                List.copyOf(rows), Map.of(), FreezeRecord.sha256(delivered));
        return new ClassABlindPacketExport.ArmSource(receipt, delivered, null, null);
    }

    @Test void exclusionsRowBuilderCannotUseUnorderedMapOf() throws Exception {
        Path sourcePath = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())
                .resolve("backend/src/test/java/com/studysnap/backend/benchmark/ClassABlindPacketExport.java");
        String source = Files.readString(sourcePath);
        assertThat(source).doesNotContain("Map.of(CASE_ID_FIELD");
        String rowBuilder = source.substring(source.indexOf("List<String> excludedLines = new ArrayList<>()"),
                source.indexOf("if (sealed) created.add(exclusionsPath)"));
        assertThat(rowBuilder).doesNotContain("Map.of(");
    }

    @Test void sameSeedIsByteIdenticalAndLongExamSubgroupsStaySeparate() throws Exception {
        List<ClassACaseManifest.Case> fixtures = new ArrayList<>();
        List<ClassABlindPacketExport.Output> outputs = new ArrayList<>();
        for (ClassACaseManifest.Subgroup subgroup : ClassACaseManifest.Subgroup.values()) {
            String id = "long-" + subgroup.name();
            fixtures.add(fixture(id, subgroup));
            outputs.addAll(outputs(id, MCQ));
        }
        var one = ClassABlindPacketExport.export(fixtures, outputs, BASELINE, CANDIDATE,
                temp.resolve("first"), temp.resolve("first-key.jsonl"), 42L);
        var two = ClassABlindPacketExport.export(fixtures.reversed(), outputs.reversed(), BASELINE, CANDIDATE,
                temp.resolve("second"), temp.resolve("second-key.jsonl"), 42L);
        assertThat(one.packets()).hasSize(3);
        for (int index = 0; index < 3; index++)
            assertThat(Files.readString(one.packets().get(index)))
                    .isEqualTo(Files.readString(two.packets().get(index)));
        assertThat(Files.readString(one.armKey())).isEqualTo(Files.readString(two.armKey()));
        assertThat(one.packets().stream().map(path -> path.getFileName().toString()))
                .containsExactlyInAnyOrder("LONG_EXAM_DIRECT.jsonl", "LONG_EXAM_LONG_EXAM_POOL.jsonl",
                        "LONG_EXAM_BOARD_EXAM_POOL.jsonl");
    }

    @Test void packetLeaksAndSupplementalScoreFieldsAreRefused() throws Exception {
        var fixture = fixture(CASE, null);
        var output = ClassABlindPacketExport.export(List.of(fixture), outputs(CASE, MCQ),
                BASELINE, CANDIDATE, temp.resolve("packet"), temp.resolve("key.jsonl"), 1L);
        List<String> lines = Files.readAllLines(output.armKey());
        List<String> scores = new ArrayList<>();
        for (String line : lines) {
            String id = json.readTree(line).path("id").asText();
            ObjectNode score = json.createObjectNode();
            score.put("id", id).put("reviewerId", "reviewer").put("round", "PRIMARY")
                    .put("factuallyCorrect", "YES").put("grounding", "GROUNDED")
                    .put("critical", false).putNull("criticalType");
            score.put("distractorPlausibility", 3).put("modeAlignment", 3)
                    .put("cognitiveDemand", 3).put("clarity", 3).put("faithfulness", 3)
                    .put("seriousGiveaway", false).putNull("giveawayPattern");
            scores.add(score.toString());
        }
        Path scoreFile = temp.resolve("scores.jsonl");
        Files.write(scoreFile, scores);
        assertThat(ClassABlindPacketExport.loadAndValidateScores(output.armKey(), scoreFile)).hasSize(2);
        ObjectNode extra = (ObjectNode) json.readTree(scores.getFirst());
        extra.put("teachingValue", 5);
        scores.set(0, extra.toString());
        Files.write(scoreFile, scores);
        assertThatThrownBy(() -> ClassABlindPacketExport.loadAndValidateScores(output.armKey(), scoreFile))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Score fields differ");
        for (String leak : List.of("The model chose this answer", "baseline arm selected")) {
            JsonNode normal = json.createArrayNode().add(question(MCQ).deepCopy());
            ((ObjectNode) normal.get(0)).put("question", leak);
            List<ClassABlindPacketExport.Output> safe = List.of(
                    new ClassABlindPacketExport.Output(CASE, BASELINE, normal),
                    new ClassABlindPacketExport.Output(CASE, CANDIDATE, normal));
            ClassABlindPacketExport.export(List.of(fixture), safe, BASELINE, CANDIDATE,
                    temp.resolve("safe-" + safe.hashCode()), temp.resolve("safe-" + safe.hashCode() + "-key.jsonl"), 1L);
        }
        for (String leak : List.of("tokenCount was 50", "gpt-4.1 chose this")) {
            JsonNode leaking = json.createArrayNode().add(question(MCQ).deepCopy());
            ((ObjectNode) leaking.get(0)).put("question", leak);
            List<ClassABlindPacketExport.Output> leaky = List.of(
                    new ClassABlindPacketExport.Output(CASE, BASELINE, leaking),
                    new ClassABlindPacketExport.Output(CASE, CANDIDATE, leaking));
            assertThatThrownBy(() -> ClassABlindPacketExport.export(List.of(fixture), leaky,
                    BASELINE, CANDIDATE, temp.resolve("leaky"), temp.resolve("leaky-key.jsonl"), 1L))
                    .isInstanceOf(ClassABlindPacketExport.InvalidPacket.class);
        }
        Path repoFile = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())
                .resolve("backend/src/test/java/com/studysnap/backend/benchmark/leaky.jsonl");
        assertThatThrownBy(() -> ClassABlindPacketExport.export(List.of(fixture), outputs(CASE, MCQ),
                BASELINE, CANDIDATE, repoFile, temp.resolve("repo-key.jsonl"), 1L))
                .isInstanceOf(ClassABlindPacketExport.InvalidPacket.class);
    }
}
