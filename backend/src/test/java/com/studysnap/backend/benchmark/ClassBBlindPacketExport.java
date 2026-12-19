package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Arm-blind class-B human packet for preregistration section 7, Revision 2.2. */
final class ClassBBlindPacketExport {
    static class InvalidPacket extends RuntimeException {
        InvalidPacket(String message) { super(message); }
        InvalidPacket(String message, Throwable cause) { super(message, cause); }
    }
    static final class LeakAbort extends InvalidPacket {
        private final List<BlindLeakRules.ReportHit> hits;
        private final Path reportPathOrNull;
        LeakAbort(String message, List<BlindLeakRules.ReportHit> hits, Path reportPathOrNull) {
            super(message);
            this.hits = List.copyOf(hits);
            this.reportPathOrNull = reportPathOrNull;
        }
        List<BlindLeakRules.ReportHit> hits() { return hits; }
        Path reportPathOrNull() { return reportPathOrNull; }
    }
    static final class InvalidScorerFixture extends InvalidPacket {
        InvalidScorerFixture(String message) { super(message); }
    }
    record Output(String caseId, ClassBScoreAggregator.Arm arm, String text) {}
    record Export(List<ClassBScoreFiles.BlindItem> manifest, List<ClassBScoreAggregator.Key> armKey) {}
    record SealedResult(Export export, Path exclusionsFileOrNull, String exclusionsSha256OrNull) {}
    record ScopedExport(Export export, Path exclusionsFile, String exclusionsSha256,
                        SortedMap<String, SortedSet<String>> excludedArmsByCaseId) {}

    static final Pattern LEAK = Pattern.compile("(?i)(?:\\bbaseline\\b|\\bcandidate\\b|\\bluna\\b|"
            + "\\bsol\\b|\\bgpt(?:[-_. ]?[0-9])?\\b|\\b(?:codex|claude|gemini|openai|model|"
            + "modelName|modelId|token|tokens|tokenCount|token_count|inputTokens|outputTokens|"
            + "input_tokens|output_tokens|reasoning_tokens|usage|costUsd)\\b)");
    private static final String NEWLINE = "\n";
    private static final String EXCLUSIONS_SUFFIX = ".exclusions.jsonl";
    private static final String RESERVE_EXPORT_PREFIX = "CLASS_B_RESERVE:";
    private static final String PRIMARY_EXPORT_ID = "CLASS_B_PRIMARY";
    private static final String PAID = "BASELINE_41";
    private static final String MINI = "BASELINE_MINI";
    private static final String SCOPED_TARGET_EXISTS = "Scoped export target already exists";
    private static final String SCOPED_BAD_LABEL = "Scoped export arm labels differ from freeze";
    private static final String SCOPED_MISSING_ROW = "Scoped receipt lacks case ";
    private static final String PRIVATE_DIRECTORY = "Private evaluation directory is unavailable to this exporter";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    @FunctionalInterface private interface PlacementChoice { boolean firstInA(String group, String caseId); }
    private ClassBBlindPacketExport() {}

    /** Exports paired primary class-B fixtures from the exact pinned split manifest.
     * A missing row in the required receipt refuses the export before selection, whereas the
     * pipeline treats it as unusable. A selected non-textual output refuses only a paired fixture;
     * the pipeline accepts non-textual non-array content and non-empty arrays at width one.
     * Recheck row-hash disagreement is a selector-level evidence refusal, not an exclusion.
     * Identity, workflow, row-hash and recheck consistency checks are owned by
     * {@link ScopedOutputSelector}; the original receipt's head and case-set hash against the
     * freeze are checked downstream, where the complete class-A and class-B case set exists.
     * The sidecar seal binds exclusion case ids and reasons; artifact arms are audit-only and
     * protected by their own detached digest. Consumers must reconcile the two after unlock.
     * Scoped refusals throw ClassABlindPacketExport.InvalidScopedExport; the freeze anchor and
     * sealed writer throw InvalidPlacementSeal, delivered evidence throws
     * DeliveredOutputs.InvalidOutput, and packet content can throw InvalidPacket.
     * This refusal is the class-B instance of ENG-25 (OPEN; resolve before any freeze): a candidate failing a whole small class-B workflow would make the export refuse after paid spend.
     */
    static ScopedExport exportScoped(List<ClassABlindPacketExport.ArmSource> sources,
            Map<String, ClassBScoreAggregator.Arm> armLabels, Path packetDirectory,
            Path armKeyPath, Path freezeFile, Path manifestFile, PlacementSecret secret) throws IOException {
        if (sources == null || sources.isEmpty() || armLabels == null || packetDirectory == null
                || armKeyPath == null || manifestFile == null)
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export input is missing");
        Path exclusions = armKeyPath.resolveSibling(armKeyPath.getFileName() + EXCLUSIONS_SUFFIX);
        if (Files.exists(PlacementSidecar.beside(armKeyPath), LinkOption.NOFOLLOW_LINKS)
                || Files.exists(armKeyPath, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(exclusions, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(IntegritySupport.detached(exclusions), LinkOption.NOFOLLOW_LINKS))
            throw new ClassABlindPacketExport.InvalidScopedExport(SCOPED_TARGET_EXISTS);
        Map<String, ClassABlindPacketExport.ArmSource> byArm = indexSources(sources);
        List<Stage1Receipt> receipts = new ArrayList<>();
        for (ClassABlindPacketExport.ArmSource source : sources) receipts.add(source.receipt());
        PlacementFreezeAnchor.Binding placement = PlacementFreezeAnchor.require(freezeFile,
                receipts, PRIMARY_EXPORT_ID);
        if (secret == null || !secret.commitment().equals(placement.commitment()))
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export secret differs from freeze");
        FreezeRecord freeze;
        try { freeze = FreezeRecord.load(freezeFile); }
        catch (FreezeRecord.InvalidFreeze exception) {
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export freeze is invalid");
        }
        Selection selection = select(byArm, armLabels, freeze, manifestFile);
        if (selection.paired().isEmpty())
            return exportZeroPair(selection.excludedArms(), packetDirectory, armKeyPath, exclusions);
        List<PlacementSidecar.Excluded> excluded = selection.excludedArms().keySet().stream()
                .map(id -> new PlacementSidecar.Excluded(id, PlacementSidecar.MISSING_ARM_OUTPUT)).toList();
        SealedResult sealed = exportSealed(selection.paired(), selection.outputs(), packetDirectory, armKeyPath,
                PRIMARY_EXPORT_ID, secret, placement.commitment(), placement.freezeSha256(),
                PlacementSidecar.FILE_WRITER, excluded, true, selection.excludedArms());
        return new ScopedExport(sealed.export(), sealed.exclusionsFileOrNull(),
                sealed.exclusionsSha256OrNull(), selection.excludedArms());
    }

    /** Loads the drawn decision only. The operator and FRB run verify it against primary evidence. */
    static ScopedExport exportScopedReserve(List<ClassABlindPacketExport.ArmSource> sources,
            Map<String, ClassBScoreAggregator.Arm> armLabels, Path packetDirectory,
            Path armKeyPath, Path freezeFile, Path manifestFile, PlacementSecret secret,
            String workflow, Path reserveDecisionRecordFile) throws IOException {
        if (sources == null || sources.isEmpty() || armLabels == null || packetDirectory == null
                || armKeyPath == null || freezeFile == null || manifestFile == null || workflow == null)
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export input is missing");
        String exportId = RESERVE_EXPORT_PREFIX + workflow;
        Path exclusions = armKeyPath.resolveSibling(armKeyPath.getFileName() + EXCLUSIONS_SUFFIX);
        if (Files.exists(PlacementSidecar.beside(armKeyPath), LinkOption.NOFOLLOW_LINKS)
                || Files.exists(armKeyPath, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(exclusions, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(IntegritySupport.detached(exclusions), LinkOption.NOFOLLOW_LINKS))
            throw new ClassABlindPacketExport.InvalidScopedExport(SCOPED_TARGET_EXISTS);
        try {
            if (reserveDecisionRecordFile == null || !Boolean.TRUE.equals(
                    ReserveDecisionRecord.load(reserveDecisionRecordFile).reserveDrawnByWorkflow().get(workflow)))
                throw new ClassABlindPacketExport.InvalidScopedExport("Scoped reserve export requires a drawn decision");
        } catch (Exception exception) {
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped reserve export requires a drawn decision");
        }
        Map<String, ClassABlindPacketExport.ArmSource> byArm = indexSources(sources);
        List<Stage1Receipt> receipts = sources.stream().map(ClassABlindPacketExport.ArmSource::receipt).toList();
        PlacementFreezeAnchor.Binding placement = PlacementFreezeAnchor.require(freezeFile, receipts, exportId);
        if (secret == null || !secret.commitment().equals(placement.commitment()))
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export secret differs from freeze");
        FreezeRecord freeze;
        try { freeze = FreezeRecord.load(freezeFile); }
        catch (FreezeRecord.InvalidFreeze exception) {
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export freeze is invalid");
        }
        Selection selection = selectReserve(byArm, armLabels, freeze, manifestFile, workflow);
        if (selection.paired().isEmpty())
            return exportZeroPair(selection.excludedArms(), packetDirectory, armKeyPath, exclusions);
        List<PlacementSidecar.Excluded> excluded = selection.excludedArms().keySet().stream()
                .map(id -> new PlacementSidecar.Excluded(id, PlacementSidecar.MISSING_ARM_OUTPUT)).toList();
        SealedResult sealed = exportSealed(selection.paired(), selection.outputs(), packetDirectory, armKeyPath,
                exportId, secret, placement.commitment(), placement.freezeSha256(),
                PlacementSidecar.FILE_WRITER, excluded, true, selection.excludedArms());
        return new ScopedExport(sealed.export(), sealed.exclusionsFileOrNull(),
                sealed.exclusionsSha256OrNull(), selection.excludedArms());
    }

    /** Selects only one workflow from an exact-path pinned, all-reserve manifest. Reads no key. */
    static Selection selectReserve(Map<String, ClassABlindPacketExport.ArmSource> byArm,
            Map<String, ClassBScoreAggregator.Arm> armLabels, FreezeRecord freeze,
            Path manifestFile, String workflow) throws IOException {
        try { ClassBCaseManifest.Workflow.valueOf(workflow); }
        catch (RuntimeException exception) {
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped reserve export workflow is invalid");
        }
        if (!FreezeRecord.sha256(manifestFile).equals(
                freeze.manifests().get(manifestFile.toAbsolutePath().toString())))
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export manifest is not pinned by exact path");
        List<String> raw = Files.readAllLines(manifestFile, StandardCharsets.UTF_8);
        List<ClassBCaseManifest.Case> fixtures;
        try { fixtures = ClassBCaseManifest.loadRows(manifestFile); }
        catch (RuntimeException exception) {
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export manifest is malformed");
        }
        if (fixtures.size() != raw.size() || fixtures.stream().anyMatch(row -> !row.reserve()))
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped reserve export requires reserve fixtures");
        if (fixtures.stream().noneMatch(row -> row.workflow().name().equals(workflow)))
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped reserve export has no frozen fixtures for workflow");
        FreezeRecord.Arm paid = freeze.arms().get(PAID);
        String baseline = paid != null && paid.workflows().contains(workflow) ? PAID : MINI;
        if (byArm == null || armLabels == null || byArm.size() != 2 || armLabels.size() != 2
                || !armLabels.keySet().equals(byArm.keySet()) || !byArm.containsKey(baseline)
                || armLabels.get(baseline) != ClassBScoreAggregator.Arm.BASELINE)
            throw new ClassABlindPacketExport.InvalidScopedExport(SCOPED_BAD_LABEL);
        String candidate = byArm.keySet().stream().filter(arm -> !arm.equals(baseline)).findFirst().orElseThrow();
        if (!freeze.arms().containsKey(candidate) || candidate.startsWith("BASELINE_")
                || armLabels.get(candidate) != ClassBScoreAggregator.Arm.CANDIDATE)
            throw new ClassABlindPacketExport.InvalidScopedExport(SCOPED_BAD_LABEL);
        List<ClassBCaseManifest.Case> scoped = new ArrayList<>();
        List<ClassBCaseManifest.Case> paired = new ArrayList<>();
        List<Output> outputs = new ArrayList<>();
        SortedMap<String, SortedSet<String>> excludedArms = new TreeMap<>();
        for (int index = 0; index < fixtures.size(); index++) {
            ClassBCaseManifest.Case fixture = fixtures.get(index);
            if (!fixture.workflow().name().equals(workflow)) continue;
            scoped.add(fixture);
            String id = fixture.fixtureId();
            String hash = FreezeRecord.sha256(raw.get(index).getBytes(StandardCharsets.UTF_8));
            ClassABlindPacketExport.ArmSource baselineSource = byArm.get(baseline);
            ClassABlindPacketExport.ArmSource candidateSource = byArm.get(candidate);
            requireScopedRow(baselineSource.receipt(), id, baseline);
            requireScopedRow(candidateSource.receipt(), id, candidate);
            DeliveredOutputs.Line baselineLine = ScopedOutputSelector.select(baselineSource.receipt(),
                    baselineSource.deliveredOutputs(), baselineSource.rechecksOrNull(),
                    baselineSource.recheckDirectoryOrNull(), id, workflow, hash, 1);
            DeliveredOutputs.Line candidateLine = ScopedOutputSelector.select(candidateSource.receipt(),
                    candidateSource.deliveredOutputs(), candidateSource.rechecksOrNull(),
                    candidateSource.recheckDirectoryOrNull(), id, workflow, hash, 1);
            if (baselineLine == null || candidateLine == null) {
                SortedSet<String> missing = new TreeSet<>();
                if (baselineLine == null) missing.add(baseline);
                if (candidateLine == null) missing.add(candidate);
                excludedArms.put(id, missing);
                continue;
            }
            if (!baselineLine.content().isTextual() || !candidateLine.content().isTextual())
                throw new ClassABlindPacketExport.InvalidScopedExport(
                        "Scoped class-B paired output is not text: " + id);
            paired.add(fixture);
            outputs.add(new Output(id, ClassBScoreAggregator.Arm.BASELINE, baselineLine.content().textValue()));
            outputs.add(new Output(id, ClassBScoreAggregator.Arm.CANDIDATE, candidateLine.content().textValue()));
        }
        return new Selection(List.copyOf(scoped), List.copyOf(paired), List.copyOf(outputs), excludedArms);
    }

    /**
     * The scope selection shared by the sealed export and the key-free zero-pair verifier (ENG-25c-2a). It takes no
     * placement secret and reads no arm key. {@code excludedArms} maps each fixture lacking a usable output on one arm
     * to the arm(s) that lack it. A fixture usable on both arms that is not text still throws, as it always has.
     */
    record Selection(List<ClassBCaseManifest.Case> fixtures, List<ClassBCaseManifest.Case> paired,
                     List<Output> outputs, SortedMap<String, SortedSet<String>> excludedArms) {}

    static Map<String, ClassABlindPacketExport.ArmSource> indexSources(List<ClassABlindPacketExport.ArmSource> sources) {
        Map<String, ClassABlindPacketExport.ArmSource> byArm = new HashMap<>();
        for (ClassABlindPacketExport.ArmSource source : sources) {
            if (source == null || source.receipt() == null || source.receipt().arm() == null
                    || source.deliveredOutputs() == null)
                throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export source is missing");
            String arm = source.receipt().arm();
            if (byArm.putIfAbsent(arm, source) != null)
                throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export duplicate arm: " + arm);
        }
        return byArm;
    }

    static Selection select(Map<String, ClassABlindPacketExport.ArmSource> byArm,
            Map<String, ClassBScoreAggregator.Arm> armLabels, FreezeRecord freeze, Path manifestFile)
            throws IOException {
        if (!FreezeRecord.sha256(manifestFile).equals(
                freeze.manifests().get(manifestFile.toAbsolutePath().toString())))
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export manifest is not pinned by exact path");
        List<String> raw = Files.readAllLines(manifestFile, StandardCharsets.UTF_8);
        List<ClassBCaseManifest.Case> fixtures;
        try { fixtures = ClassBCaseManifest.loadRows(manifestFile); }
        catch (RuntimeException exception) {
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export manifest is malformed");
        }
        if (fixtures.isEmpty() || fixtures.size() != raw.size()
                || fixtures.stream().anyMatch(ClassBCaseManifest.Case::reserve))
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export requires primary fixtures");
        FreezeRecord.Arm paid = freeze.arms().get(PAID);
        FreezeRecord.Arm mini = freeze.arms().get(MINI);
        if (paid == null || mini == null || armLabels.size() != byArm.size()
                || !armLabels.keySet().equals(byArm.keySet()))
            throw new ClassABlindPacketExport.InvalidScopedExport(SCOPED_BAD_LABEL);
        String candidate = null;
        for (Map.Entry<String, ClassBScoreAggregator.Arm> entry : armLabels.entrySet()) {
            String arm = entry.getKey();
            if (!freeze.arms().containsKey(arm) || entry.getValue() == null
                    || entry.getValue() == ClassBScoreAggregator.Arm.BASELINE
                        && !Set.of(PAID, MINI).contains(arm)
                    || entry.getValue() == ClassBScoreAggregator.Arm.CANDIDATE
                        && arm.startsWith("BASELINE_"))
                throw new ClassABlindPacketExport.InvalidScopedExport(SCOPED_BAD_LABEL);
            if (entry.getValue() == ClassBScoreAggregator.Arm.CANDIDATE) {
                if (candidate != null)
                    throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export has multiple candidates");
                candidate = arm;
            }
        }
        if (candidate == null)
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export requires one candidate");
        List<ClassBCaseManifest.Case> paired = new ArrayList<>();
        List<Output> outputs = new ArrayList<>();
        SortedMap<String, SortedSet<String>> excludedArms = new TreeMap<>();
        for (int index = 0; index < fixtures.size(); index++) {
            ClassBCaseManifest.Case fixture = fixtures.get(index);
            String id = fixture.fixtureId();
            String workflow = fixture.workflow().name();
            String hash = FreezeRecord.sha256(raw.get(index).getBytes(StandardCharsets.UTF_8));
            String baseline = paid.workflows().contains(workflow) ? PAID : MINI;
            if (!byArm.containsKey(baseline) || armLabels.get(baseline) != ClassBScoreAggregator.Arm.BASELINE)
                throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export lacks baseline: " + baseline);
            ClassABlindPacketExport.ArmSource baselineSource = byArm.get(baseline);
            ClassABlindPacketExport.ArmSource candidateSource = byArm.get(candidate);
            requireScopedRow(baselineSource.receipt(), id, baseline);
            requireScopedRow(candidateSource.receipt(), id, candidate);
            DeliveredOutputs.Line baselineLine = ScopedOutputSelector.select(baselineSource.receipt(),
                    baselineSource.deliveredOutputs(), baselineSource.rechecksOrNull(),
                    baselineSource.recheckDirectoryOrNull(), id, workflow, hash, 1);
            DeliveredOutputs.Line candidateLine = ScopedOutputSelector.select(candidateSource.receipt(),
                    candidateSource.deliveredOutputs(), candidateSource.rechecksOrNull(),
                    candidateSource.recheckDirectoryOrNull(), id, workflow, hash, 1);
            if (baselineLine == null || candidateLine == null) {
                SortedSet<String> missing = new TreeSet<>();
                if (baselineLine == null) missing.add(baseline);
                if (candidateLine == null) missing.add(candidate);
                excludedArms.put(id, missing);
                continue;
            }
            if (!baselineLine.content().isTextual() || !candidateLine.content().isTextual())
                throw new ClassABlindPacketExport.InvalidScopedExport(
                        "Scoped class-B paired output is not text: " + id);
            paired.add(fixture);
            outputs.add(new Output(id, ClassBScoreAggregator.Arm.BASELINE, baselineLine.content().textValue()));
            outputs.add(new Output(id, ClassBScoreAggregator.Arm.CANDIDATE, candidateLine.content().textValue()));
        }
        return new Selection(List.copyOf(fixtures), List.copyOf(paired), List.copyOf(outputs), excludedArms);
    }

    /**
     * Every primary fixture lacks a usable output on one arm: write ONLY the exclusions artifact (with arms) and its
     * detached hash, tracked and rolled back on failure. No packet, arm key or sidecar is created; the pipeline treats
     * the declared export as unscored and verifies it by re-selection (ZeroPairExports).
     */
    private static ScopedExport exportZeroPair(SortedMap<String, SortedSet<String>> excludedArms,
            Path packetDirectory, Path armKeyPath, Path exclusionsPath) {
        if (Files.exists(BlindLeakRules.reportPath(armKeyPath), LinkOption.NOFOLLOW_LINKS))
            throw new ClassABlindPacketExport.InvalidScopedExport("Scoped export leak report exists beside the key");
        List<Path> created = new ArrayList<>();
        try {
            Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
            guarded(packetDirectory, repo);
            guarded(armKeyPath, repo);
            if (armKeyPath.toAbsolutePath().normalize().startsWith(packetDirectory.toAbsolutePath().normalize()))
                throw new InvalidPacket("Arm key must be separate from packet directory");
            createTrackedDirectories(armKeyPath.getParent(), created);
            created.add(exclusionsPath);
            Files.writeString(exclusionsPath, exclusionsBody(excludedArms),
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            String sha = FreezeRecord.sha256(exclusionsPath);
            created.add(IntegritySupport.detached(exclusionsPath));
            Files.writeString(IntegritySupport.detached(exclusionsPath), sha + NEWLINE,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return new ScopedExport(new Export(List.of(), List.of()), exclusionsPath, sha, excludedArms);
        } catch (IOException | RuntimeException exception) {
            rollback(created);
            throw new InvalidPlacementSeal();
        }
    }

    /** The exclusions artifact bytes for a set of excluded fixtures; shared by the writer and the verifier. */
    static String exclusionsBody(SortedMap<String, SortedSet<String>> excludedArms) throws IOException {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, SortedSet<String>> entry : excludedArms.entrySet()) {
            ObjectNode artifactRow = IntegritySupport.JSON.createObjectNode();
            artifactRow.put("caseId", entry.getKey()).put("reason", PlacementSidecar.MISSING_ARM_OUTPUT);
            var arms = artifactRow.putArray("arms");
            new TreeSet<>(entry.getValue()).forEach(arms::add);
            lines.add(IntegritySupport.JSON.writeValueAsString(artifactRow));
        }
        return lines.isEmpty() ? "" : String.join(NEWLINE, lines) + NEWLINE;
    }

    private static void requireScopedRow(Stage1Receipt receipt, String id, String arm) {
        if (receipt.cases().stream().noneMatch(row -> id.equals(row.id())))
            throw new ClassABlindPacketExport.InvalidScopedExport(SCOPED_MISSING_ROW + id + " in " + arm);
    }

    static Export export(List<ClassBCaseManifest.Case> fixtures, List<Output> outputs,
                         Path packetDirectory, Path armKeyPath, long seed) {
        return exportBody(fixtures, outputs, packetDirectory, armKeyPath, seed,
                null, null, null, PlacementSidecar.FILE_WRITER, ClassBCaseManifest.Workflow::ordinal, null,
                List.of(), false, null).export();
    }

    /** Test-fixture labels: receipt arms literally named BASELINE and CANDIDATE. */
    static Export export(List<ClassBCaseManifest.Case> fixtures, List<Output> outputs,
                         Path packetDirectory, Path armKeyPath, List<Path> deliveredPaths,
                         Path freezeFile, List<Stage1Receipt> receipts, String exportId,
                         PlacementSecret secret) {
        return export(fixtures, outputs, packetDirectory, armKeyPath, deliveredPaths, freezeFile,
                receipts, exportId, secret, Map.of("BASELINE", ClassBScoreAggregator.Arm.BASELINE,
                        "CANDIDATE", ClassBScoreAggregator.Arm.CANDIDATE));
    }

    /** Real runs: {@code armLabels} maps each receipt's frozen arm name to BASELINE or CANDIDATE. */
    static Export export(List<ClassBCaseManifest.Case> fixtures, List<Output> outputs,
                         Path packetDirectory, Path armKeyPath, List<Path> deliveredPaths,
                         Path freezeFile, List<Stage1Receipt> receipts, String exportId,
                         PlacementSecret secret, Map<String, ClassBScoreAggregator.Arm> armLabels) {
        if (exportId == null || exportId.startsWith(RESERVE_EXPORT_PREFIX))
            throw new InvalidPlacementSeal();
        return anchored(fixtures, outputs, packetDirectory, armKeyPath, deliveredPaths, freezeFile,
                receipts, exportId, secret, armLabels);
    }

    static Export export(List<ClassBCaseManifest.Case> fixtures, List<Output> outputs,
                         Path packetDirectory, Path armKeyPath, List<Path> deliveredPaths,
                         Path freezeFile, List<Stage1Receipt> receipts, String exportId,
                         PlacementSecret secret, Map<String, ClassBScoreAggregator.Arm> armLabels,
                         Path reserveDecisionRecordFile) {
        if ("CLASS_B_PRIMARY".equals(exportId)) {
            if (reserveDecisionRecordFile != null) throw new InvalidPlacementSeal();
        } else if (exportId != null && exportId.startsWith(RESERVE_EXPORT_PREFIX)) {
            if (reserveDecisionRecordFile == null) throw new InvalidPlacementSeal();
            try {
                ReserveDecisionRecord record = ReserveDecisionRecord.load(reserveDecisionRecordFile);
                Boolean drawn = record.reserveDrawnByWorkflow().get(
                        exportId.substring(RESERVE_EXPORT_PREFIX.length()));
                if (!Boolean.TRUE.equals(drawn)) throw new InvalidPlacementSeal();
            } catch (Exception exception) {
                throw new InvalidPlacementSeal();
            }
        } else throw new InvalidPlacementSeal();
        return anchored(fixtures, outputs, packetDirectory, armKeyPath, deliveredPaths, freezeFile,
                receipts, exportId, secret, armLabels);
    }

    private static Export anchored(List<ClassBCaseManifest.Case> fixtures, List<Output> outputs,
                                   Path packetDirectory, Path armKeyPath, List<Path> deliveredPaths,
                                   Path freezeFile, List<Stage1Receipt> receipts, String exportId,
                                   PlacementSecret secret, Map<String, ClassBScoreAggregator.Arm> armLabels) {
        PlacementFreezeAnchor.Binding placement = PlacementFreezeAnchor.require(freezeFile, receipts, exportId);
        if (deliveredPaths == null || deliveredPaths.size() != receipts.size() || outputs == null
                || secret == null || !secret.commitment().equals(placement.commitment())
                || armKeyPath == null || packetDirectory == null
                || Files.exists(PlacementSidecar.beside(armKeyPath), LinkOption.NOFOLLOW_LINKS))
            throw new InvalidPlacementSeal();
        try {
            List<Output> verified = new ArrayList<>();
            for (int index = 0; index < receipts.size(); index++) {
                Stage1Receipt receipt = receipts.get(index);
                for (DeliveredOutputs.Line line : DeliveredOutputs.read(deliveredPaths.get(index), receipt)) {
                    if (line.state() != CaseArmOutcome.State.COMPLETE || line.content() == null
                            || !line.content().isTextual())
                        throw new InvalidPlacementSeal();
                    ClassBScoreAggregator.Arm arm = armLabels == null ? null : armLabels.get(line.arm());
                    if (arm == null) throw new InvalidPlacementSeal();
                    verified.add(new Output(line.caseId(), arm, line.content().textValue()));
                }
            }
            if (verified.size() != outputs.size() || !new java.util.HashSet<>(verified)
                    .equals(new java.util.HashSet<>(outputs))) throw new InvalidPlacementSeal();
            return export(fixtures, verified, packetDirectory, armKeyPath, exportId, secret,
                    placement.commitment(), placement.freezeSha256());
        } catch (RuntimeException exception) {
            if (exception instanceof LeakAbort leak) throw leak;
            throw new InvalidPlacementSeal();
        }
    }

    static Export export(List<ClassBCaseManifest.Case> fixtures, List<Output> outputs,
                         Path packetDirectory, Path armKeyPath, String exportId,
                         PlacementSecret secret, String expectedCommitment) {
        return export(fixtures, outputs, packetDirectory, armKeyPath, exportId, secret,
                expectedCommitment, null);
    }

    static Export export(List<ClassBCaseManifest.Case> fixtures, List<Output> outputs,
                         Path packetDirectory, Path armKeyPath, String exportId,
                         PlacementSecret secret, String expectedCommitment, String freezeSha256OrNull) {
        return export(fixtures, outputs, packetDirectory, armKeyPath, exportId, secret,
                expectedCommitment, freezeSha256OrNull, PlacementSidecar.FILE_WRITER);
    }

    static Export export(List<ClassBCaseManifest.Case> fixtures, List<Output> outputs,
                         Path packetDirectory, Path armKeyPath, String exportId,
                         PlacementSecret secret, String expectedCommitment, String freezeSha256OrNull,
                         PlacementSidecar.Writer writer) {
        return exportSealed(fixtures, outputs, packetDirectory, armKeyPath, exportId, secret,
                expectedCommitment, freezeSha256OrNull, writer, List.of(), false, null).export();
    }

    /** Test seam and shared entry; the scoped overload of Brief 5h-3b-1a is its production caller.
     * The arms in the artifact are key-side data: no key-free or FRB path may read it before unlock.
     * The seal pins only the sidecar's case ids and reasons, never the arms.
     * Invalid declarations and I/O failures throw InvalidPlacementSeal; a packet leak throws InvalidPacket.
     */
    static SealedResult exportSealed(List<ClassBCaseManifest.Case> fixtures, List<Output> outputs,
                                    Path packetDirectory, Path armKeyPath, String exportId,
                                    PlacementSecret secret, String expectedCommitment, String freezeSha256OrNull,
                                    PlacementSidecar.Writer writer, List<PlacementSidecar.Excluded> excluded,
                                    boolean writeExclusionsArtifact,
                                    SortedMap<String, SortedSet<String>> excludedArmsOrNull) {
        if (secret == null || !IntegritySupport.digest(expectedCommitment)
                || !secret.commitment().equals(expectedCommitment) || fixtures == null
                || fixtures.isEmpty() || writer == null)
            throw new InvalidPlacementSeal();
        if (excluded == null || (!writeExclusionsArtifact && (!excluded.isEmpty() || excludedArmsOrNull != null)))
            throw new InvalidPlacementSeal();
        if (writeExclusionsArtifact) {
            if (excludedArmsOrNull == null) throw new InvalidPlacementSeal();
            Set<String> excludedIds = new java.util.HashSet<>();
            for (PlacementSidecar.Excluded row : excluded)
                if (row == null || row.caseId() == null || !excludedIds.add(row.caseId()))
                    throw new InvalidPlacementSeal();
            if (!excludedIds.equals(excludedArmsOrNull.keySet())
                    || excludedArmsOrNull.values().stream().anyMatch(arms -> arms == null || arms.isEmpty()
                            || arms.stream().anyMatch(arm -> arm == null || arm.isBlank())))
                throw new InvalidPlacementSeal();
        }
        if ("CLASS_B_PRIMARY".equals(exportId)) {
            if (fixtures.stream().anyMatch(fixture -> fixture == null || fixture.reserve()))
                throw new InvalidPlacementSeal();
        } else if (exportId != null && exportId.startsWith(RESERVE_EXPORT_PREFIX)) {
            String workflow = exportId.substring(RESERVE_EXPORT_PREFIX.length());
            if (fixtures.isEmpty() || fixtures.stream().anyMatch(fixture -> fixture == null
                    || !fixture.reserve() || !fixture.workflow().name().equals(workflow)))
                throw new InvalidPlacementSeal();
        } else throw new InvalidPlacementSeal();
        Path sidecar = PlacementSidecar.beside(armKeyPath);
        if (Files.exists(sidecar, LinkOption.NOFOLLOW_LINKS)) throw new InvalidPlacementSeal();
        PlacementSidecar.requireOutsidePackets(sidecar, packetDirectory);
        List<PlacementSidecar.Excluded> sorted = excluded.stream()
                .sorted(java.util.Comparator.comparing(PlacementSidecar.Excluded::caseId)).toList();
        return exportBody(fixtures, outputs, packetDirectory, armKeyPath, secret.seedLong(),
                secret, exportId, freezeSha256OrNull, writer,
                workflow -> workflow.name().hashCode(),
                (group, caseId) -> PlacementPlan.firstArmInA(secret, exportId, group, caseId),
                sorted, writeExclusionsArtifact, excludedArmsOrNull);
    }

    private static SealedResult exportBody(List<ClassBCaseManifest.Case> fixtures, List<Output> outputs,
                                     Path packetDirectory, Path armKeyPath, long seed,
                                     PlacementSecret secret, String exportId, String freezeSha256OrNull,
                                     PlacementSidecar.Writer writer,
                                     java.util.function.ToIntFunction<ClassBCaseManifest.Workflow> groupKey,
                                     PlacementChoice placement, List<PlacementSidecar.Excluded> excluded,
                                     boolean writeExclusionsArtifact,
                                     SortedMap<String, SortedSet<String>> excludedArmsOrNull) {
        boolean sealed = secret != null;
        if (sealed && Files.exists(BlindLeakRules.reportPath(armKeyPath), LinkOption.NOFOLLOW_LINKS))
            throw new InvalidPlacementSeal();
        if (!sealed && writeExclusionsArtifact) throw new InvalidPlacementSeal();
        List<Path> created = new ArrayList<>();
        try {
            Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
            guarded(packetDirectory, repo);
            guarded(armKeyPath, repo);
            if (armKeyPath.toAbsolutePath().normalize().startsWith(packetDirectory.toAbsolutePath().normalize()))
                throw new InvalidPacket("Arm key must be separate from packet directory");
            Map<String, Map<ClassBScoreAggregator.Arm, String>> textByCase = new HashMap<>();
            for (Output output : outputs) {
                if (output == null || output.caseId() == null || output.arm() == null || output.text() == null
                        || textByCase.computeIfAbsent(output.caseId(), unused -> new HashMap<>())
                            .putIfAbsent(output.arm(), output.text()) != null)
                    throw new InvalidPacket("Missing or duplicate output");
            }
            Set<String> fixtureIds = new java.util.HashSet<>();
            for (ClassBCaseManifest.Case fixture : fixtures)
                if (fixture == null || !fixtureIds.add(fixture.fixtureId()))
                    throw new InvalidPacket("Duplicate fixture ID");
            if (!fixtureIds.equals(textByCase.keySet())) throw new InvalidPacket("Output and fixture sets differ");
            Map<ClassBCaseManifest.Workflow, List<ClassBCaseManifest.Case>> grouped = new LinkedHashMap<>();
            for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values())
                grouped.put(workflow, new ArrayList<>());
            fixtures.forEach(fixture -> grouped.get(fixture.workflow()).add(fixture));
            List<ClassBScoreFiles.BlindItem> manifest = new ArrayList<>();
            List<ClassBScoreAggregator.Key> key = new ArrayList<>();
            Map<Path, String> packetBytes = new LinkedHashMap<>();
            List<BlindLeakRules.Line> checkedLines = new ArrayList<>();
            List<PlacementSidecar.Group> sealedGroups = new ArrayList<>();
            int serial = 0;
            for (Map.Entry<ClassBCaseManifest.Workflow, List<ClassBCaseManifest.Case>> group : grouped.entrySet()) {
                List<ClassBCaseManifest.Case> cases = group.getValue();
                if (sealed && cases.isEmpty()) continue;
                cases.sort(java.util.Comparator.comparing(ClassBCaseManifest.Case::fixtureId));
                Random random = new Random(seed ^ groupKey.applyAsInt(group.getKey()));
                if (sealed) {
                    List<String> ids = cases.stream().map(ClassBCaseManifest.Case::fixtureId).toList();
                    sealedGroups.add(new PlacementSidecar.Group(group.getKey().name(), ids));
                    Map<String, ClassBCaseManifest.Case> byId = new HashMap<>();
                    cases.forEach(fixture -> byId.put(fixture.fixtureId(), fixture));
                    List<ClassBCaseManifest.Case> ordered = PlacementPlan.orderWithHash(ids, seed,
                            groupKey.applyAsInt(group.getKey())).stream().map(byId::get).toList();
                    cases.clear();
                    cases.addAll(ordered);
                } else Collections.shuffle(cases, random);
                List<String> lines = new ArrayList<>();
                for (ClassBCaseManifest.Case fixture : cases) {
                    Map<ClassBScoreAggregator.Arm, String> arms = textByCase.get(fixture.fixtureId());
                    if (arms.size() != ClassBScoreAggregator.Arm.values().length)
                        throw new InvalidPacket("Unpaired class-B output");
                    ClassBScoreAggregator.Arm first = (placement == null ? random.nextBoolean()
                            : placement.firstInA(group.getKey().name(), fixture.fixtureId()))
                            ? ClassBScoreAggregator.Arm.BASELINE : ClassBScoreAggregator.Arm.CANDIDATE;
                    ClassBScoreAggregator.Arm second = first == ClassBScoreAggregator.Arm.BASELINE
                            ? ClassBScoreAggregator.Arm.CANDIDATE : ClassBScoreAggregator.Arm.BASELINE;
                    List<Map<String, Object>> blindedOutputs = new ArrayList<>();
                    for (ClassBScoreAggregator.Arm arm : List.of(first, second)) {
                        String itemId = "blind-%05d".formatted(++serial);
                        manifest.add(new ClassBScoreFiles.BlindItem(itemId, fixture.workflow(), fixture.reserve()));
                        key.add(new ClassBScoreAggregator.Key(itemId, fixture.workflow(), fixture.fixtureId(),
                                arm, fixture.reserve()));
                        Map<String, Object> shown = new LinkedHashMap<>();
                        shown.put("itemId", itemId);
                        shown.put("placement", arm == first ? "A" : "B");
                        shown.put("output", arms.get(arm));
                        blindedOutputs.add(shown);
                    }
                    Map<String, Object> packet = new LinkedHashMap<>();
                    packet.put("fixture", scorerFixture(fixture));
                    packet.put("outputs", blindedOutputs);
                    String packetLine = JSON.writeValueAsString(packet);
                    lines.add(packetLine);
                    checkedLines.add(new BlindLeakRules.Line(group.getKey().name() + ".jsonl", lines.size(),
                            fixture.fixtureId(), first.name(), second.name(), packetLine));
                }
                String body = String.join(NEWLINE, lines) + (lines.isEmpty() ? "" : NEWLINE);
                packetBytes.put(packetDirectory.resolve(group.getKey().name() + ".jsonl"), body);
            }
            List<BlindLeakRules.ReportHit> preHits = BlindLeakRules.scanLines(checkedLines);
            if (!preHits.isEmpty()) throw new LeakAbort("Packet would reveal an arm, model or token count",
                    preHits, BlindLeakRules.writeReport(armKeyPath, packetDirectory,
                            PlacementSidecar.CLASS_B, exportId, preHits));
            List<String> keyLines = new ArrayList<>();
            for (ClassBScoreAggregator.Key item : key) keyLines.add(JSON.writeValueAsString(item));
            if (sealed) {
                createTrackedDirectories(packetDirectory, created);
                createTrackedDirectories(armKeyPath.getParent(), created);
            } else {
                Files.createDirectories(packetDirectory);
                Files.createDirectories(armKeyPath.getParent());
            }
            if (sealed) {
                List<Path> targets = new ArrayList<>(packetBytes.keySet());
                targets.add(armKeyPath);
                if (writeExclusionsArtifact) {
                    Path exclusionsPath = armKeyPath.resolveSibling(armKeyPath.getFileName() + EXCLUSIONS_SUFFIX);
                    targets.add(exclusionsPath);
                    targets.add(IntegritySupport.detached(exclusionsPath));
                }
                for (Path target : targets)
                    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new InvalidPlacementSeal();
            }
            List<BlindLeakRules.ReportHit> postHits = new ArrayList<>();
            for (Map.Entry<Path, String> packet : packetBytes.entrySet()) {
                if (sealed) {
                    created.add(packet.getKey());
                    Files.writeString(packet.getKey(), packet.getValue(), StandardOpenOption.CREATE_NEW);
                } else Files.writeString(packet.getKey(), packet.getValue());
                String written = Files.readString(packet.getKey());
                List<String> writtenLines = written.isEmpty() ? List.of() : written.lines().toList();
                List<BlindLeakRules.Line> rescanned = new ArrayList<>();
                List<BlindLeakRules.Line> original = checkedLines.stream()
                        .filter(line -> line.packetFile().equals(packet.getKey().getFileName().toString())).toList();
                for (int i = 0; i < writtenLines.size(); i++) {
                    BlindLeakRules.Line source = i < original.size() ? original.get(i) : null;
                    rescanned.add(new BlindLeakRules.Line(packet.getKey().getFileName().toString(), i + 1,
                            source == null ? null : source.caseId(), source == null ? null : source.firstArm(),
                            source == null ? null : source.secondArm(), writtenLines.get(i)));
                }
                postHits.addAll(BlindLeakRules.scanLines(rescanned));
            }
            if (!postHits.isEmpty()) throw new LeakAbort("Written packet contains private arm metadata",
                    postHits, BlindLeakRules.writeReport(armKeyPath, packetDirectory,
                            PlacementSidecar.CLASS_B, exportId, postHits));
            if (sealed) created.add(armKeyPath);
            Files.writeString(armKeyPath, String.join(NEWLINE, keyLines) + (keyLines.isEmpty() ? "" : NEWLINE),
                    sealed ? StandardOpenOption.CREATE_NEW : StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, sealed ? StandardOpenOption.WRITE : StandardOpenOption.TRUNCATE_EXISTING);
            Path exclusionsPath = null;
            String exclusionsSha256 = null;
            if (sealed) {
                if (writeExclusionsArtifact) {
                    exclusionsPath = armKeyPath.resolveSibling(armKeyPath.getFileName() + EXCLUSIONS_SUFFIX);
                    List<String> lines = new ArrayList<>();
                    for (PlacementSidecar.Excluded row : excluded) {
                        ObjectNode artifactRow = IntegritySupport.JSON.createObjectNode();
                        artifactRow.put("caseId", row.caseId()).put("reason", row.reason());
                        var arms = artifactRow.putArray("arms");
                        new TreeSet<>(excludedArmsOrNull.get(row.caseId())).forEach(arms::add);
                        lines.add(IntegritySupport.JSON.writeValueAsString(artifactRow));
                    }
                    created.add(exclusionsPath);
                    Files.writeString(exclusionsPath, lines.isEmpty() ? "" : String.join(NEWLINE, lines) + NEWLINE,
                            StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                    exclusionsSha256 = FreezeRecord.sha256(exclusionsPath);
                    Path detached = IntegritySupport.detached(exclusionsPath);
                    created.add(detached);
                    Files.writeString(detached, exclusionsSha256 + NEWLINE,
                            StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                }
                Path sidecar = PlacementSidecar.beside(armKeyPath);
                created.add(sidecar);
                PlacementSidecar.write(sidecar, new PlacementSidecar.Reveal(PlacementSidecar.SCHEMA_VERSION,
                        PlacementSidecar.CLASS_B, exportId, secret.commitment(), secret,
                        System.getProperty("java.version"), "BASELINE", "CANDIDATE",
                        sealedGroups.stream().sorted(java.util.Comparator.comparing(PlacementSidecar.Group::groupKey))
                                .toList(), excluded, freezeSha256OrNull), writer);
            }
            return new SealedResult(new Export(List.copyOf(manifest), List.copyOf(key)),
                    exclusionsPath, exclusionsSha256);
        } catch (IOException | IllegalArgumentException ex) {
            if (ex instanceof InvalidPacket invalid) throw invalid;
            if (sealed) { rollback(created); throw new InvalidPlacementSeal(); }
            throw new InvalidPacket("Cannot export class-B packet", ex);
        } catch (RuntimeException exception) {
            if (exception instanceof InvalidPacket invalid) {
                if (sealed) rollback(created);
                throw invalid;
            }
            if (sealed) { rollback(created); throw new InvalidPlacementSeal(); }
            throw exception;
        }
    }

    static ObjectNode blindedFixture(ClassBCaseManifest.Case fixture) {
        ObjectNode node = JSON.valueToTree(fixture);
        node.remove("fixtureId");
        return node;
    }

    static ObjectNode scorerFixture(ClassBCaseManifest.Case fixture) {
        if (fixture == null || fixture.workflow() == null)
            throw new InvalidScorerFixture("Class-B scorer fixture has no workflow allowlist");
        ObjectNode source = JSON.valueToTree(fixture);
        ObjectNode shown = JSON.createObjectNode();
        shown.set("workflow", source.get("workflow"));
        shown.set("reserve", source.get("reserve"));
        List<String> fields = switch (fixture.workflow()) {
            case STUDY_TIP -> List.of("incorrectQuestions");
            case COLLECTION_COMPANION -> List.of("companionContext", "requestedSections");
            case ASK_COMPANION -> List.of("companion", "priorTurns", "question");
            case INTERVIEW_CRITIQUE -> List.of("interviewQuestion", "selectedChoiceIndex");
        };
        for (String field : fields) {
            JsonNode value = source.get(field);
            if (value == null || value.isNull())
                throw new InvalidScorerFixture("Class-B scorer fixture missing " + field
                        + " for " + fixture.workflow());
            shown.set(field, value.deepCopy());
        }
        shown.elements().forEachRemaining(ClassBBlindPacketExport::stripScorerMetadata);
        return shown;
    }

    private static void stripScorerMetadata(JsonNode node) {
        if (node.isObject()) {
            ObjectNode object = (ObjectNode) node;
            object.remove(PacketMetadataScan.B_NESTED_METADATA_NAMES);
            object.elements().forEachRemaining(ClassBBlindPacketExport::stripScorerMetadata);
        } else if (node.isArray()) node.elements().forEachRemaining(ClassBBlindPacketExport::stripScorerMetadata);
    }

    private static void rollback(List<Path> created) {
        for (int i = created.size() - 1; i >= 0; i--) {
            try { Files.deleteIfExists(created.get(i)); }
            catch (IOException ignored) { /* Preserve the original failure. */ }
        }
    }
    private static void createTrackedDirectories(Path path, List<Path> created) throws IOException {
        List<Path> missing = new ArrayList<>();
        for (Path current = path; current != null && !Files.exists(current, LinkOption.NOFOLLOW_LINKS);
             current = current.getParent()) missing.add(current);
        for (int i = missing.size() - 1; i >= 0; i--) {
            Path directory = missing.get(i);
            Files.createDirectory(directory);
            created.add(directory);
        }
    }

    static void guarded(Path path, Path repo) {
        Path absolute = path.toAbsolutePath().normalize();
        if (absolute.startsWith(repo.resolve(ClassBCaseManifest.PRIVATE_PATH)))
            throw new InvalidPacket(PRIVATE_DIRECTORY);
        LlmModelBenchmark.Config.rejectInsideRepoForTest(path, repo);
        try {
            Path ancestor = absolute;
            while (!Files.exists(ancestor)) ancestor = ancestor.getParent();
            Path resolved = ancestor.toRealPath().resolve(ancestor.relativize(absolute));
            if (resolved.startsWith(repo.resolve(ClassBCaseManifest.PRIVATE_PATH)))
                throw new InvalidPacket(PRIVATE_DIRECTORY);
        } catch (IOException ex) {
            throw new InvalidPacket("Cannot validate export path", ex);
        }
    }
}
