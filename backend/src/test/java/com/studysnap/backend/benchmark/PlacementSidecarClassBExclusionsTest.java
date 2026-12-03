package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlacementSidecarClassBExclusionsTest {
    private static final String EXPORT_ID = "CLASS_B_PRIMARY";
    private static final String ALLOWED = PlacementSidecar.MISSING_ARM_OUTPUT;
    private static final String GROUP_ID = "case-1";
    private static final String CASE_TWO = "case-2";
    private static final String CASE_THREE = "case-3";
    private static final String SHORT_DELIVERY = "SHORT_DELIVERY";
    @TempDir Path temp;

    private PlacementSidecar.Reveal reveal(String kind, List<PlacementSidecar.Excluded> excluded) {
        PlacementSecret secret = PlacementSecretTest.fixed();
        return new PlacementSidecar.Reveal(PlacementSidecar.SCHEMA_VERSION, kind, EXPORT_ID,
                secret.commitment(), secret, "test", "BASELINE", "CANDIDATE",
                List.of(new PlacementSidecar.Group("STUDY_TIP", List.of(GROUP_ID))), excluded, null);
    }

    private Path write(Path root, PlacementSidecar.Reveal reveal) throws Exception {
        Files.createDirectories(root);
        Path sidecar = root.resolve("key.jsonl.placement.json");
        PlacementSidecar.write(sidecar, reveal, PlacementSidecar.FILE_WRITER);
        return sidecar;
    }

    private Path handWritten(Path root, PlacementSidecar.Reveal reveal) throws Exception {
        Path sidecar = write(root, reveal);
        ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(sidecar));
        Files.write(sidecar, IntegritySupport.JSON.writeValueAsBytes(node));
        return sidecar;
    }

    @Test void classBAllowedRowsRoundTripAndOpenThroughRealSeal() throws Exception {
        List<PlacementSidecar.Excluded> rows = List.of(
                new PlacementSidecar.Excluded(CASE_TWO, ALLOWED),
                new PlacementSidecar.Excluded(CASE_THREE, ALLOWED));
        Path root = temp.resolve("allowed");
        Path sidecar = handWritten(root, reveal(PlacementSidecar.CLASS_B, rows));
        assertThat(PlacementSidecar.load(sidecar).excluded()).containsExactlyElementsOf(rows);
        Path packets = Files.createDirectory(root.resolve("packets"));
        Files.writeString(packets.resolve("STUDY_TIP.jsonl"), "{}\n");
        Path key = root.resolve("key.jsonl");
        Files.writeString(key, "{\"itemId\":\"blind-00001\",\"workflow\":\"STUDY_TIP\","
                + "\"caseId\":\"case-1\",\"arm\":\"BASELINE\",\"reserve\":false}\n"
                + "{\"itemId\":\"blind-00002\",\"workflow\":\"STUDY_TIP\","
                + "\"caseId\":\"case-1\",\"arm\":\"CANDIDATE\",\"reserve\":false}\n");
        Path seal = root.resolve("seal.json");
        ArmKeySeal.seal(key, packets, seal, ArmKeyGateFixtures.SEALED, PlacementSidecar.beside(key));
        Path finding = ArmKeyGateFixtures.findings(root);
        Path lock = ArmKeyGateFixtures.lock(root, seal, finding, LockRecord.Kind.PRIMARY);
        var opened = ArmKeyAccess.open(key, seal,
                List.of(ArmKeyGateFixtures.binding(lock, seal, finding)), Set.of(LockRecord.Kind.PRIMARY),
                root.resolve("access.jsonl"), ArmKeyGateFixtures.OPENED, "class-B exclusion test");
        assertThat(opened.placement().excluded()).containsExactlyElementsOf(rows);
        ObjectNode edited = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(sidecar));
        ((ObjectNode) edited.path("excluded").get(0)).put("reason", SHORT_DELIVERY);
        Files.write(sidecar, IntegritySupport.JSON.writeValueAsBytes(edited));
        assertThatThrownBy(() -> ArmKeyAccess.open(key, seal,
                List.of(ArmKeyGateFixtures.binding(lock, seal, finding)), Set.of(LockRecord.Kind.PRIMARY),
                root.resolve("access.jsonl"), ArmKeyGateFixtures.OPENED, "edited exclusion test"))
                .isInstanceOf(ArmKeySeal.SealBroken.class);
    }

    @Test void oneAllowedRowAndInvalidRowsHaveExactBoundaries() throws Exception {
        assertThat(PlacementSidecar.load(write(temp.resolve("one-allowed"), reveal(PlacementSidecar.CLASS_B,
                List.of(new PlacementSidecar.Excluded(CASE_TWO, ALLOWED))))).excluded())
                .containsExactly(new PlacementSidecar.Excluded(CASE_TWO, ALLOWED));
        List<List<PlacementSidecar.Excluded>> invalid = List.of(
                List.of(new PlacementSidecar.Excluded(CASE_TWO, SHORT_DELIVERY)),
                java.util.Collections.singletonList(new PlacementSidecar.Excluded(CASE_TWO, null)),
                List.of(new PlacementSidecar.Excluded(CASE_TWO, " ")),
                List.of(new PlacementSidecar.Excluded(CASE_TWO, "missing_arm_output")),
                List.of(new PlacementSidecar.Excluded(CASE_TWO, "MISSING_ARM_OUTPUT_EXTRA")),
                List.of(new PlacementSidecar.Excluded(CASE_TWO, ALLOWED), new PlacementSidecar.Excluded(CASE_TWO, ALLOWED)),
                List.of(new PlacementSidecar.Excluded(" ", ALLOWED)),
                java.util.Collections.singletonList(new PlacementSidecar.Excluded(null, ALLOWED)),
                List.of(new PlacementSidecar.Excluded(CASE_THREE, ALLOWED), new PlacementSidecar.Excluded(CASE_TWO, ALLOWED)),
                List.of(new PlacementSidecar.Excluded(GROUP_ID, ALLOWED)),
                List.of(new PlacementSidecar.Excluded(CASE_TWO, ALLOWED),
                        new PlacementSidecar.Excluded(CASE_THREE, SHORT_DELIVERY)));
        int index = 0;
        for (List<PlacementSidecar.Excluded> rows : invalid) {
            Path root = temp.resolve("invalid-" + index++);
            PlacementSidecar.Reveal bad = reveal(PlacementSidecar.CLASS_B, rows);
            Path sidecar = root.resolve("key.jsonl.placement.json");
            assertThatThrownBy(() -> write(root, bad)).isInstanceOf(InvalidPlacementSeal.class);
            Path valid = write(root, reveal(PlacementSidecar.CLASS_B, List.of()));
            ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(valid));
            var excluded = node.putArray("excluded");
            for (PlacementSidecar.Excluded row : rows)
                excluded.addObject().put("caseId", row.caseId()).put("reason", row.reason());
            Files.write(sidecar, IntegritySupport.JSON.writeValueAsBytes(node));
            assertThatThrownBy(() -> PlacementSidecar.load(sidecar)).isInstanceOf(InvalidPlacementSeal.class);
            Path packets = Files.createDirectory(root.resolve("packets"));
            Files.writeString(packets.resolve("STUDY_TIP.jsonl"), "{}\n");
            Path key = root.resolve("key.jsonl");
            Files.writeString(key, "{}\n");
            Path seal = root.resolve("seal.json");
            assertThatThrownBy(() -> ArmKeySeal.seal(key, packets, seal, ArmKeyGateFixtures.SEALED, sidecar))
                    .isInstanceOf(ArmKeySeal.SealBroken.class);
        }
    }

    @Test void emptyClassBAndClassAReasonsKeepTheirRules() throws Exception {
        assertThat(PlacementSidecar.load(write(temp.resolve("empty"), reveal(PlacementSidecar.CLASS_B, List.of())))
                .excluded()).isEmpty();
        List<PlacementSidecar.Excluded> classA = List.of(new PlacementSidecar.Excluded(CASE_TWO, ALLOWED),
                new PlacementSidecar.Excluded(CASE_THREE, SHORT_DELIVERY),
                new PlacementSidecar.Excluded("case-4", "OTHER_REASON"));
        assertThat(PlacementSidecar.load(write(temp.resolve("class-a"), reveal(PlacementSidecar.CLASS_A, classA)))
                .excluded()).containsExactlyElementsOf(classA);
        assertThatThrownBy(() -> write(temp.resolve("class-a-null"), reveal(PlacementSidecar.CLASS_A,
                List.of(new PlacementSidecar.Excluded(CASE_TWO, null)))))
                .isInstanceOf(InvalidPlacementSeal.class);
        assertThatThrownBy(() -> write(temp.resolve("class-a-blank"), reveal(PlacementSidecar.CLASS_A,
                List.of(new PlacementSidecar.Excluded(CASE_TWO, " ")))))
                .isInstanceOf(InvalidPlacementSeal.class);
    }
}
