package com.studysnap.backend.benchmark;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Synthetic seal cases; the real sealer lives at the single scanned entry point. */
class ArmSealOperatorLogicTest {
    private static final String EXPORT = "CLASS_B_PRIMARY";
    private static final String PACKETS_DIR = "packets";
    private static final String SYNTHETIC = "synthetic";
    private static final String ARM_FILE = "arm.jsonl";
    private static final String P_REPO = "repo";
    private static final String P_MODE = "mode";
    private static final String P_SEAL = "seal";
    private static final String P_FREEZE = "freeze";
    private static final String P_FREEZE_HASH = "freezeSha256";
    private static final String P_EXPORT_ID = "exportId";
    private static final String P_CONFIRM = "confirm";
    private static final String POST_SEAL_REFUSAL = "seal file exists and must not be used";
    private static final String RELATIVE = "relative";
    private static final String NONCANONICAL = "noncanonical";
    private static final String UNRESOLVED_ROOT = "unresolved-root";
    private static final String KEY_IN_PACKETS = "key-in-packets";
    private static final String MISSING_EXPORT = "missing-export";
    private static final String EMPTY_PACKETS = "empty-packets";
    private static final String EXISTING_DIGEST = "existing-digest";
    private static final String UNRESOLVED = "unresolved";
    private static final String KEY_FILE = "key.jsonl";
    private static final String CASE = "case-1";
    private static final String WORKFLOW = "STUDY_TIP";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-17T01:00:00Z"), ZoneOffset.UTC);
    @TempDir Path temp;

    private record Fixture(Map<String, String> properties, Path key, Path packets, Path seal,
            Path freeze, PlacementSecret secret) {}

    private Fixture fixture() throws Exception {
        Path root = temp.resolve("export-" + java.util.UUID.randomUUID());
        Files.createDirectories(root);
        Path output = root.resolve("output");
        Path packets = output.resolve(PACKETS_DIR);
        Path seals = root.resolve("seals");
        Files.createDirectories(seals);
        PlacementSecret secret = PlacementSecretTest.fixed();
        Path freeze = PlacementFreezeRecordTest.write(root.resolve("frozen"),
                PlacementFreezeRecordTest.record(Map.of(EXPORT, secret.commitment())));
        List<Stage1Receipt> receipts = new java.util.ArrayList<>();
        List<Path> delivered = new java.util.ArrayList<>();
        List<ClassBBlindPacketExport.Output> outputs = new java.util.ArrayList<>();
        for (ClassBScoreAggregator.Arm arm : ClassBScoreAggregator.Arm.values()) {
            String body = arm == ClassBScoreAggregator.Arm.BASELINE ? "Answer one." : "Answer two.";
            JsonNode content = IntegritySupport.JSON.getNodeFactory().textNode(body);
            DeliveredOutputs.Line line = new DeliveredOutputs.Line(CASE, WORKFLOW, arm.name(),
                    "d".repeat(64), 0, CaseArmOutcome.State.COMPLETE, null, content);
            String text = IntegritySupport.JSON.writeValueAsString(line);
            Path delivery = root.resolve(arm.name() + ".jsonl");
            Files.writeString(delivery, text + "\n");
            String lineHash = FreezeRecord.sha256(text.getBytes(StandardCharsets.UTF_8));
            Stage1Receipt.CaseRow row = new Stage1Receipt.CaseRow(CASE, WORKFLOW,
                    "d".repeat(64), CaseArmOutcome.State.COMPLETE, true, true, null,
                    BigDecimal.ONE, BigDecimal.ONE, List.of(), List.of(), lineHash, null, null);
            receipts.add(new Stage1Receipt("a".repeat(40), FreezeRecord.sha256(freeze), arm.name(),
                    SYNTHETIC, StageCapLedger.Stage.STAGE_1, Instant.EPOCH, Instant.EPOCH,
                    1, false, "c".repeat(64), List.of(row), Map.of(), FreezeRecord.sha256(delivery)));
            delivered.add(delivery);
            outputs.add(new ClassBBlindPacketExport.Output(CASE, arm, body));
        }
        var item = new ClassBCaseManifest.Case(CASE, ClassBCaseManifest.Workflow.STUDY_TIP,
                SYNTHETIC, false, LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null);
        ClassBBlindPacketExport.export(List.of(item), outputs, packets,
                output.resolve(ARM_FILE), delivered, freeze, receipts, EXPORT, secret);
        Path key = output.resolve(ARM_FILE);
        Path seal = seals.resolve("seal.json");
        Map<String, String> props = new HashMap<>();
        props.put(P_REPO, StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toString());
        props.put(P_MODE, P_SEAL);
        props.put("key", key.toString());
        props.put(PACKETS_DIR, packets.toString());
        props.put(P_SEAL, seal.toString());
        props.put(P_FREEZE, freeze.toString());
        props.put(P_FREEZE_HASH, FreezeRecord.sha256(freeze));
        props.put(P_EXPORT_ID, EXPORT);
        props.put(P_CONFIRM, EXPORT);
        return new Fixture(props, key, packets, seal, freeze, secret);
    }

    private static String run(Fixture fixture, AtomicInteger calls) {
        var bytes = new ByteArrayOutputStream();
        try {
            ArmSealOperator.run(fixture.properties(), new PrintStream(bytes), (key, packets, seal, utc, sidecar) -> {
                calls.incrementAndGet();
                return ArmSealOperatorTest.realSeal(key, packets, seal, utc, sidecar);
            }, CLOCK);
            return bytes.toString();
        } finally {
            assertThat(bytes.toString()).doesNotContain(fixture.key().getParent().getParent().toString(),
                    fixture.secret().hex());
        }
    }

    @Test void anchoredSealBindsSidecarAndFreezeWithOneKeyedStep() throws Exception {
        Fixture f = fixture();
        AtomicInteger calls = new AtomicInteger();
        String output = run(f, calls);
        ArmKeySeal.Seal seal = ArmKeySeal.load(f.seal());
        ArmKeySeal.verifyPackets(f.packets(), seal);
        assertThat(calls).hasValue(1);
        assertThat(seal.placementCommitmentSha256()).isEqualTo(f.secret().commitment());
        assertThat(seal.placementExportId()).isEqualTo(EXPORT);
        assertThat(seal.placementSidecarSha256())
                .isEqualTo(FreezeRecord.sha256(PlacementSidecar.beside(f.key())));
        assertThat(output).contains("seal PASS").doesNotContain(temp.toString(),
                f.secret().hex(), seal.armKeySha256());
    }

    @Test void invalidModeConfirmAndFreezeRefuseBeforeKeyedStep() throws Exception {
        for (String field : List.of(P_MODE, P_CONFIRM, P_FREEZE_HASH)) {
            Fixture f = fixture();
            f.properties().put(field, "wrong");
            AtomicInteger calls = new AtomicInteger();
            assertThatThrownBy(() -> run(f, calls)).isInstanceOf(AssertionError.class);
            assertThat(calls).hasValue(0);
            assertThat(Files.exists(f.seal())).isFalse();
        }
    }

    @Test void missingSidecarAndExistingSealRefuseBeforeKeyedStep() throws Exception {
        Fixture f = fixture();
        Files.delete(PlacementSidecar.beside(f.key()));
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> run(f, calls)).isInstanceOf(AssertionError.class);
        assertThat(calls).hasValue(0);
        Fixture other = fixture();
        Files.writeString(other.seal(), "occupied");
        assertThatThrownBy(() -> run(other, calls)).isInstanceOf(AssertionError.class);
        assertThat(calls).hasValue(0);
    }

    @Test void changedCommitmentIsDetectedAfterSealExists() throws Exception {
        Fixture f = fixture();
        PlacementSecret different = new PlacementSecret(new byte[32]);
        Path otherFreeze = PlacementFreezeRecordTest.write(temp.resolve("different-freeze"),
                PlacementFreezeRecordTest.record(Map.of(EXPORT, different.commitment())));
        f.properties().put(P_FREEZE, otherFreeze.toString());
        f.properties().put(P_FREEZE_HASH, FreezeRecord.sha256(otherFreeze));
        AtomicInteger calls = new AtomicInteger();
        var bytes = new ByteArrayOutputStream();
        assertThatThrownBy(() -> ArmSealOperator.run(f.properties(), new PrintStream(bytes),
                ArmSealOperatorTest::realSeal, CLOCK)).isInstanceOf(AssertionError.class).hasNoCause();
        assertThat(Files.exists(f.seal())).isTrue();
        assertThat(bytes.toString()).contains(POST_SEAL_REFUSAL)
                .doesNotContain(f.secret().hex(), temp.toString());
    }

    @Test void sidecarForAnotherExportIsDetectedAfterSealExists() throws Exception {
        Fixture f = fixture();
        Path sidecar = PlacementSidecar.beside(f.key());
        ObjectNode changed = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(sidecar));
        changed.put(P_EXPORT_ID, "CLASS_B_RESERVE:STUDY_TIP");
        Files.writeString(sidecar, changed.toString());
        AtomicInteger calls = new AtomicInteger();
        var bytes = new ByteArrayOutputStream();
        assertThatThrownBy(() -> ArmSealOperator.run(f.properties(), new PrintStream(bytes),
                (key, packets, seal, utc, reveal) -> {
                    calls.incrementAndGet();
                    return ArmSealOperatorTest.realSeal(key, packets, seal, utc, reveal);
                }, CLOCK)).isInstanceOf(AssertionError.class).hasNoCause();
        assertThat(calls).hasValue(1);
        assertThat(Files.exists(f.seal())).isTrue();
        assertThat(bytes.toString()).contains(POST_SEAL_REFUSAL)
                .doesNotContain(f.key().getParent().getParent().toString(), f.secret().hex());
    }

    @Test void sidecarChangedAfterSealingIsDetectedBeforePass() throws Exception {
        Fixture f = fixture();
        AtomicInteger calls = new AtomicInteger();
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> ArmSealOperator.run(f.properties(), new PrintStream(output),
                (key, packets, seal, utc, sidecar) -> {
                    calls.incrementAndGet();
                    ArmKeySeal.Seal made = ArmSealOperatorTest.realSeal(key, packets, seal, utc, sidecar);
                    try {
                        Files.writeString(sidecar, Files.readString(sidecar) + "\n");
                    } catch (java.io.IOException exception) {
                        throw new java.io.UncheckedIOException(exception);
                    }
                    return made;
                }, CLOCK)).isInstanceOf(AssertionError.class);
        assertThat(calls).hasValue(1);
        assertThat(Files.exists(f.seal())).isTrue();
        assertThat(output.toString()).contains(POST_SEAL_REFUSAL)
                .doesNotContain(temp.toString(), f.secret().hex());
    }

    @Test void pathPacketAndExportPreconditionsRefuseWithoutSealing() throws Exception {
        for (String variant : List.of(RELATIVE, NONCANONICAL, UNRESOLVED_ROOT, KEY_IN_PACKETS,
                MISSING_EXPORT, EMPTY_PACKETS, EXISTING_DIGEST)) {
            Fixture f = fixture();
            switch (variant) {
                case RELATIVE -> f.properties().put("key", "relative.jsonl");
                case NONCANONICAL -> f.properties().put("key", f.key().getParent().resolve("..").resolve(
                        f.key().getParent().getFileName()).resolve(f.key().getFileName()).toString());
                case UNRESOLVED_ROOT -> f.properties().put(P_REPO, temp.resolve(UNRESOLVED).toString());
                case KEY_IN_PACKETS -> {
                    Path inside = f.packets().resolve(KEY_FILE);
                    Files.copy(f.key(), inside);
                    f.properties().put("key", inside.toString());
                }
                case MISSING_EXPORT -> {
                    f.properties().put(P_EXPORT_ID, "CLASS_A:NOTE_ADAPTIVE-OTHER");
                    f.properties().put(P_CONFIRM, "CLASS_A-NOTE_ADAPTIVE-OTHER");
                }
                case EMPTY_PACKETS -> Files.writeString(f.packets().resolve("STUDY_TIP.jsonl"), "");
                case EXISTING_DIGEST -> Files.writeString(IntegritySupport.detached(f.seal()), "0".repeat(64));
                default -> throw new AssertionError(variant);
            }
            if (variant.equals(UNRESOLVED_ROOT)) {
                // An unresolved repo root must still protect paths below itself.
                Path nested = temp.resolve(UNRESOLVED).resolve(KEY_FILE);
                f.properties().put("key", nested.toString());
            }
            AtomicInteger calls = new AtomicInteger();
            assertThatThrownBy(() -> run(f, calls)).isInstanceOf(AssertionError.class);
            assertThat(calls).as(variant).hasValue(0);
            assertThat(Files.exists(f.seal())).isFalse();
        }
    }
}
