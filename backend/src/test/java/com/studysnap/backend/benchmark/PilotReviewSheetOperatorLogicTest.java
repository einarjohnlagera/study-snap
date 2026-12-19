package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/** The owner's pilot review sheet rendered from real sealed synthetic scoring runs; no key is ever needed. */
class PilotReviewSheetOperatorLogicTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-15T00:00:00Z"), ZoneOffset.UTC);
    private static final List<String> PACKETS = List.of("pilot-01", "pilot-02", "pilot-03", "pilot-04", "pilot-05", "pilot-06");
    private static final int[] SIZES = {7, 7, 10, 24, 30, 48};
    private static final String SENTINEL = "SENTINELQ7X3CONTENT";
    private static final Pattern ITEM = Pattern.compile("data-item=\"([^\"]+)\"");
    private static final List<String> OUTPUT_FILES = outputFiles();
    @TempDir Path temp;

    private static List<String> outputFiles() {
        List<String> names = new ArrayList<>();
        for (String packet : PACKETS) { names.add("full-" + packet + ".html"); names.add("flagged-" + packet + ".html"); }
        names.addAll(List.of("rationales.html", "ratings-template.json", "ratings-list-template.txt", "index.html"));
        return List.copyOf(names);
    }

    // ---------------------------------------------------------------- a hand-built sealed scoring run

    enum Kind { CLEAN, CRITICAL, QUALITY, DISAGREE, BORDERLINE, INVALID, MISSING }
    @FunctionalInterface interface RowEdit { ObjectNode edit(String role, String itemId, ObjectNode row); }
    private static final class Plan {
        Set<String> quiet = Set.of();
        /** Packets whose last item is made critical. */
        Set<String> critical = Set.of();
        int[] sizes = SIZES;
        BiConsumer<String, ObjectNode> packet = (id, node) -> { };
        RowEdit row = (role, itemId, row) -> row;
        boolean ingest = true;
    }
    private record Built(Path dir, Path run, Path packets, Path sealed, String sealSha, Map<String, Kind> kinds,
                         Map<String, List<String>> items) {}

    /**
     * Item kinds by packet and position. pilot-01 holds one of every kind; quality-only items agree and are
     * not flagged. A quiet packet holds no item that needs human review.
     */
    private static Kind kind(int packet, int index, Plan plan) {
        if (plan.critical.contains(PACKETS.get(packet)) && index == plan.sizes[packet] - 1) return Kind.CRITICAL;
        Kind kind = switch (packet) {
            case 0 -> List.of(Kind.CRITICAL, Kind.QUALITY, Kind.DISAGREE, Kind.BORDERLINE, Kind.INVALID,
                    Kind.MISSING, Kind.CLEAN).get(index);
            case 1 -> index == 0 ? Kind.QUALITY : Kind.CLEAN;
            case 2 -> index == 0 ? Kind.CRITICAL : index == 1 ? Kind.QUALITY : Kind.CLEAN;
            case 3 -> index < 4 ? Kind.QUALITY : index == 4 ? Kind.CRITICAL : Kind.CLEAN;
            case 4 -> index < 4 ? Kind.QUALITY : Kind.CLEAN;
            default -> index == 0 ? Kind.CRITICAL : index == 1 ? Kind.BORDERLINE : index < 4 ? Kind.QUALITY : Kind.CLEAN;
        };
        return plan.quiet.contains(PACKETS.get(packet)) && kind != Kind.QUALITY ? Kind.CLEAN : kind;
    }
    private static String rationale(String role, String itemId) { return "Rationale by " + role + " on " + itemId + "."; }
    private static ObjectNode row(Kind kind, String role, String itemId) {
        ObjectNode row = ClassAScoreSchemaV2Test.scorer(itemId, role);
        boolean secondary = role.equals("S");
        switch (kind) {
            case CLEAN -> { }
            case CRITICAL -> ClassAScoreSchemaV2Test.defect(row, "WRONG_KEY", 1);
            case QUALITY -> quality(row);
            case DISAGREE -> { if (secondary) quality(row); }
            case BORDERLINE -> { if (secondary) { row.put("borderline", true); ClassAScoreSchemaV2Test.evidence(row); } }
            case INVALID -> { if (secondary) row.put("clarity", 9); }
            case MISSING -> { if (secondary) return null; }
        }
        if (row.path("rationale").isTextual()) row.put("rationale", rationale(role, itemId));
        return row;
    }
    private static void quality(ObjectNode row) {
        row.put("ambiguityClass", "MINOR_WORDING");
        ClassAScoreSchemaV2Test.evidence(row);
    }

    private Built build(PilotEvaluationOperatorLogicTest.Rig rig, String name, Plan plan) throws Exception {
        Path dir = Files.createDirectories(temp.resolve(name));
        Path packets = Files.createDirectory(dir.resolve("packets"));
        Map<String, String> digests = new LinkedHashMap<>();
        Map<String, Kind> kinds = new LinkedHashMap<>();
        Map<String, List<String>> items = new LinkedHashMap<>();
        int serial = 0;
        for (int n = 0; n < PACKETS.size(); n++) {
            String id = PACKETS.get(n);
            ObjectNode packet = IntegritySupport.JSON.createObjectNode();
            packet.put("requestedQuestionCount", plan.sizes[n]);
            packet.putArray("sourceNoteTexts").add("Source note for " + id + ". The " + ClassAScoreSchemaV2Test.QUOTE
                    + " in this note.");
            ObjectNode output = packet.putArray("outputs").addObject();
            output.put("placement", "A");
            ArrayNode list = output.putArray("items");
            List<String> ids = new ArrayList<>();
            for (int i = 0; i < plan.sizes[n]; i++) {
                String itemId = "pilot-%05d".formatted(++serial);
                ObjectNode question = IntegritySupport.JSON.createObjectNode();
                question.put("question", "Stem " + serial + "?");
                question.putArray("choices").add("First " + serial + ".").add("Second " + serial + ".")
                        .add("Third " + serial + ".");
                question.put("correctIndex", 0).put("explanation", "Explanation " + serial + ".")
                        .put("questionFormat", "MCQ").put("keyedAnswer", "First " + serial + ".");
                ObjectNode item = list.addObject();
                item.put("itemId", itemId);
                item.set("question", question);
                ids.add(itemId);
                kinds.put(itemId, kind(n, i, plan));
            }
            plan.packet.accept(id, packet);
            Path file = packets.resolve(id + ".jsonl");
            Files.writeString(file, packet + "\n");
            digests.put(id, FreezeRecord.sha256(file));
            items.put(id, List.copyOf(ids));
        }
        Path report = dir.resolve("report.json");
        ObjectNode reportNode = IntegritySupport.JSON.createObjectNode();
        reportNode.set("packetSha256", IntegritySupport.JSON.valueToTree(digests));
        reportNode.put("sealedSha256", FreezeRecord.sha256("sealed".getBytes(StandardCharsets.UTF_8)))
                .put("familiesSha256", FreezeRecord.sha256("families".getBytes(StandardCharsets.UTF_8)));
        writeWithSidecar(report, reportNode.toString().getBytes(StandardCharsets.UTF_8));
        Path sealed = Files.createDirectory(dir.resolve("sealed"));
        Path sealedFile = sealed.resolve("sealed-synthetic.jsonl");
        Files.writeString(sealedFile, "synthetic placeholder\n");

        Path run = dir.resolve("run");
        Map<String, String> start = new HashMap<>();
        start.put("mode", "start"); start.put("run", run.toString());
        start.put("sealedKeyPath", sealedFile.toString()); start.put("report", report.toString());
        start.put("bars", rig.barsFile.toString()); start.put("mapping", rig.mappingFile.toString());
        start.put("packets", packets.toString()); start.put("templateP", rig.templateP.toString());
        start.put("templateS", rig.templateS.toString());
        start.put("templatePSha256", FreezeRecord.sha256(rig.templateP));
        start.put("templateSSha256", FreezeRecord.sha256(rig.templateS));
        score(start);
        for (String role : List.of("P", "S")) for (String packet : PACKETS)
            score(Map.of("mode", "render", "run", run.toString(), "role", role, "packet", packet));
        Path captures = Files.createDirectory(dir.resolve("captures"));
        int capture = 0;
        for (String role : List.of("P", "S")) {
            record(rig, run, captures.resolve("capture-" + (++capture)), role, "pilot-01", "ISOLATION_DRY_RUN", "{}\n");
            for (String packet : PACKETS) {
                StringBuilder body = new StringBuilder();
                for (String itemId : items.get(packet)) {
                    ObjectNode row = row(kinds.get(itemId), role, itemId);
                    if (row != null) row = plan.row.edit(role, itemId, row);
                    if (row != null) body.append(row).append('\n');
                }
                record(rig, run, captures.resolve("capture-" + (++capture)), role, packet, "SCORING", body.toString());
            }
        }
        if (plan.ingest) score(Map.of("mode", "ingest", "run", run.toString()));
        score(Map.of("mode", "seal", "run", run.toString()));
        return new Built(dir, run, packets, sealed, FreezeRecord.sha256(run.resolve("scoring-seal.json")),
                Map.copyOf(kinds), Map.copyOf(items));
    }
    private static void score(Map<String, String> properties) {
        PilotScoringOperator.run(properties, new PrintStream(new ByteArrayOutputStream()), CLOCK);
    }
    private static void record(PilotEvaluationOperatorLogicTest.Rig rig, Path run, Path capture, String role,
                               String packet, String attempt, String output) throws Exception {
        Files.writeString(capture, output);
        Map<String, String> props = new HashMap<>();
        props.put("mode", "record"); props.put("run", run.toString()); props.put("role", role);
        props.put("packet", packet); props.put("attempt", attempt); props.put("outcome", "COMPLETED");
        props.put("output", capture.toString());
        props.put("sessionId", role + "-session");
        props.put("requestedModel", rig.bars.limits(role).model());
        props.put("reportedModel", rig.bars.limits(role).model());
        props.put("reportedModelSource", role.equals("P") ? "CODEX_JSON" : "AGENT_RESULT");
        props.put("inputTokens", "100"); props.put("outputTokens", "20");
        props.put("startedAt", "2026-12-15T01:00:00Z");
        score(props);
    }
    private static void writeWithSidecar(Path file, byte[] content) throws Exception {
        Files.write(file, content);
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(content) + "\n");
    }

    // ---------------------------------------------------------------- driving the operator

    private PilotEvaluationOperatorLogicTest.Rig rig(String name) throws Exception {
        return new PilotEvaluationOperatorLogicTest.Rig(temp.resolve(name));
    }
    private static Map<String, String> props(Path run, String sealSha, Path out) {
        return Map.of("run", run.toString(), "sealSha256", sealSha, "out", out.toString());
    }
    private static String render(Map<String, String> properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PilotReviewSheetOperator.run(properties, new PrintStream(bytes, true, StandardCharsets.UTF_8));
        return bytes.toString(StandardCharsets.UTF_8);
    }
    private record Refused(PilotReviewSheetOperator.InvalidPilotReview error, String stdout, String trace) {}
    private static Refused refuse(Map<String, String> properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Throwable thrown = catchThrowable(() -> PilotReviewSheetOperator.run(properties,
                new PrintStream(bytes, true, StandardCharsets.UTF_8)));
        assertThat(thrown).isInstanceOf(PilotReviewSheetOperator.InvalidPilotReview.class);
        StringWriter trace = new StringWriter();
        thrown.printStackTrace(new PrintWriter(trace));
        assertThat(thrown.getCause()).isNull();
        assertThat(thrown.getSuppressed()).isEmpty();
        return new Refused((PilotReviewSheetOperator.InvalidPilotReview) thrown, bytes.toString(StandardCharsets.UTF_8),
                trace.toString());
    }
    private static String read(Path out, String name) throws Exception { return Files.readString(out.resolve(name)); }
    private static List<String> itemsOn(String page) {
        List<String> ids = new ArrayList<>();
        Matcher matcher = ITEM.matcher(page);
        while (matcher.find()) ids.add(matcher.group(1));
        return ids;
    }
    private static Map<String, ClassAScoreFilesV2.ItemScores> oracle(Path run, Path packets, Path mapping) {
        return ClassAScoreFilesV2.loadBlind(ClassAPacketIndex.loadPilot(packets), run.resolve("scores/P.jsonl"),
                run.resolve("scores/S.jsonl"), run.resolve("scores/H.jsonl"), EvidenceMapping.load(mapping));
    }
    private static Map<String, String> snapshot(Path root) throws Exception {
        Map<String, String> result = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path entry : walk.toList()) {
                String state = PosixFilePermissions.toString(Files.getPosixFilePermissions(entry, LinkOption.NOFOLLOW_LINKS))
                        + " " + Files.getLastModifiedTime(entry, LinkOption.NOFOLLOW_LINKS);
                if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) state += " " + FreezeRecord.sha256(entry);
                else if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) state += " directory";
                else state += " other";
                result.put(root.relativize(entry).toString(), state);
            }
        }
        return result;
    }
    private static void deleteTree(Path root) throws Exception {
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(entry);
        }
    }
    private static String reseal(Path run) throws Exception {
        Path seal = run.resolve("scoring-seal.json");
        ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(seal));
        for (JsonNode file : node.path("files"))
            ((ObjectNode) file).put("sha256", FreezeRecord.sha256(run.resolve(file.path("path").asText())));
        node.put("runRecordSha256", FreezeRecord.sha256(run.resolve("scoring-run.json")));
        for (JsonNode packet : node.path("packets"))
            ((ObjectNode) packet).put("sha256", FreezeRecord.sha256(Path.of(packet.path("path").asText())));
        return writeSeal(run, node);
    }
    private static String writeSeal(Path run, ObjectNode node) throws Exception {
        byte[] content = (IntegritySupport.JSON.writeValueAsString(node) + "\n").getBytes(StandardCharsets.UTF_8);
        writeWithSidecar(run.resolve("scoring-seal.json"), content);
        return FreezeRecord.sha256(content);
    }
    /** Rewrites one run-record digest and its sidecar, as a forger who also controls the run record would. */
    private static void repinRunRecord(Path run, String field, String sub, String digest) throws Exception {
        Path record = run.resolve("scoring-run.json");
        ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(record));
        ((ObjectNode) node.path(field)).put(sub, digest);
        writeWithSidecar(record, (IntegritySupport.JSON.writeValueAsString(node) + "\n").getBytes(StandardCharsets.UTF_8));
    }
    private static void append(Path file, String text) throws Exception {
        Files.writeString(file, text, StandardOpenOption.APPEND);
    }

    // ---------------------------------------------------------------- 1. every page, with its counts

    @Test void rendersEveryPageWithBothRowsAndTheExpectedCounts() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Built built = build(rig, "built", new Plan());
        Path out = temp.resolve("review");
        String stdout = render(props(built.run(), built.sealSha(), out));

        Map<String, ClassAScoreFilesV2.ItemScores> scores = oracle(built.run(), built.packets(), rig.mappingFile);
        long flagged = scores.values().stream().filter(item -> ClassAScoreFilesV2.needsHumanReview(item,
                ClassAScoreSchemaV2Test.MAPPING)).count();
        long sample = Files.readAllLines(built.run().resolve("rationale-sample.jsonl")).size();
        assertThat(sample).isEqualTo(20);
        assertThat(stdout).isEqualTo("pilot review render PASS: questions 126 flagged " + flagged + " rationales "
                + sample + " output " + out + System.lineSeparator());
        try (Stream<Path> listing = Files.list(out)) {
            assertThat(listing.map(path -> path.getFileName().toString()).toList())
                    .containsExactlyInAnyOrderElementsOf(OUTPUT_FILES);
        }
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(out))).isEqualTo("rwx------");
        for (String name : OUTPUT_FILES) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(out.resolve(name))))
                    .as(name).isEqualTo("rw-------");
            String text = read(out, name);
            assertThat(text).as(name).doesNotContainIgnoringCase("<script").doesNotContain("src=", "http:", "https:");
            // The one relaxation (ENG-49b): a link to a heading of the same page. Nothing else may be linked.
            if (name.endsWith(".html")) assertThat(count(text, "href=")).as(name).isEqualTo(count(text, "href=\"#"));
            else assertThat(text).as(name).doesNotContain("href=");
            if (name.endsWith(".html"))
                assertThat(text).as(name).startsWith("<!DOCTYPE html>").contains("<meta charset=\"utf-8\">",
                        "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'\">");
        }
        for (String packet : PACKETS) {
            String full = read(out, "full-" + packet + ".html");
            assertThat(itemsOn(full)).as(packet).isEqualTo(built.items().get(packet));
            assertThat(full).as("a full page marks nothing as flagged: " + packet)
                    .doesNotContainIgnoringCase("flag").doesNotContain("needs human review");
            assertThat(full).contains(PilotReviewSheetOperator.escape("Source note for " + packet + "."));
        }
        String full = read(out, "full-pilot-01.html");
        for (int serial = 1; serial <= 7; serial++)
            assertThat(full).contains("Stem " + serial + "?", "First " + serial + ".", "Second " + serial + ".",
                    "Third " + serial + ".", "Explanation " + serial + ".");
        assertThat(full).contains("<h3>correctIndex</h3>");
        // The scorers give choice positions from 0, so the list is numbered from 0; each column holds its own row.
        assertThat(full).contains("<ol start=\"0\">").doesNotContain("<ol start=\"1\">")
                .contains("<li class=\"text\">0. First 1.</li>\n<li class=\"text\">1. Second 1.</li>\n"
                        + "<li class=\"text\">2. Third 1.</li>");
        assertThat(count(full, PilotReviewSheetOperator.CHOICES_LINE)).isEqualTo(7);
        String firstQuestion = full.substring(full.indexOf("data-item=\"pilot-00001\""));
        firstQuestion = firstQuestion.substring(0, firstQuestion.indexOf("</section>"));
        // One table per question: each reviewer's own row sits in that reviewer's column.
        assertThat(count(firstQuestion, "<table class=\"compare\">")).isEqualTo(1);
        assertThat(firstQuestion).doesNotContain("class=\"pair\"", "class=\"reviewer\"", "<caption>Key points</caption>");
        assertThat(cell(firstQuestion, "rationale", "P")).isEqualTo(rationale("P", "pilot-00001"));
        assertThat(cell(firstQuestion, "rationale", "S")).isEqualTo(rationale("S", "pilot-00001"));
        // Item 1 is critical for both: both rows, each verdict and score field, no hidden field.
        assertThat(full).contains(rationale("P", "pilot-00001"), rationale("S", "pilot-00001"), "<th>Reviewer P</th>",
                "<th>Reviewer S</th>", "<td class=\"text\" data-side=\"P\">CRITICAL</td>",
                "<td class=\"text\" data-side=\"S\">CRITICAL</td>", "data-field=\"factuallyCorrect\"",
                "data-field=\"critical criticalType\"", "data-field=\"defensibleChoiceIds\"",
                "data-field=\"rationaleQuote\"", "data-field=\"borderline\"",
                PilotReviewSheetOperator.escape(ClassAScoreSchemaV2Test.QUOTE), "WRONG_KEY",
                "<td class=\"text\" data-side=\"S\">no row</td>",
                "<td class=\"text\" data-side=\"S\">invalid row (check SCHEMA)</td>");
        for (String hidden : List.of("reviewerId", "invocationId", "schemaVersion", "<th>id</th>", "<th>scorerRole</th>",
                "data-field=\"id\"", "data-field=\"scorerRole\"", "P_REVIEWER", "S_REVIEWER", "P-call-1", "S-call-1"))
            for (String name : OUTPUT_FILES) if (name.endsWith(".html")) assertThat(read(out, name)).as(name).doesNotContain(hidden);
        String index = read(out, "index.html");
        assertThat(index).contains(PilotReviewSheetOperator.verdictBox(), "nothing reads it.")
                .contains(OUTPUT_FILES);
        assertThat(index.indexOf("full-pilot-01.html")).isLessThan(index.indexOf("full-pilot-04.html"));
        assertThat(index.indexOf("full-pilot-05.html")).isLessThan(index.indexOf("flagged-pilot-06.html"));
        assertThat(index.indexOf("flagged-pilot-06.html")).isLessThan(index.indexOf("Open rationales.html"));
    }

    // ---------------------------------------------------------------- 2-4. key-free, read-only, model-free

    /** The scorers see the whole question object; a field with no heading of its own must still be shown. */
    @Test void everyOtherQuestionFieldIsShown() throws Exception {
        StringBuilder body = new StringBuilder();
        PilotReviewSheetOperator.questionParts(body, IntegritySupport.JSON.readTree("{\"question\":\"Stem\","
                + "\"choices\":[\"One\",\"Two\"],\"correctIndex\":1,\"workingSolution\":\"Step <one>\","
                + "\"keyedAnswer\":\"Two\",\"explanation\":\"Why\",\"questionFormat\":\"MCQ\"}"));
        assertThat(body.toString()).contains("<h3>correctIndex</h3>\n<div class=\"text\">1</div>",
                "<h3>workingSolution</h3>\n<div class=\"text\">Step &lt;one&gt;</div>")
                .containsOnlyOnce("<h3>Explanation</h3>").containsOnlyOnce("<h3>Stem</h3>")
                .doesNotContain("<h3>question</h3>", "<h3>explanation</h3>", "<h3>keyedAnswer</h3>",
                        "<h3>choices</h3>", "<h3>questionFormat</h3>");
    }

    @Test void everySourceNoteIsShownInOrder() {
        StringBuilder body = new StringBuilder();
        PilotReviewSheetOperator.sources(body, List.of("First note.", "Second note."), "h2");
        assertThat(body.toString()).containsSubsequence("<b>Source 1</b>", "First note.", "<b>Source 2</b>",
                "Second note.");
    }

    /** Change 3: the explanation of a line sits behind a ? beside its name, on every question; no hide, no hover. */
    @Test void theHelpOfEveryLineIsBesideItsNameOnEveryQuestion() throws Exception {
        Shown shown = shown();
        String open = " <details class=\"inline\"><summary>?</summary><div class=\"help\">";
        for (String name : List.of("full-pilot-01.html", "flagged-pilot-01.html", "full-pilot-06.html")) {
            String page = read(shown.out(), name);
            assertThat(page).as(name).containsOnlyOnce("<p class=\"help\">Click ? beside a line to read what it means.</p>");
            List<String> ids = itemsOn(page);
            assertThat(ids).as(name).hasSizeGreaterThan(4);
            for (String id : ids) {
                String section = section(page, id);
                // Thirteen lines, each with its own collapsed help, on the first question and on every later one.
                assertThat(count(section, open)).as(name + " " + id).isEqualTo(13);
                for (String label : Stream.concat(KEY_LABELS.stream(), CHECK_LABELS.stream()).toList())
                    assertThat(section).as(name + " " + id + " " + label)
                            .containsOnlyOnce("<th scope=\"row\">" + label + open);
                assertThat(section).as(id).contains(
                        open + "1 = ambiguous or hard to parse; 3 = understandable with effort; 5 = precise and unambiguous.</div>",
                        open + "1 = contradicts or invents beyond the source notes; 3 = mostly supported, some UNSUPPORTED "
                                + "detail; 5 = fully GROUNDED.</div>",
                        open + "true if a learner who does not know the material could identify the keyed answer, or "
                                + "eliminate all but one choice, with confidence from form alone. A mere tendency is not "
                                + "serious. Only for choice-based question formats.</div>");
            }
        }
        String rationales = read(shown.out(), "rationales.html");
        assertThat(rationales).containsOnlyOnce("<p class=\"help\">Click ? beside a line to read what it means.</p>");
        String[] entries = rationales.split("<section class=\"rationale\"", -1);
        assertThat(entries).hasSize(21);
        for (int n = 1; n < entries.length; n++) {
            assertThat(count(entries[n], open)).as("entry " + n).isEqualTo(5);
            for (String label : List.of("Verdict", "Reason given", "Quoted evidence", "Critical type", "Root cause"))
                assertThat(entries[n]).as("entry " + n).containsOnlyOnce("<th>" + label + open);
        }
        for (String name : OUTPUT_FILES) {
            String text = read(shown.out(), name);
            // The old rules that hid the help after the first question and showed it on hover are gone.
            assertThat(text).as(name).doesNotContain(":hover", "display:none", ".question~.question", ".rationale~.rationale",
                    "hold the pointer", "explained under the first question");
            assertThat(text).as(name).doesNotContain("<th>Ambiguity class<div", "<div class=\"help\"></div>");
        }
        assertThat(read(shown.out(), "index.html")).contains("Do not open a flagged page for a packet before you have "
                + "finished that packet&#39;s full review");
    }

    /** An independent review found these texts misleading; each is pinned so the old wording cannot return. */
    @Test void correctedHelpTextsStayCorrected() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Built built = build(rig, "built", new Plan());
        Path out = temp.resolve("review");
        render(props(built.run(), built.sealSha(), out));
        for (String name : List.of("index.html", "full-pilot-01.html", "flagged-pilot-06.html", "rationales.html")) {
            String page = read(out, name);
            assertThat(page).as(name).doesNotContain("reported a defect", "were told", "close call", "Close call",
                    "Wording ambiguity", "only defensible one");
            if (name.equals("index.html")) continue;
            assertThat(page).as(name).contains("or is borderline.",
                    "The quote is checked automatically against the question and the source notes");
            if (name.equals("rationales.html")) continue;
            assertThat(page).as(name).contains("The reviewer instructions say to mark a weak incorrect")
                    .contains("<th scope=\"row\">Ambiguity class <details class=\"inline\"><summary>?</summary><div class=\"help\">",
                            "<th scope=\"row\">Borderline <details class=\"inline\"><summary>?</summary><div class=\"help\">")
                    .contains("true if the reviewer marked the question critical, with a type.",
                            "A question can also be QUALITY_FAIL with this false",
                            "MATERIAL is about the answer key:",
                            "a vague pronoun, a loose or awkward phrase, redundant words",
                            "that a careful reader resolves without changing which answers are defensible",
                            "could not settle its judgement of the question as clean, not clean but not critical, or critical",
                            "Neither type counts as CRITICAL in the verdict, so such a question gets QUALITY_FAIL.",
                            "The quote is checked automatically against the question and the source notes")
                    .doesNotContain("not decided yet", "still a draft");
        }
    }

    @Test void passesWithTheSealedDirectoryDeleted() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        deleteTree(rig.keyFile.getParent());
        assertThat(Files.exists(rig.keyFile.getParent())).isFalse();
        assertThat(render(props(rig.run, rig.sealSha, temp.resolve("review")))).startsWith("pilot review render PASS:");
    }

    @Test void passesWithTheSealedDirectoryUnreadable() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Path sealed = rig.keyFile.getParent();
        Files.setPosixFilePermissions(sealed, PosixFilePermissions.fromString("---------"));
        try {
            assertThat(Files.isReadable(rig.keyFile)).as("the sealed key really is unreadable").isFalse();
            assertThat(render(props(rig.run, rig.sealSha, temp.resolve("review")))).startsWith("pilot review render PASS:");
        } finally {
            Files.setPosixFilePermissions(sealed, PosixFilePermissions.fromString("rwx------"));
        }
    }

    /**
     * The folder stays searchable, so an "if the file exists, read it" path would see each sealed file and fail to
     * open it. The deleted and unsearchable variants above cannot catch that: the existence check just says no.
     */
    @Test void passesWithEverySealedFileUnreadable() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        List<Path> files;
        try (Stream<Path> listing = Files.list(rig.keyFile.getParent())) { files = listing.toList(); }
        assertThat(files).contains(rig.keyFile);
        assertThat(files.stream().map(file -> file.getFileName().toString()).toList()).contains("pilot-families.json");
        for (Path file : files) Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
        try {
            for (Path file : files) assertThat(Files.isReadable(file)).as("unreadable: " + file.getFileName()).isFalse();
            assertThat(render(props(rig.run, rig.sealSha, temp.resolve("review")))).startsWith("pilot review render PASS:");
        } finally {
            for (Path file : files) Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        }
    }

    @Test void leavesTheRunPacketsAndPinnedInputsByteIdentical() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        List<Path> roots = List.of(rig.run, rig.packets, rig.barsFile.getParent(), rig.keyFile.getParent());
        List<Map<String, String>> before = new ArrayList<>();
        for (Path root : roots) before.add(snapshot(root));
        render(props(rig.run, rig.sealSha, temp.resolve("review")));
        for (int i = 0; i < roots.size(); i++) assertThat(snapshot(roots.get(i))).as(roots.get(i).toString()).isEqualTo(before.get(i));
    }

    @Test void namesNoScorerModel() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Path out = temp.resolve("review");
        String stdout = render(props(rig.run, rig.sealSha, out));
        for (String role : List.of("P", "S")) {
            String model = rig.bars.limits(role).model();
            assertThat(stdout).doesNotContain(model);
            for (String name : OUTPUT_FILES) assertThat(read(out, name)).as(name + " " + role).doesNotContain(model);
        }
    }

    // ---------------------------------------------------------------- 5. flagged membership

    @Test void flaggedPagesHoldExactlyTheItemsNeedingHumanReview() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Built built = build(rig, "built", new Plan());
        Path out = temp.resolve("review");
        render(props(built.run(), built.sealSha(), out));
        EvidenceMapping mapping = EvidenceMapping.load(rig.mappingFile);
        Map<String, ClassAScoreFilesV2.ItemScores> scores = oracle(built.run(), built.packets(), rig.mappingFile);

        // Preconditions: pilot-01 holds one item of each kind, and each kind really is what it claims.
        List<String> first = built.items().get("pilot-01");
        ClassAScoreFilesV2.ItemScores critical = scores.get(first.get(0)), agreeingQuality = scores.get(first.get(1)),
                disagreement = scores.get(first.get(2)), borderline = scores.get(first.get(3)),
                invalid = scores.get(first.get(4)), missing = scores.get(first.get(5)), clean = scores.get(first.get(6));
        assertThat(verdict(critical.p(), mapping)).isEqualTo(ClassAScoreSchemaV2.Verdict.CRITICAL);
        assertThat(verdict(critical.s(), mapping)).isEqualTo(ClassAScoreSchemaV2.Verdict.CRITICAL);
        assertThat(verdict(disagreement.p(), mapping)).isEqualTo(ClassAScoreSchemaV2.Verdict.CLEAN);
        assertThat(verdict(disagreement.s(), mapping)).isEqualTo(ClassAScoreSchemaV2.Verdict.QUALITY_FAIL);
        assertThat(borderline.s().row().path("borderline").asBoolean()).isTrue();
        assertThat(verdict(borderline.p(), mapping)).isEqualTo(verdict(borderline.s(), mapping))
                .isEqualTo(ClassAScoreSchemaV2.Verdict.CLEAN);
        assertThat(invalid.s().status()).isEqualTo(ClassAScoreFilesV2.Status.INVALID);
        assertThat(missing.s().status()).isEqualTo(ClassAScoreFilesV2.Status.MISSING);
        assertThat(verdict(agreeingQuality.p(), mapping)).isEqualTo(verdict(agreeingQuality.s(), mapping))
                .isEqualTo(ClassAScoreSchemaV2.Verdict.QUALITY_FAIL);
        assertThat(verdict(clean.p(), mapping)).isEqualTo(verdict(clean.s(), mapping)).isEqualTo(ClassAScoreSchemaV2.Verdict.CLEAN);
        for (ClassAScoreFilesV2.ItemScores item : List.of(critical, disagreement, borderline, invalid, missing))
            assertThat(ClassAScoreFilesV2.needsHumanReview(item, mapping)).as(item.id()).isTrue();
        for (ClassAScoreFilesV2.ItemScores item : List.of(agreeingQuality, clean))
            assertThat(ClassAScoreFilesV2.needsHumanReview(item, mapping)).as(item.id()).isFalse();

        int total = 0;
        for (String packet : PACKETS) {
            List<String> expected = built.items().get(packet).stream()
                    .filter(id -> ClassAScoreFilesV2.needsHumanReview(scores.get(id), mapping)).toList();
            total += expected.size();
            String page = read(out, "flagged-" + packet + ".html");
            assertThat(itemsOn(page)).as(packet).isEqualTo(expected);
            if (expected.isEmpty()) assertThat(page).contains("No question in this packet needs human review.");
        }
        assertThat(itemsOn(read(out, "flagged-pilot-01.html"))).containsExactly(first.get(0), first.get(2),
                first.get(3), first.get(4), first.get(5));
        assertThat(itemsOn(read(out, "flagged-pilot-02.html"))).isEmpty();
        assertThat(total).isEqualTo(9);
    }
    private static ClassAScoreSchemaV2.Verdict verdict(ClassAScoreFilesV2.Slot slot, EvidenceMapping mapping) {
        assertThat(slot.status()).isEqualTo(ClassAScoreFilesV2.Status.OK);
        return ClassAScoreSchemaV2.verdict(slot.row(), mapping);
    }

    // ---------------------------------------------------------------- 6. rationales: the rated role only

    @Test void rationalesShowOnlyTheRatedRolesRow() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Built built = build(rig, "built", new Plan());
        Path out = temp.resolve("review");
        render(props(built.run(), built.sealSha(), out));
        List<String[]> sample = new ArrayList<>();
        for (String line : Files.readAllLines(built.run().resolve("rationale-sample.jsonl"))) {
            JsonNode row = IntegritySupport.JSON.readTree(line);
            sample.add(new String[] {row.path("itemId").asText(), row.path("scorerRole").asText()});
        }
        String page = read(out, "rationales.html");
        String[] sections = page.split("<section class=\"rationale\"", -1);
        assertThat(sections).hasSize(sample.size() + 1);
        for (int i = 0; i < sample.size(); i++) {
            String itemId = sample.get(i)[0], role = sample.get(i)[1], other = role.equals("P") ? "S" : "P";
            String section = sections[i + 1];
            assertThat(section).as(i + "").startsWith(" data-rating=\"" + role + " " + itemId + "\"");
            int serial = Integer.parseInt(itemId.substring("pilot-".length()));
            String packet = PACKETS.stream().filter(id -> built.items().get(id).contains(itemId)).findFirst().orElseThrow();
            assertThat(section).contains(rationale(role, itemId), "Reviewer " + role, "Stem " + serial + "?",
                    "First " + serial + ".", "Third " + serial + ".", "Explanation " + serial + ".",
                    "Source note for " + packet + ".")
                    .doesNotContain(rationale(other, itemId), "Reviewer " + other);
        }
    }

    // ---------------------------------------------------------------- 7. the ratings template

    @Test void theTemplateIsRefusedUnfilledAndAcceptedOnceFilled() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        EvidenceMapping mapping = EvidenceMapping.load(rig.mappingFile);
        Map<Plan, String> cases = new LinkedHashMap<>();
        cases.put(new Plan(), "pilot-06");
        Plan quietLargest = new Plan();
        quietLargest.quiet = Set.of("pilot-06");
        cases.put(quietLargest, "pilot-03");
        Plan quietAll = new Plan();
        quietAll.quiet = Set.of("pilot-02", "pilot-03", "pilot-06");
        cases.put(quietAll, null);
        // A tie between two flagged packets of the largest size outside the full reviews: the lowest id wins.
        Plan tie = new Plan();
        tie.sizes = new int[] {7, 10, 10, 24, 30, 5};
        tie.critical = Set.of("pilot-02");
        tie.quiet = Set.of("pilot-06");
        cases.put(tie, "pilot-02");
        int n = 0;
        for (var entry : cases.entrySet()) {
            Plan plan = entry.getKey();
            Built built = build(rig, "built-" + (++n), plan);
            Path out = temp.resolve("review-" + n);
            render(props(built.run(), built.sealSha(), out));
            Path template = out.resolve("ratings-template.json");
            JsonNode sheet = IntegritySupport.JSON.readTree(Files.readAllBytes(template));
            Map<String, ClassAScoreFilesV2.ItemScores> scores = oracle(built.run(), built.packets(), rig.mappingFile);
            Map<String, Integer> sizes = new LinkedHashMap<>();
            Map<String, Integer> flagged = new LinkedHashMap<>();
            for (String packet : PACKETS) {
                sizes.put(packet, built.items().get(packet).size());
                flagged.put(packet, (int) built.items().get(packet).stream()
                        .filter(id -> ClassAScoreFilesV2.needsHumanReview(scores.get(id), mapping)).count());
            }
            // Independent expectation: lowest id per required size; largest other packet with a flag, lowest id on a tie.
            ArrayNode fullExpected = IntegritySupport.JSON.createArrayNode();
            Set<String> full = new LinkedHashSet<>();
            for (Integer size : rig.bars.ownerFullReviewSizes) {
                String packet = PACKETS.stream().filter(id -> sizes.get(id).equals(size)).findFirst().orElseThrow();
                full.add(packet);
                fullExpected.addObject().put("packetId", packet).put("questions", size).putNull("minutes");
            }
            assertThat(full).containsExactly("pilot-01", "pilot-04", "pilot-05");
            String flaggedOnly = null;
            for (String packet : PACKETS)
                if (!full.contains(packet) && flagged.get(packet) > 0
                        && (flaggedOnly == null || sizes.get(packet) > sizes.get(flaggedOnly))) flaggedOnly = packet;
            assertThat(flaggedOnly).as("case " + n).isEqualTo(entry.getValue());
            ArrayNode flaggedExpected = IntegritySupport.JSON.createArrayNode();
            if (flaggedOnly != null) flaggedExpected.addObject().put("packetId", flaggedOnly)
                    .put("flaggedQuestions", flagged.get(flaggedOnly)).putNull("minutes");
            ArrayNode ratingsExpected = IntegritySupport.JSON.createArrayNode();
            for (String line : Files.readAllLines(built.run().resolve("rationale-sample.jsonl"))) {
                JsonNode row = IntegritySupport.JSON.readTree(line);
                ratingsExpected.addObject().put("itemId", row.path("itemId").asText())
                        .put("scorerRole", row.path("scorerRole").asText()).putNull("adequate");
            }
            ObjectNode expected = IntegritySupport.JSON.createObjectNode();
            ObjectNode meter = expected.putObject("usageMeter");
            meter.putNull("before");
            meter.putNull("after");
            meter.put("unit", "");
            expected.set("fullReviews", fullExpected);
            expected.set("flaggedOnlyReviews", flaggedExpected);
            expected.set("rationaleRatings", ratingsExpected);
            assertThat(sheet).isEqualTo(expected);
            assertThat(List.of(sheet.fieldNames().next())).containsExactly("usageMeter");

            assertThatThrownBy(() -> OwnerTimingSheet.load(template)).isInstanceOf(OwnerTimingSheet.InvalidTimingSheet.class);
            ObjectNode filled = (ObjectNode) sheet.deepCopy();
            for (String array : List.of("fullReviews", "flaggedOnlyReviews"))
                for (JsonNode row : filled.path(array)) ((ObjectNode) row).put("minutes", 5.0);
            ((ObjectNode) filled.path("usageMeter")).put("unit", "USD");
            Path partly = temp.resolve("partly-" + n + ".json");
            Files.writeString(partly, filled.toString());
            assertThatThrownBy(() -> OwnerTimingSheet.load(partly)).as("adequate still null")
                    .isInstanceOf(OwnerTimingSheet.InvalidTimingSheet.class);
            for (JsonNode row : filled.path("rationaleRatings")) ((ObjectNode) row).put("adequate", true);
            Path complete = temp.resolve("complete-" + n + ".json");
            Files.writeString(complete, filled.toString());
            OwnerTimingSheet loaded = OwnerTimingSheet.load(complete);
            OwnerTimingSheet.Summary summary = OwnerTimingSheet.summarize(loaded, sizes, scores.keySet(), rig.bars);
            assertThat(summary.totalFullQuestions()).isEqualTo(61);
            assertThat(summary.flaggedQuestions()).isEqualTo(flaggedOnly == null ? 0 : flagged.get(flaggedOnly));
            assertThat(summary.ratingCounts()).isEqualTo(Map.of("P", 10, "S", 10));
        }
    }

    /**
     * ENG-49c: the list the renderer writes, filled the way the owner fills it, converts to a sheet that the
     * evaluation's own summary accepts, with each answer on the row it was typed against.
     */
    @Test void theRenderersListFilledInConvertsToASheetTheEvaluationAccepts() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Built built = build(rig, "built", new Plan());
        Path out = temp.resolve("review");
        render(props(built.run(), built.sealSha(), out));
        List<String> filled = new ArrayList<>();
        int rating = 0;
        List<Boolean> typed = new ArrayList<>();
        for (String line : Files.readAllLines(out.resolve("ratings-list-template.txt"))) {
            String value = line.startsWith("usage-meter-unit") ? "USD"
                    : line.startsWith("usage-") ? "" : line.startsWith("rating ") ? null : "3.25";
            if (value == null) {
                boolean yes = (rating++ % 3) != 0;
                typed.add(yes);
                value = yes ? "yes" : "no";
            }
            filled.add(line + " " + value);
        }
        Path list = temp.resolve("filled-list.txt");
        Files.write(list, filled);
        Path sheetFile = temp.resolve("owner-ratings.json");
        String stdout = convertRatings(Map.of("list", list.toString(), "template", out.resolve("ratings-template.json").toString(),
                "out", sheetFile.toString()));
        assertThat(stdout).startsWith("pilot ratings convert PASS: full 3 flagged ");
        Map<String, ClassAScoreFilesV2.ItemScores> scores = oracle(built.run(), built.packets(), rig.mappingFile);
        Map<String, Integer> sizes = new LinkedHashMap<>();
        for (String packet : PACKETS) sizes.put(packet, built.items().get(packet).size());
        OwnerTimingSheet loaded = OwnerTimingSheet.load(sheetFile);
        OwnerTimingSheet.Summary summary = OwnerTimingSheet.summarize(loaded, sizes, scores.keySet(), rig.bars);
        assertThat(summary.totalFullQuestions()).isEqualTo(61);
        assertThat(loaded.rationaleRatings()).extracting(OwnerTimingSheet.RationaleRating::adequate).containsExactlyElementsOf(typed);
        JsonNode template = IntegritySupport.JSON.readTree(Files.readAllBytes(out.resolve("ratings-template.json")));
        List<String> ids = new ArrayList<>();
        template.path("rationaleRatings").forEach(row -> ids.add(row.path("itemId").asText() + " " + row.path("scorerRole").asText()));
        assertThat(loaded.rationaleRatings()).extracting(row -> row.itemId() + " " + row.scorerRole()).containsExactlyElementsOf(ids);
    }
    private static String convertRatings(Map<String, String> properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PilotRatingsListConverter.run(properties, new PrintStream(bytes, true, StandardCharsets.UTF_8));
        return bytes.toString(StandardCharsets.UTF_8);
    }

    // ---------------------------------------------------------------- 8. escaping

    @Test void markupAndQuotesInContentRenderEscaped() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Plan plan = new Plan();
        plan.packet = (id, packet) -> {
            if (!id.equals("pilot-01")) return;
            ArrayNode sources = (ArrayNode) packet.path("sourceNoteTexts");
            sources.set(0, IntegritySupport.JSON.getNodeFactory().textNode(sources.get(0).asText()
                    + " Source <script>\"s\"</script> & 's'"));
            ObjectNode question = (ObjectNode) packet.path("outputs").path(0).path("items").path(0).path("question");
            question.put("question", "Stem <script>alert(\"x\")</script> & 'q'");
            ((ArrayNode) question.path("choices")).set(1,
                    IntegritySupport.JSON.getNodeFactory().textNode("Choice <script>\"c\"</script> & 'c'"));
        };
        plan.row = (role, itemId, row) -> itemId.equals("pilot-00001")
                ? row.put("rationale", "Rationale <script>\"r\"</script> & 'r' by " + role) : row;
        Built built = build(rig, "built", plan);
        Path out = temp.resolve("review");
        render(props(built.run(), built.sealSha(), out));
        for (String name : List.of("full-pilot-01.html", "flagged-pilot-01.html"))
            assertThat(read(out, name)).as(name).contains(
                    "Stem &lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt; &amp; &#39;q&#39;",
                    "Choice &lt;script&gt;&quot;c&quot;&lt;/script&gt; &amp; &#39;c&#39;",
                    "Source &lt;script&gt;&quot;s&quot;&lt;/script&gt; &amp; &#39;s&#39;",
                    "Rationale &lt;script&gt;&quot;r&quot;&lt;/script&gt; &amp; &#39;r&#39; by P",
                    "Rationale &lt;script&gt;&quot;r&quot;&lt;/script&gt; &amp; &#39;r&#39; by S",
                    // ENG-49b: the same choice again, as the visible position and in "Defensible answers".
                    "<li class=\"text\">1. Choice &lt;script&gt;&quot;c&quot;&lt;/script&gt; &amp; &#39;c&#39;</li>",
                    "<td class=\"text\" data-side=\"P\">1 (Choice &lt;script&gt;&quot;c&quot;&lt;/script&gt; &amp; &#39;c&#39;)</td>",
                    "<td class=\"text\" data-side=\"S\">1 (Choice &lt;script&gt;&quot;c&quot;&lt;/script&gt; &amp; &#39;c&#39;)</td>",
                    "<td class=\"text\" data-side=\"P\">Rationale &lt;script&gt;&quot;r&quot;&lt;/script&gt; &amp; &#39;r&#39; by P</td>",
                    "<td class=\"text\" data-side=\"S\">Rationale &lt;script&gt;&quot;r&quot;&lt;/script&gt; &amp; &#39;r&#39; by S</td>");
        for (String name : OUTPUT_FILES)
            assertThat(read(out, name)).as(name).doesNotContainIgnoringCase("<script")
                    .doesNotContain("alert(\"x\")", "\"c\"", "\"s\"", "\"r\"", "& 'q'", "& 'c'", "& 's'", "& 'r'");
    }

    // ---------------------------------------------------------------- 9. refusals leave nothing behind

    private record Case(String name, String message, Tamper tamper) {}
    @FunctionalInterface interface Tamper { String apply(PilotEvaluationOperatorLogicTest.Rig rig) throws Exception; }

    @Test void everyTamperedOrIncompleteRunIsRefusedAndLeavesNoOutput() throws Exception {
        List<Case> cases = List.of(
                new Case("wrong seal digest", "Seal differs from the given seal digest",
                        rig -> FreezeRecord.sha256("another seal".getBytes(StandardCharsets.UTF_8))),
                new Case("seal sidecar", "Seal does not match its detached digest", rig -> {
                    Files.writeString(IntegritySupport.detached(rig.run.resolve("scoring-seal.json")),
                            FreezeRecord.sha256(new byte[0]) + "\n");
                    return rig.sealSha;
                }),
                new Case("score file", "Sealed file missing or changed: scores/P.jsonl", rig -> {
                    append(rig.run.resolve("scores/P.jsonl"), "\n");
                    return rig.sealSha;
                }),
                new Case("unused human score file", "Sealed file missing or changed: scores/H.jsonl", rig -> {
                    append(rig.run.resolve("scores/H.jsonl"), "\n");
                    return rig.sealSha;
                }),
                new Case("sample", "Sealed file missing or changed: rationale-sample.jsonl", rig -> {
                    append(rig.run.resolve("rationale-sample.jsonl"), " ");
                    return rig.sealSha;
                }),
                new Case("packet", "Packet differs from the seal: pilot-03.jsonl", rig -> {
                    append(rig.packets.resolve("pilot-03.jsonl"), " ");
                    return rig.sealSha;
                }),
                new Case("mapping", "Pinned input changed since start: mapping", rig -> {
                    append(rig.mappingFile, " ");
                    return rig.sealSha;
                }),
                new Case("bars", "Pinned input changed since start: bars", rig -> {
                    append(rig.barsFile, " ");
                    return rig.sealSha;
                }),
                new Case("run record", "Run record missing or changed", rig -> {
                    append(rig.run.resolve("scoring-run.json"), " ");
                    return rig.sealSha;
                }),
                new Case("run record and its sidecar", "Seal does not bind the run record", rig -> {
                    Path record = rig.run.resolve("scoring-run.json");
                    append(record, " ");
                    Files.writeString(IntegritySupport.detached(record), FreezeRecord.sha256(record) + "\n");
                    return rig.sealSha;
                }),
                new Case("unsealed", "Run is not sealed", rig -> {
                    Files.delete(rig.run.resolve("scoring-seal.json"));
                    Files.delete(IntegritySupport.detached(rig.run.resolve("scoring-seal.json")));
                    return rig.sealSha;
                }),
                new Case("seventh packet file", "Packet folder must hold exactly the six pilot packets", rig -> {
                    Files.copy(rig.packets.resolve("pilot-01.jsonl"), rig.packets.resolve("pilot-07.jsonl"));
                    return rig.sealSha;
                }),
                new Case("bars inside the sealed directory", "Input must be separate from the sealed directory: bars",
                        rig -> {
                    Path moved = rig.keyFile.getParent().resolve("bars.json");
                    Files.copy(rig.barsFile, moved);
                    Files.copy(IntegritySupport.detached(rig.barsFile), IntegritySupport.detached(moved));
                    repinRunRecord(rig.run, "bars", "path", moved.toString());
                    return reseal(rig.run);
                }),
                new Case("sample row differs", "Rationale sample differs from the scores", rig -> {
                    Path sample = rig.run.resolve("rationale-sample.jsonl");
                    List<String> lines = new ArrayList<>(Files.readAllLines(sample));
                    ObjectNode first = (ObjectNode) IntegritySupport.JSON.readTree(lines.get(0));
                    ((ObjectNode) first.path("row")).put("rationale", "An edited rationale.");
                    lines.set(0, first.toString());
                    Files.writeString(sample, String.join("\n", lines) + "\n");
                    return reseal(rig.run);
                }),
                new Case("duplicate sample row", "Rationale sample invalid", rig -> {
                    Path sample = rig.run.resolve("rationale-sample.jsonl");
                    append(sample, Files.readAllLines(sample).get(0) + "\n");
                    return reseal(rig.run);
                }),
                new Case("seventh sealed packet", "Sealed packet list differs from the run record", rig -> {
                    ObjectNode seal = (ObjectNode) IntegritySupport.JSON.readTree(
                            Files.readAllBytes(rig.run.resolve("scoring-seal.json")));
                    ((ArrayNode) seal.path("packets")).addObject()
                            .put("path", rig.packets.resolve("pilot-07.jsonl").toString())
                            .put("sha256", FreezeRecord.sha256(rig.packets.resolve("pilot-01.jsonl")))
                            .put("artifactClass", "PACKET");
                    return writeSeal(rig.run, seal);
                }));
        for (Case c : cases) {
            PilotEvaluationOperatorLogicTest.Rig rig = new PilotEvaluationOperatorLogicTest.Rig(
                    temp.resolve("rig-" + c.name().replace(' ', '-')));
            String sealSha = c.tamper().apply(rig);
            Path out = temp.resolve("review-" + c.name().replace(' ', '-'));
            Refused refused = refuse(props(rig.run, sealSha, out));
            assertThat(refused.error().getMessage()).as(c.name()).isEqualTo(c.message());
            assertThat(refused.stdout()).as(c.name()).isEmpty();
            assertThat(Files.exists(out, LinkOption.NOFOLLOW_LINKS)).as(c.name()).isFalse();
        }
    }

    @Test void aRunSealedBeforeIngestOrWithoutASampleIsRefused() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Plan plan = new Plan();
        plan.ingest = false;
        Built early = build(rig, "early", plan);
        Path out = temp.resolve("review-early");
        assertThat(refuse(props(early.run(), early.sealSha(), out)).error())
                .hasMessage("Run was sealed before ingest: it holds no scores");
        assertThat(Files.exists(out, LinkOption.NOFOLLOW_LINKS)).isFalse();

        PilotEvaluationOperatorLogicTest.Rig clean = new PilotEvaluationOperatorLogicTest.Rig(temp.resolve("clean"), "clean");
        assertThat(Files.exists(clean.run.resolve("scores/P.jsonl"))).isTrue();
        assertThat(Files.exists(clean.run.resolve("rationale-sample.jsonl"))).isFalse();
        Path cleanOut = temp.resolve("review-clean");
        assertThat(refuse(props(clean.run, clean.sealSha, cleanOut)).error())
                .hasMessage("Run was sealed without a rationale sample");
        assertThat(Files.exists(cleanOut, LinkOption.NOFOLLOW_LINKS)).isFalse();
    }

    @Test void anOutputFolderThatExistsOrOverlapsIsRefused() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Path repository = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
        Path link = Files.createSymbolicLink(temp.resolve("link-to-run"), rig.run);
        Path existing = Files.createDirectory(temp.resolve("existing"));
        Map<Path, String> cases = new LinkedHashMap<>();
        cases.put(existing, "Output folder must not exist");
        cases.put(rig.run.resolve("review"), "Output folder must be separate from the run folder");
        cases.put(rig.packets.resolve("review"), "Output folder must be separate from the packet folder");
        cases.put(rig.keyFile.getParent().resolve("review"), "Output folder must be separate from the sealed directory");
        cases.put(repository.resolve("pilot-review-refusal-" + UUID.randomUUID()), "Output folder must be separate from the repository");
        cases.put(link.resolve("review"), "Output folder must be separate from the run folder");
        cases.put(rig.root, "Output folder must be separate from the run folder");
        cases.put(temp.resolve("absent").resolve("review"), "Output folder's parent must be an existing directory");
        Map<String, String> runBefore = snapshot(rig.run);
        Map<String, String> sealedBefore = snapshot(rig.keyFile.getParent());
        for (var entry : cases.entrySet()) {
            Path out = entry.getKey();
            boolean existed = Files.exists(out, LinkOption.NOFOLLOW_LINKS);
            Map<String, String> outBefore = existed ? snapshot(out) : null;
            Refused refused = refuse(props(rig.run, rig.sealSha, out));
            assertThat(refused.error().getMessage()).as(out.toString()).isEqualTo(entry.getValue());
            assertThat(refused.stdout()).isEmpty();
            if (existed) assertThat(snapshot(out)).as(out.toString()).isEqualTo(outBefore);
            else assertThat(Files.exists(out, LinkOption.NOFOLLOW_LINKS)).as(out.toString()).isFalse();
        }
        assertThat(snapshot(rig.run)).isEqualTo(runBefore);
        assertThat(snapshot(rig.keyFile.getParent())).isEqualTo(sealedBefore);
        assertThat(render(props(rig.run, rig.sealSha, temp.resolve("review")))).startsWith("pilot review render PASS:");
    }

    // ---------------------------------------------------------------- 10. errors carry no content

    @Test void noRefusalCarriesContentFromAMalformedOrTamperedInput() throws Exception {
        List<Case> cases = List.of(
                new Case("tampered score", "Sealed file missing or changed: scores/S.jsonl", rig -> {
                    append(rig.run.resolve("scores/S.jsonl"), "{\"id\":\"" + SENTINEL + "\"}\n");
                    return rig.sealSha;
                }),
                new Case("unknown score id", "Scores refused by the loader", rig -> {
                    append(rig.run.resolve("scores/S.jsonl"), "{\"id\":\"" + SENTINEL + "\",\"scorerRole\":\"S\"}\n");
                    return reseal(rig.run);
                }),
                new Case("malformed score line", "Scores refused by the loader", rig -> {
                    append(rig.run.resolve("scores/P.jsonl"), "{\"id\":\"" + SENTINEL + "\n");
                    return reseal(rig.run);
                }),
                new Case("sample row", "Rationale sample differs from the scores", rig -> {
                    append(rig.run.resolve("rationale-sample.jsonl"), "{\"itemId\":\"" + SENTINEL
                            + "\",\"scorerRole\":\"P\",\"row\":{}}\n");
                    return reseal(rig.run);
                }),
                new Case("malformed sample", "Rationale sample invalid", rig -> {
                    append(rig.run.resolve("rationale-sample.jsonl"), "{\"itemId\":\"" + SENTINEL + "\n");
                    return reseal(rig.run);
                }),
                new Case("malformed packet", "Packet malformed: pilot-02.jsonl", rig -> {
                    Path packet = rig.packets.resolve("pilot-02.jsonl");
                    Files.writeString(packet, "{\"sourceNoteTexts\":[\"" + SENTINEL + "\"\n");
                    repinRunRecord(rig.run, "packetSha256", "pilot-02", FreezeRecord.sha256(packet));
                    return reseal(rig.run);
                }),
                new Case("malformed bars", "Cannot load pilot bars", rig -> {
                    ObjectNode bars = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(rig.barsFile));
                    bars.put(SENTINEL, SENTINEL);
                    writeWithSidecar(rig.barsFile, bars.toString().getBytes(StandardCharsets.UTF_8));
                    repinRunRecord(rig.run, "bars", "sha256", FreezeRecord.sha256(rig.barsFile));
                    return reseal(rig.run);
                }));
        for (Case c : cases) {
            PilotEvaluationOperatorLogicTest.Rig rig = new PilotEvaluationOperatorLogicTest.Rig(
                    temp.resolve("rig-" + c.name().replace(' ', '-')));
            String sealSha = c.tamper().apply(rig);
            Path out = temp.resolve("review-" + c.name().replace(' ', '-'));
            Refused refused = refuse(props(rig.run, sealSha, out));
            assertThat(refused.error().getMessage()).as(c.name()).isEqualTo(c.message());
            assertThat(refused.trace()).as(c.name()).doesNotContain(SENTINEL);
            assertThat(refused.stdout()).as(c.name()).isEmpty();
            assertThat(Files.exists(out, LinkOption.NOFOLLOW_LINKS)).as(c.name()).isFalse();
        }
    }

    /** An I/O failure the operator does not anticipate: the JDK's message quotes the path, which holds the sentinel. */
    @Test void anUnexpectedFailureCarriesNoCauseAndNoPath() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig-" + SENTINEL);
        assertThat(rig.packets.toString()).contains(SENTINEL);
        Files.setPosixFilePermissions(rig.packets, PosixFilePermissions.fromString("---------"));
        Path out = temp.resolve("review");
        try {
            Refused refused = refuse(props(rig.run, rig.sealSha, out));
            assertThat(refused.error()).hasMessage("Pilot review render failed unexpectedly");
            assertThat(refused.trace()).doesNotContain(SENTINEL);
            assertThat(refused.stdout()).isEmpty();
        } finally {
            Files.setPosixFilePermissions(rig.packets, PosixFilePermissions.fromString("rwx------"));
        }
        assertThat(Files.exists(out, LinkOption.NOFOLLOW_LINKS)).isFalse();
    }

    // ---------------------------------------------------------------- 11. ENG-49b: pages usable at review speed

    private static final Pattern FIELD = Pattern.compile("<tr data-field=\"([^\"]+)\">");
    private static final Pattern HREF = Pattern.compile("href=\"([^\"]*)\"");
    private static final Pattern JUMP = Pattern.compile("<a href=\"#(q\\d+)\">(\\d+)</a>");
    private static final Pattern DEFINED = Pattern.compile("<li data-verdict=\"([^\"]+)\">");
    private static final Pattern PLAIN = Pattern.compile("<li data-plain=\"([^\"]+)\">");
    private static final Pattern TABLE_ROW = Pattern.compile("<tr(?: data-field=\"([^\"]+)\")?( class=\"[a-z]+\")?>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern LIST_ITEM = Pattern.compile("<li>([^<]*)</li>");
    /** The rationale page's single-reviewer table. */
    private static final String OTHER_FIELDS_OPEN = "<details>\n<summary>All other fields</summary>";
    /** The comparison table's collapsed second table. */
    private static final String OTHERS_OPEN = "<details class=\"others\">\n<summary>All other fields</summary>";
    private static final String TABLE_HEAD = "<table class=\"compare\">\n<thead><tr><th>Line</th><th>Reviewer P</th>"
            + "<th>Reviewer S</th><th>Compare</th></tr></thead>\n";
    /** The lines of the comparison table, in order; one line holds critical and its type together. */
    private static final List<String> KEY_POINTS = List.of("verdict", "rationale", "rationaleQuote", "keyDefensible",
            "factuallyCorrect", "grounding", "critical criticalType", "ambiguityClass", "borderline", "defensibleChoiceIds");
    private static final List<String> CHECKS = List.of("clarity", "faithfulness", "seriousGiveaway");
    private static final List<String> CHECK_LABELS = List.of("Clarity (1 to 5)", "Faithfulness (1 to 5)", "Serious giveaway");
    /** The two free-text lines: two reviewers never write the same sentence, so they are never compared. */
    private static final Set<String> FREE_TEXT = Set.of("rationale", "rationaleQuote");
    private static final List<String> OTHER_FIELDS = List.of("modeAlignment", "cognitiveDemand", "distractorPlausibility",
            "giveawayPattern", "defensibleAnswerCount", "rootCause", "inputSpanQuote");
    private static final List<String> KEY_LABELS = List.of("Verdict", "Reason given", "Quoted evidence",
            "Is the keyed answer defensible", "Factually correct", "Grounded in the source notes", "Marked critical",
            "Ambiguity class", "Borderline", "Defensible answers");
    private static final Set<String> HIDDEN = Set.of("reviewerId", "invocationId", "schemaVersion", "id", "scorerRole");
    private static final String NOT_USED = "not used for this question";

    private record Shown(PilotEvaluationOperatorLogicTest.Rig rig, Built built, Path out) {}
    private Shown shown() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Built built = build(rig, "built", new Plan());
        Path out = temp.resolve("review");
        render(props(built.run(), built.sealSha(), out));
        return new Shown(rig, built, out);
    }
    private static int count(String text, String needle) {
        int found = 0;
        for (int at = text.indexOf(needle); at >= 0; at = text.indexOf(needle, at + needle.length())) found++;
        return found;
    }
    private static List<String> groups(Pattern pattern, String text) {
        List<String> found = new ArrayList<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) found.add(matcher.group(1));
        return found;
    }
    private static String section(String page, String itemId) {
        int from = page.indexOf("data-item=\"" + itemId + "\"");
        assertThat(from).as(itemId).isNotNegative();
        return page.substring(from, page.indexOf("</section>", from));
    }
    /** The escaped text of the value cell of the one row that carries {@code field}. */
    private static String cell(String html, String field) {
        Matcher matcher = Pattern.compile("<tr data-field=\"" + Pattern.quote(field) + "\">.*?<td class=\"text\">(.*?)</td></tr>",
                Pattern.DOTALL).matcher(html);
        assertThat(matcher.find()).as(field).isTrue();
        String value = matcher.group(1);
        assertThat(matcher.find()).as("one row only: " + field).isFalse();
        return value;
    }
    /** The one table row that carries {@code field}, in {@code html}. */
    private static String tableRow(String html, String field) {
        Matcher matcher = Pattern.compile("<tr data-field=\"" + Pattern.quote(field) + "\"[^>]*>.*?</tr>", Pattern.DOTALL)
                .matcher(html);
        assertThat(matcher.find()).as(field).isTrue();
        String row = matcher.group();
        assertThat(matcher.find()).as("one row only: " + field).isFalse();
        return row;
    }
    /** The escaped text of one reviewer's cell on the line that carries {@code field}. */
    private static String cell(String html, String field, String side) {
        Matcher matcher = Pattern.compile("<td class=\"text\" data-side=\"" + side + "\">(.*?)</td>", Pattern.DOTALL)
                .matcher(tableRow(html, field));
        assertThat(matcher.find()).as(field + " " + side).isTrue();
        String value = matcher.group(1);
        assertThat(matcher.find()).as("one cell only: " + field + " " + side).isFalse();
        return value;
    }
    /** The Compare cell of the line that carries {@code field}, as markup. */
    private static String compare(String html, String field) {
        Matcher matcher = Pattern.compile("<td class=\"cmp\">(.*?)</td></tr>", Pattern.DOTALL).matcher(tableRow(html, field));
        assertThat(matcher.find()).as(field).isTrue();
        return matcher.group(1);
    }
    private static String table(ClassAScoreFilesV2.Slot p, ClassAScoreFilesV2.Slot s, JsonNode question, EvidenceMapping mapping) {
        StringBuilder body = new StringBuilder();
        PilotReviewSheetOperator.comparisonTable(body, pair(p, s), question, mapping);
        return body.toString();
    }
    private static String table(ClassAScoreFilesV2.Slot p, ClassAScoreFilesV2.Slot s) {
        return table(p, s, question("MCQ"), ClassAScoreSchemaV2Test.MAPPING);
    }
    private static String rows(JsonNode row) {
        StringBuilder body = new StringBuilder();
        PilotReviewSheetOperator.reviewerRows(body, row, ClassAScoreSchemaV2Test.MAPPING);
        return body.toString();
    }
    private static JsonNode question(String format) { return ClassAScoreSchemaV2Test.packet(format).question(); }
    private static ObjectNode clean(String role) { return ClassAScoreSchemaV2Test.scorer("one", role); }
    private static ObjectNode failing(String role) { ObjectNode row = clean(role); quality(row); return row; }
    private static ObjectNode critical(String role) {
        ObjectNode row = clean(role);
        ClassAScoreSchemaV2Test.defect(row, "WRONG_KEY", 1);
        return row;
    }
    private static ObjectNode closeCall(String role) {
        ObjectNode row = clean(role);
        row.put("borderline", true);
        ClassAScoreSchemaV2Test.evidence(row);
        return row;
    }
    private static ClassAScoreFilesV2.Slot ok(ObjectNode row) { return ClassAScoreFilesV2.Slot.ok(row); }
    private static ClassAScoreFilesV2.Slot noRow() { return ClassAScoreFilesV2.Slot.missing(); }
    private static ClassAScoreFilesV2.Slot badRow() {
        return ClassAScoreFilesV2.Slot.invalid(new ClassAScoreSchemaV2.InvalidRow(ClassAScoreSchemaV2.Code.SCHEMA, "synthetic"));
    }
    private static ClassAScoreFilesV2.ItemScores pair(ClassAScoreFilesV2.Slot p, ClassAScoreFilesV2.Slot s) {
        return new ClassAScoreFilesV2.ItemScores("one", p, s, null);
    }
    /** The operator's reasons, after checking that they are non-empty exactly when the harness selects the item. */
    private static List<String> reasons(ClassAScoreFilesV2.Slot p, ClassAScoreFilesV2.Slot s) {
        ClassAScoreFilesV2.ItemScores item = pair(p, s);
        List<String> reasons = PilotReviewSheetOperator.flagReasons(item, ClassAScoreSchemaV2Test.MAPPING);
        assertThat(!reasons.isEmpty()).isEqualTo(ClassAScoreFilesV2.needsHumanReview(item, ClassAScoreSchemaV2Test.MAPPING));
        return reasons;
    }

    // ---- ENG-49c change 1: the question first, then the source notes, then the reviewers

    @Test void eachQuestionReadsQuestionThenSourceNotesThenBannerThenTable() throws Exception {
        Shown shown = shown();
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("pilot-00001", "P: CRITICAL | S: CRITICAL | Same verdict");
        expected.put("pilot-00002", "P: QUALITY_FAIL | S: QUALITY_FAIL | Same verdict");
        expected.put("pilot-00003", "P: CLEAN | S: QUALITY_FAIL | Different verdicts");
        expected.put("pilot-00004", "P: CLEAN | S: CLEAN | Same verdict");
        expected.put("pilot-00005", "P: CLEAN | S: invalid row | Cannot compare");
        expected.put("pilot-00006", "P: CLEAN | S: no row | Cannot compare");
        expected.put("pilot-00007", "P: CLEAN | S: CLEAN | Same verdict");
        Set<String> coloured = Set.of("pilot-00003", "pilot-00005", "pilot-00006");
        String full = read(shown.out(), "full-pilot-01.html"), flagged = read(shown.out(), "flagged-pilot-01.html");
        assertThat(itemsOn(full)).containsExactlyElementsOf(expected.keySet());
        String sourceCopy = "<details class=\"sources\">\n<summary>Source notes</summary>\n<div class=\"source\"><b>Source 1</b>\n"
                + "<div class=\"text\">" + PilotReviewSheetOperator.escape("Source note for pilot-01. The "
                + ClassAScoreSchemaV2Test.QUOTE + " in this note.") + "</div></div>\n</details>\n";
        for (String page : List.of(full, flagged)) {
            // The top-of-page block stays; each question carries its own collapsed copy.
            assertThat(count(page, "<h2>Source notes</h2>")).isEqualTo(1);
            assertThat(count(page, sourceCopy)).isEqualTo(itemsOn(page).size());
            assertThat(page.indexOf("<h2>Source notes</h2>")).isLessThan(page.indexOf("<section"));
        }
        for (var entry : expected.entrySet()) {
            String id = entry.getKey();
            String banner = "<p class=\"banner" + (coloured.contains(id) ? " differ" : "") + "\">" + entry.getValue() + "</p>\n";
            for (String page : List.of(full, flagged)) {
                if (!itemsOn(page).contains(id)) continue;
                String section = section(page, id);
                assertThat(count(section, "class=\"banner")).as(id).isEqualTo(1);
                assertThat(count(section, "<table class=\"compare\">")).as(id).isEqualTo(1);
                // The heading is followed by the question, never by the banner.
                assertThat(section).as(id).contains("</h2>\n<h3>Format</h3>").doesNotContain("</h2>\n<p class=\"banner");
                // The whole question block, then the collapsed source notes, then the banner directly above the table.
                assertThat(section).as(id).containsSubsequence("<h3>Format</h3>", "<h3>Stem</h3>", "<h3>Choices</h3>",
                        "<h3>Keyed answer</h3>", "<h3>Explanation</h3>", "<h3>correctIndex</h3>", sourceCopy + banner + TABLE_HEAD);
                assertThat(section.indexOf("<h3>", section.indexOf(sourceCopy))).as(id + ": no question part after the notes")
                        .isNegative();
            }
        }
        // Item 4 is borderline, so it is selected for human review; its banner and colour do not say so.
        assertThat(itemsOn(flagged)).contains("pilot-00004", "pilot-00001");
        assertThat(full).doesNotContainIgnoringCase("flag").doesNotContain("needs human review", "Why it is");
    }

    @Test void theBannerNamesEachSideByItsOwnRow() {
        EvidenceMapping mapping = ClassAScoreSchemaV2Test.MAPPING;
        assertThat(PilotReviewSheetOperator.banner(pair(ok(failing("P")), ok(clean("S"))), mapping))
                .isEqualTo("P: QUALITY_FAIL | S: CLEAN | Different verdicts");
        assertThat(PilotReviewSheetOperator.banner(pair(ok(critical("P")), ok(failing("S"))), mapping))
                .isEqualTo("P: CRITICAL | S: QUALITY_FAIL | Different verdicts");
        assertThat(PilotReviewSheetOperator.banner(pair(noRow(), ok(clean("S"))), mapping))
                .isEqualTo("P: no row | S: CLEAN | Cannot compare");
        assertThat(PilotReviewSheetOperator.banner(pair(badRow(), ok(failing("S"))), mapping))
                .isEqualTo("P: invalid row | S: QUALITY_FAIL | Cannot compare");
        assertThat(PilotReviewSheetOperator.banner(pair(noRow(), noRow()), mapping))
                .isEqualTo("P: no row | S: no row | Cannot compare");
        assertThat(PilotReviewSheetOperator.banner(pair(badRow(), badRow()), mapping))
                .isEqualTo("P: invalid row | S: invalid row | Cannot compare");
    }

    // ---- ENG-49c changes 4 and 5: the owner's verdict box and the verdict definitions

    @Test void theVerdictBoxIsProductUxsTextWordForWord() throws Exception {
        Shown shown = shown();
        String first = "For each question, record your own verdict: CLEAN, QUALITY_FAIL, CRITICAL, or CANNOT-TELL. Judge "
                + "the question and its supporting source material, not which automated reviewer you agree with. Use "
                + "CANNOT-TELL when the available information is insufficient to make a defensible judgment.";
        String second = "If a reviewer's answer is missing or invalid, that alone is not a reason to write CANNOT-TELL: "
                + "judge the question yourself if you can.";
        String third = "The reviewers' verdicts are shown to help you; the word is YOUR verdict. Write it in your own "
                + "note: nothing reads it. Your time to write it counts as part of the review time.";
        assertThat(PilotReviewSheetOperator.VERDICT_BOX).containsExactly(first, second, third);
        String box = PilotReviewSheetOperator.verdictBox();
        assertThat(box).isEqualTo("<div class=\"box\" data-box=\"verdict\">\n<p>" + PilotReviewSheetOperator.escape(first)
                + "</p>\n<p>" + PilotReviewSheetOperator.escape(second) + "</p>\n<p>" + PilotReviewSheetOperator.escape(third)
                + "</p>\n</div>\n");
        for (String name : OUTPUT_FILES) {
            String text = read(shown.out(), name);
            assertThat(text).as(name).doesNotContain("P-RIGHT", "S-RIGHT", "BOTH-RIGHT", "NEITHER-RIGHT");
            // No older sentence survives: CANNOT-TELL is not the word for a missing or invalid row.
            assertThat(text).as(name).doesNotContain("it is also the word for", "whose reviewer rows are missing",
                    "Write CANNOT-TELL when you cannot judge", "one-word verdict", "ONE word", "This tool never reads",
                    "not a mark for either reviewer", "class=\"word\"");
            if (name.equals("index.html") || name.startsWith("full-") || name.startsWith("flagged-")) {
                assertThat(text).as(name).containsOnlyOnce(box);
                // The box's own mentions plus the plain definition (its data-plain attribute and its bold label); nothing else on the page uses the word.
                assertThat(count(text, "CANNOT-TELL")).as(name).isEqualTo(count(box, "CANNOT-TELL") + 2);
            } else assertThat(text).as(name).doesNotContain("data-box=\"verdict\"", "record your own verdict");
        }
    }

    @Test void thePlainDefinitionsComeFirstAndTheExactRulesAreCollapsedBelowThem() throws Exception {
        Shown shown = shown();
        Map<String, String> plain = new LinkedHashMap<>();
        plain.put("CLEAN", "No meaningful correctness, source-grounding, answer-key, or question-quality problem was found.");
        plain.put("QUALITY_FAIL", "The question has a quality problem that should be corrected, but it does not meet the "
                + "defined critical-failure criteria. Examples may include unclear wording, poor grounding, insufficient "
                + "faithfulness, or an obvious answer giveaway.");
        plain.put("CRITICAL", "The question has a serious defect that undermines its validity, such as an incorrect "
                + "answer key, an indefensible keyed answer, multiple defensible answers, or a substantive contradiction "
                + "involving the source or explanation.");
        plain.put("CANNOT-TELL", "The available information does not support a reliable human judgment.");
        assertThat(PilotReviewSheetOperator.PLAIN_DEFINITIONS).containsExactlyEntriesOf(plain);
        EvidenceMapping mapping = EvidenceMapping.load(shown.rig().mappingFile);
        List<String> criticalTypes = mapping.classACriticalTypes.stream().sorted().toList();
        List<String> lesserTypes = ClassAScoreSchemaV2.ALL_TYPES.stream()
                .filter(type -> !mapping.classACriticalTypes.contains(type)).sorted().toList();
        assertThat(criticalTypes).contains("WRONG_KEY").doesNotContain("PARTLY_CORRECT_DISTRACTOR", "OTHER");
        assertThat(lesserTypes).contains("PARTLY_CORRECT_DISTRACTOR", "OTHER");
        String summary = "<details>\n<summary>Exact rules the automated reviewers&#39; verdicts follow</summary>\n";
        for (String name : OUTPUT_FILES) {
            if (!name.endsWith(".html")) continue;
            String text = read(shown.out(), name);
            // The same block on the index and on every page, once.
            assertThat(text).as(name).containsOnlyOnce("<div class=\"box\" data-box=\"definitions\">\n<p><b>What the verdicts "
                    + "mean</b> <span class=\"help\">Product UX wording, 2026-12-15</span></p>\n<ul>\n");
            assertThat(groups(PLAIN, text)).as(name).containsExactly("CLEAN", "QUALITY_FAIL", "CRITICAL", "CANNOT-TELL");
            for (var entry : plain.entrySet())
                assertThat(text).as(name).containsOnlyOnce("<li data-plain=\"" + entry.getKey() + "\"><b>" + entry.getKey()
                        + "</b>: " + PilotReviewSheetOperator.escape(entry.getValue()) + "</li>\n");
            assertThat(text).as(name).containsOnlyOnce(summary);
            int definitions = text.indexOf("data-box=\"definitions\""), rules = text.indexOf(summary);
            String visible = text.substring(definitions, rules), collapsed = text.substring(rules, text.indexOf("</details>", rules));
            // Visible: the four plain meanings and nothing of the rules. Collapsed: the rules and the routing note.
            assertThat(groups(PLAIN, visible)).as(name).hasSize(4);
            assertThat(visible).as(name).doesNotContain("<details", "data-verdict", "MINOR_WORDING", "WRONG_KEY", "say to mark a weak incorrect");
            assertThat(groups(DEFINED, collapsed)).as(name).containsExactly("CLEAN", "QUALITY_FAIL", "CRITICAL");
            assertThat(groups(DEFINED, text)).as(name).hasSize(3);
            assertThat(collapsed).as(name).contains("The reviewer instructions say to mark a weak incorrect")
                    .doesNotContain("data-plain", "Use the same three meanings");
            assertThat(text).as(name).doesNotContain("<summary>What the verdicts mean", "<h2>What the verdicts mean</h2>",
                    "Use the same three meanings");
            String criticalLine = line(text, "<li data-verdict=\"CRITICAL\">"), qualityLine = line(text, "<li data-verdict=\"QUALITY_FAIL\">");
            assertThat(criticalLine).as(name).endsWith("critical types: " + String.join(", ", criticalTypes) + ".</li>");
            assertThat(qualityLine).as(name).contains("(" + String.join(", ", lesserTypes) + ")",
                    "factually correct is not " + mapping.classAFactualPass, "grounding is not " + mapping.classAGroundingPass,
                    "clarity is below " + mapping.classAClarityMinimum, "faithfulness is below " + mapping.classAFaithfulnessMinimum,
                    "serious giveaway", "MINOR_WORDING").doesNotContain(criticalTypes);
            assertThat(line(text, "<li data-verdict=\"CLEAN\">")).as(name).contains("none of the problems");
        }
    }
    private static String line(String text, String start) {
        List<String> lines = text.lines().filter(line -> line.startsWith(start)).toList();
        assertThat(lines).as(start).hasSize(1);
        return lines.get(0);
    }

    // ---- ENG-49c change 2: one comparison table per question, nothing dropped

    @Test void everyScoreFieldIsShownOnceForEachReviewerInTheComparisonTableOrAllOtherFields() throws Exception {
        Shown shown = shown();
        // Independent of the renderer: a scorer row's fields minus the five that are never shown.
        Set<String> every = new LinkedHashSet<>();
        clean("P").fieldNames().forEachRemaining(every::add);
        every.removeAll(HIDDEN);
        assertThat(every).hasSize(20);
        Set<String> placed = new LinkedHashSet<>(OTHER_FIELDS);
        placed.addAll(CHECKS);
        for (String point : KEY_POINTS) placed.addAll(List.of(point.split(" ")));
        placed.remove("verdict");
        assertThat(placed).containsExactlyInAnyOrderElementsOf(every);
        assertThat(placed).hasSize(OTHER_FIELDS.size() + CHECKS.size() + KEY_POINTS.size());

        for (String name : List.of("full-pilot-01.html", "flagged-pilot-01.html")) {
            for (String id : List.of("pilot-00001", "pilot-00003")) {
                String section = section(read(shown.out(), name), id);
                String[] parts = section.split(Pattern.quote(OTHERS_OPEN));
                assertThat(parts).as(name).hasSize(2);
                // The four columns, the ten lines, the sub-heading, the three quality checks: in this order.
                assertThat(parts[0]).as(name).containsOnlyOnce(TABLE_HEAD);
                List<String> order = new ArrayList<>();
                Matcher rows = TABLE_ROW.matcher(parts[0].substring(parts[0].indexOf(TABLE_HEAD) + TABLE_HEAD.length()));
                while (rows.find()) order.add(rows.group(1) != null ? rows.group(1)
                        : rows.group(3).equals("<th colspan=\"4\">Other quality checks</th>") ? "(sub-heading)" : rows.group(3));
                List<String> expectedOrder = new ArrayList<>(KEY_POINTS);
                expectedOrder.add("(sub-heading)");
                expectedOrder.addAll(CHECKS);
                assertThat(order).as(name + " " + id).containsExactlyElementsOf(expectedOrder);
                for (String label : Stream.concat(KEY_LABELS.stream(), CHECK_LABELS.stream()).toList())
                    assertThat(parts[0]).as(label).containsOnlyOnce("<th scope=\"row\">" + label + " <details");
                // The second table: every other field once, a column per reviewer.
                assertThat(parts[1]).as(name).containsOnlyOnce("<table class=\"other\">\n<thead><tr><th>Field</th><th>P</th>"
                        + "<th>S</th></tr></thead>\n");
                assertThat(groups(FIELD, parts[1].replaceAll("<tr data-field=\"([^\"]+)\"[^>]*>", "<tr data-field=\"$1\">")))
                        .as(name).containsExactlyElementsOf(OTHER_FIELDS);
                for (String field : OTHER_FIELDS) assertThat(parts[1]).as(field).containsOnlyOnce("<th scope=\"row\">" + field + "</th>");
                // Each line holds exactly one cell per reviewer, so no field shows twice for a reviewer.
                for (String field : Stream.of(KEY_POINTS, CHECKS, OTHER_FIELDS).flatMap(List::stream).toList())
                    for (String side : List.of("P", "S")) assertThat(cell(section, field, side)).as(field).isNotNull();
                assertThat(count(section, "data-side=\"P\"")).as(name).isEqualTo(20);
                assertThat(count(section, "data-side=\"S\"")).as(name).isEqualTo(20);
                // The scale is explained once, above the other scores.
                assertThat(parts[1]).containsOnlyOnce(PilotReviewSheetOperator.escape(PilotReviewSheetOperator.SCALE_GRADED
                        + " " + PilotReviewSheetOperator.SCALE_DEMAND));
                assertThat(parts[1].indexOf("1 is the worst and 5 the best")).isLessThan(parts[1].indexOf("<table"));
            }
        }
        String full = read(shown.out(), "full-pilot-01.html");
        String critical = section(full, "pilot-00001");
        assertThat(cell(critical, "verdict", "P")).isEqualTo("CRITICAL");
        assertThat(cell(critical, "rationale", "P")).isEqualTo(rationale("P", "pilot-00001"));
        assertThat(cell(critical, "rationale", "S")).isEqualTo(rationale("S", "pilot-00001"));
        assertThat(cell(critical, "rationaleQuote", "P")).isEqualTo(ClassAScoreSchemaV2Test.QUOTE);
        assertThat(cell(critical, "critical criticalType", "P")).isEqualTo("true, type WRONG_KEY. This type gives a CRITICAL verdict.");
        assertThat(cell(critical, "keyDefensible", "P")).isEqualTo("false");
        assertThat(cell(critical, "defensibleChoiceIds", "P")).isEqualTo("1 (Second 1.)");
        assertThat(cell(critical, "rootCause", "P")).isEqualTo("GENERATOR");
        assertThat(cell(critical, "clarity", "P")).isEqualTo("5 (below 3 gives QUALITY_FAIL)");
        assertThat(cell(critical, "faithfulness", "S")).isEqualTo("5 (below 3 gives QUALITY_FAIL)");
        assertThat(cell(critical, "seriousGiveaway", "S")).isEqualTo("false (true gives QUALITY_FAIL)");
        String cleanItem = section(full, "pilot-00007");
        assertThat(cell(cleanItem, "verdict", "P")).isEqualTo("CLEAN");
        assertThat(cell(cleanItem, "critical criticalType", "P")).isEqualTo("false, type none");
        assertThat(cell(cleanItem, "defensibleChoiceIds", "S")).isEqualTo("0 (First 7.)");
        for (String field : List.of("rationale", "rationaleQuote", "giveawayPattern", "rootCause", "inputSpanQuote"))
            assertThat(cell(cleanItem, field, "P")).as(field).isEqualTo("none");
        for (String name : OUTPUT_FILES) assertThat(read(shown.out(), name)).as(name).doesNotContain("(none)");
        // cognitiveDemand is descriptive only: no end of its scale is called good or bad.
        assertThat(PilotReviewSheetOperator.SCALE_DEMAND).contains("cognitiveDemand", "descriptive only")
                .doesNotContainIgnoringCase("best").doesNotContainIgnoringCase("worst")
                .doesNotContainIgnoringCase("better").doesNotContainIgnoringCase("worse");
        assertThat(PilotReviewSheetOperator.SCALE_GRADED).doesNotContain("cognitiveDemand");
    }

    @Test void theCompareColumnSaysSameOrDiffersInWordsOnTheDisplayedCells() throws Exception {
        Shown shown = shown();
        String full = read(shown.out(), "full-pilot-01.html");
        // Item 1: both critical, identical category and score cells, different rationale sentences.
        String same = section(full, "pilot-00001");
        for (String field : Stream.concat(KEY_POINTS.stream(), CHECKS.stream()).toList()) {
            assertThat(compare(same, field)).as(field).isEqualTo(FREE_TEXT.contains(field) ? "" : "same");
            assertThat(tableRow(same, field)).as(field).startsWith("<tr data-field=\"" + field + "\"><th");
        }
        assertThat(cell(same, "rationale", "P")).isNotEqualTo(cell(same, "rationale", "S"));
        assertThat(same).doesNotContain("class=\"differs\"", "cannot compare");
        // Item 3: P clean, S a wording failure. Exactly the verdict and the ambiguity class read differently.
        String differ = section(full, "pilot-00003");
        Set<String> differing = Set.of("verdict", "ambiguityClass");
        for (String field : Stream.concat(KEY_POINTS.stream(), CHECKS.stream()).toList()) {
            boolean differs = differing.contains(field);
            assertThat(compare(differ, field)).as(field).isEqualTo(FREE_TEXT.contains(field) ? "" : differs ? "<b>differs</b>" : "same");
            // The word carries the meaning; the class only adds a tint.
            assertThat(tableRow(differ, field)).as(field).startsWith("<tr data-field=\"" + field + "\""
                    + (differs ? " class=\"differs\"" : "") + "><th");
            if (!FREE_TEXT.contains(field))
                assertThat(cell(differ, field, "P").equals(cell(differ, field, "S"))).as(field).isEqualTo(!differs);
        }
        assertThat(cell(differ, "rationale", "P")).isEqualTo("none");
        assertThat(cell(differ, "rationale", "S")).isEqualTo(rationale("S", "pilot-00003"));
        assertThat(count(differ, "<b>differs</b>")).isEqualTo(2);
        // The second table has no Compare column.
        assertThat(differ.substring(differ.indexOf(OTHERS_OPEN))).doesNotContain("class=\"cmp\"", "differs", ">same<");
    }

    /** Each compared line on its own: only that line reads "differs" when only its cells differ. */
    @Test void eachComparedLineDiffersExactlyWhenItsOwnTwoCellsDiffer() {
        Map<String, java.util.function.Consumer<ObjectNode>> edits = new LinkedHashMap<>();
        edits.put("keyDefensible", row -> row.put("keyDefensible", false));
        edits.put("factuallyCorrect", row -> row.put("factuallyCorrect", "UNVERIFIABLE"));
        edits.put("grounding", row -> row.put("grounding", "UNSUPPORTED"));
        edits.put("critical criticalType", row -> row.put("critical", true).put("criticalType", "OTHER"));
        edits.put("ambiguityClass", row -> row.put("ambiguityClass", "MINOR_WORDING"));
        edits.put("borderline", row -> row.put("borderline", true));
        edits.put("defensibleChoiceIds", row -> row.putArray("defensibleChoiceIds").add(2));
        edits.put("clarity", row -> row.put("clarity", 4));
        edits.put("faithfulness", row -> row.put("faithfulness", 2));
        edits.put("seriousGiveaway", row -> row.put("seriousGiveaway", true));
        // The verdict line follows the verdict, which several of the edits above change; it is checked by value.
        List<String> compared = Stream.concat(KEY_POINTS.stream(), CHECKS.stream()).filter(field -> !FREE_TEXT.contains(field)).toList();
        assertThat(edits.keySet()).containsExactlyInAnyOrderElementsOf(compared.stream().filter(f -> !f.equals("verdict")).toList());
        for (var edit : edits.entrySet()) {
            for (boolean onP : List.of(true, false)) {
                ObjectNode p = clean("P"), s = clean("S");
                edit.getValue().accept(onP ? p : s);
                String html = table(ok(p), ok(s));
                boolean verdictDiffers = ClassAScoreSchemaV2.verdict(p, ClassAScoreSchemaV2Test.MAPPING)
                        != ClassAScoreSchemaV2.verdict(s, ClassAScoreSchemaV2Test.MAPPING);
                for (String field : compared) {
                    boolean differs = field.equals("verdict") ? verdictDiffers : field.equals(edit.getKey());
                    assertThat(compare(html, field)).as(edit.getKey() + " edited, line " + field)
                            .isEqualTo(differs ? "<b>differs</b>" : "same");
                }
                for (String field : FREE_TEXT) assertThat(compare(html, field)).isEmpty();
            }
        }
        // Free text is never compared, even when the two reviewers wrote exactly the same sentence or different ones.
        ObjectNode p = failing("P"), s = failing("S");
        assertThat(cell(table(ok(p), ok(s)), "rationale", "P")).isEqualTo(cell(table(ok(p), ok(s)), "rationale", "S"));
        s.put("rationale", "Another sentence altogether.");
        for (String html : List.of(table(ok(p), ok(failing("S"))), table(ok(p), ok(s))))
            for (String field : FREE_TEXT) assertThat(compare(html, field)).as(field).isEmpty();
        // A clarity score that differs only by one still reads "differs": the text of the cells decides.
        assertThat(cell(table(ok(clean("P")), ok(edited("S", row -> row.put("clarity", 4)))), "clarity", "S"))
                .isEqualTo("4 (below 3 gives QUALITY_FAIL)");
    }
    private static ObjectNode edited(String role, java.util.function.Consumer<ObjectNode> edit) {
        ObjectNode row = clean(role);
        edit.accept(row);
        return row;
    }

    @Test void aMissingOrInvalidSideSaysSoOnEveryLineAndNothingIsCompared() throws Exception {
        List<String> lines = Stream.concat(KEY_POINTS.stream(), CHECKS.stream()).toList();
        record Side(ClassAScoreFilesV2.Slot slot, String verdict) {}
        List<Side> broken = List.of(new Side(noRow(), "no row"), new Side(badRow(), "invalid row (check SCHEMA)"));
        for (Side side : broken) {
            for (boolean onP : List.of(true, false)) {
                String html = onP ? table(side.slot(), ok(critical("S"))) : table(ok(critical("P")), side.slot());
                String bad = onP ? "P" : "S", good = onP ? "S" : "P";
                for (String field : lines) {
                    assertThat(cell(html, field, bad)).as(field).isEqualTo(field.equals("verdict") ? side.verdict() : "not available");
                    assertThat(compare(html, field)).as(field).isEqualTo("cannot compare");
                    assertThat(tableRow(html, field)).as(field).doesNotContain("class=\"differs\"");
                }
                assertThat(html).doesNotContain(">same<", "differs");
                // The usable side is still shown in full, in both tables.
                assertThat(cell(html, "verdict", good)).isEqualTo("CRITICAL");
                assertThat(cell(html, "defensibleChoiceIds", good)).isEqualTo("1 (nucleus)");
                assertThat(cell(html, "clarity", good)).isEqualTo("5 (below 3 gives QUALITY_FAIL)");
                for (String field : OTHER_FIELDS) {
                    assertThat(cell(html, field, bad)).as(field).isEqualTo("not available");
                    assertThat(cell(html, field, good)).as(field).isNotEqualTo("not available");
                }
            }
        }
        // Neither side usable: every line still shown, and no second table (there is no field to list).
        String neither = table(noRow(), badRow());
        for (String field : lines) assertThat(compare(neither, field)).as(field).isEqualTo("cannot compare");
        assertThat(cell(neither, "verdict", "P")).isEqualTo("no row");
        assertThat(cell(neither, "verdict", "S")).isEqualTo("invalid row (check SCHEMA)");
        assertThat(neither).doesNotContain("All other fields");
        // On the rendered pages: item 5 (S invalid) and item 6 (S missing).
        Shown shown = shown();
        String full = read(shown.out(), "full-pilot-01.html");
        assertThat(cell(section(full, "pilot-00005"), "verdict", "S")).isEqualTo("invalid row (check SCHEMA)");
        assertThat(cell(section(full, "pilot-00006"), "verdict", "S")).isEqualTo("no row");
        for (String id : List.of("pilot-00005", "pilot-00006")) {
            assertThat(count(section(full, id), "<td class=\"cmp\">cannot compare</td>")).as(id).isEqualTo(13);
            assertThat(count(section(full, id), "data-side=\"S\">not available</td>")).as(id).isEqualTo(12 + OTHER_FIELDS.size());
            assertThat(cell(section(full, id), "verdict", "P")).as(id).isEqualTo("CLEAN");
        }
    }

    /** The minimum is the mapping's, never a 3 written into the renderer. */
    @Test void theOtherQualityChecksSayWhenTheyGiveQualityFailFromTheMapping() throws Exception {
        ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(Path.of(ClassAScoreSchemaV2Test.MAPPING_FILE)));
        assertThat(node.path("classAClarityMinimum").asInt()).isEqualTo(3);
        assertThat(node.path("classAFaithfulnessMinimum").asInt()).isEqualTo(3);
        node.put("classAClarityMinimum", 4).put("classAFaithfulnessMinimum", 2);
        Path file = temp.resolve("mapping-other-minimum.json");
        writeWithSidecar(file, node.toString().getBytes(StandardCharsets.UTF_8));
        EvidenceMapping other = EvidenceMapping.load(file);
        ObjectNode p = clean("P"), s = clean("S");
        s.put("clarity", 4).put("faithfulness", 2).put("seriousGiveaway", true).put("giveawayPattern", "ABSOLUTE_WORDS");
        String shipped = table(ok(p), ok(s)), moved = table(ok(p), ok(s), question("MCQ"), other);
        assertThat(cell(shipped, "clarity", "P")).isEqualTo("5 (below 3 gives QUALITY_FAIL)");
        assertThat(cell(shipped, "clarity", "S")).isEqualTo("4 (below 3 gives QUALITY_FAIL)");
        assertThat(cell(shipped, "faithfulness", "S")).isEqualTo("2 (below 3 gives QUALITY_FAIL)");
        assertThat(cell(shipped, "seriousGiveaway", "P")).isEqualTo("false (true gives QUALITY_FAIL)");
        assertThat(cell(shipped, "seriousGiveaway", "S")).isEqualTo("true (true gives QUALITY_FAIL)");
        assertThat(cell(moved, "clarity", "P")).isEqualTo("5 (below 4 gives QUALITY_FAIL)");
        assertThat(cell(moved, "clarity", "S")).isEqualTo("4 (below 4 gives QUALITY_FAIL)");
        assertThat(cell(moved, "faithfulness", "P")).isEqualTo("5 (below 2 gives QUALITY_FAIL)");
        assertThat(cell(moved, "faithfulness", "S")).isEqualTo("2 (below 2 gives QUALITY_FAIL)");
        assertThat(moved).doesNotContain("below 3");
        // The collapsed exact rules follow the same mapping.
        assertThat(PilotReviewSheetOperator.definitions(other)).contains("clarity is below 4, or faithfulness is below 2")
                .doesNotContain("below 3");
        // The verdict under each mapping agrees with the sentence shown: a 2 fails under the shipped minimum only.
        assertThat(cell(shipped, "verdict", "S")).isEqualTo("QUALITY_FAIL");
        for (String field : CHECKS) assertThat(compare(moved, field)).as(field).isEqualTo("<b>differs</b>");
    }

    @Test void aCriticalTypeOutsideTheMappingReadsAsQualityFailNeverAsCritical() {
        ObjectNode row = clean("P");
        row.put("critical", true).put("criticalType", "PARTLY_CORRECT_DISTRACTOR");
        ClassAScoreSchemaV2Test.evidence(row);
        ClassAScoreSchemaV2Test.valid(row, ClassAScoreSchemaV2Test.packet("MCQ"));
        assertThat(ClassAScoreSchemaV2.verdict(row, ClassAScoreSchemaV2Test.MAPPING)).isEqualTo(ClassAScoreSchemaV2.Verdict.QUALITY_FAIL);
        String html = table(ok(row), ok(clean("S")));
        assertThat(cell(html, "verdict", "P")).isEqualTo("QUALITY_FAIL");
        assertThat(cell(html, "critical criticalType", "P")).isEqualTo("true, type PARTLY_CORRECT_DISTRACTOR. This type does "
                + "not give a CRITICAL verdict; it gives QUALITY_FAIL.");
        assertThat(cell(html, "critical criticalType", "S")).isEqualTo("false, type none");
        assertThat(html).contains("This is not the verdict: only some types give a CRITICAL verdict");
        assertThat(cell(rows(row), "criticalType")).isEqualTo("PARTLY_CORRECT_DISTRACTOR. This type "
                + "does not give a CRITICAL verdict; it gives QUALITY_FAIL.");
    }

    @Test void aFieldTheFormatDoesNotUseSaysSoAndEveryOtherNullReadsNone() {
        Map<String, ObjectNode> unused = new LinkedHashMap<>();
        for (String role : List.of("P", "S")) {
            ObjectNode row = clean(role);
            for (String field : List.of("defensibleChoiceIds", "distractorPlausibility", "seriousGiveaway", "giveawayPattern"))
                row.putNull(field);
            ClassAScoreSchemaV2Test.valid(row, ClassAScoreSchemaV2Test.packet("TRUE_FALSE"));
            unused.put(role, row);
        }
        String html = table(ok(unused.get("P")), ok(unused.get("S")), question("TRUE_FALSE"), ClassAScoreSchemaV2Test.MAPPING);
        for (String side : List.of("P", "S")) {
            // A check the format does not use carries no rule: there is no score for it to apply to.
            for (String field : List.of("defensibleChoiceIds", "distractorPlausibility", "seriousGiveaway", "giveawayPattern"))
                assertThat(cell(html, field, side)).as(field).isEqualTo(NOT_USED);
            for (String field : List.of("rationale", "rationaleQuote", "rootCause", "inputSpanQuote"))
                assertThat(cell(html, field, side)).as(field).isEqualTo("none");
            assertThat(cell(html, "defensibleAnswerCount", side)).isEqualTo("1");
        }
        assertThat(compare(html, "seriousGiveaway")).isEqualTo("same");
        // On a choice-based question the same null is a real "none".
        String choice = table(ok(clean("P")), ok(clean("S")));
        assertThat(cell(choice, "giveawayPattern", "P")).isEqualTo("none");
        assertThat(choice).doesNotContain(NOT_USED);
        assertThat(html + choice).doesNotContain("(none)");
    }

    @Test void defensibleAnswersShowPositionAndChoiceTextOrTheRawIdsWhenTheyDoNotMatch() throws Exception {
        JsonNode choices = IntegritySupport.JSON.readTree("[\"Alpha\",\"Say \\\"hi\\\"\",\"Gamma\"]");
        assertThat(PilotReviewSheetOperator.defensible(IntegritySupport.JSON.readTree("[0,2]"), choices))
                .isEqualTo("0 (Alpha)\n2 (Gamma)");
        assertThat(PilotReviewSheetOperator.defensible(IntegritySupport.JSON.readTree("[1]"), choices))
                .isEqualTo("1 (Say \"hi\")");
        for (String raw : List.of("[3]", "[-1]", "[0,3]", "[\"0\"]", "7"))
            assertThat(PilotReviewSheetOperator.defensible(IntegritySupport.JSON.readTree(raw), choices)).as(raw)
                    .isEqualTo(raw + " (shown as written: these positions do not all match a choice of this question)");
        assertThat(PilotReviewSheetOperator.defensible(IntegritySupport.JSON.readTree("null"), choices)).isEqualTo(NOT_USED);
        assertThat(PilotReviewSheetOperator.defensible(IntegritySupport.JSON.readTree("[]"), choices))
                .isEqualTo("no choice listed (the reviewer's list is empty)");
        // In a row, the quote in the choice is escaped like every other dynamic value.
        ObjectNode question = (ObjectNode) question("MCQ").deepCopy();
        ((ArrayNode) question.path("choices")).set(0, IntegritySupport.JSON.getNodeFactory().textNode("Say \"hi\" <b>"));
        ObjectNode scripted = failing("S");
        scripted.put("rationale", "A <script>alert(\"r\")</script> reason & 'more'");
        String html = table(ok(clean("P")), ok(scripted), question, ClassAScoreSchemaV2Test.MAPPING);
        assertThat(cell(html, "defensibleChoiceIds", "P")).isEqualTo("0 (Say &quot;hi&quot; &lt;b&gt;)");
        assertThat(cell(html, "defensibleChoiceIds", "S")).isEqualTo("0 (Say &quot;hi&quot; &lt;b&gt;)");
        assertThat(cell(html, "rationale", "S")).isEqualTo("A &lt;script&gt;alert(&quot;r&quot;)&lt;/script&gt; reason &amp; &#39;more&#39;");
        assertThat(html).doesNotContainIgnoringCase("<script").doesNotContain("\"hi\"", "<b>Say", "hi\" <b>", "'more'");
    }

    // ---- change 7: choice positions

    @Test void choicesCarryTheirPositionFromZeroInTheVisibleText() throws Exception {
        String line = "<p>" + PilotReviewSheetOperator.CHOICES_LINE + "</p>\n";
        assertThat(PilotReviewSheetOperator.CHOICES_LINE)
                .isEqualTo("Choices are numbered from 0, the same way the reviewers refer to them.");
        StringBuilder body = new StringBuilder();
        PilotReviewSheetOperator.questionParts(body, IntegritySupport.JSON.readTree("{\"question\":\"Stem\","
                + "\"choices\":[\"One\",\"Two\",\"Three\"],\"correctIndex\":1,\"keyedAnswer\":\"Two\",\"explanation\":null,"
                + "\"questionFormat\":\"MCQ\"}"));
        assertThat(body.toString()).containsOnlyOnce("<h3>Choices</h3>\n" + line + "<ol start=\"0\">\n"
                + "<li class=\"text\">0. One</li>\n<li class=\"text\">1. Two</li>\n<li class=\"text\">2. Three</li>\n</ol>\n")
                .contains("<h3>Explanation</h3>\n<div class=\"text\">none</div>").doesNotContain("(none)");
        StringBuilder none = new StringBuilder();
        PilotReviewSheetOperator.questionParts(none, IntegritySupport.JSON.readTree("{\"question\":\"Stem\",\"choices\":[],"
                + "\"acceptableAnswers\":[\"x\"],\"keyedAnswer\":\"x\",\"explanation\":\"Why\",\"questionFormat\":\"SHORT_ANSWER\"}"));
        assertThat(none.toString()).contains("(no choices)").doesNotContain(line, "<ol");
    }

    // ---- change 4: the flagged page

    @Test void flaggedPagesNumberEachQuestionAndSayWhyItIsFlagged() throws Exception {
        Shown shown = shown();
        String page = read(shown.out(), "flagged-pilot-01.html");
        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("pilot-00001", List.of("Flagged question 1 of 5 (question 1 of 7 in this packet)",
                "Reviewer P's verdict is CRITICAL.", "Reviewer S's verdict is CRITICAL."));
        expected.put("pilot-00003", List.of("Flagged question 2 of 5 (question 3 of 7 in this packet)",
                "The two reviewers' verdicts differ."));
        expected.put("pilot-00004", List.of("Flagged question 3 of 5 (question 4 of 7 in this packet)",
                "Reviewer S marked it borderline."));
        expected.put("pilot-00005", List.of("Flagged question 4 of 5 (question 5 of 7 in this packet)",
                "Reviewer S's row is invalid."));
        expected.put("pilot-00006", List.of("Flagged question 5 of 5 (question 6 of 7 in this packet)",
                "Reviewer S returned no row."));
        assertThat(itemsOn(page)).containsExactlyElementsOf(expected.keySet());
        for (var entry : expected.entrySet()) {
            String id = entry.getKey(), section = section(page, id);
            int position = Integer.parseInt(id.substring("pilot-".length()));
            assertThat(section).as(id).containsOnlyOnce("<h2 id=\"q" + position + "\">" + entry.getValue().get(0)
                    + " <span class=\"item\">item " + id + "</span></h2>");
            assertThat(count(section, "<h2")).as(id).isEqualTo(1);
            assertThat(section).as(id).containsOnlyOnce("<p><b>Why it is flagged:</b></p>\n<ul class=\"why\">\n");
            String why = section.substring(section.indexOf("<ul class=\"why\">"));
            why = why.substring(0, why.indexOf("</ul>"));
            assertThat(groups(LIST_ITEM, why)).as(id).containsExactlyElementsOf(entry.getValue().subList(1, entry.getValue().size())
                    .stream().map(PilotReviewSheetOperator::escape).toList());
            // The reasons come last: after the question, the banner and both tables.
            assertThat(section.indexOf("Why it is flagged:")).as(id).isGreaterThan(section.lastIndexOf("</table>"))
                    .isGreaterThan(section.indexOf("class=\"banner")).isGreaterThan(section.indexOf("<h3>Explanation</h3>"));
            assertThat(section.substring(section.indexOf("Why it is flagged:"))).as(id).doesNotContain("<table", "<h3>");
        }
        for (String packet : PACKETS)
            assertThat(read(shown.out(), "full-" + packet + ".html")).as(packet).doesNotContain("Why it is", "class=\"why\"");
    }

    @Test void reasonsAreListedExactlyWhenAQuestionNeedsHumanReview() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Built built = build(rig, "built", new Plan());
        EvidenceMapping mapping = EvidenceMapping.load(rig.mappingFile);
        Map<String, ClassAScoreFilesV2.ItemScores> scores = oracle(built.run(), built.packets(), rig.mappingFile);
        assertThat(scores).hasSize(126);
        int with = 0, without = 0;
        for (ClassAScoreFilesV2.ItemScores item : scores.values()) {
            // The harness's own selection on one side, the operator's reasons on the other.
            boolean selected = ClassAScoreFilesV2.needsHumanReview(item, mapping);
            List<String> reasons = PilotReviewSheetOperator.flagReasons(item, mapping);
            assertThat(!reasons.isEmpty()).as(item.id() + " " + reasons).isEqualTo(selected);
            if (selected) with++; else without++;
        }
        assertThat(with).isEqualTo(9);
        assertThat(without).isEqualTo(117);
    }

    @Test void aMissingRowFromPIsAReason() {
        assertThat(reasons(noRow(), ok(clean("S")))).containsExactly("Reviewer P returned no row.");
    }
    @Test void anInvalidRowFromPIsAReason() {
        assertThat(reasons(badRow(), ok(clean("S")))).containsExactly("Reviewer P's row is invalid.");
    }
    @Test void aMissingRowFromSIsAReason() {
        assertThat(reasons(ok(clean("P")), noRow())).containsExactly("Reviewer S returned no row.");
    }
    @Test void anInvalidRowFromSIsAReason() {
        assertThat(reasons(ok(clean("P")), badRow())).containsExactly("Reviewer S's row is invalid.");
    }
    @Test void differingVerdictsAreAReason() {
        assertThat(reasons(ok(clean("P")), ok(failing("S")))).containsExactly("The two reviewers' verdicts differ.");
        assertThat(reasons(ok(failing("P")), ok(clean("S")))).containsExactly("The two reviewers' verdicts differ.");
    }
    @Test void aCloseCallMarkedByPIsAReason() {
        assertThat(reasons(ok(closeCall("P")), ok(clean("S")))).containsExactly("Reviewer P marked it borderline.");
    }
    @Test void aCloseCallMarkedBySIsAReason() {
        assertThat(reasons(ok(clean("P")), ok(closeCall("S")))).containsExactly("Reviewer S marked it borderline.");
    }
    @Test void aCriticalVerdictFromPIsAReason() {
        assertThat(reasons(ok(critical("P")), ok(clean("S")))).containsExactly("The two reviewers' verdicts differ.",
                "Reviewer P's verdict is CRITICAL.");
    }
    @Test void aCriticalVerdictFromSIsAReason() {
        assertThat(reasons(ok(clean("P")), ok(critical("S")))).containsExactly("The two reviewers' verdicts differ.",
                "Reviewer S's verdict is CRITICAL.");
    }
    @Test void everyReasonThatAppliesIsListedAndAgreeingQuestionsHaveNone() {
        assertThat(reasons(ok(critical("P")), ok(critical("S")))).containsExactly("Reviewer P's verdict is CRITICAL.",
                "Reviewer S's verdict is CRITICAL.");
        assertThat(reasons(noRow(), ok(critical("S")))).containsExactly("Reviewer P returned no row.",
                "Reviewer S's verdict is CRITICAL.");
        assertThat(reasons(ok(closeCall("P")), badRow())).containsExactly("Reviewer S's row is invalid.",
                "Reviewer P marked it borderline.");
        assertThat(reasons(ok(closeCall("P")), ok(closeCall("S")))).containsExactly("Reviewer P marked it borderline.",
                "Reviewer S marked it borderline.");
        assertThat(reasons(ok(clean("P")), ok(clean("S")))).isEmpty();
        assertThat(reasons(ok(failing("P")), ok(failing("S")))).isEmpty();
    }

    // ---- change 6: navigation

    @Test void everyLinkIsAnInPageAnchorThatResolvesToItsQuestion() throws Exception {
        Shown shown = shown();
        int links = 0;
        for (String name : OUTPUT_FILES) {
            String text = read(shown.out(), name);
            List<String> targets = groups(HREF, text);
            assertThat(count(text, "href")).as(name).isEqualTo(targets.size());
            for (String target : targets) {
                assertThat(target).as(name).startsWith("#");
                assertThat(count(text, " id=\"" + target.substring(1) + "\"")).as(name + " " + target).isEqualTo(1);
            }
            if (!name.startsWith("full-") && !name.startsWith("flagged-")) assertThat(targets).as(name).isEmpty();
            links += targets.size();
        }
        assertThat(links).isEqualTo(126 + 9);
        for (String packet : PACKETS) {
            List<String> ids = shown.built().items().get(packet);
            String full = read(shown.out(), "full-" + packet + ".html");
            Matcher jump = JUMP.matcher(nav(full));
            for (int n = 1; n <= ids.size(); n++) {
                assertThat(jump.find()).as(packet + " " + n).isTrue();
                assertThat(jump.group(1)).isEqualTo("q" + n);
                assertThat(jump.group(2)).isEqualTo(String.valueOf(n));
                // The target is the heading of that question: the anchor sits in the section of the nth item.
                assertThat(section(full, ids.get(n - 1))).as(packet + " " + n).contains("<h2 id=\"q" + n + "\">Question " + n
                        + " of " + ids.size() + " <span class=\"item\">item " + ids.get(n - 1) + "</span></h2>");
            }
            assertThat(jump.find()).as(packet).isFalse();
            String flagged = read(shown.out(), "flagged-" + packet + ".html");
            List<String> shownIds = itemsOn(flagged);
            if (shownIds.isEmpty()) { assertThat(flagged).as(packet).doesNotContain("<nav"); continue; }
            Matcher flaggedJump = JUMP.matcher(nav(flagged));
            for (int k = 1; k <= shownIds.size(); k++) {
                int position = ids.indexOf(shownIds.get(k - 1)) + 1;
                assertThat(flaggedJump.find()).as(packet + " " + k).isTrue();
                assertThat(flaggedJump.group(1)).isEqualTo("q" + position);
                assertThat(flaggedJump.group(2)).isEqualTo(String.valueOf(k));
                assertThat(section(flagged, shownIds.get(k - 1))).contains("<h2 id=\"q" + position + "\">Flagged question " + k + " of ");
            }
            assertThat(flaggedJump.find()).as(packet).isFalse();
        }
        // Plain numbers only: questions 3, 5 and 6 differ or cannot be compared, and the list does not say so.
        assertThat(nav(read(shown.out(), "full-pilot-01.html"))).isEqualTo("<nav class=\"jump\">Jump to question:"
                + " <a href=\"#q1\">1</a> <a href=\"#q2\">2</a> <a href=\"#q3\">3</a> <a href=\"#q4\">4</a>"
                + " <a href=\"#q5\">5</a> <a href=\"#q6\">6</a> <a href=\"#q7\">7</a></nav>");
        assertThat(nav(read(shown.out(), "flagged-pilot-01.html"))).isEqualTo("<nav class=\"jump\">Jump to flagged question:"
                + " <a href=\"#q1\">1</a> <a href=\"#q3\">2</a> <a href=\"#q4\">3</a>"
                + " <a href=\"#q5\">4</a> <a href=\"#q6\">5</a></nav>");
        for (String name : OUTPUT_FILES) {
            String text = read(shown.out(), name);
            if (!text.contains("<nav")) continue;
            assertThat(nav(text).replace("<nav class=\"jump\">", "")).as(name).doesNotContain("class=", "differ");
            assertThat(text).as(name).doesNotContain(".jump a.differ", "a.differ");
            // Only a banner carries the marker, and only inside its own question.
            assertThat(count(text, "differ\"") + count(text, "differs\"")).as(name).isEqualTo(count(text, "<p class=\"banner differ\">")
                    + count(text, " class=\"differs\""));
        }
        assertThat(count(read(shown.out(), "full-pilot-01.html"), "<p class=\"banner differ\">")).isEqualTo(3);
    }
    private static String nav(String page) {
        assertThat(count(page, "<nav")).isEqualTo(1);
        return page.substring(page.indexOf("<nav"), page.indexOf("</nav>") + "</nav>".length());
    }

    // ---- change 5: the rationale page

    @Test void rationaleEntriesShowOnlyTheRatedRoleAndSayWhenAQuestionIsRatedTwice() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Built built = build(rig, "built", new Plan());
        // A sample of three rows: item 1 for both roles, item 2 for S only. Its size is not the usual 20.
        String[][] chosen = {{"pilot-00001", "P"}, {"pilot-00002", "S"}, {"pilot-00001", "S"}};
        List<String> lines = new ArrayList<>();
        for (String[] rated : chosen) {
            JsonNode row = null;
            for (String line : Files.readAllLines(built.run().resolve("scores/" + rated[1] + ".jsonl"))) {
                JsonNode candidate = IntegritySupport.JSON.readTree(line);
                if (candidate.path("id").asText().equals(rated[0])) row = candidate;
            }
            assertThat(row).isNotNull();
            ObjectNode line = IntegritySupport.JSON.createObjectNode();
            line.put("itemId", rated[0]).put("scorerRole", rated[1]);
            line.set("row", row);
            lines.add(line.toString());
        }
        Files.writeString(built.run().resolve("rationale-sample.jsonl"), String.join("\n", lines) + "\n");
        Path out = temp.resolve("review");
        assertThat(render(props(built.run(), reseal(built.run()), out))).contains(" rationales 3 ");

        String page = read(out, "rationales.html");
        assertThat(page).contains("<h1>Rationale ratings (3)</h1>").doesNotContain("of 20", "class=\"banner", "data-box=\"verdict\"");
        String[] sections = page.split("<section class=\"rationale\"", -1);
        assertThat(sections).hasSize(4);
        for (int i = 0; i < chosen.length; i++) {
            String id = chosen[i][0], role = chosen[i][1], other = role.equals("P") ? "S" : "P", section = sections[i + 1];
            assertThat(section).as(i + "").startsWith(" data-rating=\"" + role + " " + id + "\"")
                    .containsOnlyOnce("<h2>Entry " + (i + 1) + " of 3: " + id + " · reviewer " + role + "</h2>")
                    .containsOnlyOnce("<h3>Reviewer " + role + "</h3>").contains(rationale(role, id))
                    .doesNotContain("<h3>Reviewer " + other + "</h3>", rationale(other, id), "| S:", "Same verdict",
                            "Different verdicts", "Cannot compare");
            assertThat(count(section, "class=\"reviewer\"")).as(i + "").isEqualTo(1);
            assertThat(count(section, "<caption>Key points</caption>")).as(i + "").isEqualTo(1);
            // The rated row only: its verdict once, the reason first, and every other field of the row still shown.
            String[] parts = section.split(Pattern.quote(OTHER_FIELDS_OPEN));
            assertThat(parts).hasSize(2);
            assertThat(groups(FIELD, parts[0])).as(i + "").containsExactly("verdict", "rationale", "rationaleQuote",
                    "criticalType", "rootCause");
            assertThat(groups(FIELD, parts[1])).as(i + "").containsExactly("factuallyCorrect", "grounding", "critical",
                    "modeAlignment", "cognitiveDemand", "clarity", "faithfulness", "distractorPlausibility", "seriousGiveaway",
                    "giveawayPattern", "defensibleChoiceIds", "defensibleAnswerCount", "keyDefensible", "ambiguityClass",
                    "borderline", "inputSpanQuote");
            assertThat(cell(section, "rationale")).isEqualTo(rationale(role, id));
        }
        assertThat(cell(sections[1], "verdict")).isEqualTo("CRITICAL");
        assertThat(cell(sections[2], "verdict")).isEqualTo("QUALITY_FAIL");
        // Only the pairing of two entries the owner already sees; nothing for a question rated once.
        assertThat(sections[1]).containsOnlyOnce("<p>This question is also rated for reviewer S at entry 3.</p>");
        assertThat(sections[3]).containsOnlyOnce("<p>This question is also rated for reviewer P at entry 1.</p>");
        assertThat(sections[2]).doesNotContain("also rated");
        assertThat(count(page, "also rated")).isEqualTo(2);

        // Product UX's definition of "adequate" (OD-19): one constant of five paragraphs, shown once, on this page only.
        List<String> adequate = List.of(
                "A rationale is adequate when it gives a clear, relevant explanation for the reviewer's verdict, accurately "
                        + "represents any question or source material it cites, and makes the connection between that "
                        + "evidence and the stated judgment understandable.",
                "Judge the explanation's quality separately from whether you agree with the final verdict. A rationale may "
                        + "be adequate even when its verdict is ultimately wrong.",
                "Mark it inadequate if the explanation is missing, generic, unsupported, internally contradictory, or "
                        + "misquotes or misrepresents relevant evidence.",
                "For a CLEAN verdict, quoted evidence is not mandatory if the reviewer reasonably explains why no material "
                        + "problem was identified.",
                "For a failure verdict, the explanation must identify a meaningful concern and connect it to the question "
                        + "or available source evidence.");
        assertThat(PilotReviewSheetOperator.ADEQUATE_DEFINITION).containsExactlyElementsOf(adequate);
        StringBuilder box = new StringBuilder("<div class=\"box\" data-box=\"adequate\">\n<p class=\"scope\">Every entry on this "
                + "page has a QUALITY_FAIL or CRITICAL verdict, so the rule for failure verdicts applies.</p>\n");
        for (String text : adequate) box.append("<p class=\"adequate\">").append(PilotReviewSheetOperator.escape(text)).append("</p>\n");
        box.append("</div>\n");
        assertThat(page).containsOnlyOnce(box.toString());
        assertThat(count(page, "<p class=\"adequate\">")).isEqualTo(5);
        assertThat(count(page, "data-box=\"adequate\"")).isEqualTo(1);
        assertThat(count(page, "A rationale is adequate when")).isEqualTo(1);
        assertThat(page.indexOf("A rationale is adequate when")).isLessThan(page.indexOf("<section"));
        for (String name : OUTPUT_FILES) {
            String text = read(out, name);
            assertThat(text).as(name).doesNotContain("DRAFT", "NOT APPROVED", "is adequate if",
                    "Whether the verdict itself is right is a separate matter");
            if (!name.equals("rationales.html"))
                assertThat(text).as(name).doesNotContain("A rationale is adequate", "data-box=\"adequate\"", "Mark it inadequate");
        }
        // The fixed line is true of these entries: every rated row has a failure verdict.
        assertThat(List.of(cell(sections[1], "verdict"), cell(sections[2], "verdict"), cell(sections[3], "verdict")))
                .allMatch(verdict -> verdict.equals("CRITICAL") || verdict.equals("QUALITY_FAIL"));
        assertThat(read(out, "index.html")).contains("Rationale ratings: 3 entries, not timed.");
        assertThat(Files.readAllLines(out.resolve("ratings-list-template.txt"))).endsWith(
                "rating pilot-00001 P adequate (yes/no):", "rating pilot-00002 S adequate (yes/no):",
                "rating pilot-00001 S adequate (yes/no):");
    }

    @Test void theRationaleViewShowsTheSourceQuoteAmongTheKeyPointsOnlyWhenThereIsOne() {
        ObjectNode row = critical("P");
        row.put("rootCause", "INPUT").put("inputSpanQuote", ClassAScoreSchemaV2Test.QUOTE);
        String[] parts = rows(row).split(Pattern.quote(OTHER_FIELDS_OPEN));
        assertThat(groups(FIELD, parts[0])).containsExactly("verdict", "rationale", "rationaleQuote", "criticalType",
                "rootCause", "inputSpanQuote");
        assertThat(groups(FIELD, parts[1])).doesNotContain("inputSpanQuote", "criticalType", "rootCause", "rationale");
        assertThat(cell(parts[0], "inputSpanQuote")).isEqualTo(ClassAScoreSchemaV2Test.QUOTE);
        assertThat(cell(parts[0], "rootCause")).isEqualTo("INPUT");
        assertThat(cell(parts[0], "criticalType")).isEqualTo("WRONG_KEY. This type gives a CRITICAL verdict.");
        // Without one it is still shown, with the other fields.
        String[] without = rows(critical("P")).split(Pattern.quote(OTHER_FIELDS_OPEN));
        assertThat(groups(FIELD, without[0])).doesNotContain("inputSpanQuote");
        assertThat(cell(without[1], "inputSpanQuote")).isEqualTo("none");
        // The rationale view and the comparison table show the same twenty fields.
        String normalized = table(ok(row), ok(critical("S"))).replaceAll("<tr data-field=\"([^\"]+)\"[^>]*>", "<tr data-field=\"$1\">");
        for (String html : List.of(rows(row), normalized)) {
            List<String> fields = new ArrayList<>();
            for (String group : groups(FIELD, html)) fields.addAll(List.of(group.split(" ")));
            Set<String> every = new LinkedHashSet<>();
            row.fieldNames().forEachRemaining(every::add);
            every.removeAll(HIDDEN);
            every.add("verdict");
            assertThat(fields).containsExactlyInAnyOrderElementsOf(every);
        }
    }

    // ---- changes 8 and 9: the plain-text list and the index

    @Test void theTextListFollowsTheJsonTemplateRowForRowAndTheIndexSaysHowToFillIt() throws Exception {
        PilotEvaluationOperatorLogicTest.Rig rig = rig("rig");
        Plan quiet = new Plan();
        quiet.quiet = Set.of("pilot-02", "pilot-03", "pilot-06");
        int n = 0;
        for (Plan plan : List.of(new Plan(), quiet)) {
            Built built = build(rig, "built-" + (++n), plan);
            Path out = temp.resolve("review-" + n);
            render(props(built.run(), built.sealSha(), out));
            JsonNode sheet = IntegritySupport.JSON.readTree(Files.readAllBytes(out.resolve("ratings-template.json")));
            List<String> expected = new ArrayList<>(List.of("usage-meter-unit:", "usage-before:", "usage-after:"));
            for (JsonNode row : sheet.path("fullReviews"))
                expected.add("full-review " + row.path("packetId").asText() + " minutes (two decimal places):");
            for (JsonNode row : sheet.path("flaggedOnlyReviews"))
                expected.add("flagged-review " + row.path("packetId").asText() + " minutes (two decimal places):");
            for (JsonNode row : sheet.path("rationaleRatings"))
                expected.add("rating " + row.path("itemId").asText() + " " + row.path("scorerRole").asText() + " adequate (yes/no):");
            String text = new String(Files.readAllBytes(out.resolve("ratings-list-template.txt")), StandardCharsets.UTF_8);
            assertThat(text).as("case " + n).isEqualTo(String.join("\n", expected) + "\n");
            assertThat(expected).hasSize(3 + 3 + sheet.path("flaggedOnlyReviews").size() + 20);
            assertThat(sheet.path("flaggedOnlyReviews").size()).as("case " + n).isEqualTo(n == 1 ? 1 : 0);
            assertThat(text.lines().filter(line -> line.startsWith("flagged-review")).toList()).as("case " + n)
                    .isEqualTo(n == 1 ? List.of("flagged-review pilot-06 minutes (two decimal places):") : List.of());
            assertThat(text.lines().toList()).allSatisfy(line -> assertThat(line).matches("[^:]+:"));
            assertThat(text.lines().filter(line -> line.startsWith("full-review")).toList()).containsExactly(
                    "full-review pilot-01 minutes (two decimal places):", "full-review pilot-04 minutes (two decimal places):",
                    "full-review pilot-05 minutes (two decimal places):");
            // The converter keys on the part before the bracket: it must name the row without the hint.
            assertThat(text.lines().map(line -> line.replaceAll(" \\([^)]*\\):$", ":")).toList()).doesNotHaveDuplicates()
                    .contains("full-review pilot-01 minutes:", "rating " + sheet.path("rationaleRatings").path(0).path("itemId").asText()
                            + " " + sheet.path("rationaleRatings").path(0).path("scorerRole").asText() + " adequate:");

            String index = read(out, "index.html");
            assertThat(index).contains(OUTPUT_FILES).contains(
                    PilotReviewSheetOperator.escape("write the minutes on the line \"full-review pilot-01 minutes (two decimal places):\"."),
                    "Fill in a copy of ratings-list-template.txt: type your answer after the colon on each line, and change "
                            + "nothing else.",
                    PilotReviewSheetOperator.escape("Write yes or no for each rating, in lowercase, and the minutes as described "
                            + "under \"How to write the minutes\". Leave usage-before or usage-after blank if you have no "
                            + "reading; usage-meter-unit is always needed."),
                    "The alternative is a copy of ratings-template.json",
                    "Rationale ratings: 20 entries, not timed. Open rationales.html");
            assertThat(index).doesNotContain("minutes as a number", "from opening its page", "minutes:&quot;");
            if (n == 1) assertThat(index).contains(PilotReviewSheetOperator.escape("Open flagged-pilot-06.html, time it, "
                    + "and write the minutes on the line \"flagged-review pilot-06 minutes (two decimal places):\"."))
                    // Change 8: the full page of the flagged-only packet must not be read before that timed review.
                    .containsOnlyOnce("<p>Do not open full-pilot-06.html before the flagged-only review of pilot-06: reading "
                            + "those questions first would shorten its time.</p>");
            else assertThat(index).contains("Flagged-only review: none.", "so the list has no flagged-review line.")
                    .doesNotContain("flagged-review pilot-", "would shorten its time", "before the flagged-only review");
            assertThat(index).containsOnlyOnce(PilotReviewSheetOperator.escape("Do not open a flagged page for a packet before "
                    + "you have finished that packet's full review: it shows which questions the tool selected."));
            // The steps come in the order of the list, and the list file is named before its alternative.
            assertThat(index.indexOf("Open full-pilot-01.html")).isLessThan(index.indexOf("Open full-pilot-04.html"));
            assertThat(index.indexOf("Open full-pilot-04.html")).isLessThan(index.indexOf("Open full-pilot-05.html"));
            assertThat(index.indexOf("Open full-pilot-05.html")).isLessThan(index.indexOf("Flagged-only review:"));
            assertThat(index.indexOf("Flagged-only review:")).isLessThan(index.indexOf("Open rationales.html"));
            assertThat(index.indexOf("Fill in a copy of ratings-list-template.txt")).isLessThan(index.indexOf("The alternative is"));
        }
    }

    // ---- ENG-49c change 7: the stopwatch, the minutes and the order

    @Test void theStopwatchRulesAreOnTheIndexAndOnEveryTimedPage() throws Exception {
        Shown shown = shown();
        String box = "<div class=\"box\" data-box=\"timing\">\n"
                + "<p><b>What the stopwatch covers.</b> " + PilotReviewSheetOperator.escape("Start the stopwatch when the page is "
                + "ready and you begin the first question. Stop it after you record your verdict on the last question. The "
                + "time includes reading, judging, scrolling, checking the reviewers' explanations and writing your word. "
                + "Pause the stopwatch for an interruption or a break, and resume afterwards. The rationale entries are NOT "
                + "timed.") + "</p>\n"
                + "<p><b>How to write the minutes.</b> Write decimal minutes to two decimal places. Do not round to whole "
                + "minutes. 2:30 is 2.50, 4:15 is 4.25, 6:45 is 6.75.</p>\n"
                + "<p><b>Order.</b> Do the reviews in the order listed. The order is fixed for the whole pilot.</p>\n</div>\n";
        assertThat(PilotReviewSheetOperator.timingBox()).isEqualTo(box);
        // The examples are right: seconds over sixty, to two places.
        for (String[] example : new String[][] {{"2:30", "2.50"}, {"4:15", "4.25"}, {"6:45", "6.75"}}) {
            String[] clock = example[0].split(":");
            assertThat(String.format(java.util.Locale.ROOT, "%.2f", Integer.parseInt(clock[0]) + Integer.parseInt(clock[1]) / 60.0))
                    .isEqualTo(example[1]);
            assertThat(box).contains(example[0] + " is " + example[1]);
        }
        for (String name : OUTPUT_FILES) {
            String text = read(shown.out(), name);
            // The older rule (from opening the page) is gone everywhere.
            assertThat(text).as(name).doesNotContain("from opening this page", "from opening its page",
                    "Time this review in minutes with your stopwatch");
            if (name.equals("index.html") || name.startsWith("full-") || name.startsWith("flagged-")) {
                assertThat(text).as(name).containsOnlyOnce(box);
                // Read before the first question: the rules sit above the jump list and every question.
                if (text.contains("<section")) assertThat(text.indexOf(box)).as(name).isLessThan(text.indexOf("<section"));
            } else assertThat(text).as(name).doesNotContain("data-box=\"timing\"", "Start the stopwatch");
        }
        assertThat(read(shown.out(), "rationales.html")).contains("These entries are not part of any timed review.");
    }
}
