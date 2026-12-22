package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in, synthetic-only comparison of the two class-A score validators. A row the Python scoring driver accepts is
 * final, so Java refusing it later cannot be repaired. Input: the file written by xcheck_classa.py.
 */
class RealRunClassAXcheckOperatorTest {
    @Test void everyRowPythonAcceptsIsAcceptedByJava() throws Exception {
        String file = System.getProperty("llm.benchmark.realrun.classa.xcheck");
        if (file == null) return;
        EvidenceMapping mapping = EvidenceMapping.load(RealRunClassAFixtures.mapping());
        List<ClassAScoreSchemaV2.PacketQuestion> packets = new ArrayList<>();
        Map<String, Integer> refusedByJavaOnly = new TreeMap<>();
        long both = 0;
        long neither = 0;
        long javaOnly = 0;
        long pythonOnly = 0;
        List<String> javaOnlyRows = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(Path.of(file), StandardCharsets.UTF_8)) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                JsonNode node = IntegritySupport.JSON.readTree(line);
                if (node.has("question")) {
                    List<String> sources = new ArrayList<>();
                    node.path("sources").forEach(source -> sources.add(source.asText()));
                    packets.add(new ClassAScoreSchemaV2.PacketQuestion(node.get("question"), sources));
                    continue;
                }
                boolean python = node.path("python").asBoolean();
                String reason = refusal(node, packets.get(node.path("packet").asInt()), mapping);
                if (python && reason == null) both++;
                else if (python) {
                    pythonOnly++;
                    refusedByJavaOnly.merge(reason, 1, Integer::sum);
                } else if (reason == null) {
                    javaOnly++;
                    javaOnlyRows.add(line);
                }
                else neither++;
            }
        }
        Files.write(Path.of(file + ".java-only"), javaOnlyRows, StandardCharsets.UTF_8);
        System.out.println("class-A xcheck both=" + both + " neither=" + neither + " javaOnly=" + javaOnly
                + " pythonOnly=" + pythonOnly + " " + refusedByJavaOnly);
        assertThat(both).isPositive();
        assertThat(refusedByJavaOnly).isEmpty();
    }

    private static String refusal(JsonNode node, ClassAScoreSchemaV2.PacketQuestion packet, EvidenceMapping mapping) {
        try {
            JsonNode row = ClassAScoreSchemaV2.parse(node.path("row").asText());
            ClassAScoreSchemaV2.validate(row, packet, mapping);
            return null;
        } catch (RuntimeException exception) {
            return "packet " + node.path("packet").asInt() + ": " + exception.getMessage();
        }
    }
}
