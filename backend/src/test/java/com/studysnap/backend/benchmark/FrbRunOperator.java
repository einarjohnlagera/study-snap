package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * The FRB run driver. The keyed operator driver composes the verified steps and opens keys only after every
 * key-free precondition passes. The three preparatory modes never open a key. A whole run opens none; its shape
 * is decided by {@code FrbProvenance.keyless}, never by a manifest flag.
 *
 * <p>The key-free phase refuses, before any file is written: the freeze guard, the freeze inventory, the scorer
 * instruments, the budget checks, the export-set and role rules (d), every lock binding and the time rule,
 * the anchors and the exact
 * access-log head, the ledgers and the noted heads, the cost report digest, and any output that already exists.
 * Driver refusals are INTEGRITY-ONLY: nothing requires an opener call, a non-empty note map, a reserve record or an
 * eligible outcome; when every step completed the classifications are printed even if they FAIL.
 *
 * <p>Output safety: only a step name, PASS or FAIL, the class name of a failure, this class's fixed reasons,
 * digests, route classifications and counts are printed; never an exception message of another class, a path, a
 * key, a score or note text.
 *
 * <p>KNOWN LIMITS. (1) A false class-A zero-pair declaration in a MIXED run is detected authoritatively only after the
 * other keys are opened (the re-selection needs the assembled bundle): a false declaration costs a re-open, the
 * safe direction. (2) A zero-pair drawn reserve contributes no RESERVE lock; nothing proves its receipts were
 * unchanged before the first primary open. Bounded: its only outcome is RESERVE_EVIDENCE_UNRESOLVED
 * (RETURN_TO_OWNER, never PASS or fallback); same gap as KNOWN LIMIT (1) for class A.
 * (3) The anchor notes, the heads file, the cost
 * report digest and the manifest digest are owner-supplied and recorded outside the repository; code cannot prove
 * when they were noted. (4) The freeze guard dirty-tree check is the real git check only in the production
 * environment; tests reach the head rule through the head-injecting overload and cannot reach the dirty tree.
 * (5) Only the opt-in FrbRunOperatorTest is this driver's key-opening operator entry point; an open on another
 * path is undetectable here. The manifest
 * and its paths are owner-supplied; a key in a non-key slot could be read by a digest check, while key slots are
 * checked only for existence in the key-free phase. Sol is not supported. Decisions are advice for the owner.
 * Re-running requires a new manifest, new notes at grown log heads and new output paths; it re-opens each key.
 * Concurrent JVMs are not serialized by this driver.
 * D = S_r disjoint-union Z_r: receipts, bundle reserve parts and verdicts use all drawn workflows D;
 * provenance reserves, locks, anchors, ledgers, opens, R28 and audits use sealed workflows S_r.
 * Z_r requires a sealed CLASS_B_PRIMARY; a zero-pair primary refuses every reserve declaration.
 */
final class FrbRunOperator {
    static final String PREFIX = "llm.benchmark.frbrun.";
    static final String MODE_CHECK = "check";
    static final String MODE_HEADS = "heads";
    static final String MODE_COST_REPORT = "cost-report";
    static final String MODE_RUN = "run";
    static final String PURPOSE = "frb-run";
    private static final String CLASS_B_PRIMARY = FrbRunManifest.CLASS_B_PRIMARY;
    private static final String CLASS_A_PREFIX = "CLASS_A:";
    private static final String RESERVE_PREFIX = FreezeInventory.CLASS_B_RESERVE_PREFIX;
    private static final String EXCLUSIONS_SUFFIX = ".exclusions.jsonl";
    private static final String HEADS_SCHEMA = "schema";
    private static final String HEADS = "heads";
    private static final String SAFETY = "safety";
    private static final String DISPUTES = "disputes";
    private static final String REVIEWS = "reviews";
    private static final String SEQ = "seq";
    private static final String SHA256 = "sha256";
    private static final String ZERO_PAIR_PREFIX = "zeroPair[";
    private static final String ZERO_PAIR_SUFFIX = "].exclusions";
    private static final String RESULT = "RESULT ";
    private static final String STEP = "STEP ";
    private static final Rational ALPHA = Rational.of(1, 100);

    private FrbRunOperator() {}

    /** The driver's own refusals, each with a fixed text; nothing dynamic is ever added to a message. */
    enum Reason {
        UNKNOWN_MODE("The mode is not one of check, heads, cost-report, run"),
        PROPERTY("A required property is missing or invalid"),
        ARM_NOT_FROZEN("The run arm is not in the freeze"),
        INSTRUMENTS("The freeze does not pin all five scorer instruments"),
        COMPATIBILITY_DIRECTORY("The compatibility reports directory does not exist"),
        BUDGET("The run is not within the recorded budget"),
        EXPORT_SET("The sealed and declared exports do not cover the inventory exactly"),
        EXPORT_ROLE("An export role, its id or its lock is inconsistent"),
        DECLARATION("A zero-pair declaration fails its key-free pre-check"),
        RECORD_SHAPE("The reserve record, verification and reserve exports do not match the zero-pair class-B rule"),
        DRAWN_SET("The declared reserve exports differ from the drawn set"),
        TIME("A lock or seal time is not strictly before the single run instant"),
        BINDING("A lock does not bind its seal, findings or packets"),
        NOTE_SET("The anchor notes differ from the access logs of the provenance"),
        ANCHOR_SET("A noted anchor set differs from the expected set"),
        EXACT_HEAD("An access log differs from its noted head"),
        HEADS_FILE("The noted heads file is unreadable, not canonical or has the wrong digest"),
        HEADS_DIFFER("The noted heads differ from the current ledger heads"),
        COST_REPORT("The re-rendered cost report differs from the recorded digest"),
        OUTPUT_EXISTS("An output path already exists"),
        OPEN_PLAN("The open plan is not derivable"),
        KEYED_OWED("A keyed or mixed run needs the keyed driver, which is not built; nothing was opened"),
        CROSS_PROVENANCE_EXTRA("A provenance seal has no entry in the audit summary"),
        CROSS_SUMMARY_EXTRA("The audit summary holds an export the provenance does not"),
        CROSS_SEAL("A seal digest differs between the audit summary and the provenance"),
        CROSS_ZERO_PAIR_EXTRA("A provenance zero-pair export is absent from the audit summary"),
        CROSS_ZERO_PAIR_SUMMARY("The audit summary holds a zero-pair export the provenance does not"),
        CROSS_ZERO_PAIR_DIGEST("A zero-pair digest differs between the audit summary and the provenance"),
        CROSS_RECORD_BESIDE("A decision record is present beside the no-record marker"),
        CROSS_NO_RECORD("The no-record marker is used while the class-B primary is not zero-pair"),
        CROSS_RECORD_DIGEST("The decision record digest differs between the summary and the provenance"),
        CROSS_DRAWN("The drawn reserve sets differ"),
        CROSS_FREEZE("The freeze digest differs"),
        CROSS_PARAMETERS("The parameters digest differs"),
        CROSS_INVENTORY("The inventory digest differs"),
        CROSS_MANIFESTS("The manifest role digests differ or the role set is not exactly five"),
        OUTCOME("FRB outcome not trustworthy"),
        EXISTING_LOG("An existing access-log entry cannot satisfy the current provenance"),
        VERIFICATION_BINDING("The class-B verification differs from its primary export"),
        FINDINGS_INPUT("A score or class-A finding differs from the locked findings"),
        REPORT_PARENT("The report needs an existing parent directory"),
        OPEN_RESULT("The logged open differs from the sealed request");

        private final String text;
        Reason(String text) { this.text = text; }
        String text() { return text; }
    }

    static final class InvalidFrbRun extends RuntimeException {
        private final Reason reason;
        InvalidFrbRun(Reason reason) {
            super(reason.text());
            this.reason = reason;
        }
        Reason reason() { return reason; }
    }

    /** The freeze guard behind a seam: production passes the real non-synthetic guard. */
    @FunctionalInterface
    interface FreezeCheck {
        void verify(Path freeze, Path repoRoot, String arm, String pinned, Map<String, Path> manifests,
                Iterable<String> workflows);
    }

    /** FrbOperator.run behind a seam so a test can change the world after the audits. */
    @FunctionalInterface
    interface OperatorRun {
        FrbOperator.Outcome run(FrbOperator.Sources sources);
    }

    @FunctionalInterface
    interface ProvenanceCheck {
        FrbProvenance.Verified verify(ResultsPipeline.FrbRunInput run, ResultsPipeline.FrbInput frb);
    }

    @FunctionalInterface
    interface KeyOpener {
        ArmKeyAccess.OpenedKey openKey(OpenRequest request, String openedAtUtc);
    }

    static final FreezeCheck REAL_FREEZE_CHECK = (freeze, repoRoot, arm, pinned, manifests, workflows) ->
            FreezeGuard.verify(freeze, repoRoot, arm, pinned, manifests, workflows);
    static final ProvenanceCheck REAL_PROVENANCE = FrbProvenance::verify;
    static final KeyOpener REFUSING_OPENER = (request, openedAtUtc) -> {
        throw new InvalidFrbRun(Reason.KEYED_OWED);
    };

    /**
     * The environment. {@code synthetic} reaches FrbRunInput.synthetic and is NEVER a manifest field: production
     * uses {@link #real}, which passes false and the real freeze guard; a logic test passes true.
     */
    record Environment(Path repoRoot, Clock clock, boolean synthetic, FreezeCheck freezeCheck,
            OperatorRun operator, ProvenanceCheck provenance, KeyOpener opener, Map<String, String> instrumentPins) {
        Environment(Path repoRoot, Clock clock, boolean synthetic, FreezeCheck freezeCheck,
                OperatorRun operator, ProvenanceCheck provenance, KeyOpener opener) {
            this(repoRoot, clock, synthetic, freezeCheck, operator, provenance, opener,
                    synthetic ? FrbRunFixtures.instrumentPins(repoRoot) : FreezeInstruments.FROZEN_CLASS_A);
        }
        Environment(Path repoRoot, Clock clock, boolean synthetic, FreezeCheck freezeCheck,
                OperatorRun operator, ProvenanceCheck provenance) {
            this(repoRoot, clock, synthetic, freezeCheck, operator, provenance, REFUSING_OPENER);
        }
        Environment(Path repoRoot, Clock clock, boolean synthetic, FreezeCheck freezeCheck,
                OperatorRun operator) {
            this(repoRoot, clock, synthetic, freezeCheck, operator, REAL_PROVENANCE, REFUSING_OPENER);
        }
    }

    static Environment real(Path repoRoot, Clock clock) {
        return real(repoRoot, clock, REFUSING_OPENER);
    }

    static Environment real(Path repoRoot, Clock clock, KeyOpener opener) {
        return new Environment(repoRoot, clock, false, REAL_FREEZE_CHECK, FrbOperator::run, REAL_PROVENANCE,
                opener, FreezeInstruments.FROZEN_CLASS_A);
    }

    // ------------------------------------------------------------------ driver surface

    /** The properties of the owner's invocation: the prefix is stripped. */
    static Map<String, String> systemProperties() {
        Map<String, String> values = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> values.put(name.substring(PREFIX.length()), System.getProperty(name)));
        return Map.copyOf(values);
    }

    /** Returns 0 when every step completed, 1 otherwise. A FAIL classification is not a refusal. */
    static int execute(Map<String, String> properties, PrintStream out, Environment env) {
        Session session = new Session(out);
        try {
            String mode = properties.get("mode");
            if (!List.of(MODE_CHECK, MODE_HEADS, MODE_COST_REPORT, MODE_RUN).contains(mode))
                throw new InvalidFrbRun(Reason.UNKNOWN_MODE);
            FrbRunManifest.Manifest manifest = session.step("manifest", () -> loadManifest(properties, env));
            switch (mode) {
                case MODE_CHECK -> check(manifest, env, session);
                case MODE_HEADS -> heads(manifest, env, session);
                case MODE_COST_REPORT -> costReport(manifest, env, session);
                default -> run(manifest, env, session);
            }
            out.println(RESULT + "PASS");
            return 0;
        } catch (Stop stop) {
            if (session.keysOpened) out.println("keys were opened; the access log records it");
            out.println(RESULT + "FAIL");
            return 1;
        } catch (RuntimeException exception) {
            out.println(STEP + "mode FAIL " + describe(exception));
            if (session.keysOpened) out.println("keys were opened; the access log records it");
            out.println(RESULT + "FAIL");
            return 1;
        }
    }

    private static FrbRunManifest.Manifest loadManifest(Map<String, String> properties, Environment env) {
        String file = properties.get("manifest");
        String digest = properties.get("manifestSha256");
        if (file == null || digest == null || !IntegritySupport.digest(digest))
            throw new InvalidFrbRun(Reason.PROPERTY);
        Path path = Path.of(file);
        if (!path.isAbsolute()) throw new InvalidFrbRun(Reason.PROPERTY);
        return FrbRunManifest.load(path, digest, env.repoRoot());
    }

    @FunctionalInterface
    private interface Check<T> {
        T run() throws Exception;
    }

    private static final class Stop extends RuntimeException {
        Stop() { super(null, null, false, false); }
    }

    private static final class Session {
        private final PrintStream out;
        private boolean keysOpened;
        Session(PrintStream out) { this.out = out; }

        <T> T step(String name, Check<T> check) {
            try {
                T value = check.run();
                out.println(STEP + name + " PASS");
                return value;
            } catch (Exception exception) {
                out.println(STEP + name + " FAIL " + describe(exception));
                throw new Stop();
            }
        }

        void line(String text) { out.println(text); }
    }

    static String describe(Throwable throwable) {
        String name = throwable.getClass().getSimpleName();
        if (throwable instanceof InvalidFrbRun || throwable instanceof FrbRunManifest.InvalidFrbRunManifest
                || throwable instanceof ZeroPairExports.InvalidZeroPair
                || throwable instanceof OutcomeFailure)
            return name + " " + throwable.getMessage();
        return name;
    }

    // ------------------------------------------------------------------ the modes

    private static void check(FrbRunManifest.Manifest manifest, Environment env, Session session) {
        Prepared prepared = prepare(manifest, env, session);
        session.line("shape " + (prepared.keyless() ? "whole-run" : "keyed") + " opens=" + prepared.plan()
                .requests().size());
    }

    private static void heads(FrbRunManifest.Manifest manifest, Environment env, Session session) {
        Map<String, FindingsLedger.ExternalHeads> current = session.step("ledgers", () -> {
            requireAbsent(manifest.notedHeads());
            return currentHeads(buildLedgers(manifest, env));
        });
        String digest = session.step("write-heads", () -> {
            byte[] bytes = renderHeads(current).getBytes(StandardCharsets.UTF_8);
            Files.write(manifest.notedHeads(), bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return FreezeRecord.sha256(bytes);
        });
        session.line("noted heads written; sha256=" + digest);
        session.line("Note these heads OUTSIDE the repository after the LAST review append (any cost approval "
                + "included) and BEFORE run; record the digest in the manifest.");
    }

    private static void costReport(FrbRunManifest.Manifest manifest, Environment env, Session session) {
        String digest = session.step("cost-report", () -> {
            requireAbsent(manifest.costReport());
            CostReport.Rendered rendered = renderCostReport(manifest, env);
            CostReport.writeNew(manifest.costReport(), rendered);
            return rendered.sha256();
        });
        session.line("cost report written; sha256=" + digest);
        session.line("Review it, record any approval, note the fresh heads, then record the digest in the manifest.");
    }

    private static void run(FrbRunManifest.Manifest manifest, Environment env, Session session) {
        Prepared prepared = prepare(manifest, env, session);
        session.step("shape", () -> null);
        if (prepared.keyless()) runKeyless(prepared, env, session);
        else runKeyed(prepared, env, session);
    }

    /** The whole-run decision, by FrbProvenance.keyless only (never a manifest flag): anything else is owed. */
    static void requireKeyless(ResultsPipeline.ProvenanceLogs provenance) {
        if (!FrbProvenance.keyless(provenance)) throw new InvalidFrbRun(Reason.KEYED_OWED);
    }

    // ------------------------------------------------------------------ the key-free phase

    /** Everything the key-free phase established; nothing here holds a key. */
    record Prepared(FrbRunManifest.Manifest manifest, FreezeInventory.Verified inventory, Map<String, Path> manifests,
            ResultsPipeline.FrbRunInput run, ResultsPipeline.ProvenanceLogs provenance,
            ResultsPipeline.ReserveVerification verification, Path reserveRecord,
            List<ZeroPairExports.Declaration> declarations, Set<String> sealedIds, Set<String> drawn,
            boolean keyless, OpenPlan plan, RouteClassificationInputs.RouteLedgers ledgers,
            Map<String, FindingsLedger.ExternalHeads> freshHeads, RouteClassificationInputs.OwnerFacts owner,
            List<ProductionSwitchEligibility.CostLedgerInput> costLedgers,
            ProductionSwitchEligibility.CostApprovalInput costApproval, Map<Path, String> notes, Instant instant) {}

    private static Prepared prepare(FrbRunManifest.Manifest m, Environment env, Session session) {
        Map<String, Path> manifests = FrbRunManifest.manifestsOf(m);
        ResultsPipeline.FrbRunInput run = runInput(m, env);
        ResultsPipeline.ProvenanceLogs provenance = provenance(m);
        List<ProductionSwitchEligibility.CostLedgerInput> costLedgers = costLedgers(m);
        boolean keyless = FrbProvenance.keyless(provenance);
        session.step("freeze-guard", () -> {
            Stage1Receipt receipt = Stage1Receipt.read(m.candidate().receipt());
            FreezeRecord.Arm arm = FreezeRecord.load(m.freeze()).arms().get(receipt.arm());
            if (arm == null) throw new InvalidFrbRun(Reason.ARM_NOT_FROZEN);
            env.freezeCheck().verify(m.freeze(), env.repoRoot(), receipt.arm(), receipt.model(), manifests,
                    arm.workflows());
            return null;
        });
        FreezeInventory.Verified inventory = session.step("inventory", () -> {
            FreezeInventory.Verified verified = FreezeInventory.verify(m.inventory(), m.inventorySha256(),
                    m.freeze(), m.parameters(), manifests, env.repoRoot());
            FreezeInventory.requireFreezeUnchanged(m.freeze(), verified.freezeSha256());
            return verified;
        });
        session.step("instruments", () -> {
            try {
                FreezeInstruments.require(FreezeRecord.load(m.freeze()), env.repoRoot(),
                        m.classAInstrumentsDir(), env.instrumentPins());
            } catch (FreezeInstruments.InvalidInstrumentInventory exception) {
                throw new InvalidFrbRun(Reason.INSTRUMENTS);
            }
            return null;
        });
        session.step("compatibility-reports", () -> {
            if (!Files.isDirectory(m.compatibilityReports())) throw new InvalidFrbRun(Reason.COMPATIBILITY_DIRECTORY);
            ResultsPipeline.frbCompatibility(run, FreezeRecord.load(m.freeze()));
            return null;
        });
        session.step("budget", () -> {
            BudgetManifest.verifyBeforeRun(m.budgetManifest(), m.budgetManifestSha256(), m.freeze(),
                    m.parameters(), m.mapping(), env.repoRoot());
            if (!BudgetManifest.verifyAfterRun(m.budgetManifest(), m.budgetManifestSha256(), env.repoRoot(),
                    costLedgers).withinBudget())
                throw new InvalidFrbRun(Reason.BUDGET);
            return null;
        });
        ExportSet exportSet = session.step("export-set", () -> exportSet(m, inventory));
        if (m.zeroPairs().stream().anyMatch(item -> item.exportId().startsWith(RESERVE_PREFIX))) {
            session.step("reserve-zero-pair", () -> {
                Map<String, Boolean> decisions = ReserveDecisionRecord.load(m.reserveRecord())
                        .reserveDrawnByWorkflow();
                for (ZeroPairExports.Declaration declaration : declarations(m))
                    if (declaration.exportId().startsWith(RESERVE_PREFIX))
                        ZeroPairExports.verifyReserveKeyFree(run, declaration, decisions, exportSet.sealedIds());
                return null;
            });
        }
        Instant instant = env.clock().instant();
        session.step("locks", () -> {
            requireLocks(m, instant);
            requireProvenancePreconditions(m, provenance, exportSet.sealedDrawn());
            return null;
        });
        session.step("blind-findings", () -> {
            requireBlindFindings(m);
            return null;
        });
        session.step("reserve-receipts", () -> {
            ResultsPipeline.requirePrimaryArmsBeforeOpen(run);
            ResultsPipeline.requireReserveReceiptsBeforeOpen(run);
            return null;
        });
        session.step("owner-dispositions", () -> {
            ResultsPipeline.dispositions(m.ownerDispositions(), true);
            return null;
        });
        Map<Path, String> notes = session.step("anchors", () -> {
            Map<Path, String> result = requireAnchors(m, exportSet.sealedDrawn());
            requireExistingLogs(provenance, m.reserveRecord());
            return result;
        });
        RouteClassificationInputs.RouteLedgers ledgers = session.step("ledgers", () -> {
            Map<String, FindingsLedger> built = buildLedgers(m, env);
            Map<String, FindingsLedger.ExternalHeads> noted = parseHeads(readDigested(m.notedHeads(),
                    m.notedHeadsSha256()));
            Map<String, FindingsLedger.ExternalHeads> fresh = currentHeads(built);
            if (!noted.equals(fresh)) throw new InvalidFrbRun(Reason.HEADS_DIFFER);
            return new RouteClassificationInputs.RouteLedgers(built, noted);
        });
        ProductionSwitchEligibility.CostApprovalInput approval = session.step("cost-report", () -> {
            if (m.costReportSha256() == null
                    || !renderCostReport(m, env).sha256().equals(m.costReportSha256())
                    || !FreezeRecord.sha256(m.costReport()).equals(m.costReportSha256()))
                throw new InvalidFrbRun(Reason.COST_REPORT);
            return new ProductionSwitchEligibility.CostApprovalInput(m.costReport(), m.costReportSha256());
        });
        OpenPlan plan = session.step("open-plan", () -> {
            OpenPlan derived = openPlan(provenance, keys(m), instant, exportSet.sealedDrawn());
            for (OpenRequest request : derived.requests()) requireOpenable(request, derived.openedAtUtc());
            return derived;
        });
        session.step("outputs-absent", () -> {
            requireAbsent(m.report());
            requireAbsent(m.auditDirectory());
            EvaluationAudits.requireOutput(m.auditDirectory(), env.repoRoot());
            if (!Files.isDirectory(m.report().getParent())) throw new InvalidFrbRun(Reason.REPORT_PARENT);
            return null;
        });
        return new Prepared(m, inventory, manifests, run, provenance, verification(m), m.reserveRecord(),
                provenance.zeroPairs(), exportSet.sealedIds(), exportSet.drawn(), keyless, plan, ledgers,
                ledgers.notedHeadsByLockSha256(), owner(m), costLedgers, approval, notes, instant);
    }

    private static void requireAbsent(Path path) {
        if (path == null || Files.exists(path, LinkOption.NOFOLLOW_LINKS)) throw new InvalidFrbRun(Reason.OUTPUT_EXISTS);
    }

    /** Validate only blind findings; the opened arm and any claim made from it remain outside this phase. */
    static void requireBlindFindings(FrbRunManifest.Manifest m) {
        EvidenceMapping mapping = EvidenceMapping.load(m.mapping());
        for (FrbRunManifest.Primary primary : m.primaries()) {
            LockRecord lock = LockRecord.load(primary.lock());
            if (primary.classA() != null) {
                FrbRunManifest.ClassAFiles files = primary.classA();
                requireLockedPaths(primary.findingsDirectory(), lock, List.of(files.pScores(), files.sScores(),
                        files.hScores(), files.drawLog(), files.seedRegistry()));
                ClassAScoreFilesV2.loadBlind(ClassAPacketIndex.load(primary.packetDirectory()), files.pScores(),
                        files.sScores(), files.hScores(), mapping);
                SeedStreamRegistry.load(files.seedRegistry());
                new DrawLog(files.drawLog()).entries();
            } else if (primary.classB() != null) {
                ClassBAdjudicatedConverter.requireExclusionsKeyFree(new ClassBAdjudicatedConverter.Exclusions(
                        primary.exclusionsFile(), primary.expectedExclusionsSha256()));
                requireLockedPaths(primary.findingsDirectory(), lock, List.of(primary.classB().scores()));
                PrimaryLockReadiness.asValidator(primary.packetDirectory(), primary.classB().scores(),
                        scorers(primary.classB().scorers())).validate(List.of(primary.classB().scores()));
            }
        }
        for (FrbRunManifest.Reserve reserve : m.reserveExports()) {
            ClassBAdjudicatedConverter.requireExclusionsKeyFree(new ClassBAdjudicatedConverter.Exclusions(
                    reserve.exclusionsFile(), reserve.expectedExclusionsSha256()));
            LockRecord lock = LockRecord.load(reserve.lockForReserveOpening());
            requireLockedPaths(reserve.findingsDirectory(), lock, List.of(reserve.scores()));
            ReserveLockReadiness.asValidator(reserve.packetDirectory(), scorers(reserve.scorers()),
                    reserve.scores().getFileName().toString()).validate(List.of(reserve.scores()));
        }
    }

    private static void requireLockedPaths(Path directory, LockRecord lock, List<Path> paths) {
        Set<String> names = lock.findings().stream().map(LockRecord.Finding::name).collect(
                java.util.stream.Collectors.toSet());
        for (Path path : paths)
            if (!path.getParent().equals(directory) || !names.contains(path.getFileName().toString())
                    || !Files.isRegularFile(path)) throw new InvalidFrbRun(Reason.FINDINGS_INPUT);
    }

    // ------------------------------------------------------------------ whole run

    private static void runKeyless(Prepared p, Environment env, Session session) {
        FrbRunManifest.Manifest m = p.manifest();
        EvaluationAudits.Summary summary = session.step("audits", () -> EvaluationAudits.run(List.of(),
                Set.of(), p.declarations(), null, p.inventory(), m.freeze(), p.manifests(), m.auditDirectory(),
                ALPHA, env.repoRoot()));
        EvaluationAudits.Verified verified = session.step("verify-summary", () -> EvaluationAudits.verifySummary(
                m.auditDirectory().resolve(EvaluationAudits.SUMMARY_FILE), summary.sha256(), p.inventory(),
                Set.of(), p.declarations(), null, m.freeze(), p.manifests(), Map.of(), env.repoRoot()));
        FrbBundleAssembler.Sources bundleSources = keylessBundleSources(p);
        FrbBundleAssembler.Assembled assembled = session.step("assemble",
                () -> FrbBundleAssembler.assemble(bundleSources));
        ResultsPipeline.FrbInput frb = new ResultsPipeline.FrbInput(assembled.bundle(), null, null, p.provenance());
        FrbProvenance.Verified provenance = session.step("provenance", () -> env.provenance().verify(p.run(), frb));
        session.step("cross-check", () -> {
            crossCheck(verified, provenance, p.run(), frb, p.inventory(), m.inventorySha256(), p.manifests());
            return null;
        });
        session.step("freeze-unchanged-before", () -> {
            FreezeInventory.requireFreezeUnchanged(m.freeze(), p.inventory().freezeSha256());
            return null;
        });
        FrbOperator.Sources sources = new FrbOperator.Sources(bundleSources, p.run(), frb, Map.of(), p.ledgers(),
                Map.of(), p.owner(), p.costLedgers(), p.costApproval());
        FrbOperator.Outcome outcome = session.step("frb", () -> {
            FrbOperator.Outcome result = env.operator().run(sources);
            if (result.failedStep() != null) throw new OutcomeFailure(result);
            return result;
        });
        session.step("outcome-bound", () -> {
            if (!outcome.assembled().bundle().equals(assembled.bundle())
                    || !outcome.assembled().digests().equals(assembled.digests()))
                throw new InvalidFrbRun(Reason.OUTCOME);
            return null;
        });
        session.step("freeze-unchanged-after", () -> {
            FreezeInventory.requireFreezeUnchanged(m.freeze(), p.inventory().freezeSha256());
            return null;
        });
        print(session, outcome, verified.summarySha256());
    }

    /** A completed-with-failure outcome: only the class prefix of its failure is ever printed. */
    private static final class OutcomeFailure extends RuntimeException {
        OutcomeFailure(FrbOperator.Outcome outcome) {
            super(String.valueOf(outcome.failedStep()) + " " + prefix(outcome.failure()), null, false, false);
        }
    }

    static String prefix(String failure) {
        if (failure == null) return "";
        int cut = failure.indexOf(": ");
        String name = cut < 0 ? failure : failure.substring(0, cut);
        return name.substring(name.lastIndexOf('.') + 1);
    }

    private static void print(Session session, FrbOperator.Outcome outcome, String summarySha256) {
        session.line("audit summary sha256=" + summarySha256);
        for (var route : outcome.classifications().entrySet()) {
            FrbClassification classification = route.getValue();
            session.line("route " + route.getKey() + " classification=" + classification.classification().name()
                    + " blocks=" + classification.blocksProductionSwitch() + " causes="
                    + printable(classification.causes()) + " flags=" + printable(classification.flags()));
        }
        for (var route : outcome.decisions().entrySet())
            session.line("decision " + route.getKey() + " eligible=" + route.getValue().eligible() + " reasons="
                    + printable(route.getValue().reasons()));
        session.line("A decision is advice for the owner's attended decision, never a switch.");
    }

    /** Free text from other classes is printed only when it is a plain upper-case word. */
    static List<String> printable(Collection<String> values) {
        List<String> result = new ArrayList<>();
        for (String value : new TreeSet<>(values))
            result.add(value.matches("[A-Z][A-Z0-9_]*(?::[A-Za-z0-9_.-]{1,64})?") ? value : "UNPRINTABLE");
        return result;
    }

    private static FrbBundleAssembler.Sources keylessBundleSources(Prepared p) {
        FrbRunManifest.Manifest m = p.manifest();
        List<ZeroPairSources> zeroPairs = new ArrayList<>();
        ZeroPairExports.Declaration classB = null;
        for (ZeroPairExports.Declaration declaration : p.declarations()) {
            if (CLASS_B_PRIMARY.equals(declaration.exportId())) classB = declaration;
            else zeroPairs.add(new ZeroPairSources(m.freeze(), m.parameters(), m.mapping(), p.manifests(), declaration));
        }
        ClassBSources classBSources = new ClassBSources(m.freeze(), m.parameters(), m.mapping(),
                m.candidate().receipt(), p.manifests(), null, Map.of(), null, null, null, classB);
        return new FrbBundleAssembler.Sources(List.of(), classBSources, zeroPairs);
    }

    private static void runKeyed(Prepared p, Environment env, Session session) {
        FrbRunManifest.Manifest m = p.manifest();
        session.step("pre-open", () -> {
            FreezeInventory.requireFreezeUnchanged(m.freeze(), p.inventory().freezeSha256());
            for (var note : p.notes().entrySet()) requireExactHead(note.getKey(), LockAnchors.parse(note.getValue()));
            requireAbsent(m.report());
            requireAbsent(m.auditDirectory());
            return null;
        });
        Map<Path, ArmKeyAccess.OpenedKey> opened = session.step("open", () -> openAll(p, env, session));
        session.step("anchors-after", () -> {
            for (var note : p.notes().entrySet()) {
                LockAnchors.Noted noted = LockAnchors.parse(note.getValue());
                LockAnchors.verifyAfterOpen(noted, note.getKey());
                Map<Path, Path> locks = new HashMap<>();
                p.plan().requests().stream().filter(request -> request.accessLog().equals(note.getKey()))
                        .forEach(request -> request.bindings().forEach(binding ->
                                locks.put(binding.lockFile(), binding.sealFile())));
                LockAnchors.verifyLocksOnDisk(noted, locks);
            }
            return null;
        });
        Map<String, EvaluationAudits.ExportMaterial> material = new TreeMap<>();
        EvaluationAudits.Summary summary = session.step("audits", () -> {
            List<EvaluationAudits.ExportAudit> audits = new ArrayList<>();
            for (FrbRunManifest.Primary item : m.primaries())
                addAudit(audits, material, item.seal(), item.packetDirectory(), opened.get(item.accessLog()));
            for (FrbRunManifest.Reserve item : m.reserveExports())
                addAudit(audits, material, item.seal(), item.packetDirectory(), opened.get(item.accessLog()));
            return EvaluationAudits.run(audits, p.sealedIds(), p.declarations(), p.reserveRecord(), p.inventory(),
                    m.freeze(), p.manifests(), m.auditDirectory(), ALPHA, env.repoRoot());
        });
        EvaluationAudits.Verified verified = session.step("verify-summary", () -> EvaluationAudits.verifySummary(
                m.auditDirectory().resolve(EvaluationAudits.SUMMARY_FILE), summary.sha256(), p.inventory(),
                p.sealedIds(), p.declarations(), p.reserveRecord(), m.freeze(), p.manifests(), material, env.repoRoot()));
        BundleBuilt built = session.step("assemble", () -> {
            FrbBundleAssembler.Sources sources = keyedBundleSources(p, opened);
            return new BundleBuilt(sources, FrbBundleAssembler.assemble(sources));
        });
        FrbBundleAssembler.Sources bundleSources = built.sources();
        FrbBundleAssembler.Assembled assembled = built.assembled();
        ResultsPipeline.FrbInput frb = new ResultsPipeline.FrbInput(assembled.bundle(), p.reserveRecord(),
                p.verification(), p.provenance());
        FrbProvenance.Verified provenance = session.step("provenance", () -> env.provenance().verify(p.run(), frb));
        session.step("cross-check", () -> {
            crossCheck(verified, provenance, p.run(), frb, p.inventory(), m.inventorySha256(), p.manifests());
            return null;
        });
        session.step("freeze-unchanged-before", () -> {
            FreezeInventory.requireFreezeUnchanged(m.freeze(), p.inventory().freezeSha256());
            return null;
        });
        FrbOperator.Outcome outcome = session.step("frb", () -> {
            FrbOperator.Sources sources = new FrbOperator.Sources(bundleSources, p.run(), frb, p.notes(), p.ledgers(),
                    p.freshHeads(), p.owner(), p.costLedgers(), p.costApproval());
            FrbOperator.Outcome result = env.operator().run(sources);
            if (result.failedStep() != null) throw new OutcomeFailure(result);
            return result;
        });
        session.step("outcome-bound", () -> {
            if (!outcome.assembled().bundle().equals(assembled.bundle())
                    || !outcome.assembled().digests().equals(assembled.digests()))
                throw new InvalidFrbRun(Reason.OUTCOME);
            return null;
        });
        session.step("freeze-unchanged-after", () -> {
            FreezeInventory.requireFreezeUnchanged(m.freeze(), p.inventory().freezeSha256());
            return null;
        });
        print(session, outcome, verified.summarySha256());
    }

    private static void addAudit(List<EvaluationAudits.ExportAudit> audits,
            Map<String, EvaluationAudits.ExportMaterial> material, Path seal, Path packets,
            ArmKeyAccess.OpenedKey opened) {
        String id = ArmKeySeal.load(seal).placementExportId();
        audits.add(new EvaluationAudits.ExportAudit(id, packets, seal, opened));
        material.put(id, new EvaluationAudits.ExportMaterial(packets, seal));
    }

    private record BundleBuilt(FrbBundleAssembler.Sources sources, FrbBundleAssembler.Assembled assembled) {}

    private static Map<Path, ArmKeyAccess.OpenedKey> openAll(Prepared p, Environment env, Session session)
            throws IOException {
        Map<Path, ArmKeyAccess.OpenedKey> result = new HashMap<>();
        for (OpenRequest request : p.plan().requests()) {
            LockAnchors.LogHead before = LockAnchors.headOf(request.accessLog());
            if (!before.equals(LockAnchors.parse(p.notes().get(request.accessLog())).head()))
                throw new InvalidFrbRun(Reason.EXACT_HEAD);
            ArmKeyAccess.OpenedKey opened = null;
            RuntimeException failure = null;
            try { opened = env.opener().openKey(request, p.plan().openedAtUtc()); }
            catch (RuntimeException exception) { failure = exception; }
            LockAnchors.LogHead after = LockAnchors.headOf(request.accessLog());
            if (after.entries() > before.entries()) session.keysOpened = true;
            if (failure != null) throw failure;
            if (after.entries() != before.entries() + 1) throw new InvalidFrbRun(Reason.OPEN_RESULT);
            List<ArmKeyAccess.AccessEntry> entries = ArmKeyAccess.validateAccessLog(request.accessLog());
            ArmKeyAccess.AccessEntry entry = entries.getLast();
            List<String> lockHashes = new ArrayList<>();
            for (ArmKeyAccess.LockBinding binding : request.bindings())
                lockHashes.add(IntegritySupport.detachedHash(binding.lockFile()));
            if (!entry.armKeySha256().equals(ArmKeySeal.load(request.seal()).armKeySha256())
                    || !entry.openedAtUtc().equals(p.plan().openedAtUtc())
                    || !entry.purpose().equals(PURPOSE)
                    || !entry.requiredKinds().equals(request.kinds().stream().sorted().toList())
                    || !entry.lockSha256s().equals(lockHashes)
                    || opened == null || opened.placement() == null
                    || !opened.placement().exportId().equals(ArmKeySeal.load(request.seal()).placementExportId()))
                throw new InvalidFrbRun(Reason.OPEN_RESULT);
            result.put(request.accessLog(), opened);
        }
        return result;
    }

    private static FrbBundleAssembler.Sources keyedBundleSources(Prepared p,
            Map<Path, ArmKeyAccess.OpenedKey> opened) {
        FrbRunManifest.Manifest m = p.manifest();
        List<ClassASources> classA = new ArrayList<>();
        ClassBExport classB = null;
        Path classBSeal = null;
        Path classBLock = null;
        for (FrbRunManifest.Primary item : m.primaries()) {
            ArmKeyAccess.OpenedKey key = opened.get(item.accessLog());
            if (CLASS_B_PRIMARY.equals(item.role())) {
                classB = new ClassBExport(item.packetDirectory(), item.classB().scores(),
                        scorers(item.classB().scorers()), key, item.exclusionsFile(),
                        item.expectedExclusionsSha256());
                classBSeal = item.seal();
                classBLock = item.lock();
            } else {
                FrbRunManifest.ClassAFiles files = item.classA();
                ClassAExport export = new ClassAExport(item.packetDirectory(), files.pScores(), files.sScores(),
                        files.hScores(), key, item.seal(), item.lock(), item.exclusionsFile(),
                        item.expectedExclusionsSha256());
                classA.add(new ClassASources(m.freeze(), m.parameters(), m.mapping(), p.manifests(), export,
                        files.drawLog(), files.seedRegistry()));
            }
        }
        Map<String, ClassBExport> reserves = new TreeMap<>();
        for (FrbRunManifest.Reserve item : m.reserveExports()) reserves.put(item.workflow(),
                new ClassBExport(item.packetDirectory(), item.scores(), scorers(item.scorers()),
                        opened.get(item.accessLog()), item.exclusionsFile(), item.expectedExclusionsSha256()));
        List<ZeroPairSources> zeroPairs = new ArrayList<>();
        ZeroPairExports.Declaration classBZero = null;
        for (ZeroPairExports.Declaration declaration : p.declarations()) {
            if (CLASS_B_PRIMARY.equals(declaration.exportId())) classBZero = declaration;
            else zeroPairs.add(new ZeroPairSources(m.freeze(), m.parameters(), m.mapping(), p.manifests(), declaration));
        }
        ClassBSources classBSources = new ClassBSources(m.freeze(), m.parameters(), m.mapping(),
                m.candidate().receipt(), p.manifests(), classB, reserves, p.reserveRecord(), classBSeal,
                classBLock, classBZero);
        return new FrbBundleAssembler.Sources(classA, classBSources, zeroPairs);
    }

    // ------------------------------------------------------------------ manifest to the composed inputs

    static ResultsPipeline.FrbRunInput runInput(FrbRunManifest.Manifest m, Environment env) {
        Map<String, ResultsPipeline.ReserveArms> reserves = new TreeMap<>();
        m.reserves().forEach((workflow, arms) -> reserves.put(workflow,
                new ResultsPipeline.ReserveArms(arm(arms.baseline()), arm(arms.candidate()))));
        return new ResultsPipeline.FrbRunInput(env.repoRoot(), m.freeze(), m.parameters(), m.mapping(),
                FrbRunManifest.manifestsOf(m), arm(m.baselineMini()), arm(m.baseline41()), arm(m.candidate()),
                reserves, m.compatibilityReports(), IntegritySupport.utc(m.headCommitTime()),
                m.ownerDispositions(), m.report(), env.synthetic());
    }

    private static ResultsPipeline.ArmFiles arm(FrbRunManifest.Arm arm) {
        return new ResultsPipeline.ArmFiles(arm.receipt(), arm.delivered(), arm.recheckReceipt(),
                arm.recheckDirectory());
    }

    static List<ZeroPairExports.Declaration> declarations(FrbRunManifest.Manifest m) {
        return m.zeroPairs().stream().map(item -> new ZeroPairExports.Declaration(item.exportId(),
                item.exclusionsFile(), item.expectedExclusionsSha256())).toList();
    }

    static ResultsPipeline.ProvenanceLogs provenance(FrbRunManifest.Manifest m) {
        List<ResultsPipeline.PrimaryExport> primaries = new ArrayList<>();
        for (FrbRunManifest.Primary item : m.primaries())
            primaries.add(new ResultsPipeline.PrimaryExport(item.accessLog(), item.seal(), item.lock(),
                    item.findingsDirectory(), item.exclusionsFile(), item.expectedExclusionsSha256()));
        Map<String, ResultsPipeline.ReserveExport> reserves = new TreeMap<>();
        for (FrbRunManifest.Reserve item : m.reserveExports())
            reserves.put(item.workflow(), new ResultsPipeline.ReserveExport(item.workflow(), item.accessLog(),
                    item.seal(), item.lockForPrimaryOpening(), item.lockForReserveOpening(),
                    item.findingsDirectory(), item.packetDirectory(), item.scores(), scorers(item.scorers()),
                    item.exclusionsFile(), item.expectedExclusionsSha256()));
        return new ResultsPipeline.ProvenanceLogs(primaries, reserves, declarations(m));
    }

    static ResultsPipeline.ReserveVerification verification(FrbRunManifest.Manifest m) {
        FrbRunManifest.Verification item = m.verification();
        if (item == null) return null;
        return new ResultsPipeline.ReserveVerification(item.packetDirectory(), item.seal(), item.scores(),
                scorers(item.scorers()), Set.copyOf(item.workflowNames()), item.primaryLock());
    }

    private static Map<String, ClassBScoreFiles.ScorerKind> scorers(Map<String, String> values) {
        Map<String, ClassBScoreFiles.ScorerKind> result = new TreeMap<>();
        values.forEach((name, kind) -> result.put(name, ClassBScoreFiles.ScorerKind.valueOf(kind)));
        return result;
    }

    static List<ProductionSwitchEligibility.CostLedgerInput> costLedgers(FrbRunManifest.Manifest m) {
        List<ProductionSwitchEligibility.CostLedgerInput> result = new ArrayList<>();
        for (FrbRunManifest.CostLedger item : m.costLedgers())
            result.add(new ProductionSwitchEligibility.CostLedgerInput(item.ledger(),
                    ApprovedCaps.load(item.approvedCaps())));
        return List.copyOf(result);
    }

    static RouteClassificationInputs.OwnerFacts owner(FrbRunManifest.Manifest m) {
        FrbRunManifest.Facts facts = m.owner();
        return new RouteClassificationInputs.OwnerFacts(new KeyDefectWorkload.Parameters(
                new BigDecimal(facts.minutesPerCaseReview()), new BigDecimal(facts.otherPlannedHours()),
                new BigDecimal(facts.hMaxHours()), new BigDecimal(facts.productiveHoursPerDay())),
                Set.copyOf(facts.candidateArms()), Set.copyOf(facts.baselineArms()), false);
    }

    static CostReport.Rendered renderCostReport(FrbRunManifest.Manifest m, Environment env) {
        FrbRunManifest.Assumptions item = m.costAssumptions();
        CostReport.Assumptions assumptions = item == null ? null : new CostReport.Assumptions(
                item.exchangeRateSource(), new BigDecimal(item.usdToPhp()), item.usageSource(),
                decimals(item.monthlyCasesByWorkflow()));
        return CostReport.render(runInput(m, env), costLedgers(m), assumptions);
    }

    private static Map<String, BigDecimal> decimals(Map<String, String> values) {
        Map<String, BigDecimal> result = new TreeMap<>();
        values.forEach((name, value) -> result.put(name, new BigDecimal(value)));
        return result;
    }

    // ------------------------------------------------------------------ export set and roles (rule d)

    record ExportSet(Set<String> sealedIds, Set<String> drawn, Set<String> sealedDrawn) {}

    /**
     * Rule (d), key-free and before any open. S is the set of placement export ids of every provenance seal (a seal
     * without one is refused), Z the declared zero-pair ids. S and Z are disjoint; Z lies in the inventory's
     * non-reserve ids or a drawn reserve id; S union Z contains every non-reserve id and lies within the
     * inventory. Roles: class-A ids only on class-A primaries; CLASS_B_PRIMARY only on the primary whose lock is the
     * verification's primary lock; reserve W carries exactly CLASS_B_RESERVE:W. The decision record is loaded only
     * when CLASS_B_PRIMARY is not zero-pair; then D is the disjoint union of sealed and zero-pair reserve workflows.
     */
    static ExportSet exportSet(FrbRunManifest.Manifest m, FreezeInventory.Verified inventory) {
        return exportSet(m, inventory, seal -> ArmKeySeal.load(seal).placementExportId());
    }

    static ExportSet exportSet(FrbRunManifest.Manifest m, FreezeInventory.Verified inventory,
            Function<Path, String> sealId) {
        List<String> sealed = new ArrayList<>();
        Set<String> zero = new HashSet<>();
        for (ZeroPairExports.Declaration declaration : declarations(m)) {
            if (!zero.add(declaration.exportId())) throw new InvalidFrbRun(Reason.EXPORT_SET);
            requireDeclaration(declaration);
        }
        boolean classBZero = zero.contains(CLASS_B_PRIMARY);
        Path classBLock = m.verification() == null ? null : m.verification().primaryLock();
        boolean classBSealed = false;
        for (FrbRunManifest.Primary primary : m.primaries()) {
            String id = sealId.apply(primary.seal());
            if (id == null) throw new InvalidFrbRun(Reason.EXPORT_ROLE);
            boolean isClassB = FrbRunManifest.CLASS_B_PRIMARY.equals(primary.role());
            if (isClassB ? !CLASS_B_PRIMARY.equals(id) || !primary.lock().equals(classBLock)
                    : !id.startsWith(CLASS_A_PREFIX) || primary.lock().equals(classBLock))
                throw new InvalidFrbRun(Reason.EXPORT_ROLE);
            classBSealed |= isClassB;
            sealed.add(id);
        }
        for (FrbRunManifest.Reserve reserve : m.reserveExports()) {
            String id = sealId.apply(reserve.seal());
            if (id == null || !(RESERVE_PREFIX + reserve.workflow()).equals(id))
                throw new InvalidFrbRun(Reason.EXPORT_ROLE);
            sealed.add(id);
        }
        Set<String> sealedIds = new HashSet<>(sealed);
        if (sealedIds.size() != sealed.size() || !Collections.disjoint(sealedIds, zero))
            throw new InvalidFrbRun(Reason.EXPORT_SET);
        Set<String> zeroReserves = new TreeSet<>();
        for (String id : zero) if (id.startsWith(RESERVE_PREFIX))
            zeroReserves.add(id.substring(RESERVE_PREFIX.length()));
        if (classBZero && !zeroReserves.isEmpty()) throw new InvalidFrbRun(Reason.EXPORT_SET);
        Set<String> nonReserve = new HashSet<>(inventory.nonReserveExportIds());
        Set<String> allowedZero = new HashSet<>(nonReserve);
        allowedZero.addAll(inventory.reserveExportIds());
        Set<String> all = new HashSet<>(inventory.exportIds());
        Set<String> covered = new HashSet<>(sealedIds);
        covered.addAll(zero);
        if (!allowedZero.containsAll(zero) || !covered.containsAll(nonReserve) || !all.containsAll(covered))
            throw new InvalidFrbRun(Reason.EXPORT_SET);
        Set<String> drawn = new TreeSet<>();
        if (classBZero) {
            if (m.reserveRecord() != null || m.verification() != null || classBSealed
                    || !m.reserveExports().isEmpty() || !m.reserves().isEmpty())
                throw new InvalidFrbRun(Reason.RECORD_SHAPE);
        } else {
            if (m.reserveRecord() == null || m.verification() == null || !classBSealed)
                throw new InvalidFrbRun(Reason.RECORD_SHAPE);
            ReserveDecisionRecord record = ReserveDecisionRecord.load(m.reserveRecord());
            record.reserveDrawnByWorkflow().forEach((workflow, flag) -> {
                if (Boolean.TRUE.equals(flag)) drawn.add(workflow);
            });
            Set<String> declared = new TreeSet<>(m.reserveExports().stream()
                    .map(FrbRunManifest.Reserve::workflow).toList());
            if (!Collections.disjoint(declared, zeroReserves)) throw new InvalidFrbRun(Reason.EXPORT_SET);
            declared.addAll(zeroReserves);
            if (!drawn.equals(declared) || !drawn.equals(new TreeSet<>(m.reserves().keySet())))
                throw new InvalidFrbRun(Reason.DRAWN_SET);
        }
        Set<String> sealedDrawn = new TreeSet<>(drawn);
        sealedDrawn.removeAll(zeroReserves);
        return new ExportSet(Collections.unmodifiableSet(sealedIds), Collections.unmodifiableSet(drawn),
                Collections.unmodifiableSet(sealedDrawn));
    }

    /** Key-free pre-check of one declaration: digest equals the file, name, and no sealed artefact beside it. */
    static void requireDeclaration(ZeroPairExports.Declaration declaration) {
        try {
            Path file = declaration.exclusionsFile();
            String name = file.getFileName().toString();
            if (!name.endsWith(EXCLUSIONS_SUFFIX) || name.length() == EXCLUSIONS_SUFFIX.length()
                    || !declaration.expectedExclusionsSha256().equals(FreezeRecord.sha256(file)))
                throw new InvalidFrbRun(Reason.DECLARATION);
            Path arm = file.resolveSibling(name.substring(0, name.length() - EXCLUSIONS_SUFFIX.length()));
            if (Files.exists(arm, LinkOption.NOFOLLOW_LINKS)
                    || Files.exists(PlacementSidecar.beside(arm), LinkOption.NOFOLLOW_LINKS)
                    || Files.exists(BlindLeakRules.reportPath(arm), LinkOption.NOFOLLOW_LINKS))
                throw new InvalidFrbRun(Reason.DECLARATION);
        } catch (IOException exception) {
            throw new InvalidFrbRun(Reason.DECLARATION);
        }
    }

    // ------------------------------------------------------------------ locks, times, anchors

    private record LockContext(Path lock, Path seal, Path findings, Path packets, LockRecord.Kind kind) {}

    private static List<LockContext> lockContexts(FrbRunManifest.Manifest m) {
        List<LockContext> result = new ArrayList<>();
        for (FrbRunManifest.Primary item : m.primaries())
            result.add(new LockContext(item.lock(), item.seal(), item.findingsDirectory(), item.packetDirectory(),
                    LockRecord.Kind.PRIMARY));
        for (FrbRunManifest.Reserve item : m.reserveExports()) {
            result.add(new LockContext(item.lockForPrimaryOpening(), item.seal(), item.findingsDirectory(),
                    item.packetDirectory(), LockRecord.Kind.RESERVE));
            result.add(new LockContext(item.lockForReserveOpening(), item.seal(), item.findingsDirectory(),
                    item.packetDirectory(), LockRecord.Kind.PRIMARY));
        }
        return result;
    }

    /** Every binding (lock to seal, findings, packets) and the time rule: lock and seal strictly before the instant. */
    private static void requireLocks(FrbRunManifest.Manifest m, Instant instant) {
        for (LockContext context : lockContexts(m)) {
            PostLockContext.Verified verified = new PostLockContext(context.lock(), context.findings(),
                    context.packets(), context.seal(), m.parameters()).verify();
            ArmKeySeal.Seal seal = ArmKeySeal.load(context.seal());
            if (verified.lock().kind() != context.kind()) throw new InvalidFrbRun(Reason.BINDING);
            requireStrictlyBefore(IntegritySupport.utc(verified.lock().lockedAtUtc()), instant);
            requireStrictlyBefore(IntegritySupport.utc(seal.sealedAtUtc()), instant);
        }
    }

    /** Provenance rules that can be decided from sealed files without a bundle or key bytes. */
    static void requireProvenancePreconditions(FrbRunManifest.Manifest m,
            ResultsPipeline.ProvenanceLogs logs, Set<String> drawn) throws IOException {
        boolean zeroClassB = logs.zeroPairs().stream().anyMatch(item -> CLASS_B_PRIMARY.equals(item.exportId()));
        Set<String> classBWorkflows = FrozenGateParameters.load(m.parameters()).frbClassBWorkflows;
        FrbRunManifest.Primary classB = null;
        for (FrbRunManifest.Primary primary : m.primaries()) {
            if (CLASS_B_PRIMARY.equals(primary.role())) classB = primary;
            else {
                if (primary.exclusionsFile() == null || primary.expectedExclusionsSha256() == null
                        || !primary.expectedExclusionsSha256().equals(FreezeRecord.sha256(primary.exclusionsFile())))
                    throw new InvalidFrbRun(Reason.BINDING);
                if (zeroClassB && LockRecord.load(primary.lock()).workflows().stream()
                        .anyMatch(classBWorkflows::contains)) throw new InvalidFrbRun(Reason.BINDING);
            }
        }
        if (zeroClassB) {
            if (!drawn.equals(logs.reserves().keySet())) throw new InvalidFrbRun(Reason.DRAWN_SET);
            return;
        }
        FrbRunManifest.Verification verification = m.verification();
        if (classB == null || classB.classB() == null || verification == null
                || !verification.packetDirectory().equals(classB.packetDirectory())
                || !verification.seal().equals(classB.seal())
                || !verification.scores().equals(classB.classB().scores())
                || !verification.scorers().equals(classB.classB().scorers()))
            throw new InvalidFrbRun(Reason.VERIFICATION_BINDING);
        FrbProvenance.requireVerificationWorkflows(Set.copyOf(verification.workflowNames()),
                FrozenGateParameters.load(m.parameters()));
        Instant created = IntegritySupport.utc(ReserveDecisionRecord.load(m.reserveRecord()).createdAtUtc());
        for (FrbRunManifest.Reserve reserve : m.reserveExports()) {
            for (Path lockFile : List.of(reserve.lockForPrimaryOpening(), reserve.lockForReserveOpening()))
                if (!created.isBefore(IntegritySupport.utc(LockRecord.load(lockFile).lockedAtUtc())))
                    throw new InvalidFrbRun(Reason.TIME);
        }
        if (!drawn.equals(logs.reserves().keySet())) throw new InvalidFrbRun(Reason.DRAWN_SET);
    }

    /** Mirror the logged gate's lock and sidecar existence rules without reading or hashing the key. */
    static void requireOpenable(OpenRequest request, String openedAtUtc) throws IOException {
        ArmKeySeal.Seal seal = ArmKeySeal.load(request.seal());
        Instant opened = IntegritySupport.utc(openedAtUtc);
        if (request.bindings() == null || request.kinds() == null || request.kinds().isEmpty()
                || !request.kinds().contains(LockRecord.Kind.PRIMARY)
                || request.purpose() == null || request.purpose().isBlank()
                || opened.isBefore(IntegritySupport.utc(seal.sealedAtUtc())))
            throw new InvalidFrbRun(Reason.BINDING);
        String openedSealHash = IntegritySupport.detachedHash(request.seal());
        Set<LockRecord.Kind> present = new HashSet<>();
        boolean primaryCovered = false;
        for (ArmKeyAccess.LockBinding binding : request.bindings()) {
            if (binding == null) throw new InvalidFrbRun(Reason.BINDING);
            LockRecord lock = LockRecord.load(binding.lockFile());
            ArmKeySeal.Seal bound = ArmKeySeal.load(binding.sealFile());
            String boundHash = IntegritySupport.detachedHash(binding.sealFile());
            IntegritySupport.detachedHash(binding.lockFile());
            List<LockRecord.PacketDigest> packets = bound.packetFiles().stream()
                    .map(packet -> new LockRecord.PacketDigest(packet.name(), packet.sha256())).toList();
            if (!boundHash.equals(lock.sealSha256()) || !bound.armKeySha256().equals(lock.armKeySha256())
                    || !packets.equals(lock.packetFiles()) || !bound.workflowStems().containsAll(lock.workflows()))
                throw new InvalidFrbRun(Reason.BINDING);
            LockRecord.verifyFindingsUnchanged(lock, binding.findingsDirectory());
            if (!IntegritySupport.utc(lock.lockedAtUtc()).isBefore(opened))
                throw new InvalidFrbRun(Reason.TIME);
            present.add(lock.kind());
            if (lock.kind() == LockRecord.Kind.RESERVE
                    && (boundHash.equals(openedSealHash) || !lock.workflows().containsAll(bound.workflowStems())))
                throw new InvalidFrbRun(Reason.BINDING);
            if (lock.kind() == LockRecord.Kind.PRIMARY && boundHash.equals(openedSealHash)
                    && lock.workflows().containsAll(seal.workflowStems())) primaryCovered = true;
        }
        if (!present.containsAll(request.kinds()) || !primaryCovered)
            throw new InvalidFrbRun(Reason.BINDING);
        if (Files.exists(PlacementSidecar.beside(request.key()), LinkOption.NOFOLLOW_LINKS)
                != (seal.placementSidecarSha256() != null))
            throw new InvalidFrbRun(Reason.BINDING);
    }

    /** Existing entries must already be capable of passing the later provenance check. */
    static void requireExistingLogs(ResultsPipeline.ProvenanceLogs logs, Path recordFile) throws IOException {
        List<ArmKeyAccess.AccessEntry> primaryEntries = new ArrayList<>();
        for (ResultsPipeline.PrimaryExport primary : logs.primaries()) {
            ArmKeySeal.Seal seal = ArmKeySeal.load(primary.sealFile());
            LockRecord lock = LockRecord.load(primary.lockFile());
            String primaryHash = IntegritySupport.detachedHash(primary.lockFile());
            for (ArmKeyAccess.AccessEntry entry : entries(primary.accessLog())) {
                if (!entry.armKeySha256().equals(seal.armKeySha256())
                        || !entry.requiredKinds().contains(LockRecord.Kind.PRIMARY)
                        || !entry.lockSha256s().contains(primaryHash)
                        || !IntegritySupport.utc(lock.lockedAtUtc()).isBefore(IntegritySupport.utc(entry.openedAtUtc())))
                    throw new InvalidFrbRun(Reason.EXISTING_LOG);
                primaryEntries.add(entry);
            }
        }
        if (recordFile != null) {
            Instant created = IntegritySupport.utc(ReserveDecisionRecord.load(recordFile).createdAtUtc());
            for (ArmKeyAccess.AccessEntry entry : primaryEntries)
                if (!created.isBefore(IntegritySupport.utc(entry.openedAtUtc())))
                    throw new InvalidFrbRun(Reason.EXISTING_LOG);
        }
        for (ResultsPipeline.ReserveExport reserve : logs.reserves().values()) {
            String forPrimary = IntegritySupport.detachedHash(reserve.lockForPrimaryOpening());
            String forReserve = IntegritySupport.detachedHash(reserve.lockForReserveOpening());
            ArmKeySeal.Seal seal = ArmKeySeal.load(reserve.sealFile());
            LockRecord lock = LockRecord.load(reserve.lockForReserveOpening());
            for (ArmKeyAccess.AccessEntry entry : primaryEntries)
                if (!entry.requiredKinds().contains(LockRecord.Kind.RESERVE)
                        || !entry.lockSha256s().contains(forPrimary))
                    throw new InvalidFrbRun(Reason.EXISTING_LOG);
            for (ArmKeyAccess.AccessEntry entry : entries(reserve.reserveKeyAccessLog()))
                if (!entry.armKeySha256().equals(seal.armKeySha256())
                        || !entry.requiredKinds().contains(LockRecord.Kind.PRIMARY)
                        || !entry.lockSha256s().contains(forReserve)
                        || !IntegritySupport.utc(lock.lockedAtUtc()).isBefore(IntegritySupport.utc(entry.openedAtUtc())))
                    throw new InvalidFrbRun(Reason.EXISTING_LOG);
        }
    }

    private static List<ArmKeyAccess.AccessEntry> entries(Path log) {
        return Files.exists(log) ? ArmKeyAccess.validateAccessLog(log) : List.of();
    }

    /** The one time rule: a lock or seal time equal to the run instant is refused, like a later one. */
    static void requireStrictlyBefore(Instant at, Instant instant) {
        if (at == null || instant == null || !at.isBefore(instant)) throw new InvalidFrbRun(Reason.TIME);
    }

    /**
     * One note per access log, no more. Each noted set equals the set derived from the provenance shape (a primary
     * log: its own lock and every drawn reserve's lock for primary opening; a reserve log: its reserve-opening
     * lock); the log passes requireBeforeOpen and equals its noted head EXACTLY (a log with any later entry would
     * let a second run re-open every key).
     */
    private static Map<Path, String> requireAnchors(FrbRunManifest.Manifest m, Set<String> drawn) throws IOException {
        Map<Path, String> notes = new TreeMap<>(Comparator.comparing(Path::toString));
        Map<Path, List<ArmKeyAccess.LockBinding>> bindings = new HashMap<>();
        Map<Path, Path> noteFiles = new HashMap<>();
        for (FrbRunManifest.Primary primary : m.primaries()) {
            List<ArmKeyAccess.LockBinding> list = new ArrayList<>();
            list.add(new ArmKeyAccess.LockBinding(primary.lock(), primary.seal(), primary.findingsDirectory()));
            for (FrbRunManifest.Reserve reserve : m.reserveExports())
                list.add(new ArmKeyAccess.LockBinding(reserve.lockForPrimaryOpening(), reserve.seal(),
                        reserve.findingsDirectory()));
            bindings.put(primary.accessLog(), list);
            noteFiles.put(primary.accessLog(), primary.anchorNote());
        }
        for (FrbRunManifest.Reserve reserve : m.reserveExports()) {
            bindings.put(reserve.accessLog(), List.of(new ArmKeyAccess.LockBinding(reserve.lockForReserveOpening(),
                    reserve.seal(), reserve.findingsDirectory())));
            noteFiles.put(reserve.accessLog(), reserve.anchorNote());
        }
        if (!drawn.equals(new TreeSet<>(m.reserveExports().stream().map(FrbRunManifest.Reserve::workflow).toList())))
            throw new InvalidFrbRun(Reason.DRAWN_SET);
        for (var log : bindings.entrySet()) {
            Path noteFile = noteFiles.get(log.getKey());
            if (noteFile == null || !Files.isRegularFile(noteFile)) throw new InvalidFrbRun(Reason.NOTE_SET);
            String text = Files.readString(noteFile, StandardCharsets.UTF_8);
            LockAnchors.Noted noted = LockAnchors.parse(text);
            Set<LockAnchors.Anchor> wanted = new HashSet<>();
            for (ArmKeyAccess.LockBinding binding : log.getValue())
                wanted.add(LockAnchors.anchorOf(binding.lockFile(), binding.sealFile()));
            if (!new HashSet<>(noted.anchors()).equals(wanted)) throw new InvalidFrbRun(Reason.ANCHOR_SET);
            LockAnchors.requireBeforeOpen(noted, log.getValue(), log.getKey());
            requireExactHead(log.getKey(), noted);
            notes.put(log.getKey(), text);
        }
        return notes;
    }

    /** The exact-head rule: entry count AND last-line hash equal the noted head, so a previous run is refused. */
    static void requireExactHead(Path accessLog, LockAnchors.Noted noted) {
        if (!LockAnchors.headOf(accessLog).equals(noted.head())) throw new InvalidFrbRun(Reason.EXACT_HEAD);
    }

    // ------------------------------------------------------------------ the open plan (derived, never executed here)

    /** One open the keyed driver would make: everything is derived from the provenance shape. */
    record OpenRequest(Path key, Path seal, List<ArmKeyAccess.LockBinding> bindings,
            Set<LockRecord.Kind> kinds, Path accessLog, String purpose) {}

    record OpenPlan(String openedAtUtc, List<OpenRequest> requests) {}

    static Map<Path, Path> keys(FrbRunManifest.Manifest m) {
        Map<Path, Path> result = new HashMap<>();
        m.primaries().forEach(item -> result.put(item.accessLog(), item.key()));
        m.reserveExports().forEach(item -> result.put(item.accessLog(), item.key()));
        return result;
    }

    /**
     * Derives the opens. A PRIMARY export opens with kinds {PRIMARY} plus RESERVE if and only if at least one
     * reserve is drawn (the gate refuses a RESERVE kind no bound lock supplies), and its bindings are its own lock
     * plus each drawn reserve's lock for primary opening, bound to that reserve's seal. A reserve export opens
     * with {PRIMARY} and its lock for reserve opening only. Requests are sorted by access-log path, each key once,
     * one instant for all.
     */
    static OpenPlan openPlan(ResultsPipeline.ProvenanceLogs provenance, Map<Path, Path> keyByAccessLog,
            Instant instant) {
        return openPlan(provenance, keyByAccessLog, instant,
                provenance == null || provenance.reserves() == null ? null : provenance.reserves().keySet());
    }

    static OpenPlan openPlan(ResultsPipeline.ProvenanceLogs provenance, Map<Path, Path> keyByAccessLog,
            Instant instant, Set<String> drawn) {
        if (provenance == null || keyByAccessLog == null || instant == null) throw new InvalidFrbRun(Reason.OPEN_PLAN);
        if (drawn == null || !drawn.equals(provenance.reserves().keySet()))
            throw new InvalidFrbRun(Reason.DRAWN_SET);
        List<ResultsPipeline.ReserveExport> reserves = new ArrayList<>(provenance.reserves().values());
        reserves.sort(Comparator.comparing(ResultsPipeline.ReserveExport::workflow));
        Set<LockRecord.Kind> primaryKinds = reserves.isEmpty()
                ? Set.of(LockRecord.Kind.PRIMARY) : Set.of(LockRecord.Kind.PRIMARY, LockRecord.Kind.RESERVE);
        List<OpenRequest> requests = new ArrayList<>();
        Set<Path> usedKeys = new HashSet<>();
        String opened = instant.toString();
        for (ResultsPipeline.PrimaryExport export : provenance.primaries()) {
            List<ArmKeyAccess.LockBinding> bindings = new ArrayList<>();
            bindings.add(new ArmKeyAccess.LockBinding(export.lockFile(), export.sealFile(),
                    export.findingsDirectory()));
            for (ResultsPipeline.ReserveExport reserve : reserves)
                bindings.add(new ArmKeyAccess.LockBinding(reserve.lockForPrimaryOpening(), reserve.sealFile(),
                        reserve.findingsDirectory()));
            requests.add(request(export.accessLog(), export.sealFile(), bindings, primaryKinds, keyByAccessLog,
                    usedKeys));
        }
        for (ResultsPipeline.ReserveExport reserve : reserves)
            requests.add(request(reserve.reserveKeyAccessLog(), reserve.sealFile(), List.of(
                    new ArmKeyAccess.LockBinding(reserve.lockForReserveOpening(), reserve.sealFile(),
                            reserve.findingsDirectory())), Set.of(LockRecord.Kind.PRIMARY), keyByAccessLog,
                    usedKeys));
        requests.sort(Comparator.comparing(item -> item.accessLog().toString()));
        for (int index = 1; index < requests.size(); index++)
            if (requests.get(index - 1).accessLog().equals(requests.get(index).accessLog()))
                throw new InvalidFrbRun(Reason.OPEN_PLAN);
        return new OpenPlan(opened, List.copyOf(requests));
    }

    private static OpenRequest request(Path accessLog, Path seal, List<ArmKeyAccess.LockBinding> bindings,
            Set<LockRecord.Kind> kinds, Map<Path, Path> keyByAccessLog, Set<Path> usedKeys) {
        Path key = keyByAccessLog.get(accessLog);
        if (key == null || !Files.isRegularFile(key) || !usedKeys.add(key)) throw new InvalidFrbRun(Reason.OPEN_PLAN);
        return new OpenRequest(key, seal, List.copyOf(bindings), Set.copyOf(kinds), accessLog, PURPOSE);
    }

    // ------------------------------------------------------------------ ledgers and the noted heads

    static Map<String, FindingsLedger> buildLedgers(FrbRunManifest.Manifest m, Environment env) {
        Map<String, FindingsLedger> ledgers = new TreeMap<>();
        try {
            for (FrbRunManifest.Primary item : m.primaries())
                ledger(ledgers, item.lock(), item.seal(), item.findingsDirectory(), item.packetDirectory(),
                        item.stores(), m);
            for (FrbRunManifest.Reserve item : m.reserveExports()) {
                ledger(ledgers, item.lockForPrimaryOpening(), item.seal(), item.findingsDirectory(),
                        item.packetDirectory(), item.storesForPrimaryOpening(), m);
                ledger(ledgers, item.lockForReserveOpening(), item.seal(), item.findingsDirectory(),
                        item.packetDirectory(), item.storesForReserveOpening(), m);
            }
        } catch (IOException exception) {
            throw new InvalidFrbRun(Reason.HEADS_FILE);
        }
        return ledgers;
    }

    private static void ledger(Map<String, FindingsLedger> ledgers, Path lock, Path seal, Path findings,
            Path packets, FrbRunManifest.Stores stores, FrbRunManifest.Manifest m) throws IOException {
        PostLockContext context = new PostLockContext(lock, findings, packets, seal, m.parameters());
        context.verify();
        ledgers.put(IntegritySupport.detachedHash(lock), new FindingsLedger(stores.safety(), stores.disputes(),
                stores.reviews(), context));
    }

    static Map<String, FindingsLedger.ExternalHeads> currentHeads(Map<String, FindingsLedger> ledgers) {
        Map<String, FindingsLedger.ExternalHeads> result = new TreeMap<>();
        ledgers.forEach((lock, ledger) -> {
            Map<String, String> heads = ledger.headHashes();
            result.put(lock, new FindingsLedger.ExternalHeads(head(heads.get(SAFETY)), head(heads.get(DISPUTES)),
                    head(heads.get(REVIEWS))));
        });
        return result;
    }

    private static FindingsLedger.ExternalHead head(String text) {
        int cut = text == null ? -1 : text.indexOf(':');
        if (cut < 0) throw new InvalidFrbRun(Reason.HEADS_FILE);
        return new FindingsLedger.ExternalHead(Integer.parseInt(text.substring(0, cut)), text.substring(cut + 1));
    }

    /** Canonical compact JSON, locks sorted, no trailing newline. */
    static String renderHeads(Map<String, FindingsLedger.ExternalHeads> heads) {
        try {
            ObjectNode root = IntegritySupport.JSON.createObjectNode();
            root.put(HEADS_SCHEMA, 1);
            ObjectNode locks = root.putObject(HEADS);
            for (var entry : new TreeMap<>(heads).entrySet()) {
                ObjectNode row = locks.putObject(entry.getKey());
                put(row, SAFETY, entry.getValue().safety());
                put(row, DISPUTES, entry.getValue().disputes());
                put(row, REVIEWS, entry.getValue().reviews());
            }
            return IntegritySupport.JSON.writeValueAsString(root);
        } catch (IOException exception) {
            throw new InvalidFrbRun(Reason.HEADS_FILE);
        }
    }

    private static void put(ObjectNode row, String name, FindingsLedger.ExternalHead head) {
        ObjectNode node = row.putObject(name);
        node.put(SEQ, head.seq());
        node.put(SHA256, head.sha256());
    }

    static Map<String, FindingsLedger.ExternalHeads> parseHeads(byte[] bytes) {
        try {
            String text = new String(bytes, StandardCharsets.UTF_8);
            JsonNode root = IntegritySupport.JSON.readTree(text);
            IntegritySupport.fields(root, Set.of(HEADS_SCHEMA, HEADS));
            if (!root.get(HEADS_SCHEMA).isInt() || root.get(HEADS_SCHEMA).intValue() != 1)
                throw new InvalidFrbRun(Reason.HEADS_FILE);
            Map<String, FindingsLedger.ExternalHeads> result = new TreeMap<>();
            var names = root.get(HEADS).fieldNames();
            while (names.hasNext()) {
                String lock = names.next();
                JsonNode row = root.get(HEADS).get(lock);
                IntegritySupport.fields(row, Set.of(SAFETY, DISPUTES, REVIEWS));
                result.put(lock, new FindingsLedger.ExternalHeads(externalHead(row.get(SAFETY)),
                        externalHead(row.get(DISPUTES)), externalHead(row.get(REVIEWS))));
            }
            if (!renderHeads(result).equals(text)) throw new InvalidFrbRun(Reason.HEADS_FILE);
            return result;
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof InvalidFrbRun invalid) throw invalid;
            throw new InvalidFrbRun(Reason.HEADS_FILE);
        }
    }

    private static FindingsLedger.ExternalHead externalHead(JsonNode node) throws IOException {
        IntegritySupport.fields(node, Set.of(SEQ, SHA256));
        if (!node.get(SEQ).isInt()) throw new InvalidFrbRun(Reason.HEADS_FILE);
        return new FindingsLedger.ExternalHead(node.get(SEQ).intValue(), IntegritySupport.hash(node, SHA256));
    }

    private static byte[] readDigested(Path file, String expectedSha256) {
        try {
            if (expectedSha256 == null || !Files.isRegularFile(file)) throw new InvalidFrbRun(Reason.HEADS_FILE);
            byte[] bytes = Files.readAllBytes(file);
            if (!FreezeRecord.sha256(bytes).equals(expectedSha256)) throw new InvalidFrbRun(Reason.HEADS_FILE);
            return bytes;
        } catch (IOException exception) {
            throw new InvalidFrbRun(Reason.HEADS_FILE);
        }
    }

    // ------------------------------------------------------------------ the cross-check (rule g)

    /** What the verified audit summary says, as plain data (extracted from a real Verified). */
    record AuditFacts(List<String> sealedIds, Map<String, String> sealSha256ById, Map<String, String> zeroPair,
            String recordSha256, List<String> drawn, String freezeSha256, String inventorySha256,
            String parametersSha256, Map<String, String> manifestSha256s) {}

    /** What the verified provenance says, as plain data. */
    record ProvenanceFacts(Map<String, String> sealSha256ById, Set<String> zeroPairIds,
            Map<String, String> zeroPairHashes, String recordHashOrNull, boolean recordNull,
            boolean reserveRecordFileNull, boolean verificationNull, List<String> drawnFromDecisions,
            Set<String> provenanceReserveWorkflows, Set<String> runReserveWorkflows, String runFreezeSha256,
            String inventoryFreezeSha256, String parametersSha256, String recordedInventorySha256,
            String verifiedInventorySha256, Map<String, String> manifestSha256s) {}

    static AuditFacts auditFacts(EvaluationAudits.Verified v) {
        Map<String, String> seals = new TreeMap<>();
        v.sealedExportIds().forEach(id -> seals.put(id, v.sealSha256(id)));
        return new AuditFacts(v.sealedExportIds(), seals, v.zeroPair(), v.reserveDecisionRecordSha256(),
                v.drawnWorkflows(), v.freezeSha256(), v.inventorySha256(), v.parametersSha256(),
                v.manifestSha256s());
    }

    static ProvenanceFacts provenanceFacts(FrbProvenance.Verified p, ResultsPipeline.FrbRunInput run,
            ResultsPipeline.FrbInput frb, FreezeInventory.Verified inventory, String recordedInventorySha256,
            Map<String, Path> manifests) {
        try {
            Map<String, String> hashes = p.hashes();
            Map<String, String> seals = new TreeMap<>();
            int index = 0;
            for (ResultsPipeline.PrimaryExport export : frb.provenance().primaries())
                seals.put(ArmKeySeal.load(export.sealFile()).placementExportId(), hashes.get("primary." + index++ + ".seal"));
            for (var reserve : new TreeMap<>(frb.provenance().reserves()).entrySet())
                seals.put(ArmKeySeal.load(reserve.getValue().sealFile()).placementExportId(),
                        hashes.get("reserve." + reserve.getKey() + ".seal"));
            Set<String> zeroIds = new TreeSet<>();
            p.zeroPairs().forEach(item -> zeroIds.add(item.exportId()));
            Map<String, String> zeroHashes = new TreeMap<>();
            hashes.forEach((name, value) -> {
                if (name.startsWith(ZERO_PAIR_PREFIX) && name.endsWith(ZERO_PAIR_SUFFIX))
                    zeroHashes.put(name.substring(ZERO_PAIR_PREFIX.length(), name.length() - ZERO_PAIR_SUFFIX.length()),
                            value);
            });
            List<String> drawn = new ArrayList<>();
            for (var decision : p.decisions()) if (decision.reserveDrawn()) drawn.add(decision.workflow());
            java.util.Collections.sort(drawn);
            Map<String, String> manifestShas = new TreeMap<>();
            for (var entry : manifests.entrySet()) manifestShas.put(entry.getKey(), FreezeRecord.sha256(entry.getValue()));
            return new ProvenanceFacts(seals, zeroIds, zeroHashes, hashes.get("reserveDecisionRecord"),
                    p.record() == null, frb.reserveRecordFile() == null, frb.verification() == null, drawn,
                    new TreeSet<>(frb.provenance().reserves().keySet()), new TreeSet<>(run.reserves().keySet()),
                    FreezeRecord.sha256(run.freeze()), inventory.freezeSha256(),
                    FrozenGateParameters.load(run.parameters()).sha256, recordedInventorySha256,
                    inventory.inventorySha256(), manifestShas);
        } catch (IOException exception) {
            throw new InvalidFrbRun(Reason.CROSS_MANIFESTS);
        }
    }

    /**
     * The audit summary and the provenance must say the same, in BOTH directions, so a skipped audit (an export in
     * the provenance with no entry in the summary, or a summary entry nothing provenance backs) is refused.
     */
    static void crossCheck(EvaluationAudits.Verified v, FrbProvenance.Verified p, ResultsPipeline.FrbRunInput run,
            ResultsPipeline.FrbInput frb, FreezeInventory.Verified inventory, String recordedInventorySha256,
            Map<String, Path> manifests) {
        crossCheck(auditFacts(v), provenanceFacts(p, run, frb, inventory, recordedInventorySha256, manifests));
    }

    static void crossCheck(AuditFacts a, ProvenanceFacts p) {
        Set<String> sealed = new HashSet<>(a.sealedIds());
        if (!sealed.containsAll(p.sealSha256ById().keySet())) throw new InvalidFrbRun(Reason.CROSS_PROVENANCE_EXTRA);
        if (!p.sealSha256ById().keySet().containsAll(sealed)) throw new InvalidFrbRun(Reason.CROSS_SUMMARY_EXTRA);
        for (String id : sealed)
            if (!a.sealSha256ById().get(id).equals(p.sealSha256ById().get(id))) throw new InvalidFrbRun(Reason.CROSS_SEAL);
        if (!a.zeroPair().keySet().containsAll(p.zeroPairIds())
                || !a.zeroPair().keySet().containsAll(p.zeroPairHashes().keySet()))
            throw new InvalidFrbRun(Reason.CROSS_ZERO_PAIR_EXTRA);
        if (!p.zeroPairIds().containsAll(a.zeroPair().keySet())
                || !p.zeroPairHashes().keySet().containsAll(a.zeroPair().keySet()))
            throw new InvalidFrbRun(Reason.CROSS_ZERO_PAIR_SUMMARY);
        for (var entry : a.zeroPair().entrySet())
            if (!entry.getValue().equals(p.zeroPairHashes().get(entry.getKey())))
                throw new InvalidFrbRun(Reason.CROSS_ZERO_PAIR_DIGEST);
        boolean classBZero = p.zeroPairIds().contains(CLASS_B_PRIMARY);
        if (EvaluationAudits.NO_RECORD.equals(a.recordSha256())) {
            if (p.recordHashOrNull() != null || !p.recordNull() || !p.reserveRecordFileNull() || !p.verificationNull())
                throw new InvalidFrbRun(Reason.CROSS_RECORD_BESIDE);
            if (!classBZero) throw new InvalidFrbRun(Reason.CROSS_NO_RECORD);
        } else if (classBZero || !a.recordSha256().equals(p.recordHashOrNull())) {
            throw new InvalidFrbRun(Reason.CROSS_RECORD_DIGEST);
        }
        List<String> drawn = new ArrayList<>(new TreeSet<>(a.drawn()));
        Set<String> zeroReserves = new TreeSet<>();
        for (String id : p.zeroPairIds()) if (id.startsWith(RESERVE_PREFIX))
            zeroReserves.add(id.substring(RESERVE_PREFIX.length()));
        Set<String> provenanceDrawn = new TreeSet<>(p.provenanceReserveWorkflows());
        if (!Collections.disjoint(provenanceDrawn, zeroReserves)) throw new InvalidFrbRun(Reason.CROSS_DRAWN);
        provenanceDrawn.addAll(zeroReserves);
        if (!drawn.equals(p.drawnFromDecisions()) || !new TreeSet<>(drawn).equals(provenanceDrawn)
                || !new TreeSet<>(drawn).equals(p.runReserveWorkflows()))
            throw new InvalidFrbRun(Reason.CROSS_DRAWN);
        if (!a.freezeSha256().equals(p.runFreezeSha256()) || !p.runFreezeSha256().equals(p.inventoryFreezeSha256()))
            throw new InvalidFrbRun(Reason.CROSS_FREEZE);
        if (!a.parametersSha256().equals(p.parametersSha256())) throw new InvalidFrbRun(Reason.CROSS_PARAMETERS);
        if (!a.inventorySha256().equals(p.recordedInventorySha256())
                || !a.inventorySha256().equals(p.verifiedInventorySha256()))
            throw new InvalidFrbRun(Reason.CROSS_INVENTORY);
        if (!p.manifestSha256s().keySet().equals(new HashSet<>(FrbRunManifest.ROLES))
                || !a.manifestSha256s().equals(p.manifestSha256s()))
            throw new InvalidFrbRun(Reason.CROSS_MANIFESTS);
    }

}
