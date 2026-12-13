package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Synthetic, key-free logic tests for the pilot scoring operator; drives run with a prefix-stripped map. */
class PilotScoringOperatorLogicTest {
    private static final String CLOCK_INSTANT = "2026-12-12T00:00:00Z";
    private static final Clock CLOCK = Clock.fixed(Instant.parse(CLOCK_INSTANT), ZoneOffset.UTC);
    private static final String STARTED_AT = "2026-12-12T01:00:00Z";
    private static final String TEMPLATE = "Synthetic reviewer %s.\n{{PACKET_JSONL}}\nReturn JSONL rows only.\n";
    private static final String BARS_SOURCE = "src/test/java/com/studysnap/backend/benchmark/pilot-bars-test-only.json";
    private static final String P = "P";
    private static final String S = "S";
    private static final List<String> PACKETS = List.of("pilot-01", "pilot-02", "pilot-03", "pilot-04", "pilot-05",
            "pilot-06");
    private static final String PILOT_01 = "pilot-01";
    private static final String PILOT_02 = "pilot-02";
    private static final String PILOT_03 = "pilot-03";
    private static final String MODE = "mode";
    private static final String START = "start";
    private static final String RENDER = "render";
    private static final String RECORD = "record";
    private static final String RUN = "run";
    private static final String OUTPUT = "output";
    private static final String OUTCOME = "outcome";
    private static final String ATTEMPT = "attempt";
    private static final String SESSION_ID = "sessionId";
    private static final String SCORING = "SCORING";
    private static final String RETRY = "RETRY";
    private static final String DRY_RUN = "ISOLATION_DRY_RUN";
    private static final String COMPLETED = "COMPLETED";
    private static final String ERROR = "ERROR";
    private static final String REFUSAL = "REFUSAL";
    private static final String PARSED = "PARSED";
    private static final String UNPARSEABLE = "WHOLE_OUTPUT_UNPARSEABLE";
    private static final String KIND = "kind";
    private static final String INVOCATION = "INVOCATION";
    private static final String OUTPUT_SHA256 = "outputSha256";
    private static final String LEAK_HITS = "leakHits";
    private static final String PRIVATE = "rw-------";
    private static final String SEALED_NAME = "pilot-sealed.jsonl";
    private static final String RUN_RECORD = "scoring-run.json";
    private static final String STOP_LINE = "STOP: leak hits recorded; the log stops both scorers";
    private static final String SCORING_SEAL = "scoring-seal.json";
    private static final String RAW = "raw";
    private static final String OUT = ".out";
    private static final String REPLACED = ".replaced.txt";
    private static final String EMPTY = "";
    private static final String SPACE = " ";
    private static final String NEWLINE = "\n";
    private static final String EMPTY_OBJECT_LINE = "{}\n";
    private static final String ROLE = "role";
    private static final String PACKET = "packet";
    private static final String REPORT = "report";
    private static final String BARS = "bars";
    private static final String MAPPING = "mapping";
    private static final String PACKETS_PROPERTY = "packets";
    private static final String SEALED_KEY_PATH = "sealedKeyPath";
    private static final String TEMPLATE_P = "templateP";
    private static final String TEMPLATE_S = "templateS";
    private static final String TEMPLATE_P_SHA256 = "templatePSha256";
    private static final String TEMPLATE_S_SHA256 = "templateSSha256";
    private static final String STARTED_AT_PROPERTY = "startedAt";
    private static final String INPUT_TOKENS = "inputTokens";
    private static final String OUTPUT_TOKENS = "outputTokens";
    private static final String REPORTED_MODEL = "reportedModel";
    private static final String PACKET_SHA256 = "packetSha256";
    private static final String SEALED_SHA256 = "sealedSha256";
    private static final String FAMILIES_SHA256 = "familiesSha256";
    private static final String SEED = "seed";
    private static final String FROZEN = "frozen";
    private static final String SEALED = "sealed";
    private static final String NOT_MOUNTED = "not-mounted";
    private static final String FRESH = "fresh";
    private static final String ASSEMBLY_REPORT = "assembly-report.json";
    private static final String TEMPLATE_P_FILE = "template-p.txt";
    private static final String LEFT_OVER = "left-over.txt";
    private static final String PASTED = "pasted.txt";
    private static final String OTHER_BYTES = "other bytes";
    private static final String PILOT_04 = "pilot-04";
    private static final String PILOT_06 = "pilot-06";
    private static final String PILOT_07 = "pilot-07";
    private static final String PILOT_01_FILE = "pilot-01.jsonl";
    private static final String PILOT_06_FILE = "pilot-06.jsonl";
    private static final String PILOT_07_FILE = "pilot-07.jsonl";
    private static final String SESSION_P = "scorer-p-1";
    private static final String SESSION_S = "scorer-s-1";
    private static final String ROLE_H = "H";
    private static final String LEAK = "LEAK";
    private static final String STOP = "STOP";
    private static final String RETRY_OUTPUT = "P-pilot-02-retry";
    private static final String BROKEN_OUTPUT = "P-pilot-02-scoring";
    private static final String OUTCOME_PARSED = "outcome PARSED";
    private static final String OUTCOME_ERROR = "outcome ERROR leakHits 0";
    private static final String M_RUN_RECORD = "Run record missing or changed";
    private static final String M_SEALED = "Run is sealed";
    private static final String M_ROLE = "Role must be P or S";
    private static final String M_OUTPUT_REQUIRED = "Raw output required unless ERROR";
    private static final String M_ALREADY_RENDERED = "Prompt already rendered: P pilot-01";
    private static final String M_RUN_NOT_SEPARATE = "Pilot scoring path must be separate from the sealed directory: run";
    private static final String M_PACKET_SET = "Packet directory must hold exactly the six pilot packets";
    private static final String M_PACKET_SHA256 = "Assembly report field invalid: packetSha256";
    private static final String M_UNKNOWN_PACKET = "Unknown pilot packet: pilot-07";
    private static final String M_OUTCOME = "Unknown outcome";
    private static final String M_ATTEMPT = "Unknown attempt kind";
    private static final String M_TOKENS = "Token counts must be non-negative integers";
    private static final String M_STARTED_AT = "startedAt must be an ISO-8601 timestamp";
    private static final String M_RUN_OVERLAPS = "Run directory must be separate from the packet directory";
    private static final String M_PROMPT_CHANGED_S = "Rendered prompt changed since render: S pilot-01";
    private static final String M_OUTPUT_PLACEMENT = "Raw output source must be outside the run and packet directories";
    private static final String M_PINNED = "Pinned input changed since start: ";
    private static final String M_NOT_ABSOLUTE_REPORT = "Pilot scoring path must be absolute and normalized: report";
    private static final String M_PACKET_DIGEST_01 = "Packet digest differs from assembly report: pilot-01";
    private static final String M_REPORT_MISMATCH = "Assembly report digest mismatch";
    private static final String INGEST = "ingest";
    private static final String SEAL = "seal";
    private static final String SCORES = "scores";
    private static final String SAMPLE = "rationale-sample.jsonl";
    private static final String PROMPTS = "prompts";
    private static final String PROMPT_SUFFIX = ".prompt.txt";
    private static final String RECORD_SUFFIX = ".record.json";
    private static final String SIDECAR = ".sha256";
    private static final String NOT_JSON = "not json";
    private static final String CRITICAL = "critical";
    private static final String CRITICAL_TYPE = "criticalType";
    private static final String WRONG_KEY = "WRONG_KEY";
    private static final String ITEM_ID = "itemId";
    private static final String SCORER_ROLE = "scorerRole";
    private static final String ARTIFACT_CLASS = "artifactClass";
    private static final String PATH = "path";
    private static final String SHA256 = "sha256";
    private static final String CLASS_OTHER = "OTHER";
    private static final String CLASS_OUTPUT = "OUTPUT";
    private static final String M_RAW_DIFFERS = "Raw output missing or differs from the log: seq ";
    private static final String M_REPARSE = "Re-parse differs from the logged outcome: seq 2";
    private static final String M_NOT_SEPARATE = "Pilot scoring path must be separate from the sealed directory: ";
    private static final ObjectMapper JSON = new ObjectMapper();
    @TempDir Path temp;

    /** One synthetic pilot: six exported packets, family bars, families record, report, mapping, two templates. */
    private static final class Rig {
        final Path root;
        final Path packets;
        final Path sealedKeyPath;
        final Path run;
        final Path report;
        final Path barsFile;
        final Path mappingFile;
        final Path templateP;
        final Path templateS;
        final Path captures;
        final PilotPacketExport.Export export;
        final PilotBars bars;
        final PilotFamilies families;
        final Map<String, String> start = new HashMap<>();
        private int captured;

        Rig(Path root) throws Exception {
            this.root = root;
            List<Path> fixtures = new ArrayList<>();
            for (String id : PACKETS) fixtures.add(PilotPacketExportTest.fixture(root.resolve("fixtures"), id, 4));
            packets = root.resolve(PACKETS_PROPERTY);
            sealedKeyPath = root.resolve(SEALED).resolve(SEALED_NAME);
            export = PilotPacketExport.export(fixtures, packets, sealedKeyPath, PilotPacketExportTest.CANARY, 7L);
            barsFile = root.resolve(FROZEN).resolve("bars.json");
            Files.createDirectories(barsFile.getParent());
            writeBars(barsFile, true, PILOT_01);
            bars = PilotBars.load(barsFile);
            Path familyDirectory = Files.createDirectories(root.resolve("fam"));
            families = PilotFamilies.load(PilotFamiliesTest.write(familyDirectory,
                    PilotFamiliesTest.valid(bars.limits(P).model(), bars.limits(S).model())));
            report = root.resolve(REPORT).resolve(ASSEMBLY_REPORT);
            Files.createDirectories(report.getParent());
            writeReport(report, report(export, families));
            mappingFile = root.resolve(FROZEN).resolve("mapping.json");
            Files.copy(Path.of(ClassAScoreSchemaV2Test.MAPPING_FILE), mappingFile, StandardCopyOption.REPLACE_EXISTING);
            Files.writeString(IntegritySupport.detached(mappingFile), FreezeRecord.sha256(mappingFile) + NEWLINE);
            templateP = root.resolve(FROZEN).resolve(TEMPLATE_P_FILE);
            templateS = root.resolve(FROZEN).resolve("template-s.txt");
            Files.writeString(templateP, TEMPLATE.formatted(P));
            Files.writeString(templateS, TEMPLATE.formatted(S));
            captures = Files.createDirectories(root.resolve("captures"));
            run = root.resolve(RUN);
            start.put(MODE, START);
            start.put(RUN, run.toString());
            start.put(SEALED_KEY_PATH, sealedKeyPath.toString());
            start.put(REPORT, report.toString());
            start.put(BARS, barsFile.toString());
            start.put(MAPPING, mappingFile.toString());
            start.put(PACKETS_PROPERTY, packets.toString());
            start.put(TEMPLATE_P, templateP.toString());
            start.put(TEMPLATE_S, templateS.toString());
            start.put(TEMPLATE_P_SHA256, FreezeRecord.sha256(templateP));
            start.put(TEMPLATE_S_SHA256, FreezeRecord.sha256(templateS));
        }

        Map<String, String> render(String role, String packet) {
            Map<String, String> properties = new HashMap<>();
            properties.put(MODE, RENDER);
            properties.put(RUN, run.toString());
            properties.put(ROLE, role);
            properties.put(PACKET, packet);
            return properties;
        }
        Map<String, String> mode(String mode) {
            Map<String, String> properties = new HashMap<>();
            properties.put(MODE, mode);
            properties.put(RUN, run.toString());
            return properties;
        }
        /** Clean scorer rows for every item of the packet, then {@code edit(index, row)} on each. */
        String editedRows(String role, String packet, BiConsumer<Integer, ObjectNode> edit) throws Exception {
            StringBuilder body = new StringBuilder();
            List<String> ids = itemIds(packets.resolve(packet + ".jsonl"));
            for (int index = 0; index < ids.size(); index++) {
                ObjectNode row = ClassAScoreSchemaV2Test.scorer(ids.get(index), role);
                edit.accept(index, row);
                body.append(JSON.writeValueAsString(row)).append('\n');
            }
            return body.toString();
        }
        Map<String, String> record(String role, String packet, String attempt, String outcome, Path output) {
            Map<String, String> properties = render(role, packet);
            properties.put(MODE, RECORD);
            properties.put(ATTEMPT, attempt);
            properties.put(OUTCOME, outcome);
            if (output != null) properties.put(OUTPUT, output.toString());
            properties.put(SESSION_ID, P.equals(role) ? SESSION_P : SESSION_S);
            properties.put("requestedModel", bars.limits(role).model());
            properties.put(REPORTED_MODEL, bars.limits(role).model());
            properties.put("reportedModelSource", P.equals(role) ? "CODEX_JSON" : "AGENT_RESULT");
            properties.put(INPUT_TOKENS, "100");
            properties.put(OUTPUT_TOKENS, "20");
            properties.put(STARTED_AT_PROPERTY, STARTED_AT);
            return properties;
        }
        Path capture(byte[] bytes) throws Exception {
            Path file = captures.resolve("output-" + (++captured) + ".txt");
            Files.write(file, bytes);
            return file;
        }
        Path capture(String text) throws Exception { return capture(text.getBytes(StandardCharsets.UTF_8)); }
        /** Valid scorer rows for every item of the packet; the first item carries a WRONG_KEY defect. */
        Path scores(String role, String packet) throws Exception { return capture(rows(role, packet, null)); }
        String rows(String role, String packet, String rationale) throws Exception {
            StringBuilder body = new StringBuilder();
            List<String> ids = itemIds(packets.resolve(packet + ".jsonl"));
            for (int index = 0; index < ids.size(); index++) {
                ObjectNode row = ClassAScoreSchemaV2Test.scorer(ids.get(index), role);
                if (index == 0) ClassAScoreSchemaV2Test.defect(row, "WRONG_KEY", 1);
                if (index == 0 && rationale != null) row.put("rationale", rationale);
                body.append(JSON.writeValueAsString(row)).append('\n');
            }
            return body.toString();
        }
        Path log() { return run.resolve("invocations.jsonl"); }
        Path prompt(String role, String packet) { return run.resolve("prompts").resolve(role + "-" + packet + ".prompt.txt"); }
        Path raw(String digest, String suffix) { return run.resolve(RAW).resolve(digest + suffix); }
    }

    private static void writeBars(Path file, boolean families, String dryRunPacket) throws Exception {
        ObjectNode root = (ObjectNode) JSON.readTree(Files.readAllBytes(Path.of(BARS_SOURCE)));
        if (families) root.putObject("scorerFamilies").put(P, "OPENAI").put(S, "ANTHROPIC");
        ((ObjectNode) root.path(BARS)).put("ratedRationales", 2).put("minAdequateRationales", 1);
        if (dryRunPacket != null) for (String role : List.of(P, S))
            ((ObjectNode) root.path("limits").path(role)).put("isolationDryRunPacketId", dryRunPacket);
        Files.writeString(file, root.toString());
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file) + NEWLINE);
    }
    private static ObjectNode report(PilotPacketExport.Export export, PilotFamilies families) throws Exception {
        ObjectNode report = JSON.createObjectNode();
        ObjectNode digests = report.putObject(PACKET_SHA256);
        for (int index = 0; index < PACKETS.size(); index++)
            digests.put(PACKETS.get(index), FreezeRecord.sha256(export.packets().get(index)));
        report.put(SEALED_SHA256, export.keySha256());
        report.put(FAMILIES_SHA256, families.sha256OfBytes());
        report.put(SEED, 7);
        return report;
    }
    private static void writeReport(Path file, ObjectNode report) throws Exception {
        Files.deleteIfExists(file);
        Files.deleteIfExists(IntegritySupport.detached(file));
        IntegritySupport.create(file, (JSON.writeValueAsString(report) + NEWLINE).getBytes(StandardCharsets.UTF_8));
    }
    private static List<String> itemIds(Path packetFile) throws Exception {
        List<String> ids = new ArrayList<>();
        for (JsonNode item : JSON.readTree(Files.readAllBytes(packetFile)).path("outputs").path(0).path("items"))
            ids.add(item.path("itemId").asText());
        return ids;
    }
    private static String run(Map<String, String> properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PilotScoringOperator.run(properties, new PrintStream(bytes, true, StandardCharsets.UTF_8), CLOCK);
        return bytes.toString(StandardCharsets.UTF_8);
    }
    private static void refused(Map<String, String> properties, String message) {
        PrintStream sink = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertThatThrownBy(() -> PilotScoringOperator.run(properties, sink, CLOCK))
                .isInstanceOf(PilotScoringOperator.InvalidPilotScoring.class).hasMessage(message);
    }
    private static List<JsonNode> lines(Path log) throws Exception {
        List<JsonNode> nodes = new ArrayList<>();
        for (String line : Files.readAllLines(log)) nodes.add(JSON.readTree(line));
        return nodes;
    }
    private static String permissions(Path file) throws Exception {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(file));
    }
    /** Prompt records rebuilt from the prompt files themselves, independently of the operator. */
    private static Map<PilotInvocationLog.RolePacket, ScorerPromptRender.PromptRecord> prompts(Rig rig) throws Exception {
        Map<PilotInvocationLog.RolePacket, ScorerPromptRender.PromptRecord> records = new HashMap<>();
        for (String role : List.of(P, S)) for (String packet : PACKETS) {
            Path prompt = rig.prompt(role, packet);
            if (!Files.exists(prompt)) continue;
            Path template = P.equals(role) ? rig.templateP : rig.templateS;
            records.put(new PilotInvocationLog.RolePacket(role, packet), new ScorerPromptRender.PromptRecord(role,
                    FreezeRecord.sha256(template), FreezeRecord.sha256(prompt), prompt, Files.size(prompt)));
        }
        return records;
    }
    private static PilotInvocationLog.LogVerdict validate(Rig rig) throws Exception {
        return PilotInvocationLog.validate(rig.log(), rig.bars, rig.families, prompts(rig), rig.bars.sha256(),
                rig.export.keySha256());
    }
    private static Map<String, String> with(Map<String, String> base, String name, String value) {
        Map<String, String> copy = new HashMap<>(base);
        if (value == null) copy.remove(name); else copy.put(name, value);
        return copy;
    }
    private Rig started(String name) throws Exception {
        Rig rig = new Rig(temp.resolve(name));
        run(rig.start);
        return rig;
    }

    /** Test 1's flow: start, all 12 renders, P dry run, P scoring with an unparseable pilot-02 and its retry, S scoring. */
    private static Map<String, Path> wholeFlow(Rig rig) throws Exception {
        assertThat(run(rig.start)).startsWith("pilot scoring start PASS: run record sha256 ");
        for (String role : List.of(P, S)) for (String packet : PACKETS)
            assertThat(run(rig.render(role, packet))).startsWith("pilot scoring render PASS: " + role + SPACE + packet);
        Map<String, Path> outputs = new LinkedHashMap<>();
        StringBuilder printed = new StringBuilder();
        printed.append(run(rig.record(P, PILOT_01, DRY_RUN, COMPLETED, rig.scores(P, PILOT_01))));
        for (String packet : PACKETS) {
            if (PILOT_02.equals(packet)) {
                Path broken = rig.capture("not json");
                outputs.put(BROKEN_OUTPUT, broken);
                printed.append(run(rig.record(P, packet, SCORING, COMPLETED, broken)));
                Path retry = rig.scores(P, packet);
                outputs.put(RETRY_OUTPUT, retry);
                printed.append(run(rig.record(P, packet, RETRY, COMPLETED, retry)));
            } else printed.append(run(rig.record(P, packet, SCORING, COMPLETED, rig.scores(P, packet))));
        }
        for (String packet : PACKETS)
            printed.append(run(rig.record(S, packet, SCORING, COMPLETED, rig.scores(S, packet))));
        assertThat(printed.toString()).doesNotContain(STOP)
                .contains("pilot scoring record PASS: seq 1 P pilot-01 ISOLATION_DRY_RUN outcome PARSED leakHits 0")
                .contains("pilot scoring record PASS: seq 3 P pilot-02 SCORING outcome WHOLE_OUTPUT_UNPARSEABLE leakHits 0")
                .contains("pilot scoring record PASS: seq 4 P pilot-02 RETRY outcome PARSED leakHits 0");
        return outputs;
    }

    // ------------------------------------------------------------------ TEST 1

    @Test void wholeSyntheticScoringRunProducesALogThatValidateAccepts() throws Exception {
        Rig rig = new Rig(temp.resolve("whole"));
        Map<String, Path> outputs = wholeFlow(rig);
        PilotInvocationLog.LogVerdict verdict = validate(rig);
        assertThat(verdict.violations()).isEmpty();
        assertThat(verdict.valid()).isTrue();
        assertThat(verdict.stoppedByRole()).isEmpty();
        assertThat(verdict.invocationsByRole()).isEqualTo(Map.of(P, 8, S, 6));
        assertThat(verdict.scoredOutputSha256()).hasSize(12);
        String retryDigest = FreezeRecord.sha256(outputs.get(RETRY_OUTPUT));
        assertThat(verdict.scoredOutputSha256().get(new PilotInvocationLog.RolePacket(P, PILOT_02))).isEqualTo(retryDigest);
        List<JsonNode> log = lines(rig.log());
        assertThat(log).hasSize(15);
        JsonNode header = log.getFirst();
        assertThat(header.path("barsSha256").asText()).isEqualTo(rig.bars.sha256());
        assertThat(header.path("keySha256").asText()).isEqualTo(rig.export.keySha256());
        assertThat(header.path(FAMILIES_SHA256).asText()).isEqualTo(rig.families.sha256OfBytes());
        assertThat(header.path(STARTED_AT_PROPERTY).asText()).isEqualTo(CLOCK_INSTANT);
        for (JsonNode line : log.subList(1, log.size())) {
            String digest = line.path(OUTPUT_SHA256).asText();
            Path stored = rig.raw(digest, OUT);
            assertThat(FreezeRecord.sha256(stored)).isEqualTo(digest);
            assertThat(permissions(stored)).isEqualTo(PRIVATE);
            assertThat(line.path(LEAK_HITS).asInt()).isZero();
            assertThat(line.path(SESSION_ID).asText()).isEqualTo(P.equals(line.path(ROLE).asText())
                    ? SESSION_P : SESSION_S);
        }
        JsonNode broken = log.get(3);
        assertThat(broken.path("packetId").asText()).isEqualTo(PILOT_02);
        assertThat(broken.path(ATTEMPT + "Kind").asText()).isEqualTo(SCORING);
        assertThat(broken.path(OUTCOME).asText()).isEqualTo(UNPARSEABLE);
        assertThat(broken.path(OUTPUT_SHA256).asText()).isEqualTo(FreezeRecord.sha256(outputs.get(BROKEN_OUTPUT)));
        assertThat(Files.readAllBytes(rig.raw(retryDigest, OUT))).isEqualTo(Files.readAllBytes(outputs.get(RETRY_OUTPUT)));
        try (Stream<Path> files = Files.list(rig.run.resolve(RAW))) {
            assertThat(files.map(path -> path.getFileName().toString())).noneMatch(name -> name.endsWith(REPLACED));
        }
        assertThat(Files.readString(rig.run.resolve(RUN_RECORD))).doesNotContain("compositionBySource", SEED);
    }

    // ------------------------------------------------------------------ TEST 2

    @Test void sealedKeyPathInAMissingDirectoryIsNeverOpened() throws Exception {
        Rig rig = new Rig(temp.resolve("absent"));
        rig.start.put(SEALED_KEY_PATH, rig.root.resolve(NOT_MOUNTED).resolve(SEALED_NAME).toString());
        wholeFlow(rig);
        assertThat(validate(rig).valid()).isTrue();
        assertThat(Files.exists(rig.root.resolve(NOT_MOUNTED))).isFalse();
        Path leak = rig.capture(rig.rows(P, PILOT_03, "copied from " + SEALED_NAME));
        String printed = run(rig.record(P, PILOT_03, SCORING, COMPLETED, leak));
        JsonNode last = lines(rig.log()).getLast();
        assertThat(last.path(LEAK_HITS).asInt()).isPositive();
        assertThat(printed).contains("leakHits " + last.path(LEAK_HITS).asInt()).contains(STOP_LINE);
    }

    // ------------------------------------------------------------------ TESTS 3-7

    @Test void errorWithoutOutputAndWithoutSessionIsRecorded() throws Exception {
        Rig rig = started("error");
        run(rig.render(P, PILOT_01));
        Map<String, String> properties = with(rig.record(P, PILOT_01, SCORING, ERROR, null), SESSION_ID, null);
        properties.remove(REPORTED_MODEL);
        assertThat(run(properties)).contains(OUTCOME_ERROR);
        JsonNode line = lines(rig.log()).getLast();
        assertThat(line.path(SESSION_ID).isNull()).isTrue();
        assertThat(line.path(OUTPUT_SHA256).isNull()).isTrue();
        assertThat(line.path(REPORTED_MODEL).isNull()).isTrue();
        assertThat(line.path(OUTCOME).asText()).isEqualTo(ERROR);
        assertThat(Files.exists(rig.run.resolve(RAW))).isFalse();

        Path partial = rig.capture("partial output before the tool failed");
        assertThat(run(rig.record(P, PILOT_01, SCORING, ERROR, partial))).contains(OUTCOME_ERROR);
        JsonNode withOutput = lines(rig.log()).getLast();
        assertThat(withOutput.path(OUTPUT_SHA256).asText()).isEqualTo(FreezeRecord.sha256(partial));
        assertThat(Files.readAllBytes(rig.raw(FreezeRecord.sha256(partial), OUT))).isEqualTo(Files.readAllBytes(partial));
    }

    @Test void aCallAfterAStopIsStillRecorded() throws Exception {
        Rig rig = started("stop");
        run(rig.render(P, PILOT_01));
        run(rig.render(P, PILOT_03));
        run(rig.record(P, PILOT_01, SCORING, REFUSAL, rig.capture("I cannot help with this request.")));
        assertThat(run(rig.record(P, PILOT_03, SCORING, COMPLETED, rig.scores(P, PILOT_03))))
                .contains("seq 2 P pilot-03 SCORING outcome PARSED");
        assertThat(lines(rig.log()).get(1).path(OUTCOME).asText()).isEqualTo(REFUSAL);
        PilotInvocationLog.LogVerdict verdict = validate(rig);
        assertThat(verdict.violations()).contains("INVOCATION_AFTER_STOP");
        assertThat(verdict.stoppedByRole()).containsEntry(P, REFUSAL);
    }

    @Test void aBrandInTheOutputIsCountedNotRefused() throws Exception {
        Rig rig = started("brand");
        run(rig.render(P, PILOT_01));
        Path output = rig.capture(rig.rows(P, PILOT_01, "a gpt answer"));
        String printed = run(rig.record(P, PILOT_01, SCORING, COMPLETED, output));
        assertThat(printed).contains(OUTCOME_PARSED).contains(STOP_LINE);
        assertThat(lines(rig.log()).getLast().path(LEAK_HITS).asInt()).isPositive();
        assertThat(validate(rig).stoppedByRole()).isEqualTo(Map.of(P, LEAK, S, LEAK));
    }

    @Test void identicalOutputsShareOneStoredCopy() throws Exception {
        Rig rig = started("identical");
        run(rig.render(S, PILOT_01));
        String rows = rig.rows(S, PILOT_01, null);
        run(rig.record(S, PILOT_01, DRY_RUN, COMPLETED, rig.capture(rows)));
        run(rig.record(S, PILOT_01, SCORING, COMPLETED, rig.capture(rows)));
        List<JsonNode> log = lines(rig.log());
        assertThat(log).hasSize(3);
        assertThat(log.get(1).path(OUTPUT_SHA256).asText()).isEqualTo(log.get(2).path(OUTPUT_SHA256).asText());
        try (Stream<Path> files = Files.list(rig.run.resolve(RAW))) {
            assertThat(files.map(path -> path.getFileName().toString()).toList())
                    .containsExactly(log.get(1).path(OUTPUT_SHA256).asText() + OUT);
        }
    }

    @Test void malformedUtf8IsRecordedAsWholeOutputUnparseable() throws Exception {
        Rig rig = started("malformed");
        run(rig.render(P, PILOT_01));
        byte[] malformed = {(byte) 0xC3, (byte) 0x28};
        String digest = FreezeRecord.sha256(malformed);
        String printed = run(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.capture(malformed)));
        assertThat(printed).contains("outcome WHOLE_OUTPUT_UNPARSEABLE leakHits 0").doesNotContain(STOP);
        JsonNode line = lines(rig.log()).getLast();
        assertThat(line.path(OUTCOME).asText()).isEqualTo(UNPARSEABLE);
        assertThat(line.path(OUTPUT_SHA256).asText()).isEqualTo(digest);
        assertThat(Files.readAllBytes(rig.raw(digest, OUT))).isEqualTo(malformed);
        Path replaced = rig.raw(digest, REPLACED);
        assertThat(Files.readString(replaced)).isEqualTo("�(");
        assertThat(permissions(replaced)).isEqualTo(PRIVATE);

        byte[] branded = {'o', 'p', 'e', 'n', 'a', 'i', ' ', (byte) 0xC3, (byte) 0x28};
        String brandedPrinted = run(rig.record(P, PILOT_01, RETRY, COMPLETED, rig.capture(branded)));
        assertThat(brandedPrinted).contains(STOP_LINE).contains("outcome WHOLE_OUTPUT_UNPARSEABLE");
        assertThat(lines(rig.log()).getLast().path(LEAK_HITS).asInt()).isPositive();
        assertThat(Files.exists(rig.raw(FreezeRecord.sha256(branded), REPLACED))).isTrue();

        run(rig.render(S, PILOT_01));
        Path valid = rig.scores(S, PILOT_01);
        run(rig.record(S, PILOT_01, SCORING, COMPLETED, valid));
        assertThat(Files.exists(rig.raw(FreezeRecord.sha256(valid), OUT))).isTrue();
        assertThat(Files.exists(rig.raw(FreezeRecord.sha256(valid), REPLACED))).isFalse();
    }

    // ------------------------------------------------------------------ TEST 8

    @Test void assemblyReportFieldsAreTheOnesTheAssemblerWrites() throws Exception {
        String source = Files.readString(Path.of("src/test/java/com/studysnap/backend/benchmark/PilotFixtureAssembly.java"));
        assertThat(source).contains("report.put(\"packetSha256\"", "report.put(\"sealedSha256\"",
                "report.put(\"familiesSha256\"");
    }

    // ------------------------------------------------------------------ TEST 9: refusals, in TASK order

    @Test void refusesAnUnknownMode() throws Exception {
        Rig rig = new Rig(temp.resolve(MODE));
        for (String mode : new String[] {null, EMPTY, "bogus", "START", "INGEST", "Seal"})
            refused(with(rig.start, MODE, mode), "Unknown pilot scoring mode");
        refused(with(rig.start, MODE, INGEST), M_RUN_RECORD);
        refused(with(rig.start, MODE, SEAL), M_RUN_RECORD);
        assertThat(Files.exists(rig.run)).isFalse();
    }

    @Test void refusesAMissingProperty() throws Exception {
        Rig rig = new Rig(temp.resolve("missing"));
        refused(with(rig.start, RUN, null), "Missing pilot scoring property: run");
        refused(with(rig.start, TEMPLATE_S, SPACE), "Missing pilot scoring property: templateS");
        refused(with(rig.start, TEMPLATE_S_SHA256, null), "Missing pilot scoring property: templateSSha256");
    }

    @Test void refusesARelativePath() throws Exception {
        Rig rig = new Rig(temp.resolve("relative"));
        refused(with(rig.start, REPORT, ASSEMBLY_REPORT), M_NOT_ABSOLUTE_REPORT);
        refused(with(rig.start, REPORT, rig.root.resolve(REPORT) + "/../report/assembly-report.json"),
                M_NOT_ABSOLUTE_REPORT);
    }

    @Test void refusesAPathInsideTheRepository() throws Exception {
        Rig rig = new Rig(temp.resolve("repository"));
        Path committed = StageRunner.findRepo(Path.of(EMPTY).toAbsolutePath().normalize())
                .resolve("backend").resolve(BARS_SOURCE);
        refused(with(rig.start, BARS, committed.toString()), "Pilot scoring path must be outside the repository: bars");
        assertThat(Files.exists(rig.run)).isFalse();
    }

    @Test void refusesARunDirectoryInsideTheSealedDirectory() throws Exception {
        Rig rig = new Rig(temp.resolve("sealed-run"));
        refused(with(rig.start, RUN, rig.sealedKeyPath.getParent().resolve(RUN).toString()),
                M_RUN_NOT_SEPARATE);
        refused(with(rig.start, RUN, rig.root.toString()), M_RUN_NOT_SEPARATE);
        Path link = Files.createSymbolicLink(rig.root.resolve("sealed-link"), rig.sealedKeyPath.getParent());
        refused(with(rig.start, RUN, link.resolve(RUN).toString()),
                M_RUN_NOT_SEPARATE);
        assertThat(Files.exists(rig.sealedKeyPath.resolveSibling(RUN))).isFalse();
    }

    @Test void refusesATemplateInsideTheSealedDirectory() throws Exception {
        Rig rig = new Rig(temp.resolve("sealed-template"));
        refused(with(rig.start, TEMPLATE_P, rig.sealedKeyPath.getParent().resolve(TEMPLATE_P_FILE).toString()),
                "Pilot scoring path must be separate from the sealed directory: templateP");
    }

    @Test void refusesANonEmptyRunDirectory() throws Exception {
        Rig rig = new Rig(temp.resolve("non-empty"));
        Files.createDirectories(rig.run);
        Files.writeString(rig.run.resolve(LEFT_OVER), "x");
        refused(rig.start, "Run directory must be new or empty");
        Files.delete(rig.run.resolve(LEFT_OVER));
        assertThat(run(rig.start)).startsWith("pilot scoring start PASS");
    }

    @Test void refusesARunDirectoryOverlappingThePackets() throws Exception {
        Rig rig = new Rig(temp.resolve("overlap"));
        refused(with(rig.start, RUN, rig.packets.resolve(RUN).toString()),
                M_RUN_OVERLAPS);
        Map<String, String> containing = with(rig.start, RUN, rig.root.resolve(FRESH).toString());
        refused(with(containing, PACKETS_PROPERTY, rig.root.resolve(FRESH).resolve(PACKETS_PROPERTY).toString()),
                M_RUN_OVERLAPS);
    }

    @Test void refusesAReportWhoseSidecarDiffers() throws Exception {
        Rig rig = new Rig(temp.resolve("report-sidecar"));
        Files.writeString(IntegritySupport.detached(rig.report), FreezeRecord.sha256(new byte[] {1}) + NEWLINE);
        refused(rig.start, M_REPORT_MISMATCH);
        Files.delete(IntegritySupport.detached(rig.report));
        refused(rig.start, M_REPORT_MISMATCH);
    }

    @Test void refusesAReportWithoutFamiliesDigest() throws Exception {
        Rig rig = new Rig(temp.resolve("report-fields"));
        ObjectNode report = report(rig.export, rig.families);
        report.remove(FAMILIES_SHA256);
        writeReport(rig.report, report);
        refused(rig.start, "Assembly report field invalid: familiesSha256");
        report = report(rig.export, rig.families);
        report.remove(SEALED_SHA256);
        writeReport(rig.report, report);
        refused(rig.start, "Assembly report field invalid: sealedSha256");
        report = report(rig.export, rig.families);
        ((ObjectNode) report.path(PACKET_SHA256)).remove(PILOT_06);
        writeReport(rig.report, report);
        refused(rig.start, M_PACKET_SHA256);
        report = report(rig.export, rig.families);
        ((ObjectNode) report.path(PACKET_SHA256)).put(PILOT_03, "not-a-digest");
        writeReport(rig.report, report);
        refused(rig.start, M_PACKET_SHA256);
        report = report(rig.export, rig.families);
        ((ObjectNode) report.path(PACKET_SHA256)).put(PILOT_07, FreezeRecord.sha256(new byte[] {5}));
        writeReport(rig.report, report);
        refused(rig.start, M_PACKET_SHA256);
    }

    @Test void refusesUnloadableBars() throws Exception {
        Rig rig = new Rig(temp.resolve("bars-unloadable"));
        Files.writeString(IntegritySupport.detached(rig.barsFile), FreezeRecord.sha256(new byte[] {2}) + NEWLINE);
        PrintStream sink = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        Map<String, String> properties = rig.start;
        assertThatThrownBy(() -> PilotScoringOperator.run(properties, sink, CLOCK))
                .isInstanceOf(PilotScoringOperator.InvalidPilotScoring.class).hasMessage("Cannot load pilot bars")
                .hasCauseInstanceOf(PilotBars.InvalidPilotBars.class);
    }

    @Test void refusesBarsWithoutScorerFamilies() throws Exception {
        Rig rig = new Rig(temp.resolve("bars-families"));
        writeBars(rig.barsFile, false, PILOT_01);
        refused(rig.start, "Family bars required");
    }

    @Test void refusesADryRunPacketOutsideThePilot() throws Exception {
        Rig rig = new Rig(temp.resolve("bars-dry-run"));
        writeBars(rig.barsFile, true, null);
        refused(rig.start, "Dry-run packet is not a pilot packet: P");
    }

    @Test void refusesAnExtraPacketFile() throws Exception {
        Rig rig = new Rig(temp.resolve("extra-packet"));
        Files.writeString(rig.packets.resolve(PILOT_07_FILE), EMPTY_OBJECT_LINE);
        refused(rig.start, M_PACKET_SET);
        Files.delete(rig.packets.resolve(PILOT_07_FILE));
        Files.move(rig.packets.resolve(PILOT_06_FILE), rig.root.resolve(PILOT_06_FILE));
        refused(rig.start, M_PACKET_SET);
        Files.createSymbolicLink(rig.packets.resolve(PILOT_06_FILE), rig.root.resolve(PILOT_06_FILE));
        refused(rig.start, M_PACKET_SET);
    }

    @Test void refusesAPacketWhoseDigestDiffers() throws Exception {
        Rig rig = new Rig(temp.resolve("packet-digest"));
        Files.writeString(rig.packets.resolve("pilot-03.jsonl"), SPACE, java.nio.file.StandardOpenOption.APPEND);
        refused(rig.start, "Packet digest differs from assembly report: pilot-03");
    }

    @Test void refusesATemplateWhoseDigestDiffers() throws Exception {
        Rig rig = new Rig(temp.resolve("template-digest"));
        refused(with(rig.start, TEMPLATE_S_SHA256, FreezeRecord.sha256(new byte[] {3})),
                "Template digest differs from the frozen value: S");
    }

    @Test void refusesAnUnloadableMapping() throws Exception {
        Rig rig = new Rig(temp.resolve(MAPPING));
        Files.writeString(IntegritySupport.detached(rig.mappingFile), FreezeRecord.sha256(new byte[] {4}) + NEWLINE);
        refused(rig.start, "Cannot load evidence mapping");
        assertThat(Files.exists(rig.run)).isFalse();
    }

    @Test void refusesAMissingRunRecord() throws Exception {
        Rig rig = started("run-record-missing");
        Files.delete(rig.run.resolve(RUN_RECORD));
        refused(rig.render(P, PILOT_01), M_RUN_RECORD);
        Rig never = new Rig(temp.resolve("never-started"));
        refused(never.render(P, PILOT_01), M_RUN_RECORD);
        refused(never.record(P, PILOT_01, SCORING, ERROR, null), M_RUN_RECORD);
    }

    @Test void refusesAChangedRunRecord() throws Exception {
        Rig rig = started("run-record-changed");
        Files.writeString(rig.run.resolve(RUN_RECORD), SPACE, java.nio.file.StandardOpenOption.APPEND);
        refused(rig.render(P, PILOT_01), M_RUN_RECORD);
        refused(rig.record(P, PILOT_01, SCORING, ERROR, null), M_RUN_RECORD);
    }

    @Test void renderAndRecordRefuseASealedRun() throws Exception {
        Rig rig = started(SEALED);
        run(rig.render(P, PILOT_01));
        Files.writeString(rig.run.resolve(SCORING_SEAL), EMPTY_OBJECT_LINE);
        refused(rig.render(P, PILOT_02), M_SEALED);
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.scores(P, PILOT_01)), M_SEALED);
        refused(rig.mode(INGEST), M_SEALED);
        refused(rig.mode(SEAL), M_SEALED);
        assertThat(lines(rig.log())).hasSize(1);
        assertThat(Files.exists(rig.prompt(P, PILOT_02))).isFalse();
        assertThat(Files.exists(rig.run.resolve(SCORES))).isFalse();
        Files.move(rig.run.resolve(SCORING_SEAL), IntegritySupport.detached(rig.run.resolve(SCORING_SEAL)));
        refused(rig.render(P, PILOT_02), M_SEALED);
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.scores(P, PILOT_01)), M_SEALED);
        refused(rig.mode(INGEST), M_SEALED);
        refused(rig.mode(SEAL), M_SEALED);
        assertThat(Files.exists(rig.run.resolve(SCORING_SEAL))).isFalse();
    }

    @Test void refusesAChangedPinnedInput() throws Exception {
        for (String name : List.of(BARS, MAPPING, TEMPLATE_P, TEMPLATE_S)) {
            Rig rig = started("pinned-" + name);
            Path file = Path.of(rig.start.get(name));
            Files.writeString(file, SPACE, java.nio.file.StandardOpenOption.APPEND);
            refused(rig.render(P, PILOT_01), M_PINNED + name);
            refused(rig.record(P, PILOT_01, SCORING, ERROR, null), M_PINNED + name);
        }
    }

    @Test void refusesAnUnknownRole() throws Exception {
        Rig rig = started(ROLE);
        refused(rig.render(ROLE_H, PILOT_01), M_ROLE);
        refused(with(rig.render(P, PILOT_01), ROLE, null), M_ROLE);
        refused(with(rig.record(P, PILOT_01, SCORING, ERROR, null), ROLE, ROLE_H), M_ROLE);
    }

    @Test void refusesAnUnknownPacket() throws Exception {
        Rig rig = started(PACKET);
        refused(rig.render(P, PILOT_07), M_UNKNOWN_PACKET);
        refused(rig.record(S, PILOT_07, SCORING, ERROR, null), M_UNKNOWN_PACKET);
    }

    @Test void renderRefusesAPacketChangedAfterStart() throws Exception {
        Rig rig = started("packet-changed");
        Files.writeString(rig.packets.resolve(PILOT_01_FILE), SPACE, java.nio.file.StandardOpenOption.APPEND);
        refused(rig.render(P, PILOT_01), M_PACKET_DIGEST_01);
        assertThat(Files.exists(rig.prompt(P, PILOT_01))).isFalse();
    }

    @Test void recordRefusesAPacketChangedAfterRender() throws Exception {
        Rig rig = started("packet-changed-record");
        run(rig.render(P, PILOT_01));
        Path output = rig.scores(P, PILOT_01);
        Files.writeString(rig.packets.resolve(PILOT_01_FILE), SPACE, java.nio.file.StandardOpenOption.APPEND);
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, output), M_PACKET_DIGEST_01);
    }

    @Test void refusesAnAlreadyRenderedPrompt() throws Exception {
        Rig rig = started("rendered-twice");
        run(rig.render(P, PILOT_01));
        Path prompt = rig.prompt(P, PILOT_01);
        Files.writeString(prompt, "kept", java.nio.file.StandardOpenOption.APPEND);
        byte[] before = Files.readAllBytes(prompt);
        refused(rig.render(P, PILOT_01), M_ALREADY_RENDERED);
        assertThat(Files.readAllBytes(prompt)).isEqualTo(before);
        Files.delete(prompt);
        refused(rig.render(P, PILOT_01), M_ALREADY_RENDERED);
    }

    @Test void refusesATemplateWithTwoPlaceholders() throws Exception {
        Rig rig = new Rig(temp.resolve("two-placeholders"));
        Files.writeString(rig.templateP, "A {{PACKET_JSONL}} B {{PACKET_JSONL}}\n");
        rig.start.put(TEMPLATE_P_SHA256, FreezeRecord.sha256(rig.templateP));
        run(rig.start);
        refused(rig.render(P, PILOT_01), "Scorer prompt refused: Exactly one packet placeholder required");
        assertThat(Files.exists(rig.prompt(P, PILOT_01))).isFalse();
    }

    @Test void refusesARenderedPromptWithLeakHits() throws Exception {
        Rig rig = new Rig(temp.resolve("leaky-template"));
        Files.writeString(rig.templateP, "Synthetic reviewer for openai.\n{{PACKET_JSONL}}\n");
        rig.start.put(TEMPLATE_P_SHA256, FreezeRecord.sha256(rig.templateP));
        run(rig.start);
        refused(rig.render(P, PILOT_01), "Rendered prompt has leak hits: BRAND");
        assertThat(Files.exists(rig.prompt(P, PILOT_01))).isTrue();
        refused(rig.render(P, PILOT_01), M_ALREADY_RENDERED);
    }

    @Test void renderPassesTheSealedKeyPathToThePreScan() throws Exception {
        Rig rig = new Rig(temp.resolve("key-name-template"));
        Files.writeString(rig.templateS, "Synthetic reviewer S. Never open " + SEALED_NAME + ".\n{{PACKET_JSONL}}\n");
        rig.start.put(TEMPLATE_S_SHA256, FreezeRecord.sha256(rig.templateS));
        run(rig.start);
        refused(rig.render(S, PILOT_01), "Rendered prompt has leak hits: KEY_NAME");
        assertThat(Files.exists(rig.sealedKeyPath)).isTrue();
    }

    @Test void refusesAnUnreadableRawOutput() throws Exception {
        Rig rig = started("unreadable-output");
        run(rig.render(P, PILOT_01));
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.captures.resolve("never-written.txt")),
                "Raw output source cannot be read");
        assertThat(lines(rig.log())).hasSize(1);
        assertThat(Files.exists(rig.run.resolve(RAW))).isFalse();
    }

    @Test void refusesAnUnknownAttemptKind() throws Exception {
        Rig rig = started(ATTEMPT);
        refused(rig.record(P, PILOT_01, "DRY_RUN", ERROR, null), M_ATTEMPT);
        refused(with(rig.record(P, PILOT_01, SCORING, ERROR, null), ATTEMPT, null), M_ATTEMPT);
    }

    @Test void refusesAnUnknownOutcome() throws Exception {
        Rig rig = started(OUTCOME);
        refused(rig.record(P, PILOT_01, SCORING, PARSED, null), M_OUTCOME);
        refused(rig.record(P, PILOT_01, SCORING, UNPARSEABLE, null), M_OUTCOME);
    }

    @Test void refusesABadStartedAt() throws Exception {
        Rig rig = started("started-at");
        refused(with(rig.record(P, PILOT_01, SCORING, ERROR, null), STARTED_AT_PROPERTY, "yesterday"),
                M_STARTED_AT);
        refused(with(rig.record(P, PILOT_01, SCORING, ERROR, null), STARTED_AT_PROPERTY, null),
                M_STARTED_AT);
    }

    @Test void refusesNegativeTokens() throws Exception {
        Rig rig = started("tokens");
        refused(with(rig.record(P, PILOT_01, SCORING, ERROR, null), INPUT_TOKENS, "-1"),
                M_TOKENS);
        refused(with(rig.record(P, PILOT_01, SCORING, ERROR, null), OUTPUT_TOKENS, "1.5"),
                M_TOKENS);
        run(rig.render(P, PILOT_01));
        Map<String, String> absent = with(with(rig.record(P, PILOT_01, SCORING, ERROR, null), INPUT_TOKENS, null),
                OUTPUT_TOKENS, "0");
        run(absent);
        JsonNode line = lines(rig.log()).getLast();
        assertThat(line.path(INPUT_TOKENS).isNull()).isTrue();
        assertThat(line.path(OUTPUT_TOKENS).asLong()).isZero();
    }

    @Test void refusesARecordBeforeRender() throws Exception {
        Rig rig = started("before-render");
        refused(rig.record(S, PILOT_04, SCORING, COMPLETED, rig.scores(S, PILOT_04)), "Prompt not rendered: S pilot-04");
        assertThat(Files.exists(rig.run.resolve(RAW))).isFalse();
    }

    @Test void refusesAPromptEditedAfterRender() throws Exception {
        Rig rig = started("prompt-edited");
        run(rig.render(P, PILOT_01));
        Path output = rig.scores(P, PILOT_01);
        Path prompt = rig.prompt(P, PILOT_01);
        Files.writeString(prompt, SPACE, java.nio.file.StandardOpenOption.APPEND);
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, output), "Rendered prompt changed since render: P pilot-01");
        assertThat(lines(rig.log())).hasSize(1);

        run(rig.render(S, PILOT_01));
        Path record = rig.prompt(S, PILOT_01).resolveSibling(rig.prompt(S, PILOT_01).getFileName() + ".record.json");
        ObjectNode original = (ObjectNode) JSON.readTree(Files.readAllBytes(record));
        Path scores = rig.scores(S, PILOT_01);
        Files.writeString(record, original.deepCopy().put("templateSha256", FreezeRecord.sha256(rig.templateP)).toString());
        refused(rig.record(S, PILOT_01, SCORING, COMPLETED, scores), M_PROMPT_CHANGED_S);
        Files.writeString(record, original.deepCopy().put(ROLE, P).toString());
        refused(rig.record(S, PILOT_01, SCORING, COMPLETED, scores), M_PROMPT_CHANGED_S);
        Files.writeString(record, original.toString());
        assertThat(run(rig.record(S, PILOT_01, SCORING, COMPLETED, scores))).contains(OUTCOME_PARSED);
    }

    @Test void refusesACompletedCallWithoutOutput() throws Exception {
        Rig rig = started("no-output");
        run(rig.render(P, PILOT_01));
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, null), M_OUTPUT_REQUIRED);
        refused(rig.record(P, PILOT_01, SCORING, REFUSAL, null), M_OUTPUT_REQUIRED);
        refused(rig.record(P, PILOT_01, SCORING, "LIMIT_REACHED", null), M_OUTPUT_REQUIRED);
    }

    @Test void refusesAnOutputInsideTheRunDirectory() throws Exception {
        Rig rig = started("output-inside");
        run(rig.render(P, PILOT_01));
        Path inside = rig.run.resolve(PASTED);
        Files.writeString(inside, rig.rows(P, PILOT_01, null));
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, inside),
                M_OUTPUT_PLACEMENT);
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.packets.resolve(PASTED)),
                M_OUTPUT_PLACEMENT);
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.sealedKeyPath.resolveSibling(PASTED)),
                "Pilot scoring path must be separate from the sealed directory: output");
        assertThat(lines(rig.log())).hasSize(1);
    }

    @Test void refusesAStoredCopyWithOtherBytes() throws Exception {
        Rig rig = started("stored-copy");
        run(rig.render(P, PILOT_01));
        Path output = rig.scores(P, PILOT_01);
        Path stored = rig.raw(FreezeRecord.sha256(output), OUT);
        Files.createDirectories(stored.getParent());
        Files.writeString(stored, OTHER_BYTES);
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, output), "Raw output differs from its stored copy");
        assertThat(Files.readString(stored)).isEqualTo(OTHER_BYTES);
        assertThat(lines(rig.log())).hasSize(1);
    }

    @Test void refusesANullSessionOnACompletedCall() throws Exception {
        Rig rig = started("null-session");
        run(rig.render(P, PILOT_01));
        Path output = rig.scores(P, PILOT_01);
        refused(with(rig.record(P, PILOT_01, SCORING, COMPLETED, output), SESSION_ID, null),
                "Invocation refused by the log: Invalid entry: [INVALID_INVOCATION]");
        String digest = FreezeRecord.sha256(output);
        assertThat(Files.readAllBytes(rig.raw(digest, OUT))).isEqualTo(Files.readAllBytes(output));
        assertThat(lines(rig.log())).hasSize(1);
        assertThat(run(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.capture(Files.readAllBytes(output)))))
                .contains("seq 1 P pilot-01 SCORING outcome PARSED leakHits 0");
        List<JsonNode> log = lines(rig.log());
        assertThat(log).hasSize(2);
        assertThat(log.get(1).path(KIND).asText()).isEqualTo(INVOCATION);
        assertThat(log.get(1).path(OUTPUT_SHA256).asText()).isEqualTo(digest);
        try (Stream<Path> files = Files.list(rig.run.resolve(RAW))) {
            assertThat(files.map(path -> path.getFileName().toString()).toList()).containsExactly(digest + OUT);
        }
    }

    // ------------------------------------------------------------------ ADDED FOR PART B, item 4

    @Test void refusesAReportDigestThatIsTextButNotADigest() throws Exception {
        Rig rig = new Rig(temp.resolve("report-text-digests"));
        ObjectNode report = report(rig.export, rig.families);
        report.put(SEALED_SHA256, "not-a-digest");
        writeReport(rig.report, report);
        refused(rig.start, "Assembly report field invalid: sealedSha256");
        assertThat(Files.exists(rig.run)).isFalse();
        report = report(rig.export, rig.families);
        report.put(FAMILIES_SHA256, rig.families.sha256OfBytes().toUpperCase(java.util.Locale.ROOT));
        writeReport(rig.report, report);
        refused(rig.start, "Assembly report field invalid: familiesSha256");
        assertThat(Files.exists(rig.run)).isFalse();
    }

    @Test void refusesASelfReferencingSymlinkAsACheckedPath() throws Exception {
        Rig rig = new Rig(temp.resolve("self-link"));
        Path loop = rig.root.resolve("loop");
        Files.createSymbolicLink(loop, loop.getFileName());
        refused(with(rig.start, RUN, loop.toString()), M_NOT_SEPARATE + RUN);
        refused(with(rig.start, TEMPLATE_P, loop.toString()), M_NOT_SEPARATE + TEMPLATE_P);
        assertThat(Files.isSymbolicLink(loop)).isTrue();
    }

    // ------------------------------------------------------------------ PART B helpers

    /** Started run with P and S scored on pilot-01 and pilot-02: two non-clean rows per role, the minimum sample. */
    private Rig scored(String name) throws Exception {
        Rig rig = started(name);
        for (String role : List.of(P, S)) for (String packet : List.of(PILOT_01, PILOT_02)) {
            run(rig.render(role, packet));
            run(rig.record(role, packet, SCORING, COMPLETED, rig.scores(role, packet)));
        }
        return rig;
    }
    /** Appends a validly chained line straight through the log, bypassing the operator's record mode. */
    private static void appendLine(Rig rig, String packet, String attempt, String outcome, String outputSha256)
            throws Exception {
        PilotInvocationLog.append(rig.log(), new PilotInvocationLog.Invocation(P, packet, SESSION_P, attempt,
                rig.bars.limits(P).model(), rig.bars.limits(P).model(), "CODEX_JSON",
                FreezeRecord.sha256(rig.prompt(P, PILOT_01)), outputSha256, 100L, 20L, outcome, 0, STARTED_AT));
    }
    private static Map<String, ClassAScoreFilesV2.ItemScores> loadBlind(Rig rig) {
        Path scores = rig.run.resolve(SCORES);
        return ClassAScoreFilesV2.loadBlind(ClassAPacketIndex.loadPilot(rig.packets), scores.resolve("P.jsonl"),
                scores.resolve("S.jsonl"), scores.resolve("H.jsonl"), ClassAScoreSchemaV2Test.MAPPING);
    }
    private static ClassAScoreFilesV2.Slot slot(ClassAScoreFilesV2.ItemScores item, String role) {
        return P.equals(role) ? item.p() : item.s();
    }
    private static Set<RationaleSample.NonCleanRow> samplePairs(Rig rig) throws Exception {
        Set<RationaleSample.NonCleanRow> pairs = new java.util.LinkedHashSet<>();
        for (String line : Files.readAllLines(rig.run.resolve(SAMPLE))) {
            JsonNode node = JSON.readTree(line);
            pairs.add(new RationaleSample.NonCleanRow(node.path(ITEM_ID).asText(), node.path(SCORER_ROLE).asText()));
        }
        return pairs;
    }
    private static Map<String, JsonNode> sealedFiles(JsonNode seal) {
        Map<String, JsonNode> files = new LinkedHashMap<>();
        for (JsonNode file : seal.path("files")) files.put(file.path(PATH).asText(), file);
        return files;
    }
    private static void markCritical(ObjectNode row, String type) {
        row.put(CRITICAL, true).put(CRITICAL_TYPE, type);
        ClassAScoreSchemaV2Test.evidence(row);
    }

    // ------------------------------------------------------------------ TEST 10

    @Test void wholeSyntheticRunIngestsSamplesAndSeals() throws Exception {
        Rig rig = new Rig(temp.resolve("whole-b"));
        Map<String, Path> outputs = wholeFlow(rig);
        assertThat(validate(rig).valid()).isTrue();

        String printed = run(rig.mode(INGEST));
        assertThat(printed).isEqualTo("pilot scoring ingest PASS: P OK 24 MISSING 0 INVALID 0; "
                + "S OK 24 MISSING 0 INVALID 0; rationale sample 4 rows" + System.lineSeparator());
        Path scores = rig.run.resolve(SCORES);
        assertThat(Files.size(scores.resolve("H.jsonl"))).isZero();
        List<String> pLines = Files.readAllLines(scores.resolve("P.jsonl"));
        assertThat(pLines).hasSize(24);
        List<String> retryRows = Files.readAllLines(outputs.get(RETRY_OUTPUT));
        assertThat(pLines).containsAll(retryRows);
        assertThat(Files.readAllLines(scores.resolve("S.jsonl"))).hasSize(24);

        Map<String, ClassAScoreFilesV2.ItemScores> loaded = loadBlind(rig);
        assertThat(loaded).hasSize(24);
        for (ClassAScoreFilesV2.ItemScores item : loaded.values()) {
            assertThat(item.p().status()).isEqualTo(ClassAScoreFilesV2.Status.OK);
            assertThat(item.s().status()).isEqualTo(ClassAScoreFilesV2.Status.OK);
        }
        // The key-free sample equals the keyed path's; the test, not the operator, loads the synthetic key.
        Set<RationaleSample.NonCleanRow> keyed = new java.util.LinkedHashSet<>();
        for (OwnerTimingSheet.RationaleRating rating
                : PilotTestKeys.ratings(PilotKey.load(rig.export.keyPath()), loaded, rig.bars).ratings())
            keyed.add(new RationaleSample.NonCleanRow(rating.itemId(), rating.scorerRole()));
        Set<RationaleSample.NonCleanRow> sample = samplePairs(rig);
        assertThat(sample).hasSize(2 * rig.bars.ratedRationales).isEqualTo(keyed);
        // Fixture strength: seed 0, and candidates that include clean rows, would each give another sample.
        List<RationaleSample.NonCleanRow> nonClean = new ArrayList<>();
        List<RationaleSample.NonCleanRow> everyOk = new ArrayList<>();
        for (String role : List.of(P, S)) for (var entry : loaded.entrySet()) {
            ClassAScoreFilesV2.Slot slot = slot(entry.getValue(), role);
            everyOk.add(new RationaleSample.NonCleanRow(entry.getKey(), role));
            if (ClassAScoreSchemaV2.verdict(slot.row(), ClassAScoreSchemaV2Test.MAPPING) != ClassAScoreSchemaV2.Verdict.CLEAN)
                nonClean.add(new RationaleSample.NonCleanRow(entry.getKey(), role));
        }
        assertThat(nonClean).hasSize(12);
        assertThat(Set.copyOf(RationaleSample.select(nonClean, 0L, rig.bars.ratedRationales))).isNotEqualTo(sample);
        assertThat(Set.copyOf(RationaleSample.select(everyOk, rig.bars.rationaleSampleSeed, rig.bars.ratedRationales)))
                .isNotEqualTo(sample);
        for (String line : Files.readAllLines(rig.run.resolve(SAMPLE))) {
            JsonNode node = JSON.readTree(line);
            assertThat(node.path("row")).isEqualTo(slot(loaded.get(node.path(ITEM_ID).asText()),
                    node.path(SCORER_ROLE).asText()).row());
        }
        assertThat(IntegritySupport.detachedHash(rig.run.resolve(SAMPLE)))
                .isEqualTo(FreezeRecord.sha256(rig.run.resolve(SAMPLE)));

        String sealPrinted = run(rig.mode(SEAL));
        Path sealFile = rig.run.resolve(SCORING_SEAL);
        assertThat(sealPrinted).isEqualTo("pilot scoring seal PASS: seal sha256 " + FreezeRecord.sha256(sealFile)
                + System.lineSeparator());
        assertThat(IntegritySupport.detachedHash(sealFile)).isEqualTo(FreezeRecord.sha256(sealFile));
        JsonNode seal = JSON.readTree(Files.readAllBytes(sealFile));
        assertThat(seal.path("schema").asInt()).isEqualTo(1);
        assertThat(seal.path("runRecordSha256").asText()).isEqualTo(FreezeRecord.sha256(rig.run.resolve(RUN_RECORD)));
        assertThat(seal.path("logSha256").asText()).isEqualTo(FreezeRecord.sha256(rig.log()));

        Set<String> rawDigests = new TreeSet<>();
        for (JsonNode line : lines(rig.log()).subList(1, 15)) rawDigests.add(line.path(OUTPUT_SHA256).asText());
        assertThat(rawDigests).hasSize(13);
        Set<String> expected = new TreeSet<>(List.of(RUN_RECORD, RUN_RECORD + SIDECAR, "invocations.jsonl",
                "scores/P.jsonl", "scores/S.jsonl", "scores/H.jsonl", SAMPLE, SAMPLE + SIDECAR));
        for (String role : List.of(P, S)) for (String packet : PACKETS) {
            expected.add(PROMPTS + "/" + role + "-" + packet + PROMPT_SUFFIX);
            expected.add(PROMPTS + "/" + role + "-" + packet + PROMPT_SUFFIX + RECORD_SUFFIX);
        }
        for (String digest : rawDigests) expected.add(RAW + "/" + digest + OUT);
        Map<String, JsonNode> files = sealedFiles(seal);
        assertThat(new TreeSet<>(files.keySet())).isEqualTo(expected);
        assertThat(List.copyOf(files.keySet())).isSorted();
        int prompts = 0;
        for (var file : files.entrySet()) {
            String name = file.getKey();
            assertThat(file.getValue().path(SHA256).asText()).as(name).isEqualTo(FreezeRecord.sha256(rig.run.resolve(name)));
            String expectedClass = name.endsWith(PROMPT_SUFFIX) ? "PROMPT" : name.endsWith(OUT) ? CLASS_OUTPUT : CLASS_OTHER;
            assertThat(file.getValue().path(ARTIFACT_CLASS).asText()).as(name).isEqualTo(expectedClass);
            if (name.endsWith(PROMPT_SUFFIX)) prompts++;
        }
        assertThat(prompts).isEqualTo(12);
        List<String> packetPaths = new ArrayList<>();
        for (JsonNode packet : seal.path(PACKETS_PROPERTY)) {
            packetPaths.add(packet.path(PATH).asText());
            assertThat(packet.path(SHA256).asText()).isEqualTo(FreezeRecord.sha256(Path.of(packet.path(PATH).asText())));
            assertThat(packet.path(ARTIFACT_CLASS).asText()).isEqualTo("PACKET");
        }
        assertThat(packetPaths).containsExactlyElementsOf(PACKETS.stream()
                .map(id -> rig.packets.resolve(id + ".jsonl").toString()).toList());

        refused(rig.render(P, PILOT_01), M_SEALED);
        refused(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.scores(P, PILOT_01)), M_SEALED);
        refused(rig.mode(INGEST), M_SEALED);
        refused(rig.mode(SEAL), M_SEALED);
        assertThat(FreezeRecord.sha256(rig.log())).isEqualTo(seal.path("logSha256").asText());
    }

    @Test void sealClassifiesAnUndecodableOutputAndItsReplacedCopy() throws Exception {
        Rig rig = started("seal-undecodable");
        run(rig.render(P, PILOT_01));
        byte[] malformed = {(byte) 0xC3, (byte) 0x28};
        run(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.capture(malformed)));
        String digest = FreezeRecord.sha256(malformed);
        run(rig.mode(SEAL));
        Map<String, JsonNode> files = sealedFiles(JSON.readTree(Files.readAllBytes(rig.run.resolve(SCORING_SEAL))));
        assertThat(files.get(RAW + "/" + digest + OUT).path(ARTIFACT_CLASS).asText()).isEqualTo("RAW_UNDECODABLE");
        assertThat(files.get(RAW + "/" + digest + REPLACED).path(ARTIFACT_CLASS).asText()).isEqualTo(CLASS_OUTPUT);
        assertThat(files.get(PROMPTS + "/P-pilot-01" + PROMPT_SUFFIX).path(ARTIFACT_CLASS).asText()).isEqualTo("PROMPT");
        assertThat(files.get(PROMPTS + "/P-pilot-01" + PROMPT_SUFFIX + RECORD_SUFFIX).path(ARTIFACT_CLASS).asText())
                .isEqualTo(CLASS_OTHER);
        // run record and sidecar, log, prompt and its record, the raw output and its replaced copy
        assertThat(files).hasSize(7);
    }

    @Test void ingestSkipsAnUndecodableOutputWithoutParsingItsReplacedCopy() throws Exception {
        Rig rig = scored("ingest-undecodable");
        run(rig.render(P, PILOT_03));
        // One malformed byte inside a JSON string: the replaced copy would parse; the raw bytes must not.
        byte[] rows = rig.rows(P, PILOT_03, "bad byte here").getBytes(StandardCharsets.UTF_8);
        String text = new String(rows, StandardCharsets.UTF_8);
        int at = text.indexOf("bad byte here") + 4;
        rows[at] = (byte) 0xC3;
        run(rig.record(P, PILOT_03, SCORING, COMPLETED, rig.capture(rows)));
        assertThat(lines(rig.log()).getLast().path(OUTCOME).asText()).isEqualTo(UNPARSEABLE);
        assertThat(run(rig.mode(INGEST))).contains("P OK 8 MISSING 16 INVALID 0; S OK 8 MISSING 16 INVALID 0");
    }

    // ------------------------------------------------------------------ TEST 12 (OD-16)

    @Test void aWeakChoiceFlaggedWithAnUnmappedCriticalTypeIsANonCleanCandidate() throws Exception {
        Rig rig = started("od16");
        run(rig.render(P, PILOT_01));
        run(rig.render(S, PILOT_01));
        run(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.capture(rig.editedRows(P, PILOT_01, (index, row) -> {
            if (index == 0) markCritical(row, "PARTLY_CORRECT_DISTRACTOR");
            if (index == 1) markCritical(row, CLASS_OTHER);
        }))));
        run(rig.record(S, PILOT_01, SCORING, COMPLETED, rig.capture(rig.editedRows(S, PILOT_01, (index, row) -> {
            if (index < 2) ClassAScoreSchemaV2Test.defect(row, WRONG_KEY, 1);
        }))));
        assertThat(run(rig.mode(INGEST))).contains("P OK 4 MISSING 20 INVALID 0");
        List<String> ids = itemIds(rig.packets.resolve(PILOT_01_FILE));
        Map<String, ClassAScoreFilesV2.ItemScores> loaded = loadBlind(rig);
        for (String id : ids.subList(0, 2)) {
            ClassAScoreFilesV2.Slot slot = loaded.get(id).p();
            assertThat(slot.status()).isEqualTo(ClassAScoreFilesV2.Status.OK);
            assertThat(ClassAScoreSchemaV2.verdict(slot.row(), ClassAScoreSchemaV2Test.MAPPING))
                    .isEqualTo(ClassAScoreSchemaV2.Verdict.QUALITY_FAIL);
        }
        assertThat(ClassAScoreSchemaV2.verdict(loaded.get(ids.get(2)).p().row(), ClassAScoreSchemaV2Test.MAPPING))
                .isEqualTo(ClassAScoreSchemaV2.Verdict.CLEAN);
        // P has exactly these two non-clean rows and the sample takes two per role, so both must be candidates.
        Set<RationaleSample.NonCleanRow> pRows = new java.util.HashSet<>();
        for (RationaleSample.NonCleanRow pair : samplePairs(rig)) if (P.equals(pair.scorerRole())) pRows.add(pair);
        assertThat(pRows).containsExactlyInAnyOrder(new RationaleSample.NonCleanRow(ids.get(0), P),
                new RationaleSample.NonCleanRow(ids.get(1), P));
    }

    // ------------------------------------------------------------------ TEST 11: part B refusals

    @Test void refusesASecondIngest() throws Exception {
        Rig rig = scored("second-ingest");
        assertThat(run(rig.mode(INGEST))).contains("rationale sample 4 rows");
        byte[] before = Files.readAllBytes(rig.run.resolve(SCORES).resolve("P.jsonl"));
        refused(rig.mode(INGEST), "Scores already ingested");
        assertThat(Files.readAllBytes(rig.run.resolve(SCORES).resolve("P.jsonl"))).isEqualTo(before);
    }

    @Test void refusesATamperedRawOutput() throws Exception {
        Rig rig = started("tampered");
        run(rig.render(P, PILOT_01));
        Path broken = rig.capture(NOT_JSON);
        run(rig.record(P, PILOT_01, SCORING, COMPLETED, broken));
        Path retry = rig.scores(P, PILOT_01);
        run(rig.record(P, PILOT_01, RETRY, COMPLETED, retry));
        for (Path source : List.of(broken, retry)) {
            Path stored = rig.raw(FreezeRecord.sha256(source), OUT);
            byte[] original = Files.readAllBytes(stored);
            Files.writeString(stored, OTHER_BYTES);
            refused(rig.mode(INGEST), M_RAW_DIFFERS + (source.equals(broken) ? 1 : 2));
            assertThat(Files.exists(rig.run.resolve(SCORES))).isFalse();
            Files.write(stored, original);
        }
    }

    @Test void refusesAMissingRawOutput() throws Exception {
        Rig rig = scored("missing-raw");
        Path stored = rig.raw(lines(rig.log()).get(3).path(OUTPUT_SHA256).asText(), OUT);
        Path copy = Files.write(rig.root.resolve("identical-copy.out"), Files.readAllBytes(stored));
        Files.delete(stored);
        refused(rig.mode(INGEST), M_RAW_DIFFERS + 3);
        assertThat(Files.exists(rig.run.resolve(SCORES))).isFalse();
        Files.createSymbolicLink(stored, copy);
        refused(rig.mode(INGEST), M_RAW_DIFFERS + 3);
        assertThat(Files.exists(rig.run.resolve(SCORES))).isFalse();
    }

    @Test void refusesAReparseThatDiffers() throws Exception {
        Rig rig = started("reparse");
        run(rig.render(P, PILOT_01));
        Path broken = rig.capture(NOT_JSON);
        run(rig.record(P, PILOT_01, SCORING, COMPLETED, broken));
        appendLine(rig, PILOT_01, RETRY, PARSED, FreezeRecord.sha256(broken));
        refused(rig.mode(INGEST), M_REPARSE);
        assertThat(Files.exists(rig.run.resolve(SCORES))).isFalse();

        Rig converse = started("reparse-converse");
        run(converse.render(P, PILOT_01));
        Path rows = converse.scores(P, PILOT_01);
        run(converse.record(P, PILOT_01, DRY_RUN, COMPLETED, rows));
        appendLine(converse, PILOT_01, SCORING, UNPARSEABLE, FreezeRecord.sha256(rows));
        refused(converse.mode(INGEST), M_REPARSE);
    }

    @Test void refusesARowWithTheWrongScorerRole() throws Exception {
        Rig rig = started("wrong-role");
        run(rig.render(P, PILOT_01));
        run(rig.record(P, PILOT_01, SCORING, COMPLETED, rig.capture(rig.rows(S, PILOT_01, null))));
        String first = itemIds(rig.packets.resolve(PILOT_01_FILE)).getFirst();
        refused(rig.mode(INGEST), "Scores refused by the loader: scorerRole differs from P file for " + first);
        assertThat(Files.exists(rig.run.resolve(SCORES).resolve("P.jsonl"))).isTrue();
        assertThat(Files.exists(rig.run.resolve(SAMPLE))).isFalse();
    }

    @Test void refusesTooFewRationaleCandidates() throws Exception {
        Rig rig = started("all-clean");
        for (String role : List.of(P, S)) {
            run(rig.render(role, PILOT_01));
            run(rig.record(role, PILOT_01, SCORING, COMPLETED, rig.capture(rig.editedRows(role, PILOT_01, (i, row) -> { }))));
        }
        refused(rig.mode(INGEST), "Rationale sample refused: Too few rationale candidates for P");
        assertThat(Files.exists(rig.run.resolve(SCORES))).isTrue();
        assertThat(Files.exists(rig.run.resolve(SAMPLE))).isFalse();
    }

    @Test void ingestRefusesALogLineForAnUnknownPacket() throws Exception {
        Rig rig = started("unknown-packet-line");
        run(rig.render(P, PILOT_01));
        Path rows = rig.scores(P, PILOT_01);
        run(rig.record(P, PILOT_01, SCORING, COMPLETED, rows));
        appendLine(rig, PILOT_07, SCORING, PARSED, FreezeRecord.sha256(rows));
        refused(rig.mode(INGEST), M_UNKNOWN_PACKET);
        assertThat(Files.exists(rig.run.resolve(SCORES))).isFalse();
    }

    @Test void ingestAndSealRecheckThePinnedPackets() throws Exception {
        Rig rig = scored("packets-after-scoring");
        Files.writeString(rig.packets.resolve(PILOT_07_FILE), EMPTY_OBJECT_LINE);
        refused(rig.mode(INGEST), M_PACKET_SET);
        Files.delete(rig.packets.resolve(PILOT_07_FILE));
        Files.writeString(rig.packets.resolve("pilot-03.jsonl"), SPACE, java.nio.file.StandardOpenOption.APPEND);
        refused(rig.mode(INGEST), "Packet digest differs from assembly report: pilot-03");
        refused(rig.mode(SEAL), "Packet digest differs from assembly report: pilot-03");
        assertThat(Files.exists(rig.run.resolve(SCORES))).isFalse();
        assertThat(Files.exists(rig.run.resolve(SCORING_SEAL))).isFalse();
    }

    @Test void refusesALinkInTheRunDirectory() throws Exception {
        Rig rig = scored("link");
        Files.createSymbolicLink(rig.run.resolve(PROMPTS).resolve("zz-link"), rig.templateP);
        refused(rig.mode(SEAL), "Run directory holds a non-regular file: prompts/zz-link");
        assertThat(Files.exists(rig.run.resolve(SCORING_SEAL))).isFalse();
        Files.delete(rig.run.resolve(PROMPTS).resolve("zz-link"));
        Files.createSymbolicLink(rig.run.resolve("linked-directory"), rig.captures);
        refused(rig.mode(SEAL), "Run directory holds a non-regular file: linked-directory");
        assertThat(Files.exists(IntegritySupport.detached(rig.run.resolve(SCORING_SEAL)))).isFalse();
        Files.delete(rig.run.resolve("linked-directory"));
        Path real = rig.root.resolve("run-real");
        Files.move(rig.run, real);
        Files.createSymbolicLink(rig.run, real);
        refused(rig.mode(SEAL), "Run directory holds a non-regular file: .");
        assertThat(Files.exists(real.resolve(SCORING_SEAL))).isFalse();
    }

    @Test void everyModeRefusesASealedRun() throws Exception {
        Rig rig = scored("every-mode-sealed");
        run(rig.mode(INGEST));
        assertThat(run(rig.mode(SEAL))).startsWith("pilot scoring seal PASS: seal sha256 ");
        byte[] sealBytes = Files.readAllBytes(rig.run.resolve(SCORING_SEAL));
        refused(rig.render(P, PILOT_03), M_SEALED);
        refused(rig.record(P, PILOT_01, RETRY, COMPLETED, rig.scores(P, PILOT_01)), M_SEALED);
        refused(rig.mode(INGEST), M_SEALED);
        refused(rig.mode(SEAL), M_SEALED);
        assertThat(Files.readAllBytes(rig.run.resolve(SCORING_SEAL))).isEqualTo(sealBytes);
        assertThat(Files.exists(rig.prompt(P, PILOT_03))).isFalse();
    }
}
