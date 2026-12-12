package com.studysnap.backend.benchmark;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Owner-only, key-free entry point composing the freeze-anchored scoped exporters. Every path is
 * absolute, has no parent traversal, and has the spelling of its real path (deepest existing
 * ancestor plus remaining names); inputs and outputs must be outside the real git working tree.
 * The arm key must also be private and outside any scorer-visible location; this operator can
 * check the repository and packet directory boundaries, but cannot check third-party exposure.
 * Never reuse a packet directory or key path after failure: the exporters roll back tracked new
 * files on some paths, but an existing empty directory, failed rollback delete, or killed process
 * can leave partial output. Sol has no export contract (SOL_CONTRACT_NOT_DEFINED).
 *
 * Properties under export.operator.: common repo, mode, freeze, freezeSha256, exportId, secret,
 * packets, armKey, confirm; class-a adds manifest, receipt.N, delivered.N; class-b-primary adds
 * manifest, receipt.N, delivered.N, armLabel.&lt;receiptArm&gt;. Each indexed arm may also add both
 * recheck.N and recheckDir.N. Indices start at 1 without gaps. class-b-reserve adds
 * reserveDecisionRecord, parameters, mapping, primaryPackets, primarySeal, primaryScores,
 * primaryLock, and scorer.&lt;id&gt;=HUMAN|MODEL. No property supplies outputs or a placement choice.
 * D = S_r disjoint-union Z_r: receipts, bundle reserve parts and verdicts use drawn workflows D;
 * provenance reserves, locks, anchors, ledgers, opens, R28 and audits use sealed workflows S_r.
 * Z_r requires a sealed CLASS_B_PRIMARY; a zero-pair primary refuses every reserve declaration.
 */
final class ExportOperator {
    static final class InvalidExportOperation extends RuntimeException {
        InvalidExportOperation(String message) { super(message); }
    }
    private static final String PREFIX = "export.operator.";
    private static final String A = "class-a";
    private static final String B = "class-b-primary";
    private static final String RESERVE = "class-b-reserve";
    private static final String B_ID = "CLASS_B_PRIMARY";
    private static final String REFUSED = "export refused";
    private static final String FAILURE = "do not reuse the packet directory or key path after failure";
    private static final String LEAK = "private leak report exists beside the key";
    private static final String NEXT = "seal the key and packets next";
    private static final String ZERO_PAIR_NEXT = "no key, packets, seal, lock, scores or decision exist for this "
            + "export; record the digest and declare the export id at the evaluation run";
    private static final String RESERVE_ZERO_PAIR_NEXT =
            "record the digest and declare CLASS_B_RESERVE:W at the FRB run";
    private static final String EXCLUSIONS = ".exclusions.jsonl";
    private ExportOperator() {}

    static void run(Map<String, String> properties, PrintStream out, Clock clock) {
        String mode = properties.getOrDefault("mode", "");
        String step = Set.of(A, B, RESERVE).contains(mode) ? mode : "export";
        boolean called = false;
        try {
            if (!Set.of(A, B, RESERVE).contains(mode)) throw new InvalidExportOperation(REFUSED);
            Path repo = path(properties, "repo", null);
            Path freezeFile = path(properties, "freeze", repo);
            Path manifest = path(properties, "manifest", repo);
            Path secretFile = path(properties, "secret", repo);
            Path packets = path(properties, "packets", repo);
            Path armKey = path(properties, "armKey", repo);
            String exportId = required(properties, "exportId");
            String expected = required(properties, "freezeSha256");
            if (!IntegritySupport.digest(expected) || !expected.equals(FreezeRecord.sha256(freezeFile)))
                throw new InvalidExportOperation(REFUSED);
            if (!exportId.replace(':', '-').equals(required(properties, "confirm")))
                throw new InvalidExportOperation(REFUSED);
            if (B.equals(mode) && !B_ID.equals(exportId)) throw new InvalidExportOperation(REFUSED);
            if (RESERVE.equals(mode) && (!exportId.matches("CLASS_B_RESERVE:[A-Z_]+")
                    || !ClassBCaseManifest.Workflow.valueOf(exportId.substring("CLASS_B_RESERVE:".length()))
                            .name().equals(exportId.substring("CLASS_B_RESERVE:".length()))))
                throw new InvalidExportOperation(REFUSED);
            if (A.equals(mode) && !exportId.matches("CLASS_A:[A-Z0-9_]+-[A-Z0-9_]+"))
                throw new InvalidExportOperation(REFUSED);
            if (Files.exists(packets, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isDirectory(packets)) throw new InvalidExportOperation(REFUSED);
                try (Stream<Path> children = Files.list(packets)) {
                    if (children.findAny().isPresent()) throw new InvalidExportOperation(REFUSED);
                }
            }
            if (real(armKey).startsWith(real(packets))) throw new InvalidExportOperation(REFUSED);
            List<ClassABlindPacketExport.ArmSource> sources = sources(properties, repo);
            PlacementSecret secret = PlacementSecret.load(secretFile);
            if (A.equals(mode)) {
                if (sources.size() != 2) throw new InvalidExportOperation(REFUSED);
                String[] arms = exportId.substring("CLASS_A:".length()).split("-", -1);
                called = true;
                var result = ClassABlindPacketExport.exportScoped(sources.get(0), sources.get(1),
                        arms[0], arms[1], packets, armKey, freezeFile, manifest, exportId, secret);
                if (result.itemCount() == 0)
                    out.println(step + " ZERO_PAIR excluded=" + result.excluded().size()
                            + " exclusionsSha256=" + result.exclusionsSha256() + " " + ZERO_PAIR_NEXT);
                else out.println(step + " PASS items=" + result.itemCount() + " excluded="
                        + result.excluded().size() + " exclusionsSha256=" + result.exclusionsSha256()
                        + " " + NEXT);
            } else {
                Map<String, ClassBScoreAggregator.Arm> labels = new HashMap<>();
                for (var source : sources) {
                    String arm = source.receipt().arm();
                    String label = required(properties, "armLabel." + arm);
                    try { labels.put(arm, ClassBScoreAggregator.Arm.valueOf(label)); }
                    catch (IllegalArgumentException exception) { throw new InvalidExportOperation(REFUSED); }
                }
                if (RESERVE.equals(mode)) {
                    if (sources.size() != 2) throw new InvalidExportOperation(REFUSED);
                    String workflow = exportId.substring("CLASS_B_RESERVE:".length());
                    FreezeRecord freeze = FreezeRecord.load(freezeFile);
                    if (!freeze.placementCommitments().containsKey(exportId))
                        throw new InvalidExportOperation(REFUSED);
                    Path parametersFile = path(properties, "parameters", repo);
                    FrozenGateParameters parameters = FrozenGateParameters.load(parametersFile);
                    if (!parameters.frbEnabled || !parameters.sha256.equals(freeze.parametersSha256()))
                        throw new InvalidExportOperation(REFUSED);
                    Path record = path(properties, "reserveDecisionRecord", repo);
                    Stage1RunPlan.verifyFrbReserveTrigger(new Stage1RunPlan.ReserveTrigger(record,
                            path(properties, "primaryPackets", repo), path(properties, "primarySeal", repo),
                            path(properties, "primaryScores", repo), scorers(properties),
                            path(properties, "primaryLock", repo), path(properties, "mapping", repo)),
                            freeze, parameters, workflow);
                    called = true;
                    var result = ClassBBlindPacketExport.exportScopedReserve(sources, labels,
                            packets, armKey, freezeFile, manifest, secret, workflow, record);
                    if (result.export().manifest().isEmpty())
                        out.println(step + " ZERO_PAIR excluded=" + result.excludedArmsByCaseId().size()
                                + " exclusionsSha256=" + result.exclusionsSha256() + " " + RESERVE_ZERO_PAIR_NEXT);
                    else out.println(step + " PASS items=" + result.export().manifest().size() + " excluded="
                            + result.excludedArmsByCaseId().size() + " pairs="
                            + result.export().manifest().size() / 2 + " exclusionsSha256="
                            + result.exclusionsSha256() + " " + NEXT);
                } else {
                    called = true;
                    var result = ClassBBlindPacketExport.exportScoped(sources, labels,
                            packets, armKey, freezeFile, manifest, secret);
                    if (result.export().manifest().isEmpty())
                        out.println(step + " ZERO_PAIR excluded=" + result.excludedArmsByCaseId().size()
                                + " exclusionsSha256=" + result.exclusionsSha256() + " " + ZERO_PAIR_NEXT);
                    else out.println(step + " PASS items=" + result.export().manifest().size() + " excluded="
                            + result.excludedArmsByCaseId().size() + " pairsByWorkflow="
                            + pairsByWorkflow(result.export()) + " exclusionsSha256="
                            + result.exclusionsSha256() + " " + NEXT);
                }
            }
        } catch (Exception failure) {
            String fixed = REFUSED;
            boolean leak = failure instanceof ClassABlindPacketExport.LeakAbort
                    || failure instanceof ClassBBlindPacketExport.LeakAbort;
            out.println(step + " FAIL " + failure.getClass().getSimpleName()
                    + (failure.getCause() == null ? "" : " " + failure.getCause().getClass().getSimpleName())
                    + " " + fixed + (leak ? " " + LEAK : "") + (called ? " " + FAILURE : ""));
            throw new AssertionError(fixed);
        }
    }

    private static Map<String, ClassBScoreFiles.ScorerKind> scorers(Map<String, String> properties) {
        Map<String, ClassBScoreFiles.ScorerKind> result = new HashMap<>();
        for (var entry : properties.entrySet()) {
            if (!entry.getKey().startsWith("scorer.")) continue;
            String id = entry.getKey().substring("scorer.".length());
            if (!id.matches("(?:HUMAN|MODEL)_[A-Z0-9_]+")) throw new InvalidExportOperation(REFUSED);
            try {
                var kind = ClassBScoreFiles.ScorerKind.valueOf(entry.getValue());
                if (!id.startsWith(kind.name() + "_")) throw new InvalidExportOperation(REFUSED);
                result.put(id, kind);
            } catch (IllegalArgumentException exception) { throw new InvalidExportOperation(REFUSED); }
        }
        if (result.isEmpty()) throw new InvalidExportOperation(REFUSED);
        return Map.copyOf(result);
    }

    /** Counts only: one paired fixture contributes two blind items; no case identity is printed. */
    private static String pairsByWorkflow(ClassBBlindPacketExport.Export export) {
        Map<String, Integer> counts = new TreeMap<>();
        for (var item : export.manifest()) counts.merge(item.workflow().name(), 1, Integer::sum);
        counts.replaceAll((workflow, items) -> items / 2);
        return counts.toString();
    }

    private static List<ClassABlindPacketExport.ArmSource> sources(Map<String, String> properties, Path repo) {
        List<ClassABlindPacketExport.ArmSource> result = new ArrayList<>();
        for (int index = 1; properties.containsKey("receipt." + index); index++) {
            Path receiptFile = path(properties, "receipt." + index, repo);
            Path delivered = path(properties, "delivered." + index, repo);
            boolean hasRecheck = properties.containsKey("recheck." + index);
            boolean hasDirectory = properties.containsKey("recheckDir." + index);
            if (hasRecheck != hasDirectory) throw new InvalidExportOperation(REFUSED);
            RecheckReceipt recheck = hasRecheck ? RecheckReceipt.read(path(properties, "recheck." + index, repo)) : null;
            Path directory = hasDirectory ? path(properties, "recheckDir." + index, repo) : null;
            result.add(new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(receiptFile),
                    delivered, recheck, directory));
        }
        if (result.isEmpty() || properties.keySet().stream().anyMatch(name ->
                (name.startsWith("receipt.") || name.startsWith("delivered.")
                        || name.startsWith("recheck.") || name.startsWith("recheckDir."))
                        && !name.matches("(?:receipt|delivered|recheck|recheckDir)\\.[1-9][0-9]*")
                || name.matches("(?:receipt|delivered|recheck|recheckDir)\\.[1-9][0-9]*")
                        && Integer.parseInt(name.substring(name.lastIndexOf('.') + 1)) > result.size()))
            throw new InvalidExportOperation(REFUSED);
        return List.copyOf(result);
    }

    private static String required(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null || value.isBlank()) throw new InvalidExportOperation(REFUSED);
        return value;
    }
    private static Path path(Map<String, String> properties, String name, Path repo) {
        try {
            Path value = Path.of(required(properties, name));
            if (!value.isAbsolute() || !value.equals(value.normalize())
                    || !value.equals(real(value)) || repo != null && real(value).startsWith(real(repo)))
                throw new InvalidExportOperation(REFUSED);
            return value;
        } catch (InvalidExportOperation exception) { throw exception; }
        catch (Exception exception) { throw new InvalidExportOperation(REFUSED); }
    }
    private static Path real(Path value) throws java.io.IOException {
        Path ancestor = value;
        while (!Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) ancestor = ancestor.getParent();
        return ancestor.toRealPath().resolve(ancestor.relativize(value)).normalize();
    }
    static Map<String, String> systemProperties() {
        Map<String, String> values = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> values.put(name.substring(PREFIX.length()), System.getProperty(name)));
        return Map.copyOf(values);
    }
}
