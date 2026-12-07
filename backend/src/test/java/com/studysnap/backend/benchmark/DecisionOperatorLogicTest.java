package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Synthetic logic tests for DecisionOperator. The score, lock and decision construction copies the pattern of
 * ScopedClassBFixtureBuilder, ReserveDecisionRecordTest and TwoLockSequenceTest over a real scoped class-B export.
 * Every refusal asserts the printed exception CLASS name.
 */
class DecisionOperatorLogicTest {
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String ID = "CLASS_B_PRIMARY";
    private static final String OPERATION = "InvalidDecisionOperation";
    private static final String RECORD_CLASS = "InvalidReserveRecord";
    private static final String STEP = "decision-record";
    private static final String PARTIAL = "a record may exist; verify it or abandon the path";
    private static final String TIP = "STUDY_TIP";
    private static final String ASK = "ASK_COMPANION";
    private static final String CONFIRM = "decision-primary-lock";
    private static final Instant AFTER_LOCK = Instant.parse("2026-11-16T00:01:01Z");
    private static final Instant LOCKED = Instant.parse(ArmKeyGateFixtures.LOCKED);
    @TempDir Path temp;

    private record Fixture(Map<String, String> props, Path freeze, Path parameters,
            Path mapping, Path packets, Path seal, Path scores, Path lock, Path record,
            Path syntheticKey, PlacementSecret secret) {}

    /** Copies the synthetic receipt/score/lock pattern from ScopedClassBFixtureBuilder and ReserveDecisionRecordTest. */
    private Fixture fixture(boolean unresolved) throws Exception { return fixture(unresolved, false); }
    private Fixture fixture(boolean unresolved, boolean askExcluded) throws Exception {
        Path root = Files.createDirectories(temp.toRealPath().resolve("decision-" + System.nanoTime()));
        Map<String, Map<String, ScopedClassBFixtureBuilder.Spec>> changes = askExcluded
                ? Map.of(ScopedClassBFixtureBuilder.LUNA, Map.of(ScopedClassBFixtureBuilder.ASK_A,
                        ScopedClassBFixtureBuilder.Spec.failed()))
                : Map.of();
        var source = ScopedClassBFixtureBuilder.build(root.resolve("evidence"), changes);
        Path repo = repo();
        Path sourceParameters = repo.resolve("backend/src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json");
        Path parameters = root.resolve("parameters.json");
        Files.copy(sourceParameters, parameters);
        Files.writeString(IntegritySupport.detached(parameters), FreezeRecord.sha256(parameters));
        Path mapping = root.resolve("mapping.json");
        Files.copy(sourceParameters.resolveSibling("evidence-mapping.json"), mapping);
        Files.writeString(IntegritySupport.detached(mapping), FreezeRecord.sha256(mapping));
        FreezeRecord old = FreezeRecord.load(source.freeze());
        FreezeRecord frozen = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(),
                FreezeRecord.sha256(parameters), old.manifests(), old.prompts(), old.arms(),
                old.baselineModelsByRoute(), old.ownerApprovalDate(), old.recheckEligibleFailureClasses(),
                FreezeRecord.sha256(mapping), old.compatibilitySuites(),
                old.costForecastUsdPerDeliveredCase(), old.placementCommitments());
        Path freeze = PlacementFreezeRecordTest.write(root.resolve("frozen"), frozen);
        String freezeHash = FreezeRecord.sha256(freeze);
        List<ClassABlindPacketExport.ArmSource> arms = new ArrayList<>();
        for (var original : source.arms()) {
            Stage1Receipt r = original.receipt();
            Stage1Receipt updated = new Stage1Receipt(r.head(), freezeHash, r.arm(), r.model(),
                    r.stage(), r.startedAt(), r.endedAt(), r.ledgerRecordCount(), r.unreconciled(),
                    r.caseSetSha256(), r.cases(), r.triggers(), r.deliveredOutputsFileSha256());
            arms.add(new ClassABlindPacketExport.ArmSource(updated, original.deliveredOutputs(), null, null));
        }
        Path output = root.resolve("output");
        Path packets = output.resolve("packets");
        Path key = output.resolve("arm.jsonl");
        ClassBBlindPacketExport.exportScoped(arms, source.labels(), packets, key, freeze,
                source.manifest(), source.secret());
        Path seal = root.resolve("seal.json");
        ArmSealOperatorTest.realSeal(key, packets, seal, ArmKeyGateFixtures.SEALED,
                PlacementSidecar.beside(key));
        List<ClassBScoreFiles.BlindItem> manifest = ReserveDecisionRecord.manifestFromPackets(packets);
        Path findings = Files.createDirectories(root.resolve("findings"));
        Path scores = findings.resolve("scores.jsonl");
        List<String> rows = new ArrayList<>();
        String firstTip = manifest.stream().filter(item -> item.workflow().name().equals(TIP))
                .findFirst().orElseThrow().itemId();
        for (ClassBScoreFiles.BlindItem item : manifest) {
            if (unresolved && item.itemId().equals(firstTip)) continue;
            boolean critical = !unresolved && item.itemId().equals(firstTip);
            ObjectNode row = IntegritySupport.JSON.createObjectNode();
            row.put("itemId", item.itemId()).put("workflow", item.workflow().name())
                    .put("round", 1).put("scorerId", HUMAN).put("scorerKind", "HUMAN")
                    .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                    .put("noCriticalMisleading", !critical).put("critical", critical)
                    .put("borderline", false).put("adjudication", false);
            if (critical) row.put("reasonCode", "CRITICAL_MISLEADING");
            else row.putNull("reasonCode");
            rows.add(row.toString());
        }
        Files.write(scores, rows);
        Path lock = root.resolve("primary-lock.json");
        ArmKeySeal.Seal madeSeal = ArmKeySeal.load(seal);
        LockRecord.create(lock, LockRecord.Kind.PRIMARY, madeSeal.workflowStems(),
                List.of(scores), madeSeal, seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        Path record = root.resolve("decision.json");
        Map<String, String> props = new HashMap<>();
        props.put("repo", repo.toString());
        props.put("mode", STEP);
        props.put("freeze", freeze.toString());
        props.put("freezeSha256", freezeHash);
        props.put("parameters", parameters.toString());
        props.put("mapping", mapping.toString());
        props.put("primaryPackets", packets.toString());
        props.put("scores", scores.toString());
        props.put("scorer." + HUMAN, "HUMAN");
        props.put("primaryLock", lock.toString());
        props.put("seal", seal.toString());
        props.put("record", record.toString());
        props.put("confirm", CONFIRM);
        return new Fixture(props, freeze, parameters, mapping, packets, seal, scores, lock,
                record, key, source.secret());
    }
    private Path realTemp() {
        try { return temp.toRealPath(); }
        catch (java.io.IOException exception) { throw new java.io.UncheckedIOException(exception); }
    }
    private static Path repo() throws Exception {
        return StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath();
    }

    /** A new freeze (and parameter and mapping copies) with edited bytes, all pinned consistently. */
    private Map<String, String> repinned(Fixture f, UnaryOperator<byte[]> parameterEdit,
            UnaryOperator<byte[]> mappingEdit, UnaryOperator<Map<String, String>> commitmentEdit) throws Exception {
        return repinned(f, parameterEdit, mappingEdit, commitmentEdit, true, true);
    }
    /** When a pin flag is false the freeze keeps the ORIGINAL digest while the file bytes (and detached digest) change. */
    private Map<String, String> repinned(Fixture f, UnaryOperator<byte[]> parameterEdit,
            UnaryOperator<byte[]> mappingEdit, UnaryOperator<Map<String, String>> commitmentEdit,
            boolean pinParameters, boolean pinMapping) throws Exception {
        Path dir = Files.createDirectories(temp.toRealPath().resolve("repin-" + System.nanoTime()));
        Path parameters = dir.resolve("parameters.json");
        Files.write(parameters, parameterEdit.apply(Files.readAllBytes(f.parameters())));
        Files.writeString(IntegritySupport.detached(parameters), FreezeRecord.sha256(parameters));
        Path mapping = dir.resolve("mapping.json");
        Files.write(mapping, mappingEdit.apply(Files.readAllBytes(f.mapping())));
        Files.writeString(IntegritySupport.detached(mapping), FreezeRecord.sha256(mapping));
        FreezeRecord old = FreezeRecord.load(f.freeze());
        FreezeRecord frozen = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(),
                pinParameters ? FreezeRecord.sha256(parameters) : old.parametersSha256(), old.manifests(),
                old.prompts(), old.arms(),
                old.baselineModelsByRoute(), old.ownerApprovalDate(), old.recheckEligibleFailureClasses(),
                pinMapping ? FreezeRecord.sha256(mapping) : old.evidenceMappingSha256(), old.compatibilitySuites(),
                old.costForecastUsdPerDeliveredCase(),
                commitmentEdit.apply(new LinkedHashMap<>(old.placementCommitments())));
        Path freeze = PlacementFreezeRecordTest.write(dir.resolve("frozen"), frozen);
        Map<String, String> props = new HashMap<>(f.props());
        props.put("parameters", parameters.toString());
        props.put("mapping", mapping.toString());
        props.put("freeze", freeze.toString());
        props.put("freezeSha256", FreezeRecord.sha256(freeze));
        return props;
    }
    private static byte[] withTrailingNewline(byte[] bytes) {
        return (new String(bytes, StandardCharsets.UTF_8) + "\n").getBytes(StandardCharsets.UTF_8);
    }
    private static UnaryOperator<byte[]> parameterTree(java.util.function.Consumer<ObjectNode> edit) {
        return bytes -> {
            try {
                ObjectNode root = (ObjectNode) IntegritySupport.JSON.readTree(bytes);
                edit.accept(root);
                return IntegritySupport.JSON.writeValueAsBytes(root);
            } catch (java.io.IOException exception) { throw new java.io.UncheckedIOException(exception); }
        };
    }

    private static String run(Map<String, String> props, Instant now) {
        var bytes = new ByteArrayOutputStream();
        try { DecisionOperator.run(props, new PrintStream(bytes), Clock.fixed(now, ZoneOffset.UTC)); }
        catch (AssertionError failure) { throw new AssertionError(bytes.toString(StandardCharsets.UTF_8)); }
        return bytes.toString(StandardCharsets.UTF_8);
    }
    /** Runs a call that must fail; returns the captured output after checking class names and redaction. */
    private String refused(Fixture f, Map<String, String> props, Instant now, String... classNames) {
        var bytes = new ByteArrayOutputStream();
        assertThatThrownBy(() -> DecisionOperator.run(props, new PrintStream(bytes), Clock.fixed(now, ZoneOffset.UTC)))
                .isInstanceOf(AssertionError.class).hasMessage("decision refused");
        String output = bytes.toString(StandardCharsets.UTF_8);
        assertThat(output).startsWith(STEP + " FAIL ");
        for (String name : classNames) assertThat(output).contains(name);
        assertSafe(f, output);
        return output;
    }
    private void assertSafe(Fixture f, String output) {
        assertThat(output).doesNotContain(temp.toString(), realTemp().toString(), f.secret().hex(), "blind-", "Cannot create",
                "Decision must", "Decision workflows", "Invalid class-B", "/", ".json", "primary-lock");
        String user = System.getProperty("user.name");
        if (user != null && user.length() > 3) assertThat(output).doesNotContain(user);
    }

    @Test void drawnWorkflowDecisionCoversZeroPairRowsAndEveryRowPassesOrIsRefusedByRt1() throws Exception {
        Fixture f = fixture(false);
        String printed = run(f.props(), AFTER_LOCK);
        ReserveDecisionRecord record = ReserveDecisionRecord.load(f.record());
        FrozenGateParameters parameters = FrozenGateParameters.load(f.parameters());
        assertThat(record.decisions()).hasSize(parameters.frbClassBWorkflows.size());
        assertThat(record.decisions().stream().filter(item -> item.primaryPairs() == 0).toList())
                .isNotEmpty().allSatisfy(item -> assertThat(item.reserveDrawn()).isFalse());
        assertThat(record.reserveDrawnByWorkflow()).containsEntry(TIP, true);
        assertThat(printed).startsWith("decision-record PASS ").contains(IntegritySupport.detachedHash(f.record()));
        for (var decision : record.decisions()) assertThat(printed).contains(decision.workflow() + "="
                + decision.reserveDrawn() + ",primaryPairs=" + decision.primaryPairs()
                + ",primaryUnresolved=" + decision.primaryUnresolved());
        assertThat(printed).contains("STUDY_TIP=true,primaryPairs=3");
        assertSafe(f, printed);
        assertThat(printed).doesNotContain(f.syntheticKey().toString());
        var trigger = new Stage1RunPlan.ReserveTrigger(f.record(), f.packets(), f.seal(),
                f.scores(), Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN), f.lock(), f.mapping());
        FreezeRecord freeze = FreezeRecord.load(f.freeze());
        int drawn = 0;
        for (String workflow : parameters.frbClassBWorkflows) {
            if (Boolean.TRUE.equals(record.reserveDrawnByWorkflow().get(workflow))) {
                drawn++;
                assertThat(Stage1RunPlan.verifyFrbReserveTrigger(trigger, freeze, parameters, workflow))
                        .isEqualTo(record);
            } else assertThatThrownBy(() -> Stage1RunPlan.verifyFrbReserveTrigger(trigger, freeze, parameters, workflow))
                    .isInstanceOf(Stage1Receipt.ProtocolDeviation.class);
        }
        assertThat(drawn).isPositive();
    }

    @Test void wholeWorkflowExcludedIsAZeroPairUndrawnRowAndRt1RefusesItsReserve() throws Exception {
        Fixture f = fixture(false, true);
        String printed = run(f.props(), AFTER_LOCK);
        ReserveDecisionRecord record = ReserveDecisionRecord.load(f.record());
        FrozenGateParameters parameters = FrozenGateParameters.load(f.parameters());
        assertThat(LockRecord.load(f.lock()).workflows()).containsExactly(TIP);
        assertThat(parameters.frbClassBWorkflows).contains(ASK).isNotEqualTo(Set.of(TIP));
        var ask = record.decisions().stream().filter(item -> item.workflow().equals(ASK)).findFirst().orElseThrow();
        assertThat(ask.primaryPairs()).isZero();
        assertThat(ask.reserveDrawn()).isFalse();
        assertThat(printed).contains("ASK_COMPANION=false,primaryPairs=0");
        var trigger = new Stage1RunPlan.ReserveTrigger(f.record(), f.packets(), f.seal(),
                f.scores(), Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN), f.lock(), f.mapping());
        FreezeRecord freeze = FreezeRecord.load(f.freeze());
        assertThatThrownBy(() -> Stage1RunPlan.verifyFrbReserveTrigger(trigger, freeze, parameters, ASK))
                .isInstanceOf(Stage1Receipt.ProtocolDeviation.class)
                .hasMessage("FRB reserve was not drawn for workflow");
        assertThat(Stage1RunPlan.verifyFrbReserveTrigger(trigger, freeze, parameters, TIP)).isEqualTo(record);
    }

    @Test void unresolvedPrimaryMakesReserveUndrawn() throws Exception {
        Fixture f = fixture(true);
        String printed = run(f.props(), AFTER_LOCK);
        var tip = ReserveDecisionRecord.load(f.record()).decisions().stream()
                .filter(item -> item.workflow().equals(TIP)).findFirst().orElseThrow();
        assertThat(tip.primaryUnresolved()).isTrue();
        assertThat(tip.reserveDrawn()).isFalse();
        assertThat(printed).contains("STUDY_TIP=false,primaryPairs=3,primaryUnresolved=true");
    }

    @Test void callerCannotSetDrawnFlags() throws Exception {
        Fixture f = fixture(true);
        Map<String, String> props = new HashMap<>(f.props());
        for (String name : List.of("drawn.STUDY_TIP", "reserveDrawn.STUDY_TIP", "reserve.STUDY_TIP",
                "reserveDrawn", "drawn", "decisions", "primaryUnresolved.STUDY_TIP")) props.put(name, "true");
        run(props, AFTER_LOCK);
        var tip = ReserveDecisionRecord.load(f.record()).decisions().stream()
                .filter(item -> item.workflow().equals(TIP)).findFirst().orElseThrow();
        assertThat(tip.reserveDrawn()).isFalse();
        assertThat(tip.primaryUnresolved()).isTrue();
        Fixture drawn = fixture(false);
        Map<String, String> falseFlags = new HashMap<>(drawn.props());
        falseFlags.put("drawn.STUDY_TIP", "false");
        falseFlags.put("reserveDrawn.STUDY_TIP", "false");
        run(falseFlags, AFTER_LOCK);
        assertThat(ReserveDecisionRecord.load(drawn.record()).reserveDrawnByWorkflow()).containsEntry(TIP, true);
    }

    @Test void clockMustBeStrictlyAfterLockAndExistingRecordIsNeverRewritten() throws Exception {
        Fixture f = fixture(false);
        String equal = refused(f, f.props(), LOCKED, OPERATION);
        assertThat(equal).doesNotContain(PARTIAL);
        assertThat(Files.exists(f.record())).isFalse();
        refused(f, f.props(), LOCKED.minusSeconds(1), OPERATION);
        run(f.props(), LOCKED.plusMillis(1));
        assertThat(ReserveDecisionRecord.load(f.record()).createdAtUtc()).isEqualTo(LOCKED.plusMillis(1).toString());
        byte[] before = Files.readAllBytes(f.record());
        byte[] beforeDigest = Files.readAllBytes(IntegritySupport.detached(f.record()));
        String again = refused(f, f.props(), AFTER_LOCK, OPERATION);
        assertThat(again).doesNotContain(PARTIAL);
        assertThat(Files.readAllBytes(f.record())).isEqualTo(before);
        assertThat(Files.readAllBytes(IntegritySupport.detached(f.record()))).isEqualTo(beforeDigest);
        Fixture recordOnly = fixture(false);
        Files.writeString(recordOnly.record(), "occupied");
        String occupied = refused(recordOnly, recordOnly.props(), AFTER_LOCK, OPERATION);
        assertThat(occupied).doesNotContain(PARTIAL);
        assertThat(Files.readString(recordOnly.record())).isEqualTo("occupied");
        assertThat(Files.exists(IntegritySupport.detached(recordOnly.record()))).isFalse();
        Fixture orphan = fixture(false);
        Files.writeString(IntegritySupport.detached(orphan.record()), "0".repeat(64));
        String orphaned = refused(orphan, orphan.props(), AFTER_LOCK, OPERATION);
        assertThat(orphaned).doesNotContain(PARTIAL);
        assertThat(Files.exists(orphan.record())).isFalse();
    }

    @Test void pinsPlacementAndFrbRefuseBeforeAnyRecordIsWritten() throws Exception {
        Map<String, FixtureEdit> variants = new LinkedHashMap<>();
        variants.put("mode", f -> mutate(f, "mode", "typo"));
        variants.put("confirm", f -> mutate(f, "confirm", "decision-other"));
        variants.put("freezeSha256", f -> mutate(f, "freezeSha256", "0".repeat(64)));
        variants.put("mappingBytes", f -> repinned(f, bytes -> bytes,
                DecisionOperatorLogicTest::withTrailingNewline, map -> map, true, false));
        variants.put("parametersBytes", f -> repinned(f,
                DecisionOperatorLogicTest::withTrailingNewline, bytes -> bytes, map -> map, false, true));
        variants.put("frbDisabled", f -> repinned(f, parameterTree(root -> root.remove("frb")), bytes -> bytes, map -> map));
        variants.put("lockNotSubset", f -> repinned(f, parameterTree(root -> {
            ArrayNode only = IntegritySupport.JSON.createArrayNode().add("COLLECTION_COMPANION");
            ((ObjectNode) root.get("frb")).set("classBWorkflows", only);
        }), bytes -> bytes, map -> map));
        variants.put("lockNotSubsetRefusedBeforeScoresAreRead", f -> {
            Map<String, String> props = repinned(f, parameterTree(root -> {
                ArrayNode only = IntegritySupport.JSON.createArrayNode().add("COLLECTION_COMPANION");
                ((ObjectNode) root.get("frb")).set("classBWorkflows", only);
            }), bytes -> bytes, map -> map);
            props.put("scores", f.scores().resolveSibling("missing-scores.jsonl").toString());
            return props;
        });
        variants.put("commitmentDiffers", f -> repinned(f, bytes -> bytes, bytes -> bytes, map -> {
            map.put(ID, "9".repeat(64));
            return map;
        }));
        variants.put("commitmentMissing", f -> repinned(f, bytes -> bytes, bytes -> bytes, map -> {
            map.remove(ID);
            map.put("CLASS_B_RESERVE:STUDY_TIP", "9".repeat(64));
            return map;
        }));
        variants.put("noScorer", DecisionOperatorLogicTest::withoutScorers);
        variants.put("scorerKindMismatch", f -> mutate(f, "scorer." + HUMAN, "MODEL"));
        variants.put("scorerKindUnknown", f -> mutate(f, "scorer." + HUMAN, "ROBOT"));
        variants.put("scorerBadId", f -> scorerProps(f, "owner", "HUMAN"));
        variants.put("relative", f -> mutate(f, "scores", "scores.jsonl"));
        variants.put("traversal", f -> mutate(f, "record",
                f.record().getParent().resolve("x").resolve("..").resolve("r.json").toString()));
        variants.put("insideRepo", f -> {
            try { return mutate(f, "record", repo().resolve("docs/zz-decision-operator-probe/record.json").toString()); }
            catch (Exception exception) { throw new AssertionError(exception); }
        });
        variants.put("unresolvedRoot", f -> {
            Map<String, String> props = new HashMap<>(f.props());
            props.put("repo", realTemp().resolve("unresolved-root").toString());
            props.put("record", realTemp().resolve("unresolved-root").resolve("record.json").toString());
            return props;
        });
        for (var variant : variants.entrySet()) {
            Fixture f = fixture(false);
            Map<String, String> props = variant.getValue().apply(f);
            var bytes = new ByteArrayOutputStream();
            try {
                DecisionOperator.run(props, new PrintStream(bytes), Clock.fixed(AFTER_LOCK, ZoneOffset.UTC));
                throw new AssertionError(variant.getKey() + " was not refused");
            } catch (AssertionError failure) {
                assertThat(failure).as(variant.getKey()).hasMessage("decision refused");
            }
            String output = bytes.toString(StandardCharsets.UTF_8);
            assertThat(output).as(variant.getKey()).startsWith(STEP + " FAIL " + OPERATION)
                    .doesNotContain(PARTIAL).contains("decision refused");
            assertSafe(f, output);
            assertThat(Files.exists(f.record())).as(variant.getKey()).isFalse();
            assertThat(Files.exists(IntegritySupport.detached(f.record()))).isFalse();
        }
        assertThat(Files.exists(repo().resolve("docs/zz-decision-operator-probe"))).isFalse();
        assertThat(Files.exists(realTemp().resolve("unresolved-root"))).isFalse();
    }
    private interface FixtureEdit {
        Map<String, String> apply(Fixture fixture) throws Exception;
    }

    private static Map<String, String> mutate(Fixture f, String name, String value) {
        Map<String, String> props = new HashMap<>(f.props());
        props.put(name, value);
        return props;
    }
    private static Map<String, String> withoutScorers(Fixture f) {
        Map<String, String> props = new HashMap<>(f.props());
        props.remove("scorer." + HUMAN);
        return props;
    }
    private static Map<String, String> scorerProps(Fixture f, String id, String kind) {
        Map<String, String> props = withoutScorers(f);
        props.put("scorer." + id, kind);
        return props;
    }

    @Test void sealExportIdMustBeThePrimaryAndWrongLockKindOrCoverageRefuse() throws Exception {
        Fixture f = fixture(false);
        JsonNode tree = IntegritySupport.JSON.readTree(Files.readAllBytes(f.seal()));
        ((ObjectNode) tree).put("placementExportId", "CLASS_B_RESERVE:STUDY_TIP");
        Fixture other = fixture(false);
        Files.write(other.seal(), IntegritySupport.JSON.writeValueAsBytes(tree));
        Files.writeString(IntegritySupport.detached(other.seal()), FreezeRecord.sha256(other.seal()) + "\n");
        assertThat(ArmKeySeal.load(other.seal()).placementExportId()).isEqualTo("CLASS_B_RESERVE:STUDY_TIP");
        refused(other, other.props(), AFTER_LOCK, OPERATION);
        assertThat(Files.exists(other.record())).isFalse();

        ArmKeySeal.Seal seal = ArmKeySeal.load(f.seal());
        Path wrongKind = f.lock().resolveSibling("reserve-lock.json");
        LockRecord.create(wrongKind, LockRecord.Kind.RESERVE, seal.workflowStems(),
                List.of(f.scores()), seal, f.seal(), files -> {}, ArmKeyGateFixtures.LOCKED);
        Map<String, String> props = mutate(f, "primaryLock", wrongKind.toString());
        props.put("confirm", "decision-reserve-lock");
        refused(f, props, AFTER_LOCK, OPERATION);
        Path alternateScore = f.scores().resolveSibling("other.jsonl");
        Files.writeString(alternateScore, "other");
        Path wrongFinding = f.lock().resolveSibling("wrong-finding.json");
        LockRecord.create(wrongFinding, LockRecord.Kind.PRIMARY, seal.workflowStems(),
                List.of(alternateScore), seal, f.seal(), files -> {}, ArmKeyGateFixtures.LOCKED);
        props.put("primaryLock", wrongFinding.toString());
        props.put("confirm", "decision-wrong-finding");
        String output = refused(f, props, AFTER_LOCK, RECORD_CLASS);
        assertThat(output).contains(PARTIAL);
        assertThat(Files.exists(f.record())).isFalse();
    }

    @Test void lockCoveringFewerWorkflowsThanScoredPairsRefusesBeforeAnyWrite() throws Exception {
        Fixture f = fixture(false);
        ArmKeySeal.Seal seal = ArmKeySeal.load(f.seal());
        assertThat(seal.workflowStems()).contains(TIP, ASK);
        Path narrow = f.lock().resolveSibling("narrow-lock.json");
        LockRecord.create(narrow, LockRecord.Kind.PRIMARY, Set.of(TIP), List.of(f.scores()), seal, f.seal(),
                files -> {}, ArmKeyGateFixtures.LOCKED);
        Map<String, String> props = mutate(f, "primaryLock", narrow.toString());
        props.put("confirm", "decision-narrow-lock");
        String output = refused(f, props, AFTER_LOCK, OPERATION);
        assertThat(output).doesNotContain(PARTIAL);
        assertThat(Files.exists(f.record())).isFalse();
    }

    @Test void postCreateVerificationFailureSaysARecordMayExistAndNeverPrintsAPass() throws Exception {
        Fixture f = fixture(false);
        var bytes = new ByteArrayOutputStream();
        DecisionOperator.RecordCreator flipped = (file, decisions, lock, lockFile, scores, packets, seal, created) ->
                ReserveDecisionRecord.create(file, decisions.stream().map(item -> new ReserveDecisionRecord.WorkflowDecision(
                        item.workflow(), item.primaryPairs(),
                        item.workflow().equals(TIP) ? !item.reserveDrawn() : item.reserveDrawn(),
                        item.primaryUnresolved(), item.pairDigestSha256())).toList(),
                        lock, lockFile, scores, packets, seal, created);
        assertThatThrownBy(() -> DecisionOperator.run(f.props(), new PrintStream(bytes),
                Clock.fixed(AFTER_LOCK, ZoneOffset.UTC), flipped)).isInstanceOf(AssertionError.class);
        String output = bytes.toString(StandardCharsets.UTF_8);
        assertThat(output).startsWith("decision-record FAIL " + RECORD_CLASS).contains(PARTIAL)
                .doesNotContain("PASS");
        assertThat(Files.exists(f.record())).isTrue();
        assertSafe(f, output);
    }

    @Test void decisionDoesNotNeedReadableSyntheticKey() throws Exception {
        Fixture f = fixture(false);
        var original = Files.getPosixFilePermissions(f.syntheticKey());
        try {
            Files.setPosixFilePermissions(f.syntheticKey(), Set.of());
            assertThat(run(f.props(), AFTER_LOCK)).contains("decision-record PASS");
        } finally { Files.setPosixFilePermissions(f.syntheticKey(), original); }
    }
}
