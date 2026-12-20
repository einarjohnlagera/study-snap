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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Key-free 2a preconditions. Synthetic seals and logs are created here; no key is opened. */
class FrbRunOperatorKeyedTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T00:00:00Z"), ZoneOffset.UTC);
    private static final String FAIL = "RESULT FAIL";
    @TempDir Path temp;

    record Result(int code, String text) {}

    @Test void aNonSyntheticEnvironmentBuiltWithoutExplicitPinsStillUsesTheOwnerFrozenPins() {
        FrbRunOperator.Environment environment = new FrbRunOperator.Environment(temp, CLOCK, false,
                FrbRunOperator.REAL_FREEZE_CHECK, FrbOperator::run, FrbRunOperator.REAL_PROVENANCE,
                FrbRunOperator.REFUSING_OPENER);
        assertThat(environment.instrumentPins()).isEqualTo(FreezeInstruments.FROZEN_CLASS_A);
    }

    @Test void theRealEnvironmentUsesTheRealChecksAndTheSuppliedOpener() {
        FrbRunOperator.KeyOpener opener = (request, instant) -> null;
        FrbRunOperator.Environment environment = FrbRunOperator.real(temp, CLOCK, opener);

        assertThat(environment.synthetic()).isFalse();
        assertThat(environment.freezeCheck()).isSameAs(FrbRunOperator.REAL_FREEZE_CHECK);
        assertThat(environment.provenance()).isSameAs(FrbRunOperator.REAL_PROVENANCE);
        assertThat(environment.opener()).isSameAs(opener);
        assertThat(environment.instrumentPins()).isEqualTo(FreezeInstruments.FROZEN_CLASS_A);
        assertThat(FrbRunOperator.real(temp, CLOCK).opener()).isSameAs(FrbRunOperator.REFUSING_OPENER);
    }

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
        final String corruptFinding;

        Rig(boolean keyed) throws Exception { this(FrbRunFixtures.whole(temp), keyed, null); }
        Rig(boolean keyed, String corruptFinding) throws Exception {
            this(FrbRunFixtures.whole(temp), keyed, corruptFinding);
        }

        Rig(FrbRunFixtures.Whole prepared, boolean keyed) throws Exception { this(prepared, keyed, null); }

        Rig(FrbRunFixtures.Whole prepared, boolean keyed, String corruptFinding) throws Exception {
            whole = prepared;
            this.corruptFinding = corruptFinding;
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
            Path findings = finding.getParent();
            Path p = Files.writeString(findings.resolve("p.jsonl"), "");
            Path s = Files.writeString(findings.resolve("s.jsonl"), "");
            Path draw = findings.resolve("draw.jsonl");
            Path seed = Files.writeString(findings.resolve("seed.json"),
                    "{\"seed\":\"synthetic-seed-123456789\",\"streams\":["
                    + "{\"workflow\":\"NOTE_ADAPTIVE\",\"purpose\":\"SPOT_CHECK\",\"rounds\":1}]}");
            Files.writeString(IntegritySupport.detached(seed), FreezeRecord.sha256(seed));
            PairMap pairs = PairMap.fromPackets(files.resolve("packets"));
            PairSampler.draw(SeedStreamRegistry.load(seed), new DrawLog(draw), pairs, "NOTE_ADAPTIVE",
                    SeedStreamRegistry.SPOT_CHECK, 1,
                    pairs.pairs().stream().map(PairMap.Pair::id).toList(), 1, "2026-11-16T00:00:30Z");
            if (corruptFinding != null) {
                Path corrupt = switch (corruptFinding) {
                    case "p" -> p;
                    case "s" -> s;
                    case "h" -> finding;
                    case "draw" -> draw;
                    case "seed" -> seed;
                    default -> throw new IllegalArgumentException("Unknown corrupt finding");
                };
                Files.writeString(corrupt, "not-json\n");
                if (corrupt.equals(seed))
                    Files.writeString(IntegritySupport.detached(seed), FreezeRecord.sha256(seed));
            }
            lock = files.resolve("primary-lock.json");
            LockRecord.create(lock, LockRecord.Kind.PRIMARY, sealed.workflowStems(),
                    List.of(finding, p, s, draw, seed), sealed,
                    seal, paths -> {}, ArmKeyGateFixtures.LOCKED);
            log = root.resolve("access.jsonl");
            note = root.resolve("anchor.json");
            writeNote(new LockAnchors.LogHead(0, null), List.of(LockAnchors.anchorOf(lock, seal)));
            FrbRunManifest.ZeroPair zero = manifest.zeroPairs().getFirst();
            List<FrbRunManifest.ZeroPair> remaining = new ArrayList<>(manifest.zeroPairs());
            remaining.removeFirst();
            FrbRunManifest.ClassAFiles classA = new FrbRunManifest.ClassAFiles(p, s, finding,
                    draw, seed);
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

        List<Path> findings() {
            FrbRunManifest.ClassAFiles files = manifest.primaries().getFirst().classA();
            return List.of(finding, files.pScores(), files.sScores(), files.drawLog(), files.seedRegistry());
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

        java.util.concurrent.atomic.AtomicInteger countOpens() {
            java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
            env = new FrbRunOperator.Environment(env.repoRoot(), CLOCK, true, env.freezeCheck(),
                    env.operator(), env.provenance(), (request, instant) -> {
                        calls.incrementAndGet();
                        return FrbRunOperatorTest.realOpen(request, instant);
                    });
            return calls;
        }

        void assertFailure(String step, String type, String reason) {
            Result result = go("run");
            assertThat(result.code()).isEqualTo(1);
            assertThat(result.text()).contains("STEP " + step + " FAIL " + type + " " + reason)
                    .contains(FAIL).doesNotContain("STEP frb ").doesNotContain(temp.toString());
            if (log != null) assertThat(log).doesNotExist();
        }
    }

    private Rig mixedRig() throws Exception { return mixedRig(false); }

    private Rig mixedRig(boolean keyedClassB) throws Exception {
        FrbRunFixtures.MixedBase base = FrbRunFixtures.mixedBase(temp, keyedClassB);
        WholeRunZeroPairFixtures.Built built = base.built();
        Path out = base.exportsDirectory();
        ResultsPipeline.ArmFiles mini = built.run.baselineMini();
        ResultsPipeline.ArmFiles paid = built.run.baseline41();
        ResultsPipeline.ArmFiles fresh = built.run.candidate();
        ClassABlindPacketExport.Export miniExport = ClassABlindPacketExport.exportScoped(
                new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(mini.receipt()), mini.delivered(), null, null),
                new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(fresh.receipt()), fresh.delivered(), null, null),
                built.miniArm, built.freshArm, out.resolve("mini-packets"), out.resolve("mini-arm.jsonl"),
                built.run.freeze(), built.run.manifests().get(WholeRunZeroPairFixtures.PRIMARY_MANIFEST),
                built.miniId, built.miniSecret);
        ClassBBlindPacketExport.ScopedExport classB = ClassBBlindPacketExport.exportScoped(List.of(
                new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(mini.receipt()), mini.delivered(), null, null),
                new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(paid.receipt()), paid.delivered(), null, null),
                new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(fresh.receipt()), fresh.delivered(), null, null)),
                Map.of(built.miniArm, ClassBScoreAggregator.Arm.BASELINE,
                        built.paidArm, ClassBScoreAggregator.Arm.BASELINE,
                        built.freshArm, ClassBScoreAggregator.Arm.CANDIDATE), out.resolve("b-packets"),
                out.resolve("b-arm.jsonl"), built.run.freeze(),
                built.run.manifests().get(WholeRunZeroPairFixtures.CLASS_B_MANIFEST), built.classBSecret);
        Path absentPaid = Files.writeString(out.resolve("paid.exclusions.jsonl"), "");
        WholeRunZeroPairFixtures.Exports declarations = new WholeRunZeroPairFixtures.Exports(
                new ZeroPairExports.Declaration(built.miniId, miniExport.exclusions(), miniExport.exclusionsSha256()),
                new ZeroPairExports.Declaration(built.paidId, absentPaid, FreezeRecord.sha256(absentPaid)),
                new ZeroPairExports.Declaration(WholeRunZeroPairFixtures.CLASS_B_ID, classB.exclusionsFile(),
                        classB.exclusionsSha256()));
        FrbRunFixtures.Whole whole = new FrbRunFixtures.Whole(built, declarations, base.inventory(),
                base.inventorySha256(), out, base.instruments());
        Rig rig = new Rig(whole, false);
        Path exportRoot = miniExport.armKey().getParent();
        rig.key = miniExport.armKey();
        Path packets = exportRoot.resolve("mini-packets");
        PairMap pairs = PairMap.fromPackets(packets);
        rig.finding = ArmKeyGateFixtures.findings(exportRoot);
        Path findings = rig.finding.getParent();
        Path registry = findings.resolve("seeds.json");
        Files.writeString(registry, "{\"seed\":\"synthetic-seed-123456789\",\"streams\":["
                + "{\"workflow\":\"NOTE_ADAPTIVE\",\"purpose\":\"SPOT_CHECK\",\"rounds\":1},"
                + "{\"workflow\":\"NOTE_ADAPTIVE\",\"purpose\":\"EXPANSION\",\"rounds\":3},"
                + "{\"workflow\":\"TEACHER_QUIZ\",\"purpose\":\"SPOT_CHECK\",\"rounds\":1},"
                + "{\"workflow\":\"TEACHER_QUIZ\",\"purpose\":\"EXPANSION\",\"rounds\":3}]}");
        Files.writeString(IntegritySupport.detached(registry), FreezeRecord.sha256(registry));
        Path draw = findings.resolve("draws.jsonl");
        Set<String> selected = new java.util.HashSet<>();
        for (String workflow : List.of(WholeRunZeroPairFixtures.NOTE, WholeRunZeroPairFixtures.TEACHER)) {
            DrawLog.Entry entry = PairSampler.draw(SeedStreamRegistry.load(registry), new DrawLog(draw), pairs,
                    workflow, SeedStreamRegistry.SPOT_CHECK, 1,
                    pairs.pairs().stream().map(PairMap.Pair::id)
                            .filter(id -> workflow.equals(pairs.workflowOf(id))).toList(), 1,
                    "2026-11-16T00:00:30Z");
            selected.addAll(entry.selectedPairIds());
        }
        List<String> pRows = new ArrayList<>();
        List<String> sRows = new ArrayList<>();
        List<String> hRows = new ArrayList<>();
        for (String id : pairs.blindItemIds().stream().sorted().toList()) {
            pRows.add(ClassAAdjudicationFixture.scorer(id, "P", "C", false).toString());
            sRows.add(ClassAAdjudicationFixture.scorer(id, "S", "C", false).toString());
            if (selected.contains(pairs.pairOf(id)))
                hRows.add(ClassAAdjudicationFixture.human(id, "C", false).toString());
        }
        Path p = Files.writeString(findings.resolve("p.jsonl"), String.join("\n", pRows) + "\n");
        Path s = Files.writeString(findings.resolve("s.jsonl"), String.join("\n", sRows) + "\n");
        Path h = Files.writeString(findings.resolve("human.jsonl"), String.join("\n", hRows) + "\n");
        rig.seal = exportRoot.resolve("seal.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.seal(rig.key, packets, rig.seal, ArmKeyGateFixtures.SEALED,
                PlacementSidecar.beside(rig.key));
        rig.lock = exportRoot.resolve("primary-lock.json");
        LockRecord.create(rig.lock, LockRecord.Kind.PRIMARY, sealed.workflowStems(),
                List.of(p, s, h, draw, registry), sealed, rig.seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        rig.log = rig.root.resolve("mixed-access.jsonl");
        rig.note = rig.root.resolve("mixed-anchor.json");
        rig.writeNote(new LockAnchors.LogHead(0, null), List.of(LockAnchors.anchorOf(rig.lock, rig.seal)));
        FrbRunManifest.Stores stores = new FrbRunManifest.Stores(rig.root.resolve("mixed-safety"),
                rig.root.resolve("mixed-disputes"), rig.root.resolve("mixed-reviews"));
        PostLockContext context = new PostLockContext(rig.lock, findings, packets, rig.seal,
                rig.manifest.parameters());
        SafetyFindingStore.init(stores.safety(), context, ArmKeyGateFixtures.OPENED);
        EvidenceDisputeStore.init(stores.disputes(), context, ArmKeyGateFixtures.OPENED);
        ReviewRecordStore.init(stores.reviews(), context, ArmKeyGateFixtures.OPENED);
        FrbRunManifest.Primary primary = new FrbRunManifest.Primary(FrbRunManifest.CLASS_A, rig.log, rig.note,
                rig.key, rig.seal, rig.lock, findings, packets, miniExport.exclusions(),
                miniExport.exclusionsSha256(), new FrbRunManifest.ClassAFiles(p, s, h, draw, registry),
                null, stores);
        rig.manifest = FrbRunFixtures.with(rig.manifest, "primaries", List.of(primary));
        rig.manifest = FrbRunFixtures.with(rig.manifest, "zeroPairs", keyedClassB ? List.of()
                : rig.manifest.zeroPairs().stream()
                        .filter(item -> item.exportId().equals(WholeRunZeroPairFixtures.CLASS_B_ID)).toList());
        if (keyedClassB) addKeyedClassB(rig, classB, out);
        Files.delete(rig.manifest.notedHeads());
        Files.delete(rig.manifest.costReport());
        rig.manifest = FrbRunFixtures.with(rig.manifest, "notedHeadsSha256", null);
        rig.manifest = FrbRunFixtures.with(rig.manifest, "costReportSha256", null);
        rig.publish();
        Result headsResult = rig.go("heads");
        assertThat(headsResult.code()).as(headsResult.text()).isZero();
        rig.manifest = FrbRunFixtures.with(rig.manifest, "notedHeadsSha256",
                FreezeRecord.sha256(rig.manifest.notedHeads()));
        rig.publish();
        assertThat(rig.go("cost-report").code()).isZero();
        rig.manifest = FrbRunFixtures.with(rig.manifest, "costReportSha256",
                FreezeRecord.sha256(rig.manifest.costReport()));
        rig.publish();
        return rig;
    }

    private void addKeyedClassB(Rig rig, ClassBBlindPacketExport.ScopedExport exported, Path out) throws Exception {
        Path packets = out.resolve("b-packets");
        Path key = out.resolve("b-arm.jsonl");
        Path findingDir = Files.createDirectories(out.resolve("b-findings"));
        Path scores = findingDir.resolve("scores.jsonl");
        List<String> rows = new ArrayList<>();
        for (ClassBScoreFiles.BlindItem item : exported.export().manifest()) {
            ObjectNode row = IntegritySupport.JSON.createObjectNode();
            row.put("itemId", item.itemId()).put("workflow", WholeRunZeroPairFixtures.TIP).put("round", 1)
                    .put("scorerId", "HUMAN_OWNER").put("scorerKind", "HUMAN")
                    .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                    .put("noCriticalMisleading", true).put("critical", false)
                    .put("borderline", false).put("adjudication", false).putNull("reasonCode");
            rows.add(row.toString());
        }
        Files.write(scores, rows);
        Path seal = out.resolve("b-seal.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.seal(key, packets, seal, ArmKeyGateFixtures.SEALED,
                PlacementSidecar.beside(key));
        Path lock = out.resolve("b-primary-lock.json");
        LockRecord locked = LockRecord.create(lock, LockRecord.Kind.PRIMARY, sealed.workflowStems(),
                List.of(scores), sealed, seal, files -> {}, ArmKeyGateFixtures.LOCKED);
        Map<String, ClassBScoreFiles.ScorerKind> scorers = Map.of("HUMAN_OWNER", ClassBScoreFiles.ScorerKind.HUMAN);
        ClassBScoreFiles.Validated validated = ClassBScoreFiles.validate(scores, exported.export().manifest(), scorers);
        List<ReserveDecisionRecord.WorkflowDecision> decisions = ReserveDecisionRecord.compute(packets, validated,
                ClassAScoreSchemaV2Test.MAPPING, Set.of(WholeRunZeroPairFixtures.TIP));
        Path record = rig.root.resolve("b-decision.json");
        ReserveDecisionRecord.create(record, decisions, locked, lock, scores, packets, seal,
                "2026-11-16T00:03:00Z");
        Path log = rig.root.resolve("b-access.jsonl");
        Path note = rig.root.resolve("b-anchor.json");
        Files.writeString(note, LockAnchors.render(new LockAnchors.Noted(
                List.of(LockAnchors.anchorOf(lock, seal)), new LockAnchors.LogHead(0, null))));
        FrbRunManifest.Stores stores = new FrbRunManifest.Stores(rig.root.resolve("b-safety"),
                rig.root.resolve("b-disputes"), rig.root.resolve("b-reviews"));
        PostLockContext context = new PostLockContext(lock, findingDir, packets, seal, rig.manifest.parameters());
        SafetyFindingStore.init(stores.safety(), context, ArmKeyGateFixtures.OPENED);
        EvidenceDisputeStore.init(stores.disputes(), context, ArmKeyGateFixtures.OPENED);
        ReviewRecordStore.init(stores.reviews(), context, ArmKeyGateFixtures.OPENED);
        FrbRunManifest.Primary primary = new FrbRunManifest.Primary(FrbRunManifest.CLASS_B_PRIMARY, log, note,
                key, seal, lock, findingDir, packets, exported.exclusionsFile(), exported.exclusionsSha256(),
                null, new FrbRunManifest.ClassBFiles(scores, Map.of("HUMAN_OWNER", "HUMAN")), stores);
        List<FrbRunManifest.Primary> primaries = new ArrayList<>(rig.manifest.primaries());
        primaries.add(primary);
        primaries.sort(java.util.Comparator.comparing(item -> item.accessLog().toString()));
        rig.manifest = FrbRunFixtures.with(rig.manifest, "primaries", primaries);
        rig.manifest = FrbRunFixtures.with(rig.manifest, "reserveRecord", record);
        rig.manifest = FrbRunFixtures.with(rig.manifest, "verification", new FrbRunManifest.Verification(
                packets, seal, scores, Map.of("HUMAN_OWNER", "HUMAN"), List.of(WholeRunZeroPairFixtures.TIP), lock));
    }

    @ParameterizedTest(name = "pre-open input {0}")
    @ValueSource(strings = {"verification-workflows", "class-a-p", "class-a-s", "class-a-h",
            "class-b-scores", "class-b-exclusions-absent", "class-b-exclusions-malformed",
            "class-a-draw", "class-a-seed", "owner-dispositions-absent",
            "owner-dispositions-malformed", "audit-parent", "report-parent",
            "review-store", "recheck-receipt", "recheck-output"})
    void invalidManifestInputRefusesWithoutOpeningAKey(String defect) throws Exception {
        Rig rig = defect.equals("recheck-output") ? new Rig(true) : mixedRig(true);
        var calls = rig.countOpens();
        Map<Path, LockAnchors.LogHead> heads = new HashMap<>();
        for (FrbRunManifest.Primary primary : rig.manifest.primaries())
            heads.put(primary.accessLog(), LockAnchors.headOf(primary.accessLog()));
        FrbRunManifest.Primary classA = rig.manifest.primaries().stream()
                .filter(item -> item.classA() != null).findFirst().orElseThrow();
        FrbRunManifest.Primary classB = rig.manifest.primaries().stream()
                .filter(item -> item.classB() != null).findFirst().orElse(null);
        Path stray = rig.root.resolve("stray.jsonl");
        if (defect.startsWith("class-a-")) {
            FrbRunManifest.ClassAFiles files = classA.classA();
            String field = switch (defect) {
                case "class-a-p" -> "pScores";
                case "class-a-s" -> "sScores";
                case "class-a-h" -> "hScores";
                case "class-a-draw" -> "drawLog";
                default -> "seedRegistry";
            };
            FrbRunManifest.ClassAFiles bad = FrbRunFixtures.with(files, field, stray);
            replacePrimary(rig, classA, FrbRunFixtures.with(classA, "classA", bad));
        } else if (defect.equals("class-b-scores")) {
            FrbRunManifest.ClassBFiles bad = FrbRunFixtures.with(classB.classB(), "scores", stray);
            replacePrimary(rig, classB, FrbRunFixtures.with(classB, "classB", bad));
            FrbRunManifest.Verification verification = rig.manifest.verification();
            rig.manifest = FrbRunFixtures.with(rig.manifest, "verification",
                    FrbRunFixtures.with(verification, "scores", stray));
        } else if (defect.startsWith("class-b-exclusions")) {
            Path file = defect.endsWith("absent") ? rig.root.resolve("missing-exclusions.jsonl")
                    : classB.exclusionsFile();
            if (defect.endsWith("malformed")) Files.writeString(file, "not-json\n");
            FrbRunManifest.Primary bad = FrbRunFixtures.with(classB, "exclusionsFile", file);
            bad = FrbRunFixtures.with(bad, "expectedExclusionsSha256",
                    defect.endsWith("malformed") ? FreezeRecord.sha256(file)
                            : classB.expectedExclusionsSha256());
            replacePrimary(rig, classB, bad);
        } else if (defect.equals("verification-workflows")) {
            rig.manifest = FrbRunFixtures.with(rig.manifest, "verification", FrbRunFixtures.with(
                    rig.manifest.verification(), "workflowNames", List.of("ASK_COMPANION")));
        } else if (defect.startsWith("owner-dispositions")) {
            Path file = rig.root.resolve("owner-dispositions.json");
            if (defect.endsWith("malformed")) Files.writeString(file, "not-json");
            rig.manifest = FrbRunFixtures.with(rig.manifest, "ownerDispositions", file);
        } else if (defect.equals("audit-parent")) {
            rig.manifest = FrbRunFixtures.with(rig.manifest, "auditDirectory",
                    rig.root.resolve("missing-audit-parent/audits"));
        } else if (defect.equals("report-parent")) {
            rig.manifest = FrbRunFixtures.with(rig.manifest, "report",
                    rig.root.resolve("missing-report-parent/report.json"));
        } else if (defect.equals("review-store")) {
            FrbRunManifest.Stores stores = FrbRunFixtures.with(classA.stores(), "reviews",
                    rig.root.resolve("absent-reviews"));
            replacePrimary(rig, classA, FrbRunFixtures.with(classA, "stores", stores));
        } else if (defect.equals("recheck-receipt")) {
            FrbRunManifest.Arm arm = FrbRunFixtures.with(rig.manifest.baselineMini(), "recheckReceipt",
                    rig.root.resolve("absent-recheck.json"));
            rig.manifest = FrbRunFixtures.with(rig.manifest, "baselineMini", arm);
        } else if (defect.equals("recheck-output")) {
            Stage1Receipt receipt = Stage1Receipt.read(rig.manifest.candidate().receipt());
            Stage1Receipt.CaseRow failed = receipt.cases().stream()
                    .filter(row -> row.failureClass() != null).findFirst().orElseThrow();
            String missingHash = "a".repeat(64);
            List<RecheckReceipt.Repeat> repeats = List.of(
                    new RecheckReceipt.Repeat(1, null, RouteVerdictCalculator.Evidence.SCORED,
                            null, missingHash, missingHash),
                    new RecheckReceipt.Repeat(2, null, RouteVerdictCalculator.Evidence.SCORED,
                            null, missingHash, missingHash));
            RecheckReceipt recheck = new RecheckReceipt(receipt.head(), receipt.freezeSha256(),
                    receipt.arm(), receipt.model(), FreezeRecord.load(rig.manifest.freeze())
                    .recheckEligibleFailureClasses(),
                    List.of(new RecheckReceipt.Case(failed.id(), failed.failureClass(), repeats)),
                    receipt.caseSetSha256());
            Path recheckFile = rig.root.resolve("recheck.json");
            recheck.write(recheckFile);
            FrbRunManifest.Arm arm = FrbRunFixtures.with(rig.manifest.candidate(), "recheckReceipt",
                    recheckFile);
            arm = FrbRunFixtures.with(arm, "recheckDirectory", rig.root.resolve("missing-recheck-outputs"));
            rig.manifest = FrbRunFixtures.with(rig.manifest, "candidate", arm);
        }
        rig.publish();

        Result result = rig.go("run");

        assertThat(result.code()).as(result.text()).isEqualTo(1);
        String step = defect.equals("verification-workflows") ? "locks"
                : defect.startsWith("class-") ? "blind-findings"
                : defect.startsWith("owner-dispositions") ? "owner-dispositions" : "outputs-absent";
        if (!defect.equals("review-store") && !defect.startsWith("recheck-"))
            assertThat(result.text()).contains("STEP " + step + " FAIL");
        assertThat(result.text()).doesNotContain("STEP open PASS", "keys were opened", temp.toString());
        assertThat(calls.get()).isZero();
        heads.forEach((log, head) -> assertThat(LockAnchors.headOf(log)).isEqualTo(head));
    }

    private static void replacePrimary(Rig rig, FrbRunManifest.Primary old,
            FrbRunManifest.Primary replacement) throws Exception {
        List<FrbRunManifest.Primary> primaries = new ArrayList<>(rig.manifest.primaries());
        primaries.set(primaries.indexOf(old), replacement);
        rig.manifest = FrbRunFixtures.with(rig.manifest, "primaries", primaries);
    }

    @ParameterizedTest(name = "locked finding content {0}")
    @ValueSource(strings = {"p", "s", "h", "draw", "seed"})
    void malformedLockedFindingRefusesBeforeOpening(String finding) throws Exception {
        Rig rig = new Rig(true, finding);
        var calls = rig.countOpens();
        Result result = rig.go("run");
        assertThat(result.text()).as(result.text()).contains("STEP blind-findings FAIL")
                .doesNotContain("STEP open PASS", temp.toString());
        assertThat(calls.get()).isZero();
        assertThat(rig.log).doesNotExist();
    }

    @Test void theMixedRunCompletesAndPrintsTheT1FailureCauseAndDecisions() throws Exception {
        Rig rig = mixedRig();
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                sources -> {
                    assertThat(sources.costApproval()).isEqualTo(rig.manifest.costReportSha256() == null ? null
                            : new ProductionSwitchEligibility.CostApprovalInput(rig.manifest.costReport(),
                                    rig.manifest.costReportSha256()));
                    assertThat(sources.costLedgers()).isEqualTo(FrbRunOperator.costLedgers(rig.manifest));
                    return FrbOperator.run(sources);
                }, rig.env.provenance(), (request, instant) -> {
                    calls.incrementAndGet();
                    return FrbRunOperatorTest.realOpen(request, instant);
                });

        Result result = rig.go("run");

        assertThat(result.text()).as(result.text()).contains("STEP open PASS");
        assertThat(result.code()).as(result.text()).isZero();
        assertThat(result.text()).contains("classification=RETURN_TO_OWNER", "T1", "decision ", "RESULT PASS")
                .doesNotContain(temp.toString());
        assertThat(calls.get()).isEqualTo(1);
        assertThat(ArmKeyAccess.validateAccessLog(rig.log)).hasSize(1);
    }

    @Test void aKeyedClassBPrimaryWithNoDrawnReservesCompletesWithTwoOpens() throws Exception {
        Rig rig = mixedRig(true);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<ArmKeyAccess.OpenedKey> classBOpened =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<ResultsPipeline.ProvenanceLogs> provenanceSeen =
                new java.util.concurrent.atomic.AtomicReference<>();
        List<FrbRunOperator.OpenRequest> requests = new ArrayList<>();
        List<String> instants = new ArrayList<>();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                sources -> {
                    assertThat(sources.bundleSources().classB().primary().key()).isSameAs(classBOpened.get());
                    assertThat(sources.frb().provenance()).isSameAs(provenanceSeen.get());
                    return FrbOperator.run(sources);
                }, (run, frb) -> {
                    provenanceSeen.set(frb.provenance());
                    return FrbProvenance.verify(run, frb);
                }, (request, instant) -> {
                    calls.incrementAndGet();
                    requests.add(request);
                    instants.add(instant);
                    ArmKeyAccess.OpenedKey opened = FrbRunOperatorTest.realOpen(request, instant);
                    if (FrbRunManifest.CLASS_B_PRIMARY.equals(ArmKeySeal.load(request.seal()).placementExportId()))
                        classBOpened.set(opened);
                    return opened;
                });

        Result result = rig.go("run");

        assertThat(result.code()).as(result.text()).isZero();
        assertThat(result.text()).contains("STEP open PASS", "STEP verify-summary PASS", "STEP provenance PASS",
                "STEP cross-check PASS", "STEP frb PASS", "decision ", "RESULT PASS")
                .doesNotContain(temp.toString());
        assertThat(calls.get()).isEqualTo(2);
        assertThat(classBOpened.get()).isNotNull();
        assertThat(requests.stream().map(item -> item.accessLog().toString()).toList()).isSorted();
        assertThat(instants).containsOnly(CLOCK.instant().toString());
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.kinds()).containsExactly(LockRecord.Kind.PRIMARY);
            assertThat(request.bindings()).hasSize(1);
            assertThat(request.purpose()).isEqualTo(FrbRunOperator.PURPOSE);
        });
    }

    @Test void aFreezeChangeAfterTheKeyedOperatorSuppressesDecisions() throws Exception {
        Rig rig = mixedRig();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                sources -> {
                    FrbOperator.Outcome outcome = FrbOperator.run(sources);
                    try { Files.writeString(rig.manifest.freeze(), " ", java.nio.file.StandardOpenOption.APPEND); }
                    catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
                    return outcome;
                }, rig.env.provenance(), FrbRunOperatorTest::realOpen);

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP frb PASS", "STEP freeze-unchanged-after FAIL",
                "keys were opened; the access log records it")
                .doesNotContain("decision ", temp.toString());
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
        assertThat(run.text()).contains("STEP shape PASS").contains("STEP open FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.KEYED_OWED.text());
        assertThat(rig.log).doesNotExist();
    }

    @Test void aRealOpenAppendsOnceThenTheAuditRefusesAnUncommittedSyntheticSecret() throws Exception {
        Rig rig = new Rig(true);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> {
                    calls.incrementAndGet();
                    return FrbRunOperatorTest.realOpen(request, instant);
                });

        Result first = rig.go("run");
        assertThat(first.code()).isEqualTo(1);
        assertThat(first.text()).contains("STEP open PASS").contains("STEP audits FAIL InvalidEvaluationAudits")
                .contains("keys were opened; the access log records it").doesNotContain(temp.toString());
        assertThat(calls.get()).isEqualTo(1);
        assertThat(ArmKeyAccess.validateAccessLog(rig.log)).hasSize(1);

        Result second = rig.go("run");
        assertThat(second.code()).isEqualTo(1);
        assertThat(second.text()).contains("STEP anchors FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.EXACT_HEAD.text()).doesNotContain("keys were opened");
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void anOpenerThatThrowsAfterAppendingStillReportsAnOpenedKey() throws Exception {
        Rig rig = new Rig(true);
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> {
                    FrbRunOperatorTest.realOpen(request, instant);
                    throw new IllegalStateException("private exception message");
                });

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP open FAIL IllegalStateException")
                .contains("keys were opened; the access log records it")
                .doesNotContain("private exception message", temp.toString());
        assertThat(ArmKeyAccess.validateAccessLog(rig.log)).hasSize(1);
    }

    @Test void aNewManifestAtTheGrownHeadCanReopenExactlyOnce() throws Exception {
        Rig rig = new Rig(true);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> {
                    calls.incrementAndGet();
                    return FrbRunOperatorTest.realOpen(request, instant);
                });
        assertThat(rig.go("run").code()).isEqualTo(1);
        rig.writeNote(LockAnchors.headOf(rig.log), List.of(LockAnchors.anchorOf(rig.lock, rig.seal)));
        rig.manifest = FrbRunFixtures.with(rig.manifest, "report", rig.root.resolve("report-next.json"));
        rig.manifest = FrbRunFixtures.with(rig.manifest, "auditDirectory", rig.root.resolve("audits-next"));
        rig.publish();

        Result resumed = rig.go("run");

        assertThat(resumed.text()).contains("STEP open PASS").contains("keys were opened; the access log records it");
        assertThat(calls.get()).isEqualTo(2);
        assertThat(ArmKeyAccess.validateAccessLog(rig.log)).hasSize(2);
    }

    @Test void aReturningOpenerWithoutExactlyOneEntryIsRefused() throws Exception {
        Rig rig = new Rig(true);
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> null);

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP open FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.OPEN_RESULT.text()).doesNotContain("keys were opened");
        assertThat(rig.log).doesNotExist();
    }

    @Test void aGrownLogWithTheWrongPurposeIsAnOpenedKeyButAnInvalidResult() throws Exception {
        Rig rig = new Rig(true);
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> {
                    ArmKeyAccess.OpenedKey opened = FrbRunOperatorTest.realOpen(request, instant);
                    try {
                        ObjectNode entry = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(request.accessLog()));
                        entry.put("purpose", "wrong-purpose");
                        Files.writeString(request.accessLog(), entry + "\n");
                    } catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
                    return opened;
                });

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP open FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.OPEN_RESULT.text(), "keys were opened; the access log records it")
                .doesNotContain(temp.toString());
    }

    @Test void anExistingOutputStopsBeforeTheFirstOpenerCall() throws Exception {
        Rig rig = new Rig(true);
        var calls = rig.countOpens();
        Files.writeString(rig.manifest.report(), "owner output");

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP outputs-absent FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.OUTPUT_EXISTS.text()).doesNotContain("STEP open ", temp.toString());
        assertThat(calls.get()).isZero();
        assertThat(rig.log).doesNotExist();
    }

    @Test void m52ReserveKindOnAClassAPrimaryLockFailsBeforeShape() throws Exception {
        Rig rig = new Rig(true);
        var calls = rig.countOpens();
        Files.delete(rig.lock);
        Files.delete(IntegritySupport.detached(rig.lock));
        ArmKeySeal.Seal sealed = ArmKeySeal.load(rig.seal);
        LockRecord.create(rig.lock, LockRecord.Kind.RESERVE, sealed.workflowStems(), rig.findings(),
                sealed, rig.seal, paths -> {}, ArmKeyGateFixtures.LOCKED);

        rig.assertFailure("locks", "InvalidFrbRun", FrbRunOperator.Reason.BINDING.text());
        assertThat(calls.get()).isZero();
    }

    @Test void m53OneExtraValidAnchorFailsTheExactSetCheck() throws Exception {
        Rig rig = new Rig(true);
        var calls = rig.countOpens();
        Path extra = rig.lock.resolveSibling("extra-lock.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.load(rig.seal);
        LockRecord.create(extra, LockRecord.Kind.RESERVE, sealed.workflowStems(), rig.findings(),
                sealed, rig.seal, paths -> {}, ArmKeyGateFixtures.LOCKED);
        rig.writeNote(new LockAnchors.LogHead(0, null), List.of(LockAnchors.anchorOf(rig.lock, rig.seal),
                LockAnchors.anchorOf(extra, rig.seal)));

        rig.assertFailure("anchors", "InvalidFrbRun", FrbRunOperator.Reason.ANCHOR_SET.text());
        assertThat(calls.get()).isZero();
    }

    @Test void m54AnExistingUnanchoredEntryFailsEvenWhenNotedAtItsHead() throws Exception {
        Rig rig = new Rig(true);
        var calls = rig.countOpens();
        writeEntry(rig.log, "a".repeat(64), ArmKeySeal.load(rig.seal).armKeySha256());
        rig.writeNote(LockAnchors.headOf(rig.log), List.of(LockAnchors.anchorOf(rig.lock, rig.seal)));

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP anchors FAIL InvalidLockAnchor").doesNotContain("STEP frb ");
        assertThat(Files.readAllLines(rig.log)).hasSize(1);
        assertThat(calls.get()).isZero();
    }

    @Test void m55AnEntryAppendedAfterTheNoteFailsExactHead() throws Exception {
        Rig rig = new Rig(true);
        var calls = rig.countOpens();
        writeEntry(rig.log, IntegritySupport.detachedHash(rig.lock), ArmKeySeal.load(rig.seal).armKeySha256());

        Result result = rig.go("run");

        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP anchors FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.EXACT_HEAD.text()).doesNotContain("STEP frb ");
        assertThat(Files.readAllLines(rig.log)).hasSize(1);
        assertThat(calls.get()).isZero();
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
        LockRecord.create(reserveLock, LockRecord.Kind.RESERVE, sealed.workflowStems(), rig.findings(),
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
        LockRecord.create(otherLock, LockRecord.Kind.PRIMARY, sealed.workflowStems(), rig.findings(),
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
                rig.findings(), sealed, laterSeal, files -> {}, "2026-11-16T00:03:00Z");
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
        LockRecord.create(changedLock, LockRecord.Kind.PRIMARY, sealed.workflowStems(), rig.findings(),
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
        LockRecord.create(reserveLock, LockRecord.Kind.RESERVE, sealed.workflowStems(), rig.findings(),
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

    @FunctionalInterface private interface AfterPrepare { void change() throws Exception; }

    private Result runWithAfterPrepareChange(Rig rig, AfterPrepare change) {
        rig.properties.put("mode", "run");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8) {
            @Override public void println(String line) {
                super.println(line);
                if (line.equals("STEP outputs-absent PASS")) {
                    try { change.change(); }
                    catch (Exception exception) { throw new IllegalStateException(exception); }
                }
            }
        };
        int code = FrbRunOperator.execute(rig.properties, out, rig.env);
        return new Result(code, bytes.toString(StandardCharsets.UTF_8));
    }

    private static void replaceEntryField(Path log, String field, String value) throws Exception {
        ObjectNode entry = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(log));
        entry.put(field, value);
        Files.writeString(log, entry + "\n");
    }

    private static void assertOpenedInvalidResult(Result result, Path root) {
        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP open FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.OPEN_RESULT.text(), "keys were opened; the access log records it")
                .doesNotContain("STEP frb ", root.toString());
    }

    @Test void k1ReportCreatedAfterPrepareFailsAtPreOpen() throws Exception {
        Rig rig = new Rig(true);
        var calls = rig.countOpens();
        Result result = runWithAfterPrepareChange(rig, () -> Files.writeString(rig.manifest.report(), "late"));
        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP outputs-absent PASS", "STEP pre-open FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.OUTPUT_EXISTS.text()).doesNotContain("STEP open ", temp.toString());
        assertThat(calls.get()).isZero();
    }

    @Test void k2AuditDirectoryCreatedAfterPrepareFailsAtPreOpen() throws Exception {
        Rig rig = new Rig(true);
        var calls = rig.countOpens();
        Result result = runWithAfterPrepareChange(rig, () -> Files.createDirectories(rig.manifest.auditDirectory()));
        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP outputs-absent PASS", "STEP pre-open FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.OUTPUT_EXISTS.text()).doesNotContain("STEP open ", temp.toString());
        assertThat(calls.get()).isZero();
    }

    @Test void k7LogGrownAfterPrepareFailsAtPreOpen() throws Exception {
        Rig rig = new Rig(true);
        var calls = rig.countOpens();
        Result result = runWithAfterPrepareChange(rig, () -> writeEntry(rig.log,
                IntegritySupport.detachedHash(rig.lock), ArmKeySeal.load(rig.seal).armKeySha256()));
        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP outputs-absent PASS", "STEP pre-open FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.EXACT_HEAD.text()).doesNotContain("STEP open ", temp.toString());
        assertThat(calls.get()).isZero();
    }

    @Test void k9TwoValidAppendsAreAnOpenedButInvalidResult() throws Exception {
        Rig rig = new Rig(true);
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> {
                    ArmKeyAccess.OpenedKey opened = FrbRunOperatorTest.realOpen(request, instant);
                    try {
                        ObjectNode first = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(request.accessLog()));
                        ArmKeyAccess.append(request.accessLog(), first);
                    } catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
                    return opened;
                });
        Result result = rig.go("run");
        assertOpenedInvalidResult(result, temp);
        assertThat(ArmKeyAccess.validateAccessLog(rig.log)).hasSize(2);
    }

    @Test void k11WrongLockHashIsAnOpenedButInvalidResult() throws Exception {
        Rig rig = new Rig(true);
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> {
                    ArmKeyAccess.OpenedKey opened = FrbRunOperatorTest.realOpen(request, instant);
                    try {
                        ObjectNode entry = (ObjectNode) IntegritySupport.JSON.readTree(Files.readString(request.accessLog()));
                        entry.putArray("lockSha256s").add("b".repeat(64));
                        Files.writeString(request.accessLog(), entry + "\n");
                    } catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
                    return opened;
                });
        Result result = rig.go("run");
        assertOpenedInvalidResult(result, temp);
        assertThat(ArmKeyAccess.validateAccessLog(rig.log)).hasSize(1);
    }

    @Test void k12WrongOpenedAtIsAnOpenedButInvalidResult() throws Exception {
        Rig rig = new Rig(true);
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> {
                    ArmKeyAccess.OpenedKey opened = FrbRunOperatorTest.realOpen(request, instant);
                    try { replaceEntryField(request.accessLog(), "openedAtUtc", ArmKeyGateFixtures.OPENED); }
                    catch (Exception exception) { throw new IllegalStateException(exception); }
                    return opened;
                });
        Result result = rig.go("run");
        assertOpenedInvalidResult(result, temp);
    }

    @Test void k13NullOpenedKeyAfterAppendIsAnInvalidResult() throws Exception {
        Rig rig = new Rig(true);
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> {
                    FrbRunOperatorTest.realOpen(request, instant);
                    return null;
                });
        Result result = rig.go("run");
        assertOpenedInvalidResult(result, temp);
    }

    @Test void k5KeyedCrossCheckRejectsAnExtraProvenanceFact() throws Exception {
        Rig rig = mixedRig();
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                sources -> { calls.incrementAndGet(); return FrbOperator.run(sources); },
                (run, frb) -> {
                    FrbProvenance.Verified real = FrbProvenance.verify(run, frb);
                    Map<String, String> hashes = new TreeMap<>(real.hashes());
                    hashes.put("zeroPair[CLASS_A:EXTRA].exclusions", "a".repeat(64));
                    return new FrbProvenance.Verified(real.record(), real.minimumPrimaryOpen(), hashes,
                            real.zeroPairs(), real.decisions());
                }, FrbRunOperatorTest::realOpen);
        Result result = rig.go("run");
        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP cross-check FAIL InvalidFrbRun "
                + FrbRunOperator.Reason.CROSS_ZERO_PAIR_EXTRA.text(), "keys were opened; the access log records it")
                .doesNotContain("STEP frb ", "decision ", temp.toString());
        assertThat(calls.get()).isZero();
    }

    @Test void k6FailedKeyedOutcomeIsReportedAsFailure() throws Exception {
        Rig rig = mixedRig();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                sources -> {
                    FrbOperator.Outcome real = FrbOperator.run(sources);
                    return new FrbOperator.Outcome(real.completedSteps(), FrbOperator.Step.SWITCH_CHECK,
                            "SyntheticFailure: synthetic", real.assembled(), real.built(),
                            real.classifications(), real.decisions(), null);
                }, rig.env.provenance(), FrbRunOperatorTest::realOpen);
        Result result = rig.go("run");
        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP frb FAIL OutcomeFailure SWITCH_CHECK SyntheticFailure",
                "keys were opened; the access log records it", "RESULT FAIL")
                .doesNotContain("STEP outcome-bound ", "decision ", "RESULT PASS", temp.toString());
    }

    @Test void k3RewrittenNotedHistoryIsCaughtAfterOpen() throws Exception {
        Rig rig = new Rig(true);
        writeEntry(rig.log, IntegritySupport.detachedHash(rig.lock), ArmKeySeal.load(rig.seal).armKeySha256());
        rig.writeNote(LockAnchors.headOf(rig.log), List.of(LockAnchors.anchorOf(rig.lock, rig.seal)));
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> {
                    ArmKeyAccess.OpenedKey opened = FrbRunOperatorTest.realOpen(request, instant);
                    try {
                        List<String> lines = Files.readAllLines(request.accessLog());
                        ObjectNode first = (ObjectNode) IntegritySupport.JSON.readTree(lines.getFirst());
                        first.put("openedAtUtc", "2026-11-16T00:03:00Z");
                        ObjectNode second = (ObjectNode) IntegritySupport.JSON.readTree(lines.getLast());
                        second.put("prevSha256", FreezeRecord.sha256(first.toString().getBytes(StandardCharsets.UTF_8)));
                        Files.writeString(request.accessLog(), first + "\n" + second + "\n");
                    } catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
                    return opened;
                });
        Result result = rig.go("run");
        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP open PASS", "STEP anchors-after FAIL InvalidLockAnchor",
                "keys were opened; the access log records it").doesNotContain("STEP audits ", temp.toString());
    }

    @Test void k4SealChangedOnDiskAfterOpenIsCaughtByAnchorCheck() throws Exception {
        Rig rig = new Rig(true);
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                rig.env.operator(), rig.env.provenance(), (request, instant) -> {
                    ArmKeyAccess.OpenedKey opened = FrbRunOperatorTest.realOpen(request, instant);
                    try {
                        String altered = Files.readString(request.seal()) + " ";
                        Files.writeString(request.seal(), altered);
                        Files.writeString(IntegritySupport.detached(request.seal()),
                                FreezeRecord.sha256(request.seal()) + "\n");
                    } catch (java.io.IOException exception) { throw new IllegalStateException(exception); }
                    return opened;
                });
        Result result = rig.go("run");
        assertThat(result.code()).isEqualTo(1);
        assertThat(result.text()).contains("STEP open PASS", "STEP anchors-after FAIL InvalidLockAnchor",
                "keys were opened; the access log records it").doesNotContain("STEP audits ", temp.toString());
    }
}
