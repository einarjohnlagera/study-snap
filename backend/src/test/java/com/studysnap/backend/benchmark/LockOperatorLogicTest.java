package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Class-B operator fixture copies the blind export and score row shape from TwoLockSequenceTest. */
class LockOperatorLogicTest {
    private static final String EXPORT = "CLASS_B_PRIMARY";
    private static final String ARM_KEY_FILE = "arm-key.jsonl";
    private static final String PACKETS_DIR = "packets";
    private static final String BASELINE = "BASELINE";
    private static final String CANDIDATE = "CANDIDATE";
    private static final String SEALS_DIR = "seals";
    private static final String JSON_SUFFIX = ".json";
    private static final String SEALED_AT = "2026-11-17T00:01:00Z";
    private static final String SCORES_FILE = "scores.jsonl";
    private static final String F_ITEM_ID = "itemId";
    private static final String P_WORKFLOW = "workflow";
    private static final String F_ROUND = "round";
    private static final String F_SCORER_ID = "scorerId";
    private static final String F_SCORER_KIND = "scorerKind";
    private static final String HUMAN_KIND = "HUMAN";
    private static final String F_TASK_FULFILLED = "taskFulfilled";
    private static final String F_GROUNDED = "grounded";
    private static final String F_ACTIONABLE = "actionable";
    private static final String F_NO_CRITICAL = "noCriticalMisleading";
    private static final String F_CRITICAL = "critical";
    private static final String F_BORDERLINE = "borderline";
    private static final String F_ADJUDICATION = "adjudication";
    private static final String F_REASON_CODE = "reasonCode";
    private static final String LOCKS_DIR = "locks";
    private static final String P_REPO = "repo";
    private static final String P_MODE = "mode";
    private static final String P_FREEZE = "freeze";
    private static final String P_FREEZE_HASH = "freezeSha256";
    private static final String P_SEAL = "seal";
    private static final String P_FINDINGS_DIR = "findingsDir";
    private static final String P_LOCK = "lock";
    private static final String P_CONFIRM = "confirm";
    private static final String P_PARAMETERS = "parameters";
    private static final String TIP_PACKET = "STUDY_TIP.jsonl";
    private static final String EXTRA_PACKET = "extra.jsonl";
    private static final String EMPTY_JSONL = "{}\n";
    private static final String BASE_TIME = "2026-11-17T00:00:00Z";
    private static final String TIP = "STUDY_TIP";
    private static final String P_RESERVE_SCORES = "reserveScores";
    private static final String P_RESERVE_PACKETS = "reservePackets";
    private static final String P_MAPPING = "mapping";
    private static final String SYNTHETIC_REFUSAL = "synthetic refusal";
    private static final String ONE_RESERVE = "exactly one lock exists: RESERVE";
    private static final String ORPHAN = "a partial record exists at the chosen path; use a new path";
    private static final String RESERVE_LOCKED_AT = "2026-11-17T00:05:00Z";
    private static final String MINI = "BASELINE_MINI";
    private static final String LUNA = "LUNA";
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String P_MANIFEST = "manifest";
    private static final String P_PLAN = "plan";
    private static final String P_REGISTRY = "registry";
    private static final String P_P_SCORES = "pScores";
    private static final String P_S_SCORES = "sScores";
    private static final String V_MISSING_SCORE = "missing-score";
    private static final String V_DUPLICATE_SCORE = "duplicate-score";
    private static final String V_BAD_DRAW = "bad-draw";
    private static final String V_CHANGED_PACKET = "changed-packet";
    private static final String V_KEY_DIRECTORY = "key-directory";
    private static final String V_PACKET_DIRECTORY = "packet-directory";
    private static final String V_STALE_CONFIRM = "stale-confirm";
    private static final String V_EXISTING_LOCK = "existing-lock";
    private static final String V_STEM_ONLY_CONFIRM = "stem-only-confirm";
    private static final String V_EQUAL_TIME = "equal-time";
    private static final String V_BEFORE_TIME = "before-time";
    private static final String V_BAD_DECISION = "bad-decision";
    private static final String SEAL_CLASS = "ArmKeySeal";
    private static final String ACCESS_CLASS = "ArmKeyAccess";
    private static final String RESERVE_EXPORT = "CLASS_B_RESERVE:STUDY_TIP";
    private static final String HUMAN = "HUMAN_OWNER";
    private static final String SCORERS = HUMAN + "=HUMAN";
    private static final Clock LATER = Clock.fixed(Instant.parse("2026-11-17T00:02:00Z"), ZoneOffset.UTC);
    @TempDir Path temp;

    private record Fixture(Map<String, String> props, Path key, Path packets, Path seal,
            Path scores, Path lock, Path mapping, PlacementSecret reserveSecret) {}

    private Fixture fixture(boolean all) throws Exception {
        Path root = temp.resolve("export-" + java.util.UUID.randomUUID());
        Files.createDirectories(root);
        var export = all ? BlindReviewFixtures.classBAll(root, false) : BlindReviewFixtures.classB(root, 1);
        Path key = root.resolve(ARM_KEY_FILE);
        Path packets = root.resolve(PACKETS_DIR);
        PlacementSecret secret = PlacementSecretTest.fixed();
        Path parameters = temp.resolve("parameters.json");
        Path source = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).resolve(
                "backend/src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json");
        Files.copy(source, parameters, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(IntegritySupport.detached(parameters), FreezeRecord.sha256(parameters));
        Path mapping = temp.resolve("mapping.json");
        Path mappingSource = source.resolveSibling("evidence-mapping.json");
        Files.copy(mappingSource, mapping, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(IntegritySupport.detached(mapping), FreezeRecord.sha256(mapping));
        byte[] reserveBytes = new byte[32];
        java.util.Arrays.fill(reserveBytes, (byte) 9);
        PlacementSecret reserveSecret = new PlacementSecret(reserveBytes);
        FreezeRecord base = PlacementFreezeRecordTest.record(Map.of(EXPORT, secret.commitment(),
                RESERVE_EXPORT, reserveSecret.commitment()));
        FreezeRecord actual = new FreezeRecord(base.gitCommit(), base.preregistrationSha256(),
                FreezeRecord.sha256(parameters), base.manifests(), base.prompts(), base.arms(),
                base.baselineModelsByRoute(), base.ownerApprovalDate(), base.recheckEligibleFailureClasses(),
                FreezeRecord.sha256(mapping), base.compatibilitySuites(),
                base.costForecastUsdPerDeliveredCase(), base.placementCommitments());
        Path freeze = PlacementFreezeRecordTest.write(temp.resolve("frozen"), actual);
        var reveal = new PlacementSidecar.Reveal(1, PlacementSidecar.CLASS_B, EXPORT,
                secret.commitment(), secret, "21", BASELINE, CANDIDATE, List.of(),
                List.of(), FreezeRecord.sha256(freeze));
        PlacementSidecar.write(PlacementSidecar.beside(key), reveal, PlacementSidecar.FILE_WRITER);
        Path seals = temp.resolve(SEALS_DIR);
        Files.createDirectories(seals);
        Path seal = seals.resolve("seal-" + java.util.UUID.randomUUID() + JSON_SUFFIX);
        ArmSealOperatorTest.realSeal(key, packets, seal, SEALED_AT, PlacementSidecar.beside(key));
        Path findings = temp.resolve("findings-" + java.util.UUID.randomUUID());
        Files.createDirectories(findings);
        Path scores = findings.resolve(SCORES_FILE);
        List<String> rows = new ArrayList<>();
        for (ClassBScoreFiles.BlindItem item : export.manifest()) {
            ObjectNode row = IntegritySupport.JSON.createObjectNode();
            row.put(F_ITEM_ID, item.itemId()).put(P_WORKFLOW, item.workflow().name())
                    .put(F_ROUND, 1).put(F_SCORER_ID, HUMAN).put(F_SCORER_KIND, HUMAN_KIND)
                    .put(F_TASK_FULFILLED, true).put(F_GROUNDED, true).put(F_ACTIONABLE, true)
                    .put(F_NO_CRITICAL, true).put(F_CRITICAL, false)
                    .put(F_BORDERLINE, false).put(F_ADJUDICATION, false).putNull(F_REASON_CODE);
            rows.add(row.toString());
        }
        Files.write(scores, rows);
        Path locks = temp.resolve(LOCKS_DIR);
        Files.createDirectories(locks);
        Path lock = locks.resolve("primary-" + java.util.UUID.randomUUID() + JSON_SUFFIX);
        String name = lock.getFileName().toString().replaceFirst("\\.json$", "");
        Map<String, String> props = new HashMap<>();
        props.put(P_REPO, StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toString());
        props.put(P_MODE, "lock-class-b-primary");
        props.put(P_FREEZE, freeze.toString());
        props.put(P_FREEZE_HASH, FreezeRecord.sha256(freeze));
        props.put(P_SEAL, seal.toString());
        props.put(PACKETS_DIR, packets.toString());
        props.put(P_FINDINGS_DIR, findings.toString());
        props.put(P_LOCK, lock.toString());
        props.put(P_CONFIRM, EXPORT + "-" + name);
        props.put(P_PARAMETERS, parameters.toString());
        props.put("scores", scores.toString());
        props.put("scorers", SCORERS);
        return new Fixture(props, key, packets, seal, scores, lock, mapping, reserveSecret);
    }

    private static String run(Fixture f, AtomicInteger creates, Clock clock) {
        var bytes = new ByteArrayOutputStream();
        try {
            LockOperator.run(f.props(), new PrintStream(bytes), (file, kind, workflows, findings,
                    seal, sealFile, validator, utc) -> {
                creates.incrementAndGet();
                return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
            }, clock);
            return bytes.toString();
        } finally {
            assertThat(bytes.toString()).doesNotContain(f.key().getParent().getParent().toString(),
                    ArmKeySeal.load(f.seal()).armKeySha256());
        }
    }

    @Test void fullClassBPrimaryLockRoundTripsWithoutTheKey() throws Exception {
        Fixture f = fixture(true);
        Files.delete(f.key()); // Stronger than an unreadable key: the operator never needs it.
        AtomicInteger creates = new AtomicInteger();
        String output = run(f, creates, LATER);
        LockRecord lock = LockRecord.load(f.lock());
        LockRecord.verifyFindingsUnchanged(lock, f.scores().getParent());
        assertThat(creates).hasValue(1);
        assertThat(lock.kind()).isEqualTo(LockRecord.Kind.PRIMARY);
        assertThat(lock.workflows()).containsExactlyInAnyOrderElementsOf(ArmKeySeal.load(f.seal()).workflowStems());
        assertThat(lock.findings()).hasSize(1);
        assertThat(output).contains("lock-class-b-primary PASS").doesNotContain(temp.toString(),
                HUMAN, SCORES_FILE, ArmKeySeal.load(f.seal()).armKeySha256());
    }

    @Test void subsetStemSetCreatesPrimaryLock() throws Exception {
        Fixture f = fixture(false);
        AtomicInteger creates = new AtomicInteger();
        assertThat(run(f, creates, LATER)).contains("lock-class-b-primary PASS");
        assertThat(creates).hasValue(1);
        assertThat(LockRecord.load(f.lock()).workflows())
                .containsExactlyInAnyOrderElementsOf(ArmKeySeal.load(f.seal()).workflowStems());

        Fixture extra = fixture(true);
        Path parameters = Path.of(extra.props().get(P_PARAMETERS));
        ObjectNode parameterRows = (ObjectNode) IntegritySupport.JSON.readTree(parameters.toFile());
        ((ObjectNode) parameterRows.path("frb")).set("classBWorkflows",
                IntegritySupport.JSON.valueToTree(List.of(TIP)));
        Files.write(parameters, IntegritySupport.JSON.writeValueAsBytes(parameterRows));
        Files.writeString(IntegritySupport.detached(parameters), FreezeRecord.sha256(parameters));
        Path freezeFile = Path.of(extra.props().get(P_FREEZE));
        FreezeRecord prior = FreezeRecord.load(freezeFile);
        FreezeRecord changed = new FreezeRecord(prior.gitCommit(), prior.preregistrationSha256(),
                FreezeRecord.sha256(parameters), prior.manifests(), prior.prompts(), prior.arms(),
                prior.baselineModelsByRoute(), prior.ownerApprovalDate(), prior.recheckEligibleFailureClasses(),
                prior.evidenceMappingSha256(), prior.compatibilitySuites(),
                prior.costForecastUsdPerDeliveredCase(), prior.placementCommitments());
        Files.write(freezeFile, new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules()
                .writeValueAsBytes(changed));
        Files.writeString(IntegritySupport.detached(freezeFile), FreezeRecord.sha256(freezeFile));
        extra.props().put(P_FREEZE_HASH, FreezeRecord.sha256(freezeFile));
        AtomicInteger extraCreates = new AtomicInteger();
        assertThatThrownBy(() -> run(extra, extraCreates, LATER))
                .isInstanceOf(AssertionError.class);
        assertThat(extraCreates).hasValue(0);
        assertThat(Files.exists(extra.lock())).isFalse();
    }

    @Test void staleConfirmEqualSealTimeAndChangedPacketsRefuseBeforeCreate() throws Exception {
        Fixture stale = fixture(true);
        stale.props().put(P_CONFIRM, EXPORT + "-other");
        AtomicInteger creates = new AtomicInteger();
        assertThatThrownBy(() -> run(stale, creates, LATER)).isInstanceOf(AssertionError.class);
        Fixture equal = fixture(true);
        Clock same = Clock.fixed(Instant.parse(SEALED_AT), ZoneOffset.UTC);
        assertThatThrownBy(() -> run(equal, creates, same)).isInstanceOf(AssertionError.class);
        Fixture changed = fixture(true);
        Path first = changed.packets().resolve(TIP_PACKET);
        Files.writeString(first, Files.readString(first).replaceFirst("\\n", " " + System.lineSeparator()));
        assertThatThrownBy(() -> run(changed, creates, LATER)).isInstanceOf(AssertionError.class);
        assertThat(creates).hasValue(0);
    }

    @Test void strayJsonlAndMissingHumanScoreRefuseWithoutLock() throws Exception {
        Fixture stray = fixture(true);
        Files.writeString(stray.scores().resolveSibling(EXTRA_PACKET), EMPTY_JSONL);
        AtomicInteger creates = new AtomicInteger();
        assertThatThrownBy(() -> run(stray, creates, LATER)).isInstanceOf(AssertionError.class);
        Fixture missing = fixture(true);
        List<String> rows = Files.readAllLines(missing.scores());
        Files.write(missing.scores(), rows.subList(1, rows.size()));
        var missingOutput = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(missing.props(), new PrintStream(missingOutput),
                (file, kind, workflows, findings, seal, sealFile, validator, utc) -> {
                    creates.incrementAndGet();
                    return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
                }, LATER)).isInstanceOf(AssertionError.class).hasNoCause();
        assertThat(missingOutput.toString()).contains("InvalidLock MissingHumanCoverage")
                .doesNotContain(temp.toString());
        assertThat(creates).hasValue(1); // create was entered; its validator refused before writing.
        assertThat(Files.exists(missing.lock())).isFalse();
    }

    @Test void unknownModeCannotCreateOrEchoPropertyValue() throws Exception {
        Fixture f = fixture(true);
        f.props().put(P_MODE, temp.resolve("secret-mode").toString());
        AtomicInteger creates = new AtomicInteger();
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(f.props(), new PrintStream(output),
                (file, kind, workflows, findings, seal, sealFile, validator, utc) -> {
                    creates.incrementAndGet();
                    return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
                }, LATER)).isInstanceOf(AssertionError.class).hasNoCause();
        assertThat(creates).hasValue(0);
        assertThat(output.toString()).startsWith("lock FAIL InvalidLockOperation")
                .doesNotContain(temp.toString());
    }

    private static Clock twoInstants() {
        AtomicInteger seconds = new AtomicInteger(5);
        return new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() {
                return Instant.parse(BASE_TIME).plusSeconds(seconds.getAndIncrement() * 60L);
            }
        };
    }

    private Fixture drawnPrimary() throws Exception {
        Fixture f = fixture(true);
        List<String> lines = Files.readAllLines(f.scores());
        ObjectNode first = (ObjectNode) IntegritySupport.JSON.readTree(lines.getFirst());
        first.put(F_NO_CRITICAL, false).put(F_CRITICAL, true)
                .put(F_REASON_CODE, "CRITICAL_MISLEADING");
        lines.set(0, first.toString());
        Files.write(f.scores(), lines);
        run(f, new AtomicInteger(), LATER);
        return f;
    }

    private record ReserveFixture(Map<String, String> props, Path first, Path second, Path decision) {}

    private ReserveFixture reserve(Fixture primary) throws Exception {
        String id = java.util.UUID.randomUUID().toString();
        Path decision = temp.resolve("decision-" + id + JSON_SUFFIX);
        Path freeze = Path.of(primary.props().get(P_FREEZE));
        Path parameters = Path.of(primary.props().get(P_PARAMETERS));
        var validated = ClassBScoreFiles.validate(primary.scores(),
                ReserveDecisionRecord.manifestFromPackets(primary.packets()),
                Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN));
        var decisions = ReserveDecisionRecord.compute(primary.packets(), validated,
                EvidenceMapping.load(primary.mapping()), FrozenGateParameters.load(parameters).frbClassBWorkflows);
        ReserveDecisionRecord.create(decision, decisions, LockRecord.load(primary.lock()),
                primary.lock(), primary.scores(), primary.packets(), primary.seal(),
                "2026-11-17T00:03:00Z");
        Path root = temp.resolve("reserve-" + id);
        Files.createDirectories(root);
        BlindReviewFixtures.classB(root, 1);
        Path packets = root.resolve(PACKETS_DIR);
        Path packet = packets.resolve(TIP_PACKET);
        String original = Files.readString(packet);
        String changed = original.replace("\"reserve\":false", "\"reserve\":true");
        assertThat(changed).isNotEqualTo(original);
        Files.writeString(packet, changed);
        Path key = root.resolve(ARM_KEY_FILE);
        var reveal = new PlacementSidecar.Reveal(1, PlacementSidecar.CLASS_B, RESERVE_EXPORT,
                primary.reserveSecret().commitment(), primary.reserveSecret(), "21",
                BASELINE, CANDIDATE, List.of(), List.of(), FreezeRecord.sha256(freeze));
        PlacementSidecar.write(PlacementSidecar.beside(key), reveal, PlacementSidecar.FILE_WRITER);
        Path seal = temp.resolve(SEALS_DIR).resolve("reserve-seal-" + id + JSON_SUFFIX);
        ArmSealOperatorTest.realSeal(key, packets, seal, "2026-11-17T00:04:00Z",
                PlacementSidecar.beside(key));
        Path findings = temp.resolve("reserve-findings-" + id);
        Files.createDirectories(findings);
        Path scores = findings.resolve("reserve-scores.jsonl");
        List<String> rows = new ArrayList<>();
        for (ClassBScoreFiles.BlindItem item : ReserveDecisionRecord.manifestFromPackets(packets)) {
            ObjectNode row = IntegritySupport.JSON.createObjectNode();
            row.put(F_ITEM_ID, item.itemId()).put(P_WORKFLOW, item.workflow().name())
                    .put(F_ROUND, 1).put(F_SCORER_ID, HUMAN).put(F_SCORER_KIND, HUMAN_KIND)
                    .put(F_TASK_FULFILLED, true).put(F_GROUNDED, true).put(F_ACTIONABLE, true)
                    .put(F_NO_CRITICAL, true).put(F_CRITICAL, false)
                    .put(F_BORDERLINE, false).put(F_ADJUDICATION, false).putNull(F_REASON_CODE);
            rows.add(row.toString());
        }
        Files.write(scores, rows);
        Path first = temp.resolve(LOCKS_DIR).resolve("reserve-lock-" + id + JSON_SUFFIX);
        Path second = temp.resolve(LOCKS_DIR).resolve("reserve-primary-lock-" + id + JSON_SUFFIX);
        Map<String, String> props = new HashMap<>(primary.props());
        props.put(P_MODE, "lock-reserve");
        props.put(P_SEAL, seal.toString());
        props.put(PACKETS_DIR, packets.toString());
        props.put(P_FINDINGS_DIR, findings.toString());
        props.put("lockForPrimaryOpening", first.toString());
        props.put("lockForReserveOpening", second.toString());
        props.put(P_LOCK, first.toString());
        props.put(P_CONFIRM, "STUDY_TIP-reserve-lock-" + id);
        props.put(P_WORKFLOW, TIP);
        props.put("reserveDecisionRecord", decision.toString());
        props.put("reservePackets", packets.toString());
        props.put(P_RESERVE_SCORES, scores.toString());
        props.put("primaryPackets", primary.packets().toString());
        props.put("primarySeal", primary.seal().toString());
        props.put("primaryScores", primary.scores().toString());
        props.put("primaryLock", primary.lock().toString());
        props.put(P_MAPPING, primary.mapping().toString());
        return new ReserveFixture(props, first, second, decision);
    }

    @Test void drawnReserveCreatesTwoOrderedKinds() throws Exception {
        Fixture primary = drawnPrimary();
        ReserveFixture reserve = reserve(primary);
        Files.delete(primary.key());
        Files.delete(Path.of(reserve.props().get(P_RESERVE_PACKETS)).getParent().resolve(ARM_KEY_FILE));
        AtomicInteger creates = new AtomicInteger();
        var output = new ByteArrayOutputStream();
        LockOperator.run(reserve.props(), new PrintStream(output), (file, kind, workflows,
                findings, seal, sealFile, validator, utc) -> {
            creates.incrementAndGet();
            return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
        }, twoInstants());
        LockRecord first = LockRecord.load(reserve.first());
        LockRecord second = LockRecord.load(reserve.second());
        assertThat(creates).hasValue(2);
        assertThat(first.kind()).isEqualTo(LockRecord.Kind.RESERVE);
        assertThat(second.kind()).isEqualTo(LockRecord.Kind.PRIMARY);
        assertThat(first.workflows()).containsExactly(TIP);
        assertThat(second.workflows()).containsExactly(TIP);
        assertThat(IntegritySupport.utc(second.lockedAtUtc()))
                .isAfter(IntegritySupport.utc(first.lockedAtUtc()));
        assertThat(output.toString()).contains("lock-reserve PASS").doesNotContain(temp.toString());
    }

    @Test void loadedButWronglyBoundDecisionRefusesBeforeCreate() throws Exception {
        ReserveFixture reserve = reserve(drawnPrimary());
        ObjectNode record = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(reserve.decision()));
        record.put("findingsSha256", "0".repeat(64));
        Files.writeString(reserve.decision(), record.toString());
        Files.writeString(IntegritySupport.detached(reserve.decision()),
                FreezeRecord.sha256(reserve.decision()));
        ReserveDecisionRecord.load(reserve.decision()); // This weaker check still passes.
        AtomicInteger creates = new AtomicInteger();
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(reserve.props(), new PrintStream(output),
                (file, kind, workflows, findings, seal, sealFile, validator, utc) -> {
                    creates.incrementAndGet();
                    return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
        }, twoInstants())).isInstanceOf(AssertionError.class);
        assertThat(creates).hasValue(0);
        assertThat(Files.exists(reserve.first())).isFalse();
        assertThat(output.toString()).contains("ProtocolDeviation").doesNotContain(temp.toString());
    }

    /** Release-session audit addition: the reserve mode must pin the parameters file to the freeze BEFORE the
     *  RT-1 seam (whose javadoc assumes the run plan already did), so byte-different parameters refuse before create. */
    @Test void reserveParametersNotPinnedToFreezeRefuseBeforeCreate() throws Exception {
        ReserveFixture reserve = reserve(drawnPrimary());
        Path original = Path.of(reserve.props().get(P_PARAMETERS));
        Path changed = original.resolveSibling("changed-" + original.getFileName());
        Files.writeString(changed, Files.readString(original) + "\n");
        Files.writeString(IntegritySupport.detached(changed), FreezeRecord.sha256(changed));
        Map<String, String> props = new java.util.HashMap<>(reserve.props());
        props.put(P_PARAMETERS, changed.toString());
        assertRefusedBeforeCreate(props);
    }

    /** Release-session audit addition: the reserve findings must come from the SAME packet directory the lock binds. */
    @Test void reservePacketsDifferentFromSealedPacketsRefuseBeforeCreate() throws Exception {
        Fixture primary = drawnPrimary();
        ReserveFixture reserve = reserve(primary);
        Map<String, String> props = new java.util.HashMap<>(reserve.props());
        props.put(P_RESERVE_PACKETS, primary.packets().toString());
        assertRefusedBeforeCreate(props);
    }

    private void assertRefusedBeforeCreate(Map<String, String> props) {
        AtomicInteger creates = new AtomicInteger();
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(props, new PrintStream(output),
                (file, kind, workflows, findings, seal, sealFile, validator, utc) -> {
                    creates.incrementAndGet();
                    return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
        }, twoInstants())).isInstanceOf(AssertionError.class);
        assertThat(creates).hasValue(0);
    }

    @Test void secondReserveCreateFailureReportsOneExistingLock() throws Exception {
        ReserveFixture reserve = reserve(drawnPrimary());
        AtomicInteger creates = new AtomicInteger();
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(reserve.props(), new PrintStream(output),
                (file, kind, workflows, findings, seal, sealFile, validator, utc) -> {
                    if (creates.incrementAndGet() == 2) throw new LockRecord.InvalidLock(SYNTHETIC_REFUSAL);
                    return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
                }, twoInstants())).isInstanceOf(AssertionError.class);
        assertThat(Files.exists(reserve.first())).isTrue();
        assertThat(Files.exists(reserve.second())).isFalse();
        assertThat(output.toString()).contains(ONE_RESERVE)
                .doesNotContain(temp.toString(), SYNTHETIC_REFUSAL);
    }

    @Test void packetsChangedBetweenReserveLocksRefuseSecondCreate() throws Exception {
        ReserveFixture reserve = reserve(drawnPrimary());
        AtomicInteger creates = new AtomicInteger();
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(reserve.props(), new PrintStream(output),
                (file, kind, workflows, findings, seal, sealFile, validator, utc) -> {
                    LockRecord made = LockRecord.create(file, kind, workflows, findings, seal,
                            sealFile, validator, utc);
                    creates.incrementAndGet();
                    Path packet = Path.of(reserve.props().get(P_RESERVE_PACKETS)).resolve(TIP_PACKET);
                    try {
                        Files.writeString(packet, Files.readString(packet).replaceFirst("\\n", " " + System.lineSeparator()));
                    } catch (java.io.IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                    return made;
                }, twoInstants())).isInstanceOf(AssertionError.class).hasNoCause();
        assertThat(creates).hasValue(1);
        assertThat(Files.exists(reserve.first())).isTrue();
        assertThat(Files.exists(reserve.second())).isFalse();
        assertThat(output.toString()).contains(ONE_RESERVE).doesNotContain(temp.toString());
    }

    @Test void partialSecondReserveRecordReportsOrphan() throws Exception {
        ReserveFixture reserve = reserve(drawnPrimary());
        AtomicInteger creates = new AtomicInteger();
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(reserve.props(), new PrintStream(output),
                (file, kind, workflows, findings, seal, sealFile, validator, utc) -> {
                    if (creates.incrementAndGet() == 2) {
                        try {
                            Files.writeString(file, EMPTY_JSONL);
                        } catch (java.io.IOException exception) {
                            throw new UncheckedIOException(exception);
                        }
                        throw new LockRecord.InvalidLock(SYNTHETIC_REFUSAL);
                    }
                    return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
                }, twoInstants())).isInstanceOf(AssertionError.class).hasNoCause();
        assertThat(creates).hasValue(2);
        assertThat(Files.exists(reserve.first())).isTrue();
        assertThat(Files.exists(reserve.second())).isTrue();
        assertThat(output.toString()).contains(ORPHAN).doesNotContain(ONE_RESERVE,
                temp.toString(), SYNTHETIC_REFUSAL);
    }

    @Test void secondReserveLockNeedsAStillLaterClockInstant() throws Exception {
        ReserveFixture reserve = reserve(drawnPrimary());
        Clock fixed = Clock.fixed(Instant.parse(RESERVE_LOCKED_AT), ZoneOffset.UTC);
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(reserve.props(), new PrintStream(output),
                LockRecord::create, fixed)).isInstanceOf(AssertionError.class).hasNoCause();
        assertThat(Files.exists(reserve.first())).isTrue();
        assertThat(Files.exists(reserve.second())).isFalse();
        assertThat(output.toString()).contains(ONE_RESERVE)
                .doesNotContain(temp.toString());
    }

    @Test void freezeChangedBeforeSecondReserveLockRefusesSecondCreate() throws Exception {
        ReserveFixture reserve = reserve(drawnPrimary());
        Path freeze = Path.of(reserve.props().get(P_FREEZE));
        AtomicInteger ticks = new AtomicInteger();
        Clock clock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() {
                if (ticks.incrementAndGet() == 2) {
                    try { Files.writeString(freeze, Files.readString(freeze) + "\n"); }
                    catch (java.io.IOException exception) { throw new UncheckedIOException(exception); }
                }
                return Instant.parse(RESERVE_LOCKED_AT).plusSeconds(ticks.get() - 1);
            }
        };
        AtomicInteger creates = new AtomicInteger();
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(reserve.props(), new PrintStream(output),
                (file, kind, workflows, findings, seal, sealFile, validator, utc) -> {
                    creates.incrementAndGet();
                    return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
                }, clock)).isInstanceOf(AssertionError.class);
        assertThat(creates).hasValue(1);
        assertThat(Files.exists(reserve.first())).isTrue();
        assertThat(Files.exists(reserve.second())).isFalse();
        assertThat(output.toString()).contains(ONE_RESERVE).doesNotContain(temp.toString());
    }

    @Test void undrawnReserveAndDecisionTimeRefuseBeforeCreate() throws Exception {
        Fixture primary = fixture(true);
        run(primary, new AtomicInteger(), LATER);
        ReserveFixture undrawn = reserve(primary);
        AtomicInteger creates = new AtomicInteger();
        assertThatThrownBy(() -> LockOperator.run(undrawn.props(), new PrintStream(
                new ByteArrayOutputStream()), (file, kind, workflows, findings, seal, sealFile,
                validator, utc) -> {
                    creates.incrementAndGet();
                    return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
        }, twoInstants())).isInstanceOf(AssertionError.class);
        assertThat(creates).hasValue(0);

        ReserveFixture drawn = reserve(drawnPrimary());
        ObjectNode laterDecision = (ObjectNode) IntegritySupport.JSON.readTree(
                Files.readString(drawn.decision()));
        laterDecision.put("createdAtUtc", RESERVE_LOCKED_AT);
        Files.writeString(drawn.decision(), laterDecision.toString());
        Files.writeString(IntegritySupport.detached(drawn.decision()),
                FreezeRecord.sha256(drawn.decision()));
        Clock equalDecision = Clock.fixed(Instant.parse(RESERVE_LOCKED_AT), ZoneOffset.UTC);
        assertThatThrownBy(() -> LockOperator.run(drawn.props(), new PrintStream(
                new ByteArrayOutputStream()), (file, kind, workflows, findings, seal, sealFile,
                validator, utc) -> {
                    creates.incrementAndGet();
                    return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
                }, equalDecision)).isInstanceOf(AssertionError.class);
        assertThat(creates).hasValue(0);
    }

    @Test void incompleteReserveHumanStatusWritesNeitherLock() throws Exception {
        ReserveFixture reserve = reserve(drawnPrimary());
        Path scores = Path.of(reserve.props().get(P_RESERVE_SCORES));
        List<String> rows = Files.readAllLines(scores);
        Files.write(scores, rows.subList(1, rows.size()));
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(reserve.props(), new PrintStream(output),
                LockRecord::create, twoInstants())).isInstanceOf(AssertionError.class).hasNoCause();
        assertThat(Files.exists(reserve.first())).isFalse();
        assertThat(Files.exists(reserve.second())).isFalse();
        assertThat(output.toString()).contains("InvalidLock InvalidEvidence")
                .doesNotContain(temp.toString());
    }

    private record ClassAFixture(Map<String, String> props, Path lock, Path findings,
            Path human, Path drawLog, Path seal, Path key) {}

    /** Copies the plan, draw, and P/S/H construction from ClassAEvidenceAssemblerTest's fixture. */
    private ClassAFixture classA(boolean humanOnSelected) throws Exception {
        Path base = temp.resolve("class-a-" + java.util.UUID.randomUUID());
        FrbPipelineTest pipeline = new FrbPipelineTest();
        pipeline.temp = base;
        var run = pipeline.fixture(false, 0, 2, false).run();
        Path manifest = run.manifests().get("classA.primary");
        Path plan = base.resolve("spot-plan.json");
        Files.writeString(plan, "{\"stems\":[{\"stem\":\"NOTE_ADAPTIVE\",\"count\":1}],"
                + "\"expansion\":[{\"workflow\":\"NOTE_ADAPTIVE\","
                + "\"stemPriority\":[\"NOTE_ADAPTIVE\"],"
                + "\"initialAllocation\":{\"NOTE_ADAPTIVE\":3}}]}");
        String exportId = "CLASS_A:BASELINE_MINI-LUNA";
        PlacementSecret secret = PlacementSecretTest.fixed();
        ObjectNode freezeNode = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(run.freeze()));
        ((ObjectNode) freezeNode.get("manifests")).put(plan.toAbsolutePath().toString(),
                FreezeRecord.sha256(plan));
        freezeNode.putObject("placementCommitments").put(exportId, secret.commitment());
        Files.writeString(run.freeze(), freezeNode.toString());
        Files.writeString(IntegritySupport.detached(run.freeze()), FreezeRecord.sha256(run.freeze()));
        Path root = base.resolve("operator-export");
        Files.createDirectories(root);
        List<ClassACaseManifest.Case> cases = ClassACaseManifest.load(manifest);
        ArrayNode questions = ClassAScoreSchemaV2Test.JSON.createArrayNode();
        for (int index = 0; index < 2; index++)
            questions.add(ClassAScoreSchemaV2Test.packet("MCQ").question().deepCopy());
        List<ClassABlindPacketExport.Output> outputs = new ArrayList<>();
        for (ClassACaseManifest.Case item : cases) {
            outputs.add(new ClassABlindPacketExport.Output(item.caseId(), MINI, questions));
            outputs.add(new ClassABlindPacketExport.Output(item.caseId(), LUNA, questions));
        }
        var export = ClassABlindPacketExport.export(cases, outputs, MINI, LUNA,
                root.resolve(PACKETS_DIR), root.resolve("key.jsonl"), exportId,
                secret, secret.commitment(), FreezeRecord.sha256(run.freeze()));
        PairMap pairs = PairMap.fromPackets(root.resolve(PACKETS_DIR));
        Path findings = base.resolve("findings");
        Files.createDirectories(findings);
        Path registry = findings.resolve("seeds.json");
        Files.writeString(registry, "{\"seed\":\"synthetic-seed-123456789\",\"streams\":["
                + "{\"workflow\":\"NOTE_ADAPTIVE\",\"purpose\":\"SPOT_CHECK\",\"rounds\":1},"
                + "{\"workflow\":\"NOTE_ADAPTIVE\",\"purpose\":\"EXPANSION\",\"rounds\":3}]}");
        Files.writeString(IntegritySupport.detached(registry), FreezeRecord.sha256(registry));
        Path drawLog = findings.resolve("draws.jsonl");
        DrawLog.Entry draw = PairSampler.draw(SeedStreamRegistry.load(registry),
                new DrawLog(drawLog), pairs, NOTE, SeedStreamRegistry.SPOT_CHECK, 1,
                pairs.pairs().stream().map(PairMap.Pair::id).toList(), 1,
                "2026-11-16T00:00:30Z");
        List<String> pRows = new ArrayList<>(), sRows = new ArrayList<>(), hRows = new ArrayList<>();
        for (String id : pairs.blindItemIds().stream().sorted().toList()) {
            pRows.add(ClassAAdjudicationFixture.scorer(id, "P", "C", false).toString());
            sRows.add(ClassAAdjudicationFixture.scorer(id, "S", "C", false).toString());
            if (humanOnSelected && draw.selectedPairIds().contains(pairs.pairOf(id)))
                hRows.add(ClassAAdjudicationFixture.human(id, "C", false).toString());
        }
        Path p = findings.resolve("p.jsonl"), s = findings.resolve("s.jsonl");
        Path h = findings.resolve("human.jsonl");
        Files.write(p, pRows); Files.write(s, sRows); Files.write(h, hRows);
        Path seals = base.resolve(SEALS_DIR);
        Files.createDirectories(seals);
        Path seal = seals.resolve("seal.json");
        ArmSealOperatorTest.realSeal(export.armKey(), root.resolve(PACKETS_DIR), seal,
                SEALED_AT, PlacementSidecar.beside(export.armKey()));
        Path locks = base.resolve(LOCKS_DIR);
        Files.createDirectories(locks);
        Path lock = locks.resolve("primary.json");
        Map<String, String> props = new HashMap<>();
        props.put(P_REPO, StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toString());
        props.put(P_MODE, "lock-class-a");
        props.put(P_FREEZE, run.freeze().toString());
        props.put(P_FREEZE_HASH, FreezeRecord.sha256(run.freeze()));
        props.put(P_SEAL, seal.toString());
        props.put(PACKETS_DIR, root.resolve(PACKETS_DIR).toString());
        props.put(P_FINDINGS_DIR, findings.toString());
        props.put(P_LOCK, lock.toString());
        props.put(P_CONFIRM, exportId + "-primary");
        props.put(P_MANIFEST, manifest.toString());
        props.put(P_PLAN, plan.toString());
        props.put(P_REGISTRY, registry.toString());
        props.put("drawLog", drawLog.toString());
        props.put(P_P_SCORES, p.toString());
        props.put(P_S_SCORES, s.toString());
        props.put("hScores", h.toString());
        props.put(P_MAPPING, run.mapping().toString());
        props.put(P_PARAMETERS, run.parameters().toString());
        return new ClassAFixture(props, lock, findings, h, drawLog, seal, export.armKey());
    }

    @Test void classALockUsesFileDerivedReviewAndFullWorkflowSet() throws Exception {
        ClassAFixture f = classA(true);
        Files.delete(f.key());
        var output = new ByteArrayOutputStream();
        AtomicInteger calls = new AtomicInteger();
        LockOperator.run(f.props(), new PrintStream(output), (file, kind, workflows, findings,
                seal, sealFile, validator, utc) -> {
            calls.incrementAndGet();
            return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
        }, LATER);
        LockRecord lock = LockRecord.load(f.lock());
        LockRecord.verifyFindingsUnchanged(lock, f.findings());
        assertThat(calls).hasValue(1);
        assertThat(lock.workflows()).containsExactly(NOTE);
        assertThat(lock.findings()).hasSize(5);
        assertThat(output.toString()).contains("lock-class-a PASS").doesNotContain(temp.toString());
    }

    @Test void pendingQuestionRefusesInsideCreateAndStrayFindingBeforeCreate() throws Exception {
        ClassAFixture pending = classA(false);
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> LockOperator.run(pending.props(), new PrintStream(
                new ByteArrayOutputStream()), (file, kind, workflows, findings,
                seal, sealFile, validator, utc) -> {
            calls.incrementAndGet();
            return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
        }, LATER)).isInstanceOf(AssertionError.class);
        assertThat(calls).hasValue(1);
        assertThat(Files.exists(pending.lock())).isFalse();
        ClassAFixture stray = classA(true);
        Files.writeString(stray.findings().resolve(EXTRA_PACKET), EMPTY_JSONL);
        assertThatThrownBy(() -> LockOperator.run(stray.props(), new PrintStream(
                new ByteArrayOutputStream()), (file, kind, workflows, findings,
                seal, sealFile, validator, utc) -> {
            calls.incrementAndGet();
            return LockRecord.create(file, kind, workflows, findings, seal, sealFile, validator, utc);
        }, LATER)).isInstanceOf(AssertionError.class);
        assertThat(calls).hasValue(1);
        assertThat(Files.exists(stray.lock())).isFalse();
    }

    @Test void existingDecisionIsIncludedAsSixthFinding() throws Exception {
        ClassAFixture f = classA(true);
        Path decision = f.findings().resolve(ExpansionDecision.FILE_NAME);
        Files.writeString(decision, "{\"schema\":1,\"decisions\":[]}");
        LockOperator.run(f.props(), new PrintStream(new ByteArrayOutputStream()),
                LockRecord::create, LATER);
        LockRecord lock = LockRecord.load(f.lock());
        assertThat(lock.findings().stream().map(LockRecord.Finding::name))
                .contains(ExpansionDecision.FILE_NAME).hasSize(6);
        LockRecord.verifyFindingsUnchanged(lock, f.findings());
    }

    @Test void mismatchedDecisionContextRefusesBeforeCreate() throws Exception {
        ClassAFixture f = classA(true);
        Map<String, String> props = f.props();
        Path freeze = Path.of(props.get(P_FREEZE));
        Path parameters = Path.of(props.get(P_PARAMETERS));
        Path seal = Path.of(props.get(P_SEAL));
        Path draw = f.drawLog();
        Path registry = Path.of(props.get(P_REGISTRY));
        Path p = Path.of(props.get(P_P_SCORES));
        Path s = Path.of(props.get(P_S_SCORES));
        Path h = f.human();
        var obligation = new LockReadiness.ExpansionObligationContext(
                Path.of(props.get(PACKETS_DIR)), freeze, Path.of(props.get(P_MANIFEST)),
                Path.of(props.get(P_PLAN)), registry, draw, p, s, h,
                EvidenceMapping.load(Path.of(props.get(P_MAPPING))),
                ArmKeySeal.load(seal).workflowStems(), parameters, seal);
        var decision = new ExpansionDecision.Context(
                p.getParent().resolve(ExpansionDecision.FILE_NAME), freeze,
                temp.resolve("different-parameters.json"), seal, draw, registry);
        assertThatThrownBy(() -> LockReadiness.asValidator(Map::of, Set::of,
                obligation, decision)).isInstanceOf(InvalidExpansionDecision.class);
        assertThat(Files.exists(f.lock())).isFalse();
    }

    @Test void laterFindingChangeAndAdditionBreakTheLock() throws Exception {
        ClassAFixture changed = classA(true);
        LockOperator.run(changed.props(), new PrintStream(new ByteArrayOutputStream()),
                LockRecord::create, LATER);
        LockRecord lock = LockRecord.load(changed.lock());
        Files.writeString(changed.human(), Files.readString(changed.human()) + "\n");
        assertThatThrownBy(() -> LockRecord.verifyFindingsUnchanged(lock, changed.findings()))
                .isInstanceOf(LockRecord.LockBroken.class);
        ClassAFixture added = classA(true);
        LockOperator.run(added.props(), new PrintStream(new ByteArrayOutputStream()),
                LockRecord::create, LATER);
        LockRecord other = LockRecord.load(added.lock());
        Files.writeString(added.findings().resolve("late.jsonl"), EMPTY_JSONL);
        assertThatThrownBy(() -> LockRecord.verifyFindingsUnchanged(other, added.findings()))
                .isInstanceOf(LockRecord.LockBroken.class);
    }

    @Test void unmetExpansionObligationRefusesInsideCreate() throws Exception {
        ClassAFixture f = classA(true);
        PairMap pairs = PairMap.fromPackets(Path.of(f.props().get(PACKETS_DIR)));
        String selected = new DrawLog(f.drawLog()).entries().getFirst().selectedPairIds().getFirst();
        List<String> changed = new ArrayList<>();
        for (String line : Files.readAllLines(f.human())) {
            String id = IntegritySupport.JSON.readTree(line).path("id").asText();
            changed.add(selected.equals(pairs.pairOf(id))
                    ? ClassAAdjudicationFixture.human(id, "K", false).toString() : line);
        }
        Files.write(f.human(), changed);
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> LockOperator.run(f.props(), new PrintStream(output),
                LockRecord::create, LATER)).isInstanceOf(AssertionError.class).hasNoCause();
        assertThat(Files.exists(f.lock())).isFalse();
        assertThat(output.toString()).contains("InvalidLock")
                .doesNotContain(temp.toString());
    }

    @Test void classAInputAndLayoutFailuresLeaveNeitherLockWrite() throws Exception {
        for (String variant : List.of(V_MISSING_SCORE, V_DUPLICATE_SCORE, V_BAD_DRAW, V_CHANGED_PACKET,
                V_KEY_DIRECTORY, V_PACKET_DIRECTORY, V_STALE_CONFIRM, V_EXISTING_LOCK,
                V_STEM_ONLY_CONFIRM, V_EQUAL_TIME, V_BEFORE_TIME, V_BAD_DECISION)) {
            ClassAFixture f = classA(true);
            Clock time = LATER;
            switch (variant) {
                case V_MISSING_SCORE -> Files.delete(f.human());
                case V_DUPLICATE_SCORE -> f.props().put(P_S_SCORES, f.props().get(P_P_SCORES));
                case V_BAD_DRAW -> Files.writeString(f.drawLog(), EMPTY_JSONL);
                case V_CHANGED_PACKET -> {
                    Path packet = Path.of(f.props().get(PACKETS_DIR)).resolve("NOTE_ADAPTIVE.jsonl");
                    Files.writeString(packet, Files.readString(packet).replaceFirst("\\n", " " + System.lineSeparator()));
                }
                case V_KEY_DIRECTORY -> f.props().put(P_FINDINGS_DIR, f.key().getParent().toString());
                case V_PACKET_DIRECTORY -> f.props().put(P_FINDINGS_DIR, f.props().get(PACKETS_DIR));
                case V_STALE_CONFIRM -> f.props().put(P_CONFIRM, "CLASS_A:BASELINE_MINI-OTHER-primary");
                case V_STEM_ONLY_CONFIRM -> f.props().put(P_CONFIRM, "primary");
                case V_EXISTING_LOCK -> Files.writeString(f.lock(), "occupied");
                case V_EQUAL_TIME -> time = Clock.fixed(Instant.parse(SEALED_AT), ZoneOffset.UTC);
                case V_BEFORE_TIME -> time = Clock.fixed(Instant.parse(BASE_TIME), ZoneOffset.UTC);
                case V_BAD_DECISION -> Files.writeString(f.findings().resolve(ExpansionDecision.FILE_NAME), "{}");
                default -> throw new AssertionError(variant);
            }
            Clock chosen = time;
            assertThatThrownBy(() -> LockOperator.run(f.props(), new PrintStream(
                    new ByteArrayOutputStream()), LockRecord::create, chosen))
                    .as(variant).isInstanceOf(AssertionError.class);
            if (!variant.equals(V_EXISTING_LOCK)) {
                assertThat(Files.exists(f.lock())).as(variant).isFalse();
                assertThat(Files.exists(IntegritySupport.detached(f.lock()))).as(variant).isFalse();
            }
        }
    }

    @Test void newKeyFreeSourcesCannotHideReadersWithReferencesOrImports() throws Exception {
        Path root = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize())
                .resolve("backend/src/test/java/com/studysnap/backend/benchmark");
        for (String name : List.of("ArmSealOperator", "LockOperator", "PrimaryLockReadiness",
                "LockOperatorTest", "ArmSealOperatorLogicTest", "LockOperatorLogicTest",
                "PrimaryLockReadinessTest")) {
            String source = Files.readString(root.resolve(name + ".java"));
            for (String forbidden : List.of(SEAL_CLASS + ".seal(", ACCESS_CLASS + ".op" + "en(",
                    "op" + "en(",
                    SEAL_CLASS + "::", ACCESS_CLASS + "::",
                    "import static com.studysnap.backend.benchmark.ArmKeySeal" + ".",
                    "import static com.studysnap.backend.benchmark.ArmKeyAccess" + "."))
                assertThat(source).as(name).doesNotContain(forbidden);
        }
        String entry = Files.readString(root.resolve("LockOperatorTest.java"));
        assertThat(entry).doesNotContain("Files.readAllBytes", "Files.readAllLines",
                "QualityScoreFiles", "ScoreEvidence", "PilotKey", SEAL_CLASS,
                ACCESS_CLASS, "ClassAScoreFilesV2", "readKey(", "parseKey(");
    }
}
