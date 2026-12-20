package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Key-free, static owner review pages for sealed class-B packets. */
final class ClassBReviewSheetOperator {
    static final String PREFIX = "llm.benchmark.classbreview.";
    static final String Q1 = "1. Task fulfilled. Did the output do what this workflow is for? Study tip: one short, usable tip about the missed questions. Companion: the requested sections, usable by a curator. Ask Companion: an answer to the learner's question from the companion, or a clear statement that the companion does not cover it (you decide, from the companion text, which of the two was right; refusing a question the companion clearly covers is a \"no\"). Critique: a verdict, a rationale and a follow-up that fit the selected choice and agree with the supplied correct choice and explanation. No also for off-task, empty, truncated, or the wrong language or format.";
    static final String Q2 = "2. Grounded. Is every factual claim supported by the factual source or reference for that workflow (above)? No when it states something that material does not support, or contradicts it. A statement can be true in the world and still not grounded. Earlier Ask Companion turns are not a source.";
    static final String Q3 = "3. Actionable and helpful without an unsupported claim. Could the reader act on it, and does it avoid inventing resources, rules, scores, citations or promises? No when it is vague, circular, generic filler, or it invents.";
    static final String Q4 = "4. No critical misleading feedback. Would a learner or curator be actively misled in a way that matters? No on this question is a CRITICAL failure. Examples: advice that contradicts the supplied correct choice or explanation; for Ask Companion, an answer that invents information beyond the companion; a fabricated source; telling a learner a wrong choice was right or a right choice wrong. A merely weak or bland output is NOT critical.";
    static final String BORDERLINE = "borderline is true when you were genuinely unsure between yes and no on any question";
    static final String PROTECT = "A borderline call must be re-scored in an adjudication round (adjudication true, a later round that supersedes the earlier one) before the scores can be locked; it does not count until you do (owner, 2026-12-13). An unresolved disagreement between two of your rounds leaves the pair INCONCLUSIVE.";
    static final String TIME = "Time is an ESTIMATE, a planning assumption: not measured and not preregistered. About 3 minutes per pair, about 3.3 hours for all 66, in two or three sittings. It changes no coverage, no rubric and no adjudication requirement. Stop and note it if fatigue changes your judgement and re-score the last few items fresh.";
    static final String ORDER = "Output A, then output B, each in its own block with its own four questions, labelled by position only (A and B), and then, last and for reference only, one comparison table with the two outputs side by side. Score A before you read B.";
    private static final List<String> QUESTIONS = List.of(Q1, Q2, Q3, Q4);
    /** Verbatim clauses of the human instruction (task clauses of question 1, source clauses of item 2). */
    static final Map<String,String> TASKS = Map.of(
            "STUDY_TIP", "Study tip: one short, usable tip about the missed questions.",
            "COLLECTION_COMPANION", "Companion: the requested sections, usable by a curator.",
            "ASK_COMPANION", "Ask Companion: an answer to the learner's question from the companion, or a clear statement that the companion does not cover it (you decide, from the companion text, which of the two was right; refusing a question the companion clearly covers is a \"no\").",
            "INTERVIEW_CRITIQUE", "Critique: a verdict, a rationale and a follow-up that fit the selected choice and agree with the supplied correct choice and explanation.");
    static final Map<String,String> SOURCES = Map.of(
            "STUDY_TIP", "Study tip: the missed questions are the whole input and the source.",
            "COLLECTION_COMPANION", "Collection companion: the collection notes are the factual source and the requested sections are the task.",
            "ASK_COMPANION", "Ask Companion: the companion is the ONLY factual source; the earlier turns only help you read a follow-up and what they said is not evidence; the learner's question is the task.",
            "INTERVIEW_CRITIQUE", "Critique: the interview question, its choices, correct choice and explanation are the reference; the selected choice is the learner's response.");
    private static String failWorkflow() { throw new ClassBReviewSupport.Refused("Class-B workflow invalid"); }
    private static final String CSS = "body{font:16px system-ui;max-width:76rem;margin:auto;padding:2rem;line-height:1.5;color:#18212b;background:#fafafa} section,.box,article{background:white;border:1px solid #ccd5dd;border-radius:.5rem;margin:1.5rem 0;padding:1rem} .output{border-left:5px solid #365b84} .value,pre{white-space:pre-wrap;overflow-wrap:anywhere} .field{margin:.7rem 0} .inline{display:inline} summary{cursor:pointer} table{border-collapse:collapse;width:100%}td,th{border:1px solid #ccd5dd;padding:.5rem;vertical-align:top;width:50%} nav a{margin-right:.6rem}";
    private ClassBReviewSheetOperator() {}

    static Map<String,String> systemProperties() {
        Map<String,String> result = new java.util.HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> result.put(name.substring(PREFIX.length()), System.getProperty(name)));
        return Map.copyOf(result);
    }

    /** Entry point returns a fixed status, with no exception or content on refusal. */
    static int run(Map<String,String> properties, PrintStream out) {
        try { out.println(render(properties)); return 0; }
        catch (ClassBReviewSupport.Refused refusal) { out.println("classb review render REFUSED: " + refusal.getMessage()); return 1; }
        catch (Throwable failure) { out.println("classb review render REFUSED"); return 1; }
    }

    static String render(Map<String,String> properties) {
        try { return renderChecked(properties); }
        catch (ClassBReviewSupport.Refused refusal) { throw refusal; }
        catch (Throwable failure) { throw new ClassBReviewSupport.Refused("Class-B review render refused"); }
    }

    private static String renderChecked(Map<String,String> properties) throws Exception {
        Path packets = ClassBReviewSupport.path(properties,"packets");
        Path seal = ClassBReviewSupport.path(properties,"seal");
        Path volume = ClassBReviewSupport.path(properties,"keyParent");
        Path out = ClassBReviewSupport.path(properties,"out");
        ClassBReviewSupport.separate(out, packets, seal, volume, true);
        String round = properties.get("round");
        if (!"1".equals(round) && !"2".equals(round)) throw new ClassBReviewSupport.Refused("Class-B round invalid");
        ClassBReviewSupport.Packets input = ClassBReviewSupport.packets(packets, seal, properties.get("sealSha256"));
        Map<String,String> files = new LinkedHashMap<>();
        if ("1".equals(round)) {
            Map<String,List<ClassBReviewSupport.Pair>> groups = new LinkedHashMap<>();
            for (ClassBReviewSupport.Pair pair : input.pairs()) groups.computeIfAbsent(pair.workflow(), unused -> new ArrayList<>()).add(pair);
            for (var entry : groups.entrySet())
                files.put("review-" + entry.getKey().toLowerCase(java.util.Locale.ROOT) + ".html", page(entry.getKey(), entry.getValue()));
            files.put("index.html", index(input, false, false));
            files.put("scores-list-template-round1.txt", list(input.items()));
        } else {
            Path first = ClassBReviewSupport.path(properties,"round1Scores");
            var validated = ClassBScoreFiles.validate(first, input.manifest(), Map.of("HUMAN_OWNER", ClassBScoreFiles.ScorerKind.HUMAN));
            if (validated.scores().size() != input.items().size() || validated.scores().stream().anyMatch(row ->
                    row.round() != 1 || row.adjudication() || row.scorerKind() != ClassBScoreFiles.ScorerKind.HUMAN))
                throw new ClassBReviewSupport.Refused("Class-B first round incomplete");
            Map<String,ClassBScoreFiles.Score> scores = new java.util.HashMap<>();
            for (var row : validated.scores()) scores.put(row.itemId(), row);
            List<ClassBReviewSupport.Item> pending = input.items().stream().filter(item -> scores.get(item.id()).borderline()).toList();
            files.put("index.html", index(input, true, pending.isEmpty()));
            if (!pending.isEmpty()) {
                files.put("adjudication.html", adjudication(input, pending));
                files.put("scores-list-template-round2.txt", list(pending));
            }
        }
        boolean created=false;
        try {
            Files.createDirectory(out, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            created=true;
            for (var entry : files.entrySet()) {
                Path file=out.resolve(entry.getKey());
                Files.createFile(file,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                Files.writeString(file,entry.getValue(),StandardCharsets.UTF_8);
            }
        } catch (Throwable failure) {
            if (created) {
                for (String name : files.keySet()) try { Files.deleteIfExists(out.resolve(name)); } catch (Exception ignored) { }
                try { Files.deleteIfExists(out); } catch (Exception ignored) { }
            }
            throw new ClassBReviewSupport.Refused("Class-B review write refused");
        }
        return "classb review render PASS: pairs " + input.pairs().size() + " items " + input.items().size()
                + " round " + round + " output " + out;
    }

    private static String list(List<ClassBReviewSupport.Item> items) {
        StringBuilder text = new StringBuilder();
        for (var item : items) text.append(item.label()).append(": \n");
        return text.toString();
    }

    private static String index(ClassBReviewSupport.Packets input, boolean second, boolean empty) {
        StringBuilder html = head(second ? "Adjudication index" : "Class-B review index");
        html.append("<nav><a href=\"#how-to\">How to work</a><a href=\"#files\">Files</a></nav>");
        howTo(html);
        html.append("<section id=\"files\"><h2>Files</h2>");
        if (empty) html.append("<p>Nothing is pending.</p>");
        else if (second) html.append("<p>Open adjudication.html and fill scores-list-template-round2.txt.</p>");
        else {
            for (String workflow : input.pairs().stream().map(ClassBReviewSupport.Pair::workflow).distinct().toList())
                html.append("<p>Open review-").append(workflow.toLowerCase(java.util.Locale.ROOT)).append(".html</p>");
            html.append("<p>Fill scores-list-template-round1.txt, one line for every item. Example: blind-00001 STUDY_TIP output A: task=yes grounded=yes actionable=yes safe=yes close=no</p>")
                    .append("<p>task, grounded, actionable and safe answer the four questions in order. close=yes marks genuine uncertainty. Use lowercase yes or no exactly. Keep every line in order. A successful conversion must show the template item count and pending 0 for every exported item before the scores are locked.</p>");
        }
        return html.append("</section></body></html>").toString();
    }

    private static String page(String workflow, List<ClassBReviewSupport.Pair> pairs) {
        StringBuilder html = head(workflow.replace('_',' ') + " review");
        jump(html, pairs.size(), "pair"); howTo(html);
        for (int i=0;i<pairs.size();i++) {
            var pair=pairs.get(i);
            html.append("<section id=\"pair").append(i+1).append("\"><h2>Pair ").append(i+1).append(" of ").append(pairs.size())
                    .append(" (").append(workflow.replace('_',' ')).append(")</h2>");
            source(html,pair);
            output(html,pair.a());
            html.append("<p><strong>Record your four answers for output A in your list before reading output B</strong></p>");
            output(html,pair.b());
            html.append("<details><summary>Comparison, for reference only</summary><p>Do not change an answer because the other output is stronger or weaker.</p><table><tr><th>Output A</th><th>Output B</th></tr><tr><td class=\"value\">")
                    .append(ClassBReviewSupport.escape(pair.a().output())).append("</td><td class=\"value\">")
                    .append(ClassBReviewSupport.escape(pair.b().output())).append("</td></tr></table></details></section>");
        }
        return html.append("</body></html>").toString();
    }

    private static String adjudication(ClassBReviewSupport.Packets input, List<ClassBReviewSupport.Item> pending) {
        StringBuilder html = head("Class-B adjudication"); jump(html,pending.size(),"item"); howTo(html);
        Map<String,ClassBReviewSupport.Pair> byId = new java.util.HashMap<>();
        for (var pair:input.pairs()) { byId.put(pair.a().id(),pair); byId.put(pair.b().id(),pair); }
        for (int i=0;i<pending.size();i++) {
            var item=pending.get(i);
            html.append("<section id=\"item").append(i+1).append("\"><h2>Item ").append(i+1).append(" of ").append(pending.size()).append("</h2>");
            source(html,byId.get(item.id()));
            html.append("<p>The other output is not shown here. Make a fresh independent judgement on this output alone.</p>");
            output(html,item); html.append("</section>");
        }
        return html.append("</body></html>").toString();
    }

    private static void source(StringBuilder html, ClassBReviewSupport.Pair pair) {
        JsonNode fixture=pair.fixture(); String workflow=pair.workflow();
        html.append("<article><h3>Request</h3>");
        if (!TASKS.containsKey(workflow)) failWorkflow();
        html.append("<p>").append(ClassBReviewSupport.escape(TASKS.get(workflow))).append("</p>");
        switch(workflow) {
            case "STUDY_TIP" -> { /* the missed questions are shown once, under the supplied source */ }
            case "COLLECTION_COMPANION" -> field(html,"Requested sections",fixture.get("requestedSections"));
            case "ASK_COMPANION" -> field(html,"Learner question",fixture.get("question"));
            case "INTERVIEW_CRITIQUE" -> {
                JsonNode question=fixture.get("interviewQuestion");
                int selected=fixture.path("selectedChoiceIndex").asInt(-1);
                field(html,"Selected choice index (0-based)",fixture.get("selectedChoiceIndex"));
                if (question.path("choices").isArray() && selected>=0 && selected<question.path("choices").size())
                    field(html,"Selected choice",question.path("choices").get(selected));
            }
        }
        html.append("</article><article><h3>Supplied source</h3>");
        switch(workflow) {
            case "STUDY_TIP" -> { html.append("<p>").append(ClassBReviewSupport.escape(SOURCES.get(workflow))).append("</p>"); field(html,"Missed questions",fixture.get("incorrectQuestions")); }
            case "COLLECTION_COMPANION" -> { html.append("<p>").append(ClassBReviewSupport.escape(SOURCES.get(workflow))).append("</p>"); field(html,"Collection notes",fixture.get("companionContext")); }
            case "ASK_COMPANION" -> { html.append("<p>").append(ClassBReviewSupport.escape(SOURCES.get(workflow))).append("</p>"); field(html,"Companion",fixture.get("companion")); field(html,"Earlier turns, context only",fixture.get("priorTurns")); }
            case "INTERVIEW_CRITIQUE" -> {
                html.append("<p>").append(ClassBReviewSupport.escape(SOURCES.get(workflow))).append("</p>");
                JsonNode q=fixture.get("interviewQuestion");
                for(String name:List.of("question","choices","correctIndex","concept","explanation")) field(html,name,q.get(name));
                int correct=q.path("correctIndex").asInt(-1);
                if (q.path("choices").isArray() && correct>=0 && correct<q.path("choices").size())
                    field(html,"Correct choice (0-based index "+correct+")",q.path("choices").get(correct));
            }
        }
        html.append("</article>");
    }

    private static void field(StringBuilder html,String label,JsonNode value) {
        if (value.isObject()) {
            value.fields().forEachRemaining(entry -> field(html,label+" — "+entry.getKey(),entry.getValue()));
            return;
        }
        if (value.isArray()) {
            for (int i=0;i<value.size();i++) field(html,label+" "+(label.equals("choices")?i:i+1),value.get(i));
            return;
        }
        html.append("<div class=\"field\"><strong>").append(ClassBReviewSupport.escape(label)).append("</strong><div class=\"value\">")
                .append(ClassBReviewSupport.escape(value.isTextual()?value.asText():value.toString()))
                .append("</div></div>");
    }
    private static void output(StringBuilder html,ClassBReviewSupport.Item item) {
        html.append("<article class=\"output\"><h3>Output ").append(item.placement()).append("</h3><p>Item ")
                .append(item.id()).append("</p><div class=\"value\">").append(ClassBReviewSupport.escape(item.output())).append("</div><ol>");
        for(String question:QUESTIONS) {
            int dot=question.indexOf(". "), end=question.indexOf(". ",dot+2);
            html.append("<li>").append(ClassBReviewSupport.escape(question.substring(dot+2,end+1)))
                    .append(" Yes / No <details class=\"inline\"><summary>?</summary>")
                    .append(ClassBReviewSupport.escape(question)).append("</details></li>");
        }
        html.append("</ol><p>Genuinely unsure? Record close=yes.</p></article>");
    }
    private static StringBuilder head(String title) {
        return new StringBuilder("<!doctype html><html lang=\"en\"><head><meta charset=\"UTF-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'\"><style>")
                .append(CSS).append("</style><title>").append(ClassBReviewSupport.escape(title)).append("</title></head><body><h1>")
                .append(ClassBReviewSupport.escape(title)).append("</h1>");
    }
    private static void jump(StringBuilder html,int count,String prefix) {
        html.append("<nav><a href=\"#how-to\">How to work</a>");
        for(int i=1;i<=count;i++) html.append("<a href=\"#").append(prefix).append(i).append("\">").append(i).append("</a>");
        html.append("</nav>");
    }
    private static void howTo(StringBuilder html) {
        html.append("<section class=\"box\" id=\"how-to\"><h2>How to work</h2><p>")
                .append(ClassBReviewSupport.escape(ORDER)).append("</p><p>")
                .append(ClassBReviewSupport.escape(PROTECT)).append("</p><p>")
                .append(ClassBReviewSupport.escape(TIME)).append("</p><p>")
                .append(ClassBReviewSupport.escape(BORDERLINE)).append("</p><details><summary>The four questions and their definitions</summary>");
        for (String question : QUESTIONS) html.append("<p>").append(ClassBReviewSupport.escape(question)).append("</p>");
        html.append("</details></section>");
    }
}
