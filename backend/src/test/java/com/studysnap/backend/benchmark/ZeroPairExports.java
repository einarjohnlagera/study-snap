package com.studysnap.backend.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Key-free verification of a zero-pair class-A export (ENG-25c-1a, OD-14 requirement 9) and of a zero-pair class-B
 * PRIMARY export (ENG-25c-2a), whose exclusions file is only ever hashed: its arms are key-side data, so the
 * verifier re-renders the expected bytes from its own re-selection and compares digests. The export wrote
 * only its exclusions file; it has no arm key, packets, seal, lock or scores. Nothing here is trusted from
 * that file: the declaration is VERIFIED by re-running the exporter's own scope selection over the run's
 * receipts, delivered outputs and rechecks, the same receipts the pipeline reads to count U5. The file is
 * accepted only if that selection yields zero paired cases and exactly the file's rows. No arm key,
 * placement secret or sidecar content is read; only the existence of the artifacts a sealed export would
 * have left is tested.
 * D = S_r disjoint-union Z_r: drawn reserve workflows have either a sealed export or one zero-pair declaration.
 * Receipts, bundle parts and verdicts use D; provenance reserves, locks, anchors, ledgers, opens, R28 and audits
 * use S_r. Z_r requires a sealed CLASS_B_PRIMARY; a zero-pair primary refuses every reserve declaration.
 */
final class ZeroPairExports {
    static final class InvalidZeroPair extends RuntimeException {
        InvalidZeroPair(String message) { super(message); }
        InvalidZeroPair(String message, Throwable cause) { super(message, cause); }
    }
    /** Declared at the evaluation run by export id; the file digest is the owner's recorded one. */
    record Declaration(String exportId, Path exclusionsFile, String expectedExclusionsSha256) {}
    record Verified(String exportId, SortedSet<String> scopeIds, SortedMap<String, String> reasons,
                    String exclusionsSha256) {}

    static final String NOT_SUPPORTED = "Zero-pair export is not supported for class-B ids";
    private static final String FILE_SUFFIX = ".exclusions.jsonl";
    private static final String CLASS_B_PRIMARY = "CLASS_B_PRIMARY";
    private static final String CLASS_B_RESERVE_PREFIX = "CLASS_B_RESERVE:";
    private static final String MINI = "BASELINE_MINI";
    private static final String PAID = "BASELINE_41";
    private static final Pattern CLASS_A_ID = Pattern.compile("CLASS_A:([A-Z0-9_]+)-([A-Z0-9_]+)");
    private static final String SEPARATOR = "\u0000";
    private static final String RESERVE_MANIFEST = "classB.reserve";
    private ZeroPairExports() {}

    static Verified verify(ResultsPipeline.FrbRunInput run, Declaration declaration, FrbEvidenceBundle bundle,
            Set<String> sealedExportIds) {
        if (run == null || declaration == null || bundle == null || sealedExportIds == null
                || declaration.exportId() == null || declaration.exclusionsFile() == null
                || declaration.expectedExclusionsSha256() == null)
            throw invalid("Incomplete zero-pair declaration");
        String id = declaration.exportId();
        if (CLASS_B_PRIMARY.equals(id)) return verifyClassBPrimary(run, declaration, bundle, sealedExportIds);
        if (id.startsWith(CLASS_B_RESERVE_PREFIX)) {
            Verified verified = verifyReserveKeyFree(run, declaration, bundle.reserveDrawnByWorkflow(), sealedExportIds);
            requireBundleScope(bundle.evidence(), verified.scopeIds(), verified.reasons());
            return verified;
        }
        Matcher matcher = CLASS_A_ID.matcher(id);
        if (!matcher.matches()) throw invalid("Zero-pair export id is not a class-A export id");
        String left = matcher.group(1);
        String right = matcher.group(2);
        if (isReference(left) == isReference(right))
            throw invalid("Zero-pair export id must name exactly one frozen reference arm");
        String reference = isReference(left) ? left : right;
        String next = isReference(left) ? right : left;
        try {
            Stage1Receipt nextReceipt = Stage1Receipt.read(run.candidate().receipt());
            if (!next.equals(nextReceipt.arm()))
                throw invalid("Zero-pair export new arm differs from the run's new arm");
            FreezeRecord freeze = FreezeRecord.load(run.freeze());
            if (freeze.placementCommitments() == null || !freeze.placementCommitments().containsKey(id))
                throw invalid("Zero-pair export id is not committed in the freeze");
            if (sealedExportIds.contains(id)) throw invalid("Zero-pair export id is also a sealed export");
            if (!IntegritySupport.digest(declaration.expectedExclusionsSha256())
                    || !declaration.expectedExclusionsSha256().equals(
                            FreezeRecord.sha256(declaration.exclusionsFile())))
                throw invalid("Zero-pair exclusions hash differs from the declared digest");
            requireNoSealedArtifacts(declaration.exclusionsFile());
            Verified verified = reselect(run, freeze, id, left, right, reference, nextReceipt, declaration, bundle);
            return verified;
        } catch (IOException exception) {
            throw new InvalidZeroPair("Zero-pair evidence cannot be read", exception);
        }
    }

    /** Re-selects the drawn reserve from its own receipts before any key opening; the file is only hashed. */
    static Verified verifyReserveKeyFree(ResultsPipeline.FrbRunInput run, Declaration declaration,
            Map<String, Boolean> drawnByWorkflow, Set<String> sealedIds) {
        if (run == null || declaration == null || drawnByWorkflow == null || sealedIds == null
                || declaration.exportId() == null || declaration.exclusionsFile() == null
                || declaration.expectedExclusionsSha256() == null)
            throw invalid("Incomplete zero-pair declaration");
        String id = declaration.exportId();
        if (!id.startsWith(CLASS_B_RESERVE_PREFIX))
            throw invalid("Zero-pair reserve id is invalid");
        String workflow = id.substring(CLASS_B_RESERVE_PREFIX.length());
        FrozenGateParameters parameters = FrozenGateParameters.load(run.parameters());
        try { ClassBCaseManifest.Workflow.valueOf(workflow); }
        catch (IllegalArgumentException exception) { throw invalid("Zero-pair reserve id is invalid"); }
        if (!parameters.frbClassBWorkflows.contains(workflow))
            throw invalid("Zero-pair reserve workflow is absent from FRB parameters");
        if (!Boolean.TRUE.equals(drawnByWorkflow.get(workflow)))
            throw invalid("Zero-pair reserve workflow is not drawn: " + workflow);
        try {
            FreezeRecord freeze = FreezeRecord.load(run.freeze());
            if (freeze.placementCommitments() == null || !freeze.placementCommitments().containsKey(id))
                throw invalid("Zero-pair export id is not committed in the freeze");
            if (sealedIds.contains(id)) throw invalid("Zero-pair export id is also a sealed export");
            if (!IntegritySupport.digest(declaration.expectedExclusionsSha256())
                    || !declaration.expectedExclusionsSha256().equals(FreezeRecord.sha256(declaration.exclusionsFile())))
                throw invalid("Zero-pair exclusions hash differs from the declared digest");
            requireNoSealedArtifacts(declaration.exclusionsFile());
            ResultsPipeline.ReserveArms arms = run.reserves() == null ? null : run.reserves().get(workflow);
            if (arms == null || arms.baseline() == null || arms.candidate() == null)
                throw invalid("Zero-pair reserve receipt inputs are missing: " + workflow);
            Stage1Receipt baseline = Stage1Receipt.read(arms.baseline().receipt());
            Stage1Receipt candidate = Stage1Receipt.read(arms.candidate().receipt());
            Stage1Receipt primaryCandidate = Stage1Receipt.read(run.candidate().receipt());
            String freezeSha = FreezeRecord.sha256(run.freeze());
            if (!freezeSha.equals(baseline.freezeSha256()) || !freezeSha.equals(candidate.freezeSha256())
                    || !primaryCandidate.caseSetSha256().equals(baseline.caseSetSha256())
                    || !primaryCandidate.caseSetSha256().equals(candidate.caseSetSha256()))
                throw invalid("Zero-pair reserve receipt freeze or case set differs: " + workflow);
            String mappedBaseline = OperationalCostReview.usesPaidBaseline(freeze, workflow) ? PAID : MINI;
            if (!mappedBaseline.equals(baseline.arm()) || !primaryCandidate.arm().equals(candidate.arm()))
                throw invalid("Zero-pair reserve receipt arm differs from mapped arms: " + workflow);
            Path manifest = run.manifests().get(RESERVE_MANIFEST);
            if (manifest == null) throw invalid("Zero-pair reserve lacks the class-B reserve manifest");
            ClassBBlindPacketExport.Selection selection;
            try {
                selection = ClassBBlindPacketExport.selectReserve(ClassBBlindPacketExport.indexSources(List.of(
                        source(arms.baseline(), baseline), source(arms.candidate(), candidate))),
                        Map.of(mappedBaseline, ClassBScoreAggregator.Arm.BASELINE,
                                candidate.arm(), ClassBScoreAggregator.Arm.CANDIDATE), freeze, manifest, workflow);
            } catch (RuntimeException exception) {
                throw new InvalidZeroPair("Zero-pair reserve re-selection refused: "
                        + exception.getClass().getSimpleName(), exception);
            }
            if (!selection.paired().isEmpty())
                throw invalid("Zero-pair reserve has a fixture with a usable output on both arms");
            Set<String> scope = new TreeSet<>();
            selection.fixtures().forEach(row -> scope.add(row.fixtureId()));
            if (!scope.equals(selection.excludedArms().keySet()))
                throw invalid("Zero-pair reserve does not exclude every frozen case");
            Set<String> frozenIds = new TreeSet<>();
            ResultsPipeline.loadReserveCases(run.manifests(), freeze).forEach((caseId, row) -> {
                if (workflow.equals(row.workflow())) frozenIds.add(caseId);
            });
            if (!scope.equals(frozenIds))
                throw invalid("Zero-pair reserve scope differs from frozen reserve cases");
            String rendered = FreezeRecord.sha256(ClassBBlindPacketExport.exclusionsBody(selection.excludedArms())
                    .getBytes(StandardCharsets.UTF_8));
            if (!rendered.equals(declaration.expectedExclusionsSha256()))
                throw invalid("Zero-pair reserve exclusions differ from the re-selected scope and arms");
            SortedMap<String, String> reasons = new TreeMap<>();
            scope.forEach(caseId -> reasons.put(caseId, PlacementSidecar.MISSING_ARM_OUTPUT));
            return new Verified(id, new TreeSet<>(scope), reasons, declaration.expectedExclusionsSha256());
        } catch (IOException exception) {
            throw new InvalidZeroPair("Zero-pair evidence cannot be read", exception);
        }
    }

    private static void requireBundleScope(AdjudicatedLoaded evidence, Set<String> scope,
            Map<String, String> reasons) {
        Set<String> factCases = new HashSet<>();
        for (String identity : evidence.byCaseArm().keySet())
            factCases.add(identity.substring(0, Math.max(0, identity.indexOf(SEPARATOR))));
        for (String caseId : scope) {
            if (factCases.contains(caseId)) throw invalid("Zero-pair scope case has a scored fact");
            if (!evidence.excludedCaseIds().contains(caseId))
                throw invalid("Zero-pair scope case is omitted from the bundle's excluded cases");
            if (!Objects.equals(evidence.excludedReasons().get(caseId), reasons.get(caseId)))
                throw invalid("Zero-pair scope case reason differs in the bundle");
            if (!Objects.equals(evidence.requestedQuestionsByCaseId().get(caseId), 1))
                throw invalid("Zero-pair scope case width differs in the bundle");
        }
    }

    /**
     * A zero-pair class-B PRIMARY export wrote only its exclusions file. It is verified by re-running the exporter's
     * own selection over the run's receipts: no fixture may be usable on both arms (a fixture usable on both arms
     * that is not text makes the exporter, and so this selection, throw rather than exclude), the scope must be every
     * frozen class-B primary case, and the re-rendered exclusions bytes must match the declared digest. The file is
     * hashed, never parsed.
     */
    private static Verified verifyClassBPrimary(ResultsPipeline.FrbRunInput run, Declaration declaration,
            FrbEvidenceBundle bundle, Set<String> sealedExportIds) {
        try {
            if (!IntegritySupport.digest(declaration.expectedExclusionsSha256())
                    || !declaration.expectedExclusionsSha256().equals(
                            FreezeRecord.sha256(declaration.exclusionsFile())))
                throw invalid("Zero-pair exclusions hash differs from the declared digest");
            FreezeRecord freeze = FreezeRecord.load(run.freeze());
            if (freeze.placementCommitments() == null || !freeze.placementCommitments().containsKey(CLASS_B_PRIMARY))
                throw invalid("Zero-pair export id is not committed in the freeze");
            if (sealedExportIds.contains(CLASS_B_PRIMARY)) throw invalid("Zero-pair export id is also a sealed export");
            requireNoSealedArtifacts(declaration.exclusionsFile());
            Stage1Receipt nextReceipt = Stage1Receipt.read(run.candidate().receipt());
            Stage1Receipt mini = Stage1Receipt.read(run.baselineMini().receipt());
            Stage1Receipt paid = Stage1Receipt.read(run.baseline41().receipt());
            String freezeSha256 = FreezeRecord.sha256(run.freeze());
            if (!MINI.equals(mini.arm()) || !PAID.equals(paid.arm()) || MINI.equals(nextReceipt.arm())
                    || PAID.equals(nextReceipt.arm()) || !freezeSha256.equals(mini.freezeSha256())
                    || !freezeSha256.equals(paid.freezeSha256()) || !freezeSha256.equals(nextReceipt.freezeSha256()))
                throw invalid("Zero-pair receipts differ from the run's freeze or arms");
            Path manifest = run.manifests().get("classB.primary");
            if (manifest == null) throw invalid("Zero-pair export lacks the class-B primary manifest");
            ClassBBlindPacketExport.Selection selection;
            try {
                selection = ClassBBlindPacketExport.select(ClassBBlindPacketExport.indexSources(List.of(
                        source(run.baselineMini(), mini), source(run.baseline41(), paid),
                        source(run.candidate(), nextReceipt))),
                        Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE, PAID, ClassBScoreAggregator.Arm.BASELINE,
                                nextReceipt.arm(), ClassBScoreAggregator.Arm.CANDIDATE), freeze, manifest);
            } catch (RuntimeException exception) {
                throw new InvalidZeroPair("Zero-pair re-selection refused: "
                        + exception.getClass().getSimpleName(), exception);
            }
            if (!selection.paired().isEmpty())
                throw invalid("Zero-pair export has a fixture with a usable output on both arms");
            Set<String> scope = new TreeSet<>();
            selection.fixtures().forEach(fixture -> scope.add(fixture.fixtureId()));
            if (!scope.equals(selection.excludedArms().keySet()))
                throw invalid("Zero-pair export does not exclude every frozen class-B primary case");
            FrozenGateParameters parameters = FrozenGateParameters.load(run.parameters());
            Set<String> frozenIds = new TreeSet<>();
            for (var entry : ResultsPipeline.loadCases(run.manifests(), freeze).entrySet())
                if (parameters.frbClassBWorkflows.contains(entry.getValue().workflow())) frozenIds.add(entry.getKey());
            if (!frozenIds.equals(scope)) throw invalid("Zero-pair scope differs from the frozen class-B primary cases");
            String rendered = FreezeRecord.sha256(ClassBBlindPacketExport.exclusionsBody(selection.excludedArms())
                    .getBytes(StandardCharsets.UTF_8));
            if (!rendered.equals(declaration.expectedExclusionsSha256()))
                throw invalid("Zero-pair exclusions differ from the re-selected scope and arms");
            AdjudicatedLoaded evidence = bundle.evidence();
            Set<String> factCases = new HashSet<>();
            for (String identity : evidence.byCaseArm().keySet())
                factCases.add(identity.substring(0, Math.max(0, identity.indexOf(SEPARATOR))));
            for (String caseId : scope) {
                if (factCases.contains(caseId)) throw invalid("Zero-pair scope case has a scored fact");
                if (!evidence.excludedCaseIds().contains(caseId))
                    throw invalid("Zero-pair scope case is omitted from the bundle's excluded cases");
                if (!PlacementSidecar.MISSING_ARM_OUTPUT.equals(evidence.excludedReasons().get(caseId)))
                    throw invalid("Zero-pair scope case reason differs in the bundle");
                if (!Objects.equals(evidence.requestedQuestionsByCaseId().get(caseId), 1))
                    throw invalid("Zero-pair scope case width differs in the bundle");
            }
            SortedMap<String, String> reasons = new TreeMap<>();
            scope.forEach(caseId -> reasons.put(caseId, PlacementSidecar.MISSING_ARM_OUTPUT));
            return new Verified(CLASS_B_PRIMARY, new TreeSet<>(scope), reasons, declaration.expectedExclusionsSha256());
        } catch (IOException exception) {
            throw new InvalidZeroPair("Zero-pair evidence cannot be read", exception);
        }
    }

    private static Verified reselect(ResultsPipeline.FrbRunInput run, FreezeRecord freeze, String id,
            String left, String right, String reference, Stage1Receipt nextReceipt, Declaration declaration,
            FrbEvidenceBundle bundle) throws IOException {
        ResultsPipeline.ArmFiles referenceFiles = MINI.equals(reference) ? run.baselineMini() : run.baseline41();
        Stage1Receipt referenceReceipt = Stage1Receipt.read(referenceFiles.receipt());
        String freezeSha256 = FreezeRecord.sha256(run.freeze());
        if (!reference.equals(referenceReceipt.arm()) || !freezeSha256.equals(referenceReceipt.freezeSha256())
                || !freezeSha256.equals(nextReceipt.freezeSha256()))
            throw invalid("Zero-pair receipts differ from the run's freeze or arms");
        ClassABlindPacketExport.ArmSource referenceSource = source(referenceFiles, referenceReceipt);
        ClassABlindPacketExport.ArmSource nextSource = source(run.candidate(), nextReceipt);
        boolean referenceFirst = reference.equals(left);
        Path manifest = run.manifests().get("classA.primary");
        if (manifest == null) throw invalid("Zero-pair export lacks the class-A primary manifest");
        ClassABlindPacketExport.Selection selection;
        try {
            selection = ClassABlindPacketExport.select(referenceFirst ? referenceSource : nextSource,
                    referenceFirst ? nextSource : referenceSource, left, right, freeze, manifest);
        } catch (RuntimeException exception) {
            throw new InvalidZeroPair("Zero-pair re-selection refused: "
                    + exception.getClass().getSimpleName(), exception);
        }
        if (!selection.pairedStems().isEmpty())
            throw invalid("Zero-pair export has a case with a usable output on both arms");
        Map<String, Integer> widths = new TreeMap<>();
        selection.scope().forEach(fixture -> widths.put(fixture.caseId(), fixture.requestedQuestionCount()));
        requireIndependentScope(run, freeze, reference, widths.keySet());
        Map<String, String> declared = AdjudicatedConverter.exclusions(declaration.exclusionsFile(),
                declaration.expectedExclusionsSha256());
        if (!new TreeMap<>(declared).equals(new TreeMap<>(selection.excluded()))
                || !selection.excluded().keySet().equals(widths.keySet()))
            throw invalid("Zero-pair exclusions differ from the re-selected scope and reasons");
        AdjudicatedLoaded evidence = bundle.evidence();
        Set<String> factCases = new HashSet<>();
        for (String identity : evidence.byCaseArm().keySet())
            factCases.add(identity.substring(0, Math.max(0, identity.indexOf(SEPARATOR))));
        for (var entry : widths.entrySet()) {
            String caseId = entry.getKey();
            if (factCases.contains(caseId)) throw invalid("Zero-pair scope case has a scored fact");
            if (!evidence.excludedCaseIds().contains(caseId))
                throw invalid("Zero-pair scope case is omitted from the bundle's excluded cases");
            if (!Objects.equals(evidence.excludedReasons().get(caseId), selection.excluded().get(caseId)))
                throw invalid("Zero-pair scope case reason differs in the bundle");
            if (!Objects.equals(evidence.requestedQuestionsByCaseId().get(caseId), entry.getValue()))
                throw invalid("Zero-pair scope case width differs in the bundle");
        }
        return new Verified(id, new TreeSet<>(widths.keySet()),
                new TreeMap<>(selection.excluded()), declaration.expectedExclusionsSha256());
    }

    /**
     * The scope again, derived the way runFrb derives its reference arm per workflow (usesPaidBaseline over
     * ResultsPipeline.loadCases, class-B workflows removed) rather than by the exporter's own loop.
     */
    private static void requireIndependentScope(ResultsPipeline.FrbRunInput run, FreezeRecord freeze,
            String reference, Set<String> scope) throws IOException {
        FrozenGateParameters parameters = FrozenGateParameters.load(run.parameters());
        Set<String> expected = new TreeSet<>();
        for (var entry : ResultsPipeline.loadCases(run.manifests(), freeze).entrySet()) {
            String workflow = entry.getValue().workflow();
            if (parameters.frbClassBWorkflows.contains(workflow)) continue;
            if (OperationalCostReview.usesPaidBaseline(freeze, workflow) == PAID.equals(reference))
                expected.add(entry.getKey());
        }
        if (!expected.equals(scope)) throw invalid("Zero-pair scope differs from the frozen reference-arm scope");
    }

    private static void requireNoSealedArtifacts(Path exclusionsFile) {
        String name = exclusionsFile.getFileName().toString();
        if (!name.endsWith(FILE_SUFFIX) || name.length() == FILE_SUFFIX.length())
            throw invalid("Zero-pair exclusions file is not a class-A exclusions file");
        Path armFile = exclusionsFile.resolveSibling(name.substring(0, name.length() - FILE_SUFFIX.length()));
        if (Files.exists(armFile, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(PlacementSidecar.beside(armFile), LinkOption.NOFOLLOW_LINKS)
                || Files.exists(BlindLeakRules.reportPath(armFile), LinkOption.NOFOLLOW_LINKS))
            throw invalid("A sealed-export artifact exists beside the zero-pair exclusions file");
    }

    private static ClassABlindPacketExport.ArmSource source(ResultsPipeline.ArmFiles files, Stage1Receipt receipt) {
        RecheckReceipt rechecks = files.recheckReceipt() == null ? null : RecheckReceipt.read(files.recheckReceipt());
        return new ClassABlindPacketExport.ArmSource(receipt, files.delivered(), rechecks,
                rechecks == null ? null : files.recheckDirectory());
    }

    private static boolean isReference(String arm) { return MINI.equals(arm) || PAID.equals(arm); }

    private static InvalidZeroPair invalid(String message) { return new InvalidZeroPair(message); }
}
