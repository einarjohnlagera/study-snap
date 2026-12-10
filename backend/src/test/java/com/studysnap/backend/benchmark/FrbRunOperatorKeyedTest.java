package com.studysnap.backend.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Key-free 2a preconditions. Synthetic seals and logs are created here; no key is opened. */
class FrbRunOperatorKeyedTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T00:00:00Z"), ZoneOffset.UTC);
    private static final String FAIL = "RESULT FAIL";
    @TempDir Path temp;

    record Result(int code, String text) {}

    private final class Rig {
        final FrbRunFixtures.Whole whole;
        final Path root;
        final Path manifestFile;
        final Map<String, String> properties = new HashMap<>();
        FrbRunManifest.Manifest manifest;
        FrbRunOperator.Environment env;
        Path log;
        Path note;
        Path lock;
        Path seal;
        Path key;
        Path finding;

        Rig(boolean keyed) throws Exception {
            whole = FrbRunFixtures.whole(temp);
            root = Files.createDirectories(temp.toRealPath().resolve("owner"));
            manifestFile = root.resolve("manifest.json");
            manifest = FrbRunFixtures.manifest(whole, null, null);
            env = new FrbRunOperator.Environment(whole.built().run.repoRoot(), CLOCK, true,
                    (freeze, repo, arm, pinned, manifests, workflows) -> {}, FrbOperator::run);
            if (keyed) keyedPrimary();
            publish();
            Result heads = go("heads");
            assertThat(heads.code()).as(heads.text()).isZero();
            manifest = FrbRunFixtures.with(manifest, "notedHeadsSha256", FreezeRecord.sha256(manifest.notedHeads()));
            publish();
            assertThat(go("cost-report").code()).isZero();
            manifest = FrbRunFixtures.with(manifest, "costReportSha256", FreezeRecord.sha256(manifest.costReport()));
            publish();
        }

        private void keyedPrimary() throws Exception {
            Path files = Files.createDirectories(root.resolve("sealed"));
            ArmKeyGateFixtures.classA(files);
            key = files.resolve("key.jsonl");
            String id = manifest.zeroPairs().getFirst().exportId();
            PlacementSecret secret = new PlacementSecret(new byte[32]);
            Path sidecar = PlacementSidecar.beside(key);
            PlacementSidecar.write(sidecar, new PlacementSidecar.Reveal(1, PlacementSidecar.CLASS_A, id,
                    secret.commitment(), secret, "21", "BASELINE", "CANDIDATE", List.of(), List.of(),
                    FreezeRecord.sha256(manifest.freeze())), PlacementSidecar.FILE_WRITER);
            seal = files.resolve("seal.json");
            ArmKeySeal.Seal sealed = ArmKeySeal.seal(key, files.resolve("packets"), seal,
                    ArmKeyGateFixtures.SEALED, sidecar);
            finding = ArmKeyGateFixtures.findings(files);
            lock = files.resolve("primary-lock.json");
            LockRecord.create(lock, LockRecord.Kind.PRIMARY, sealed.workflowStems(), List.of(finding), sealed,
                    seal, paths -> {}, ArmKeyGateFixtures.LOCKED);
            log = root.resolve("access.jsonl");
            note = root.resolve("anchor.json");
            writeNote(new LockAnchors.LogHead(0, null), List.of(LockAnchors.anchorOf(lock, seal)));
            FrbRunManifest.ZeroPair zero = manifest.zeroPairs().getFirst();
            List<FrbRunManifest.ZeroPair> remaining = new ArrayList<>(manifest.zeroPairs());
            remaining.removeFirst();
            Path p = Files.writeString(files.resolve("p.jsonl"), "");
            Path s = Files.writeString(files.resolve("s.jsonl"), "");
            Path h = Files.writeString(files.resolve("h.jsonl"), "");
            FrbRunManifest.ClassAFiles classA = new FrbRunManifest.ClassAFiles(p, s, h,
                    files.resolve("draw.json"), files.resolve("seed.json"));
            FrbRunManifest.Stores stores = new FrbRunManifest.Stores(root.resolve("safety"),
                    root.resolve("disputes"), root.resolve("reviews"));
            PostLockContext context = new PostLockContext(lock, finding.getParent(), files.resolve("packets"),
                    seal, manifest.parameters());
            SafetyFindingStore.init(stores.safety(), context, ArmKeyGateFixtures.OPENED);
            EvidenceDisputeStore.init(stores.disputes(), context, ArmKeyGateFixtures.OPENED);
            ReviewRecordStore.init(stores.reviews(), context, ArmKeyGateFixtures.OPENED);
            FrbRunManifest.Primary primary = new FrbRunManifest.Primary("CLASS_A", log, note, key, seal, lock,
                    finding.getParent(), files.resolve("packets"), zero.exclusionsFile(),
                    zero.expectedExclusionsSha256(), classA, null, stores);
            manifest = FrbRunFixtures.with(manifest, "zeroPairs", remaining);
            manifest = FrbRunFixtures.with(manifest, "primaries", List.of(primary));
        }

        void writeNote(LockAnchors.LogHead head, List<LockAnchors.Anchor> anchors) throws Exception {
            Files.writeString(note, LockAnchors.render(new LockAnchors.Noted(anchors, head)));
        }

        void publish() throws Exception {
            FrbRunFixtures.write(manifestFile, manifest);
            properties.put("manifest", manifestFile.toString());
            properties.put("manifestSha256", FreezeRecord.sha256(manifestFile));
        }

        Result go(String mode) {
            properties.put("mode", mode);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            int code = FrbRunOperator.execute(properties, new PrintStream(bytes, true, StandardCharsets.UTF_8), env);
            return new Result(code, bytes.toString(StandardCharsets.UTF_8));
        }

        void assertFailure(String step, String type, String reason) {
            Result result = go("run");
            assertThat(result.code()).isEqualTo(1);
            assertThat(result.text()).contains("STEP " + step + " FAIL " + type + " " + reason)
                    .contains(FAIL).doesNotContain("STEP frb ").doesNotContain(temp.toString());
            if (log != null) assertThat(log).doesNotExist();
        }
    }

    @Test void m31DroppedCrossCheckCallIsKilledByExtraProvenanceZeroPairHash() throws Exception {
        Rig rig = new Rig(false);
        java.util.concurrent.atomic.AtomicInteger operatorCalls = new java.util.concurrent.atomic.AtomicInteger();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                sources -> {
                    operatorCalls.incrementAndGet();
                    return FrbOperator.run(sources);
                }, (run, frb) -> {
                    FrbProvenance.Verified real = FrbProvenance.verify(run, frb);
                    Map<String, String> hashes = new TreeMap<>(real.hashes());
                    hashes.put("zeroPair[CLASS_A:EXTRA].exclusions", "a".repeat(64));
                    return new FrbProvenance.Verified(real.record(), real.minimumPrimaryOpen(), hashes,
                            real.zeroPairs(), real.decisions());
                });

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP cross-check FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.CROSS_ZERO_PAIR_EXTRA.text()).doesNotContain("STEP frb ");
        assertThat(operatorCalls.get()).isZero();
        assertThat(FrbRunOperator.real(temp, CLOCK).provenance()).isSameAs(FrbRunOperator.REAL_PROVENANCE);
    }

    @Test void keyedShapeWithOneValidPrimaryReachesOnlyKeyedOwed() throws Exception {
        Rig rig = new Rig(true);

        Result check = rig.go("check");
        Result run = rig.go("run");

        assertThat(check.code()).isZero();
        assertThat(check.text()).contains("shape keyed opens=1");
        assertThat(run.code()).isEqualTo(1);
        assertThat(run.text()).contains("STEP shape FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.KEYED_OWED.text());
        assertThat(rig.log).doesNotExist();
    }

    @Test void m52ReserveKindOnAClassAPrimaryLockFailsBeforeShape() throws Exception {
        Rig rig = new Rig(true);
        Files.delete(rig.lock);
        Files.delete(IntegritySupport.detached(rig.lock));
        ArmKeySeal.Seal sealed = ArmKeySeal.load(rig.seal);
        LockRecord.create(rig.lock, LockRecord.Kind.RESERVE, sealed.workflowStems(), List.of(rig.finding),
                sealed, rig.seal, paths -> {}, ArmKeyGateFixtures.LOCKED);

        rig.assertFailure("locks", "InvalidFrbRun", FrbRunOperator.Reason.BINDING.text());
    }

    @Test void m53OneExtraValidAnchorFailsTheExactSetCheck() throws Exception {
        Rig rig = new Rig(true);
        Path extra = rig.lock.resolveSibling("extra-lock.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.load(rig.seal);
        LockRecord.create(extra, LockRecord.Kind.RESERVE, sealed.workflowStems(), List.of(rig.finding),
                sealed, rig.seal, paths -> {}, ArmKeyGateFixtures.LOCKED);
        rig.writeNote(new LockAnchors.LogHead(0, null), List.of(LockAnchors.anchorOf(rig.lock, rig.seal),
                LockAnchors.anchorOf(extra, rig.seal)));

        rig.assertFailure("anchors", "InvalidFrbRun", FrbRunOperator.Reason.ANCHOR_SET.text());
    }

    @Test void m54AnExistingUnanchoredEntryFailsEvenWhenNotedAtItsHead() throws Exception {
        Rig rig = new Rig(true);
        writeEntry(rig.log, "a".repeat(64), ArmKeySeal.load(rig.seal).armKeySha256());
        rig.writeNote(LockAnchors.headOf(rig.log), List.of(LockAnchors.anchorOf(rig.lock, rig.seal)));

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP anchors FAIL InvalidLockAnchor").doesNotContain("STEP frb ");
        assertThat(Files.readAllLines(rig.log)).hasSize(1);
    }

    @Test void m55AnEntryAppendedAfterTheNoteFailsExactHead() throws Exception {
        Rig rig = new Rig(true);
        writeEntry(rig.log, IntegritySupport.detachedHash(rig.lock), ArmKeySeal.load(rig.seal).armKeySha256());

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP anchors FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.EXACT_HEAD.text()).doesNotContain("STEP frb ");
        assertThat(Files.readAllLines(rig.log)).hasSize(1);
    }

    @Test void aPreviouslyAnchoredEntryForTheWrongSealIsRefusedBeforeAnotherOpen() throws Exception {
        Rig rig = new Rig(true);
        writeEntry(rig.log, IntegritySupport.detachedHash(rig.lock), "b".repeat(64));
        rig.writeNote(LockAnchors.headOf(rig.log), List.of(LockAnchors.anchorOf(rig.lock, rig.seal)));

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP anchors FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.EXISTING_LOG.text()).doesNotContain("STEP open-plan ");
        assertThat(Files.readAllLines(rig.log)).hasSize(1);
    }

    @Test void aMissingDeclaredSidecarIsRefusedBeforeTheKeyedBoundary() throws Exception {
        Rig rig = new Rig(true);
        Files.delete(PlacementSidecar.beside(rig.key));

        rig.assertFailure("open-plan", "InvalidFrbRun", FrbRunOperator.Reason.BINDING.text());
    }

    @Test void openableRequiresPrimaryCoverageAndRefusesAReserveLockOnTheOpenedSeal() throws Exception {
        Rig rig = new Rig(true);
        FrbRunOperator.OpenRequest request = FrbRunOperator.openPlan(FrbRunOperator.provenance(rig.manifest),
                FrbRunOperator.keys(rig.manifest), CLOCK.instant()).requests().getFirst();
        FrbRunOperator.OpenRequest noPrimary = new FrbRunOperator.OpenRequest(request.key(), request.seal(),
                List.of(), request.kinds(), request.accessLog(), request.purpose());
        String instant = CLOCK.instant().toString();
        assertThatThrownBy(() -> FrbRunOperator.requireOpenable(noPrimary, instant))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.BINDING.text());
        FrbRunOperator.OpenRequest missingKind = new FrbRunOperator.OpenRequest(request.key(), request.seal(),
                request.bindings(), Set.of(LockRecord.Kind.PRIMARY, LockRecord.Kind.RESERVE), request.accessLog(),
                request.purpose());
        assertThatThrownBy(() -> FrbRunOperator.requireOpenable(missingKind, instant))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.BINDING.text());
        Path reserveLock = rig.root.resolve("own-reserve-lock.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.load(rig.seal);
        LockRecord.create(reserveLock, LockRecord.Kind.RESERVE, sealed.workflowStems(), List.of(rig.finding),
                sealed, rig.seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        FrbRunOperator.OpenRequest wrongReserve = new FrbRunOperator.OpenRequest(request.key(), request.seal(),
                List.of(request.bindings().getFirst(), new ArmKeyAccess.LockBinding(reserveLock, rig.seal,
                        rig.finding.getParent())), Set.of(LockRecord.Kind.PRIMARY, LockRecord.Kind.RESERVE),
                request.accessLog(), request.purpose());
        assertThatThrownBy(() -> FrbRunOperator.requireOpenable(wrongReserve, instant))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.BINDING.text());
        assertThat(rig.log).doesNotExist();
    }

    @Test void aPrimaryLockForAnotherSealDoesNotCoverTheOpenedSeal() throws Exception {
        Rig rig = new Rig(true);
        FrbRunOperator.OpenRequest request = FrbRunOperator.openPlan(FrbRunOperator.provenance(rig.manifest),
                FrbRunOperator.keys(rig.manifest), CLOCK.instant()).requests().getFirst();
        Path otherSeal = rig.root.resolve("other-primary-seal.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.seal(rig.key, rig.key.getParent().resolve("packets"), otherSeal,
                "2026-11-16T00:00:30Z", PlacementSidecar.beside(rig.key));
        Path otherLock = rig.root.resolve("other-primary-lock.json");
        LockRecord.create(otherLock, LockRecord.Kind.PRIMARY, sealed.workflowStems(), List.of(rig.finding),
                sealed, otherSeal, files -> {}, ArmKeyGateFixtures.LOCKED);
        FrbRunOperator.OpenRequest uncovered = new FrbRunOperator.OpenRequest(request.key(), request.seal(),
                List.of(new ArmKeyAccess.LockBinding(otherLock, otherSeal, rig.finding.getParent())),
                Set.of(LockRecord.Kind.PRIMARY), request.accessLog(), request.purpose());
        String instant = CLOCK.instant().toString();

        assertThatThrownBy(() -> FrbRunOperator.requireOpenable(uncovered, instant))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.BINDING.text());
        assertThat(rig.log).doesNotExist();
    }

    @Test void openingBeforeTheSealIsRefusedButOpeningAtTheSealIsAllowed() throws Exception {
        Rig rig = new Rig(true);
        Path laterSeal = rig.root.resolve("later-seal.json");
        String sealedAt = "2026-11-16T00:02:00Z";
        ArmKeySeal.Seal sealed = ArmKeySeal.seal(rig.key, rig.key.getParent().resolve("packets"), laterSeal,
                sealedAt, PlacementSidecar.beside(rig.key));
        Path issuedLock = rig.root.resolve("issued-lock.json");
        LockRecord issued = LockRecord.create(issuedLock, LockRecord.Kind.PRIMARY, sealed.workflowStems(),
                List.of(rig.finding), sealed, laterSeal, files -> {}, "2026-11-16T00:03:00Z");
        // The open gate checks lock < open but does not recheck LockRecord.create's seal <= lock rule.
        Path earlierLock = rig.root.resolve("earlier-lock.json");
        LockRecord earlier = new LockRecord(issued.schemaVersion(), issued.kind(), issued.workflows(),
                issued.findings(), issued.armKeySha256(), issued.packetFiles(), ArmKeyGateFixtures.LOCKED,
                issued.sealSha256());
        IntegritySupport.create(earlierLock, IntegritySupport.JSON.writeValueAsBytes(earlier));
        FrbRunOperator.OpenRequest request = new FrbRunOperator.OpenRequest(rig.key, laterSeal,
                List.of(new ArmKeyAccess.LockBinding(earlierLock, laterSeal, rig.finding.getParent())),
                Set.of(LockRecord.Kind.PRIMARY), rig.log, FrbRunOperator.PURPOSE);
        String beforeSeal = "2026-11-16T00:01:30Z";

        assertThatThrownBy(() -> FrbRunOperator.requireOpenable(request, beforeSeal))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.BINDING.text());
        FrbRunOperator.requireOpenable(request, sealedAt);
        assertThat(rig.log).doesNotExist();
    }

    @Test void everyClassAPrimaryNeedsAnExclusionsDigestEqualToItsFile() throws Exception {
        Rig rig = new Rig(true);
        FrbRunManifest.Primary primary = rig.manifest.primaries().getFirst();
        primary = FrbRunFixtures.with(primary, "expectedExclusionsSha256", "a".repeat(64));
        rig.manifest = FrbRunFixtures.with(rig.manifest, "primaries", List.of(primary));
        rig.publish();

        rig.assertFailure("locks", "InvalidFrbRun", FrbRunOperator.Reason.BINDING.text());
    }

    @Test void aZeroPairClassBForbidsAClassBWorkflowOnAClassAPrimaryLock() throws Exception {
        Rig rig = new Rig(true);
        Path packets = Files.createDirectory(rig.root.resolve("class-b-stem"));
        try (var files = Files.list(rig.key.getParent().resolve("packets"))) {
            Files.copy(files.filter(file -> file.getFileName().toString().endsWith(".jsonl")).findFirst().orElseThrow(),
                    packets.resolve("STUDY_TIP.jsonl"));
        }
        Path changedSeal = rig.root.resolve("class-b-stem-seal.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.seal(rig.key, packets, changedSeal,
                ArmKeyGateFixtures.SEALED, PlacementSidecar.beside(rig.key));
        Path changedLock = rig.root.resolve("class-b-stem-lock.json");
        LockRecord.create(changedLock, LockRecord.Kind.PRIMARY, sealed.workflowStems(), List.of(rig.finding),
                sealed, changedSeal, files -> {}, ArmKeyGateFixtures.LOCKED);
        FrbRunManifest.Primary primary = rig.manifest.primaries().getFirst();
        primary = FrbRunFixtures.with(primary, "seal", changedSeal);
        primary = FrbRunFixtures.with(primary, "lock", changedLock);
        primary = FrbRunFixtures.with(primary, "packetDirectory", packets);
        rig.manifest = FrbRunFixtures.with(rig.manifest, "primaries", List.of(primary));
        rig.publish();

        rig.assertFailure("locks", "InvalidFrbRun", FrbRunOperator.Reason.BINDING.text());
    }

    @Test void classBVerificationMustDescribeTheSamePrimaryFiles() throws Exception {
        Rig rig = new Rig(true);
        FrbRunManifest.Manifest m = classBManifest(rig);
        FrbRunManifest.Verification verification = FrbRunFixtures.with(m.verification(), "seal", rig.key);
        m = FrbRunFixtures.with(m, "verification", verification);
        ResultsPipeline.ProvenanceLogs logs = FrbRunOperator.provenance(m);
        FrbRunManifest.Manifest invalid = m;
        Set<String> drawn = Set.of();

        assertThatThrownBy(() -> FrbRunOperator.requireProvenancePreconditions(invalid, logs, drawn))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.VERIFICATION_BINDING.text());
        assertThat(rig.log).doesNotExist();
    }

    @Test void reserveDecisionMustPrecedeBothReserveLocks() throws Exception {
        Rig rig = new Rig(true);
        FrbRunManifest.Manifest m = classBManifest(rig);
        Path reserveLock = rig.root.resolve("reserve-lock.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.load(rig.seal);
        LockRecord.create(reserveLock, LockRecord.Kind.RESERVE, sealed.workflowStems(), List.of(rig.finding),
                sealed, rig.seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        FrbRunManifest.Stores stores = m.primaries().getFirst().stores();
        FrbRunManifest.Reserve reserve = new FrbRunManifest.Reserve("STUDY_TIP", rig.root.resolve("reserve-log"),
                rig.root.resolve("reserve-note"), rig.key, rig.seal, reserveLock, rig.lock,
                rig.finding.getParent(), rig.key.getParent().resolve("packets"), rig.key, Map.of(), null, null,
                stores, stores);
        m = FrbRunFixtures.with(m, "reserveExports", List.of(reserve));
        FrbRunManifest.Manifest invalid = m;
        ResultsPipeline.ProvenanceLogs logs = FrbRunOperator.provenance(m);
        Set<String> drawn = Set.of("STUDY_TIP");

        assertThatThrownBy(() -> FrbRunOperator.requireProvenancePreconditions(invalid, logs, drawn))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.TIME.text());
        assertThat(rig.log).doesNotExist();
    }

    @Test void classBProvenancePreconditionsRequireTheDrawnReserveSet() throws Exception {
        Rig rig = new Rig(true);
        FrbRunManifest.Manifest classB = classBManifest(rig);
        ResultsPipeline.ProvenanceLogs logs = FrbRunOperator.provenance(classB);
        Set<String> drawn = Set.of("STUDY_TIP");

        assertThatThrownBy(() -> FrbRunOperator.requireProvenancePreconditions(classB, logs, drawn))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.DRAWN_SET.text());
        assertThat(rig.log).doesNotExist();
    }

    @Test void existingPrimaryLogsMustOpenStrictlyAfterTheReserveDecision() throws Exception {
        Rig rig = new Rig(true);
        FrbRunManifest.Manifest classB = classBManifest(rig);
        ResultsPipeline.ProvenanceLogs logs = FrbRunOperator.provenance(classB);
        String lockHash = IntegritySupport.detachedHash(rig.lock);
        String keyHash = ArmKeySeal.load(rig.seal).armKeySha256();
        Path record = classB.reserveRecord();

        writeEntry(rig.log, lockHash, keyHash, "2026-11-16T00:02:00Z");
        assertThatThrownBy(() -> FrbRunOperator.requireExistingLogs(logs, record))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.EXISTING_LOG.text());

        writeEntry(rig.log, lockHash, keyHash, "2026-11-16T00:03:00Z");
        assertThatThrownBy(() -> FrbRunOperator.requireExistingLogs(logs, record))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.EXISTING_LOG.text());
        assertThat(Files.readAllLines(rig.log)).hasSize(1);
    }

    @Test void theOpenPlanRequiresTheDrawnSetFromTheExportCheck() throws Exception {
        Rig rig = new Rig(true);
        ResultsPipeline.ProvenanceLogs logs = FrbRunOperator.provenance(rig.manifest);
        Map<Path, Path> keys = FrbRunOperator.keys(rig.manifest);
        Instant instant = CLOCK.instant();
        Set<String> drawn = Set.of("STUDY_TIP");

        assertThatThrownBy(() -> FrbRunOperator.openPlan(logs, keys, instant, drawn))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.DRAWN_SET.text());
        assertThat(rig.log).doesNotExist();
    }

    private FrbRunManifest.Manifest classBManifest(Rig rig) throws Exception {
        FrbRunManifest.Primary primary = rig.manifest.primaries().getFirst();
        FrbRunManifest.ClassBFiles files = new FrbRunManifest.ClassBFiles(rig.key, Map.of());
        primary = FrbRunFixtures.with(primary, "role", FrbRunManifest.CLASS_B_PRIMARY);
        primary = FrbRunFixtures.with(primary, "classA", null);
        primary = FrbRunFixtures.with(primary, "classB", files);
        Path record = rig.root.resolve("reserve-decision.json");
        ReserveDecisionRecord.WorkflowDecision decision = new ReserveDecisionRecord.WorkflowDecision("STUDY_TIP",
                1, false, false, "a".repeat(64));
        IntegritySupport.create(record, IntegritySupport.JSON.writeValueAsBytes(new ReserveDecisionRecord(1,
                List.of(decision), "b".repeat(64), "c".repeat(64), "2026-11-16T00:03:00Z")));
        FrbRunManifest.Verification verification = new FrbRunManifest.Verification(primary.packetDirectory(),
                primary.seal(), files.scores(), files.scorers(), List.of("STUDY_TIP"), primary.lock());
        FrbRunManifest.Manifest result = FrbRunFixtures.with(rig.manifest, "primaries", List.of(primary));
        result = FrbRunFixtures.with(result, "zeroPairs", result.zeroPairs().stream()
                .filter(item -> !FrbRunManifest.CLASS_B_PRIMARY.equals(item.exportId())).toList());
        result = FrbRunFixtures.with(result, "reserveRecord", record);
        return FrbRunFixtures.with(result, "verification", verification);
    }

    private static void writeEntry(Path log, String lockHash, String keyHash) throws Exception {
        writeEntry(log, lockHash, keyHash, ArmKeyGateFixtures.OPENED);
    }

    private static void writeEntry(Path log, String lockHash, String keyHash, String openedAt) throws Exception {
        ObjectNode entry = IntegritySupport.JSON.createObjectNode();
        entry.put("seq", 0).putNull("prevSha256");
        entry.put("openedAtUtc", openedAt).put("purpose", FrbRunOperator.PURPOSE);
        entry.putArray("requiredKinds").add("PRIMARY");
        entry.putArray("lockSha256s").add(lockHash);
        entry.put("armKeySha256", keyHash);
        Files.writeString(log, IntegritySupport.JSON.writeValueAsString(entry) + "\n");
    }
}
