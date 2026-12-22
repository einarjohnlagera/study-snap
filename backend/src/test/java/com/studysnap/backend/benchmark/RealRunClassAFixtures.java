package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Synthetic-only files shared by the new operator tests. */
final class RealRunClassAFixtures {
    static final String STEM = "NOTE_ADAPTIVE";
    static final String CLOCK = "2026-12-21T00:00:00Z";
    static final List<String> STEMS = List.of("NOTE_ADAPTIVE", "PLAN_ADAPTIVE", "TEACHER_QUIZ",
            "BOARD_EXAM_DIRECT", "INTERVIEW_PRACTICE", "LONG_EXAM_DIRECT",
            "LONG_EXAM_LONG_EXAM_POOL", "LONG_EXAM_BOARD_EXAM_POOL");
    private RealRunClassAFixtures() {}

    static Path dump() {
        return StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())
                .resolve("docs/claude-plans/2026-12-21-real-run-drivers/_synthetic/dump-A");
    }
    static Path mapping() {
        return StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())
                .resolve("backend/src/test/java/com/studysnap/backend/benchmark/evidence-mapping.json");
    }
    static Path scores(Path temp, String role) throws Exception {
        List<String> lines = new ArrayList<>();
        for (String id : List.of("blind-00001", "blind-00002"))
            lines.add(clean(id, role).toString());
        Path file = temp.resolve(role + ".jsonl");
        Files.write(file, lines);
        return file;
    }
    static ObjectNode clean(String id, String role) {
        ObjectNode row = IntegritySupport.JSON.createObjectNode();
        row.put("schemaVersion", 2).put("id", id).put("reviewerId", "reviewer-" + role)
                .put("invocationId", role + "-run").put("scorerRole", role)
                .put("factuallyCorrect", "YES").put("grounding", "GROUNDED")
                .put("critical", false).putNull("criticalType");
        row.put("modeAlignment", 4).put("cognitiveDemand", 2).put("clarity", 5)
                .put("faithfulness", 5).put("distractorPlausibility", 4)
                .put("seriousGiveaway", false).putNull("giveawayPattern");
        row.putArray("defensibleChoiceIds").add(0);
        row.put("defensibleAnswerCount", 1).put("keyDefensible", true)
                .put("ambiguityClass", "NONE").put("borderline", false)
                .putNull("rationale").putNull("rationaleQuote").putNull("rootCause").putNull("inputSpanQuote");
        return row;
    }
    static Path registry(Path temp) throws Exception {
        Path file = temp.resolve("registry.json");
        ObjectNode root = IntegritySupport.JSON.createObjectNode();
        root.put("seed", "synthetic-seed-123456789");
        var streams = root.putArray("streams");
        for (String stem : STEMS) for (String purpose : List.of("SPOT_CHECK", "EXPANSION"))
            streams.addObject().put("workflow", stem).put("purpose", purpose).put("rounds", 1);
        Files.writeString(file, root.toString());
        Files.writeString(temp.resolve("registry.json.sha256"), FreezeRecord.sha256(file) + "\n");
        return file;
    }
    static Path plan(Path temp, int count) throws Exception {
        Path file = temp.resolve("plan.json");
        ObjectNode root = IntegritySupport.JSON.createObjectNode();
        var stems = root.putArray("stems");
        for (String stem : STEMS)
            stems.addObject().put("stem", stem).put("count", stem.equals(STEM) ? count
                    : stem.startsWith("LONG_EXAM_") ? 1 : 3);
        var expansion = root.putArray("expansion");
        for (String workflow : List.of("NOTE_ADAPTIVE", "PLAN_ADAPTIVE", "TEACHER_QUIZ",
                "BOARD_EXAM_DIRECT", "INTERVIEW_PRACTICE", "LONG_EXAM")) {
            var row = expansion.addObject().put("workflow", workflow);
            var priority = row.putArray("stemPriority");
            var allocation = row.putObject("initialAllocation");
            for (String stem : STEMS) if (workflow.equals("LONG_EXAM")
                    ? stem.startsWith("LONG_EXAM_") : stem.equals(workflow)) {
                priority.add(stem);
                allocation.put(stem, workflow.equals("LONG_EXAM") ? 1 : 3);
            }
        }
        Files.writeString(file, root.toString());
        return file;
    }
    static Path invocations(Path temp, String digest) throws Exception {
        Path file = temp.resolve("invocations.jsonl");
        String started = Instant.now().plusSeconds(30).toString();
        Files.writeString(file, "{\"role\":\"P\",\"outcome\":\"PASS\",\"registrySha256\":\"" + digest
                + "\",\"startedAt\":\"" + started + "\"}\n"
                + "{\"role\":\"S\",\"outcome\":\"PASS\",\"registrySha256\":\"" + digest
                + "\",\"startedAt\":\"" + started + "\"}\n");
        return file;
    }
}
