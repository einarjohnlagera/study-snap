package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContentLeakExportTest {
    @TempDir Path temp;
    private static final String SAFE = "Bohr model; token economy; baseline vital signs; Juan Luna; colloid sol; "
            + "candidate; usage; Claude Debussy; Gemini; Codex Justinian; philanthropic; OpenAI";
    private final PlacementSecret secret = PlacementSecretTest.fixed();

    private ClassACaseManifest.Case aCase(String id, String note) {
        var source = new ClassACaseManifest.Source("Cells", note, "Summary", List.of("cells"),
                List.of("biology"), "Biology", "Biology", null, LearnerLevel.COLLEGE);
        return new ClassACaseManifest.Case(id, ClassACaseManifest.Workflow.NOTE_ADAPTIVE, "synthetic",
                LearnerLevel.COLLEGE, null, "Biology", false, List.of(source), 1, null, false);
    }
    private List<ClassABlindPacketExport.Output> aOutputs(String id, String explanation) {
        ObjectNode question = IntegritySupport.JSON.createObjectNode().put("question", "What surrounds cells?")
                .put("explanation", explanation).put("correctIndex", 0);
        question.putArray("choices").add("membrane").add("nucleus").add("wall").add("cytoplasm");
        return List.of(new ClassABlindPacketExport.Output(id, "BASELINE_MINI",
                        IntegritySupport.JSON.createArrayNode().add(question)),
                new ClassABlindPacketExport.Output(id, "LUNA",
                        IntegritySupport.JSON.createArrayNode().add(question)));
    }
    private ClassBCaseManifest.Case bCase(String id, String text) {
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP, "synthetic",
                false, LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest(text, "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null);
    }
    private List<ClassBBlindPacketExport.Output> bOutputs(String id, String text) {
        return List.of(new ClassBBlindPacketExport.Output(id, ClassBScoreAggregator.Arm.BASELINE, text),
                new ClassBBlindPacketExport.Output(id, ClassBScoreAggregator.Arm.CANDIDATE, text));
    }

    @Test void safeContentRoundTripsBothExportersAndEmptyGroups() {
        Path a = temp.resolve("a");
        ClassABlindPacketExport.export(List.of(aCase("a-1", SAFE)), aOutputs("a-1", SAFE),
                "BASELINE_MINI", "LUNA", a.resolve("packets"), a.resolve("arm.jsonl"), 17L);
        PairMap.fromPackets(a.resolve("packets"));
        PacketMetadataScan.scan(a.resolve("packets"), Set.of("BASELINE_MINI"));
        PacketMetadataScan.scan(a.resolve("packets"), Set.of("LUNA"));
        Path b = temp.resolve("b");
        ClassBBlindPacketExport.export(List.of(bCase("b-1", SAFE)), bOutputs("b-1", SAFE),
                b.resolve("packets"), b.resolve("arm.jsonl"), 17L);
        PairMap.fromPackets(b.resolve("packets"));
        PacketMetadataScan.scan(b.resolve("packets"), Set.of("BASELINE_MINI"));
        PacketMetadataScan.scan(b.resolve("packets"), Set.of("LUNA"));
        BlindReviewFixtures.classB(temp.resolve("empty-groups"), 2);
        ClassBBlindPacketExport.export(List.of(bCase("sealed", "Question?")), bOutputs("sealed", "Answer"),
                temp.resolve("sealed/packets"), temp.resolve("sealed/arm.jsonl"), "CLASS_B_PRIMARY",
                secret, secret.commitment());
    }

    @Test void classASealedLeakIsDiagnosableAndSurvivesRollback() throws Exception {
        Path root = temp.resolve("fresh/a");
        Path arm = root.resolve("arm.jsonl");
        List<ClassACaseManifest.Case> cases = List.of(aCase("a-1", "Cells"));
        List<ClassABlindPacketExport.Output> outputs = aOutputs("a-1", "gpt-4.1-mini");
        ClassABlindPacketExport.LeakAbort leak = org.assertj.core.api.Assertions.catchThrowableOfType(
                () -> ClassABlindPacketExport.export(cases, outputs, "BASELINE_MINI", "LUNA",
                        root.resolve("packets"), arm, "CLASS_A:BASELINE_MINI-LUNA", secret,
                        secret.commitment()), ClassABlindPacketExport.LeakAbort.class);
        assertThat(leak).isNotNull();
        assertThat(leak.getMessage()).isEqualTo("Packet would reveal arm, model or token metadata");
        assertThat(leak.getMessage()).doesNotContain("gpt");
        Path report = leak.reportPathOrNull();
        assertThat(report).isEqualTo(BlindLeakRules.reportPath(arm));
        assertThat(Files.readAllLines(report)).hasSize(2);
        assertThat(IntegritySupport.detachedHash(report)).isEqualTo(FreezeRecord.sha256(report));
        var row = IntegritySupport.JSON.readTree(Files.readAllLines(report).getFirst());
        assertThat(row.path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(row.path("exportKind").asText()).isEqualTo("CLASS_A");
        assertThat(row.path("exportIdOrNull").asText()).isEqualTo("CLASS_A:BASELINE_MINI-LUNA");
        assertThat(row.path("packetFile").asText()).isEqualTo("NOTE_ADAPTIVE.jsonl");
        assertThat(row.path("line").asInt()).isEqualTo(1);
        assertThat(row.path("caseId").asText()).isEqualTo("a-1");
        assertThat(row.path("armOrNull").asText()).isIn("BASELINE_MINI", "LUNA");
        assertThat(row.path("placementOrNull").asText()).isIn("A", "B");
        assertThat(row.path("jsonPath").asText()).contains("explanation");
        assertThat(row.path("rule").asText()).isEqualTo("CONTENT_IDENTITY");
        assertThat(row.path("ruleSha256").asText()).isEqualTo(BlindLeakRules.ruleSha256(BlindLeakRules.Rule.CONTENT_IDENTITY));
        assertThat(row.path("matched").asText()).isEqualTo("gpt-4");
        assertThat(Files.exists(arm)).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(arm))).isFalse();
        assertThat(Files.exists(root.resolve("packets/NOTE_ADAPTIVE.jsonl"))).isFalse();
        assertThat(Files.exists(root.resolve("arm.jsonl.exclusions.jsonl"))).isFalse();
        assertThatThrownBy(() -> ClassABlindPacketExport.export(cases, outputs, "BASELINE_MINI", "LUNA",
                root.resolve("packets"), arm, "CLASS_A:BASELINE_MINI-LUNA", secret, secret.commitment()))
                .isExactlyInstanceOf(InvalidPlacementSeal.class);
    }

    @Test void classBOneWorkflowLeakAbortsWholeExportWithoutExclusion() throws Exception {
        Path root = temp.resolve("fresh/b");
        Path arm = root.resolve("arm.jsonl");
        List<ClassBCaseManifest.Case> cases = List.of(bCase("tip", "Question?"),
                new ClassBCaseManifest.Case("interview", ClassBCaseManifest.Workflow.INTERVIEW_CRITIQUE,
                        "synthetic", false, null, null, null, null, null, null, null, null,
                        new ClassBCaseManifest.Question("Question?", List.of("A", "B"), 0, "Concept", "Explanation"), 1));
        List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>(bOutputs("tip", "Answer"));
        outputs.addAll(bOutputs("interview", "gpt-4.1-mini"));
        ClassBBlindPacketExport.LeakAbort leak = org.assertj.core.api.Assertions.catchThrowableOfType(
                () -> ClassBBlindPacketExport.export(cases, outputs, root.resolve("packets"), arm,
                        "CLASS_B_PRIMARY", secret, secret.commitment()), ClassBBlindPacketExport.LeakAbort.class);
        assertThat(leak).isNotNull();
        assertThat(leak.getMessage()).isEqualTo("Packet would reveal an arm, model or token count");
        assertThat(leak.getMessage()).doesNotContain("gpt");
        Path report = leak.reportPathOrNull();
        assertThat(report).isNotNull();
        assertThat(Files.readString(report)).contains("interview", "CONTENT_IDENTITY", "gpt-4");
        var row = IntegritySupport.JSON.readTree(Files.readAllLines(report).getFirst());
        List<String> fields = new ArrayList<>();
        row.fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactly("schemaVersion", "exportKind", "exportIdOrNull",
                "packetFile", "line", "caseId", "armOrNull", "placementOrNull", "jsonPath",
                "rule", "ruleSha256", "matched");
        assertThat(row.path("exportKind").asText()).isEqualTo("CLASS_B");
        assertThat(row.path("exportIdOrNull").asText()).isEqualTo("CLASS_B_PRIMARY");
        assertThat(row.path("packetFile").asText()).isEqualTo("INTERVIEW_CRITIQUE.jsonl");
        assertThat(row.path("line").asInt()).isEqualTo(1);
        assertThat(row.path("caseId").asText()).isEqualTo("interview");
        assertThat(row.path("armOrNull").asText()).isIn("BASELINE", "CANDIDATE");
        assertThat(row.path("placementOrNull").asText()).isIn("A", "B");
        assertThat(row.path("jsonPath").asText()).isEqualTo("outputs[0].output");
        assertThat(row.path("rule").asText()).isEqualTo("CONTENT_IDENTITY");
        assertThat(row.path("matched").asText()).isEqualTo("gpt-4");
        assertThat(row.path("ruleSha256").asText()).isEqualTo(BlindLeakRules.ruleSha256(BlindLeakRules.Rule.CONTENT_IDENTITY));
        assertThat(Files.exists(root.resolve("packets/STUDY_TIP.jsonl"))).isFalse();
        assertThat(Files.exists(root.resolve("packets/INTERVIEW_CRITIQUE.jsonl"))).isFalse();
        assertThat(Files.exists(arm)).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(arm))).isFalse();
        assertThat(Files.exists(root.resolve("arm.jsonl.exclusions.jsonl"))).isFalse();
        assertThatThrownBy(() -> ClassBBlindPacketExport.export(cases, outputs, root.resolve("packets"), arm,
                "CLASS_B_PRIMARY", secret, secret.commitment())).isExactlyInstanceOf(InvalidPlacementSeal.class);
        Path unsealed = temp.resolve("unsealed");
        Path unsealedArm = unsealed.resolve("arm.jsonl");
        Files.createDirectories(unsealed);
        Files.writeString(BlindLeakRules.reportPath(unsealedArm), "first report");
        assertThatThrownBy(() -> ClassBBlindPacketExport.export(cases, outputs, unsealed.resolve("packets"),
                unsealedArm, 17L)).isInstanceOf(ClassBBlindPacketExport.LeakAbort.class);
        assertThat(Files.readString(BlindLeakRules.reportPath(unsealedArm))).isEqualTo("first report");
    }

    @Test void classAAnchoredWrapperPreservesLeakAbort() throws Exception {
        String exportId = "CLASS_A:BASELINE_MINI-LUNA";
        Path root = temp.resolve("anchor");
        Path freeze = PlacementFreezeRecordTest.write(root.resolve("frozen"),
                PlacementFreezeRecordTest.record(Map.of(exportId, secret.commitment())));
        List<ClassABlindPacketExport.Output> outputs = aOutputs("a-1", "gpt-4.1-mini");
        List<Stage1Receipt> receipts = new ArrayList<>();
        List<Path> delivered = new ArrayList<>();
        for (ClassABlindPacketExport.Output output : outputs) {
            JsonNode body = output.questions();
            DeliveredOutputs.Line line = new DeliveredOutputs.Line("a-1", "NOTE_ADAPTIVE", output.arm(),
                    "d".repeat(64), 0, CaseArmOutcome.State.COMPLETE, null, body);
            String text = IntegritySupport.JSON.writeValueAsString(line);
            Path path = root.resolve(output.arm() + ".jsonl");
            Files.writeString(path, text + "\n");
            Stage1Receipt.CaseRow row = new Stage1Receipt.CaseRow("a-1", "NOTE_ADAPTIVE", "d".repeat(64),
                    CaseArmOutcome.State.COMPLETE, true, true, null, BigDecimal.ONE, BigDecimal.ONE,
                    List.of(), List.of(), FreezeRecord.sha256(text.getBytes(StandardCharsets.UTF_8)),
                    null, null);
            receipts.add(new Stage1Receipt("a".repeat(40), FreezeRecord.sha256(freeze), output.arm(),
                    "synthetic", StageCapLedger.Stage.STAGE_1, Instant.EPOCH, Instant.EPOCH, 1, false,
                    "c".repeat(64), List.of(row), Map.of(), FreezeRecord.sha256(path)));
            delivered.add(path);
        }
        Path out = temp.resolve("anchor-output");
        ClassABlindPacketExport.LeakAbort leak = org.assertj.core.api.Assertions.catchThrowableOfType(
                () -> ClassABlindPacketExport.export(List.of(aCase("a-1", "Cells")), outputs,
                        "BASELINE_MINI", "LUNA", out.resolve("packets"), out.resolve("arm.jsonl"),
                        delivered, freeze, receipts, exportId, secret), ClassABlindPacketExport.LeakAbort.class);
        assertThat(leak).isNotNull();
        assertThat(leak.reportPathOrNull()).exists();
        assertThat(Files.exists(out.resolve("arm.jsonl"))).isFalse();
    }
}
