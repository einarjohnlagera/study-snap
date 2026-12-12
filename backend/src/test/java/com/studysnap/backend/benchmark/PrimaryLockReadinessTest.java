package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Copies the synthetic class-B packet and score shape from TwoLockSequenceTest. */
class PrimaryLockReadinessTest {
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String REASON_CODE = "reasonCode";
    private static final String FINDINGS_DIR = "findings";
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    @TempDir Path temp;

    private Path packets() {
        BlindReviewFixtures.classBAll(temp, false);
        return temp.resolve("packets");
    }
    private static String score(ClassBScoreFiles.BlindItem item, int round, boolean critical) {
        ObjectNode row = IntegritySupport.JSON.createObjectNode();
        row.put("itemId", item.itemId()).put("workflow", item.workflow().name())
                .put("round", round).put("scorerId", HUMAN).put("scorerKind", "HUMAN")
                .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                .put("noCriticalMisleading", !critical).put("critical", critical)
                .put("borderline", false).put("adjudication", false);
        if (critical) row.put(REASON_CODE, "CRITICAL_MISLEADING");
        else row.putNull(REASON_CODE);
        return row.toString();
    }
    private static Path scores(Path dir, List<ClassBScoreFiles.BlindItem> items) throws Exception {
        Files.createDirectories(dir);
        Path file = dir.resolve("scores.jsonl");
        Files.write(file, items.stream().map(item -> score(item, 1, false)).toList());
        return file;
    }

    @Test void completeHumanCoveragePasses() throws Exception {
        Path packets = packets();
        Path scores = scores(temp.resolve(FINDINGS_DIR), ReserveDecisionRecord.manifestFromPackets(packets));
        PrimaryLockReadiness.asValidator(packets, scores, SCORERS).validate(List.of(scores));
    }

    @Test void oneUnscoredPrimaryItemRefuses() throws Exception {
        Path packets = packets();
        var items = ReserveDecisionRecord.manifestFromPackets(packets);
        Path scores = scores(temp.resolve(FINDINGS_DIR), items.subList(1, items.size()));
        assertThatThrownBy(() -> PrimaryLockReadiness.asValidator(packets, scores, SCORERS)
                .validate(List.of(scores))).isInstanceOf(ClassBScoreFiles.MissingHumanCoverage.class);
    }

    @Test void reserveItemInPrimaryManifestRefuses() throws Exception {
        Path packets = packets();
        Path file = packets.resolve("STUDY_TIP.jsonl");
        String text = Files.readString(file);
        Files.writeString(file, text.replace("\"reserve\":false", "\"reserve\":true"));
        Path scores = scores(temp.resolve(FINDINGS_DIR), ReserveDecisionRecord.manifestFromPackets(packets));
        assertThatThrownBy(() -> PrimaryLockReadiness.asValidator(packets, scores, SCORERS)
                .validate(List.of(scores))).isInstanceOf(InvalidEvidence.class);
    }

    @Test void pendingDisagreementWithHumanScoresIsAllowed() throws Exception {
        Path packets = packets();
        var items = ReserveDecisionRecord.manifestFromPackets(packets);
        Path scores = scores(temp.resolve(FINDINGS_DIR), items);
        List<String> lines = new ArrayList<>(Files.readAllLines(scores));
        lines.add(score(items.getFirst(), 2, true));
        Files.write(scores, lines);
        // primaryUnresolved deliberately keeps this primary eligible for a coverage-only lock.
        PrimaryLockReadiness.asValidator(packets, scores, SCORERS).validate(List.of(scores));
    }

    @Test void borderlinePrimaryHumanScoreRequiresAdjudication() throws Exception {
        Path packets = packets();
        var items = ReserveDecisionRecord.manifestFromPackets(packets);
        Path scores = scores(temp.resolve(FINDINGS_DIR), items);
        List<String> lines = new ArrayList<>(Files.readAllLines(scores));
        ObjectNode first = (ObjectNode) IntegritySupport.JSON.readTree(lines.getFirst());
        first.put("borderline", true);
        lines.set(0, first.toString());
        Files.write(scores, lines);
        assertThatThrownBy(() -> PrimaryLockReadiness.asValidator(packets, scores, SCORERS)
                .validate(List.of(scores))).isInstanceOf(ClassBScoreFiles.MissingHumanCoverage.class)
                .hasMessageContaining("Pending primary human score");
    }
}
