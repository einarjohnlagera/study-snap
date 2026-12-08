package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Brief 5g-2a: the audit gate. After the arm keys are opened through the logged gate, it runs both
 * blind-packet audits for every sealed export, recomputes the frozen case map from the pinned
 * manifests, and writes the reports plus a canonical summary bound to the exact freeze and the actual
 * packet and seal bytes, in one all-or-nothing write set. It never opens a key and never reads one:
 * every export arrives with an already-opened key handle.
 *
 * <p>Honest limits. (1) The opened key handle exposes no key hash, so the key is tied to its seal only
 * through the placement reveal and commitment checks made here and, at FRB, through the access-log
 * key digest; the key digest and the sidecar digest recorded in the summary are copied from the seal
 * and are not recomputable here. (2) This class CANNOT verify a zero-pair declaration or a reserve
 * decision record: the zero-pair verifier needs the FRB evidence bundle, which is assembled inside the
 * FRB operator AFTER these audits, and its verified handles are plain records any caller can build. The
 * checks made here on a declaration are key-free pre-checks (rule shape, digest, no sealed artefact
 * beside it); a skipped audit of a declared zero-pair export is justified ONLY once the later FRB
 * provenance step has checked the summary's zero-pair map, record digest, seal digests, freeze digest and
 * manifest role digests against the provenance it re-derives from the receipts, in both directions. (3)
 * Placement and feature flags are report-only statistics at the predeclared, uncalibrated alpha of
 * 1/100 and never change a verdict; every integrity failure blocks. (4) The summary records WHAT was
 * audited and binds it to the freeze and to the exported material; it cannot prove the audits ran before
 * the evaluation was read, and a forged summary together with forged reports is caught only by the
 * owner-recorded summary digest. (5) The freeze file is loaded here and again for each export by the
 * placement audit; three digest checks bound the span, and a swap restored between reads stays
 * undetected. (6) The forbidden-word scan of the packets matches whole words, case-sensitively, from
 * the freeze's arm names and arm strings; it is defence in depth, not a proof of blindness. (7) Sol is not
 * part of this evaluation: the inventory refuses a freeze that declares it.
 *
 * <p>Retention (owner ruling D3): the placement secret file and the placement sidecar need equivalent
 * confidentiality protection and one retention lifecycle; this class reads neither and enforces nothing.
 */
final class EvaluationAudits {
    static final String SUMMARY_FILE = "evaluation-audits.summary.json";
    static final String NO_RECORD = "NONE_ZERO_PAIR_CLASS_B_PRIMARY";
    static final String PLACEMENT_REPORT_SUFFIX = ".placement-audit.json";
    static final String FEATURE_REPORT_SUFFIX = ".feature-audit.json";
    static final String ALPHA_TEXT = "1/100";
    static final int SCHEMA = 1;
    static final List<String> LIMITATIONS = List.of(
            "Placement and feature flags are report-only statistics at an uncalibrated alpha and never change a verdict",
            "A skipped zero-pair audit is justified only once the FRB provenance check matches this summary in both directions",
            "The summary binds the audits to the freeze and the exported material and cannot prove they ran before the evaluation was read",
            "The opened key is tied to its seal only through the reveal and commitment checks");

    private static final String CLASS_A_PREFIX = "CLASS_A:";
    private static final String LUNA = "LUNA";
    private static final String MINI = "BASELINE_MINI";
    private static final String PAID = "BASELINE_41";
    private static final String CANDIDATE = "CANDIDATE";
    private static final String ZERO_PAIR_SUFFIX = ".exclusions.jsonl";
    private static final String PRIMARY = "PRIMARY";
    private static final String RESERVE = "RESERVE";
    private static final String OVERALL_SUFFIX = "_OVERALL";
    private static final String SHA_SUFFIX = ".sha256";
    private static final String BLOCKED = "Evaluation audits blocked by ";
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");
    private static final List<String> ROLES = List.of(FreezeInventory.ROLE_CLASS_A_PRIMARY,
            FreezeInventory.ROLE_CLASS_A_RESERVE, FreezeInventory.ROLE_CLASS_B_PRIMARY,
            FreezeInventory.ROLE_CLASS_B_RESERVE, FreezeInventory.ROLE_SPOT_PLAN);
    private static final Rational ALPHA = Rational.of(1, 100);

    private EvaluationAudits() {}

    static final class InvalidEvaluationAudits extends RuntimeException {
        InvalidEvaluationAudits(String message) { super(message); }
        InvalidEvaluationAudits(String message, Throwable cause) { super(message, cause); }
    }

    /** One sealed export with its already-opened key; the candidate arm is derived here, never supplied. */
    record ExportAudit(String exportId, Path packets, Path seal, ArmKeyAccess.OpenedKey opened) {}

    /** Everything recorded for one audited export; nothing here is a path, a timestamp or a secret. */
    record ExportEntry(String exportId, String kind, String placementCommitmentSha256, String sealSha256,
                       String armKeySha256, String placementSidecarSha256, String packetSetSha256,
                       String frozenMapSha256, String placementReportSha256, String featureReportSha256,
                       String seedCheck, String commitmentAnchor, List<String> placementFlags,
                       List<String> featureFlags) {}

    /**
     * The canonical summary. {@code sha256} is the digest of {@link #render} and is NOT part of the rendered
     * bytes. {@code forbiddenWords} is the scan's word set (the arm names and arm strings of the freeze).
     */
    record Summary(int schema, String alpha, String freezeSha256, String inventorySha256, String parametersSha256,
                   SortedMap<String, String> manifestSha256s, List<String> forbiddenWords,
                   SortedMap<String, String> zeroPair, String reserveDecisionRecordSha256,
                   List<String> drawnWorkflows, SortedMap<String, ExportEntry> exports,
                   List<String> limitations, String sha256) {}

    /** The audit calls, behind a seam so a test can change the world between audits and the write. */
    interface Audits {
        PlacementAudit.Report placement(Path packets, Path seal, String candidateArm, ArmKeyAccess.OpenedKey opened,
                                        Rational alpha, String exportId, Map<String, Set<String>> frozen,
                                        Path freezeFile);
        PacketFeatureAudit.Report features(Path packets, Path seal, String candidateArm,
                                           ArmKeyAccess.OpenedKey opened, Rational alpha);
        void scan(Path packets, Set<String> words);
    }

    /** The write of one file of the output set, behind a seam so a test can fail the set part way. */
    @FunctionalInterface
    interface FileWriter { void write(Path file, byte[] bytes) throws IOException; }

    static final Audits REAL_AUDITS = new Audits() {
        @Override public PlacementAudit.Report placement(Path packets, Path seal, String candidateArm,
                ArmKeyAccess.OpenedKey opened, Rational alpha, String exportId,
                Map<String, Set<String>> frozen, Path freezeFile) {
            return PlacementAudit.run(packets, seal, candidateArm, opened, alpha, exportId, frozen, freezeFile);
        }
        @Override public PacketFeatureAudit.Report features(Path packets, Path seal, String candidateArm,
                ArmKeyAccess.OpenedKey opened, Rational alpha) {
            return PacketFeatureAudit.run(packets, seal, candidateArm, opened, alpha);
        }
        @Override public void scan(Path packets, Set<String> words) { PacketMetadataScan.scan(packets, words); }
    };

    static final FileWriter CREATE_NEW_WRITER = (file, bytes) ->
            Files.write(file, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);

    /**
     * Runs the gate. Order, each step failing closed before the next: (1) the predeclared alpha (the audits
     * then always receive the constant 1/100: {@code Rational} does not normalise and alpha is serialised into
     * the feature report); (2) the freeze digest recorded by the verified inventory; (3) the freeze load and
     * the digest again; (4) the output directory (it must not exist; its parent must be outside the working
     * tree); (5) the manifest pins and the frozen case maps; (6) completeness, the zero-pair pre-checks and the
     * reserve decision record; (7) per export the seal and reveal checks, then the freeze-bound placement
     * audit, the feature audit and the forbidden-word scan; (8) the freeze digest once more; (9) every file is
     * rendered in memory and then written, all or nothing. Every runtime or I/O failure from step 1 on is
     * wrapped in {@link InvalidEvaluationAudits} with the cause, and nothing is written.
     *
     * @param manifests the five roles of {@code FreezeInventory.verify}, each a regular file whose digest
     *                  equals the freeze pin under its absolute path
     */
    static Summary run(List<ExportAudit> exports, Set<String> existingExportIds,
                       List<ZeroPairExports.Declaration> zeroPairDeclarations,
                       Path reserveDecisionRecordFileOrNull, FreezeInventory.Verified inventory,
                       Path freezeFile, Map<String, Path> manifests, Path outputDirectory,
                       Rational alpha, Path repoRoot) {
        return run(exports, existingExportIds, zeroPairDeclarations, reserveDecisionRecordFileOrNull, inventory,
                freezeFile, manifests, outputDirectory, alpha, repoRoot, REAL_AUDITS, CREATE_NEW_WRITER);
    }

    /** Package-private seam entry: the same gate with replaceable audit calls and file writer. */
    static Summary run(List<ExportAudit> exports, Set<String> existingExportIds,
                       List<ZeroPairExports.Declaration> zeroPairDeclarations,
                       Path reserveDecisionRecordFileOrNull, FreezeInventory.Verified inventory,
                       Path freezeFile, Map<String, Path> manifests, Path outputDirectory,
                       Rational alpha, Path repoRoot, Audits audits, FileWriter writer) {
        if (exports == null || existingExportIds == null || zeroPairDeclarations == null || inventory == null
                || freezeFile == null || manifests == null || outputDirectory == null || alpha == null
                || repoRoot == null || audits == null || writer == null)
            throw new InvalidEvaluationAudits("Every input of the audit gate is required");
        try {
            return gate(exports, existingExportIds, zeroPairDeclarations, reserveDecisionRecordFileOrNull,
                    inventory, freezeFile, manifests, outputDirectory, alpha, repoRoot, audits, writer);
        } catch (InvalidEvaluationAudits exception) {
            throw exception;
        } catch (RuntimeException | IOException exception) {
            throw new InvalidEvaluationAudits(BLOCKED + exception.getClass().getSimpleName(), exception);
        }
    }

    /** The blocking rule: only a verified placement against the freeze anchor passes (flags never block). */
    static void requireVerifiedPlacement(PlacementAudit.Report report) {
        if (report == null || !"VERIFIED".equals(report.seedCheck()) || !"FREEZE".equals(report.commitmentAnchor()))
            throw new InvalidEvaluationAudits("Placement audit is not verified against the freeze");
    }

    private static Summary gate(List<ExportAudit> exports, Set<String> existingExportIds,
                                List<ZeroPairExports.Declaration> declarations, Path recordFile,
                                FreezeInventory.Verified inventory, Path freezeFile, Map<String, Path> manifests,
                                Path outputDirectory, Rational alpha, Path repoRoot, Audits audits,
                                FileWriter writer) throws IOException {
        FreezeInventory.requirePredeclaredAlpha(alpha);
        FreezeInventory.requireFreezeUnchanged(freezeFile, inventory.freezeSha256());
        FreezeRecord freeze = FreezeRecord.load(freezeFile);
        FreezeInventory.requireFreezeUnchanged(freezeFile, inventory.freezeSha256());
        Path output = requireOutput(outputDirectory, repoRoot);
        SortedMap<String, String> roleDigests = new TreeMap<>();
        Map<String, ResultsPipeline.FrozenCase> primary = new LinkedHashMap<>();
        Map<String, ResultsPipeline.FrozenCase> reserve = new LinkedHashMap<>();
        requireManifests(freeze, manifests, roleDigests, primary, reserve);
        SortedMap<String, ExportAudit> byId = new TreeMap<>();
        Map<String, ArmKeySeal.Seal> seals = new TreeMap<>();
        for (ExportAudit export : exports) {
            if (export == null || export.exportId() == null || export.packets() == null || export.seal() == null
                    || export.opened() == null || byId.put(export.exportId(), export) != null)
                throw new InvalidEvaluationAudits("Export audit input is incomplete or duplicated");
            seals.put(export.exportId(), ArmKeySeal.load(export.seal()));
        }
        SortedMap<String, String> zeroPair = requireZeroPair(declarations, byId.keySet(), existingExportIds,
                seals, inventory);
        Set<String> drawn = new TreeSet<>();
        String recordDigest = requireDecisionRecord(recordFile, zeroPair, byId.keySet(), inventory, drawn);
        Set<String> words = forbiddenWords(freeze);
        SortedMap<String, ExportEntry> entries = new TreeMap<>();
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (ExportAudit export : byId.values()) {
            String id = export.exportId();
            Map<String, Set<String>> frozen = frozenFor(id, primary, reserve, inventory, freeze);
            ExportEntry entry = auditExport(export, seals.get(id), freeze, freezeFile, frozen, words, audits, files);
            entries.put(id, entry);
        }
        FreezeInventory.requireFreezeUnchanged(freezeFile, inventory.freezeSha256());
        Summary draft = new Summary(SCHEMA, ALPHA_TEXT, inventory.freezeSha256(), inventory.inventorySha256(),
                inventory.parametersSha256(), roleDigests, List.copyOf(words), zeroPair, recordDigest,
                List.copyOf(drawn), entries, LIMITATIONS, "0".repeat(64));
        String sha = FreezeRecord.sha256(render(draft).getBytes(StandardCharsets.UTF_8));
        Summary summary = new Summary(draft.schema(), draft.alpha(), draft.freezeSha256(), draft.inventorySha256(),
                draft.parametersSha256(), draft.manifestSha256s(), draft.forbiddenWords(), draft.zeroPair(),
                draft.reserveDecisionRecordSha256(), draft.drawnWorkflows(), draft.exports(),
                draft.limitations(), sha);
        byte[] summaryBytes = render(summary).getBytes(StandardCharsets.UTF_8);
        files.put(SUMMARY_FILE, summaryBytes);
        files.put(SUMMARY_FILE + SHA_SUFFIX, digestLine(summaryBytes));
        writeAll(output, files, writer);
        return summary;
    }

    private static Path requireOutput(Path outputDirectory, Path repoRoot) throws IOException {
        Path output = outputDirectory.toAbsolutePath();
        for (Path segment : output)
            if ("..".equals(segment.toString())) throw new InvalidEvaluationAudits("Parent traversal refused");
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS))
            throw new InvalidEvaluationAudits("Output directory must not exist");
        Path parent = output.getParent();
        if (parent == null || !Files.isDirectory(parent))
            throw new InvalidEvaluationAudits("Output directory needs an existing parent");
        if (parent.toRealPath().startsWith(repoRoot.toRealPath()))
            throw new InvalidEvaluationAudits("Output directory must be outside the working tree");
        return output;
    }

    private static void requireManifests(FreezeRecord freeze, Map<String, Path> manifests,
                                         Map<String, String> roleDigests,
                                         Map<String, ResultsPipeline.FrozenCase> primary,
                                         Map<String, ResultsPipeline.FrozenCase> reserve) throws IOException {
        for (String role : ROLES) {
            Path file = manifests.get(role);
            if (file == null || !Files.isRegularFile(file))
                throw new InvalidEvaluationAudits("Manifest role missing or not a file: " + role);
            String digest = FreezeRecord.sha256(file);
            if (!digest.equals(freeze.manifests().get(file.toAbsolutePath().toString())))
                throw new InvalidEvaluationAudits("Manifest is not pinned by the freeze or its digest differs: " + role);
            roleDigests.put(role, digest);
        }
        primary.putAll(ResultsPipeline.loadCases(manifests, freeze));
        reserve.putAll(ResultsPipeline.loadReserveCases(manifests, freeze));
    }

    /** Completeness over sealed ids S, declared zero-pair ids Z and the derived sets; see the rule list. */
    private static SortedMap<String, String> requireZeroPair(List<ZeroPairExports.Declaration> declarations,
            Set<String> sealedIds, Set<String> existingExportIds, Map<String, ArmKeySeal.Seal> seals,
            FreezeInventory.Verified inventory) throws IOException {
        if (!sealedIds.equals(existingExportIds))
            throw new InvalidEvaluationAudits("The supplied exports differ from the declared existing export ids");
        SortedMap<String, String> zeroPair = new TreeMap<>();
        Set<String> declaredIds = new TreeSet<>();
        for (ZeroPairExports.Declaration declaration : declarations) {
            if (declaration == null || declaration.exportId() == null || declaration.exclusionsFile() == null
                    || declaration.expectedExclusionsSha256() == null || !declaredIds.add(declaration.exportId()))
                throw new InvalidEvaluationAudits("Zero-pair declaration is incomplete or duplicated");
            if (declaration.exportId().startsWith(FreezeInventory.CLASS_B_RESERVE_PREFIX))
                throw new InvalidEvaluationAudits("A class-B reserve export cannot be declared zero-pair");
            zeroPair.put(declaration.exportId(), declaration.expectedExclusionsSha256());
        }
        Set<String> all = new TreeSet<>(inventory.exportIds());
        Set<String> nonReserve = new TreeSet<>(inventory.nonReserveExportIds());
        if (!nonReserve.containsAll(declaredIds))
            throw new InvalidEvaluationAudits("A zero-pair declaration names an id outside the non-reserve derived set");
        for (String id : declaredIds)
            if (sealedIds.contains(id)) throw new InvalidEvaluationAudits("An export is both sealed and declared zero-pair");
        Set<String> covered = new TreeSet<>(sealedIds);
        covered.addAll(declaredIds);
        if (!all.containsAll(covered))
            throw new InvalidEvaluationAudits("An export lies outside the derived export-id set");
        if (!covered.containsAll(nonReserve))
            throw new InvalidEvaluationAudits("A derived non-reserve export is neither sealed nor declared zero-pair");
        for (ZeroPairExports.Declaration declaration : declarations) requireDeclaration(declaration, seals);
        return zeroPair;
    }

    /** Key-free pre-checks only; the authoritative verification is the FRB provenance re-selection. */
    private static void requireDeclaration(ZeroPairExports.Declaration declaration,
            Map<String, ArmKeySeal.Seal> seals) throws IOException {
        String id = declaration.exportId();
        for (ArmKeySeal.Seal seal : seals.values())
            if (id.equals(seal.placementExportId()))
                throw new InvalidEvaluationAudits("A supplied seal names a declared zero-pair export");
        String digest = declaration.expectedExclusionsSha256();
        if (!DIGEST.matcher(digest).matches() || !digest.equals(FreezeRecord.sha256(declaration.exclusionsFile())))
            throw new InvalidEvaluationAudits("Zero-pair exclusions digest differs from the declared digest");
        String name = declaration.exclusionsFile().getFileName().toString();
        if (!name.endsWith(ZERO_PAIR_SUFFIX) || name.length() == ZERO_PAIR_SUFFIX.length())
            throw new InvalidEvaluationAudits("Zero-pair exclusions file name is not an exclusions file name");
        Path armFile = declaration.exclusionsFile()
                .resolveSibling(name.substring(0, name.length() - ZERO_PAIR_SUFFIX.length()));
        if (Files.exists(armFile, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(PlacementSidecar.beside(armFile), LinkOption.NOFOLLOW_LINKS)
                || Files.exists(BlindLeakRules.reportPath(armFile), LinkOption.NOFOLLOW_LINKS))
            throw new InvalidEvaluationAudits("A sealed-export artefact exists beside the zero-pair exclusions file");
    }

    private static String requireDecisionRecord(Path recordFile, Map<String, String> zeroPair, Set<String> sealedIds,
            FreezeInventory.Verified inventory, Set<String> drawn) throws IOException {
        Set<String> reserveIds = new TreeSet<>(inventory.reserveExportIds());
        if (zeroPair.containsKey(FreezeInventory.CLASS_B_PRIMARY_ID)) {
            if (recordFile != null)
                throw new InvalidEvaluationAudits("A zero-pair class-B primary leaves no decision record to supply");
            if (sealedIds.stream().anyMatch(reserveIds::contains))
                throw new InvalidEvaluationAudits("A reserve export cannot exist beside a zero-pair class-B primary");
            return NO_RECORD;
        }
        if (recordFile == null) throw new InvalidEvaluationAudits("The reserve decision record is required");
        ReserveDecisionRecord record = ReserveDecisionRecord.load(recordFile);
        Map<String, Boolean> decisions = record.reserveDrawnByWorkflow();
        if (!decisions.keySet().equals(new TreeSet<>(inventory.classBWorkflows())))
            throw new InvalidEvaluationAudits("The decision record workflows differ from the frozen class-B workflows");
        Set<String> drawnIds = new TreeSet<>();
        decisions.forEach((workflow, isDrawn) -> {
            if (Boolean.TRUE.equals(isDrawn)) {
                drawn.add(workflow);
                drawnIds.add(FreezeInventory.CLASS_B_RESERVE_PREFIX + workflow);
            }
        });
        Set<String> sealedReserves = new TreeSet<>(sealedIds);
        sealedReserves.retainAll(reserveIds);
        if (!sealedReserves.equals(drawnIds))
            throw new InvalidEvaluationAudits("The sealed reserve exports differ from the drawn reserves");
        return IntegritySupport.detachedHash(recordFile);
    }

    /** Every arm name and every arm string of the freeze; a short one is refused, never dropped. */
    private static Set<String> forbiddenWords(FreezeRecord freeze) {
        Set<String> words = new TreeSet<>();
        freeze.arms().forEach((name, arm) -> {
            words.add(name);
            words.add(arm.model());
        });
        for (String word : words)
            if (word == null || word.length() < 4)
                throw new InvalidEvaluationAudits("Every arm name and arm string needs at least four characters");
        return words;
    }

    /** The frozen case ids per packet stem, from the pinned manifests only (never the reveal). */
    static Map<String, Set<String>> frozenFor(String exportId, Map<String, ResultsPipeline.FrozenCase> primary,
            Map<String, ResultsPipeline.FrozenCase> reserve, FreezeInventory.Verified inventory,
            FreezeRecord freeze) {
        Set<String> classB = new TreeSet<>(inventory.classBWorkflows());
        Map<String, Set<String>> frozen = new TreeMap<>();
        if (exportId.startsWith(CLASS_A_PREFIX)) {
            String baseline = exportId.substring(CLASS_A_PREFIX.length(), exportId.length() - LUNA.length() - 1);
            primary.forEach((id, row) -> {
                if (classB.contains(row.workflow())) return;
                if (OperationalCostReview.usesPaidBaseline(freeze, row.workflow()) != PAID.equals(baseline)) return;
                frozen.computeIfAbsent(row.workflow() + (row.subgroup() == null ? "" : "_" + row.subgroup()),
                        key -> new TreeSet<>()).add(id);
            });
        } else if (FreezeInventory.CLASS_B_PRIMARY_ID.equals(exportId)) {
            primary.forEach((id, row) -> {
                if (classB.contains(row.workflow())) frozen.computeIfAbsent(row.workflow(), key -> new TreeSet<>()).add(id);
            });
        } else {
            String workflow = exportId.substring(FreezeInventory.CLASS_B_RESERVE_PREFIX.length());
            reserve.forEach((id, row) -> {
                if (workflow.equals(row.workflow())) frozen.computeIfAbsent(workflow, key -> new TreeSet<>()).add(id);
            });
        }
        return frozen;
    }

    private static ExportEntry auditExport(ExportAudit export, ArmKeySeal.Seal seal, FreezeRecord freeze,
            Path freezeFile, Map<String, Set<String>> frozen, Set<String> words, Audits audits,
            Map<String, byte[]> files)
            throws IOException {
        String id = export.exportId();
        String commitment = freeze.placementCommitments().get(id);
        boolean classA = id.startsWith(CLASS_A_PREFIX);
        String candidateArm = classA ? LUNA : CANDIDATE;
        requireReveal(id, commitment, seal, export.opened(), classA);
        ArmKeySeal.verifyPackets(export.packets(), seal);
        StringBuilder packetSet = new StringBuilder();
        for (ArmKeySeal.PacketFile packet : seal.packetFiles())
            packetSet.append(packet.name()).append(':').append(packet.sha256()).append('\n');
        String frozenMapSha256 = FreezeRecord.sha256(IntegritySupport.JSON
                .writeValueAsString(new TreeMap<>(frozen)).getBytes(StandardCharsets.UTF_8));
        PlacementAudit.Report placement = audits.placement(export.packets(), export.seal(), candidateArm,
                export.opened(), ALPHA, id, frozen, freezeFile);
        requireVerifiedPlacement(placement);
        PacketFeatureAudit.Report features = audits.features(export.packets(), export.seal(), candidateArm,
                export.opened(), ALPHA);
        audits.scan(export.packets(), words);
        byte[] placementBytes = IntegritySupport.JSON.writeValueAsBytes(placement);
        byte[] featureBytes = IntegritySupport.JSON.writeValueAsBytes(features);
        String stem = id.replace(':', '-');
        String placementName = stem + PLACEMENT_REPORT_SUFFIX;
        String featureName = stem + FEATURE_REPORT_SUFFIX;
        files.put(placementName, placementBytes);
        files.put(placementName + SHA_SUFFIX, digestLine(placementBytes));
        files.put(featureName, featureBytes);
        files.put(featureName + SHA_SUFFIX, digestLine(featureBytes));
        return new ExportEntry(id, classA ? PlacementSidecar.CLASS_A : PlacementSidecar.CLASS_B, commitment,
                IntegritySupport.detachedHash(export.seal()), seal.armKeySha256(), seal.placementSidecarSha256(),
                FreezeRecord.sha256(packetSet.toString().getBytes(StandardCharsets.UTF_8)), frozenMapSha256,
                FreezeRecord.sha256(placementBytes), FreezeRecord.sha256(featureBytes), placement.seedCheck(),
                placement.commitmentAnchor(), placementFlags(placement), featureFlags(features));
    }

    /** Rule (g): the seal and the opened reveal must both name this export and its frozen commitment. */
    private static void requireReveal(String id, String commitment, ArmKeySeal.Seal seal,
            ArmKeyAccess.OpenedKey opened, boolean classA) {
        if (commitment == null || !id.equals(seal.placementExportId())
                || !commitment.equals(seal.placementCommitmentSha256()))
            throw new InvalidEvaluationAudits("The seal does not carry this export's frozen placement commitment");
        PlacementSidecar.Reveal reveal = opened.placement();
        if (reveal == null || !id.equals(reveal.exportId()) || !commitment.equals(reveal.commitment()))
            throw new InvalidEvaluationAudits("The opened key does not carry this export's frozen placement commitment");
        if (classA) {
            String baseline = id.substring(CLASS_A_PREFIX.length(), id.length() - LUNA.length() - 1);
            if (!PlacementSidecar.CLASS_A.equals(reveal.kind()) || !(MINI.equals(baseline) || PAID.equals(baseline))
                    || !(CLASS_A_PREFIX + baseline + "-" + LUNA).equals(id)
                    || !baseline.equals(reveal.firstArm()) || !LUNA.equals(reveal.secondArm()))
                throw new InvalidEvaluationAudits("The opened reveal's arms differ from the export id");
        } else if (!PlacementSidecar.CLASS_B.equals(reveal.kind()))
            throw new InvalidEvaluationAudits("The opened reveal's kind differs from the export id");
    }

    private static byte[] digestLine(byte[] bytes) {
        return (FreezeRecord.sha256(bytes) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static List<String> placementFlags(PlacementAudit.Report report) {
        List<String> flags = new ArrayList<>();
        report.workflows().forEach((stem, row) -> { if (row.flagged()) flags.add(PRIMARY + ":" + stem); });
        if (report.overall().flagged()) flags.add(PRIMARY + OVERALL_SUFFIX);
        report.reserveWorkflows().forEach((stem, row) -> { if (row.flagged()) flags.add(RESERVE + ":" + stem); });
        if (report.reserveOverall().flagged()) flags.add(RESERVE + OVERALL_SUFFIX);
        Collections.sort(flags);
        return List.copyOf(flags);
    }

    private static List<String> featureFlags(PacketFeatureAudit.Report report) {
        List<String> flags = new ArrayList<>();
        report.workflows().forEach((stem, features) -> features.forEach((name, feature) -> {
            if (feature.flagged()) flags.add(PRIMARY + ":" + stem + ":" + name);
        }));
        report.overall().forEach((name, feature) -> {
            if (feature.flagged()) flags.add(PRIMARY + OVERALL_SUFFIX + ":" + name);
        });
        report.reserveWorkflows().forEach((stem, features) -> features.forEach((name, feature) -> {
            if (feature.flagged()) flags.add(RESERVE + ":" + stem + ":" + name);
        }));
        report.reserveOverall().forEach((name, feature) -> {
            if (feature.flagged()) flags.add(RESERVE + OVERALL_SUFFIX + ":" + name);
        });
        Collections.sort(flags);
        return List.copyOf(flags);
    }

    /** Canonical compact JSON: fixed key order, sorted collections, no timestamps, no trailing newline. */
    static String render(Summary summary) {
        if (summary == null) throw new InvalidEvaluationAudits("Summary required");
        try {
            ObjectNode root = IntegritySupport.JSON.createObjectNode();
            root.put("schema", summary.schema()).put("alpha", summary.alpha())
                    .put("freezeSha256", summary.freezeSha256()).put("inventorySha256", summary.inventorySha256())
                    .put("parametersSha256", summary.parametersSha256());
            ObjectNode roles = root.putObject("manifestSha256s");
            new TreeMap<>(summary.manifestSha256s()).forEach(roles::put);
            strings(root.putArray("forbiddenWords"), summary.forbiddenWords());
            ObjectNode zero = root.putObject("zeroPair");
            new TreeMap<>(summary.zeroPair()).forEach(zero::put);
            root.put("reserveDecisionRecordSha256", summary.reserveDecisionRecordSha256());
            strings(root.putArray("drawnWorkflows"), summary.drawnWorkflows());
            ObjectNode exports = root.putObject("exports");
            new TreeMap<>(summary.exports()).forEach((id, entry) -> {
                ObjectNode node = exports.putObject(id);
                node.put("exportId", entry.exportId()).put("kind", entry.kind())
                        .put("placementCommitmentSha256", entry.placementCommitmentSha256())
                        .put("sealSha256", entry.sealSha256()).put("armKeySha256", entry.armKeySha256())
                        .put("placementSidecarSha256", entry.placementSidecarSha256())
                        .put("packetSetSha256", entry.packetSetSha256())
                        .put("frozenMapSha256", entry.frozenMapSha256())
                        .put("placementReportSha256", entry.placementReportSha256())
                        .put("featureReportSha256", entry.featureReportSha256())
                        .put("seedCheck", entry.seedCheck()).put("commitmentAnchor", entry.commitmentAnchor());
                strings(node.putArray("placementFlags"), entry.placementFlags());
                strings(node.putArray("featureFlags"), entry.featureFlags());
            });
            strings(root.putArray("limitations"), summary.limitations());
            return IntegritySupport.JSON.writeValueAsString(root);
        } catch (IOException exception) {
            throw new InvalidEvaluationAudits("Cannot render the summary", exception);
        }
    }

    private static void strings(ArrayNode node, List<String> values) { values.forEach(node::add); }

    private static void writeAll(Path output, Map<String, byte[]> files, FileWriter writer) throws IOException {
        List<Path> created = new ArrayList<>();
        try {
            Files.createDirectory(output);
            created.add(output);
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                Path target = output.resolve(file.getKey());
                created.add(target);
                writer.write(target, file.getValue());
            }
        } catch (IOException | RuntimeException exception) {
            for (int index = created.size() - 1; index >= 0; index--) {
                try { Files.deleteIfExists(created.get(index)); }
                catch (IOException cleanup) { exception.addSuppressed(cleanup); }
            }
            throw exception;
        }
    }
}
