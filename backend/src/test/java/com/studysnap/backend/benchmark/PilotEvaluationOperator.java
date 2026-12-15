package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.DoubleNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Owner-run pilot evaluation driver (ENG-45b). {@code preflight} checks the frozen bars and mapping;
 * {@code check} verifies a sealed scoring run and prepares a status without opening the pilot key;
 * {@code evaluate} repeats that preparation, writes {@code <run>.evaluation/evaluation-inputs.json},
 * copies the owner ratings, writes {@code key-open.json}, opens the key once through the injected
 * opener, runs the keyed leak scan and the family evaluator, and writes {@code pilot-result.json}.
 *
 * <p>Honest limits:
 * <ol>
 * <li>"The key was never read" is asserted only by the injected opener and the {@code key-open.json}
 * marker; nothing in {@code PilotKey} records a read. A second evaluation after {@code <run>.evaluation}
 * is deleted or renamed opens the key again with only its own marker as record, and if the owner
 * re-records {@code ratingsSha256} for an EDITED sheet after seeing a first result, nothing detects it:
 * "ratings fixed before unblinding" holds only if the owner runs {@code evaluate} once (a runbook rule,
 * not code).</li>
 * <li>Everything the invocation log records is a harness declaration (model, session, tokens, leak
 * counts).</li>
 * <li>The families record is declared, not proven: the code cannot show who authored a packet.</li>
 * <li>A canary-FORMAT hit is caught only by the scoring-time key-free pre-scan; the keyed scan applies
 * the canary VALUE rule instead. That is why any logged {@code leakHits > 0} gates the verdict.</li>
 * <li>Bar 6's "P's findings text" has no scan rule and must not get a literal one (both scorers quote the
 * same source). It is covered for S's prompt by the re-render check and otherwise only by the declared
 * cross-role session disjointness. Model names are covered by BRAND, CONTENT_IDENTITY and the model-id
 * extras, arm labels by CONTENT_IDENTITY, the key path by KEY_PATH and KEY_NAME, the canary by CANARY and
 * the logged pre-scan.</li>
 * <li>The bar-7 quote check also accepts packet question and explanation text, wider than Revision 4's
 * wording.</li>
 * <li>{@code <run>.evaluation} can be deleted by hand and {@code evaluate} run again.</li>
 * </ol>
 */
final class PilotEvaluationOperator {
    static final String PREFIX = "llm.benchmark.pilotevaluation.";
    static final class InvalidPilotEvaluation extends RuntimeException {
        InvalidPilotEvaluation(String message) { super(message); }
        InvalidPilotEvaluation(String message, Throwable cause) { super(message, cause); }
    }
    @FunctionalInterface interface PilotKeyOpener { PilotKey open(Path sealedKeyPath); }
    enum Outcome { CHECKED, PASS, NOT_PASSED, INVALID }
    private static final List<String> ROLES = List.of("P", "S");
    private static final List<String> PACKETS = List.of("pilot-01", "pilot-02", "pilot-03", "pilot-04", "pilot-05", "pilot-06");
    private static final Set<String> SEAL_FIELDS = Set.of("schema", "runRecordSha256", "logSha256", "files", "packets");
    private static final Set<String> FILE_FIELDS = Set.of("path", "sha256", "artifactClass");
    private static final String UNKNOWN = "Unknown pilot evaluation mode";
    private static final String SEP = " ";
    private static final String SCORES_UNLOADABLE = "SCORES_UNLOADABLE";
    private static final String NO_SAMPLE = "NO_RATIONALE_SAMPLE";
    private static final String INVALID = "INVALID";
    private static final String READY = "READY";
    private static final String OTHER = "OTHER";
    private static final String PROMPT = "PROMPT";
    private static final String OUTPUT = "OUTPUT";
    private static final String RAW_UNDECODABLE = "RAW_UNDECODABLE";
    private static final String PACKET = "PACKET";
    private static final String MODE_PREFLIGHT = "preflight";
    private static final String MODE_CHECK = "check";
    private static final String MODE_EVALUATE = "evaluate";
    private static final String UNEXPECTED = "Pilot evaluation failed unexpectedly";
    private static final String OPENED = "pilot key was opened: ";
    private static final String RATINGS_DIGEST = "Owner ratings differ from the recorded digest";
    private static final String RATINGS_UNLOADABLE = "Cannot load owner ratings";
    private static final String KEY_CHANGED = "Sealed key digest changed during evaluation";
    private static final String TIMING_INVALID = "Owner timing sheet invalid: ";
    private static final String SEALED_CHANGED = "Sealed file missing or changed: ";
    private static final String EVALUATION_SUFFIX = ".evaluation";
    private static final String INPUTS_FILE = "evaluation-inputs.json";
    private static final String RATINGS_COPY = "owner-ratings.json";
    private static final String MARKER_FILE = "key-open.json";
    private static final String HITS_FILE = "leak-hits.jsonl";
    private static final String RESULT_FILE = "pilot-result.json";
    private static final String LOG_FILE = "invocations.jsonl";
    private static final String PRIVATE_FILE = "rw-------";
    private static final String PRIVATE_DIRECTORY = "rwx------";
    private static final String V_PASS = "PASS";
    private static final String V_NOT_PASSED = "NOT_PASSED";
    private static final String V_FAIL = "FAIL";
    private static final String V_INCOMPLETE = "INCOMPLETE";
    private static final String V_REPORTED = "REPORTED";
    private static final String F_SCHEMA = "schema";
    private static final String F_SEAL = "sealSha256";
    private static final String F_INPUTS = "inputsSha256";
    private static final String F_STATUS = "status";
    private static final String F_REASONS = "reasons";
    private static final String F_INPUT_TOKENS = "inputTokens";
    private static final String F_OUTPUT_TOKENS = "outputTokens";
    private static final String F_OUTPUT_SHA = "outputSha256";
    private static final String F_LEAK_HITS = "leakHits";
    private static final String NONE = "none";
    private static final String RESULT_LINE = "pilot evaluation result ";
    private static final String REASONS_LINE = " reasons ";
    private static final String RESULT_SHA_LINE = " result sha256 ";
    private static final String QUESTIONS_LINE = " questions ";
    private static final String F_VERDICT = "verdict";
    private static final String F_KEY_OPENED = "keyOpened";
    private static final String F_VIOLATIONS = "violations";
    private static final String F_LOG_STOPS = "logStops";
    private static final String F_ROLE = "role";
    private static final String F_PACKET_ID = "packetId";
    private static final String SCORES_PREFIX = "scores/";
    private static final String JSONL = ".jsonl";
    private static final String COMMA = ",";
    private PilotEvaluationOperator() {}

    static Outcome run(Map<String, String> properties, PrintStream out, Clock clock, PilotKeyOpener opener) {
        String mode = properties.get("mode");
        if (!MODE_PREFLIGHT.equals(mode) && !MODE_CHECK.equals(mode) && !MODE_EVALUATE.equals(mode))
            throw new InvalidPilotEvaluation(UNKNOWN);
        Path[] opened = new Path[1];
        try {
            if (MODE_PREFLIGHT.equals(mode)) return preflight(properties, out);
            Prepared prepared = prepare(properties);
            if (MODE_EVALUATE.equals(mode)) return evaluate(prepared, out, clock, opener, opened);
            out.println("pilot evaluation check PASS: seal " + prepared.sealSha256 + " status " + prepared.status
                    + " coverage " + (prepared.coverage ? "COMPLETE" : "INCOMPLETE")
                    + " ratings " + (prepared.ratingsSha256 == null ? "not supplied" : prepared.ratingsSha256)
                    + (INVALID.equals(prepared.status) ? " violations " + prepared.violations
                            + " stops " + prepared.stops : ""));
            return Outcome.CHECKED;
        } catch (InvalidPilotEvaluation exception) {
            if (opened[0] != null) out.println(OPENED + opened[0]);
            throw exception;
        } catch (Exception exception) {
            if (opened[0] != null) out.println(OPENED + opened[0]);
            throw new InvalidPilotEvaluation(UNEXPECTED, exception);
        }
    }
    static Map<String, String> systemProperties() {
        Map<String, String> result = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> result.put(name.substring(PREFIX.length()), System.getProperty(name)));
        return Map.copyOf(result);
    }
    private record Pin(Path path, String sha256) {}
    private record RunRecord(Pin bars, Pin mapping, Pin report, Map<String, Pin> templates, Path packets,
                             Path sealedKeyPath, Map<String, String> packetSha256,
                             String sealedSha256, String familiesSha256) {}
    private record SealedFile(String sha256, String artifactClass) {}
    record Prepared(String sealSha256, String status, boolean coverage, String ratingsSha256,
                            List<String> violations, Map<String, String> stops, Set<String> flags,
                            Context context) {}
    /** Everything the keyed steps need, all established before the key: no key-derived value. */
    record Context(Path run, Path evaluation, Path ratingsPath, String recordedRatingsSha256, RunRecord record,
                   String runRecordSha256, String logSha256, String declaredKeySha256, PilotBars bars,
                   EvidenceMapping mapping, PilotFamilies families, Map<String, SealedFile> files,
                   Map<String, Integer> packetSizes, PilotInvocationLog.LogVerdict verdict,
                   Map<String, Integer> strayOrDuplicateByRole, List<String> logLines) {}

    private static Outcome preflight(Map<String, String> properties, PrintStream out) {
        Path barsPath = path(properties, "bars"), mappingPath = path(properties, "mapping");
        PilotBars bars = loadBars(barsPath);
        revision4(bars);
        EvidenceMapping mapping = loadMapping(mappingPath);
        od16(mapping);
        out.println("pilot evaluation preflight PASS: bars " + bars.sha256() + " mapping " + mapping.sha256);
        return Outcome.CHECKED;
    }
    static Prepared prepare(Map<String, String> properties) throws IOException {
        boolean evaluate = MODE_EVALUATE.equals(properties.get("mode"));
        Path run = path(properties, "run");
        Path ratingsPath = evaluate || properties.containsKey("ratings") ? path(properties, "ratings") : null;
        String sealSha = digest(properties, "sealSha256", true);
        String barsSha = digest(properties, "barsSha256", true);
        String mappingSha = digest(properties, "mappingSha256", true);
        String ratingsSha = digest(properties, "ratingsSha256", evaluate);
        Path runFile = run.resolve("scoring-run.json");
        byte[] runBytes;
        RunRecord record;
        try {
            String declared = IntegritySupport.detachedHash(runFile);
            runBytes = Files.readAllBytes(runFile);
            if (!FreezeRecord.sha256(runBytes).equals(declared)) throw new IOException();
            record = parseRun(runBytes);
        } catch (Exception exception) { throw refusal("Run record missing or changed", exception); }
        if (!record.bars.sha256.equals(barsSha)) throw refusal("Frozen digest differs from the run record: bars");
        if (!record.mapping.sha256.equals(mappingSha)) throw refusal("Frozen digest differs from the run record: mapping");
        Path evaluation = run.resolveSibling(run.getFileName() + EVALUATION_SUFFIX);
        if (ratingsPath != null) separate("ratings", ratingsPath, run, record);
        separate("evaluation", evaluation, run, record);
        Path sealFile = run.resolve("scoring-seal.json");
        if (!Files.isRegularFile(sealFile, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(IntegritySupport.detached(sealFile), LinkOption.NOFOLLOW_LINKS))
            throw refusal("Run is not sealed");
        String actualSeal;
        try { actualSeal = IntegritySupport.detachedHash(sealFile); }
        catch (Exception exception) { throw refusal("Seal digest mismatch", exception); }
        if (!sealSha.equals(actualSeal)) throw refusal("Seal differs from the recorded seal digest");
        JsonNode seal;
        try { seal = IntegritySupport.JSON.readTree(Files.readAllBytes(sealFile)); }
        catch (Exception exception) { throw refusal("Seal record invalid: root", exception); }
        Map<String, SealedFile> files = parseSealFiles(seal);
        Map<Path, String> sealedPackets = parseSealPackets(seal);
        if (!recordSha(runFile).equals(sealHash(seal, "runRecordSha256")))
            throw refusal("Seal does not bind the run record");
        if (!recordSha(run.resolve(LOG_FILE)).equals(sealHash(seal, "logSha256")))
            throw refusal("Seal does not bind the log");
        walkAndCheck(run, files);
        checkPackets(record, sealedPackets);
        rehash("bars", record.bars, false);
        rehash("mapping", record.mapping, false);
        rehash("templateP", record.templates.get("P"), false);
        rehash("templateS", record.templates.get("S"), false);
        rehash("report", record.report, true);
        JsonNode report;
        try { report = IntegritySupport.JSON.readTree(Files.readAllBytes(record.report.path)); }
        catch (Exception exception) { throw refusal("Assembly report differs from the run record: report", exception); }
        for (String field : List.of("sealedSha256", "familiesSha256"))
            if (!report.path(field).asText().equals(field.equals("sealedSha256") ? record.sealedSha256 : record.familiesSha256))
                throw refusal("Assembly report differs from the run record: " + field);
        if (!report.path("packetSha256").equals(IntegritySupport.JSON.valueToTree(record.packetSha256)))
            throw refusal("Assembly report differs from the run record: packetSha256");
        PilotBars bars = loadBars(record.bars.path);
        revision4(bars);
        EvidenceMapping mapping = loadMapping(record.mapping.path);
        od16(mapping);
        Path familiesPath = record.sealedKeyPath.getParent().resolve("pilot-families.json");
        PilotFamilies families;
        try { families = PilotFamilies.load(familiesPath); }
        catch (RuntimeException exception) { throw refusal("Cannot load sealed families", exception); }
        if (!families.sha256OfBytes().equals(record.familiesSha256))
            throw refusal("Sealed families differ from the run record");
        if (!Files.isRegularFile(record.sealedKeyPath, LinkOption.NOFOLLOW_LINKS))
            throw refusal("Sealed key file missing");
        String declaredKeySha;
        try { declaredKeySha = PilotKey.declaredSha256(record.sealedKeyPath); }
        catch (RuntimeException exception) { throw refusal("Sealed key digest differs from the run record", exception); }
        if (!declaredKeySha.equals(record.sealedSha256))
            throw refusal("Sealed key digest differs from the run record");
        Map<PilotInvocationLog.RolePacket, ScorerPromptRender.PromptRecord> prompts = checkPrompts(run, record, files);
        PilotInvocationLog.LogVerdict verdict;
        try { verdict = PilotInvocationLog.validate(run.resolve(LOG_FILE), bars, families, prompts,
                    bars.sha256(), declaredKeySha); }
        catch (RuntimeException exception) { throw refusal("Invocation log refused: " + exception.getMessage(), exception); }
        RawFacts raw = checkRaw(run, files, verdict);
        String status = verdict.violations().isEmpty() && !verdict.stoppedByRole().containsValue("MODEL_MISMATCH")
                ? READY : INVALID;
        IngestFacts ingest = INVALID.equals(status) ? new IngestFacts(INVALID, Map.of())
                : checkIngest(run, record, bars, mapping, files);
        if (!READY.equals(ingest.status())) status = ingest.status();
        Map<String, Integer> packetSizes = packetSizes(record.packets);
        Set<String> itemIds = ClassAPacketIndex.loadPilot(record.packets).itemIds();
        if (ratingsPath != null && READY.equals(status)) checkRatings(ratingsPath, ratingsSha, run, packetSizes, itemIds, bars);
        leakPreflight(run, record, bars, files, READY.equals(status));
        if (evaluate && Files.exists(evaluation, LinkOption.NOFOLLOW_LINKS))
            throw refusal("Evaluation output already exists");
        boolean coverage = verdict.scoredOutputSha256().size() == 12;
        Set<String> flags = new LinkedHashSet<>();
        if (!coverage) flags.add("INCOMPLETE_COVERAGE");
        if (raw.unscanned()) flags.add("UNSCANNED_OUTPUT");
        for (String role : ROLES) if (ingest.strayByRole().getOrDefault(role, 0) > 0) flags.add("STRAY_ROWS:" + role);
        List<String> logLines = Files.readAllLines(run.resolve(LOG_FILE));
        for (int seq = 1; seq < logLines.size(); seq++) {
            JsonNode line;
            try { line = IntegritySupport.JSON.readTree(logLines.get(seq)); }
            catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
                if (!verdict.valid()) continue;
                throw exception;
            }
            if (line.path("leakHits").asInt() > 0) { flags.add("LOG_LEAK_HITS"); break; }
        }
        Context context = new Context(run, evaluation, ratingsPath, ratingsSha, record, recordSha(runFile),
                recordSha(run.resolve(LOG_FILE)), declaredKeySha, bars, mapping, families, Map.copyOf(files),
                Map.copyOf(packetSizes), verdict, ingest.strayByRole(), List.copyOf(logLines));
        return new Prepared(sealSha, status, coverage, ratingsPath == null ? null : recordSha(ratingsPath),
                verdict.violations(), verdict.stoppedByRole(), Set.copyOf(flags), context);
    }

    private static RunRecord parseRun(byte[] bytes) throws IOException {
        JsonNode root = IntegritySupport.JSON.readTree(bytes);
        IntegritySupport.fields(root, Set.of("schema", "report", "bars", "mapping", "templates", "packets",
                "sealedKeyPath", "packetSha256", "sealedSha256", "familiesSha256"));
        if (root.path("schema").asInt() != 1) throw new IOException();
        Map<String, Pin> templates = new LinkedHashMap<>();
        IntegritySupport.fields(root.path("templates"), Set.of("P", "S"));
        for (String role : ROLES) templates.put(role, pin(root.path("templates").path(role)));
        Map<String, String> packets = new LinkedHashMap<>();
        IntegritySupport.fields(root.path("packetSha256"), Set.copyOf(PACKETS));
        for (String id : PACKETS) packets.put(id, IntegritySupport.hash(root.path("packetSha256"), id));
        return new RunRecord(pin(root.path("bars")), pin(root.path("mapping")), pin(root.path("report")),
                Map.copyOf(templates), runPath(IntegritySupport.string(root, "packets")),
                runPath(IntegritySupport.string(root, "sealedKeyPath")), Map.copyOf(packets),
                IntegritySupport.hash(root, "sealedSha256"), IntegritySupport.hash(root, "familiesSha256"));
    }
    private static Pin pin(JsonNode node) throws IOException {
        IntegritySupport.fields(node, Set.of("path", "sha256"));
        return new Pin(runPath(IntegritySupport.string(node, "path")), IntegritySupport.hash(node, "sha256"));
    }
    private static Path runPath(String text) throws IOException {
        Path path = Path.of(text);
        if (!path.isAbsolute() || !path.equals(path.normalize()) || path.getFileName() == null) throw new IOException();
        return path;
    }
    private static Map<String, SealedFile> parseSealFiles(JsonNode seal) {
        try {
            IntegritySupport.fields(seal, SEAL_FIELDS);
            if (seal.path("schema").asInt() != 1 || !seal.path("files").isArray()) throw new IOException();
            Map<String, SealedFile> result = new LinkedHashMap<>();
            for (JsonNode row : seal.path("files")) {
                IntegritySupport.fields(row, FILE_FIELDS);
                String relative = IntegritySupport.string(row, "path");
                Path path = Path.of(relative);
                if (relative.isEmpty() || path.isAbsolute() || !path.normalize().equals(path)
                        || Arrays.asList(relative.split("/", -1)).contains("..") || relative.contains("\\")
                        || !relative.equals(path.toString().replace('\\', '/'))
                        || result.putIfAbsent(relative, new SealedFile(IntegritySupport.hash(row, "sha256"),
                                IntegritySupport.string(row, "artifactClass"))) != null)
                    throw new IOException();
            }
            return result;
        } catch (Exception exception) { throw refusal("Seal record invalid: files", exception); }
    }
    private static Map<Path, String> parseSealPackets(JsonNode seal) {
        try {
            if (!seal.path("packets").isArray()) throw new IOException();
            Map<Path, String> result = new LinkedHashMap<>();
            for (JsonNode row : seal.path("packets")) {
                IntegritySupport.fields(row, FILE_FIELDS);
                if (!PACKET.equals(IntegritySupport.string(row, "artifactClass"))) throw new IOException();
                Path path = Path.of(IntegritySupport.string(row, "path"));
                if (!path.isAbsolute() || !path.normalize().equals(path)
                        || result.putIfAbsent(path, IntegritySupport.hash(row, "sha256")) != null) throw new IOException();
            }
            return result;
        } catch (Exception exception) { throw refusal("Seal record invalid: packets", exception); }
    }
    private static void walkAndCheck(Path run, Map<String, SealedFile> listed) throws IOException {
        Set<String> found = new HashSet<>();
        try (Stream<Path> walk = Files.walk(run)) {
            for (Path entry : walk.sorted(Comparator.comparing(Path::toString)).toList()) {
                if (entry.equals(run) || entry.equals(run.resolve("scoring-seal.json"))
                        || entry.equals(run.resolve("scoring-seal.json.sha256"))) continue;
                String relative = run.relativize(entry).toString().replace('\\', '/');
                if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) continue;
                if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS))
                    throw refusal("Run directory holds a non-regular file: " + relative);
                SealedFile claimed = listed.get(relative);
                if (claimed == null) throw refusal("Run directory holds an unsealed file: " + relative);
                found.add(relative);
                byte[] bytes = Files.readAllBytes(entry);
                if (!FreezeRecord.sha256(bytes).equals(claimed.sha256))
                    throw refusal("Sealed file missing or changed: " + relative);
                if (!claimed.artifactClass.equals(PilotScoringOperator.artifactClass(run, entry, bytes)))
                    throw refusal("Sealed artifact class differs: " + relative);
            }
        }
        for (String relative : listed.keySet()) if (!found.contains(relative))
            throw refusal("Sealed file missing or changed: " + relative);
    }
    private static void checkPackets(RunRecord record, Map<Path, String> sealedPackets) throws IOException {
        Map<Path, String> expected = new LinkedHashMap<>();
        for (String id : PACKETS) expected.put(record.packets.resolve(id + ".jsonl"), record.packetSha256.get(id));
        if (!expected.equals(sealedPackets)) throw refusal("Sealed packet list differs from the run record");
        if (!Files.isDirectory(record.packets, LinkOption.NOFOLLOW_LINKS))
            throw refusal("Packet directory must hold exactly the six pilot packets");
        Set<String> found = new HashSet<>();
        try (Stream<Path> children = Files.list(record.packets)) {
            for (Path child : children.toList()) if (child.getFileName().toString().endsWith(".jsonl")) {
                String name = child.getFileName().toString();
                if (!Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS) || !expected.containsKey(child))
                    throw refusal("Packet directory must hold exactly the six pilot packets");
                found.add(name);
            }
        }
        if (found.size() != 6) throw refusal("Packet directory must hold exactly the six pilot packets");
        for (String id : PACKETS) if (!record.packetSha256.get(id).equals(recordSha(record.packets.resolve(id + ".jsonl"))))
            throw refusal("Packet digest differs from assembly report: " + id);
    }
    private static void rehash(String name, Pin pin, boolean detached) {
        String actual;
        try { actual = detached ? IntegritySupport.detachedHash(pin.path) : FreezeRecord.sha256(pin.path); }
        catch (Exception exception) { throw refusal("Pinned input changed since start: " + name, exception); }
        if (!pin.sha256.equals(actual)) throw refusal("Pinned input changed since start: " + name);
    }
    private static PilotBars loadBars(Path path) {
        try { return PilotBars.load(path); }
        catch (RuntimeException exception) { throw refusal("Cannot load pilot bars", exception); }
    }
    private static void revision4(PilotBars bars) {
        if (bars.scorerFamilies() == null) throw refusal("Family bars required");
        BigInteger[] fraction;
        try { fraction = PilotBarsEvaluator.exactCrossFamilyFraction(bars); }
        catch (RuntimeException exception) { throw refusal("Cross-family fraction is not exact within 100", exception); }
        int criticalTotal = PilotKey.REVISION_4.entrySet().stream()
                .filter(e -> e.getKey().severity() == PlantedType.Severity.CRITICAL)
                .mapToInt(Map.Entry::getValue).sum();
        int noncriticalTotal = PilotKey.REVISION_4.entrySet().stream()
                .filter(e -> e.getKey().severity() == PlantedType.Severity.NONCRITICAL)
                .mapToInt(Map.Entry::getValue).sum();
        Map<String, Integer> totals = Map.of("criticalTotal", criticalTotal, "noncriticalTotal", noncriticalTotal,
                "cleanTotal", PilotKey.REVISION_4.get(PlantedType.CLEAN),
                "materialAmbiguityTotal", PilotKey.REVISION_4.get(PlantedType.MATERIAL_AMBIGUITY_MULTI)
                        + PilotKey.REVISION_4.get(PlantedType.MATERIAL_AMBIGUITY_ZERO),
                "minorWordingTotal", PilotKey.REVISION_4.get(PlantedType.MINOR_WORDING));
        Map<String, Integer> actual = Map.of("criticalTotal", bars.criticalTotal, "noncriticalTotal", bars.noncriticalTotal,
                "cleanTotal", bars.cleanTotal, "materialAmbiguityTotal", bars.materialAmbiguityTotal,
                "minorWordingTotal", bars.minorWordingTotal);
        for (String field : List.of("criticalTotal", "noncriticalTotal", "cleanTotal", "materialAmbiguityTotal", "minorWordingTotal"))
            if (!totals.get(field).equals(actual.get(field))) throw refusal("Bars composition differs from Revision 4: " + field);
        if (!fraction[0].equals(BigInteger.valueOf(9)) || !fraction[1].equals(BigInteger.TEN))
            throw refusal("Bars differ from Revision 4: minCrossFamilyRecallFraction");
        Map<String, Integer> thresholds = Map.of("minCriticalRecallCount", 19, "minMaterialAmbiguityMaterialCount", 3,
                "minMinorWordingCount", 2, "minNoncriticalFlaggedCount", 10,
                "maxCleanControlCriticalCount", 4, "cleanQualityFailReference", 9,
                "ratedRationales", 10, "minAdequateRationales", 8);
        Map<String, Integer> observed = Map.of("minCriticalRecallCount", bars.minCriticalRecallCount,
                "minMaterialAmbiguityMaterialCount", bars.minMaterialAmbiguityMaterialCount,
                "minMinorWordingCount", bars.minMinorWordingCount, "minNoncriticalFlaggedCount", bars.minNoncriticalFlaggedCount,
                "maxCleanControlCriticalCount", bars.maxCleanControlCriticalCount,
                "cleanQualityFailReference", bars.cleanQualityFailReference,
                "ratedRationales", bars.ratedRationales, "minAdequateRationales", bars.minAdequateRationales);
        for (String field : List.of("minCriticalRecallCount", "minMaterialAmbiguityMaterialCount", "minMinorWordingCount",
                "minNoncriticalFlaggedCount", "maxCleanControlCriticalCount", "cleanQualityFailReference",
                "ratedRationales", "minAdequateRationales"))
            if (!thresholds.get(field).equals(observed.get(field))) throw refusal("Bars differ from Revision 4: " + field);
    }
    private static EvidenceMapping loadMapping(Path path) {
        try { return EvidenceMapping.load(path); }
        catch (RuntimeException exception) { throw refusal("Cannot load evidence mapping", exception); }
    }
    private static void od16(EvidenceMapping mapping) {
        for (String type : List.of("PARTLY_CORRECT_DISTRACTOR", "OTHER"))
            if (mapping.classACriticalTypes.contains(type))
                throw refusal("Evidence mapping makes an OD-16 flag critical: " + type);
    }
    private static Map<PilotInvocationLog.RolePacket, ScorerPromptRender.PromptRecord> checkPrompts(
            Path run, RunRecord record, Map<String, SealedFile> files) throws IOException {
        Map<PilotInvocationLog.RolePacket, ScorerPromptRender.PromptRecord> result = new HashMap<>();
        Path directory = run.resolve("prompts");
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return result;
        Set<String> names = new HashSet<>();
        try (Stream<Path> children = Files.list(directory)) {
            for (Path child : children.toList()) {
                String name = child.getFileName().toString();
                // Finder creates this on its own; walkAndCheck has already held it to the seal.
                if (name.equals(".DS_Store")) continue;
                if (!Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS)
                        || !name.matches("[PS]-pilot-0[1-6]\\.prompt\\.txt(\\.record\\.json)?"))
                    throw refusal("Prompt directory holds an unexpected file: " + name);
                names.add(name);
            }
        }
        for (String role : ROLES) for (String packet : PACKETS) {
            String prefix = role + "-" + packet + ".prompt.txt";
            if (names.contains(prefix) != names.contains(prefix + ".record.json"))
                throw refusal("Prompt or its record missing: " + role + SEP + packet);
            if (!names.contains(prefix)) continue;
            String changed = "Rendered prompt changed since render: " + role + SEP + packet;
            Path prompt = directory.resolve(prefix);
            try {
                JsonNode tree = IntegritySupport.JSON.readTree(Files.readAllBytes(directory.resolve(prefix + ".record.json")));
                long length = tree.path("renderedBytes").longValue();
                ScorerPromptRender.PromptRecord pr = new ScorerPromptRender.PromptRecord(
                        tree.path("role").asText(), tree.path("templateSha256").asText(),
                        tree.path("renderedSha256").asText(), prompt, length);
                if (!role.equals(pr.role()) || !record.templates.get(role).sha256.equals(pr.templateSha256()))
                    throw refusal(changed);
                ScorerPromptRender.verify(pr);
                byte[] expected = ScorerPromptRender.renderBytes(Files.readAllBytes(record.templates.get(role).path),
                        Files.readAllBytes(record.packets.resolve(packet + ".jsonl")));
                if (!Arrays.equals(expected, Files.readAllBytes(prompt))) throw refusal(changed);
                result.put(new PilotInvocationLog.RolePacket(role, packet), pr);
            } catch (Exception exception) { throw refusal(changed, exception); }
        }
        return result;
    }
    private record RawFacts(boolean unscanned) {}
    private static RawFacts checkRaw(Path run, Map<String, SealedFile> files,
                                     PilotInvocationLog.LogVerdict verdict) throws IOException {
        List<String> lines = Files.readAllLines(run.resolve(LOG_FILE), StandardCharsets.UTF_8);
        for (int seq = 1; seq < lines.size(); seq++) {
            JsonNode line;
            try { line = IntegritySupport.JSON.readTree(lines.get(seq)); }
            catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
                if (!verdict.valid()) continue;
                throw exception;
            }
            String digest = line.path("outputSha256").asText(null);
            if (digest != null && !files.containsKey("raw/" + digest + ".out"))
                throw refusal("Logged output missing from the seal: seq " + seq);
        }
        for (var entry : verdict.scoredOutputSha256().entrySet()) {
            if (!OUTPUT.equals(files.getOrDefault("raw/" + entry.getValue() + ".out", new SealedFile("", "")).artifactClass))
                throw refusal("Scored output is not decodable: " + entry.getKey().role() + SEP + entry.getKey().packetId());
        }
        boolean unscanned = false;
        for (var entry : files.entrySet()) if (entry.getKey().startsWith("raw/")) {
            String name = entry.getKey();
            if (RAW_UNDECODABLE.equals(entry.getValue().artifactClass)) {
                String base = name.substring(4, name.length() - 4);
                String copy = "raw/" + base + ".replaced.txt";
                if (!files.containsKey(copy)) { unscanned = true; continue; }
                byte[] bytes = Files.readAllBytes(run.resolve(name));
                byte[] expected = PilotScoringOperator.replacementDecoded(bytes).getBytes(StandardCharsets.UTF_8);
                if (!Arrays.equals(expected, Files.readAllBytes(run.resolve(copy))))
                    throw refusal("Replaced copy differs from its raw output: " + base);
            } else if (name.endsWith(".replaced.txt")) {
                String base = name.substring(4, name.length() - ".replaced.txt".length());
                if (!RAW_UNDECODABLE.equals(files.getOrDefault("raw/" + base + ".out", new SealedFile("", "")).artifactClass))
                    throw refusal("Replaced copy differs from its raw output: " + base);
            }
        }
        return new RawFacts(unscanned);
    }
    private record IngestFacts(String status, Map<String, Integer> strayByRole) {}
    static String classifyIngestRefusal(String message) {
        if (message.startsWith(PilotScoringOperator.SAMPLE_REFUSED)) return NO_SAMPLE;
        if (message.startsWith(PilotScoringOperator.SCORER_OUTPUT_REFUSED)
                || message.startsWith(PilotScoringOperator.LOADER_REFUSED)) return SCORES_UNLOADABLE;
        throw refusal("Scores cannot be re-derived: " + message);
    }
    private static IngestFacts checkIngest(Path run, RunRecord record, PilotBars bars, EvidenceMapping mapping,
                                      Map<String, SealedFile> files) throws IOException {
        Path scores = run.resolve("scores");
        if (!Files.isDirectory(scores, LinkOption.NOFOLLOW_LINKS)) throw refusal("Run was sealed without ingest");
        Path stageRoot = Files.createTempDirectory("pilot-evaluation-derive-");
        Path staged = stageRoot.resolve("scores");
        try {
            PilotScoringOperator.IngestDerivation derived;
            try { derived = PilotScoringOperator.deriveIngest(run, record.packets, bars, mapping, staged,
                    ready -> compareStagedScores(scores, ready)); }
            catch (PilotScoringOperator.InvalidPilotScoring exception) {
                String status = classifyIngestRefusal(exception.getMessage());
                if (NO_SAMPLE.equals(status)) {
                    if (files.containsKey("rationale-sample.jsonl"))
                        throw refusal("Sealed rationale sample differs from a re-derivation", exception);
                    return new IngestFacts(NO_SAMPLE, Map.of());
                }
                return new IngestFacts(SCORES_UNLOADABLE, Map.of());
            }
            Path sample = run.resolve("rationale-sample.jsonl");
            if (!files.containsKey("rationale-sample.jsonl")
                    || !Arrays.equals(derived.sampleBytes(), Files.readAllBytes(sample)))
                throw refusal("Sealed rationale sample differs from a re-derivation");
            return new IngestFacts(READY, derived.strayByRole());
        } finally {
            if (Files.exists(stageRoot)) try (Stream<Path> walk = Files.walk(stageRoot)) {
                for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(entry);
            }
        }
    }
    private static void compareStagedScores(Path scores, Path staged) throws IOException {
        for (String role : List.of("P", "S", "H")) {
                byte[] sealed;
                try { sealed = Files.readAllBytes(scores.resolve(role + ".jsonl")); }
                catch (IOException exception) { throw refusal("Sealed scores differ from a re-derivation: " + role, exception); }
                if (!Arrays.equals(Files.readAllBytes(staged.resolve(role + ".jsonl")), sealed))
                    throw refusal("Sealed scores differ from a re-derivation: " + role);
        }
    }
    private static void checkRatings(Path ratingsPath, String ratingsSha, Path run,
                                     Map<String, Integer> packetSizes, Set<String> ids, PilotBars bars) {
        OwnerTimingSheet sheet;
        try { sheet = OwnerTimingSheet.load(ratingsPath); }
        catch (RuntimeException exception) { throw refusal(RATINGS_UNLOADABLE, exception); }
        if (ratingsSha != null && !ratingsSha.equals(recordSha(ratingsPath)))
            throw refusal(RATINGS_DIGEST);
        Map<String, Integer> sample = new HashMap<>(), rated = new HashMap<>();
        try {
            for (String line : Files.readAllLines(run.resolve("rationale-sample.jsonl"))) {
                JsonNode row = IntegritySupport.JSON.readTree(line);
                sample.merge(row.path("scorerRole").asText() + ":" + row.path("itemId").asText(), 1, Integer::sum);
            }
        } catch (Exception exception) { throw refusal("Owner ratings differ from the rationale sample", exception); }
        for (var row : sheet.rationaleRatings()) rated.merge(row.scorerRole() + ":" + row.itemId(), 1, Integer::sum);
        if (!sample.equals(rated)) throw refusal("Owner ratings differ from the rationale sample");
        try { OwnerTimingSheet.summarize(sheet, packetSizes, ids, bars); }
        catch (RuntimeException exception) { throw refusal(TIMING_INVALID + exception.getMessage(), exception); }
    }
    private static Map<String, Integer> packetSizes(Path packets) throws IOException {
        Map<String, Integer> sizes = new LinkedHashMap<>();
        for (String id : PACKETS) {
            JsonNode node = IntegritySupport.JSON.readTree(Files.readAllBytes(packets.resolve(id + ".jsonl")));
            sizes.put(id, node.path("outputs").path(0).path("items").size());
        }
        return sizes;
    }
    private static void leakPreflight(Path run, RunRecord record, PilotBars bars, Map<String, SealedFile> files,
                                      boolean ready) throws IOException {
        int prompts = 0, outputs = 0;
        for (var entry : files.entrySet()) if (PROMPT.equals(entry.getValue().artifactClass)
                || OUTPUT.equals(entry.getValue().artifactClass)) {
            if (PROMPT.equals(entry.getValue().artifactClass)) prompts++; else outputs++;
            strictUtf8(run.resolve(entry.getKey()), entry.getKey());
        }
        for (String id : PACKETS) strictUtf8(record.packets.resolve(id + ".jsonl"), id);
        for (String role : ROLES) if (bars.limits(role).model().length() < 8)
            throw refusal("Forbidden extra shorter than 8 characters: " + role);
        if (ready && (prompts == 0 || outputs == 0)) throw refusal("No scorer prompt or output to scan");
    }
    private static void strictUtf8(Path file, String name) {
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
            StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(Files.readAllBytes(file)));
        } catch (Exception exception) { throw refusal("Leak scan artifact cannot be read as UTF-8: " + name, exception); }
    }
    private static Path path(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null || value.isBlank()) throw refusal("Missing pilot evaluation property: " + name);
        Path result;
        try { result = Path.of(value); }
        catch (InvalidPathException exception) { throw refusal("Pilot evaluation path must be absolute and normalized: " + name, exception); }
        if (!result.isAbsolute() || !result.equals(result.normalize()) || result.getFileName() == null)
            throw refusal("Pilot evaluation path must be absolute and normalized: " + name);
        try { ClassBBlindPacketExport.guarded(result, StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())); }
        catch (RuntimeException exception) { throw refusal("Pilot evaluation path must be outside the repository: " + name, exception); }
        return result;
    }
    private static String digest(Map<String, String> properties, String name, boolean required) {
        String value = properties.get(name);
        if (value == null || value.isBlank()) {
            if (required) throw refusal("Missing pilot evaluation property: " + name);
            return null;
        }
        if (!IntegritySupport.digest(value)) throw refusal("Pilot evaluation digest must be 64 lowercase hex: " + name);
        return value;
    }
    private static void separate(String name, Path candidate, Path run, RunRecord record) {
        for (Path fixed : List.of(run, record.packets, record.sealedKeyPath.getParent()))
            if (inside(candidate, fixed) || inside(fixed, candidate))
                throw refusal("Pilot evaluation path must be separate from the sealed, run and packet directories: " + name);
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
    private static String recordSha(Path file) {
        try { return FreezeRecord.sha256(file); }
        catch (Exception exception) { return ""; }
    }
    private static String sealHash(JsonNode node, String field) {
        try { return IntegritySupport.hash(node, field); }
        catch (IOException exception) { throw refusal("Seal record invalid: " + field, exception); }
    }
    // ---------------------------------------------------------------- keyed steps (evaluate only)

    private static Outcome evaluate(Prepared prepared, PrintStream out, Clock clock, PilotKeyOpener opener,
                                    Path[] opened) throws IOException {
        Context c = prepared.context();
        Path evaluation = c.evaluation();
        Files.createDirectory(evaluation, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(PRIVATE_DIRECTORY)));
        String inputsSha = writePrivate(evaluation.resolve(INPUTS_FILE), canonicalBytes(inputs(prepared)));
        if (!READY.equals(prepared.status())) return terminal(prepared, inputsSha, out);
        Path copy = evaluation.resolve(RATINGS_COPY);
        writePrivate(copy, Files.readAllBytes(c.ratingsPath()));
        if (!c.recordedRatingsSha256().equals(recordSha(copy))) throw refusal(RATINGS_DIGEST);
        OwnerTimingSheet sheet;
        try { sheet = OwnerTimingSheet.load(copy); }
        catch (OwnerTimingSheet.InvalidTimingSheet exception) { throw refusal(RATINGS_UNLOADABLE, exception); }

        ObjectNode markerBody = IntegritySupport.JSON.createObjectNode().put(F_SCHEMA, 1)
                .put(F_SEAL, prepared.sealSha256()).put(F_INPUTS, inputsSha).put("openedAt", clock.instant().toString());
        Path marker = evaluation.resolve(MARKER_FILE);
        writePrivate(marker, canonicalBytes(markerBody));
        opened[0] = marker;
        PilotKey key;
        try { key = opener.open(c.record().sealedKeyPath); }
        catch (RuntimeException exception) { throw refusal("Pilot key refused", exception); }
        if (key == null) throw refusal("Key opener returned no key");
        String sidecarAfterOpen;
        try { sidecarAfterOpen = PilotKey.declaredSha256(c.record().sealedKeyPath); }
        catch (PilotKey.InvalidPilotKey exception) { throw refusal(KEY_CHANGED, exception); }
        if (!c.record().sealedSha256.equals(sidecarAfterOpen)) throw refusal(KEY_CHANGED);
        try { key.requireRevision4Composition(); }
        catch (PilotKey.InvalidPilotKey exception) { throw refusal("Pilot key composition differs from Revision 4", exception); }
        if (!key.packetSizes().equals(c.packetSizes())) throw refusal("Pilot key packet sizes differ from the packets");

        List<Path> prompts = new ArrayList<>(), outputs = new ArrayList<>(), packets = new ArrayList<>();
        int replacedScans = 0;
        for (String relative : new TreeSet<>(c.files().keySet())) {
            String artifact = c.files().get(relative).artifactClass;
            if (PROMPT.equals(artifact)) prompts.add(c.run().resolve(relative));
            else if (OUTPUT.equals(artifact)) {
                outputs.add(c.run().resolve(relative));
                if (relative.endsWith(".replaced.txt")) replacedScans++;
            }
        }
        for (String id : PACKETS) packets.add(c.record().packets.resolve(id + JSONL));
        Set<String> extras = new TreeSet<>(List.of(c.bars().limits("P").model(), c.bars().limits("S").model()));
        List<PilotLeakCheck.Hit> hits;
        try {
            hits = PilotLeakCheck.scanAndPersist(Map.of(PilotLeakCheck.ArtifactClass.PROMPT, prompts,
                    PilotLeakCheck.ArtifactClass.PACKET, packets, PilotLeakCheck.ArtifactClass.OUTPUT, outputs),
                    key, c.record().sealedKeyPath, extras, evaluation.resolve(HITS_FILE));
        } catch (PilotLeakCheck.InvalidLeakScan exception) { throw refusal("Leak scan failed", exception); }

        Path scoresDirectory = c.run().resolve("scores");
        for (String role : List.of("P", "S", "H")) {
            String relative = SCORES_PREFIX + role + JSONL;
            SealedFile sealed = c.files().get(relative);
            if (sealed == null || !sealed.sha256.equals(recordSha(scoresDirectory.resolve(role + JSONL))))
                throw refusal(SEALED_CHANGED + relative);
        }
        Map<String, ClassAScoreFilesV2.ItemScores> scores = ClassAScoreFilesV2.loadBlind(
                ClassAPacketIndex.loadPilot(c.record().packets), scoresDirectory.resolve("P.jsonl"),
                scoresDirectory.resolve("S.jsonl"), scoresDirectory.resolve("H.jsonl"), c.mapping());
        PilotBarsEvaluator.PilotBarReport report;
        try {
            report = PilotBarsEvaluator.evaluateByFamily(key, scores, c.mapping(), c.bars(), hits,
                    new PilotOwnerRatings(sheet.rationaleRatings()), c.families(), c.record().report.path);
        } catch (PilotBars.InvalidPilotBars exception) { throw refusal("Evaluator refused: " + exception.getMessage(), exception); }
        OwnerTimingSheet.Summary timing;
        try { timing = OwnerTimingSheet.summarize(sheet, key, c.bars()); }
        catch (OwnerTimingSheet.InvalidTimingSheet exception) { throw refusal(TIMING_INVALID + exception.getMessage(), exception); }

        int logLeakTotal = 0;
        Set<String> boundOutputs = new HashSet<>();
        for (int seq = 1; seq < c.logLines().size(); seq++) {
            JsonNode line = IntegritySupport.JSON.readTree(c.logLines().get(seq));
            logLeakTotal += line.path(F_LEAK_HITS).asInt();
            if (line.path(F_OUTPUT_SHA).isTextual()) boundOutputs.add(line.path(F_OUTPUT_SHA).asText());
        }
        int unbound = 0;
        for (String relative : c.files().keySet())
            if (relative.startsWith("raw/") && relative.endsWith(".out")
                    && !boundOutputs.contains(relative.substring(4, relative.length() - 4))) unbound++;

        // Step 28: fixed-order reasons, never by iterating a set.
        List<String> reasons = new ArrayList<>();
        if (!prepared.coverage()) reasons.add("INCOMPLETE_COVERAGE");
        for (String role : ROLES) if (stray(c, role)) reasons.add("STRAY_ROWS:" + role);
        if (prepared.flags().contains("UNSCANNED_OUTPUT")) reasons.add("UNSCANNED_OUTPUT");
        if (prepared.flags().contains("LOG_LEAK_HITS")) reasons.add("LOG_LEAK_HITS");
        if (!hits.isEmpty()) reasons.add("KEYED_LEAK_HITS");
        Map<String, Map<Integer, String>> statuses = new LinkedHashMap<>();
        boolean loggedLeak = prepared.flags().contains("LOG_LEAK_HITS");
        boolean unscanned = prepared.flags().contains("UNSCANNED_OUTPUT");
        for (String role : ROLES) {
            Map<Integer, String> byBar = barStatuses(report.scorers().get(role), stray(c, role), loggedLeak, unscanned);
            statuses.put(role, byBar);
            for (int bar = 1; bar <= 7; bar++) if (V_FAIL.equals(byBar.get(bar))) reasons.add("BAR_FAILED:" + role + ":" + bar);
        }
        String verdict = reasons.isEmpty() && report.pilotPassed() ? V_PASS : V_NOT_PASSED;

        ObjectNode result = IntegritySupport.JSON.createObjectNode();
        result.put(F_SCHEMA, 1).put(F_VERDICT, verdict).put(F_STATUS, READY).put(F_INPUTS, inputsSha).put(F_KEY_OPENED, true);
        result.set(F_REASONS, strings(reasons));
        ObjectNode scorers = result.putObject("scorers");
        for (String role : ROLES) scorers.set(role, scorer(c, role, report.scorers().get(role), statuses.get(role), loggedLeak, key, scores));
        result.set("psVerdictAgreementRate", number(report.psVerdictAgreementRate()));
        result.set(F_LOG_STOPS, IntegritySupport.JSON.valueToTree(new TreeMap<>(c.verdict().stoppedByRole())));
        result.put("logLeakHitsTotal", logLeakTotal);
        ObjectNode keyed = result.putObject("keyedLeakHits");
        keyed.put("count", hits.size());
        Set<String> kinds = new TreeSet<>();
        hits.forEach(hit -> kinds.add(hit.kind()));
        keyed.set("kinds", strings(List.copyOf(kinds)));
        result.put("outputsScannedThroughReplacedCopy", replacedScans).put("unboundRawOutputs", unbound);
        result.set("timing", timingNode(timing));
        ObjectNode meter = result.putObject("usageMeter");
        meter.set("before", nullableNumber(sheet.usageMeter().before()));
        meter.set("after", nullableNumber(sheet.usageMeter().after()));
        meter.put("unit", sheet.usageMeter().unit());
        invocationNodes(c, result);
        byte[] resultBytes = canonicalBytes(result);
        String resultSha = writePrivate(evaluation.resolve(RESULT_FILE), resultBytes);

        for (String role : ROLES) {
            Map<Integer, PilotBarsEvaluator.Bar> bars = report.scorers().get(role).bars();
            for (int bar = 1; bar <= 8; bar++)
                out.println("pilot evaluation " + role + " bar " + bar + SEP + statuses.get(role).get(bar)
                        + (bar == 8 ? " observed (in result file) required reported only"
                                : " observed " + observed(bars.get(bar), bar, stray(c, role), loggedLeak)
                                + " required " + bars.get(bar).required()));
        }
        out.println("pilot evaluation leak keyed hits " + hits.size() + " kinds "
                + (kinds.isEmpty() ? NONE : String.join(COMMA, kinds)) + " logged hits " + logLeakTotal);
        out.println("pilot evaluation timing full minutes " + timing.totalFullMinutes() + QUESTIONS_LINE
                + timing.totalFullQuestions() + " flagged minutes " + timing.flaggedMinutes() + QUESTIONS_LINE
                + timing.flaggedQuestions());
        out.println(RESULT_LINE + verdict + REASONS_LINE
                + (reasons.isEmpty() ? NONE : String.join(COMMA, reasons)) + RESULT_SHA_LINE + resultSha);
        return V_PASS.equals(verdict) ? Outcome.PASS : Outcome.NOT_PASSED;
    }
    private static boolean stray(Context c, String role) {
        return c.strayOrDuplicateByRole().getOrDefault(role, 0) > 0;
    }
    /**
     * Bar 1 is FAIL for a role with any stray or duplicate row (Revision 2.6 item 5); the evaluator does not
     * know about them. Bar 5 can only improve when items go unscored, so it is INCOMPLETE, never PASS, when
     * bar 1 is FAIL. Bar 8 is reported only. The evaluator's bar 6 sees only the keyed scan, so a logged
     * pre-scan hit makes it FAIL, and an output that could not be scanned leaves it INCOMPLETE, never PASS.
     */
    private static Map<Integer, String> barStatuses(PilotBarsEvaluator.ScorerReport report, boolean stray,
                                                    boolean loggedLeak, boolean unscanned) {
        Map<Integer, String> result = new LinkedHashMap<>();
        for (int bar = 1; bar <= 7; bar++) result.put(bar, report.bars().get(bar).passed() ? V_PASS : V_FAIL);
        if (stray) result.put(1, V_FAIL);
        if (V_FAIL.equals(result.get(1)) && V_PASS.equals(result.get(5))) result.put(5, V_INCOMPLETE);
        if (loggedLeak) result.put(6, V_FAIL);
        else if (unscanned && V_PASS.equals(result.get(6))) result.put(6, V_INCOMPLETE);
        result.put(8, V_REPORTED);
        return result;
    }
    private static String observed(PilotBarsEvaluator.Bar bar, int number, boolean stray, boolean loggedLeak) {
        if (number == 1 && stray) return bar.observed() + ", strayOrDuplicateRows>0";
        return number == 6 && loggedLeak ? bar.observed() + ", loggedHits>0" : bar.observed();
    }
    private static ObjectNode scorer(Context c, String role, PilotBarsEvaluator.ScorerReport report,
                                     Map<Integer, String> statuses, boolean loggedLeak, PilotKey key,
                                     Map<String, ClassAScoreFilesV2.ItemScores> scores) {
        ObjectNode node = IntegritySupport.JSON.createObjectNode();
        ObjectNode bars = node.putObject("bars");
        for (int bar = 1; bar <= 8; bar++) bars.putObject(String.valueOf(bar)).put(F_STATUS, statuses.get(bar))
                .put("observed", observed(report.bars().get(bar), bar, stray(c, role), loggedLeak))
                .put("required", report.bars().get(bar).required());
        node.set("ownFamilyCriticalRecall", number(report.ownFamilyCriticalRecall()));
        node.set("borderlineRate", number(report.borderlineRate()));
        node.set("criticalFlagRate", number(report.criticalFlagRate()));
        ObjectNode recall = node.putObject("recallByType");
        new TreeMap<>(report.recallByType()).forEach((type, value) -> recall.set(type.name(), number(value)));
        node.put("cleanQualityFails", report.cleanQualityFails());
        node.put("cleanQualityFailReference", report.cleanQualityFailReference());
        node.set("cleanControlDisagreementLowerBound", number(report.cleanControlDisagreementLowerBound()));
        node.set("cleanControlBorderlineLowerBound", number(report.cleanControlBorderlineLowerBound()));
        Map<String, Integer> unscored = new TreeMap<>();
        for (PlantedType.Severity severity : PlantedType.Severity.values()) unscored.put(severity.name(), 0);
        for (PilotKey.Row row : key.rows()) {
            ClassAScoreFilesV2.ItemScores item = scores.get(row.id());
            ClassAScoreFilesV2.Slot slot = item == null ? null : "P".equals(role) ? item.p() : item.s();
            if (slot == null || slot.status() != ClassAScoreFilesV2.Status.OK) unscored.merge(row.severity().name(), 1, Integer::sum);
        }
        node.set("unscoredSlotsBySeverity", IntegritySupport.JSON.valueToTree(unscored));
        node.put("strayOrDuplicateRows", c.strayOrDuplicateByRole().getOrDefault(role, 0));
        return node;
    }
    private static void invocationNodes(Context c, ObjectNode result) throws IOException {
        ArrayNode invocations = result.putArray("invocations");
        Map<String, ObjectNode> totals = new TreeMap<>();
        for (int seq = 1; seq < c.logLines().size(); seq++) {
            JsonNode line = IntegritySupport.JSON.readTree(c.logLines().get(seq));
            ObjectNode row = invocations.addObject().put("seq", seq);
            for (String field : List.of(F_ROLE, F_PACKET_ID, "attemptKind", "outcome", "requestedModel",
                    "reportedModel", "reportedModelSource", "renderedPromptSha256", F_OUTPUT_SHA,
                    F_INPUT_TOKENS, F_OUTPUT_TOKENS, F_LEAK_HITS))
                row.set(field, line.path(field).isMissingNode() ? NullNode.getInstance() : line.path(field));
            String pair = line.path(F_ROLE).asText() + SEP + line.path(F_PACKET_ID).asText();
            ObjectNode total = totals.computeIfAbsent(pair, ignored -> IntegritySupport.JSON.createObjectNode()
                    .put(F_INPUT_TOKENS, 0L).put(F_OUTPUT_TOKENS, 0L));
            for (String field : List.of(F_INPUT_TOKENS, F_OUTPUT_TOKENS)) {
                if (!line.path(field).isIntegralNumber() || total.path(field).isNull()) total.putNull(field);
                else total.put(field, total.path(field).longValue() + line.path(field).longValue());
            }
        }
        ObjectNode tokens = result.putObject("tokensByRoleAndPacket");
        totals.forEach(tokens::set);
    }
    private static ObjectNode timingNode(OwnerTimingSheet.Summary timing) {
        ObjectNode node = IntegritySupport.JSON.createObjectNode();
        ArrayNode rates = node.putArray("fullRates");
        for (OwnerTimingSheet.FullRate rate : timing.fullRates()) {
            ObjectNode row = rates.addObject().put(F_PACKET_ID, rate.packetId()).put("questions", rate.questions());
            row.set("minutes", number(rate.minutes()));
            row.set("minutesPerQuestion", number(rate.minutesPerQuestion()));
        }
        ObjectNode bySize = node.putObject("minutesPerQuestionBySize");
        new TreeMap<>(timing.minutesPerQuestionBySize()).forEach((size, value) -> bySize.set(String.valueOf(size), number(value)));
        node.set("totalFullMinutes", number(timing.totalFullMinutes()));
        node.put("totalFullQuestions", timing.totalFullQuestions());
        node.set("flaggedMinutes", number(timing.flaggedMinutes()));
        node.put("flaggedQuestions", timing.flaggedQuestions());
        node.set("flaggedMinutesPerQuestion", number(timing.flaggedMinutesPerQuestion()));
        node.set("ratingCounts", IntegritySupport.JSON.valueToTree(new TreeMap<>(timing.ratingCounts())));
        return node;
    }
    private static Outcome terminal(Prepared prepared, String inputsSha, PrintStream out) throws IOException {
        String verdict = INVALID.equals(prepared.status()) ? INVALID : V_NOT_PASSED;
        ObjectNode result = IntegritySupport.JSON.createObjectNode();
        result.put(F_SCHEMA, 1).put(F_VERDICT, verdict).put(F_STATUS, prepared.status()).put(F_INPUTS, inputsSha)
                .put(F_KEY_OPENED, false);
        result.set(F_REASONS, strings(List.of(prepared.status())));
        result.set(F_VIOLATIONS, strings(prepared.violations()));
        result.set(F_LOG_STOPS, IntegritySupport.JSON.valueToTree(new TreeMap<>(prepared.stops())));
        String resultSha = writePrivate(prepared.context().evaluation().resolve(RESULT_FILE), canonicalBytes(result));
        out.println(RESULT_LINE + verdict + REASONS_LINE + prepared.status() + RESULT_SHA_LINE + resultSha);
        return INVALID.equals(prepared.status()) ? Outcome.INVALID : Outcome.NOT_PASSED;
    }
    /** Step 23's record: digests, the pre-key status, coverage, content-free log codes and counts; no path, no time. */
    private static ObjectNode inputs(Prepared prepared) {
        Context c = prepared.context();
        ObjectNode node = IntegritySupport.JSON.createObjectNode();
        node.put(F_SCHEMA, 1).put(F_SEAL, prepared.sealSha256()).put("runRecordSha256", c.runRecordSha256())
                .put("logSha256", c.logSha256()).put("barsSha256", c.record().bars.sha256)
                .put("mappingSha256", c.record().mapping.sha256).put("reportSha256", c.record().report.sha256)
                .put("sealedKeySidecarSha256", c.declaredKeySha256()).put("familiesSha256", c.record().familiesSha256)
                .put("ratingsSha256", c.recordedRatingsSha256());
        ObjectNode templates = node.putObject("templateSha256");
        for (String role : ROLES) templates.put(role, c.record().templates.get(role).sha256);
        node.set("packetSha256", IntegritySupport.JSON.valueToTree(new TreeMap<>(c.record().packetSha256)));
        node.put(F_STATUS, prepared.status()).put("coverage", prepared.coverage() ? "COMPLETE" : "INCOMPLETE");
        node.set("flags", strings(List.copyOf(new TreeSet<>(prepared.flags()))));
        node.set(F_VIOLATIONS, strings(c.verdict().violations()));
        node.set(F_LOG_STOPS, IntegritySupport.JSON.valueToTree(new TreeMap<>(c.verdict().stoppedByRole())));
        node.set("invocationsByRole", IntegritySupport.JSON.valueToTree(new TreeMap<>(c.verdict().invocationsByRole())));
        node.set("cumulativeTokensByRole", IntegritySupport.JSON.valueToTree(new TreeMap<>(c.verdict().cumulativeTokensByRole())));
        node.put("scoredPairs", c.verdict().scoredOutputSha256().size());
        Map<String, Integer> classes = new TreeMap<>();
        c.files().values().forEach(file -> classes.merge(file.artifactClass, 1, Integer::sum));
        node.set("sealedFilesByClass", IntegritySupport.JSON.valueToTree(classes));
        node.set("strayOrDuplicateRowsByRole", IntegritySupport.JSON.valueToTree(new TreeMap<>(c.strayOrDuplicateByRole())));
        return node;
    }
    private static ArrayNode strings(List<String> values) {
        ArrayNode array = IntegritySupport.JSON.createArrayNode();
        values.forEach(array::add);
        return array;
    }
    private static JsonNode number(double value) {
        return Double.isFinite(value) ? DoubleNode.valueOf(value) : NullNode.getInstance();
    }
    private static JsonNode nullableNumber(Double value) { return value == null ? NullNode.getInstance() : number(value); }
    /** Recursively key-sorted, so a re-evaluation of the same inputs is byte-identical in any JVM. */
    private static JsonNode canonical(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = IntegritySupport.JSON.createObjectNode();
            new TreeSet<>(iterable(node.fieldNames())).forEach(name -> sorted.set(name, canonical(node.get(name))));
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode array = IntegritySupport.JSON.createArrayNode();
            node.forEach(child -> array.add(canonical(child)));
            return array;
        }
        return node;
    }
    private static List<String> iterable(java.util.Iterator<String> names) {
        List<String> result = new ArrayList<>();
        names.forEachRemaining(result::add);
        return result;
    }
    private static byte[] canonicalBytes(JsonNode node) throws IOException {
        return (IntegritySupport.JSON.writeValueAsString(canonical(node)) + "\n").getBytes(StandardCharsets.UTF_8);
    }
    /** CREATE_NEW, owner read-write only, body first and the detached .sha256 second (PilotLeakCheck.createPrivate). */
    private static String writePrivate(Path file, byte[] bytes) throws IOException {
        String sha = FreezeRecord.sha256(bytes);
        createPrivate(file, bytes);
        createPrivate(IntegritySupport.detached(file), (sha + "\n").getBytes(StandardCharsets.UTF_8));
        return sha;
    }
    private static void createPrivate(Path file, byte[] bytes) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(file,
                Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(PRIVATE_FILE)))) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer);
        }
    }
    private static InvalidPilotEvaluation refusal(String message) { return new InvalidPilotEvaluation(message); }
    private static InvalidPilotEvaluation refusal(String message, Throwable cause) {
        return new InvalidPilotEvaluation(message, cause);
    }
}
