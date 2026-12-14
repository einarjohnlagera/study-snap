package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Stream;

/**
 * Owner-run, key-free pilot scoring operator (ENG-45a). It drives the existing pilot pieces in order and
 * leaves a run directory for the keyed evaluation (ENG-45b): {@code start} pins the inputs and writes the
 * invocation-log header, {@code render} renders one scorer prompt per role and packet, {@code record}
 * stores one raw scorer output write-once and appends one invocation line, {@code ingest} re-parses the
 * logged outputs into blind score files and emits the seeded rationale sample, and {@code seal} lists every
 * file of the run with its digest, after which every mode refuses. It never calls a scorer, a model or the
 * network; it records what a scorer returned.
 *
 * <p>Run directory: {@code scoring-run.json} (+ {@code .sha256}, pinned inputs, written once by start);
 * {@code invocations.jsonl} (the invocation log); {@code prompts/<role>-<packetId>.prompt.txt} (+
 * {@code .prompt.txt.record.json}, written by the renderer); {@code raw/<outputSha256>.out} (write-once raw
 * output, 0600, content-addressed); {@code raw/<outputSha256>.replaced.txt} (only for a non-UTF-8 output:
 * its replacement-decoded copy, the one leak-scanned, 0600); {@code scores/P.jsonl}, {@code S.jsonl},
 * {@code H.jsonl} (H empty; written by ingest); {@code rationale-sample.jsonl} (+ {@code .sha256}, ingest);
 * {@code scoring-seal.json} (+ {@code .sha256}, written last by seal).
 *
 * <p>Honest limits:
 * <ol>
 * <li>The operator records harness DECLARATIONS (session id, requested and reported model, token counts,
 * startedAt, and the REFUSAL, LIMIT_REACHED and ERROR outcomes) and cannot prove any of them.</li>
 * <li>{@code leakHits} is the key-free pre-scan with no forbidden extras. Bar 6 is ENG-45b's keyed scan
 * with persisted hits over the sealed PROMPT, PACKET and OUTPUT lists.</li>
 * <li>The operator never reads the sealed key, the families record, fixtures, labels or ratings. Only
 * start reads the assembly report; render and record take the needed values from the run record, so the
 * encrypted volume is needed for nothing after start (owner question Q5, decided by the release session).
 * The sealed-key path is used lexically only, and every other path must be separate from its directory.</li>
 * <li>Ingest does not run the log validator (it has no families record) and does not check role-by-packet
 * coverage; both are ENG-45b's. It re-derives every completed non-dry-run outcome from the stored raw
 * output and refuses a log that disagrees, but it does not check the log's chain.</li>
 * <li>A refused log append can leave an unbound raw file; a corrected re-record reuses it, and the seal
 * lists any file left unbound.</li>
 * <li>The repository check is the harness's existing guard, which also accepts paths under
 * {@code backend/target}.</li>
 * </ol>
 */
final class PilotScoringOperator {
    static final String PREFIX = "llm.benchmark.pilotscoring.";
    static final class InvalidPilotScoring extends RuntimeException {
        InvalidPilotScoring(String message) { super(message); }
        InvalidPilotScoring(String message, Throwable cause) { super(message, cause); }
    }

    private static final String MODE_START = "start";
    private static final String MODE_RENDER = "render";
    private static final String MODE_RECORD = "record";
    private static final String MODE_INGEST = "ingest";
    private static final String MODE_SEAL = "seal";
    private static final String P = "P";
    private static final String S = "S";
    private static final List<String> ROLES = List.of(P, S);
    private static final List<String> PACKET_IDS = List.of("pilot-01", "pilot-02", "pilot-03", "pilot-04",
            "pilot-05", "pilot-06");
    private static final String JSONL = ".jsonl";
    private static final String RUN_RECORD = "scoring-run.json";
    private static final String SEAL = "scoring-seal.json";
    private static final String LOG = "invocations.jsonl";
    private static final String PROMPTS = "prompts";
    private static final String RAW = "raw";
    private static final String PROMPT_SUFFIX = ".prompt.txt";
    private static final String RECORD_SUFFIX = ".record.json";
    private static final String RAW_SUFFIX = ".out";
    private static final String REPLACED_SUFFIX = ".replaced.txt";
    private static final String PRIVATE = "rw-------";
    private static final String SCORES = "scores";
    private static final String SAMPLE = "rationale-sample.jsonl";
    private static final String H = "H";
    private static final String SPACE = " ";
    private static final String EMPTY = "";
    private static final String NEWLINE = "\n";
    private static final String SEPARATOR = "/";

    private static final String P_RUN = "run";
    private static final String P_SEALED_KEY_PATH = "sealedKeyPath";
    private static final String P_REPORT = "report";
    private static final String P_BARS = "bars";
    private static final String P_MAPPING = "mapping";
    private static final String P_PACKETS = "packets";
    private static final String P_TEMPLATE_P = "templateP";
    private static final String P_TEMPLATE_S = "templateS";
    private static final String P_ROLE = "role";
    private static final String P_PACKET = "packet";
    private static final String P_OUTPUT = "output";
    private static final String P_OUTCOME = "outcome";
    private static final String P_INPUT_TOKENS = "inputTokens";
    private static final String P_OUTPUT_TOKENS = "outputTokens";

    private static final String F_SCHEMA = "schema";
    private static final String F_PATH = "path";
    private static final String F_SHA256 = "sha256";
    private static final String F_TEMPLATES = "templates";
    private static final String F_PACKET_SHA256 = "packetSha256";
    private static final String F_SEALED_SHA256 = "sealedSha256";
    private static final String F_FAMILIES_SHA256 = "familiesSha256";
    private static final String F_TEMPLATE_SHA256 = "templateSha256";
    private static final String F_RENDERED_SHA256 = "renderedSha256";
    private static final String F_RENDERED_BYTES = "renderedBytes";
    private static final String F_PACKET_ID = "packetId";
    private static final String F_ATTEMPT_KIND = "attemptKind";
    private static final String F_OUTPUT_SHA256 = "outputSha256";
    private static final String F_ITEM_ID = "itemId";
    private static final String F_SCORER_ROLE = "scorerRole";
    private static final String F_ROW = "row";
    private static final String F_ARTIFACT_CLASS = "artifactClass";

    private static final String CLASS_PROMPT = "PROMPT";
    private static final String CLASS_OUTPUT = "OUTPUT";
    private static final String CLASS_RAW_UNDECODABLE = "RAW_UNDECODABLE";
    private static final String CLASS_OTHER = "OTHER";
    private static final String CLASS_PACKET = "PACKET";

    private static final String OUTCOME_COMPLETED = "COMPLETED";
    private static final String OUTCOME_ERROR = "ERROR";
    private static final List<String> ATTEMPTS = List.of("SCORING", "RETRY", "ISOLATION_DRY_RUN");
    private static final List<String> OUTCOMES = List.of(OUTCOME_COMPLETED, "REFUSAL", "LIMIT_REACHED", OUTCOME_ERROR);
    private static final String UNPARSEABLE = PilotOutputParser.Status.WHOLE_OUTPUT_UNPARSEABLE.name();
    private static final String DRY_RUN = PilotOutputParser.AttemptKind.ISOLATION_DRY_RUN.name();
    /** The logged outcomes a parser produced; ingest re-derives exactly these. */
    private static final Set<String> PARSER_OUTCOMES = Set.of(PilotOutputParser.Status.PARSED.name(), UNPARSEABLE);

    private static final String UNKNOWN_MODE = "Unknown pilot scoring mode";
    private static final String MISSING_PROPERTY = "Missing pilot scoring property: ";
    private static final String NOT_ABSOLUTE = "Pilot scoring path must be absolute and normalized: ";
    private static final String INSIDE_REPOSITORY = "Pilot scoring path must be outside the repository: ";
    private static final String NOT_SEPARATE = "Pilot scoring path must be separate from the sealed directory: ";
    private static final String RUN_NOT_EMPTY = "Run directory must be new or empty";
    private static final String RUN_OVERLAPS_PACKETS = "Run directory must be separate from the packet directory";
    private static final String REPORT_MISMATCH = "Assembly report digest mismatch";
    private static final String REPORT_FIELD = "Assembly report field invalid: ";
    private static final String BARS_UNLOADABLE = "Cannot load pilot bars";
    private static final String FAMILY_BARS = "Family bars required";
    private static final String DRY_RUN_PACKET = "Dry-run packet is not a pilot packet: ";
    private static final String PACKET_SET = "Packet directory must hold exactly the six pilot packets";
    private static final String PACKET_DIGEST = "Packet digest differs from assembly report: ";
    private static final String TEMPLATE_DIGEST = "Template digest differs from the frozen value: ";
    private static final String MAPPING_UNLOADABLE = "Cannot load evidence mapping";
    private static final String RUN_RECORD_CHANGED = "Run record missing or changed";
    private static final String RUN_SEALED = "Run is sealed";
    private static final String PINNED_CHANGED = "Pinned input changed since start: ";
    private static final String BAD_ROLE = "Role must be P or S";
    private static final String UNKNOWN_PACKET = "Unknown pilot packet: ";
    private static final String ALREADY_RENDERED = "Prompt already rendered: ";
    private static final String PROMPT_REFUSED = "Scorer prompt refused: ";
    private static final String PROMPT_LEAK = "Rendered prompt has leak hits: ";
    private static final String BAD_ATTEMPT = "Unknown attempt kind";
    private static final String BAD_OUTCOME = "Unknown outcome";
    private static final String BAD_STARTED_AT = "startedAt must be an ISO-8601 timestamp";
    private static final String BAD_TOKENS = "Token counts must be non-negative integers";
    private static final String NOT_RENDERED = "Prompt not rendered: ";
    private static final String PROMPT_CHANGED = "Rendered prompt changed since render: ";
    private static final String OUTPUT_REQUIRED = "Raw output required unless ERROR";
    private static final String OUTPUT_PLACEMENT = "Raw output source must be outside the run and packet directories";
    private static final String OUTPUT_UNREADABLE = "Raw output source cannot be read";
    private static final String STORED_COPY_DIFFERS = "Raw output differs from its stored copy";
    private static final String LOG_REFUSED = "Invocation refused by the log: ";
    private static final String SCORES_EXIST = "Scores already ingested";
    private static final String RAW_DIFFERS = "Raw output missing or differs from the log: seq ";
    private static final String REPARSE_DIFFERS = "Re-parse differs from the logged outcome: seq ";
    static final String SCORER_OUTPUT_REFUSED = "Scorer output refused: ";
    static final String LOADER_REFUSED = "Scores refused by the loader: ";
    static final String SAMPLE_REFUSED = "Rationale sample refused: ";
    private static final String NON_REGULAR = "Run directory holds a non-regular file: ";
    private static final String UNEXPECTED = "Pilot scoring failed unexpectedly";

    /** Pinned inputs, read back from the digest-bound run record by every mode after start. */
    private record RunRecord(Path bars, String barsSha256, Path mapping, String mappingSha256,
                             Map<String, Path> templates, Map<String, String> templateSha256, Path packets,
                             Path sealedKeyPath, Map<String, String> packetSha256) {
        Path packet(String packetId) { return packets.resolve(packetId + JSONL); }
    }
    /** An opened, unsealed run whose pinned inputs are unchanged since start. */
    private record OpenRun(Path run, RunRecord pinned) {
        Path log() { return run.resolve(LOG); }
    }

    private PilotScoringOperator() {}

    /** Properties WITHOUT the prefix. Every refusal is an InvalidPilotScoring with one of the exact messages. */
    static void run(Map<String, String> properties, PrintStream out, Clock clock) {
        String mode = properties.get("mode");
        try {
            switch (mode == null ? EMPTY : mode) {
                case MODE_START -> start(properties, out, clock);
                case MODE_RENDER -> render(properties, out);
                case MODE_RECORD -> record(properties, out);
                case MODE_INGEST -> ingest(properties, out);
                case MODE_SEAL -> seal(properties, out);
                default -> throw new InvalidPilotScoring(UNKNOWN_MODE);
            }
        } catch (InvalidPilotScoring refusal) {
            throw refusal;
        } catch (IOException | RuntimeException failure) {
            throw new InvalidPilotScoring(UNEXPECTED, failure);
        }
    }

    static Map<String, String> systemProperties() {
        Map<String, String> values = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> values.put(name.substring(PREFIX.length()), System.getProperty(name)));
        return Map.copyOf(values);
    }

    // ---------------------------------------------------------------- start

    private static void start(Map<String, String> properties, PrintStream out, Clock clock) throws IOException {
        Map<String, Path> paths = new LinkedHashMap<>();
        for (String name : List.of(P_RUN, P_SEALED_KEY_PATH, P_REPORT, P_BARS, P_MAPPING, P_PACKETS,
                P_TEMPLATE_P, P_TEMPLATE_S))
            paths.put(name, path(properties, name));
        Path sealedKeyPath = paths.get(P_SEALED_KEY_PATH);
        for (var entry : paths.entrySet())
            if (!P_SEALED_KEY_PATH.equals(entry.getKey())) separate(entry.getKey(), entry.getValue(), sealedKeyPath);
        Path run = paths.get(P_RUN);
        Path packets = paths.get(P_PACKETS);
        if (Files.exists(run, LinkOption.NOFOLLOW_LINKS) && !emptyDirectory(run))
            throw new InvalidPilotScoring(RUN_NOT_EMPTY);
        if (overlaps(run, packets)) throw new InvalidPilotScoring(RUN_OVERLAPS_PACKETS);

        Path report = paths.get(P_REPORT);
        byte[] reportBytes;
        try {
            String declared = IntegritySupport.detachedHash(report);
            reportBytes = Files.readAllBytes(report);
            if (!FreezeRecord.sha256(reportBytes).equals(declared)) throw new InvalidPilotScoring(REPORT_MISMATCH);
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof InvalidPilotScoring refusal) throw refusal;
            throw new InvalidPilotScoring(REPORT_MISMATCH);
        }
        JsonNode reportRoot = tree(reportBytes);
        Map<String, String> packetSha256 = reportPackets(reportRoot.path(F_PACKET_SHA256));
        String sealedSha256 = reportDigest(reportRoot, F_SEALED_SHA256);
        String familiesSha256 = reportDigest(reportRoot, F_FAMILIES_SHA256);

        PilotBars bars;
        try { bars = PilotBars.load(paths.get(P_BARS)); }
        catch (RuntimeException exception) { throw new InvalidPilotScoring(BARS_UNLOADABLE, exception); }
        if (bars.scorerFamilies() == null) throw new InvalidPilotScoring(FAMILY_BARS);
        for (String role : ROLES)
            if (!PACKET_IDS.contains(bars.limits(role).isolationDryRunPacketId()))
                throw new InvalidPilotScoring(DRY_RUN_PACKET + role);

        requireExactPackets(packets);
        for (String id : PACKET_IDS)
            if (!FreezeRecord.sha256(packets.resolve(id + JSONL)).equals(packetSha256.get(id)))
                throw new InvalidPilotScoring(PACKET_DIGEST + id);

        Map<String, Path> templates = Map.of(P, paths.get(P_TEMPLATE_P), S, paths.get(P_TEMPLATE_S));
        Map<String, String> templateSha256 = new LinkedHashMap<>();
        for (String role : ROLES) {
            String frozen = required(properties, "template" + role + "Sha256");
            String actual = digestOrNull(templates.get(role));
            if (!frozen.equals(actual)) throw new InvalidPilotScoring(TEMPLATE_DIGEST + role);
            templateSha256.put(role, actual);
        }

        EvidenceMapping mapping;
        try { mapping = EvidenceMapping.load(paths.get(P_MAPPING)); }
        catch (RuntimeException exception) { throw new InvalidPilotScoring(MAPPING_UNLOADABLE, exception); }

        ObjectNode record = IntegritySupport.JSON.createObjectNode();
        record.put(F_SCHEMA, 1);
        pin(record.putObject(P_REPORT), report, FreezeRecord.sha256(reportBytes));
        pin(record.putObject(P_BARS), paths.get(P_BARS), bars.sha256());
        pin(record.putObject(P_MAPPING), paths.get(P_MAPPING), mapping.sha256);
        ObjectNode templateNode = record.putObject(F_TEMPLATES);
        for (String role : ROLES) pin(templateNode.putObject(role), templates.get(role), templateSha256.get(role));
        record.put(P_PACKETS, packets.toString());
        record.put(P_SEALED_KEY_PATH, sealedKeyPath.toString());
        ObjectNode packetNode = record.putObject(F_PACKET_SHA256);
        for (String id : PACKET_IDS) packetNode.put(id, packetSha256.get(id));
        record.put(F_SEALED_SHA256, sealedSha256);
        record.put(F_FAMILIES_SHA256, familiesSha256);
        byte[] recordBytes = (IntegritySupport.JSON.writeValueAsString(record) + "\n").getBytes(StandardCharsets.UTF_8);

        Files.createDirectories(run);
        IntegritySupport.create(run.resolve(RUN_RECORD), recordBytes);
        PilotInvocationLog.append(run.resolve(LOG), new PilotInvocationLog.Header(bars.sha256(), sealedSha256,
                familiesSha256, clock.instant().toString()));
        out.println("pilot scoring start PASS: run record sha256 " + FreezeRecord.sha256(recordBytes));
    }

    private static Map<String, String> reportPackets(JsonNode node) {
        Map<String, String> result = new LinkedHashMap<>();
        if (node.isObject() && node.size() == PACKET_IDS.size()) {
            for (String id : PACKET_IDS) {
                JsonNode value = node.get(id);
                if (value != null && value.isTextual() && IntegritySupport.digest(value.asText()))
                    result.put(id, value.asText());
            }
        }
        if (result.size() != PACKET_IDS.size()) throw new InvalidPilotScoring(REPORT_FIELD + F_PACKET_SHA256);
        return result;
    }
    private static String reportDigest(JsonNode root, String field) {
        JsonNode value = root.path(field);
        if (!value.isTextual() || !IntegritySupport.digest(value.asText()))
            throw new InvalidPilotScoring(REPORT_FIELD + field);
        return value.asText();
    }
    private static void requireExactPackets(Path packets) throws IOException {
        Set<String> expected = new LinkedHashSet<>();
        for (String id : PACKET_IDS) expected.add(id + JSONL);
        if (!Files.isDirectory(packets, LinkOption.NOFOLLOW_LINKS)) throw new InvalidPilotScoring(PACKET_SET);
        Set<String> found = new LinkedHashSet<>();
        try (Stream<Path> children = Files.list(packets)) {
            for (Path child : children.toList()) {
                String name = child.getFileName().toString();
                if (!name.endsWith(JSONL)) continue;
                if (!expected.contains(name) || !Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS))
                    throw new InvalidPilotScoring(PACKET_SET);
                found.add(name);
            }
        }
        if (!found.equals(expected)) throw new InvalidPilotScoring(PACKET_SET);
    }
    private static void pin(ObjectNode node, Path file, String sha256) {
        node.put(F_PATH, file.toString());
        node.put(F_SHA256, sha256);
    }

    // ---------------------------------------------------------------- render

    private static void render(Map<String, String> properties, PrintStream out) throws IOException {
        OpenRun opened = open(properties);
        String role = role(properties);
        String packetId = packetId(properties);
        Path packetFile = checkedPacket(opened.pinned(), packetId);
        Path promptFile = promptFile(opened.run(), role, packetId);
        Path recordFile = recordFile(promptFile);
        if (Files.exists(promptFile, LinkOption.NOFOLLOW_LINKS) || Files.exists(recordFile, LinkOption.NOFOLLOW_LINKS))
            throw new InvalidPilotScoring(ALREADY_RENDERED + role + SPACE + packetId);
        Files.createDirectories(promptFile.getParent());
        ScorerPromptRender.PromptRecord rendered;
        try { rendered = ScorerPromptRender.render(opened.pinned().templates().get(role), role, packetFile, promptFile); }
        catch (ScorerPromptRender.InvalidPrompt exception) {
            throw new InvalidPilotScoring(PROMPT_REFUSED + exception.getMessage(), exception);
        }
        List<PilotLeakCheck.Hit> hits = PilotLeakCheck.scanKeyFree(Map.of(
                PilotLeakCheck.ArtifactClass.PROMPT, List.of(promptFile),
                PilotLeakCheck.ArtifactClass.PACKET, List.of(packetFile),
                PilotLeakCheck.ArtifactClass.OUTPUT, List.of()), opened.pinned().sealedKeyPath(), Set.of());
        if (!hits.isEmpty()) {
            Set<String> kinds = new LinkedHashSet<>();
            for (PilotLeakCheck.Hit hit : hits) kinds.add(hit.kind());
            throw new InvalidPilotScoring(PROMPT_LEAK + String.join(",", kinds));
        }
        out.println("pilot scoring render PASS: " + role + SPACE + packetId + " prompt sha256 "
                + rendered.renderedSha256());
    }

    // ---------------------------------------------------------------- record

    private static void record(Map<String, String> properties, PrintStream out) throws IOException {
        OpenRun opened = open(properties);
        RunRecord pinned = opened.pinned();
        String role = role(properties);
        String packetId = packetId(properties);
        String attempt = properties.get("attempt");
        if (!member(ATTEMPTS, attempt)) throw new InvalidPilotScoring(BAD_ATTEMPT);
        String outcome = properties.get(P_OUTCOME);
        if (!member(OUTCOMES, outcome)) throw new InvalidPilotScoring(BAD_OUTCOME);
        String startedAt = properties.get("startedAt");
        try { OffsetDateTime.parse(startedAt); }
        catch (RuntimeException exception) { throw new InvalidPilotScoring(BAD_STARTED_AT); }
        Long inputTokens = tokens(properties, P_INPUT_TOKENS);
        Long outputTokens = tokens(properties, P_OUTPUT_TOKENS);
        String requestedModel = required(properties, "requestedModel");
        String reportedModelSource = required(properties, "reportedModelSource");

        Path promptFile = promptFile(opened.run(), role, packetId);
        Path recordFile = recordFile(promptFile);
        if (!Files.isRegularFile(promptFile, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(recordFile, LinkOption.NOFOLLOW_LINKS))
            throw new InvalidPilotScoring(NOT_RENDERED + role + SPACE + packetId);
        ScorerPromptRender.PromptRecord prompt = renderedPrompt(recordFile, promptFile, role, packetId, pinned);
        Path packetFile = checkedPacket(pinned, packetId);

        String outputValue = properties.get(P_OUTPUT);
        boolean hasOutput = outputValue != null && !outputValue.isBlank();
        if (!hasOutput && !OUTCOME_ERROR.equals(outcome)) throw new InvalidPilotScoring(OUTPUT_REQUIRED);
        String digest = null;
        List<Path> scanned = List.of();
        String logged = outcome;
        if (hasOutput) {
            Path source = path(properties, P_OUTPUT);
            separate(P_OUTPUT, source, pinned.sealedKeyPath());
            if (inside(source, opened.run()) || inside(source, pinned.packets()))
                throw new InvalidPilotScoring(OUTPUT_PLACEMENT);
            byte[] bytes;
            try { bytes = Files.readAllBytes(source); }
            catch (IOException exception) { throw new InvalidPilotScoring(OUTPUT_UNREADABLE, exception); }
            digest = FreezeRecord.sha256(bytes);
            Path rawDirectory = opened.run().resolve(RAW);
            Files.createDirectories(rawDirectory);
            Path stored = rawDirectory.resolve(digest + RAW_SUFFIX);
            storeOnce(stored, bytes);
            String text = strictUtf8(bytes);
            if (text != null) scanned = List.of(stored);
            else {
                Path replaced = rawDirectory.resolve(digest + REPLACED_SUFFIX);
                storeOnce(replaced, replacementDecoded(bytes).getBytes(StandardCharsets.UTF_8));
                scanned = List.of(replaced);
            }
            if (OUTCOME_COMPLETED.equals(outcome)) logged = status(parseStrict(text, packetFile, role));
        }
        int leakHits = PilotLeakCheck.scanKeyFree(Map.of(
                PilotLeakCheck.ArtifactClass.PROMPT, List.of(promptFile),
                PilotLeakCheck.ArtifactClass.PACKET, List.of(packetFile),
                PilotLeakCheck.ArtifactClass.OUTPUT, scanned), pinned.sealedKeyPath(), Set.of()).size();
        try {
            PilotInvocationLog.append(opened.log(), new PilotInvocationLog.Invocation(role, packetId,
                    properties.get("sessionId"), attempt, requestedModel, properties.get("reportedModel"),
                    reportedModelSource, prompt.renderedSha256(), digest, inputTokens, outputTokens, logged,
                    leakHits, startedAt));
        } catch (PilotInvocationLog.InvalidPilotLog exception) {
            throw new InvalidPilotScoring(LOG_REFUSED + exception.getMessage(), exception);
        }
        int seq = Files.readAllLines(opened.log(), StandardCharsets.UTF_8).size() - 1;
        out.println("pilot scoring record PASS: seq " + seq + SPACE + role + SPACE + packetId + SPACE + attempt
                + " outcome " + logged + " leakHits " + leakHits);
        if (leakHits > 0) out.println("STOP: leak hits recorded; the log stops both scorers");
    }

    private static ScorerPromptRender.PromptRecord renderedPrompt(Path recordFile, Path promptFile, String role,
                                                                  String packetId, RunRecord pinned) {
        String changed = PROMPT_CHANGED + role + SPACE + packetId;
        ScorerPromptRender.PromptRecord prompt;
        try {
            JsonNode tree = IntegritySupport.JSON.readTree(Files.readAllBytes(recordFile));
            JsonNode bytes = tree.path(F_RENDERED_BYTES);
            if (!tree.path(P_ROLE).isTextual() || !tree.path(F_TEMPLATE_SHA256).isTextual()
                    || !tree.path(F_RENDERED_SHA256).isTextual() || !bytes.isIntegralNumber() || !bytes.canConvertToLong())
                throw new InvalidPilotScoring(changed);
            prompt = new ScorerPromptRender.PromptRecord(tree.path(P_ROLE).asText(),
                    tree.path(F_TEMPLATE_SHA256).asText(), tree.path(F_RENDERED_SHA256).asText(), promptFile,
                    bytes.longValue());
        } catch (InvalidPilotScoring refusal) {
            throw refusal;
        } catch (IOException | RuntimeException exception) {
            throw new InvalidPilotScoring(changed, exception);
        }
        if (!role.equals(prompt.role()) || !pinned.templateSha256().get(role).equals(prompt.templateSha256()))
            throw new InvalidPilotScoring(changed);
        try { ScorerPromptRender.verify(prompt); }
        catch (ScorerPromptRender.InvalidPrompt exception) { throw new InvalidPilotScoring(changed, exception); }
        return prompt;
    }
    private static Set<String> itemIds(Path packetFile) throws IOException {
        JsonNode packet = IntegritySupport.JSON.readTree(Files.readAllBytes(packetFile));
        Set<String> ids = new LinkedHashSet<>();
        for (JsonNode item : packet.path("outputs").path(0).path("items")) ids.add(item.path("itemId").asText());
        return ids;
    }
    /**
     * Record step 6's derivation, shared with ingest so both derive the same outcome: null for bytes that
     * are not strict UTF-8 (WHOLE_OUTPUT_UNPARSEABLE, the parser is never called), otherwise the parser's result.
     */
    private static PilotOutputParser.ParseResult parseStrict(String strictText, Path packetFile, String role)
            throws IOException {
        if (strictText == null) return null;
        try { return PilotOutputParser.parse(strictText, itemIds(packetFile), role); }
        catch (PilotOutputParser.InvalidPilotOutput exception) {
            throw new InvalidPilotScoring(SCORER_OUTPUT_REFUSED + exception.getMessage(), exception);
        }
    }
    private static String status(PilotOutputParser.ParseResult result) {
        return result == null ? UNPARSEABLE : result.status().name();
    }
    private static Long tokens(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null) return null;
        try {
            long parsed = Long.parseLong(value);
            if (parsed < 0) throw new InvalidPilotScoring(BAD_TOKENS);
            return parsed;
        } catch (NumberFormatException exception) { throw new InvalidPilotScoring(BAD_TOKENS); }
    }
    /** CREATE_NEW, rw-------; an existing file with identical bytes is reused, any other is refused. */
    private static void storeOnce(Path file, byte[] bytes) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(file,
                Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(PRIVATE)))) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer);
        } catch (FileAlreadyExistsException exists) {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !Arrays.equals(Files.readAllBytes(file), bytes))
                throw new InvalidPilotScoring(STORED_COPY_DIFFERS, exists);
        }
    }
    private static String strictUtf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException exception) { return null; }
    }
    static String replacementDecoded(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE).decode(ByteBuffer.wrap(bytes)).toString();
    }

    // ---------------------------------------------------------------- ingest

    private static void ingest(Map<String, String> properties, PrintStream out) throws IOException {
        OpenRun opened = open(properties);
        RunRecord pinned = opened.pinned();
        Path scores = opened.run().resolve(SCORES);
        if (Files.exists(scores, LinkOption.NOFOLLOW_LINKS)) throw new InvalidPilotScoring(SCORES_EXIST);
        requireExactPackets(pinned.packets());
        for (String id : PACKET_IDS) checkedPacket(pinned, id);
        PilotBars bars;
        try { bars = PilotBars.load(pinned.bars()); }
        catch (RuntimeException exception) { throw new InvalidPilotScoring(BARS_UNLOADABLE, exception); }
        EvidenceMapping mapping;
        try { mapping = EvidenceMapping.load(pinned.mapping()); }
        catch (RuntimeException exception) { throw new InvalidPilotScoring(MAPPING_UNLOADABLE, exception); }

        IngestDerivation derived = deriveIngest(opened.run(), pinned.packets(), bars, mapping, scores);
        IntegritySupport.create(opened.run().resolve(SAMPLE), derived.sampleBytes());
        out.println("pilot scoring ingest PASS: " + derived.summary() + "; rationale sample " + derived.sampleCount() + " rows");
    }

    record IngestDerivation(byte[] sampleBytes, String summary, int sampleCount,
                            Map<String, Integer> strayByRole) {}
    @FunctionalInterface interface IngestScoresReady { void inspect(Path scores) throws IOException; }

    /** Re-parse the logged outputs, write blind score files, load them and select the same sample as ingest. */
    static IngestDerivation deriveIngest(Path run, Path packets, PilotBars bars, EvidenceMapping mapping, Path scores)
            throws IOException {
        return deriveIngest(run, packets, bars, mapping, scores, ignored -> {});
    }
    static IngestDerivation deriveIngest(Path run, Path packets, PilotBars bars, EvidenceMapping mapping, Path scores,
                                         IngestScoresReady scoresReady) throws IOException {
        Map<String, List<PilotOutputParser.AttemptResult>> attempts = Map.of(P, new ArrayList<>(), S, new ArrayList<>());
        Map<String, Integer> strayByRole = new HashMap<>(Map.of(P, 0, S, 0));
        List<String> lines = Files.readAllLines(run.resolve(LOG), StandardCharsets.UTF_8);
        for (int seq = 1; seq < lines.size(); seq++) {
            JsonNode line = IntegritySupport.JSON.readTree(lines.get(seq));
            String attempt = line.path(F_ATTEMPT_KIND).asText();
            String logged = line.path(P_OUTCOME).asText();
            if (DRY_RUN.equals(attempt) || !PARSER_OUTCOMES.contains(logged)) continue;
            if (!member(ATTEMPTS, attempt)) throw new InvalidPilotScoring(BAD_ATTEMPT);
            String role = line.path(P_ROLE).asText();
            if (!member(ROLES, role)) throw new InvalidPilotScoring(BAD_ROLE);
            String packetId = line.path(F_PACKET_ID).asText();
            if (!PACKET_IDS.contains(packetId)) throw new InvalidPilotScoring(UNKNOWN_PACKET + packetId);
            byte[] bytes = storedOutput(run, line.path(F_OUTPUT_SHA256), seq);
            PilotOutputParser.ParseResult result = parseStrict(strictUtf8(bytes), packets.resolve(packetId + JSONL), role);
            if (!status(result).equals(logged)) throw new InvalidPilotScoring(REPARSE_DIFFERS + seq);
            // An undecodable output has no parse result; it is WHOLE_OUTPUT_UNPARSEABLE and would add no line.
            if (result != null) {
                strayByRole.merge(role, result.stray().size() + result.duplicateIds().size(), Integer::sum);
                attempts.get(role).add(new PilotOutputParser.AttemptResult(
                        PilotOutputParser.AttemptKind.valueOf(attempt), result));
            }
        }

        Files.createDirectory(scores);
        Path pFile = scores.resolve(P + JSONL);
        Path sFile = scores.resolve(S + JSONL);
        Path hFile = scores.resolve(H + JSONL);
        try {
            PilotOutputParser.writeScorerFile(pFile, attempts.get(P));
            PilotOutputParser.writeScorerFile(sFile, attempts.get(S));
        } catch (PilotOutputParser.InvalidPilotOutput exception) {
            throw new InvalidPilotScoring(SCORER_OUTPUT_REFUSED + exception.getMessage(), exception);
        }
        Files.write(hFile, new byte[0], StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        scoresReady.inspect(scores);
        Map<String, ClassAScoreFilesV2.ItemScores> loaded;
        try {
            loaded = ClassAScoreFilesV2.loadBlind(ClassAPacketIndex.loadPilot(packets), pFile, sFile, hFile,
                    mapping);
        } catch (ClassAScoreFilesV2.InvalidScoreFiles | ClassAPacketIndex.InvalidPacket exception) {
            throw new InvalidPilotScoring(LOADER_REFUSED + exception.getMessage(), exception);
        }

        List<String> ids = new ArrayList<>(loaded.keySet());
        Collections.sort(ids);
        List<RationaleSample.NonCleanRow> candidates = new ArrayList<>();
        StringJoiner summary = new StringJoiner("; ");
        for (String role : ROLES) {
            Map<ClassAScoreFilesV2.Status, Integer> counts = new EnumMap<>(ClassAScoreFilesV2.Status.class);
            for (ClassAScoreFilesV2.Status status : ClassAScoreFilesV2.Status.values()) counts.put(status, 0);
            for (String id : ids) {
                ClassAScoreFilesV2.Slot slot = slot(loaded.get(id), role);
                counts.merge(slot.status(), 1, Integer::sum);
                if (slot.status() == ClassAScoreFilesV2.Status.OK
                        && ClassAScoreSchemaV2.verdict(slot.row(), mapping) != ClassAScoreSchemaV2.Verdict.CLEAN)
                    candidates.add(new RationaleSample.NonCleanRow(id, role));
            }
            StringJoiner line = new StringJoiner(SPACE);
            line.add(role);
            counts.forEach((status, count) -> line.add(status.name()).add(String.valueOf(count)));
            summary.add(line.toString());
        }
        List<RationaleSample.NonCleanRow> sample;
        try { sample = RationaleSample.select(candidates, bars.rationaleSampleSeed, bars.ratedRationales); }
        catch (PilotBars.InvalidPilotBars exception) {
            throw new InvalidPilotScoring(SAMPLE_REFUSED + exception.getMessage(), exception);
        }
        StringBuilder body = new StringBuilder();
        for (RationaleSample.NonCleanRow selected : sample) {
            ObjectNode node = IntegritySupport.JSON.createObjectNode();
            node.put(F_ITEM_ID, selected.itemId());
            node.put(F_SCORER_ROLE, selected.scorerRole());
            node.set(F_ROW, slot(loaded.get(selected.itemId()), selected.scorerRole()).row());
            body.append(IntegritySupport.JSON.writeValueAsString(node)).append(NEWLINE);
        }
        return new IngestDerivation(body.toString().getBytes(StandardCharsets.UTF_8), summary.toString(),
                sample.size(), Map.copyOf(strayByRole));
    }

    /** The stored raw output a log line names, read once and checked against the logged digest. */
    private static byte[] storedOutput(Path run, JsonNode digest, int seq) {
        if (!digest.isTextual() || !IntegritySupport.digest(digest.asText()))
            throw new InvalidPilotScoring(RAW_DIFFERS + seq);
        Path stored = run.resolve(RAW).resolve(digest.asText() + RAW_SUFFIX);
        byte[] bytes;
        try {
            if (!Files.isRegularFile(stored, LinkOption.NOFOLLOW_LINKS)) throw new InvalidPilotScoring(RAW_DIFFERS + seq);
            bytes = Files.readAllBytes(stored);
        } catch (IOException exception) {
            throw new InvalidPilotScoring(RAW_DIFFERS + seq, exception);
        }
        if (!FreezeRecord.sha256(bytes).equals(digest.asText())) throw new InvalidPilotScoring(RAW_DIFFERS + seq);
        return bytes;
    }
    private static ClassAScoreFilesV2.Slot slot(ClassAScoreFilesV2.ItemScores item, String role) {
        return P.equals(role) ? item.p() : item.s();
    }

    // ---------------------------------------------------------------- seal

    private static void seal(Map<String, String> properties, PrintStream out) throws IOException {
        OpenRun opened = open(properties);
        Path run = opened.run();
        if (!Files.isDirectory(run, LinkOption.NOFOLLOW_LINKS)) throw new InvalidPilotScoring(NON_REGULAR + ".");
        Path seal = run.resolve(SEAL);
        Path sealSidecar = IntegritySupport.detached(seal);
        List<Path> entries;
        try (Stream<Path> walk = Files.walk(run)) {
            entries = walk.filter(entry -> !entry.equals(run) && !entry.equals(seal) && !entry.equals(sealSidecar))
                    .sorted(Comparator.comparing(entry -> relative(run, entry))).toList();
        }
        ObjectNode record = IntegritySupport.JSON.createObjectNode();
        record.put(F_SCHEMA, 1);
        record.put("runRecordSha256", FreezeRecord.sha256(run.resolve(RUN_RECORD)));
        record.put("logSha256", FreezeRecord.sha256(opened.log()));
        ArrayNode files = record.putArray("files");
        for (Path entry : entries) {
            String relative = relative(run, entry);
            if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) continue;
            if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) throw new InvalidPilotScoring(NON_REGULAR + relative);
            byte[] bytes = Files.readAllBytes(entry);
            files.addObject().put(F_PATH, relative).put(F_SHA256, FreezeRecord.sha256(bytes))
                    .put(F_ARTIFACT_CLASS, artifactClass(run, entry, bytes));
        }
        ArrayNode packets = record.putArray(P_PACKETS);
        for (String id : PACKET_IDS) {
            Path packetFile = checkedPacket(opened.pinned(), id);
            packets.addObject().put(F_PATH, packetFile.toString()).put(F_SHA256, opened.pinned().packetSha256().get(id))
                    .put(F_ARTIFACT_CLASS, CLASS_PACKET);
        }
        byte[] sealBytes = (IntegritySupport.JSON.writeValueAsString(record) + NEWLINE).getBytes(StandardCharsets.UTF_8);
        IntegritySupport.create(seal, sealBytes);
        out.println("pilot scoring seal PASS: seal sha256 " + FreezeRecord.sha256(sealBytes));
    }

    /** PROMPT, OUTPUT (strict UTF-8 raw output or a replaced copy), RAW_UNDECODABLE (never leak-scanned), else OTHER. */
    static String artifactClass(Path run, Path file, byte[] bytes) {
        Path parent = file.getParent();
        String name = file.getFileName().toString();
        if (parent.equals(run.resolve(PROMPTS)) && name.endsWith(PROMPT_SUFFIX)) return CLASS_PROMPT;
        if (parent.equals(run.resolve(RAW))) {
            if (name.endsWith(REPLACED_SUFFIX)) return CLASS_OUTPUT;
            if (name.endsWith(RAW_SUFFIX)) return strictUtf8(bytes) == null ? CLASS_RAW_UNDECODABLE : CLASS_OUTPUT;
        }
        return CLASS_OTHER;
    }
    private static String relative(Path run, Path entry) {
        StringJoiner joined = new StringJoiner(SEPARATOR);
        for (Path part : run.relativize(entry)) joined.add(part.toString());
        return joined.toString();
    }

    // ---------------------------------------------------------------- shared by every mode after start

    /** Path rule for run, the run record's digest, the seal check, then the pinned-input re-hash. */
    private static OpenRun open(Map<String, String> properties) {
        Path run = path(properties, P_RUN);
        Path runRecord = run.resolve(RUN_RECORD);
        byte[] bytes;
        try {
            String declared = IntegritySupport.detachedHash(runRecord);
            bytes = Files.readAllBytes(runRecord);
            if (!FreezeRecord.sha256(bytes).equals(declared)) throw new InvalidPilotScoring(RUN_RECORD_CHANGED);
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof InvalidPilotScoring refusal) throw refusal;
            throw new InvalidPilotScoring(RUN_RECORD_CHANGED);
        }
        Path seal = run.resolve(SEAL);
        if (Files.exists(seal, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(IntegritySupport.detached(seal), LinkOption.NOFOLLOW_LINKS))
            throw new InvalidPilotScoring(RUN_SEALED);
        RunRecord pinned = parseRunRecord(bytes);
        recheck(P_BARS, pinned.bars(), pinned.barsSha256());
        recheck(P_MAPPING, pinned.mapping(), pinned.mappingSha256());
        recheck(P_TEMPLATE_P, pinned.templates().get(P), pinned.templateSha256().get(P));
        recheck(P_TEMPLATE_S, pinned.templates().get(S), pinned.templateSha256().get(S));
        return new OpenRun(run, pinned);
    }
    private static RunRecord parseRunRecord(byte[] bytes) {
        try {
            JsonNode root = IntegritySupport.JSON.readTree(bytes);
            if (root == null || root.path(F_SCHEMA).asInt() != 1) throw new IOException("Unknown run record schema");
            Map<String, Path> templates = new LinkedHashMap<>();
            Map<String, String> templateSha256 = new LinkedHashMap<>();
            for (String role : ROLES) {
                JsonNode template = root.path(F_TEMPLATES).path(role);
                templates.put(role, Path.of(IntegritySupport.string(template, F_PATH)));
                templateSha256.put(role, IntegritySupport.hash(template, F_SHA256));
            }
            Map<String, String> packetSha256 = new LinkedHashMap<>();
            for (String id : PACKET_IDS) packetSha256.put(id, IntegritySupport.hash(root.path(F_PACKET_SHA256), id));
            return new RunRecord(Path.of(IntegritySupport.string(root.path(P_BARS), F_PATH)),
                    IntegritySupport.hash(root.path(P_BARS), F_SHA256),
                    Path.of(IntegritySupport.string(root.path(P_MAPPING), F_PATH)),
                    IntegritySupport.hash(root.path(P_MAPPING), F_SHA256), Map.copyOf(templates),
                    Map.copyOf(templateSha256), Path.of(IntegritySupport.string(root, P_PACKETS)),
                    Path.of(IntegritySupport.string(root, P_SEALED_KEY_PATH)), Map.copyOf(packetSha256));
        } catch (IOException | RuntimeException exception) {
            throw new InvalidPilotScoring(RUN_RECORD_CHANGED, exception);
        }
    }
    private static void recheck(String name, Path file, String pinned) {
        if (!pinned.equals(digestOrNull(file))) throw new InvalidPilotScoring(PINNED_CHANGED + name);
    }
    private static String role(Map<String, String> properties) {
        String role = properties.get(P_ROLE);
        if (!member(ROLES, role)) throw new InvalidPilotScoring(BAD_ROLE);
        return role;
    }
    private static boolean member(List<String> values, String value) {
        return value != null && values.contains(value);
    }
    private static String packetId(Map<String, String> properties) {
        String packetId = required(properties, P_PACKET);
        if (!PACKET_IDS.contains(packetId)) throw new InvalidPilotScoring(UNKNOWN_PACKET + packetId);
        return packetId;
    }
    private static Path checkedPacket(RunRecord pinned, String packetId) {
        Path packetFile = pinned.packet(packetId);
        if (!pinned.packetSha256().get(packetId).equals(digestOrNull(packetFile)))
            throw new InvalidPilotScoring(PACKET_DIGEST + packetId);
        return packetFile;
    }
    private static Path promptFile(Path run, String role, String packetId) {
        return run.resolve(PROMPTS).resolve(role + "-" + packetId + PROMPT_SUFFIX);
    }
    private static Path recordFile(Path promptFile) {
        return promptFile.resolveSibling(promptFile.getFileName() + RECORD_SUFFIX);
    }

    // ---------------------------------------------------------------- properties and paths

    private static String required(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null || value.isBlank()) throw new InvalidPilotScoring(MISSING_PROPERTY + name);
        return value;
    }
    /** Present, absolute, normalized, with a file name, and outside the repository (ancestors are only stat-ed). */
    private static Path path(Map<String, String> properties, String name) {
        String value = required(properties, name);
        Path path;
        try { path = Path.of(value); }
        catch (InvalidPathException exception) { throw new InvalidPilotScoring(NOT_ABSOLUTE + name); }
        if (!path.isAbsolute() || !path.equals(path.normalize()) || path.getFileName() == null)
            throw new InvalidPilotScoring(NOT_ABSOLUTE + name);
        try {
            ClassBBlindPacketExport.guarded(path, StageRunner.findRepo(Path.of(EMPTY).toAbsolutePath().normalize()));
        } catch (RuntimeException exception) {
            throw new InvalidPilotScoring(INSIDE_REPOSITORY + name, exception);
        }
        return path;
    }
    /** Neither inside the sealed directory nor containing it, lexically and by real path. */
    private static void separate(String name, Path path, Path sealedKeyPath) {
        if (overlaps(path, sealedKeyPath.getParent())) throw new InvalidPilotScoring(NOT_SEPARATE + name);
    }
    private static boolean overlaps(Path first, Path second) {
        return inside(first, second) || inside(second, first);
    }
    private static boolean inside(Path child, Path parent) {
        if (child.startsWith(parent)) return true;
        try { return real(child).startsWith(real(parent)); }
        catch (IOException exception) { return true; }
    }
    private static Path real(Path value) throws IOException {
        Path ancestor = value;
        while (!Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) ancestor = ancestor.getParent();
        return ancestor.toRealPath().resolve(ancestor.relativize(value)).normalize();
    }
    private static boolean emptyDirectory(Path directory) throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return false;
        try (Stream<Path> children = Files.list(directory)) { return children.findAny().isEmpty(); }
    }
    private static String digestOrNull(Path file) {
        try { return FreezeRecord.sha256(file); }
        catch (IOException exception) { return null; }
    }
    /** Strict JSON tree, or a missing node when the bytes do not parse (every field check then fails). */
    private static JsonNode tree(byte[] bytes) {
        try {
            JsonNode root = IntegritySupport.JSON.readTree(bytes);
            return root == null ? MissingNode.getInstance() : root;
        } catch (IOException exception) { return MissingNode.getInstance(); }
    }
}
