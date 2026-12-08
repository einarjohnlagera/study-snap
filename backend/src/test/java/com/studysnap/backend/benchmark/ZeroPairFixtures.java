package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.entity.LearnerLevel;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Synthetic FRB run for zero-pair class-A exports (ENG-25c-1a). It starts from FrbPipelineTest's sealed run
 * (two sealed class-A cases on the free reference arm, one class-B case) and adds one more class-A workflow
 * mapped to the paid reference arm, whose cases are the zero-pair scope. Per-arm, per-case outcomes are
 * chosen by a Plan and can be rewritten after an export so the run's receipts differ from a declared file.
 * Mirrors ClassBWholeExcludedFrbPipelineTest's freeze, manifest, parameter and receipt rewriting.
 */
final class ZeroPairFixtures {
    static final String WORKFLOW = "TEACHER_QUIZ";
    static final String ROUTE = "CRITIQUE";
    static final String REFERENCE_ARM = "BASELINE_41";
    static final String SCHEMA_FAILURE = "SCHEMA_OR_PARSE";
    static final String UNKNOWN_FAILURE = "INPUT_COUNT_MISMATCH";
    static final String OPERATIONAL_FAILURE = "HTTP_ERROR";
    private static final String MISSING_ARM = PlacementSidecar.MISSING_ARM_OUTPUT;
    private static final String PARAMS = "backend/src/test/java/com/studysnap/backend/benchmark/frozen-route-gates.json";
    private static final String NEWLINE = "\n";
    private static final String SYNTHETIC = "synthetic";
    private static final String BIOLOGY = "Biology";
    private static final String PRIMARY_MANIFEST = "classA.primary";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private ZeroPairFixtures() {}

    enum Kind { GOOD, MALFORMED, FAILED, UNKNOWN_FAILED, OPERATIONAL_FAILED, RECHECKED }

    @FunctionalInterface interface Plan { Kind kind(boolean freshArm, int index); }

    /** Fresh arm fails every case by a receipt-established class; the reference arm delivers. */
    static final Plan FRESH_FAILS = (fresh, index) -> fresh ? Kind.FAILED : Kind.GOOD;
    static final Plan ALL_GOOD = (fresh, index) -> Kind.GOOD;

    private record ArmBase(ResultsPipeline.ArmFiles files, Stage1Receipt receipt, List<String> lines) {}

    static final class Built {
        final Path root;
        final FrbPipelineTest.Fixture base;
        final List<String> ids;
        final int width;
        final String freshArm;
        final String exportId;
        final PlacementSecret secret = PlacementSecretTest.fixed();
        ResultsPipeline.FrbRunInput run;
        private final Map<String, String> rowHashes;
        private final ArmBase mini;
        private final ArmBase reference;
        private final ArmBase fresh;
        private final String freezeHash;
        private final String caseSetHash;

        private Built(Path root, FrbPipelineTest.Fixture base, List<String> ids, int width, String freshArm,
                String exportId, Map<String, String> rowHashes, ArmBase mini, ArmBase reference, ArmBase fresh,
                String freezeHash, String caseSetHash, ResultsPipeline.FrbRunInput run) {
            this.root = root; this.base = base; this.ids = ids; this.width = width; this.freshArm = freshArm;
            this.exportId = exportId; this.rowHashes = rowHashes; this.mini = mini; this.reference = reference;
            this.fresh = fresh; this.freezeHash = freezeHash; this.caseSetHash = caseSetHash; this.run = run;
        }

        /** Rewrites the reference and fresh arms' receipts and delivered outputs for the zero-pair cases. */
        void apply(Plan plan) throws Exception {
            ResultsPipeline.ArmFiles miniFiles = write(mini, false, false, plan);
            ResultsPipeline.ArmFiles referenceFiles = write(reference, true, false, plan);
            ResultsPipeline.ArmFiles freshFiles = write(fresh, true, true, plan);
            run = new ResultsPipeline.FrbRunInput(run.repoRoot(), run.freeze(), run.parameters(), run.mapping(),
                    run.manifests(), miniFiles, referenceFiles, freshFiles, run.reserves(),
                    run.compatibilityReports(), run.headCommitTime(), run.ownerDispositions(), run.report(),
                    run.synthetic());
        }

        ClassABlindPacketExport.ArmSource referenceSource() {
            return source(run.baseline41());
        }

        ClassABlindPacketExport.ArmSource freshSource() {
            return source(run.candidate());
        }

        private static ClassABlindPacketExport.ArmSource source(ResultsPipeline.ArmFiles files) {
            RecheckReceipt rechecks = files.recheckReceipt() == null ? null : RecheckReceipt.read(files.recheckReceipt());
            return new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(files.receipt()), files.delivered(),
                    rechecks, rechecks == null ? null : files.recheckDirectory());
        }

        Path manifest() { return run.manifests().get(PRIMARY_MANIFEST); }

        /** The real scoped exporter over the run's current arm files; output is a fresh directory. */
        ClassABlindPacketExport.Export export(Path output) throws Exception {
            return ClassABlindPacketExport.exportScoped(referenceSource(), freshSource(), REFERENCE_ARM, freshArm,
                    output.resolve("packets"), output.resolve("arm.jsonl"), run.freeze(), manifest(), exportId,
                    secret);
        }

        ZeroPairExports.Declaration declare(ClassABlindPacketExport.Export export) {
            return new ZeroPairExports.Declaration(exportId, export.exclusions(), export.exclusionsSha256());
        }

        /** The sealed run's bundle plus the zero-pair scope as excluded cases with the given reasons. */
        FrbEvidenceBundle bundle(Map<String, String> reasons) {
            AdjudicatedLoaded prior = base.frb().bundle().evidence();
            Set<String> excluded = new LinkedHashSet<>(prior.excludedCaseIds());
            Map<String, Integer> widths = new LinkedHashMap<>(prior.requestedQuestionsByCaseId());
            Map<String, String> allReasons = new LinkedHashMap<>(prior.excludedReasons());
            for (String id : ids) {
                excluded.add(id);
                widths.put(id, width);
            }
            allReasons.putAll(reasons);
            return new FrbEvidenceBundle(new AdjudicatedLoaded(prior.byCaseArm(), excluded, widths, allReasons),
                    widths, base.frb().bundle().reserveDrawnByWorkflow(), Set.of());
        }

        Map<String, String> missingReasons() {
            Map<String, String> reasons = new LinkedHashMap<>();
            ids.forEach(id -> reasons.put(id, MISSING_ARM));
            return reasons;
        }

        ResultsPipeline.FrbInput frb(FrbEvidenceBundle bundle, List<ZeroPairExports.Declaration> declarations,
                Map<String, FrbClassificationInput> classifications) {
            ResultsPipeline.FrbInput prior = base.frb();
            return new ResultsPipeline.FrbInput(bundle, prior.reserveRecordFile(), prior.verification(),
                    new ResultsPipeline.ProvenanceLogs(prior.provenance().primaries(),
                            prior.provenance().reserves(), declarations), classifications);
        }

        /** Operator properties for a class-a export of the current arm files into {@code output}. */
        Map<String, String> operatorProperties(Path output) throws Exception {
            Path secretFile = root.resolve("operator-secret.bin");
            if (!Files.exists(secretFile)) Files.write(secretFile, secret.raw());
            Map<String, String> props = new HashMap<>();
            props.put("repo", StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath().toString());
            props.put("mode", "class-a");
            props.put("freeze", run.freeze().toString());
            props.put("freezeSha256", FreezeRecord.sha256(run.freeze()));
            props.put("manifest", manifest().toString());
            props.put("secret", secretFile.toString());
            props.put("packets", output.resolve("packets").toString());
            props.put("armKey", output.resolve("arm.jsonl").toString());
            props.put("exportId", exportId);
            props.put("confirm", exportId.replace(':', '-'));
            ResultsPipeline.ArmFiles[] arms = {run.baseline41(), run.candidate()};
            for (int index = 0; index < arms.length; index++) {
                props.put("receipt." + (index + 1), arms[index].receipt().toString());
                props.put("delivered." + (index + 1), arms[index].delivered().toString());
                if (arms[index].recheckReceipt() != null) {
                    props.put("recheck." + (index + 1), arms[index].recheckReceipt().toString());
                    props.put("recheckDir." + (index + 1), arms[index].recheckDirectory().toString());
                }
            }
            return props;
        }

        private ResultsPipeline.ArmFiles write(ArmBase source, boolean addCases, boolean freshArm, Plan plan)
                throws Exception {
            Stage1Receipt old = source.receipt();
            List<Stage1Receipt.CaseRow> rows = new ArrayList<>(old.cases());
            List<String> outputs = new ArrayList<>(source.lines());
            List<RecheckReceipt.Case> rechecks = new ArrayList<>();
            Path recheckDirectory = root.resolve("rechecks-" + old.arm());
            if (addCases) for (int index = 0; index < ids.size(); index++) {
                String id = ids.get(index);
                Kind kind = plan.kind(freshArm, index);
                boolean failed = kind == Kind.FAILED || kind == Kind.UNKNOWN_FAILED
                        || kind == Kind.OPERATIONAL_FAILED || kind == Kind.RECHECKED;
                String failure = kind == Kind.UNKNOWN_FAILED ? UNKNOWN_FAILURE
                        : kind == Kind.OPERATIONAL_FAILED ? OPERATIONAL_FAILURE : SCHEMA_FAILURE;
                JsonNode content = failed ? null : questions(id, width, kind == Kind.MALFORMED);
                CaseArmOutcome.State state = failed ? CaseArmOutcome.State.FAILED : CaseArmOutcome.State.COMPLETE;
                String line = JSON.writeValueAsString(new DeliveredOutputs.Line(id, WORKFLOW, old.arm(),
                        rowHashes.get(id), 0, state, failed ? failure : null, content));
                outputs.add(line);
                List<Stage1Receipt.Signal> signals = failed && kind == Kind.UNKNOWN_FAILED ? List.of()
                        : List.of(new Stage1Receipt.Signal(!failed ? "SUCCESS" : failure, 1, 1,
                                kind == Kind.OPERATIONAL_FAILED ? 500 : 200));
                rows.add(new Stage1Receipt.CaseRow(id, WORKFLOW, rowHashes.get(id), state, !failed, !failed,
                        failed ? failure : null, BigDecimal.ZERO, BigDecimal.ZERO, signals, List.of("body"),
                        FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)), null, null));
                if (kind == Kind.RECHECKED) rechecks.add(recheck(id, old.arm(), recheckDirectory));
            }
            Files.writeString(source.files().delivered(), String.join(NEWLINE, outputs) + NEWLINE);
            new Stage1Receipt(old.head(), freezeHash, old.arm(), old.model(), old.stage(), old.startedAt(),
                    old.endedAt(), old.ledgerRecordCount(), old.unreconciled(), caseSetHash, rows, old.triggers(),
                    FreezeRecord.sha256(source.files().delivered())).write(source.files().receipt());
            if (rechecks.isEmpty()) return new ResultsPipeline.ArmFiles(source.files().receipt(),
                    source.files().delivered(), null, null);
            Path receiptFile = recheckDirectory.resolve("receipt.json");
            new RecheckReceipt(old.head(), freezeHash, old.arm(), old.model(), Set.of(SCHEMA_FAILURE), rechecks,
                    caseSetHash).write(receiptFile);
            return new ResultsPipeline.ArmFiles(source.files().receipt(), source.files().delivered(),
                    receiptFile, recheckDirectory);
        }

        private RecheckReceipt.Case recheck(String id, String arm, Path directory) throws Exception {
            List<RecheckReceipt.Repeat> repeats = new ArrayList<>();
            for (int index = 1; index <= 2; index++) {
                String line = JSON.writeValueAsString(new DeliveredOutputs.Line(id, WORKFLOW, arm,
                        rowHashes.get(id), index, CaseArmOutcome.State.COMPLETE, null,
                        questions(id + "-again", width, false)));
                Path output = directory.resolve(id).resolve("recheck-" + index).resolve("delivered-outputs.jsonl");
                Files.createDirectories(output.getParent());
                Files.writeString(output, line + NEWLINE);
                repeats.add(new RecheckReceipt.Repeat(index, null, RouteVerdictCalculator.Evidence.SCORED, null,
                        FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)), FreezeRecord.sha256(output)));
            }
            return new RecheckReceipt.Case(id, SCHEMA_FAILURE, repeats);
        }
    }

    static JsonNode questions(String label, int count, boolean malformed) {
        ArrayNode array = IntegritySupport.JSON.createArrayNode();
        for (int index = 0; index < count; index++) {
            ObjectNode question = IntegritySupport.JSON.createObjectNode()
                    .put("question", label + " question " + index)
                    .put("explanation", label + " explanation " + index).put("correctIndex", 0);
            question.putArray("choices").add("answer").add("other 1").add("other 2").add("other 3");
            if (malformed && index == 0) question.remove("explanation");
            array.add(question);
        }
        return array;
    }

    private static ClassACaseManifest.Case fixture(String id, int width) {
        var source = new ClassACaseManifest.Source("Cells", "Cells have membranes.", "Membrane",
                List.of("membrane"), List.of("cells"), BIOLOGY, BIOLOGY, null, LearnerLevel.COLLEGE);
        return new ClassACaseManifest.Case(id, ClassACaseManifest.Workflow.TEACHER_QUIZ, SYNTHETIC,
                LearnerLevel.COLLEGE, null, BIOLOGY, false, List.of(source), width, null, false, null);
    }

    private static void detached(Path file) throws Exception {
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
    }

    private static ArmBase armBase(ResultsPipeline.ArmFiles files) throws Exception {
        return new ArmBase(files, Stage1Receipt.read(files.receipt()), new ArrayList<>(Files.readAllLines(files.delivered())));
    }

    /** {@code cases} zero-pair-scope cases of the given width, all arms written by {@code plan}. */
    static Built build(Path temp, int cases, int width, Plan plan) throws Exception {
        Path root = Files.createDirectories(temp.toRealPath().resolve("zero-pair-" + System.nanoTime()));
        FrbPipelineTest source = new FrbPipelineTest();
        source.temp = root.resolve("source");
        FrbPipelineTest.Fixture base = source.fixture(false, 0);
        ResultsPipeline.FrbRunInput original = base.run();
        ObjectNode gates = (ObjectNode) IntegritySupport.JSON.readTree(original.parameters().toFile());
        ObjectNode workflows = (ObjectNode) gates.path("workflows");
        ObjectNode added = ((ObjectNode) workflows.path("NOTE_ADAPTIVE")).deepCopy();
        added.put("primarySize", cases);
        added.put("route", ROUTE);
        workflows.set(WORKFLOW, added);
        ((ObjectNode) gates.path("routes")).set(ROUTE,
                IntegritySupport.JSON.valueToTree(Map.of("margin", 0, "workflows", List.of(WORKFLOW))));
        Files.write(original.parameters(), IntegritySupport.JSON.writeValueAsBytes(gates));
        detached(original.parameters());
        Files.write(original.repoRoot().resolve(PARAMS), Files.readAllBytes(original.parameters()));

        Path manifest = original.manifests().get(PRIMARY_MANIFEST);
        List<String> manifestLines = new ArrayList<>(Files.readAllLines(manifest));
        List<String> ids = new ArrayList<>();
        Map<String, String> hashes = new LinkedHashMap<>();
        for (int index = 0; index < cases; index++) {
            String id = "zp-" + index;
            String line = JSON.writeValueAsString(fixture(id, width));
            manifestLines.add(line);
            ids.add(id);
            hashes.put(id, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(manifest, String.join(NEWLINE, manifestLines) + NEWLINE);

        ArmBase mini = armBase(original.baselineMini());
        ArmBase reference = armBase(original.baseline41());
        ArmBase fresh = armBase(original.candidate());
        if (!REFERENCE_ARM.equals(reference.receipt().arm())) throw new IllegalStateException("reference arm");
        String freshArm = fresh.receipt().arm();
        String exportId = "CLASS_A:" + REFERENCE_ARM + "-" + freshArm;
        PlacementSecret secret = PlacementSecretTest.fixed();
        FreezeRecord old = FreezeRecord.load(original.freeze());
        Map<String, String> manifests = new HashMap<>(old.manifests());
        manifests.put(manifest.toAbsolutePath().toString(), FreezeRecord.sha256(manifest));
        Map<String, FreezeRecord.Arm> arms = new HashMap<>();
        old.arms().forEach((name, arm) -> {
            List<String> names = new ArrayList<>(arm.workflows());
            if (name.equals(REFERENCE_ARM) || name.equals(freshArm)) names.add(WORKFLOW);
            arms.put(name, new FreezeRecord.Arm(arm.model(), names));
        });
        Map<String, BigDecimal> costs = new HashMap<>(old.costForecastUsdPerDeliveredCase());
        costs.put(WORKFLOW, BigDecimal.ONE);
        Map<String, String> routeArms = new HashMap<>(old.baselineModelsByRoute());
        routeArms.put(ROUTE, old.arms().get(REFERENCE_ARM).model());
        Map<String, String> suites = new LinkedHashMap<>(old.compatibilitySuites());
        String suite = suites.entrySet().stream().filter(entry -> "NOTE_ADAPTIVE".equals(entry.getValue()))
                .map(Map.Entry::getKey).sorted().reduce((first, last) -> last).orElseThrow();
        suites.put(suite, WORKFLOW);
        FreezeRecord updated = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(),
                FreezeRecord.sha256(original.parameters()), manifests, old.prompts(), arms, routeArms,
                old.ownerApprovalDate(), old.recheckEligibleFailureClasses(), old.evidenceMappingSha256(), suites,
                costs, Map.of(exportId, secret.commitment()));
        Files.write(original.freeze(), JSON.writeValueAsBytes(updated));
        detached(original.freeze());
        String freezeHash = FreezeRecord.sha256(original.freeze());
        String caseSetHash = ResultsPipeline.caseSetHash(ResultsPipeline.loadCases(original.manifests(),
                FreezeRecord.load(original.freeze())));
        Built built = new Built(root, base, List.copyOf(ids), width, freshArm, exportId, Map.copyOf(hashes),
                mini, reference, fresh, freezeHash, caseSetHash, new ResultsPipeline.FrbRunInput(original.repoRoot(),
                        original.freeze(), original.parameters(), original.mapping(), original.manifests(),
                        original.baselineMini(), original.baseline41(), original.candidate(), original.reserves(),
                        original.compatibilityReports(), original.headCommitTime(), original.ownerDispositions(),
                        root.resolve("zero-pair-report.json"), original.synthetic()));
        built.apply(plan);
        return built;
    }

    static Set<String> sorted(List<String> ids) { return new TreeSet<>(ids); }
}
