package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.dto.CompanionSection;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import com.studysnap.backend.service.model.CompanionGenerationContext;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class ClassBRealPacketCountsOperatorLogicTest {
    private static final String SECRET = "AX4A_UNIQUE_FIXTURE_MARKER";
    private static final String PLANTED = "AX4A_PLANTED_STRATUM";
    private static final String CLEAN = "AX4A_CLEAN_STRATUM";
    private static final String PREFIX = "ENG50C|";
    private static final String DELETED = PREFIX + "tempDeleted=true";
    private static final String JSONL = ".jsonl";
    private static final String RESOURCE_DIR = "backend/src/test/resources/benchmark";
    private static final String TEMPLATE = "classb-scorer-template-";
    private static final String OUTPUT_A = "Synthetic answer alpha.";
    private static final String OUTPUT_B = "Synthetic answer beta.";
    private static final String ZERO_DIGEST = "0".repeat(64);
    private static final Pattern METRIC = Pattern.compile("(?:^|\\|)([A-Za-z]+)=([0-9]+)");
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    @TempDir Path temp;

    private List<ClassBCaseManifest.Case> fixtures() {
        List<ClassBCaseManifest.Case> rows = new ArrayList<>();
        rows.add(tip(SECRET + "-tip-one", PLANTED, "Question " + PLANTED + " " + SECRET, false));
        rows.add(tip(SECRET + "-tip-two", CLEAN, "Question " + SECRET, true));
        rows.add(tip(SECRET + "-tip-three", CLEAN + "-three", "Question " + SECRET, false));
        var context = new CompanionGenerationContext(SECRET + " title", SECRET + " description", SECRET,
                List.of(), List.of(new CompanionGenerationContext.CompanionContextItem(SECRET, SECRET)));
        rows.add(new ClassBCaseManifest.Case(SECRET + "-collection",
                ClassBCaseManifest.Workflow.COLLECTION_COMPANION, CLEAN + "-collection", false,
                null, null, List.of(CompanionSection.OVERVIEW), context, null, null, null, null, null, null));
        var companion = new CompanionContent(SECRET, SECRET, SECRET, SECRET, List.of(), List.of());
        rows.add(new ClassBCaseManifest.Case(SECRET + "-ask", ClassBCaseManifest.Workflow.ASK_COMPANION,
                CLEAN + "-ask", false, null, null, null, null, companion, List.of(),
                SECRET + " question", false, null, null));
        var question = new ClassBCaseManifest.Question(SECRET + " interview", List.of(
                SECRET + " A", SECRET + " B", SECRET + " C", SECRET + " D"), 0, SECRET, SECRET);
        rows.add(new ClassBCaseManifest.Case(SECRET + "-interview",
                ClassBCaseManifest.Workflow.INTERVIEW_CRITIQUE, CLEAN + "-interview", false,
                null, null, null, null, null, null, null, null, question, 1));
        return List.copyOf(rows);
    }

    private ClassBCaseManifest.Case tip(String id, String stratum, String question, boolean reserve) {
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP,
                stratum, reserve, LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest(question, SECRET, SECRET)),
                null, null, null, null, null, null, null, null);
    }

    private Path fixtureFile(List<ClassBCaseManifest.Case> rows) throws Exception {
        Path file = temp.resolve("synthetic-fixtures" + JSONL);
        List<String> lines = new ArrayList<>();
        for (ClassBCaseManifest.Case row : rows) lines.add(JSON.writeValueAsString(row));
        Files.write(file, lines);
        return file;
    }

    private String capture(Path file, String digest, Path work) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            ClassBRealPacketCountsOperator.run(file, digest, work, out);
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }

    private static String row(String output, ClassBCaseManifest.Workflow workflow) {
        return output.lines().filter(line -> line.startsWith(PREFIX + workflow + "|packetLines="))
                .findFirst().orElseThrow();
    }

    private static int metric(String line, String name) {
        Matcher matcher = METRIC.matcher(line);
        while (matcher.find()) if (matcher.group(1).equals(name)) return Integer.parseInt(matcher.group(2));
        throw new IllegalArgumentException(name);
    }

    @Test void allWorkflowCountsAndBothPromptSizesMatchRealProjection() throws Exception {
        List<ClassBCaseManifest.Case> rows = fixtures();
        Path file = fixtureFile(rows);
        String output = capture(file, FreezeRecord.sha256(file), temp.resolve("work"));
        assertThat(output).contains(PREFIX + "sha256Match=true", PREFIX + "rows=6",
                PREFIX + "STUDY_TIP|primary=2|reserve=1", PREFIX + "STUDY_TIP|packetLines=3|items=6",
                PREFIX + "COLLECTION_COMPANION|primary=1|reserve=0",
                PREFIX + "ASK_COMPANION|primary=1|reserve=0",
                PREFIX + "INTERVIEW_CRITIQUE|primary=1|reserve=0",
                DELETED).doesNotContain(SECRET, PLANTED, CLEAN, "ERROR|");
        assertThat(output.lines()).allSatisfy(line -> assertThat(line).startsWith(PREFIX));
        assertThat(Files.exists(temp.resolve("work"))).isFalse();
        Path control = temp.resolve("control");
        List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>();
        for (ClassBCaseManifest.Case item : rows) {
            outputs.add(new ClassBBlindPacketExport.Output(item.fixtureId(),
                    ClassBScoreAggregator.Arm.BASELINE, OUTPUT_A));
            outputs.add(new ClassBBlindPacketExport.Output(item.fixtureId(),
                    ClassBScoreAggregator.Arm.CANDIDATE, OUTPUT_B));
        }
        ClassBBlindPacketExport.export(rows, outputs, control.resolve("packets"), control.resolve("placement"), 50L);
        Path templates = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).resolve(RESOURCE_DIR);
        for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values()) {
            String summary = row(output, workflow);
            Path packet = control.resolve("packets").resolve(workflow + JSONL);
            List<String> lines = Files.readAllLines(packet);
            byte[] bytes = Files.readAllBytes(packet);
            assertThat(metric(summary, "packetLines")).isEqualTo(lines.size());
            assertThat(metric(summary, "items")).isEqualTo(lines.size() * 2);
            assertThat(summary).contains("|scan=OK|unresolvedPrompts=0|hiddenFieldPrompts=0|");
            assertThat(metric(summary, "largestLineBytes")).isEqualTo(lines.stream()
                    .mapToInt(line -> line.getBytes(StandardCharsets.UTF_8).length).max().orElse(0));
            for (String role : List.of("P", "S")) {
                byte[] template = Files.readAllBytes(templates.resolve(TEMPLATE + role + ".txt"));
                byte[] rendered = ScorerPromptRender.renderBytes(template, bytes);
                assertThat(metric(summary, "prompt" + role + "Bytes")).isEqualTo(rendered.length);
            }
        }
        assertThat(metric(row(output, ClassBCaseManifest.Workflow.STUDY_TIP), "stratumInOwnLine"))
                .isEqualTo(1);
        for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values())
            if (workflow != ClassBCaseManifest.Workflow.STUDY_TIP)
                assertThat(metric(row(output, workflow), "stratumInOwnLine")).isZero();
    }

    @Test void hiddenKeyCounterRejectsEitherRenderedRoleAndCleanPrompt() {
        assertThat(ClassBRealPacketCountsOperator.hidden("{\"stratum\":1}".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(1);
        assertThat(ClassBRealPacketCountsOperator.hidden("{\"createdAt\" : 1}"
                .getBytes(StandardCharsets.UTF_8))).isEqualTo(1);
        assertThat(ClassBRealPacketCountsOperator.hidden("{\"safe\":1}"
                .getBytes(StandardCharsets.UTF_8))).isZero();
    }

    @Test void sOnlyMarkersAndHiddenKeyAreCountedInRenderedPrompt() throws Exception {
        Path file = fixtureFile(fixtures());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            ClassBRealPacketCountsOperator.run(file, FreezeRecord.sha256(file), temp.resolve("s-work"),
                    null, out, PacketMetadataScan::scan, path -> {
                        byte[] original = Files.readAllBytes(path);
                        if (!path.getFileName().toString().endsWith("-S.txt")) return original;
                        return (new String(original, StandardCharsets.UTF_8) + "\n\"stratum\":1 @@\n")
                                .getBytes(StandardCharsets.UTF_8);
                    });
        }
        String output = bytes.toString(StandardCharsets.UTF_8);
        for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values())
            assertThat(row(output, workflow)).contains("|unresolvedPrompts=1|hiddenFieldPrompts=1|");
        assertThat(output).doesNotContain(SECRET).contains(DELETED);
    }

    @Test void scanFailureMessageCannotEscapeAndDeletesDirectory() throws Exception {
        Path file = fixtureFile(fixtures());
        Path work = temp.resolve("scan-work");
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        PrintStream before = System.err;
        try (PrintStream out = new PrintStream(stdout, true, StandardCharsets.UTF_8);
             PrintStream diverted = new PrintStream(stderr, true, StandardCharsets.UTF_8)) {
            System.setErr(diverted);
            ClassBRealPacketCountsOperator.run(file, FreezeRecord.sha256(file), work,
                    null, out, (directory, tokens) -> {
                        throw new PacketMetadataScan.InvalidScan(SECRET);
                    });
        } finally {
            System.setErr(before);
        }
        String output = stdout.toString(StandardCharsets.UTF_8);
        assertThat(output).contains(PREFIX + "ERROR|SCAN|InvalidScan", DELETED)
                .doesNotContain(SECRET);
        assertThat(stderr.toString(StandardCharsets.UTF_8)).doesNotContain(SECRET);
        assertThat(Files.exists(work)).isFalse();
    }

    @Test void scanViolationReportsOnlyItsCountAndClass() throws Exception {
        Path file = fixtureFile(fixtures());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            ClassBRealPacketCountsOperator.run(file, FreezeRecord.sha256(file), temp.resolve("violations-work"),
                    null, out, (directory, tokens) -> {
                        throw new PacketMetadataScan.MetadataLeak(List.of(SECRET, SECRET));
                    });
        }
        String output = bytes.toString(StandardCharsets.UTF_8);
        assertThat(output).contains(PREFIX + "ERROR|SCAN|MetadataLeak", "|scan=2|")
                .doesNotContain(SECRET);
    }

    @Test void badDigestAndMissingFileAreSanitizedAndLeaveNoDirectory() throws Exception {
        Path file = fixtureFile(fixtures());
        Path badWork = temp.resolve("bad-work");
        String bad = capture(file, ZERO_DIGEST, badWork);
        assertThat(bad).contains(PREFIX + "sha256Match=false", PREFIX + "ERROR|HASH|DigestMismatch",
                DELETED).doesNotContain(SECRET);
        assertThat(Files.exists(badWork)).isFalse();
        Path absentWork = temp.resolve("absent-work");
        String absent = capture(temp.resolve("absent"), ZERO_DIGEST, absentWork);
        assertThat(absent).contains(PREFIX + "ERROR|HASH|NoSuchFileException",
                DELETED).doesNotContain(SECRET);
        assertThat(Files.exists(absentWork)).isFalse();
    }

    @Test void workInsideRepositoryIsRefusedBeforeExport() throws Exception {
        Path file = fixtureFile(fixtures());
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
        Path work = repo.resolve("backend/src/test/resources/benchmark/eng50c-no-create");
        String output = capture(file, FreezeRecord.sha256(file), work);
        assertThat(output).contains(PREFIX + "ERROR|WORK|InvalidOperation", DELETED)
                .doesNotContain(SECRET);
        assertThat(Files.exists(work)).isFalse();
    }

    @Test void fixtureInsideRepositoryIsRefusedBeforeHashing() throws Exception {
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
        Path inRepo = repo.resolve(RESOURCE_DIR).resolve(TEMPLATE + "P.txt");
        Path work = temp.resolve("repo-fixture-work");
        String output = capture(inRepo, ZERO_DIGEST, work);
        assertThat(output).contains(PREFIX + "ERROR|HASH|InvalidOperation", DELETED)
                .doesNotContain("sha256Match=", SECRET);
        assertThat(Files.exists(work)).isFalse();
    }

    @Test void missingFrozenParametersPrintsFalseAndClassOnly() throws Exception {
        Path file = fixtureFile(fixtures());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            ClassBRealPacketCountsOperator.run(file, FreezeRecord.sha256(file), temp.resolve("parameter-work"),
                    temp.resolve("missing-parameters.json"), out);
        }
        assertThat(bytes.toString(StandardCharsets.UTF_8))
                .contains(PREFIX + "countsMatchFrozenParameters=false",
                        PREFIX + "ERROR|PARAMETERS|InvalidParameters", DELETED)
                .doesNotContain(SECRET);
        assertThat(Files.exists(temp.resolve("parameter-work"))).isFalse();
    }

    @Test void exporterFailureNeverPrintsFixtureTextToEitherStreamAndDeletesWork() throws Exception {
        List<ClassBCaseManifest.Case> rows = new ArrayList<>(fixtures());
        rows.set(0, tip(SECRET + "-tip-one", PLANTED, "LUNA " + SECRET, false));
        Path file = fixtureFile(rows);
        Path work = temp.resolve("failed-export-work");
        PrintStream before = System.err;
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        String stdout;
        try (PrintStream diverted = new PrintStream(stderr, true, StandardCharsets.UTF_8)) {
            System.setErr(diverted);
            stdout = capture(file, FreezeRecord.sha256(file), work);
        } finally {
            System.setErr(before);
        }
        assertThat(stdout).contains(PREFIX + "ERROR|EXPORT|LeakAbort", DELETED)
                .doesNotContain(SECRET, "LUNA");
        assertThat(stderr.toString(StandardCharsets.UTF_8)).doesNotContain(SECRET, "LUNA");
        assertThat(Files.exists(work)).isFalse();
    }

    @Test void configuredEntryPointNeverLetsAnInvalidPathMessageEscape() throws Exception {
        String poisoned = SECRET + "\u0000";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            ClassBRealPacketCountsOperator.runConfigured(poisoned, ZERO_DIGEST,
                    temp.resolve("configured-work").toString(), null, out);
        }
        String stdout = bytes.toString(StandardCharsets.UTF_8);
        assertThat(stdout).contains(PREFIX + "ERROR|CONFIG|InvalidPathException", DELETED).doesNotContain(SECRET);
    }

    @Test void configuredEntryPointRunsTheSyntheticFileAndPrintsOnlyCounts() throws Exception {
        Path file = fixtureFile(fixtures());
        Path work = temp.resolve("configured-ok-work");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            ClassBRealPacketCountsOperator.runConfigured(file.toString(), FreezeRecord.sha256(file),
                    work.toString(), null, out);
        }
        String stdout = bytes.toString(StandardCharsets.UTF_8);
        assertThat(stdout).contains(PREFIX + "sha256Match=true", DELETED).doesNotContain("ERROR");
        assertThat(stdout.lines().allMatch(line -> line.startsWith(PREFIX))).isTrue();
        assertThat(Files.exists(work)).isFalse();
    }
}
