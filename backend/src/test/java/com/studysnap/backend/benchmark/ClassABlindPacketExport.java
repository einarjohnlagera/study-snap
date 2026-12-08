package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Arm-blind keyed-question packets for preregistration section 7 and Revision 2.2. */
final class ClassABlindPacketExport {
    record Output(String caseId, String arm, JsonNode questions) {}
    record ArmSource(Stage1Receipt receipt, Path deliveredOutputs, RecheckReceipt rechecksOrNull,
                     Path recheckDirectoryOrNull) {}
    static final class InvalidScopedExport extends RuntimeException {
        InvalidScopedExport(String message) { super(message); }
    }
    /** {@code exclusions} (arm-side, private, next to the arm key) lists every fixture left out of the packet and why;
     * the results pipeline treats an excluded case as INCONCLUSIVE only when it is not a rechecked failure. */
    record Export(List<Path> packets, Path armKey, int itemCount, Path exclusions, Map<String, String> excluded,
                  String exclusionsSha256) {
        Export(List<Path> packets, Path armKey, int itemCount, Path exclusions, Map<String, String> excluded) {
            this(packets, armKey, itemCount, exclusions, excluded, null);
        }
    }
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
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String NEWLINE = "\n";
    private static final String CLASS_A_PREFIX = "CLASS_A:";
    private static final String EXCLUSIONS_SUFFIX = ".exclusions.jsonl";
    private static final String QUESTION_FORMAT = "questionFormat";
    private static final String CASE_ID_FIELD = "caseId";
    private static final String EXPLANATION_FIELD = "explanation";
    private static final String EXPLANATION_MISSING = "Delivered explanation missing";
    private static final String PAID = "BASELINE_41";
    private static final String MINI = "BASELINE_MINI";
    private static final String MISSING_ARM_OUTPUT = "MISSING_ARM_OUTPUT";
    private static final String SHORT_DELIVERY = "SHORT_DELIVERY";
    @FunctionalInterface private interface PlacementChoice { boolean firstInA(String group, String caseId); }
    private ClassABlindPacketExport() {}

    static List<Output> load(Stage1Receipt receipt, Path deliveredPath) {
        List<Output> result = new ArrayList<>();
        for (DeliveredOutputs.Line line : DeliveredOutputs.read(deliveredPath, receipt)) {
            if (line.state() == CaseArmOutcome.State.COMPLETE && line.content().isArray())
                result.add(new Output(line.caseId(), line.arm(), line.content()));
        }
        return List.copyOf(result);
    }

    static List<Output> loadScored(Stage1Receipt original, Path originalDeliveredPath,
                                   RecheckReceipt rechecks, Path recheckDirectory) {
        Map<String, Output> selected = new LinkedHashMap<>();
        load(original, originalDeliveredPath).forEach(output -> selected.put(output.caseId(), output));
        Map<String, Stage1Receipt.CaseRow> originalRows = new HashMap<>();
        original.cases().forEach(row -> originalRows.put(row.id(), row));
        if (rechecks != null) {
            if (!original.arm().equals(rechecks.arm()) || !original.freezeSha256().equals(rechecks.freezeSha256()))
                throw new InvalidPacket("Recheck arm or freeze differs from original");
            for (RecheckReceipt.Case caseRow : rechecks.cases()) {
                Stage1Receipt.CaseRow originalRow = originalRows.get(caseRow.caseId());
                if (originalRow == null || originalRow.state() != CaseArmOutcome.State.FAILED
                        || !java.util.Objects.equals(originalRow.failureClass(), caseRow.originalFailureClass()))
                    throw new InvalidPacket("Recheck does not match original failed case");
                if (selected.containsKey(caseRow.caseId()))
                    throw new InvalidPacket("Successful original cannot be replaced by a recheck");
                for (RecheckReceipt.Repeat repeat : caseRow.repeats()) {
                    if (repeat.evidence() != RouteVerdictCalculator.Evidence.SCORED
                            || repeat.finalFailureClass() != null
                            || RecheckPlan.isRejectionCase(originalRow) && repeat.providerRejected()) continue;
                    Path path = recheckDirectory.resolve(caseRow.caseId())
                            .resolve("recheck-" + repeat.recheckIndex()).resolve("delivered-outputs.jsonl");
                    DeliveredOutputs.Line line = DeliveredOutputs.readRecheck(path, rechecks, caseRow, repeat);
                    if (!originalRow.manifestRowSha256().equals(line.manifestRowSha256())
                            || line.state() != CaseArmOutcome.State.COMPLETE
                            || line.failureClass() != null || line.content() == null || !line.content().isArray())
                        throw new InvalidPacket("Scored recheck has no questions");
                    selected.put(caseRow.caseId(), new Output(caseRow.caseId(), line.arm(), line.content()));
                    break;
                }
            }
        }
        return List.copyOf(selected.values());
    }

    /**
     * Exports the class-A cases assigned by the pinned manifest to this baseline pair.
     * InvalidScopedExport covers fixed scope/preflight refusals; DeliveredOutputs.InvalidOutput
     * covers mismatched output or recheck evidence; InvalidPacket covers malformed packet content;
     * InvalidPlacementSeal covers the existing freeze anchor and sealed export checks.
     */
    static Export exportScoped(ArmSource first, ArmSource second, String firstArm, String secondArm,
            Path packetDirectory, Path armKeyPath, Path freezeFile, Path manifestFile,
            String exportId, PlacementSecret secret) throws IOException {
        if (first == null || second == null || first.receipt() == null || second.receipt() == null
                || firstArm == null || secondArm == null || firstArm.equals(secondArm)
                || !firstArm.equals(first.receipt().arm()) || !secondArm.equals(second.receipt().arm())
                || !(CLASS_A_PREFIX + firstArm + "-" + secondArm).equals(exportId))
            throw new InvalidScopedExport("Scoped export arm or id differs from receipts");
        if (armKeyPath == null || packetDirectory == null || manifestFile == null)
            throw new InvalidScopedExport("Scoped export path is missing");
        Path exclusions = armKeyPath.resolveSibling(armKeyPath.getFileName() + EXCLUSIONS_SUFFIX);
        if (Files.exists(PlacementSidecar.beside(armKeyPath), LinkOption.NOFOLLOW_LINKS)
                || Files.exists(armKeyPath, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(exclusions, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(IntegritySupport.detached(exclusions), LinkOption.NOFOLLOW_LINKS))
            throw new InvalidScopedExport("Scoped export target already exists");
        PlacementFreezeAnchor.Binding placement = PlacementFreezeAnchor.require(freezeFile,
                List.of(first.receipt(), second.receipt()), exportId);
        if (secret == null || !secret.commitment().equals(placement.commitment()))
            throw new InvalidScopedExport("Scoped export secret differs from freeze");
        FreezeRecord freeze;
        try { freeze = FreezeRecord.load(freezeFile); }
        catch (FreezeRecord.InvalidFreeze exception) {
            throw new InvalidScopedExport("Scoped export freeze is invalid");
        }
        Selection selection = select(first, second, firstArm, secondArm, freeze, manifestFile);
        if (selection.pairedStems().isEmpty())
            return exportZeroPair(selection, packetDirectory, armKeyPath, exclusions);
        return export(selection.scope(), selection.outputs(), firstArm, secondArm, packetDirectory, armKeyPath,
                exportId, secret, placement.commitment(), placement.freezeSha256());
    }

    /**
     * The scope selection shared by the sealed export and the key-free zero-pair verifier. {@code scope} is
     * every manifest case mapped to the frozen reference arm; {@code excluded} maps each scope case that has
     * no usable output on BOTH arms to its reason; {@code selectedLines} holds the raw selected line per arm
     * (unvalidated); {@code outputs} holds only cases selected on both arms after the array and question
     * checks. An unpaired malformed arm is therefore excluded rather than thrown (ENG-25c-1a).
     */
    record Selection(List<ClassACaseManifest.Case> scope, List<Output> outputs, Map<String, String> excluded,
                     Set<String> pairedStems, Map<String, Map<String, DeliveredOutputs.Line>> selectedLines) {}

    static Selection select(ArmSource first, ArmSource second, String firstArm, String secondArm,
            FreezeRecord freeze, Path manifestFile) throws IOException {
        if (!FreezeRecord.sha256(manifestFile).equals(
                freeze.manifests().get(manifestFile.toAbsolutePath().toString())))
            throw new InvalidScopedExport("Scoped export manifest is not pinned by exact path");
        List<String> raw = Files.readAllLines(manifestFile, StandardCharsets.UTF_8);
        List<ClassACaseManifest.Case> all;
        try { all = ClassACaseManifest.load(manifestFile); }
        catch (RuntimeException exception) {
            throw new InvalidScopedExport("Scoped export manifest is malformed");
        }
        if (raw.size() != all.size()) throw new InvalidScopedExport("Scoped export manifest rows differ");
        if (all.stream().anyMatch(ClassACaseManifest.Case::reserve))
            throw new InvalidScopedExport("Scoped export contains reserve fixture");
        FreezeRecord.Arm paid = freeze.arms().get(PAID);
        FreezeRecord.Arm mini = freeze.arms().get(MINI);
        if (paid == null || mini == null || !freeze.arms().containsKey(firstArm)
                || !freeze.arms().containsKey(secondArm)
                || !((firstArm.equals(PAID) || firstArm.equals(MINI))
                ^ (secondArm.equals(PAID) || secondArm.equals(MINI))))
            throw new InvalidScopedExport("Scoped export requires one frozen baseline");
        String baseline = firstArm.equals(PAID) || firstArm.equals(MINI) ? firstArm : secondArm;
        Map<String, Stage1Receipt.CaseRow> firstRows = rowsById(first.receipt());
        Map<String, Stage1Receipt.CaseRow> secondRows = rowsById(second.receipt());
        List<ClassACaseManifest.Case> selected = new ArrayList<>();
        Map<String, String> hashes = new HashMap<>();
        for (int index = 0; index < all.size(); index++) {
            ClassACaseManifest.Case fixture = all.get(index);
            String hash = FreezeRecord.sha256(raw.get(index).getBytes(StandardCharsets.UTF_8));
            String workflow = Stage1RunPlan.workflowName(fixture.workflow().name());
            String mapped = paid.workflows().contains(workflow) ? PAID : MINI;
            if (!mapped.equals(baseline)) continue;
            requireRow(firstRows.get(fixture.caseId()), fixture.caseId(), workflow, hash, firstArm);
            requireRow(secondRows.get(fixture.caseId()), fixture.caseId(), workflow, hash, secondArm);
            selected.add(fixture);
            hashes.put(fixture.caseId(), hash);
        }
        if (selected.isEmpty()) throw new InvalidScopedExport("Scoped export has no baseline cases");
        Map<String, Map<String, DeliveredOutputs.Line>> selectedLines = new HashMap<>();
        for (ClassACaseManifest.Case fixture : selected) {
            String workflow = Stage1RunPlan.workflowName(fixture.workflow().name());
            for (ArmSource source : List.of(first, second)) {
                DeliveredOutputs.Line line = ScopedOutputSelector.select(source.receipt(),
                        source.deliveredOutputs(), source.rechecksOrNull(), source.recheckDirectoryOrNull(),
                        fixture.caseId(), workflow, hashes.get(fixture.caseId()), fixture.requestedQuestionCount());
                if (line == null) continue;
                selectedLines.computeIfAbsent(fixture.caseId(), ignored -> new HashMap<>())
                        .put(source.receipt().arm(), line);
            }
        }
        List<Output> outputs = new ArrayList<>();
        Map<String, Map<String, JsonNode>> byCase = new HashMap<>();
        for (ClassACaseManifest.Case fixture : selected) {
            Map<String, DeliveredOutputs.Line> lines = selectedLines.get(fixture.caseId());
            if (lines == null || lines.size() != 2) continue;
            for (ArmSource source : List.of(first, second)) {
                DeliveredOutputs.Line line = lines.get(source.receipt().arm());
                if (line.content() == null || !line.content().isArray())
                    throw new InvalidScopedExport("Scoped class-A output is not an array: " + fixture.caseId());
                requireScopedQuestions(line.content());
                outputs.add(new Output(fixture.caseId(), source.receipt().arm(), line.content()));
                byCase.computeIfAbsent(fixture.caseId(), ignored -> new HashMap<>())
                        .put(source.receipt().arm(), line.content());
            }
        }
        Set<String> pairedStems = new HashSet<>();
        Map<String, String> excluded = new java.util.TreeMap<>();
        for (ClassACaseManifest.Case fixture : selected) {
            String reason = exclusionReason(byCase.get(fixture.caseId()), firstArm, secondArm,
                    fixture.requestedQuestionCount());
            if (reason == null) pairedStems.add(stem(fixture));
            else excluded.put(fixture.caseId(), reason);
        }
        return new Selection(List.copyOf(selected), List.copyOf(outputs),
                Collections.unmodifiableMap(excluded), Collections.unmodifiableSet(pairedStems), selectedLines);
    }

    /**
     * Every scope case lacks a usable output on one arm: write ONLY the class-A exclusions file and its
     * detached hash (CREATE_NEW, rolled back on failure). No packet directory, packet, arm key or sidecar
     * is created; the pipeline treats the declared export as unscored (ZeroPairExports).
     */
    private static Export exportZeroPair(Selection selection, Path packetDirectory, Path armKeyPath,
            Path exclusionsPath) {
        if (Files.exists(BlindLeakRules.reportPath(armKeyPath), LinkOption.NOFOLLOW_LINKS))
            throw new InvalidScopedExport("Scoped export leak report exists beside the key");
        List<Path> created = new ArrayList<>();
        try {
            Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
            ClassBBlindPacketExport.guarded(packetDirectory, repo);
            ClassBBlindPacketExport.guarded(armKeyPath, repo);
            if (armKeyPath.toAbsolutePath().normalize().startsWith(packetDirectory.toAbsolutePath().normalize()))
                throw new InvalidPacket("Arm key must be separate from packet directory");
            createTrackedDirectories(armKeyPath.getParent(), created);
            created.add(exclusionsPath);
            Files.writeString(exclusionsPath, exclusionsBody(selection.excluded()),
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            String exclusionsSha256 = FreezeRecord.sha256(exclusionsPath);
            created.add(IntegritySupport.detached(exclusionsPath));
            Files.writeString(IntegritySupport.detached(exclusionsPath), exclusionsSha256 + NEWLINE,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return new Export(List.of(), null, 0, exclusionsPath, selection.excluded(), exclusionsSha256);
        } catch (IOException | RuntimeException exception) {
            rollback(created);
            throw new InvalidPlacementSeal();
        }
    }

    private static String exclusionsBody(Map<String, String> excluded) throws IOException {
        List<String> excludedLines = new ArrayList<>();
        for (var entry : excluded.entrySet())
            excludedLines.add(JSON.writeValueAsString(JSON.createObjectNode().put(CASE_ID_FIELD, entry.getKey()).put("reason", entry.getValue())));
        return excludedLines.isEmpty() ? "" : String.join(NEWLINE, excludedLines) + NEWLINE;
    }

    private static Map<String, Stage1Receipt.CaseRow> rowsById(Stage1Receipt receipt) {
        Map<String, Stage1Receipt.CaseRow> rows = new HashMap<>();
        for (Stage1Receipt.CaseRow row : receipt.cases())
            if (rows.putIfAbsent(row.id(), row) != null)
                throw new InvalidScopedExport("Scoped receipt has duplicate case: " + row.id());
        return rows;
    }

    private static void requireRow(Stage1Receipt.CaseRow row, String id, String workflow,
            String hash, String arm) {
        if (row == null) throw new InvalidScopedExport("Scoped receipt lacks case " + id + " in " + arm);
        if (!workflow.equals(row.workflow()) || !hash.equals(row.manifestRowSha256()))
            throw new DeliveredOutputs.InvalidOutput("Receipt row differs from pinned manifest: " + id);
    }

    private static String stem(ClassACaseManifest.Case fixture) {
        String group = Stage1RunPlan.workflowName(fixture.workflow().name());
        return fixture.subgroup() == null ? group : group + "_" + fixture.subgroup().name();
    }

    private static void requireScopedQuestions(JsonNode questions) {
        for (JsonNode question : questions) {
            try { QualityBlindExport.answer(question); }
            catch (IllegalArgumentException exception) {
                throw new InvalidPacket("Scoped class-A question has no valid answer", exception);
            }
            if (!question.path(EXPLANATION_FIELD).isTextual())
                throw new InvalidPacket(EXPLANATION_MISSING);
        }
    }

    private static String exclusionReason(Map<String, JsonNode> arms, String firstArm,
            String secondArm, int requested) {
        if (arms == null || !arms.containsKey(firstArm) || !arms.containsKey(secondArm))
            return MISSING_ARM_OUTPUT;
        if (arms.get(firstArm).size() < requested || arms.get(secondArm).size() < requested)
            return SHORT_DELIVERY;
        return null;
    }

    static Export export(List<ClassACaseManifest.Case> fixtures, List<Output> outputs,
                         String firstArm, String secondArm, Path packetDirectory,
                         Path armKeyPath, long seed) {
        return exportBody(fixtures, outputs, firstArm, secondArm, packetDirectory, armKeyPath,
                seed, null, null, null, PlacementSidecar.FILE_WRITER, String::hashCode, null);
    }

    static Export export(List<ClassACaseManifest.Case> fixtures, List<Output> outputs,
                         String firstArm, String secondArm, Path packetDirectory,
                         Path armKeyPath, List<Path> deliveredPaths, Path freezeFile,
                         List<Stage1Receipt> receipts, String exportId, PlacementSecret secret) {
        PlacementFreezeAnchor.Binding placement = PlacementFreezeAnchor.require(freezeFile, receipts, exportId);
        if (deliveredPaths == null || deliveredPaths.size() != receipts.size() || outputs == null
                || secret == null || !secret.commitment().equals(placement.commitment())
                || !exportId.equals(CLASS_A_PREFIX + firstArm + "-" + secondArm)
                || armKeyPath == null || packetDirectory == null
                || Files.exists(PlacementSidecar.beside(armKeyPath), LinkOption.NOFOLLOW_LINKS))
            throw new InvalidPlacementSeal();
        try {
            List<Output> verified = new ArrayList<>();
            for (int index = 0; index < receipts.size(); index++)
                verified.addAll(load(receipts.get(index), deliveredPaths.get(index)));
            if (verified.size() != outputs.size() || !new HashSet<>(verified).equals(new HashSet<>(outputs)))
                throw new InvalidPlacementSeal();
            return export(fixtures, verified, firstArm, secondArm, packetDirectory, armKeyPath,
                    exportId, secret, placement.commitment(), placement.freezeSha256());
        } catch (RuntimeException exception) {
            if (exception instanceof LeakAbort leak) throw leak;
            throw new InvalidPlacementSeal();
        }
    }

    static Export export(List<ClassACaseManifest.Case> fixtures, List<Output> outputs,
                         String firstArm, String secondArm, Path packetDirectory,
                         Path armKeyPath, String exportId, PlacementSecret secret, String expectedCommitment) {
        return export(fixtures, outputs, firstArm, secondArm, packetDirectory, armKeyPath,
                exportId, secret, expectedCommitment, null);
    }

    static Export export(List<ClassACaseManifest.Case> fixtures, List<Output> outputs,
                         String firstArm, String secondArm, Path packetDirectory,
                         Path armKeyPath, String exportId, PlacementSecret secret, String expectedCommitment,
                         String freezeSha256OrNull) {
        return export(fixtures, outputs, firstArm, secondArm, packetDirectory, armKeyPath,
                exportId, secret, expectedCommitment, freezeSha256OrNull, PlacementSidecar.FILE_WRITER);
    }

    static Export export(List<ClassACaseManifest.Case> fixtures, List<Output> outputs,
                         String firstArm, String secondArm, Path packetDirectory,
                         Path armKeyPath, String exportId, PlacementSecret secret, String expectedCommitment,
                         String freezeSha256OrNull, PlacementSidecar.Writer writer) {
        if (secret == null || !IntegritySupport.digest(expectedCommitment)
                || !secret.commitment().equals(expectedCommitment)
                || exportId == null || !exportId.equals(CLASS_A_PREFIX + firstArm + "-" + secondArm)
                || fixtures == null || fixtures.isEmpty()
                || fixtures.stream().anyMatch(fixture -> fixture == null || fixture.reserve())
                || writer == null) throw new InvalidPlacementSeal();
        Path sidecar = PlacementSidecar.beside(armKeyPath);
        if (Files.exists(sidecar, LinkOption.NOFOLLOW_LINKS)) throw new InvalidPlacementSeal();
        PlacementSidecar.requireOutsidePackets(sidecar, packetDirectory);
        return exportBody(fixtures, outputs, firstArm, secondArm, packetDirectory, armKeyPath,
                secret.seedLong(), secret, exportId, freezeSha256OrNull, writer, String::hashCode,
                (group, caseId) -> PlacementPlan.firstArmInA(secret, exportId, group, caseId));
    }

    private static Export exportBody(List<ClassACaseManifest.Case> fixtures, List<Output> outputs,
                                     String firstArm, String secondArm, Path packetDirectory,
                                     Path armKeyPath, long seed, PlacementSecret secret, String exportId,
                                     String freezeSha256OrNull, PlacementSidecar.Writer writer,
                                     java.util.function.ToIntFunction<String> groupKey,
                                     PlacementChoice placement) {
        List<Path> created = new ArrayList<>();
        boolean sealed = secret != null;
        if (sealed && Files.exists(BlindLeakRules.reportPath(armKeyPath), LinkOption.NOFOLLOW_LINKS))
            throw new InvalidPlacementSeal();
        try {
            Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
            ClassBBlindPacketExport.guarded(packetDirectory, repo);
            ClassBBlindPacketExport.guarded(armKeyPath, repo);
            if (armKeyPath.toAbsolutePath().normalize().startsWith(packetDirectory.toAbsolutePath().normalize()))
                throw new InvalidPacket("Arm key must be separate from packet directory");
            if (firstArm == null || secondArm == null || firstArm.equals(secondArm))
                throw new InvalidPacket("Two different arms required");
            Map<String, Map<String, JsonNode>> byCase = new HashMap<>();
            for (Output output : outputs) {
                if (output == null || output.caseId() == null || output.arm() == null
                        || output.questions() == null || !output.questions().isArray()
                        || byCase.computeIfAbsent(output.caseId(), ignored -> new HashMap<>())
                            .putIfAbsent(output.arm(), output.questions()) != null)
                    throw new InvalidPacket("Missing or duplicate class-A output");
            }
            Set<String> fixtureIds = new HashSet<>();
            Map<String, List<ClassACaseManifest.Case>> groups = new java.util.TreeMap<>();
            for (ClassACaseManifest.Case fixture : fixtures) {
                if (fixture == null || !fixtureIds.add(fixture.caseId()))
                    throw new InvalidPacket("Duplicate class-A fixture");
                String group = stem(fixture);
                groups.computeIfAbsent(group, ignored -> new ArrayList<>()).add(fixture);
            }
            if (!fixtureIds.containsAll(byCase.keySet())) throw new InvalidPacket("Output for an unknown fixture");
            // A failed, missing or short arm cannot be scored blind; it must not abort the export of every other
            // pair. Such a fixture is excluded and recorded (arm-side, private) for the pipeline's verdict path.
            Map<String, String> excluded = new java.util.TreeMap<>();
            for (List<ClassACaseManifest.Case> group : groups.values())
                group.removeIf(fixture -> {
                    Map<String, JsonNode> arms = byCase.get(fixture.caseId());
                    String reason = exclusionReason(arms, firstArm, secondArm,
                            fixture.requestedQuestionCount());
                    if (reason != null) excluded.put(fixture.caseId(), reason);
                    return reason != null;
                });
            groups.values().removeIf(List::isEmpty);
            List<PlacementSidecar.Group> sealedGroups = new ArrayList<>();
            if (sealed) for (var group : groups.entrySet())
                sealedGroups.add(new PlacementSidecar.Group(group.getKey(), group.getValue().stream()
                        .map(ClassACaseManifest.Case::caseId).sorted().toList()));
            List<String> keys = new ArrayList<>();
            Map<Path, String> packets = new LinkedHashMap<>();
            List<BlindLeakRules.Line> checkedLines = new ArrayList<>();
            int serial = 0;
            for (var group : groups.entrySet()) {
                List<ClassACaseManifest.Case> cases = group.getValue();
                cases.sort(Comparator.comparing(ClassACaseManifest.Case::caseId));
                Random random = new Random(seed ^ groupKey.applyAsInt(group.getKey()));
                if (sealed) {
                    Map<String, ClassACaseManifest.Case> byId = new HashMap<>();
                    cases.forEach(fixture -> byId.put(fixture.caseId(), fixture));
                    List<ClassACaseManifest.Case> ordered = PlacementPlan.orderWithHash(cases.stream()
                            .map(ClassACaseManifest.Case::caseId).toList(), seed,
                            groupKey.applyAsInt(group.getKey())).stream()
                            .map(byId::get).toList();
                    cases.clear();
                    cases.addAll(ordered);
                } else Collections.shuffle(cases, random);
                List<String> packetLines = new ArrayList<>();
                for (ClassACaseManifest.Case fixture : cases) {
                    Map<String, JsonNode> arms = byCase.get(fixture.caseId());
                    if (arms.size() != 2 || !arms.containsKey(firstArm) || !arms.containsKey(secondArm))
                        throw new InvalidPacket("Unpaired class-A output");
                    String first = (placement == null ? random.nextBoolean()
                            : placement.firstInA(group.getKey(), fixture.caseId())) ? firstArm : secondArm;
                    String second = first.equals(firstArm) ? secondArm : firstArm;
                    List<Map<String, Object>> shown = new ArrayList<>();
                    for (String arm : List.of(first, second)) {
                        JsonNode questions = arms.get(arm);
                        if (questions.size() < fixture.requestedQuestionCount())
                            throw new InvalidPacket("Delivered count is short of frozen requested count");
                        List<Map<String, Object>> items = new ArrayList<>();
                        for (JsonNode question : questions) {
                            String id = "blind-%05d".formatted(++serial);
                            String format = QualityBlindExport.format(question);
                            Object answer = QualityBlindExport.answer(question);
                            if (!question.path(EXPLANATION_FIELD).isTextual())
                                throw new InvalidPacket(EXPLANATION_MISSING);
                            ObjectNode full = question.deepCopy();
                            full.remove("sourceStudyPackId");
                            full.put(QUESTION_FORMAT, format);
                            full.set("keyedAnswer", JSON.valueToTree(answer));
                            Map<String, Object> item = new LinkedHashMap<>();
                            item.put("itemId", id);
                            item.put("question", full);
                            items.add(item);
                            Map<String, Object> key = new LinkedHashMap<>();
                            key.put("id", id);
                            key.put("arm", arm);
                            key.put(CASE_ID_FIELD, fixture.caseId());
                            key.put("workflow", group.getKey());
                            key.put(QUESTION_FORMAT, format);
                            keys.add(JSON.writeValueAsString(key));
                        }
                        Map<String, Object> placed = new LinkedHashMap<>();
                        placed.put("placement", arm.equals(first) ? "A" : "B");
                        placed.put("items", items);
                        shown.add(placed);
                    }
                    Map<String, Object> packet = new LinkedHashMap<>();
                    packet.put("requestedQuestionCount", fixture.requestedQuestionCount());
                    packet.put("sourceNoteTexts", fixture.sources().stream()
                            .map(ClassACaseManifest.Source::noteText).toList());
                    packet.put("outputs", shown);
                    String packetLine = JSON.writeValueAsString(packet);
                    packetLines.add(packetLine);
                    checkedLines.add(new BlindLeakRules.Line(group.getKey() + ".jsonl", packetLines.size(),
                            fixture.caseId(), first, second, packetLine));
                }
                String body = String.join(NEWLINE, packetLines) + NEWLINE;
                packets.put(packetDirectory.resolve(group.getKey() + ".jsonl"), body);
            }
            List<BlindLeakRules.ReportHit> preHits = BlindLeakRules.scanLines(checkedLines);
            if (!preHits.isEmpty()) throw new LeakAbort("Packet would reveal arm, model or token metadata",
                    preHits, BlindLeakRules.writeReport(armKeyPath, packetDirectory,
                            PlacementSidecar.CLASS_A, exportId, preHits));
            if (sealed) {
                createTrackedDirectories(packetDirectory, created);
                createTrackedDirectories(armKeyPath.getParent(), created);
            } else {
                Files.createDirectories(packetDirectory);
                Files.createDirectories(armKeyPath.getParent());
            }
            Path exclusionsPath = armKeyPath.resolveSibling(armKeyPath.getFileName() + EXCLUSIONS_SUFFIX);
            if (sealed) {
                List<Path> targets = new ArrayList<>(packets.keySet());
                targets.add(armKeyPath);
                targets.add(exclusionsPath);
                targets.add(IntegritySupport.detached(exclusionsPath));
                for (Path target : targets)
                    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new InvalidPlacementSeal();
            }
            List<BlindLeakRules.ReportHit> postHits = new ArrayList<>();
            for (var packet : packets.entrySet()) {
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
            if (!postHits.isEmpty()) throw new LeakAbort("Written packet leaks arm, model or token metadata",
                    postHits, BlindLeakRules.writeReport(armKeyPath, packetDirectory,
                            PlacementSidecar.CLASS_A, exportId, postHits));
            if (sealed) created.add(armKeyPath);
            Files.writeString(armKeyPath, String.join(NEWLINE, keys) + NEWLINE,
                    sealed ? StandardOpenOption.CREATE_NEW : StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, sealed ? StandardOpenOption.WRITE : StandardOpenOption.TRUNCATE_EXISTING);
            if (sealed) created.add(exclusionsPath);
            Files.writeString(exclusionsPath, exclusionsBody(excluded),
                    sealed ? StandardOpenOption.CREATE_NEW : StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, sealed ? StandardOpenOption.WRITE : StandardOpenOption.TRUNCATE_EXISTING);
            String exclusionsSha256 = FreezeRecord.sha256(exclusionsPath);
            if (sealed) created.add(IntegritySupport.detached(exclusionsPath));
            Files.writeString(IntegritySupport.detached(exclusionsPath), exclusionsSha256 + NEWLINE,
                    sealed ? StandardOpenOption.CREATE_NEW : StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, sealed ? StandardOpenOption.WRITE : StandardOpenOption.TRUNCATE_EXISTING);
            if (sealed) {
                Path sidecar = PlacementSidecar.beside(armKeyPath);
                created.add(sidecar);
                List<PlacementSidecar.Excluded> exclusions = excluded.entrySet().stream()
                        .map(entry -> new PlacementSidecar.Excluded(entry.getKey(), entry.getValue())).toList();
                PlacementSidecar.write(sidecar, new PlacementSidecar.Reveal(PlacementSidecar.SCHEMA_VERSION,
                        PlacementSidecar.CLASS_A, exportId, secret.commitment(), secret,
                        System.getProperty("java.version"), firstArm, secondArm,
                        List.copyOf(sealedGroups), exclusions, freezeSha256OrNull), writer);
            }
            return new Export(List.copyOf(packets.keySet()), armKeyPath, serial, exclusionsPath,
                    Collections.unmodifiableMap(new java.util.TreeMap<>(excluded)), exclusionsSha256);
        } catch (IOException | IllegalArgumentException exception) {
            if (sealed) { rollback(created); throw new InvalidPlacementSeal(); }
            if (exception instanceof InvalidPacket invalid) throw invalid;
            throw new InvalidPacket("Cannot export class-A packet", exception);
        } catch (RuntimeException exception) {
            if (sealed) { rollback(created); if (exception instanceof LeakAbort leak) throw leak;
                throw new InvalidPlacementSeal(); }
            throw exception;
        }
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

    static List<JsonNode> loadAndValidateScores(Path armKey, Path scoreFile) throws Exception {
        Map<String, JsonNode> keys = QualityScoreFiles.keyed(armKey);
        Map<String, JsonNode> scores = QualityScoreFiles.keyed(scoreFile);
        if (!keys.keySet().equals(scores.keySet()))
            throw new InvalidPacket("Score coverage differs from blind arm key");
        for (var entry : scores.entrySet())
            QualityScoreFiles.validate(entry.getValue(), QualityScoreFiles.choice(keys.get(entry.getKey())));
        return List.copyOf(scores.values());
    }
}
