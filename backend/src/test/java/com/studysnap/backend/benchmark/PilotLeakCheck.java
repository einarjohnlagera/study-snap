package com.studysnap.backend.benchmark;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fail-closed blind-isolation scan over every prompt, packet and scorer output.
 *
 * <p>Needles split three ways: keyed (the exact CANARY value, which needs the loaded key), path-lexical
 * (KEY_PATH and KEY_NAME, lexical uses of the key path, which needs no mount) and key-free (every other
 * rule, including CANARY_FORMAT, the public canary format). {@link #scan} applies keyed, path-lexical and
 * key-free rules except CANARY_FORMAT; {@link #scanKeyFree} applies CANARY_FORMAT in place of CANARY.
 * Per artifact the hit order is: CANARY or CANARY_FORMAT, KEY_PATH, KEY_NAME, CONTENT_IDENTITY,
 * PLANTED_TYPE (PACKET only, plant-only names), PLANTED_FIELD, AUTHOR, BRAND, FORBIDDEN_EXTRA.
 * CANARY, KEY_PATH, KEY_NAME and FORBIDDEN_EXTRA match raw or normalized text as before; CONTENT_IDENTITY
 * matches the raw body or its NFKC, format-character-stripped form (BlindLeakRules' own normalization);
 * the token rules match the raw body only.
 */
final class PilotLeakCheck {
    enum ArtifactClass { PROMPT, PACKET, OUTPUT }
    record Hit(Path path, ArtifactClass artifactClass, String kind, String evidence) {}
    record BodyHit(String kind, String evidence) {}
    static final class InvalidLeakScan extends RuntimeException {
        InvalidLeakScan(String message) { super(message); }
        InvalidLeakScan(String message, Throwable cause) { super(message, cause); }
    }
    static final class LeakDetected extends RuntimeException {
        private final transient List<Hit> hits;
        LeakDetected(List<Hit> hits) {
            super("Pilot leak hits: " + hits.size());
            this.hits = List.copyOf(hits);
        }
        List<Hit> hits() { return hits; }
    }

    private static final String CONTENT_IDENTITY = "CONTENT_IDENTITY";
    private static final String CANARY = "CANARY";
    private static final String CANARY_FORMAT = "CANARY_FORMAT";
    private static final String KEY_PATH = "KEY_PATH";
    private static final String KEY_NAME = "KEY_NAME";
    private static final String PLANTED_TYPE = "PLANTED_TYPE";
    private static final String PLANTED_FIELD = "PLANTED_FIELD";
    private static final String AUTHOR = "AUTHOR";
    private static final String BRAND = "BRAND";
    private static final String FORBIDDEN_EXTRA = "FORBIDDEN_EXTRA";
    private static final int EVIDENCE_LIMIT = 64;

    /** R1, pilot only: word-bounded, case-insensitive model and vendor brands. Defined once; the exporter uses it. */
    static final Pattern BRAND_RULE = Pattern.compile("(?i)\\b(?:claude|anthropic|openai|codex|gemini|chatgpt|gpt)\\b");
    /** Planted-field key forms and bare camel tokens, case-sensitive; bare prose "planted" passes. */
    static final Pattern PLANTED_FIELD_RULE = Pattern.compile(
            "\"(?:planted|plantedType|authoringFamily|rootCauseInput)\"\\s*:"
            + "|\\b(?:plantedType|authoringFamily|rootCauseInput)\\b");
    /** The public canary format (PilotKey, PilotPacketExport); key-free. */
    static final Pattern CANARY_FORMAT_RULE = Pattern.compile("CANARY-[A-Z0-9]{16}");
    /** PlantedType names the scorer schema itself requires (QualityScoreFiles.TYPES, ambiguityClass, CLEAN). */
    private static final Set<PlantedType> SCORER_VOCABULARY = EnumSet.of(PlantedType.WRONG_KEY,
            PlantedType.EXPLANATION_CONTRADICTS_KEY, PlantedType.SECOND_DEFENSIBLE_ANSWER,
            PlantedType.MINOR_WORDING, PlantedType.CLEAN);
    private static final List<String> AUTHOR_TOKENS = authorTokens();
    private static final List<String> PLANT_ONLY_TYPES = plantOnlyTypes();
    private static final Map<String, Pattern> TOKEN_PATTERNS = tokenPatterns();

    private PilotLeakCheck() {}

    private static List<String> authorTokens() {
        List<String> tokens = new ArrayList<>();
        for (ModelFamily author : ModelFamily.values()) tokens.add(author.name());
        tokens.add("CODEX");
        tokens.add("CLAUDE_OR_OWNER");
        return List.copyOf(tokens);
    }
    private static List<String> plantOnlyTypes() {
        return Arrays.stream(PlantedType.values()).filter(type -> !SCORER_VOCABULARY.contains(type))
                .map(Enum::name).toList();
    }
    private static Map<String, Pattern> tokenPatterns() {
        Map<String, Pattern> patterns = new java.util.HashMap<>();
        for (String token : AUTHOR_TOKENS) patterns.put(token, token(token));
        for (String token : PLANT_ONLY_TYPES) patterns.put(token, token(token));
        return Map.copyOf(patterns);
    }
    private static Pattern token(String name) {
        return Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(name) + "(?![A-Za-z0-9])");
    }
    static List<String> plantOnlyTypeNames() { return PLANT_ONLY_TYPES; }

    static List<Hit> scan(Map<ArtifactClass, List<Path>> artifacts, PilotKey key, Path keyPath,
                          Set<String> forbiddenExtras) {
        if (key == null || keyPath == null) throw new InvalidLeakScan("Leak scan inputs required");
        return core(artifacts, key.canary(), keyPath, forbiddenExtras, false);
    }

    /**
     * Scoring-time pre-scan. It is NOT given the canary VALUE: it detects the canary FORMAT and, when
     * given the sealed-key path, the path and file name. It is a best-effort early signal, never evidence
     * of blind isolation; the authoritative bar 6 decision is {@link #scanAndPersist} at evaluation.
     * OUTPUT may be empty (an ERROR invocation has no raw output); the OUTPUT paths must be the raw bytes
     * the invocation log's outputSha256 binds, not a tool envelope. Pass the same forbiddenExtras the
     * evaluation will pass, or Set.of(), in which case forbidden extras are not detected here.
     */
    static List<Hit> scanKeyFree(Map<ArtifactClass, List<Path>> artifacts, Path keyPathOrNull,
                                 Set<String> forbiddenExtras) {
        return core(artifacts, null, keyPathOrNull, forbiddenExtras, true);
    }

    /**
     * The bar 6 path: runs exactly {@link #scan}, writes one JSON line per hit to {@code hitsFile}
     * (zero lines when clean) and its detached .sha256 LAST, then returns the hits without throwing.
     * The driver chooses {@code hitsFile}: a private path, outside the repository, on a volume mounted at
     * evaluation time; it is never derived from the key path. The hits file is key-class material (its
     * evidence can carry a canary or planted-type name, clipped to 64 characters); custody is the caller's.
     * The digest sidecar is the completion marker: a body without a matching sidecar is incomplete.
     * Any refusal or write failure throws {@link InvalidLeakScan}; a retry must use a NEW path.
     */
    static List<Hit> scanAndPersist(Map<ArtifactClass, List<Path>> artifacts, PilotKey key, Path keyPath,
                                    Set<String> forbiddenExtras, Path hitsFile) {
        Path target = validateHitsFile(hitsFile, keyPath);
        List<Hit> hits = scan(artifacts, key, keyPath, forbiddenExtras);
        StringBuilder body = new StringBuilder();
        for (Hit hit : hits) {
            var row = IntegritySupport.JSON.createObjectNode();
            row.put("path", hit.path().toAbsolutePath().normalize().toString());
            row.put("artifactClass", hit.artifactClass().name());
            row.put("kind", hit.kind());
            row.put("evidence", clip(hit.evidence()));
            body.append(row).append('\n');
        }
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        byte[] digest = (FreezeRecord.sha256(bytes) + "\n").getBytes(StandardCharsets.UTF_8);
        Path sidecar = IntegritySupport.detached(target);
        boolean bodyCreated = false;
        try {
            createPrivate(target, bytes);
            bodyCreated = true;
            createPrivate(sidecar, digest);
            return hits;
        } catch (Exception exception) {
            if (bodyCreated) {
                try { Files.deleteIfExists(target); } catch (IOException ignored) { /* best effort */ }
            }
            throw new InvalidLeakScan("Cannot write leak hits file", exception);
        }
    }

    static void assertClean(Map<ArtifactClass, List<Path>> artifacts, PilotKey key, Path keyPath,
                            Set<String> forbiddenExtras) {
        List<Hit> hits = scan(artifacts, key, keyPath, forbiddenExtras);
        if (!hits.isEmpty()) throw new LeakDetected(hits);
    }

    /**
     * The key-free body rules, in scan order: CONTENT_IDENTITY, PLANTED_TYPE (PACKET only), PLANTED_FIELD,
     * AUTHOR, BRAND. Shared with PilotPacketExport so the rule text exists once.
     */
    static List<BodyHit> bodyRuleHits(String body, ArtifactClass type) {
        List<BodyHit> hits = new ArrayList<>();
        Matcher identity = BlindLeakRules.CONTENT_IDENTITY.matcher(body);
        Matcher normalizedIdentity = BlindLeakRules.CONTENT_IDENTITY.matcher(identityNormalize(body));
        if (identity.find()) hits.add(new BodyHit(CONTENT_IDENTITY, identity.group()));
        else if (normalizedIdentity.find()) hits.add(new BodyHit(CONTENT_IDENTITY, normalizedIdentity.group()));
        if (type == ArtifactClass.PACKET) tokens(body, PLANT_ONLY_TYPES, PLANTED_TYPE, hits);
        Matcher field = PLANTED_FIELD_RULE.matcher(body);
        if (field.find()) hits.add(new BodyHit(PLANTED_FIELD, field.group()));
        tokens(body, AUTHOR_TOKENS, AUTHOR, hits);
        Matcher brand = BRAND_RULE.matcher(body);
        if (brand.find()) hits.add(new BodyHit(BRAND, brand.group()));
        return List.copyOf(hits);
    }

    private static List<Hit> core(Map<ArtifactClass, List<Path>> artifacts, String canaryOrNull, Path keyPathOrNull,
                                  Set<String> forbiddenExtras, boolean outputMayBeEmpty) {
        if (artifacts == null || forbiddenExtras == null
                || keyPathOrNull != null && keyPathOrNull.getFileName() == null)
            throw new InvalidLeakScan("Leak scan inputs required");
        for (ArtifactClass type : ArtifactClass.values())
            if (!artifacts.containsKey(type) || artifacts.get(type) == null
                    || artifacts.get(type).isEmpty() && !(outputMayBeEmpty && type == ArtifactClass.OUTPUT))
                throw new InvalidLeakScan("Missing or empty artifact class " + type);
        for (String extra : forbiddenExtras)
            if (extra == null || extra.length() < 8)
                throw new InvalidLeakScan("Forbidden extra shorter than 8 characters");
        List<Hit> hits = new ArrayList<>();
        for (ArtifactClass type : ArtifactClass.values()) for (Path path : artifacts.get(type)) {
            try {
                if (path == null || !Files.isRegularFile(path) || !Files.isReadable(path))
                    throw new InvalidLeakScan("Unreadable artifact " + path);
                String body = Files.readString(path);
                String normalized = normalize(body);
                if (canaryOrNull != null) literal(path, type, CANARY, canaryOrNull, body, normalized, hits);
                else {
                    Matcher format = CANARY_FORMAT_RULE.matcher(body);
                    if (format.find()) hits.add(new Hit(path, type, CANARY_FORMAT, format.group()));
                }
                if (keyPathOrNull != null) {
                    literal(path, type, KEY_PATH, keyPathOrNull.toAbsolutePath().normalize().toString(),
                            body, normalized, hits);
                    literal(path, type, KEY_NAME, keyPathOrNull.getFileName().toString(), body, normalized, hits);
                }
                for (BodyHit hit : bodyRuleHits(body, type)) hits.add(new Hit(path, type, hit.kind(), hit.evidence()));
                for (String extra : forbiddenExtras) literal(path, type, FORBIDDEN_EXTRA, extra, body, normalized, hits);
            } catch (InvalidLeakScan exception) {
                throw exception;
            } catch (Exception exception) {
                throw new InvalidLeakScan("Cannot read artifact " + path, exception);
            }
        }
        return List.copyOf(hits);
    }

    private static void literal(Path path, ArtifactClass type, String kind, String text, String body,
                                String normalized, List<Hit> hits) {
        if (body.contains(text) || normalized.contains(normalize(text))) hits.add(new Hit(path, type, kind, text));
    }
    private static void tokens(String body, List<String> names, String kind, List<BodyHit> hits) {
        for (String name : names) if (TOKEN_PATTERNS.get(name).matcher(body).find()) hits.add(new BodyHit(kind, name));
    }

    private static Path validateHitsFile(Path hitsFile, Path keyPath) {
        if (hitsFile == null || hitsFile.getFileName() == null) throw new InvalidLeakScan("Hits file required");
        if (keyPath == null || keyPath.getFileName() == null) throw new InvalidLeakScan("Leak scan inputs required");
        Path target = hitsFile.toAbsolutePath().normalize();
        Path keyAbsolute = keyPath.toAbsolutePath().normalize();
        try {
            Path real = resolved(target);
            if (real.equals(resolved(keyAbsolute))) throw new InvalidLeakScan("Hits file must not be the key");
            if (real.equals(resolved(IntegritySupport.detached(keyAbsolute))))
                throw new InvalidLeakScan("Hits file must not be the key sidecar");
        } catch (IOException exception) {
            throw new InvalidLeakScan("Cannot resolve hits file path", exception);
        }
        try {
            ClassBBlindPacketExport.guarded(target, StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()));
        } catch (RuntimeException exception) {
            throw new InvalidLeakScan("Hits file must be outside the repository", exception);
        }
        if (!Files.isDirectory(target.getParent())) throw new InvalidLeakScan("Hits file parent directory missing");
        return target;
    }
    private static Path resolved(Path absolute) throws IOException {
        Path ancestor = absolute;
        while (ancestor != null && !Files.exists(ancestor)) ancestor = ancestor.getParent();
        if (ancestor == null) return absolute;
        return ancestor.toRealPath().resolve(ancestor.relativize(absolute)).normalize();
    }
    private static void createPrivate(Path file, byte[] bytes) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(file,
                Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer);
        }
    }
    private static String clip(String value) {
        return value.length() <= EVIDENCE_LIMIT ? value : value.substring(0, EVIDENCE_LIMIT);
    }
    private static String identityNormalize(String body) {
        return Normalizer.normalize(body, Normalizer.Form.NFKC).replaceAll("\\p{Cf}", "");
    }
    private static String normalize(String text) {
        return ClassAScoreSchemaV2.normalize(text);
    }
}
