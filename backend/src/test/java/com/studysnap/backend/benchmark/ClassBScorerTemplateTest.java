package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.dto.CompanionMentorTip;
import com.studysnap.backend.dto.CompanionSection;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import com.studysnap.backend.service.model.CompanionGenerationContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Synthetic, key-free contract guard for the frozen class-B scorer instruments. */
class ClassBScorerTemplateTest {
    private static final String RESOURCE_DIR = "backend/src/test/resources/benchmark";
    private static final String TEMPLATE_PREFIX = "classb-scorer-template-";
    private static final String TEMPLATE_SUFFIX = ".txt";
    private static final String SIDECAR_SUFFIX = ".sha256";
    private static final String JSONL_SUFFIX = ".jsonl";
    private static final String PACKET_MARKER = "{{PACKET_JSONL}}";
    private static final String ITEM_MARKER = "<itemId>";
    private static final String WORKFLOW_MARKER = "<workflow>";
    private static final String MODEL_PREFIX = "MODEL_";
    private static final String ROLE_P = "P";
    private static final String ROLE_S = "S";
    private static final String REVIEWER_P = "reviewer P";
    private static final String REVIEWER_S = "reviewer S";
    private static final String REASON_FIELD = "reasonCode";
    private static final String NO_CRITICAL_FIELD = "noCriticalMisleading";
    private static final String RECORDING = "RECORDING\n";
    private static final String OUTPUT = "\nOUTPUT\n";
    private static final String STUDY_TIP = "STUDY_TIP";
    private static final String ANSWERABILITY_FIELD = "\"answerableFromCompanion\":false";
    private static final String CRITICAL_FIELD = "critical";
    private static final String SCORER_FIELD = "scorerId";
    private static final String DESCRIPTION = "Description";
    private static final String ZERO_HASH = "0".repeat(64);
    private static final String BAD_REASON = "UNGROUNDED";
    private static final String CRITICAL_REASON = "CRITICAL_MISLEADING";
    private static final List<String> ROLES = List.of(ROLE_P, ROLE_S);
    private static final List<String> FIELDS = List.of("itemId", "workflow", "round", SCORER_FIELD,
            "scorerKind", "taskFulfilled", "grounded", "actionable", NO_CRITICAL_FIELD,
            CRITICAL_FIELD, REASON_FIELD, "borderline", "adjudication");
    private static final Pattern QUOTED_FIELD = Pattern.compile("\"([a-z][A-Za-z]*)\"");
    private static final Pattern HIDDEN_TERM = Pattern.compile("(?i)\\b(?:stratum|sourceLevel|"
            + "answerableFromCompanion|answerable|baseline|candidate|arm|gpt|luna|sol|openai|"
            + "codex|claude|anthropic)\\b");
    private static final Pattern EXAMPLE_ROW = Pattern.compile("(?m)^\\{\"itemId\".*}$");

    static final class InvalidTemplate extends RuntimeException {
        InvalidTemplate(String message) { super(message); }
    }

    @TempDir Path temp;

    @Test void sidecarHashesMatchBothFrozenTemplatesAndRejectCorruption() throws Exception {
        for (String role : ROLES) {
            byte[] bytes = templateBytes(role);
            String expected = sidecar(role);
            assertThat(FreezeRecord.sha256(bytes)).as(role + " template SHA-256").isEqualTo(expected);
            assertThatThrownBy(() -> requireHash(bytes, ZERO_HASH, role))
                    .as(role + " corrupted sidecar mutant").isInstanceOf(InvalidTemplate.class)
                    .hasMessageContaining("SHA-256 mismatch");
        }
    }

    @Test void eachWorkflowPacketRendersSeparatelyWithoutUnresolvedMarkers() throws Exception {
        Packets packets = packets();
        for (String role : ROLES) {
            byte[] template = templateBytes(role);
            for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values()) {
                Path file = packets.directory().resolve(workflow + JSONL_SUFFIX);
                byte[] packet = Files.readAllBytes(file);
                String rendered = new String(ScorerPromptRender.renderBytes(template, packet), StandardCharsets.UTF_8);
                List<String> lines = Files.readAllLines(file);
                assertThat(lines).as(workflow + " exported packet lines").isNotEmpty();
                for (String line : lines) assertThat(rendered).as(role + " " + workflow + " packet line")
                        .contains(line);
                assertThat(rendered).as(role + " " + workflow + " leftover template marker")
                        .doesNotContain("{{", "@@");
                assertThat(count(rendered, ITEM_MARKER)).as(role + " " + workflow + " example item markers")
                        .isEqualTo(2);
                assertThat(count(rendered, WORKFLOW_MARKER)).as(role + " " + workflow + " example workflow markers")
                        .isEqualTo(2);
                assertThat(exampleRows(rendered)).as(role + " " + workflow + " only example placeholders")
                        .hasSize(2).allSatisfy(row -> assertThat(row)
                                .contains(ITEM_MARKER, WORKFLOW_MARKER));
            }
            byte[] duplicated = (new String(template, StandardCharsets.UTF_8) + PACKET_MARKER)
                    .getBytes(StandardCharsets.UTF_8);
            assertThatThrownBy(() -> ScorerPromptRender.renderBytes(duplicated, new byte[0]))
                    .as(role + " duplicated packet marker mutant")
                    .isInstanceOf(ScorerPromptRender.InvalidPrompt.class)
                    .hasMessageContaining("Exactly one packet placeholder");
        }
        assertThat(Files.readAllLines(packets.directory().resolve(STUDY_TIP + JSONL_SUFFIX)))
                .as("Study tip uses several separate fixture pairs").hasSize(3);
    }

    @Test void templateTextContainsNoHiddenOrIdentityTerms() throws Exception {
        for (String role : ROLES) {
            String source = template(role);
            assertThat(HIDDEN_TERM.matcher(source).find()).as(role + " hidden or identity term").isFalse();
            assertThat(HIDDEN_TERM.matcher(source + "\nstratum").find())
                    .as(role + " stratum mutant").isTrue();
        }
    }

    @Test void renderedPacketsHideFixtureValues() throws Exception {
        Packets packets = packets();
        for (String role : ROLES) {
            byte[] template = templateBytes(role);
            for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values()) {
                String rendered = new String(ScorerPromptRender.renderBytes(template,
                        Files.readAllBytes(packets.directory().resolve(workflow + JSONL_SUFFIX))),
                        StandardCharsets.UTF_8);
                for (ClassBCaseManifest.Case fixture : packets.fixtures()) {
                    assertThat(rendered).as(role + " hidden stratum " + fixture.fixtureId())
                            .doesNotContain(fixture.stratum());
                    if (fixture.sourceLevel() != null)
                        assertThat(rendered).as(role + " hidden source level " + fixture.fixtureId())
                                .doesNotContain(fixture.sourceLevel().name());
                }
                assertThat(rendered).as(role + " hidden Ask answerability field and value")
                        .doesNotContain(ANSWERABILITY_FIELD);
            }
        }
    }

    @Test void recordingSectionNamesExactlyValidatorFieldsAndEveryReasonCode() throws Exception {
        for (String role : ROLES) {
            String source = template(role);
            String section = recording(source);
            List<String> found = recordingFields(source);
            assertThat(found).as(role + " recording field names").containsExactlyElementsOf(FIELDS);
            for (ClassBScoreFiles.ReasonCode code : ClassBScoreFiles.ReasonCode.values())
                assertThat(section).as(role + " reason code " + code).contains(code.name());
            String misspelled = source.replace("\"" + NO_CRITICAL_FIELD + "\", \"critical\"",
                    "\"noCriticalMisleadng\", \"critical\"");
            assertThat(misspelled).as(role + " fourth dimension mutant was applied").isNotEqualTo(source);
            assertThat(recordingFields(misspelled))
                    .as(role + " misspelled fourth dimension mutant")
                    .isNotEqualTo(FIELDS);
        }
    }

    @Test void bothExampleRowsValidateAndThreeSemanticMutantsFail() throws Exception {
        Packets packets = packets();
        for (String role : ROLES) {
            String scorer = MODEL_PREFIX + role;
            List<String> rows = substitutedRows(template(role), packets.export().manifest());
            assertThat(validateRows(rows, packets.export().manifest(), scorer, role).scores())
                    .as(role + " accepted example rows").hasSize(2);
            ObjectNode failed = (ObjectNode) IntegritySupport.JSON.readTree(rows.get(1));
            failed.putNull(REASON_FIELD);
            assertRejected(List.of(rows.get(0), failed.toString()), packets.export().manifest(), scorer,
                    role + " null failed reasonCode");
            failed = (ObjectNode) IntegritySupport.JSON.readTree(rows.get(1));
            failed.put(CRITICAL_FIELD, false);
            assertRejected(List.of(rows.get(0), failed.toString()), packets.export().manifest(), scorer,
                    role + " critical equals noCriticalMisleading");
            failed = (ObjectNode) IntegritySupport.JSON.readTree(rows.get(1));
            failed.put(REASON_FIELD, BAD_REASON);
            assertRejected(List.of(rows.get(0), failed.toString()), packets.export().manifest(), scorer,
                    role + " wrong critical reasonCode");
            assertThat(rows.get(1)).as(role + " critical example reasonCode")
                    .contains("\"" + REASON_FIELD + "\":\"" + CRITICAL_REASON + "\"");
            String changedExample = template(role).replace("\"" + REASON_FIELD + "\":\"" + CRITICAL_REASON + "\"",
                    "\"" + REASON_FIELD + "\":\"" + BAD_REASON + "\"");
            assertThat(changedExample).as(role + " changed example reasonCode mutant")
                    .isNotEqualTo(template(role));
            assertRejected(substitutedRows(changedExample, packets.export().manifest()),
                    packets.export().manifest(), scorer, role + " changed example reasonCode");
        }
    }

    @Test void rolesDifferOnlyByLetterAndExamplesUseMatchingScorerIds() throws Exception {
        String p = template(ROLE_P);
        String s = template(ROLE_S);
        assertThat(p.replace(MODEL_PREFIX + ROLE_P, MODEL_PREFIX + ROLE_S)
                .replace(REVIEWER_P, REVIEWER_S))
                .as("P/S role-only text").isEqualTo(s);
        for (String role : ROLES) {
            for (String row : exampleRows(template(role))) {
                ObjectNode example = (ObjectNode) IntegritySupport.JSON.readTree(row
                        .replace(ITEM_MARKER, "blind-00001").replace(WORKFLOW_MARKER, STUDY_TIP));
                assertThat(example.path(SCORER_FIELD).asText()).as(role + " example scorerId")
                        .isEqualTo(MODEL_PREFIX + role);
            }
        }
        String badS = s.replace(MODEL_PREFIX + ROLE_S, MODEL_PREFIX + ROLE_P);
        assertThat(p.replace(MODEL_PREFIX + ROLE_P, MODEL_PREFIX + ROLE_S)
                .replace(REVIEWER_P, REVIEWER_S))
                .as("S example MODEL_P mutant").isNotEqualTo(badS);
    }

    private byte[] templateBytes(String role) throws Exception {
        Path path = templatePath(role);
        if (!Files.isRegularFile(path)) throw new InvalidTemplate(role + " scorer template missing: " + path);
        return Files.readAllBytes(path);
    }

    private String template(String role) throws Exception {
        return new String(templateBytes(role), StandardCharsets.UTF_8);
    }

    private Path templatePath(String role) {
        return StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())
                .resolve(RESOURCE_DIR).resolve(TEMPLATE_PREFIX + role + TEMPLATE_SUFFIX);
    }

    private String sidecar(String role) throws Exception {
        Path path = templatePath(role).resolveSibling(TEMPLATE_PREFIX + role + TEMPLATE_SUFFIX + SIDECAR_SUFFIX);
        if (!Files.isRegularFile(path)) throw new InvalidTemplate(role + " scorer sidecar missing: " + path);
        return Files.readString(path).trim();
    }

    private static void requireHash(byte[] bytes, String expected, String role) {
        if (!FreezeRecord.sha256(bytes).equals(expected))
            throw new InvalidTemplate(role + " template SHA-256 mismatch");
    }

    private static String recording(String source) {
        int start = source.indexOf(RECORDING);
        int end = source.indexOf(OUTPUT, start);
        if (start < 0 || end < 0) throw new InvalidTemplate("RECORDING section missing");
        return source.substring(start + RECORDING.length(), end);
    }

    private static List<String> recordingFields(String source) {
        String fieldLine = recording(source).lines().filter(line -> line.startsWith("\"itemId\""))
                .findFirst().orElseThrow(() -> new InvalidTemplate("Missing 13-field recording line"));
        Matcher matcher = QUOTED_FIELD.matcher(fieldLine);
        List<String> found = new ArrayList<>();
        while (matcher.find()) found.add(matcher.group(1));
        return found;
    }

    private static List<String> exampleRows(String source) {
        Matcher matcher = EXAMPLE_ROW.matcher(source);
        List<String> rows = new ArrayList<>();
        while (matcher.find()) rows.add(matcher.group());
        if (rows.size() != 2) throw new InvalidTemplate("Exactly two example score rows required");
        for (String row : rows)
            if (count(row, ITEM_MARKER) != 1 || count(row, WORKFLOW_MARKER) != 1)
                throw new InvalidTemplate("Example score row placeholders missing or duplicated");
        return rows;
    }

    private static int count(String source, String token) {
        int found = 0;
        for (int at = source.indexOf(token); at >= 0; at = source.indexOf(token, at + token.length())) found++;
        return found;
    }

    private static List<String> substitutedRows(String source, List<ClassBScoreFiles.BlindItem> manifest) {
        List<String> examples = exampleRows(source);
        return List.of(examples.get(0).replace(ITEM_MARKER, manifest.get(0).itemId())
                        .replace(WORKFLOW_MARKER, manifest.get(0).workflow().name()),
                examples.get(1).replace(ITEM_MARKER, manifest.get(1).itemId())
                        .replace(WORKFLOW_MARKER, manifest.get(1).workflow().name()));
    }

    private ClassBScoreFiles.Validated validateRows(List<String> rows,
            List<ClassBScoreFiles.BlindItem> manifest, String scorer, String label) throws Exception {
        Path file = temp.resolve("score-" + label.replace(' ', '-') + JSONL_SUFFIX);
        Files.writeString(file, String.join("\n", rows) + "\n");
        return ClassBScoreFiles.validate(file, manifest, Map.of(scorer, ClassBScoreFiles.ScorerKind.MODEL));
    }

    private void assertRejected(List<String> rows, List<ClassBScoreFiles.BlindItem> manifest,
            String scorer, String label) {
        assertThatThrownBy(() -> validateRows(rows, manifest, scorer, label)).as(label)
                .isInstanceOf(ClassBScoreFiles.InvalidScore.class);
    }

    private Packets packets() {
        List<ClassBCaseManifest.Case> fixtures = fixtures();
        List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>();
        for (ClassBCaseManifest.Case fixture : fixtures) {
            outputs.add(new ClassBBlindPacketExport.Output(fixture.fixtureId(),
                    ClassBScoreAggregator.Arm.BASELINE, "Synthetic answer one."));
            outputs.add(new ClassBBlindPacketExport.Output(fixture.fixtureId(),
                    ClassBScoreAggregator.Arm.CANDIDATE, "Synthetic answer two."));
        }
        Path directory = temp.resolve("packets");
        ClassBBlindPacketExport.Export export = ClassBBlindPacketExport.export(fixtures, outputs, directory,
                temp.resolve("private-placement" + JSONL_SUFFIX), 182L);
        return new Packets(fixtures, directory, export);
    }

    private record Packets(List<ClassBCaseManifest.Case> fixtures, Path directory,
                           ClassBBlindPacketExport.Export export) {}

    private static List<ClassBCaseManifest.Case> fixtures() {
        List<ClassBCaseManifest.Case> cases = new ArrayList<>();
        for (int i = 0; i < 3; i++) cases.add(new ClassBCaseManifest.Case(
                "tip-" + i, ClassBCaseManifest.Workflow.STUDY_TIP, "private-tip-stratum-" + i,
                false, LearnerLevel.COLLEGE, List.of(new QuickReviewIncorrectQuestionRequest(
                        "Synthetic question?", "Synthetic answer", "Synthetic explanation.")),
                null, null, null, null, null, null, null, null));
        var context = new CompanionGenerationContext("Collection", DESCRIPTION, "Program", List.of(),
                List.of(new CompanionGenerationContext.CompanionContextItem("Note", DESCRIPTION)));
        cases.add(new ClassBCaseManifest.Case("collection", ClassBCaseManifest.Workflow.COLLECTION_COMPANION,
                "private-collection-stratum", false, null, null, List.of(CompanionSection.OVERVIEW),
                context, null, null, null, null, null, null));
        var companion = new CompanionContent("Overview", "Strategy", "Mistakes", "Resources", List.of(),
                List.of(new CompanionMentorTip(null, "Tip", "Body", null, null)));
        cases.add(new ClassBCaseManifest.Case("ask", ClassBCaseManifest.Workflow.ASK_COMPANION,
                "turns=0|question=not-answerable", false, null, null, null, null,
                companion, List.of(), "Synthetic current question?", false, null, null));
        var interview = new ClassBCaseManifest.Question("Interview question?", List.of("A", "B", "C", "D"),
                0, "Concept", "Explanation");
        cases.add(new ClassBCaseManifest.Case("interview", ClassBCaseManifest.Workflow.INTERVIEW_CRITIQUE,
                "private-interview-stratum", false, null, null, null, null, null, null, null, null,
                interview, 1));
        return List.copyOf(cases);
    }
}
