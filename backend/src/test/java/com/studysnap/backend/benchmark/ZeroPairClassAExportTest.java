package com.studysnap.backend.benchmark;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ENG-25c-1a: a class-A export in which no scope case is paired writes only its exclusions artifacts. */
class ZeroPairClassAExportTest {
    private static final String ARM_FILE = "arm.jsonl";
    private static final String EXCLUSIONS = "arm.jsonl.exclusions.jsonl";
    private static final String MISSING = PlacementSidecar.MISSING_ARM_OUTPUT;
    private static final String ZERO_PAIR_STEP = "class-a ZERO_PAIR excluded=";
    @TempDir Path temp;

    private static List<String> names(Path directory) throws Exception {
        try (Stream<Path> children = Files.list(directory)) {
            return children.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    @Test void everyCaseWithoutAUsablePairExportsOnlyTheExclusionsFile() throws Exception {
        var built = ZeroPairFixtures.build(temp, 3, 2, ZeroPairFixtures.FRESH_FAILS);
        Path output = built.root.resolve("out");
        ClassABlindPacketExport.Export exported = built.export(output);
        assertThat(exported.itemCount()).isZero();
        assertThat(exported.packets()).isEmpty();
        assertThat(exported.armKey()).isNull();
        assertThat(exported.excluded()).containsOnlyKeys(built.ids)
                .allSatisfy((id, reason) -> assertThat(reason).isEqualTo(MISSING));
        assertThat(names(output)).containsExactly(EXCLUSIONS, EXCLUSIONS + ".sha256");
        assertThat(Files.exists(output.resolve("packets"))).isFalse();
        assertThat(Files.exists(output.resolve(ARM_FILE))).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(output.resolve(ARM_FILE)))).isFalse();
        assertThat(exported.exclusions()).isEqualTo(output.resolve(EXCLUSIONS));
        assertThat(IntegritySupport.detachedHash(exported.exclusions())).isEqualTo(exported.exclusionsSha256())
                .isEqualTo(FreezeRecord.sha256(exported.exclusions()));
        assertThat(Files.readAllLines(exported.exclusions())).hasSize(3).allSatisfy(line ->
                assertThat(line).contains("\"reason\":\"" + MISSING + "\""));
        assertThat(AdjudicatedConverter.exclusions(exported.exclusions(), exported.exclusionsSha256()))
                .containsOnlyKeys(built.ids);
    }

    @Test void aSecondExportIntoTheSameTargetIsRefused() throws Exception {
        var built = ZeroPairFixtures.build(temp, 2, 1, ZeroPairFixtures.FRESH_FAILS);
        Path output = built.root.resolve("out");
        built.export(output);
        assertThatThrownBy(() -> built.export(output))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("already exists");
        assertThat(names(output)).containsExactly(EXCLUSIONS, EXCLUSIONS + ".sha256");
    }

    @Test void aLeakReportBesideTheKeyRefusesAndNothingIsWritten() throws Exception {
        var built = ZeroPairFixtures.build(temp, 2, 1, ZeroPairFixtures.FRESH_FAILS);
        Path output = Files.createDirectories(built.root.resolve("out"));
        Files.writeString(BlindLeakRules.reportPath(output.resolve(ARM_FILE)), "private");
        assertThatThrownBy(() -> built.export(output))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("leak report");
        assertThat(names(output)).containsExactly(BlindLeakRules.reportPath(output.resolve(ARM_FILE))
                .getFileName().toString());
    }

    @Test void oneUsablePairKeepsTheSealedExport() throws Exception {
        var built = ZeroPairFixtures.build(temp, 3, 2,
                (fresh, index) -> fresh && index != 1 ? ZeroPairFixtures.Kind.FAILED : ZeroPairFixtures.Kind.GOOD);
        Path output = built.root.resolve("out");
        ClassABlindPacketExport.Export exported = built.export(output);
        assertThat(exported.itemCount()).isEqualTo(4);
        assertThat(exported.armKey()).isEqualTo(output.resolve(ARM_FILE));
        assertThat(Files.isRegularFile(exported.armKey())).isTrue();
        assertThat(Files.isRegularFile(PlacementSidecar.beside(exported.armKey()))).isTrue();
        assertThat(exported.packets()).hasSize(1);
        assertThat(exported.excluded()).containsOnlyKeys("zp-0", "zp-2");
    }

    @Test void aMalformedOutputOnlyOnTheReferenceArmDoesNotAbortAZeroPairExport() throws Exception {
        var built = ZeroPairFixtures.build(temp, 2, 2, (fresh, index) -> fresh ? ZeroPairFixtures.Kind.FAILED
                : index == 0 ? ZeroPairFixtures.Kind.MALFORMED : ZeroPairFixtures.Kind.GOOD);
        ClassABlindPacketExport.Export exported = built.export(built.root.resolve("out"));
        assertThat(exported.itemCount()).isZero();
        assertThat(exported.excluded()).containsOnlyKeys(built.ids);
        ZeroPairExports.Verified verified = ZeroPairExports.verify(built.run, built.declare(exported),
                built.bundle(built.missingReasons()), java.util.Set.of());
        assertThat(verified.scopeIds()).containsExactlyElementsOf(built.ids);
    }

    @Test void aMalformedOutputOnAPairedCaseStillRefusesTheExportBeforeWriting() throws Exception {
        var built = ZeroPairFixtures.build(temp, 2, 2, (fresh, index) -> index == 0 && !fresh
                ? ZeroPairFixtures.Kind.MALFORMED : ZeroPairFixtures.Kind.GOOD);
        Path output = built.root.resolve("out");
        assertThatThrownBy(() -> built.export(output))
                .isInstanceOf(ClassABlindPacketExport.InvalidPacket.class)
                .hasMessageContaining("explanation");
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void theOperatorPrintsZeroPairNeverPassAndTheSealOperatorRefusesThatExport() throws Exception {
        var built = ZeroPairFixtures.build(temp, 2, 1, ZeroPairFixtures.FRESH_FAILS);
        Path output = built.root.resolve("operator-out");
        Map<String, String> props = built.operatorProperties(output);
        var bytes = new ByteArrayOutputStream();
        ExportOperator.run(props, new PrintStream(bytes), Clock.systemUTC());
        String printed = bytes.toString(StandardCharsets.UTF_8);
        Path exclusions = output.resolve(EXCLUSIONS);
        assertThat(printed).startsWith(ZERO_PAIR_STEP + "2 exclusions file written beside the key (hash it from inside the mounted volume) " )
                .doesNotContain("PASS", "FAIL", "/", ".jsonl", FreezeRecord.sha256(exclusions));
        assertThat(printed.lines().count()).isEqualTo(1);
        assertThat(names(output)).containsExactly(EXCLUSIONS, EXCLUSIONS + ".sha256");

        Map<String, String> seal = new java.util.HashMap<>();
        seal.put("repo", props.get("repo"));
        seal.put("mode", "seal");
        seal.put("key", output.resolve(ARM_FILE).toString());
        seal.put("packets", output.resolve("packets").toString());
        seal.put("seal", output.resolve("seal.json").toString());
        seal.put("freeze", props.get("freeze"));
        seal.put("freezeSha256", props.get("freezeSha256"));
        seal.put("exportId", built.exportId);
        seal.put("confirm", props.get("confirm"));
        var sealBytes = new ByteArrayOutputStream();
        assertThatThrownBy(() -> ArmSealOperator.run(seal, new PrintStream(sealBytes),
                (key, packets, file, utc, sidecar) -> { throw new IllegalStateException("sealer must not run"); },
                Clock.systemUTC())).isInstanceOf(AssertionError.class);
        assertThat(sealBytes.toString(StandardCharsets.UTF_8)).startsWith("seal FAIL InvalidSealOperation");
        assertThat(Files.exists(output.resolve("seal.json"))).isFalse();
    }

    @Test void theOperatorStillPrintsPassForAPairedExport() throws Exception {
        var built = ZeroPairFixtures.build(temp, 2, 1, ZeroPairFixtures.ALL_GOOD);
        Path output = built.root.resolve("paired-out");
        var bytes = new ByteArrayOutputStream();
        ExportOperator.run(built.operatorProperties(output), new PrintStream(bytes), Clock.systemUTC());
        assertThat(bytes.toString(StandardCharsets.UTF_8)).startsWith("class-a PASS items=4 excluded=0 ")
                .doesNotContain("ZERO_PAIR");
    }
}
