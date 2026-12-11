package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * A SEALED class-B primary whose verified decision draws STUDY_TIP, beside a ZERO-PAIR reserve export for that
 * workflow. D = S_r disjoint-union Z_r with S_r empty and Z_r = {STUDY_TIP}: receipts, bundle parts and verdicts use
 * D; provenance reserves, locks, anchors, ledgers, opens, R28 and audits use S_r. Z_r requires a sealed
 * CLASS_B_PRIMARY; a zero-pair primary refuses every reserve declaration.
 *
 * <p>Built from FrbBundleAssemblerTest's existing drawn setup (sealed class-A export, sealed class-B primary with its
 * already-opened key and a PRIMARY-only assembler opening at 00:07). Its sealed reserve source is dropped. This class
 * opens no key and reads no placement sidecar. After the setup it only rewrites synthetic files: the class-B reserve
 * manifest as strict reserve rows, the freeze (re-pinned, with one distinct placement commitment for the reserve id),
 * the two TIP reserve receipts (the candidate arm fails every reserve case) and one exclusions file rendered from the
 * exporter's own re-selection. The class-A provenance opening is a SYNTHETIC access-log entry (the technique of
 * FrbRunOperatorKeyedTest.writeEntry): the setup's real class-A opening is stamped 00:02:00, equal to the decision
 * time, so it cannot strictly follow the decision.
 */
final class ZeroPairReserveSealedRunFixtures {
    static final String WORKFLOW = ZeroPairReserveFixtures.WORKFLOW;
    static final String ID = ZeroPairReserveFixtures.ID;
    static final int RESERVE_SIZE = 30;
    static final String RESERVE_MANIFEST = "classB.reserve";
    private static final String RESERVE_PREFIX = "reserve-";
    private static final String OPENED_AFTER_DECISION = "2026-11-16T00:07:00Z";
    private static final String ASSEMBLER_ACCESS_LOG = "bundle-assembler-access.jsonl";
    private static final String FAILURE = "SCHEMA_OR_PARSE";
    private static final String SUCCESS = "SUCCESS";
    private static final String NEWLINE = "\n";
    private static final String STRATUM = "synthetic";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private ZeroPairReserveSealedRunFixtures() {}

    /** Everything a test needs; {@code sources} assembles through the PUBLIC assembler. */
    record Run(ResultsPipeline.FrbRunInput run, FrbBundleAssembler.Sources sources,
               ZeroPairExports.Declaration declaration, ResultsPipeline.PrimaryExport classAPrimary,
               ResultsPipeline.PrimaryExport classBPrimary, ResultsPipeline.FrbInput original,
               ClassBBlindPacketExport.Selection selection, Set<String> reserveIds) {
        ResultsPipeline.FrbInput frb(FrbEvidenceBundle bundle) {
            return frb(bundle, List.of(declaration));
        }

        ResultsPipeline.FrbInput frb(FrbEvidenceBundle bundle, List<ZeroPairExports.Declaration> declarations) {
            return new ResultsPipeline.FrbInput(bundle, original.reserveRecordFile(), original.verification(),
                    new ResultsPipeline.ProvenanceLogs(List.of(classAPrimary, classBPrimary), Map.of(),
                            declarations));
        }

        ZeroPairSources zeroSource(ZeroPairExports.Declaration item) {
            return new ZeroPairSources(run.freeze(), run.parameters(), run.mapping(), run.manifests(), item);
        }
    }

    static Run build(Path temp) throws Exception {
        Path base = Files.createDirectories(temp.resolve("sealed-primary-zero-reserve"));
        Object setup = drawnSetup(base);
        Object a = accessor(setup, "a");
        ClassASources classASources = accessor(a, "sources");
        ClassBSources sealedB = accessor(setup, "b");
        ResultsPipeline.FrbRunInput pipelineRun = accessor(setup, "run");
        ResultsPipeline.FrbInput original = accessor(setup, "frb");

        Path manifest = pipelineRun.manifests().get(RESERVE_MANIFEST);
        Map<String, String> rowHashes = writeStrictReserveManifest(manifest);
        PlacementSecret secret = secret(90);
        FreezeRecord old = FreezeRecord.load(pipelineRun.freeze());
        Map<String, String> pins = new HashMap<>(old.manifests());
        pins.put(manifest.toAbsolutePath().toString(), FreezeRecord.sha256(manifest));
        FreezeRecord updated = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(),
                old.parametersSha256(), pins, old.prompts(), old.arms(), old.baselineModelsByRoute(),
                old.ownerApprovalDate(), old.recheckEligibleFailureClasses(), old.evidenceMappingSha256(),
                old.compatibilitySuites(), old.costForecastUsdPerDeliveredCase(), Map.of(ID, secret.commitment()));
        Files.write(pipelineRun.freeze(), JSON.writeValueAsBytes(updated));
        Files.writeString(IntegritySupport.detached(pipelineRun.freeze()), FreezeRecord.sha256(pipelineRun.freeze()));
        FreezeRecord freeze = FreezeRecord.load(pipelineRun.freeze());
        String freezeSha = FreezeRecord.sha256(pipelineRun.freeze());

        ResultsPipeline.ReserveArms oldArms = pipelineRun.reserves().get(WORKFLOW);
        ResultsPipeline.ArmFiles baseline = rewrite(oldArms.baseline(), rowHashes, freezeSha, false);
        ResultsPipeline.ArmFiles candidate = rewrite(oldArms.candidate(), rowHashes, freezeSha, true);
        ResultsPipeline.FrbRunInput run = new ResultsPipeline.FrbRunInput(pipelineRun.repoRoot(),
                pipelineRun.freeze(), pipelineRun.parameters(), pipelineRun.mapping(), pipelineRun.manifests(),
                pipelineRun.baselineMini(), pipelineRun.baseline41(), pipelineRun.candidate(),
                Map.of(WORKFLOW, new ResultsPipeline.ReserveArms(baseline, candidate)),
                pipelineRun.compatibilityReports(), pipelineRun.headCommitTime(), pipelineRun.ownerDispositions(),
                pipelineRun.report(), pipelineRun.synthetic());

        Stage1Receipt baselineReceipt = Stage1Receipt.read(baseline.receipt());
        Stage1Receipt candidateReceipt = Stage1Receipt.read(candidate.receipt());
        ClassBBlindPacketExport.Selection selection = ClassBBlindPacketExport.selectReserve(
                ClassBBlindPacketExport.indexSources(List.of(
                        new ClassABlindPacketExport.ArmSource(baselineReceipt, baseline.delivered(), null, null),
                        new ClassABlindPacketExport.ArmSource(candidateReceipt, candidate.delivered(), null, null))),
                Map.of(baselineReceipt.arm(), ClassBScoreAggregator.Arm.BASELINE,
                        candidateReceipt.arm(), ClassBScoreAggregator.Arm.CANDIDATE),
                freeze, manifest, WORKFLOW);
        Path exclusionsDirectory = Files.createDirectories(base.resolve("zero-reserve-export"));
        Path exclusions = exclusionsDirectory.resolve("reserve-arm.jsonl.exclusions.jsonl");
        Files.writeString(exclusions, ClassBBlindPacketExport.exclusionsBody(selection.excludedArms()));
        ZeroPairExports.Declaration declaration = new ZeroPairExports.Declaration(ID, exclusions,
                FreezeRecord.sha256(exclusions));

        ClassBSources classB = new ClassBSources(sealedB.freezeFile(), sealedB.parametersFile(),
                sealedB.mappingFile(), sealedB.candidateReceiptFile(), sealedB.manifests(), sealedB.primary(),
                Map.of(), sealedB.reserveRecordFile(), sealedB.primarySealFile(), sealedB.primaryLockFile());
        ZeroPairSources zero = new ZeroPairSources(run.freeze(), run.parameters(), run.mapping(), run.manifests(),
                declaration);
        FrbBundleAssembler.Sources sources = new FrbBundleAssembler.Sources(List.of(classASources), classB,
                List.of(zero));

        ClassAExport exportA = classASources.export();
        Path classALog = base.resolve("class-a-provenance-access.jsonl");
        writeAccessEntry(classALog, IntegritySupport.detachedHash(exportA.lockFile()),
                ArmKeySeal.load(exportA.sealFile()).armKeySha256());
        ResultsPipeline.PrimaryExport classAPrimary = new ResultsPipeline.PrimaryExport(classALog,
                exportA.sealFile(), exportA.lockFile(), exportA.pScores().getParent(),
                exportA.exclusionsFileOrNull(), exportA.expectedExclusionsSha256OrNull());
        ResultsPipeline.PrimaryExport sealedPrimary = original.provenance().primaries().getLast();
        ResultsPipeline.PrimaryExport classBPrimary = new ResultsPipeline.PrimaryExport(
                sealedPrimary.sealFile().getParent().resolve(ASSEMBLER_ACCESS_LOG), sealedPrimary.sealFile(),
                sealedPrimary.lockFile(), sealedPrimary.findingsDirectory(), null, null);
        return new Run(run, sources, declaration, classAPrimary, classBPrimary, original, selection,
                new TreeSet<>(rowHashes.keySet()));
    }

    private static Object drawnSetup(Path base) throws Exception {
        FrbBundleAssemblerTest owner = new FrbBundleAssemblerTest();
        owner.temp = base;
        Method setup = FrbBundleAssemblerTest.class.getDeclaredMethod("setup", boolean.class);
        setup.setAccessible(true);
        try {
            return setup.invoke(owner, true);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof Exception cause) throw cause;
            throw exception;
        }
    }

    @SuppressWarnings("unchecked")
    static <T> T accessor(Object value, String name) throws Exception {
        Method method = value.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return (T) method.invoke(value);
    }

    private static Map<String, String> writeStrictReserveManifest(Path manifest) throws Exception {
        List<String> lines = new ArrayList<>();
        Map<String, String> hashes = new LinkedHashMap<>();
        for (int index = 0; index < RESERVE_SIZE; index++) {
            ObjectNode row = IntegritySupport.JSON.createObjectNode().put("fixtureId", RESERVE_PREFIX + index)
                    .put("workflow", WORKFLOW).put("stratum", STRATUM).put("reserve", true)
                    .put("sourceLevel", "COLLEGE");
            row.putArray("incorrectQuestions").addObject().put("question", "Question?")
                    .put("correctAnswer", "Answer").put("explanation", "Explanation.");
            String line = row.toString();
            lines.add(line);
            hashes.put(RESERVE_PREFIX + index, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(manifest, String.join(NEWLINE, lines) + NEWLINE);
        ClassBCaseManifest.loadRows(manifest);
        return hashes;
    }

    private static ResultsPipeline.ArmFiles rewrite(ResultsPipeline.ArmFiles files, Map<String, String> rowHashes,
            String freezeSha, boolean failed) throws Exception {
        Stage1Receipt old = Stage1Receipt.read(files.receipt());
        List<String> outputs = new ArrayList<>();
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        for (var entry : rowHashes.entrySet()) {
            CaseArmOutcome.State state = failed ? CaseArmOutcome.State.FAILED : CaseArmOutcome.State.COMPLETE;
            String line = JSON.writeValueAsString(new DeliveredOutputs.Line(entry.getKey(), WORKFLOW, old.arm(),
                    entry.getValue(), 0, state, failed ? FAILURE : null,
                    failed ? null : JSON.getNodeFactory().textNode("Useful study advice.")));
            outputs.add(line);
            rows.add(new Stage1Receipt.CaseRow(entry.getKey(), WORKFLOW, entry.getValue(), state, !failed, !failed,
                    failed ? FAILURE : null, BigDecimal.ZERO, BigDecimal.ZERO,
                    List.of(new Stage1Receipt.Signal(failed ? FAILURE : SUCCESS, 1, 1, 200)), List.of("body"),
                    FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)), null, null));
        }
        Files.writeString(files.delivered(), String.join(NEWLINE, outputs) + NEWLINE);
        new Stage1Receipt(old.head(), freezeSha, old.arm(), old.model(), old.stage(), old.startedAt(),
                old.endedAt(), old.ledgerRecordCount(), old.unreconciled(), old.caseSetSha256(), rows,
                old.triggers(), FreezeRecord.sha256(files.delivered())).write(files.receipt());
        return new ResultsPipeline.ArmFiles(files.receipt(), files.delivered(), null, null);
    }

    /** A synthetic PRIMARY-only opening entry naming exactly one lock, as FrbRunOperatorKeyedTest.writeEntry. */
    private static void writeAccessEntry(Path log, String lockHash, String armKeySha256) throws Exception {
        ObjectNode entry = IntegritySupport.JSON.createObjectNode();
        entry.put("seq", 0).putNull("prevSha256");
        entry.put("openedAtUtc", OPENED_AFTER_DECISION).put("purpose", "zero-pair reserve end-to-end test");
        entry.putArray("requiredKinds").add("PRIMARY");
        entry.putArray("lockSha256s").add(lockHash);
        entry.put("armKeySha256", armKeySha256);
        Files.writeString(log, IntegritySupport.JSON.writeValueAsString(entry) + NEWLINE);
    }

    private static PlacementSecret secret(int offset) {
        byte[] bytes = new byte[32];
        for (int index = 0; index < bytes.length; index++) bytes[index] = (byte) (index + offset);
        return new PlacementSecret(bytes);
    }
}
