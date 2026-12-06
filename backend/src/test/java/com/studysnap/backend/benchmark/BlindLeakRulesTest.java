package com.studysnap.backend.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class BlindLeakRulesTest {
    private static final String A = "{\"sourceNoteTexts\":[\"%s\"],\"outputs\":[{\"items\":[{\"question\":{\"explanation\":\"%s\"}}]}]}";
    private static final String B = "{\"fixture\":{\"question\":\"%s\",\"stratum\":\"synthetic\"},\"outputs\":[{\"output\":\"%s\"}]}";

    @Test void patternIsPinned() {
        assertThat(BlindLeakRules.CONTENT_IDENTITY.pattern()).isEqualTo(
                "(?i:\\b(?:chat)?gpt[-_.\\u2010-\\u2015\\u2212\\u00a0\\u202f ]?[0-9])"
                + "|(?i:\\b(?:BASELINE_41|BASELINE_MINI|SOL_[A-Z0-9_]+)\\b)|\\bLUNA\\b"
                + "|(?i:\\b(?:tokenCount|token_count|inputTokens|outputTokens|input_tokens|output_tokens|"
                + "reasoning_tokens|prompt_tokens|completion_tokens|total_tokens|costUsd|modelName|modelId)\\b)"
                + "|(?i:\"(?:arm|armKey|armLabel|model|modelName|modelId|route|tier|planted|plantedType|"
                + "authoringFamily|canary|severity)\"\\s*:)");
    }

    @Test void contentPathsUseNarrowIdentityRules() {
        for (String safe : List.of("Bohr model", "token economy", "baseline vital signs", "Juan Luna",
                "colloid sol", "candidate", "usage", "Claude Debussy", "Gemini", "Codex Justinian",
                "philanthropic", "OpenAI")) {
            assertThat(BlindLeakRules.scanPacketLine(A.formatted(safe, safe))).as(safe).isEmpty();
            assertThat(BlindLeakRules.scanPacketLine(B.formatted(safe, safe))).as(safe).isEmpty();
        }
        for (String leaked : List.of("gpt-4.1-mini-2025-04-14", "gpt-6-luna", "gpt-6.1-sol",
                "ChatGPT-4", "GPT\u20114.1", "gpt\u22124", "gpt\u00a04", "ｇｐｔ－４", "g\u200dp\u200dt-4",
                "BASELINE_41", "baseline_41", "BASELINE_MINI", "LUNA", "SOL_INTERACTIVE_QUIZ", "SOL_2",
                "costUsd", "inputTokens", "input_tokens", "reasoning_tokens", "prompt_tokens", "modelName",
                "\"arm\":\"LUNA\"", "\"arm\":\"candidate\"")) {
            String encoded = leaked.replace("\\", "\\\\").replace("\"", "\\\"");
            assertThat(BlindLeakRules.scanPacketLine(A.formatted(encoded, encoded)))
                    .as(leaked).extracting(BlindLeakRules.Hit::rule)
                    .contains(BlindLeakRules.Rule.CONTENT_IDENTITY);
            assertThat(BlindLeakRules.scanPacketLine(B.formatted(encoded, encoded)))
                    .as(leaked).extracting(BlindLeakRules.Hit::rule)
                    .contains(BlindLeakRules.Rule.CONTENT_IDENTITY);
        }
    }

    @Test void keysStayStrictInsideContentAndHarnessValuesStayStrict() {
        for (String name : List.of("model", "route", "tier", "severity", "usage", "inputTokenCount")) {
            assertThat(BlindLeakRules.scanPacketLine("{\"sourceNoteTexts\":[],\"outputs\":[{\"items\":[{\"question\":{\""
                    + name + "\":\"safe\"}}]}]}"))
                    .extracting(BlindLeakRules.Hit::rule).contains(BlindLeakRules.Rule.STRICT_KEY);
            assertThat(BlindLeakRules.scanPacketLine("{\"fixture\":{\"question\":{\""
                    + name + "\":\"safe\"}}}"))
                    .extracting(BlindLeakRules.Hit::rule).contains(BlindLeakRules.Rule.STRICT_KEY);
        }
        for (String packet : List.of(
                "{\"sourceNoteTexts\":[],\"itemId\":\"blind-model\"}",
                "{\"sourceNoteTexts\":[],\"placement\":\"baseline\"}",
                "{\"fixture\":{\"stratum\":\"candidate pool\"}}",
                "{\"sourceNoteTexts\":[],\"outputs\":[{\"items\":[{\"question\":{\"questionFormat\":\"model\"}}]}]}",
                "{\"unknown\":\"model\"}",
                "{\"outputs\":[{\"items\":[{\"question\":{\"explanation\":\"model\"}}]}]}",
                "{\"sourceNoteTexts\":[],\"fixture\":{},\"outputs\":[{\"items\":[{\"question\":{\"explanation\":\"model\"}}]}]}"))
            assertThat(BlindLeakRules.scanPacketLine(packet)).extracting(BlindLeakRules.Hit::rule)
                    .contains(BlindLeakRules.Rule.STRICT_VALUE);
        assertThat(BlindLeakRules.scanPacketLine("{\"fixture\":{},\"fixture\":{}}"))
                .extracting(BlindLeakRules.Hit::rule).containsExactly(BlindLeakRules.Rule.UNPARSEABLE);
    }

    @Test void sourceCustodyAndLineSplitting() throws Exception {
        Path source = Path.of("src/test/java/com/studysnap/backend/benchmark");
        String marker = ".leak" + "-abort";
        try (var files = Files.list(source)) {
            assertThat(files.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> {
                        try { return Files.readString(path).contains(marker); }
                        catch (Exception exception) { throw new RuntimeException(exception); }
                    }).map(path -> path.getFileName().toString()).toList())
                    .containsExactly("BlindLeakRules.java");
        }
        assertThat(BlindLeakRules.scanLines(List.of())).isEmpty();
        assertThat(BlindLeakRules.scanPacketLine("")).extracting(BlindLeakRules.Hit::rule)
                .containsExactly(BlindLeakRules.Rule.UNPARSEABLE);
    }
}
