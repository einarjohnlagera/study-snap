package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Test-only fixture for the 5r-3b-1 driver tests. It opens NO key and reads no key. It takes the
 * WholeRunZeroPairFixtures run (three zero-pair exports, no seal, no lock, no log) and makes its freeze consistent
 * with what FreezeInventory.verify demands: the arm table lists exactly the workflows each baseline model covers
 * (the class-B tip workflow moves to the reference arm of its route, its rows are moved with it and every receipt is
 * re-stamped), and the freeze commits the class-B reserve id as well. Only after that are the real scoped exporters
 * run, so every exclusions file is produced against the final freeze.
 */
final class FrbRunFixtures {
    static final String RESERVE_ID = "CLASS_B_RESERVE:STUDY_TIP";
    private static final String TIP = WholeRunZeroPairFixtures.TIP;
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final Map<Path, Map<String, String>> INSTRUMENT_PINS = new java.util.concurrent.ConcurrentHashMap<>();
    private FrbRunFixtures() {}

    record Instruments(Path classADir, Map<String, String> entries, Map<String, String> pins) {}

    /** Five synthetic scorer files and their separate, pre-mutation class-A pins. */
    static Instruments instruments(Path repoRoot, Path ownerRoot) throws IOException {
        Path classADir = Files.createDirectories(ownerRoot.resolve("class-a-instruments"));
        Path classBDir = Files.createDirectories(repoRoot.resolve("backend/src/test/resources/benchmark"));
        Map<String, String> entries = new LinkedHashMap<>();
        Map<String, String> pins = new LinkedHashMap<>();
        for (String name : FreezeInstruments.CLASS_B) {
            Path file = Files.writeString(classBDir.resolve(name), "synthetic scorer SENTINEL_INSTRUMENT_BYTES " + name + "\n");
            String digest = FreezeRecord.sha256(file);
            Files.writeString(file.resolveSibling(name + ".sha256"), digest + "\n");
            entries.put(file.toString(), digest);
            pins.put(name, digest);
        }
        for (String name : List.of(FreezeInstruments.P, FreezeInstruments.S)) {
            Path file = Files.writeString(classADir.resolve(name), "synthetic scorer SENTINEL_INSTRUMENT_BYTES " + name + "\n");
            String digest = FreezeRecord.sha256(file);
            entries.put(file.toString(), digest);
            pins.put(name, digest);
        }
        INSTRUMENT_PINS.put(repoRoot, Map.copyOf(pins));
        return new Instruments(classADir, Map.copyOf(entries), Map.copyOf(pins));
    }

    static Map<String, String> instrumentPins(Path repoRoot) {
        Map<String, String> pins = INSTRUMENT_PINS.get(repoRoot);
        if (pins == null) throw new IllegalStateException("Synthetic instrument pins missing");
        return pins;
    }

    record Whole(WholeRunZeroPairFixtures.Built built, WholeRunZeroPairFixtures.Exports exports, Path inventory,
            String inventorySha256, Path exportsDirectory, Instruments instruments) {
        Map<String, Path> five() {
            Map<String, Path> five = new HashMap<>(built.run.manifests());
            return Collections.unmodifiableMap(five);
        }
    }

    static Whole whole(Path temp) throws Exception {
        return whole(temp, WholeRunZeroPairFixtures.FRESH_FAILS);
    }

    static Whole whole(Path temp, WholeRunZeroPairFixtures.Plan plan) throws Exception {
        WholeRunZeroPairFixtures.Built built = WholeRunZeroPairFixtures.build(temp,
                new WholeRunZeroPairFixtures.Sizes(10, 10, 10), true, true, plan);
        Instruments instruments = instruments(built.run.repoRoot(), built.root);
        Path freezeFile = built.run.freeze();
        FreezeRecord old = FreezeRecord.load(freezeFile);
        Map<String, FreezeRecord.Arm> arms = new LinkedHashMap<>(old.arms());
        List<String> miniWorkflows = new ArrayList<>(old.arms().get("BASELINE_MINI").workflows());
        miniWorkflows.add(TIP);
        List<String> paidWorkflows = new ArrayList<>(old.arms().get("BASELINE_41").workflows());
        paidWorkflows.remove(TIP);
        arms.put("BASELINE_MINI", new FreezeRecord.Arm(old.arms().get("BASELINE_MINI").model(), miniWorkflows));
        arms.put("BASELINE_41", new FreezeRecord.Arm(old.arms().get("BASELINE_41").model(), paidWorkflows));
        Map<String, String> commitments = new LinkedHashMap<>(old.placementCommitments());
        commitments.put(RESERVE_ID, new PlacementSecret(new byte[32]).commitment());
        FreezeRecord updated = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(), old.parametersSha256(),
                withInstruments(old.manifests(), instruments), old.prompts(), arms, old.baselineModelsByRoute(), old.ownerApprovalDate(),
                old.recheckEligibleFailureClasses(), old.evidenceMappingSha256(), old.compatibilitySuites(),
                old.costForecastUsdPerDeliveredCase(), commitments);
        Files.write(freezeFile, JSON.writeValueAsBytes(updated));
        Files.writeString(IntegritySupport.detached(freezeFile), FreezeRecord.sha256(freezeFile));
        String freezeHash = FreezeRecord.sha256(freezeFile);
        rehome(built.run.baselineMini(), built.run.baseline41(), freezeHash);
        restamp(built.run.candidate(), freezeHash);
        Path exportsDirectory = Files.createDirectories(built.root.resolve("exports"));
        WholeRunZeroPairFixtures.Exports exports = built.export(exportsDirectory);
        List<String> ids = new ArrayList<>(exports.all().stream().map(ZeroPairExports.Declaration::exportId).toList());
        ids.add(RESERVE_ID);
        Collections.sort(ids);
        Path inventory = built.root.resolve("inventory.json");
        Files.writeString(inventory, FreezeInventory.render(new FreezeInventory.Inventory(1, ids)));
        return new Whole(built, exports, inventory, FreezeRecord.sha256(inventory), exportsDirectory, instruments);
    }

    /** Freeze, receipts and inventory for a mixed fixture; no key or exporter is touched here. */
    record MixedBase(WholeRunZeroPairFixtures.Built built, Path inventory, String inventorySha256,
            Path exportsDirectory, Instruments instruments) {}

    static MixedBase mixedBase(Path temp) throws Exception {
        return mixedBase(temp, false);
    }

    static MixedBase mixedBase(Path temp, boolean keyedClassB) throws Exception {
        WholeRunZeroPairFixtures.Plan plan = (workflow, fresh, index) -> TIP.equals(workflow) && !keyedClassB
                ? (fresh ? WholeRunZeroPairFixtures.Kind.FAILED : WholeRunZeroPairFixtures.Kind.GOOD)
                : WholeRunZeroPairFixtures.Kind.GOOD;
        WholeRunZeroPairFixtures.Built built = WholeRunZeroPairFixtures.build(temp,
                new WholeRunZeroPairFixtures.Sizes(10, 10, 10), true, true, plan);
        Instruments instruments = instruments(built.run.repoRoot(), built.root);
        ObjectNode gates = (ObjectNode) JSON.readTree(built.run.parameters().toFile());
        ((ObjectNode) gates.path("workflows").path(WholeRunZeroPairFixtures.TEACHER))
                .put("route", WholeRunZeroPairFixtures.ROUTE);
        ((ObjectNode) gates.path("workflows").path(TIP)).put("route", WholeRunZeroPairFixtures.SECOND_ROUTE);
        ((ObjectNode) gates.path("routes").path(WholeRunZeroPairFixtures.ROUTE))
                .set("workflows", JSON.valueToTree(List.of(WholeRunZeroPairFixtures.NOTE,
                        WholeRunZeroPairFixtures.TEACHER)));
        ((ObjectNode) gates.path("routes").path(WholeRunZeroPairFixtures.SECOND_ROUTE))
                .set("workflows", JSON.valueToTree(List.of(TIP)));
        Files.write(built.run.parameters(), JSON.writeValueAsBytes(gates));
        Files.writeString(IntegritySupport.detached(built.run.parameters()), FreezeRecord.sha256(built.run.parameters()));
        Path repoParameters = built.run.repoRoot().resolve(
                "backend/src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json");
        Files.write(repoParameters, Files.readAllBytes(built.run.parameters()));
        Path freezeFile = built.run.freeze();
        FreezeRecord old = FreezeRecord.load(freezeFile);
        Map<String, FreezeRecord.Arm> arms = new LinkedHashMap<>(old.arms());
        List<String> miniWorkflows = new ArrayList<>(old.arms().get("BASELINE_MINI").workflows());
        miniWorkflows.add(WholeRunZeroPairFixtures.TEACHER);
        List<String> paidWorkflows = new ArrayList<>(old.arms().get("BASELINE_41").workflows());
        paidWorkflows.remove(WholeRunZeroPairFixtures.TEACHER);
        arms.put("BASELINE_MINI", new FreezeRecord.Arm(old.arms().get("BASELINE_MINI").model(), miniWorkflows));
        arms.put("BASELINE_41", new FreezeRecord.Arm(old.arms().get("BASELINE_41").model(), paidWorkflows));
        Map<String, String> commitments = new LinkedHashMap<>(old.placementCommitments());
        commitments.put(RESERVE_ID, new PlacementSecret(new byte[32]).commitment());
        commitments.remove(built.paidId);
        FreezeRecord updated = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(),
                FreezeRecord.sha256(built.run.parameters()),
                withInstruments(old.manifests(), instruments), old.prompts(), arms, old.baselineModelsByRoute(), old.ownerApprovalDate(),
                old.recheckEligibleFailureClasses(), old.evidenceMappingSha256(), old.compatibilitySuites(),
                old.costForecastUsdPerDeliveredCase(), commitments);
        Files.write(freezeFile, JSON.writeValueAsBytes(updated));
        Files.writeString(IntegritySupport.detached(freezeFile), FreezeRecord.sha256(freezeFile));
        String freezeHash = FreezeRecord.sha256(freezeFile);
        rehomeMixed(built.run.baselineMini(), built.run.baseline41(), freezeHash);
        restamp(built.run.candidate(), freezeHash);
        Path out = Files.createDirectories(built.root.resolve("exports"));
        List<String> ids = new ArrayList<>(List.of(built.miniId,
                WholeRunZeroPairFixtures.CLASS_B_ID, RESERVE_ID));
        Collections.sort(ids);
        Path inventory = built.root.resolve("inventory.json");
        Files.writeString(inventory, FreezeInventory.render(new FreezeInventory.Inventory(1, ids)));
        return new MixedBase(built, inventory, FreezeRecord.sha256(inventory), out, instruments);
    }

    private static Map<String, String> withInstruments(Map<String, String> original, Instruments instruments) {
        Map<String, String> listed = new LinkedHashMap<>(original);
        listed.putAll(instruments.entries());
        return listed;
    }

    private static void rehome(ResultsPipeline.ArmFiles mini, ResultsPipeline.ArmFiles paid, String freezeHash)
            throws IOException {
        Stage1Receipt miniReceipt = Stage1Receipt.read(mini.receipt());
        Stage1Receipt paidReceipt = Stage1Receipt.read(paid.receipt());
        List<String> miniLines = new ArrayList<>(Files.readAllLines(mini.delivered(), StandardCharsets.UTF_8));
        List<String> paidKept = new ArrayList<>();
        List<Stage1Receipt.CaseRow> miniRows = new ArrayList<>(miniReceipt.cases());
        List<Stage1Receipt.CaseRow> paidRows = new ArrayList<>();
        Map<String, String> moved = new LinkedHashMap<>();
        for (String line : Files.readAllLines(paid.delivered(), StandardCharsets.UTF_8)) {
            ObjectNode node = (ObjectNode) JSON.readTree(line);
            if (!TIP.equals(node.path("workflow").asText())) {
                paidKept.add(line);
                continue;
            }
            node.put("arm", miniReceipt.arm());
            String rewritten = JSON.writeValueAsString(node);
            miniLines.add(rewritten);
            moved.put(node.path("caseId").asText(), FreezeRecord.sha256(rewritten.getBytes(StandardCharsets.UTF_8)));
        }
        for (Stage1Receipt.CaseRow row : paidReceipt.cases()) {
            if (!TIP.equals(row.workflow())) {
                paidRows.add(row);
                continue;
            }
            miniRows.add(new Stage1Receipt.CaseRow(row.id(), row.workflow(), row.manifestRowSha256(), row.state(),
                    row.firstAttemptClean(), row.finalSuccess(), row.failureClass(), row.conservativeUsd(),
                    row.billedUsd(), row.llmCalls(), row.attempt1BodyHashes(), moved.get(row.id()),
                    row.deliveredQuestionCount(), null));
        }
        String newline = "\n";
        Files.writeString(mini.delivered(), String.join(newline, miniLines) + newline);
        Files.writeString(paid.delivered(), String.join(newline, paidKept) + newline);
        stamp(miniReceipt, freezeHash, miniRows, mini);
        stamp(paidReceipt, freezeHash, paidRows, paid);
    }

    private static void rehomeMixed(ResultsPipeline.ArmFiles mini, ResultsPipeline.ArmFiles paid, String freezeHash)
            throws IOException {
        Stage1Receipt miniReceipt = Stage1Receipt.read(mini.receipt());
        Stage1Receipt paidReceipt = Stage1Receipt.read(paid.receipt());
        List<String> miniLines = new ArrayList<>(Files.readAllLines(mini.delivered(), StandardCharsets.UTF_8));
        List<String> paidKept = new ArrayList<>();
        List<Stage1Receipt.CaseRow> miniRows = new ArrayList<>(miniReceipt.cases());
        List<Stage1Receipt.CaseRow> paidRows = new ArrayList<>();
        Map<String, String> moved = new LinkedHashMap<>();
        java.util.Set<String> workflows = java.util.Set.of(WholeRunZeroPairFixtures.TEACHER);
        for (String line : Files.readAllLines(paid.delivered(), StandardCharsets.UTF_8)) {
            ObjectNode node = (ObjectNode) JSON.readTree(line);
            if (!workflows.contains(node.path("workflow").asText())) {
                paidKept.add(line);
                continue;
            }
            node.put("arm", miniReceipt.arm());
            String rewritten = JSON.writeValueAsString(node);
            miniLines.add(rewritten);
            moved.put(node.path("caseId").asText(), FreezeRecord.sha256(rewritten.getBytes(StandardCharsets.UTF_8)));
        }
        for (Stage1Receipt.CaseRow row : paidReceipt.cases()) {
            if (!workflows.contains(row.workflow())) {
                paidRows.add(row);
                continue;
            }
            miniRows.add(new Stage1Receipt.CaseRow(row.id(), row.workflow(), row.manifestRowSha256(), row.state(),
                    row.firstAttemptClean(), row.finalSuccess(), row.failureClass(), row.conservativeUsd(),
                    row.billedUsd(), row.llmCalls(), row.attempt1BodyHashes(), moved.get(row.id()),
                    row.deliveredQuestionCount(), null));
        }
        Files.writeString(mini.delivered(), String.join("\n", miniLines) + "\n");
        Files.writeString(paid.delivered(), String.join("\n", paidKept) + "\n");
        stamp(miniReceipt, freezeHash, miniRows, mini);
        stamp(paidReceipt, freezeHash, paidRows, paid);
    }

    private static void restamp(ResultsPipeline.ArmFiles files, String freezeHash) throws IOException {
        Stage1Receipt receipt = Stage1Receipt.read(files.receipt());
        stamp(receipt, freezeHash, receipt.cases(), files);
    }

    private static void stamp(Stage1Receipt old, String freezeHash, List<Stage1Receipt.CaseRow> rows,
            ResultsPipeline.ArmFiles files) throws IOException {
        new Stage1Receipt(old.head(), freezeHash, old.arm(), old.model(), old.stage(), old.startedAt(),
                old.endedAt(), old.ledgerRecordCount(), old.unreconciled(), old.caseSetSha256(), rows,
                old.triggers(), FreezeRecord.sha256(files.delivered())).write(files.receipt());
    }

    private static FrbRunManifest.Arm arm(ResultsPipeline.ArmFiles files) {
        return new FrbRunManifest.Arm(files.receipt(), files.delivered(), files.recheckReceipt(),
                files.recheckDirectory());
    }

    /**
     * The manifest of the whole run. The two digests are null for the manifest that PRODUCES the files they name
     * (the heads and cost-report modes). The budget manifest holds one PLANNED, owner-authorized ledger whose file
     * does not exist (so the budget checks pass as a pin and identity check with nothing spent).
     */
    static FrbRunManifest.Manifest manifest(Whole whole, String notedHeadsSha256, String costReportSha256)
            throws Exception {
        ResultsPipeline.FrbRunInput run = whole.built().run;
        Path root = whole.built().root;
        Path caps = root.resolve("approved-caps.json");
        Files.writeString(caps, "{\"schema\":1,\"caps\":{\"STAGE_1\":\"1\"}}");
        BudgetManifest.ManifestModel model = new BudgetManifest.ManifestModel(1, null,
                new BudgetManifest.RunIdentity(FreezeRecord.sha256(run.freeze()),
                        FreezeRecord.sha256(run.parameters()), FreezeRecord.sha256(run.mapping())),
                new BigDecimal("10"), List.of(new BudgetManifest.BudgetLine("main", new BigDecimal("10"),
                        List.of("stage-1"))),
                List.of(new BudgetManifest.LedgerEntry("stage-1", BudgetManifest.State.PLANNED, true, "owner-test",
                        root.resolve("stage-1-ledger.jsonl"), caps, FreezeRecord.sha256(caps), null,
                        Map.of(StageCapLedger.Stage.STAGE_1, BigDecimal.ONE))));
        BudgetManifest.Rendered rendered = BudgetManifest.render(model);
        Path budget = root.resolve("budget-manifest.json");
        Files.write(budget, rendered.bytes());
        List<FrbRunManifest.ZeroPair> zeroPairs = new ArrayList<>(whole.exports().all().stream()
                .map(item -> new FrbRunManifest.ZeroPair(item.exportId(), item.exclusionsFile(),
                        item.expectedExclusionsSha256())).toList());
        zeroPairs.sort(java.util.Comparator.comparing(FrbRunManifest.ZeroPair::exportId));
        List<String> referenceArms = new ArrayList<>(List.of(whole.built().miniArm, whole.built().paidArm));
        Collections.sort(referenceArms);
        FrbRunManifest.Facts facts = new FrbRunManifest.Facts("30", "1", "10", "4",
                List.of(whole.built().freshArm), referenceArms);
        return new FrbRunManifest.Manifest(FrbRunManifest.SCHEMA, run.freeze(), run.parameters(), run.mapping(), whole.inventory(),
                whole.inventorySha256(), new TreeMap<>(run.manifests()), arm(run.baselineMini()),
                arm(run.baseline41()), arm(run.candidate()), new TreeMap<>(), run.compatibilityReports(),
                whole.instruments().classADir(),
                run.headCommitTime().toString(), run.ownerDispositions(), run.report(), root.resolve("audits"),
                root.resolve("noted-heads.json"), notedHeadsSha256, root.resolve("cost-report.json"),
                costReportSha256, null, budget, rendered.sha256(), List.of(), facts, zeroPairs, null, null,
                List.of(), List.of());
    }

    /** A copy of a record with one component replaced. */
    @SuppressWarnings("unchecked")
    static <T extends Record> T with(T record, String name, Object value) throws Exception {
        RecordComponent[] components = record.getClass().getRecordComponents();
        Object[] arguments = new Object[components.length];
        Class<?>[] types = new Class<?>[components.length];
        boolean found = false;
        for (int index = 0; index < components.length; index++) {
            boolean match = components[index].getName().equals(name);
            found |= match;
            arguments[index] = match ? value : components[index].getAccessor().invoke(record);
            types[index] = components[index].getType();
        }
        if (!found) throw new IllegalArgumentException("No such component");
        return (T) record.getClass().getDeclaredConstructor(types).newInstance(arguments);
    }

    static Path write(Path file, FrbRunManifest.Manifest manifest) throws IOException {
        Files.writeString(file, FrbRunManifest.render(manifest), StandardCharsets.UTF_8);
        return file;
    }
}
