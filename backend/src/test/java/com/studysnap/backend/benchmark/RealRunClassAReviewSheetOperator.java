package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Key-free, single-file owner page for exactly the drawn class-A pairs. */
final class RealRunClassAReviewSheetOperator {
    static final String PREFIX = "llm.benchmark.realrun.classareview.";
    private static final String CSS = "body{font:16px system-ui;max-width:78rem;margin:auto;padding:2rem;line-height:1.5}section,article{border:1px solid #ccd5dd;border-radius:.5rem;margin:1rem 0;padding:1rem}pre{white-space:pre-wrap;overflow-wrap:anywhere}li{margin:.5rem 0}";
    private static final Pattern FORBIDDEN = Pattern.compile("(?i)(?:\\b(?:baseline|candidate|luna|sol|opus|sonnet|stratum|sourcelevel|fixtureid|armkeysha256|placementsecret|drawseed)\\b|\\b(?:arm|model)\\s*[:=]|\\b(?:gpt|claude|gemini)-[a-z0-9.-]+\\b|(?:/Users/|/private/|/Volumes/|file://|[A-Za-z]:\\\\|(?:[a-z0-9_.-]+/){2,}[a-z0-9_.-]+))");
    private RealRunClassAReviewSheetOperator() {}

    static Map<String,String> systemProperties() {
        Map<String,String> result = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> result.put(name.substring(PREFIX.length()),System.getProperty(name)));
        return Map.copyOf(result);
    }
    static int run(Map<String,String> properties, PrintStream out) {
        try { out.println(render(properties)); return 0; }
        catch (Throwable failure) { out.println("classa review render REFUSED"); return 1; }
    }
    static String render(Map<String,String> properties) {
        try { return checked(properties); }
        catch (RealRunClassAReviewSupport.Refused refusal) { throw refusal; }
        catch (Throwable failure) { throw new RealRunClassAReviewSupport.Refused("Class-A review refused"); }
    }
    private static String checked(Map<String,String> properties) throws Exception {
        Path out = RealRunClassAReviewSupport.path(properties,"out");
        Path instruction = RealRunClassAReviewSupport.path(properties,"instruction");
        Path fixedInstruction=StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())
                .resolve("docs/claude-plans/2026-12-21-real-run-drivers/real-run-classa-human-instruction.md");
        if(!instruction.toRealPath().equals(fixedInstruction.toRealPath()))
            throw new RealRunClassAReviewSupport.Refused("Class-A instruction differs");
        RealRunClassAReviewSupport.outputPath(out, instruction,
                RealRunClassAReviewSupport.path(properties,"packets"),
                RealRunClassAReviewSupport.path(properties,"seal"),
                RealRunClassAReviewSupport.path(properties,"draw"),
                RealRunClassAReviewSupport.path(properties,"p"),
                RealRunClassAReviewSupport.path(properties,"s"),
                RealRunClassAReviewSupport.path(properties,"mapping"));
        String instructions = Files.readString(instruction,StandardCharsets.UTF_8);
        String instructionDigest = FreezeRecord.sha256(instruction);
        var input = RealRunClassAReviewSupport.load(properties);
        StringBuilder page = new StringBuilder("<!doctype html><html lang=\"en\"><head><meta charset=\"UTF-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'\"><style>")
                .append(CSS).append("</style><title>Class A owner review</title></head><body><h1>Class A owner review</h1><section><pre>")
                .append(esc(instructions)).append("</pre><p>Instruction SHA-256: ").append(instructionDigest).append("</p></section>");
        int cursor = 0;
        for (var pair : input.pairs()) {
            page.append("<section><h2>Pair ").append(++cursor).append("</h2><p>")
                    .append(esc(pair.workflow().replace('_',' '))).append("</p>");
            page.append("<h3>Supplied notes</h3>");
            for (JsonNode source : pair.packet().path("sourceNoteTexts")) page.append("<pre>").append(esc(source.asText())).append("</pre>");
            for (String placement : List.of("A","B")) {
                page.append("<h3>Output ").append(placement).append("</h3>");
                for (var item : input.items()) if (item.placement().equals(placement)
                        && pair.id().equals(pairOf(input,item))) {
                    page.append("<article><h4>").append(esc(item.label())).append("</h4>");
                    question(page,item.question());
                    verdict(page,"P",item.p(),input.mapping());
                    verdict(page,"S",item.s(),input.mapping());
                    page.append("</article>");
                }
                if (placement.equals("A")) page.append("<p>Record your A findings before reading B.</p>");
            }
            page.append("</section>");
        }
        page.append("<section><h2>Fill-in list</h2><p>Copy the separate list template and fill one JSON object after each label.</p><pre>");
        StringBuilder list = new StringBuilder();
        for (var item : input.items()) list.append(item.label()).append(": {}\n");
        page.append(esc(list.toString())).append("</pre></section></body></html>");
        String html = page.toString();
        String sealKeyName = ArmKeySeal.load(RealRunClassAReviewSupport.path(properties,"seal")).armKeyFileName();
        if (FORBIDDEN.matcher(html).find() || html.contains(sealKeyName)
                || html.contains(ArmKeySeal.load(RealRunClassAReviewSupport.path(properties,"seal")).armKeySha256()))
            throw new RealRunClassAReviewSupport.Refused("Review page contains protected text");
        Files.createDirectory(out,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        try {
            write(out.resolve("review.html"),html);
            write(out.resolve("scores-list-template.txt"),list.toString());
        } catch (Exception failure) {
            Files.deleteIfExists(out.resolve("review.html"));
            Files.deleteIfExists(out.resolve("scores-list-template.txt"));
            Files.deleteIfExists(out);
            throw failure;
        }
        return "classa review render PASS: pairs " + input.pairs().size() + " items " + input.items().size()
                + " instructionSha256 " + instructionDigest;
    }
    private static String pairOf(RealRunClassAReviewSupport.Inputs input,RealRunClassAReviewSupport.Item item) {
        for (var pair : input.pairs()) for (JsonNode output : pair.packet().path("outputs"))
            for (JsonNode question : output.path("items"))
                if (item.id().equals(question.path("itemId").asText())) return pair.id();
        return null;
    }
    private static void question(StringBuilder html, JsonNode q) {
        for (String field : List.of("questionFormat","question","choices","correctIndex","correctIndices",
                "acceptableAnswers","acceptableAnswerGroups","keyedAnswer","explanation","concept")) {
            JsonNode value = q.get(field);
            if (value != null && !value.isNull()) html.append("<p><strong>").append(field).append("</strong></p><pre>")
                    .append(esc(value.isTextual()?value.asText():value.toString())).append("</pre>");
        }
        JsonNode solution = q.get("workingSolution");
        if (solution != null && solution.isTextual() && !solution.asText().isBlank()) {
            html.append("<p><strong>workingSolution (for reference; do not quote from this field)</strong></p><pre>")
                    .append(esc(solution.asText())).append("</pre>");
        }
    }
    private static void verdict(StringBuilder html,String role,ClassAScoreFilesV2.Slot slot,EvidenceMapping mapping) {
        if(slot.status()!=ClassAScoreFilesV2.Status.OK) {
            html.append("<p><strong>").append(role).append(" verdict: ").append(slot.status()).append("</strong></p>");
            return;
        }
        JsonNode row=slot.row();
        html.append("<p><strong>").append(role).append(" verdict: ")
                .append(ClassAScoreSchemaV2.verdict(row,mapping)).append("</strong>");
        if (row.path("borderline").asBoolean()) html.append("; borderline");
        if (row.path("criticalType").isTextual()) html.append("; type ").append(esc(row.path("criticalType").asText()));
        html.append("</p>");
        if (row.path("rationale").isTextual()) html.append("<pre>").append(esc(row.path("rationale").asText())).append("</pre>");
    }
    private static void write(Path path,String text) throws Exception {
        Files.createFile(path,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(path,text,StandardCharsets.UTF_8);
    }
    private static String esc(String value) { return ClassBReviewSupport.escape(value); }
}
