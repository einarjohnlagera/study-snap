package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.dto.CompanionMentorTip;
import com.studysnap.backend.dto.CompanionSection;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.AskCompanionTurn;
import com.studysnap.backend.entity.LearnerLevel;
import com.studysnap.backend.service.model.CompanionGenerationContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Blind-placement and privacy checks for preregistration section 7, Revision 2.2. */
class ClassBBlindPacketExportTest {
    private static final String WORKFLOW_FILE = "STUDY_TIP.jsonl";
    private static final String FIRST_DIR = "first";
    private static final String SECOND_DIR = "second";
    private static final String FIRST_KEY = "first-arm-key.jsonl";
    private static final String TOKEN_COUNT = "tokenCount";
    private static final String KEY_FILE = "key.jsonl";
    @TempDir Path temp;

    private List<ClassBCaseManifest.Case> fixtures() {
        List<ClassBCaseManifest.Case> cases = new ArrayList<>();
        for (int i = 0; i < 10; i++) cases.add(new ClassBCaseManifest.Case(
                "synthetic-" + i, ClassBCaseManifest.Workflow.STUDY_TIP, "synthetic", false,
                LearnerLevel.COLLEGE, List.of(new QuickReviewIncorrectQuestionRequest(
                        "Question?", "Answer", "Explanation.")), null, null, null, null, null,
                null, null, null));
        return cases;
    }
    private List<ClassBBlindPacketExport.Output> outputs() {
        List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>();
        for (ClassBCaseManifest.Case item : fixtures()) {
            outputs.add(new ClassBBlindPacketExport.Output(item.fixtureId(),
                    ClassBScoreAggregator.Arm.BASELINE, "Synthetic answer one."));
            outputs.add(new ClassBBlindPacketExport.Output(item.fixtureId(),
                    ClassBScoreAggregator.Arm.CANDIDATE, "Synthetic answer two."));
        }
        return outputs;
    }
    private ClassBBlindPacketExport.Export export(String name, long seed,
                                                  List<ClassBBlindPacketExport.Output> outputs) {
        return ClassBBlindPacketExport.export(fixtures(), outputs, temp.resolve(name),
                temp.resolve(name + "-arm-key.jsonl"), seed);
    }
    @Test void sameSeedIsByteIdenticalAndArmKeyIsSeparate() throws Exception {
        ClassBBlindPacketExport.Export first = export(FIRST_DIR, 182L, outputs());
        List<ClassBBlindPacketExport.Output> reversed = outputs();
        Collections.reverse(reversed);
        ClassBBlindPacketExport.Export second = export(SECOND_DIR, 182L, reversed);
        String packet = Files.readString(temp.resolve(FIRST_DIR).resolve(WORKFLOW_FILE));
        assertThat(packet).isEqualTo(Files.readString(temp.resolve(SECOND_DIR).resolve(WORKFLOW_FILE)));
        assertThat(Files.readString(temp.resolve(FIRST_KEY)))
                .isEqualTo(Files.readString(temp.resolve("second-arm-key.jsonl")));
        assertThat(first.armKey()).isEqualTo(second.armKey());
        assertThat(packet).doesNotContain("\"arm\"", "\"armKey\"", "\"fixtureId\"",
                "\"caseId\"", "BASELINE", "CANDIDATE", "gpt-", TOKEN_COUNT);
        assertThat(Files.exists(temp.resolve(FIRST_DIR).resolve(FIRST_KEY))).isFalse();
        ClassBBlindPacketExport.Export changed = export("changed", 183L, outputs());
        assertThat(changed.armKey()).isNotEqualTo(first.armKey());
        assertThat(firstPlacement(first)).isNotEqualTo(firstPlacement(changed));
    }
    @Test void packetRefusesArmModelAndTokenLeaks() {
        for (String safe : List.of("baseline", "Claude")) {
            List<ClassBBlindPacketExport.Output> rows = outputs();
            rows.set(0, new ClassBBlindPacketExport.Output(rows.get(0).caseId(), rows.get(0).arm(), safe));
            export("safe-" + safe, 182L, rows);
        }
        for (String leaked : List.of("gpt-4.1-mini", TOKEN_COUNT,
                "input_tokens: 123")) {
            List<ClassBBlindPacketExport.Output> bad = outputs();
            bad.set(0, new ClassBBlindPacketExport.Output(bad.get(0).caseId(), bad.get(0).arm(), leaked));
            assertThatThrownBy(() -> export("leak", 182L, bad))
                    .isInstanceOf(ClassBBlindPacketExport.InvalidPacket.class);
        }
    }
    @Test void packetRefusesRepositoryPathAndKeyInsidePacketDirectory() {
        Path repoPath = GateTestFixture.SOURCE;
        List<ClassBCaseManifest.Case> fixtureRows = fixtures();
        List<ClassBBlindPacketExport.Output> outputRows = outputs();
        Path externalKey = temp.resolve(KEY_FILE);
        assertThatThrownBy(() -> ClassBBlindPacketExport.export(fixtureRows, outputRows, repoPath,
                externalKey, 182L))
                .isInstanceOf(ClassBBlindPacketExport.InvalidPacket.class)
                .hasCauseInstanceOf(IllegalArgumentException.class);
        Path packet = temp.resolve("packet");
        Path nestedKey = packet.resolve(KEY_FILE);
        assertThatThrownBy(() -> ClassBBlindPacketExport.export(fixtureRows, outputRows, packet,
                nestedKey, 182L))
                .isInstanceOf(ClassBBlindPacketExport.InvalidPacket.class);
    }

    private static ClassBCaseManifest.Case synthetic(ClassBCaseManifest.Workflow workflow, boolean metadata) {
        var context = new CompanionGenerationContext("Collection", "Description", "Program", List.of(),
                List.of(new CompanionGenerationContext.CompanionContextItem("Note", "Description")));
        var companion = new CompanionContent("Overview", "Strategy", "Mistakes", "Resources", List.of(),
                List.of(new CompanionMentorTip(metadata ? new java.util.UUID(0, 1) : null,
                        "Tip", "Body", null, null)));
        var turn = new AskCompanionTurn("Earlier question?", "Earlier answer.",
                metadata ? OffsetDateTime.parse("2026-11-16T00:00:00Z") : null);
        var interview = new ClassBCaseManifest.Question("Interview question?", List.of("A", "B", "C", "D"),
                0, "Concept", "Explanation");
        return switch (workflow) {
            case STUDY_TIP -> new ClassBCaseManifest.Case("tip", workflow, "synthetic", false,
                    LearnerLevel.COLLEGE, List.of(new QuickReviewIncorrectQuestionRequest(
                            "Question?", "Answer", "Explanation.")), null, null, null, null, null,
                    null, null, null);
            case COLLECTION_COMPANION -> new ClassBCaseManifest.Case("collection", workflow, "synthetic", false,
                    null, null, List.of(CompanionSection.OVERVIEW), context, null, null, null,
                    null, null, null);
            case ASK_COMPANION -> new ClassBCaseManifest.Case("ask", workflow,
                    "turns=0|question=not-answerable", false, null, null, null, null, companion,
                    List.of(turn), "Current question?", false, null, null);
            case INTERVIEW_CRITIQUE -> new ClassBCaseManifest.Case("interview", workflow, "synthetic", false,
                    null, null, null, null, null, null, null, null, interview, 1);
        };
    }
    private JsonNode packetFor(ClassBCaseManifest.Case fixture, String name) throws Exception {
        List<ClassBBlindPacketExport.Output> rows = List.of(
                new ClassBBlindPacketExport.Output(fixture.fixtureId(), ClassBScoreAggregator.Arm.BASELINE,
                        "Synthetic answer one."),
                new ClassBBlindPacketExport.Output(fixture.fixtureId(), ClassBScoreAggregator.Arm.CANDIDATE,
                        "Synthetic answer two."));
        Path directory = temp.resolve(name);
        ClassBBlindPacketExport.export(List.of(fixture), rows, directory, temp.resolve(name + "-key.jsonl"), 182L);
        return IntegritySupport.JSON.readTree(Files.readString(directory.resolve(fixture.workflow() + ".jsonl")));
    }
    @Test void scorerFixtureHasExactOrderedWorkflowFieldsAndPreservesShownValues() throws Exception {
        for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values()) {
            ClassBCaseManifest.Case fixture = synthetic(workflow, false);
            JsonNode shown = packetFor(fixture, workflow.name()).path("fixture");
            List<String> expected = switch (workflow) {
                case STUDY_TIP -> List.of("workflow", "reserve", "incorrectQuestions");
                case COLLECTION_COMPANION -> List.of("workflow", "reserve", "companionContext", "requestedSections");
                case ASK_COMPANION -> List.of("workflow", "reserve", "companion", "priorTurns", "question");
                case INTERVIEW_CRITIQUE -> List.of("workflow", "reserve", "interviewQuestion", "selectedChoiceIndex");
            };
            assertThat(shown.properties().stream().map(java.util.Map.Entry::getKey).toList()).containsExactlyElementsOf(expected);
            JsonNode privateCase = IntegritySupport.JSON.valueToTree(fixture);
            for (String field : expected) {
                if (Set.of("companion", "priorTurns").contains(field)) continue;
                assertThat(shown.path(field)).isEqualTo(privateCase.path(field));
                assertThat(IntegritySupport.JSON.writeValueAsBytes(shown.path(field)))
                        .containsExactly(IntegritySupport.JSON.writeValueAsBytes(privateCase.path(field)));
            }
            assertThat(shown.path("reserve").asBoolean()).isFalse();
            for (String hidden : List.of("fixtureId", "stratum", "sourceLevel", "answerableFromCompanion"))
                assertThat(shown.has(hidden)).isFalse();
        }
    }
    @Test void nestedMetadataIsStrippedWhetherPopulatedOrNull() throws Exception {
        for (boolean populated : List.of(true, false)) {
            ClassBCaseManifest.Case fixture = synthetic(ClassBCaseManifest.Workflow.ASK_COMPANION, populated);
            JsonNode packet = packetFor(fixture, "ask-metadata-" + populated);
            String text = packet.toString();
            assertThat(text).doesNotContain("\"id\":", "\"createdAt\":");
            assertThat(packet.path("fixture").path("companion").path("mentorTips").get(0).path("title").asText())
                    .isEqualTo("Tip");
            assertThat(packet.path("fixture").path("priorTurns").get(0).path("answer").asText())
                    .isEqualTo("Earlier answer.");
        }
    }
    @Test void askPacketNeverExposesAnswerabilitySamplingLabel() throws Exception {
        ClassBCaseManifest.Case fixture = synthetic(ClassBCaseManifest.Workflow.ASK_COMPANION, false);
        packetFor(fixture, "ask-leak");
        String text = Files.readString(temp.resolve("ask-leak/ASK_COMPANION.jsonl"));
        assertThat(text).doesNotContain("answerable", "not-answerable", "turns=");
    }
    @Test void missingRequiredScorerFieldFailsBeforeWritingPacket() throws Exception {
        ClassBCaseManifest.Case original = synthetic(ClassBCaseManifest.Workflow.ASK_COMPANION, false);
        ClassBCaseManifest.Case missing = new ClassBCaseManifest.Case(original.fixtureId(), original.workflow(),
                original.stratum(), original.reserve(), original.sourceLevel(), original.incorrectQuestions(),
                original.requestedSections(), original.companionContext(), original.companion(), null,
                original.question(), original.answerableFromCompanion(), original.interviewQuestion(),
                original.selectedChoiceIndex());
        assertThatThrownBy(() -> ClassBBlindPacketExport.scorerFixture(missing))
                .isExactlyInstanceOf(ClassBBlindPacketExport.InvalidScorerFixture.class)
                .hasMessageContaining("priorTurns");
        assertThatThrownBy(() -> packetFor(missing, "missing"))
                .isExactlyInstanceOf(ClassBBlindPacketExport.InvalidScorerFixture.class);
        assertThat(Files.exists(temp.resolve("missing"))).isFalse();
        assertThatThrownBy(() -> ClassBBlindPacketExport.scorerFixture(null))
                .isExactlyInstanceOf(ClassBBlindPacketExport.InvalidScorerFixture.class)
                .hasMessageContaining("workflow allowlist");
    }

    private java.util.Map<String, ClassBScoreAggregator.Arm> firstPlacement(ClassBBlindPacketExport.Export value) {
        java.util.Map<String, ClassBScoreAggregator.Arm> result = new java.util.HashMap<>();
        for (int i = 0; i < value.armKey().size(); i += 2) {
            ClassBScoreAggregator.Key first = value.armKey().get(i);
            result.put(first.caseId(), first.arm());
        }
        return result;
    }
}
