package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Private, shape-aware leak rules for blind packet content. */
final class BlindLeakRules {
    static final Pattern CONTENT_IDENTITY = Pattern.compile(
            "(?i:\\b(?:chat)?gpt[-_.\\u2010-\\u2015\\u2212\\u00a0\\u202f ]?[0-9])"
            + "|(?i:\\b(?:BASELINE_41|BASELINE_MINI|SOL_[A-Z0-9_]+)\\b)|\\bLUNA\\b"
            + "|(?i:\\b(?:tokenCount|token_count|inputTokens|outputTokens|input_tokens|output_tokens|"
            + "reasoning_tokens|prompt_tokens|completion_tokens|total_tokens|costUsd|modelName|modelId)\\b)"
            + "|(?i:\"(?:arm|armKey|armLabel|model|modelName|modelId|route|tier|planted|plantedType|"
            + "authoringFamily|canary|severity)\"\\s*:)");
    enum Rule { CONTENT_IDENTITY, STRICT_VALUE, STRICT_KEY, UNPARSEABLE }
    record Hit(String jsonPath, Rule rule, String matched) {}
    record Line(String packetFile, int number, String caseId, String firstArm, String secondArm, String text) {}
    record ReportHit(Line line, Hit hit) {}
    private BlindLeakRules() {}

    static String ruleSha256(Rule rule) {
        String definition = switch (rule) {
            case CONTENT_IDENTITY -> CONTENT_IDENTITY.pattern();
            case STRICT_VALUE -> ClassBBlindPacketExport.LEAK.pattern();
            case STRICT_KEY -> "NoArmFields.keyHit+LEAK:v1";
            case UNPARSEABLE -> "STRICT_DUPLICATE_DETECTION+FAIL_ON_TRAILING_TOKENS:v1";
        };
        return FreezeRecord.sha256(definition.getBytes(StandardCharsets.UTF_8));
    }

    static List<Hit> scanPacketLine(String line) {
        try {
            JsonNode root = IntegritySupport.JSON.readTree(line);
            if (root == null || !root.isObject()) return List.of(new Hit("$", Rule.UNPARSEABLE, ""));
            boolean a = root.has("sourceNoteTexts") || root.has("requestedQuestionCount");
            boolean b = root.has("fixture");
            List<Hit> hits = new ArrayList<>();
            walk(root, "", a != b ? a ? 1 : 2 : 0, hits);
            hits.sort(Comparator.comparing(Hit::jsonPath).thenComparing(hit -> hit.rule().name()));
            return List.copyOf(hits);
        } catch (Exception exception) {
            return List.of(new Hit("$", Rule.UNPARSEABLE, ""));
        }
    }

    private static void walk(JsonNode node, String path, int shape, List<Hit> hits) {
        if (node.isObject()) node.fields().forEachRemaining(entry -> {
            String child = path.isEmpty() ? entry.getKey() : path + "." + entry.getKey();
            if (NoArmFields.keyHit(entry.getKey())) hits.add(new Hit(child, Rule.STRICT_KEY, clip(entry.getKey())));
            walk(entry.getValue(), child, shape, hits);
        });
        else if (node.isArray()) for (int i = 0; i < node.size(); i++)
            walk(node.get(i), path + "[" + i + "]", shape, hits);
        else if (node.isTextual()) {
            Rule rule = contentPath(path, shape) ? Rule.CONTENT_IDENTITY : Rule.STRICT_VALUE;
            Matcher matcher = (rule == Rule.CONTENT_IDENTITY ? CONTENT_IDENTITY : ClassBBlindPacketExport.LEAK)
                    .matcher(normalize(node.asText()));
            while (matcher.find()) hits.add(new Hit(path, rule, clip(matcher.group())));
        }
    }

    private static boolean contentPath(String path, int shape) {
        if (shape == 1) return path.matches("sourceNoteTexts\\[\\d+\\]")
                || path.matches("outputs\\[\\d+\\]\\.items\\[\\d+\\]\\.question\\..+")
                    && !path.matches("outputs\\[\\d+\\]\\.items\\[\\d+\\]\\.question\\.questionFormat(?:\\..*)?");
        if (shape == 2) return path.matches("outputs\\[\\d+\\]\\.output")
                || path.startsWith("fixture.") && !path.matches("fixture\\.(?:workflow|stratum|reserve|sourceLevel)")
                    && !path.matches("fixture\\.requestedSections\\[\\d+\\](?:\\..*)?")
                    && !path.startsWith("fixture.companionContext.routing.");
        return false;
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).replaceAll("\\p{Cf}", "");
    }
    private static String clip(String value) { return value.length() <= 64 ? value : value.substring(0, 64); }

    static List<Hit> screenClassAFrozenInput(ClassACaseManifest.Case item) {
        List<Hit> hits = new ArrayList<>();
        content("subject", item.subject(), hits);
        for (int i = 0; i < item.sources().size(); i++) {
            ClassACaseManifest.Source source = item.sources().get(i);
            String path = "sources[" + i + "].";
            content(path + "title", source.title(), hits);
            content(path + "noteText", source.noteText(), hits);
            content(path + "summary", source.summary(), hits);
            content(path + "courseProgram", source.courseProgram(), hits);
            content(path + "subject", source.subject(), hits);
            if (source.keyConcepts() != null) for (int j = 0; j < source.keyConcepts().size(); j++)
                content(path + "keyConcepts[" + j + "]", source.keyConcepts().get(j), hits);
            if (source.tags() != null) for (int j = 0; j < source.tags().size(); j++)
                content(path + "tags[" + j + "]", source.tags().get(j), hits);
        }
        hits.sort(Comparator.comparing(Hit::jsonPath));
        return List.copyOf(hits);
    }
    private static void content(String path, String value, List<Hit> hits) {
        if (value == null) return;
        Matcher matcher = CONTENT_IDENTITY.matcher(normalize(value));
        while (matcher.find()) hits.add(new Hit(path, Rule.CONTENT_IDENTITY, clip(matcher.group())));
    }
    static List<Hit> screenClassBFrozenInput(ClassBCaseManifest.Case item) {
        ObjectNode root = IntegritySupport.JSON.createObjectNode();
        root.set("fixture", ClassBBlindPacketExport.blindedFixture(item));
        return scanPacketLine(root.toString());
    }

    static List<ReportHit> scanLines(List<Line> lines) {
        List<ReportHit> hits = new ArrayList<>();
        for (Line line : lines) for (Hit hit : scanPacketLine(line.text())) hits.add(new ReportHit(line, hit));
        return List.copyOf(hits);
    }
    static Path reportPath(Path armKeyPath) {
        return armKeyPath.resolveSibling(armKeyPath.getFileName() + ".leak-abort.jsonl");
    }
    static Path writeReport(Path armKeyPath, Path packetDirectory, String kind, String exportId,
                            List<ReportHit> hits) {
        Path path = reportPath(armKeyPath);
        try {
            PlacementSidecar.requireOutsidePackets(path, packetDirectory);
            Files.createDirectories(path.toAbsolutePath().getParent());
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)
                    || Files.exists(IntegritySupport.detached(path), LinkOption.NOFOLLOW_LINKS)) return null;
            List<String> rows = new ArrayList<>();
            for (ReportHit entry : hits) {
                Line line = entry.line();
                Hit hit = entry.hit();
                String arm = hit.jsonPath().startsWith("outputs[0].") ? line.firstArm()
                        : hit.jsonPath().startsWith("outputs[1].") ? line.secondArm() : null;
                String placement = arm == null ? null : hit.jsonPath().startsWith("outputs[0].") ? "A" : "B";
                ObjectNode row = IntegritySupport.JSON.createObjectNode();
                row.put("schemaVersion", 1).put("exportKind", kind);
                if (exportId == null) row.putNull("exportIdOrNull"); else row.put("exportIdOrNull", exportId);
                row.put("packetFile", line.packetFile()).put("line", line.number()).put("caseId", line.caseId());
                if (arm == null) row.putNull("armOrNull"); else row.put("armOrNull", arm);
                if (placement == null) row.putNull("placementOrNull"); else row.put("placementOrNull", placement);
                row.put("jsonPath", hit.jsonPath()).put("rule", hit.rule().name())
                        .put("ruleSha256", ruleSha256(hit.rule())).put("matched", hit.matched());
                rows.add(row.toString());
            }
            byte[] bytes = (String.join("\n", rows) + "\n").getBytes(StandardCharsets.UTF_8);
            try (var channel = Files.newByteChannel(path, java.util.Set.of(StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE), PosixFilePermissions.asFileAttribute(
                            PosixFilePermissions.fromString("rw-------")))) {
                var buffer = java.nio.ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
            }
            byte[] digest = (FreezeRecord.sha256(bytes) + "\n").getBytes(StandardCharsets.UTF_8);
            try (var channel = Files.newByteChannel(IntegritySupport.detached(path),
                    java.util.Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
                var buffer = java.nio.ByteBuffer.wrap(digest);
                while (buffer.hasRemaining()) channel.write(buffer);
            }
            return path;
        } catch (Exception exception) { return null; }
    }
}
