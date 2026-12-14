package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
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
import java.util.stream.Stream;

/**
 * Key-free first half of the owner pilot evaluation driver. A check verifies the sealed run and
 * prepares a status without opening the pilot key. The pilot log and families are declarations,
 * not proof of which model ran or who authored a packet. A future keyed evaluation must still
 * gate on the scoring-time canary-format hits: the keyed scan has a different canary rule.
 * The key has no read audit; the eventual marker and injected opener can only attest to this
 * driver's own call. A renamed evaluation directory permits a second run, and an edited ratings
 * sheet with a new recorded digest cannot be detected after unblinding. The owner must record the
 * ratings digest before a single keyed evaluation. The quote validator accepts packet question
 * and explanation text as well as source text. Cross-role session disjointness is declared.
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
    private PilotEvaluationOperator() {}

    static Outcome run(Map<String, String> properties, PrintStream out, Clock clock, PilotKeyOpener opener) {
        String mode = properties.get("mode");
        if (!"preflight".equals(mode) && !"check".equals(mode)) throw new InvalidPilotEvaluation(UNKNOWN);
        try {
            if ("preflight".equals(mode)) return preflight(properties, out);
            Prepared prepared = prepare(properties);
            out.println("pilot evaluation check PASS: seal " + prepared.sealSha256 + " status " + prepared.status
                    + " coverage " + (prepared.coverage ? "COMPLETE" : "INCOMPLETE")
                    + " ratings " + (prepared.ratingsSha256 == null ? "not supplied" : prepared.ratingsSha256)
                    + (INVALID.equals(prepared.status) ? " violations " + prepared.violations
                            + " stops " + prepared.stops : ""));
            return Outcome.CHECKED;
        } catch (InvalidPilotEvaluation exception) { throw exception; }
        catch (Exception exception) { throw new InvalidPilotEvaluation("Pilot evaluation failed unexpectedly", exception); }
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
                            List<String> violations, Map<String, String> stops, Set<String> flags) {}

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
        Path run = path(properties, "run");
        Path ratingsPath = properties.containsKey("ratings") ? path(properties, "ratings") : null;
        String sealSha = digest(properties, "sealSha256", true);
        String barsSha = digest(properties, "barsSha256", true);
        String mappingSha = digest(properties, "mappingSha256", true);
        String ratingsSha = digest(properties, "ratingsSha256", false);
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
        Path evaluation = run.resolveSibling(run.getFileName() + ".evaluation");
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
        if (!recordSha(run.resolve("invocations.jsonl")).equals(sealHash(seal, "logSha256")))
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
        try { verdict = PilotInvocationLog.validate(run.resolve("invocations.jsonl"), bars, families, prompts,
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
        boolean coverage = verdict.scoredOutputSha256().size() == 12;
        Set<String> flags = new LinkedHashSet<>();
        if (!coverage) flags.add("INCOMPLETE_COVERAGE");
        if (raw.unscanned()) flags.add("UNSCANNED_OUTPUT");
        for (String role : ROLES) if (ingest.strayByRole().getOrDefault(role, 0) > 0) flags.add("STRAY_ROWS:" + role);
        List<String> logLines = Files.readAllLines(run.resolve("invocations.jsonl"));
        for (int seq = 1; seq < logLines.size(); seq++) {
            JsonNode line;
            try { line = IntegritySupport.JSON.readTree(logLines.get(seq)); }
            catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
                if (!verdict.valid()) continue;
                throw exception;
            }
            if (line.path("leakHits").asInt() > 0) { flags.add("LOG_LEAK_HITS"); break; }
        }
        return new Prepared(sealSha, status, coverage, ratingsPath == null ? null : recordSha(ratingsPath),
                verdict.violations(), verdict.stoppedByRole(), Set.copyOf(flags));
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
        List<String> lines = Files.readAllLines(run.resolve("invocations.jsonl"), StandardCharsets.UTF_8);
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
        catch (RuntimeException exception) { throw refusal("Cannot load owner ratings", exception); }
        if (ratingsSha != null && !ratingsSha.equals(recordSha(ratingsPath)))
            throw refusal("Owner ratings differ from the recorded digest");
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
        catch (RuntimeException exception) { throw refusal("Owner timing sheet invalid: " + exception.getMessage(), exception); }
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
    private static InvalidPilotEvaluation refusal(String message) { return new InvalidPilotEvaluation(message); }
    private static InvalidPilotEvaluation refusal(String message, Throwable cause) {
        return new InvalidPilotEvaluation(message, cause);
    }
}
