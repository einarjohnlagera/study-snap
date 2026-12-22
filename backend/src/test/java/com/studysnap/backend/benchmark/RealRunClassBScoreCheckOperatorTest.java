package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Key-free, property-driven score-file check for ENG-57. Prints counts only. */
class RealRunClassBScoreCheckOperatorTest {
    private static final String PREFIX = "llm.benchmark.realrun.";
    @TempDir Path temp;

    @Test void checkRealFilesWhenPropertiesArePresent() throws Exception {
        if (System.getProperty(PREFIX + "packets") == null) return;
        Path packets = Path.of(System.getProperty(PREFIX + "packets"));
        Path seal = Path.of(System.getProperty(PREFIX + "seal"));
        String digest = System.getProperty(PREFIX + "sealSha256");
        Path p = Path.of(System.getProperty(PREFIX + "p"));
        Path s = Path.of(System.getProperty(PREFIX + "s"));
        Path scores = Path.of(System.getProperty(PREFIX + "scores"));
        var manifest = ClassBReviewSupport.packets(packets, seal, digest).manifest();
        check(p, s, scores, manifest, RealRunDeclaredMissing.load(System.getProperty(PREFIX + "missing")));
    }

    static void check(Path p, Path s, Path scores, List<ClassBScoreFiles.BlindItem> manifest) {
        check(p, s, scores, manifest, RealRunDeclaredMissing.NONE);
    }

    static void check(Path p, Path s, Path scores, List<ClassBScoreFiles.BlindItem> manifest,
                      RealRunDeclaredMissing missing) {
        var pRows = ClassBScoreFiles.validate(p, manifest,
                Map.of("MODEL_P", ClassBScoreFiles.ScorerKind.MODEL)).scores();
        var sRows = ClassBScoreFiles.validate(s, manifest,
                Map.of("MODEL_S", ClassBScoreFiles.ScorerKind.MODEL)).scores();
        var all = ClassBScoreFiles.validate(scores, manifest,
                Map.of("MODEL_P", ClassBScoreFiles.ScorerKind.MODEL,
                       "MODEL_S", ClassBScoreFiles.ScorerKind.MODEL,
                       "HUMAN_OWNER", ClassBScoreFiles.ScorerKind.HUMAN,
                       "HUMAN_ADJUDICATOR", ClassBScoreFiles.ScorerKind.HUMAN)).scores();
        var expected = manifest.stream().map(ClassBScoreFiles.BlindItem::itemId)
                .collect(java.util.stream.Collectors.toSet());
        var pIds = pRows.stream().map(ClassBScoreFiles.Score::itemId).collect(java.util.stream.Collectors.toSet());
        var sIds = sRows.stream().map(ClassBScoreFiles.Score::itemId).collect(java.util.stream.Collectors.toSet());
        if (pRows.size() != pIds.size() || sRows.size() != sIds.size()
                || !RealRunDeclaredMissing.covers(expected, pIds, missing.p())
                || !RealRunDeclaredMissing.covers(expected, sIds, missing.s())
                || !all.containsAll(pRows) || !all.containsAll(sRows))
            throw new ClassBScoreFiles.InvalidScore("Real-run score coverage differs");
        System.out.println("real-run class-B scores PASS items=" + manifest.size()
                + " p=" + pRows.size() + " s=" + sRows.size() + " merged=" + all.size()
                + " missingP=" + missing.p().size() + " missingS=" + missing.s().size());
    }

    private ObjectNode row(ClassBScoreFiles.BlindItem item, String scorer) {
        ObjectNode node = IntegritySupport.JSON.createObjectNode();
        node.put("itemId", item.itemId()).put("workflow", item.workflow().name()).put("round", 1)
                .put("scorerId", scorer).put("scorerKind", "MODEL").put("taskFulfilled", true)
                .put("grounded", true).put("actionable", true).put("noCriticalMisleading", true)
                .put("critical", false).putNull("reasonCode");
        node.put("borderline", false).put("adjudication", false);
        return node;
    }

    @Test void syntheticFilesRejectUnknownIdAndMissingCoverage() throws Exception {
        var manifest = List.of(new ClassBScoreFiles.BlindItem("blind-00001",
                        ClassBCaseManifest.Workflow.STUDY_TIP, false),
                new ClassBScoreFiles.BlindItem("blind-00002",
                        ClassBCaseManifest.Workflow.STUDY_TIP, false));
        Path p = temp.resolve("P.jsonl"), s = temp.resolve("S.jsonl"), merged = temp.resolve("scores.jsonl");
        write(p, List.of(row(manifest.get(0), "MODEL_P"), row(manifest.get(1), "MODEL_P")));
        write(s, List.of(row(manifest.get(0), "MODEL_S"), row(manifest.get(1), "MODEL_S")));
        List<String> lines = new ArrayList<>(Files.readAllLines(p));
        lines.addAll(Files.readAllLines(s));
        Files.write(merged, lines);
        check(p, s, merged, manifest);
        write(p, List.of(row(manifest.get(0), "MODEL_P")));
        assertThatThrownBy(() -> check(p, s, merged, manifest))
                .isInstanceOf(ClassBScoreFiles.InvalidScore.class);
        write(p, List.of(row(manifest.get(0), "MODEL_P"),
                row(new ClassBScoreFiles.BlindItem("blind-99999",
                        ClassBCaseManifest.Workflow.STUDY_TIP, false), "MODEL_P")));
        assertThatThrownBy(() -> check(p, s, merged, manifest))
                .isInstanceOf(ClassBScoreFiles.InvalidScore.class);
        assertThat(Files.readAllLines(merged)).hasSize(4);
        write(p, List.of(row(manifest.get(0), "MODEL_P")));
        check(p, s, merged, manifest, new RealRunDeclaredMissing(java.util.Set.of("blind-00002"), java.util.Set.of()));
        var wrongScorer = new RealRunDeclaredMissing(java.util.Set.of(), java.util.Set.of("blind-00002"));
        assertThatThrownBy(() -> check(p, s, merged, manifest, wrongScorer))
                .isInstanceOf(ClassBScoreFiles.InvalidScore.class);
    }

    private void write(Path file, List<ObjectNode> rows) throws Exception {
        List<String> lines = new ArrayList<>();
        for (ObjectNode row : rows) lines.add(IntegritySupport.JSON.writeValueAsString(row));
        Files.write(file, lines);
    }
}
