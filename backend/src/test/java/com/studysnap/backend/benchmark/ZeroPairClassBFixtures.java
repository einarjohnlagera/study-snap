package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.math.BigDecimal;
import com.studysnap.backend.dto.CompanionContent;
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

/**
 * Synthetic FRB run for a zero-pair class-B PRIMARY export with class A sealed (ENG-25c-2a). It starts from
 * FrbPipelineTest's sealed run (two sealed class-A exports, one class-B workflow), rewrites the class-B primary
 * manifest to real fixture rows, commits CLASS_B_PRIMARY in the freeze, re-stamps every receipt against the new
 * freeze and rewrites the class-B rows of the reference and new arms from a Plan. The sealed class-B export of the
 * base run is dropped: its packets, seal, lock, scores and record are never used. The declared file is produced by
 * the real scoped exporter over those receipts.
 */
final class ZeroPairClassBFixtures {
    static final String WORKFLOW = "STUDY_TIP";
    static final String ROUTE = "INTERACTIVE_QUIZ";
    static final String EXPORT_ID = "CLASS_B_PRIMARY";
    static final String SCHEMA_FAILURE = "SCHEMA_OR_PARSE";
    static final String UNKNOWN_FAILURE = "INPUT_COUNT_MISMATCH";
    static final String OPERATIONAL_FAILURE = "HTTP_ERROR";
    private static final String MISSING_ARM = PlacementSidecar.MISSING_ARM_OUTPUT;
    private static final String PRIMARY_MANIFEST = "classB.primary";
    private static final String NEWLINE = "\n";
    private static final String STRATUM = "synthetic";
    private static final String ADVICE = "Useful study advice.";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private ZeroPairClassBFixtures() {}

    /** A class-B arm output: usable text, a failure of one class, or a usable output that is not text. */
    enum Kind { GOOD, NOT_TEXT, FAILED, UNKNOWN_FAILED, OPERATIONAL_FAILED }

    @FunctionalInterface interface Plan { Kind kind(boolean freshArm, int index); }

    /** The new arm fails every fixture by a receipt-established class; the reference arm delivers. */
    static final Plan FRESH_FAILS = (fresh, index) -> fresh ? Kind.FAILED : Kind.GOOD;
    static final Plan FRESH_UNKNOWN = (fresh, index) -> fresh ? Kind.UNKNOWN_FAILED : Kind.GOOD;
    static final Plan FRESH_OPERATIONAL = (fresh, index) -> fresh ? Kind.OPERATIONAL_FAILED : Kind.GOOD;
    /** Only the reference arm fails: still unpaired, but not a new-arm failure. */
    static final Plan REFERENCE_FAILS = (fresh, index) -> fresh ? Kind.GOOD : Kind.FAILED;

    private record ArmBase(ResultsPipeline.ArmFiles files, Stage1Receipt receipt, List<String> lines) {}

    static final class Built {
        final Path root;
        final FrbPipelineTest.Fixture base;
        final List<String> ids;
        final String freshArm;
        final PlacementSecret secret = PlacementSecretTest.fixed();
        ResultsPipeline.FrbRunInput run;
        private final Map<String, String> rowHashes;
        final Map<String, String> workflowById;
        private final ArmBase mini;
        private final ArmBase reference;
        private final ArmBase fresh;
        private final String freezeHash;
        private final String caseSetHash;

        private Built(Path root, FrbPipelineTest.Fixture base, List<String> ids, String freshArm,
                Map<String, String> rowHashes, Map<String, String> workflowById, ArmBase mini, ArmBase reference, ArmBase fresh,
                String freezeHash, String caseSetHash, ResultsPipeline.FrbRunInput run) {
            this.root = root; this.base = base; this.ids = ids; this.freshArm = freshArm; this.rowHashes = rowHashes;
            this.workflowById = workflowById;
            this.mini = mini; this.reference = reference; this.fresh = fresh; this.freezeHash = freezeHash;
            this.caseSetHash = caseSetHash; this.run = run;
        }

        /** Rewrites the reference and new arms' class-B rows and delivered outputs from {@code plan}. */
        void apply(Plan plan) throws Exception {
            ResultsPipeline.ArmFiles referenceFiles = write(reference, false, plan);
            ResultsPipeline.ArmFiles freshFiles = write(fresh, true, plan);
            run = new ResultsPipeline.FrbRunInput(run.repoRoot(), run.freeze(), run.parameters(), run.mapping(),
                    run.manifests(), run.baselineMini(), referenceFiles, freshFiles, run.reserves(),
                    run.compatibilityReports(), run.headCommitTime(), run.ownerDispositions(), run.report(),
                    run.synthetic());
        }

        List<ClassABlindPacketExport.ArmSource> sources() {
            return List.of(source(run.baselineMini()), source(run.baseline41()), source(run.candidate()));
        }

        Map<String, ClassBScoreAggregator.Arm> labels() {
            return Map.of(ScopedClassBFixtureBuilder.MINI, ClassBScoreAggregator.Arm.BASELINE,
                    ScopedClassBFixtureBuilder.PAID, ClassBScoreAggregator.Arm.BASELINE,
                    freshArm, ClassBScoreAggregator.Arm.CANDIDATE);
        }

        private static ClassABlindPacketExport.ArmSource source(ResultsPipeline.ArmFiles files) {
            RecheckReceipt rechecks = files.recheckReceipt() == null ? null : RecheckReceipt.read(files.recheckReceipt());
            return new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(files.receipt()), files.delivered(),
                    rechecks, rechecks == null ? null : files.recheckDirectory());
        }

        Path manifest() { return run.manifests().get(PRIMARY_MANIFEST); }

        /** The real scoped class-B exporter over the run's current arm files; the output is a fresh directory. */
        ClassBBlindPacketExport.ScopedExport export(Path output) throws Exception {
            return ClassBBlindPacketExport.exportScoped(sources(), labels(), output.resolve("packets"),
                    output.resolve("arm.jsonl"), run.freeze(), manifest(), secret);
        }

        ZeroPairExports.Declaration declare(ClassBBlindPacketExport.ScopedExport export) {
            return new ZeroPairExports.Declaration(EXPORT_ID, export.exclusionsFile(), export.exclusionsSha256());
        }

        /** The run's class-A facts with the class-B scope as excluded cases, all drawn flags false. */
        FrbEvidenceBundle bundle() {
            AdjudicatedLoaded prior = base.frb().bundle().evidence();
            Map<String, AdjudicatedFacts> facts = new LinkedHashMap<>();
            prior.byCaseArm().forEach((identity, fact) -> {
                if (!ids.contains(identity.substring(0, identity.indexOf('\u0000')))) facts.put(identity, fact);
            });
            Set<String> excluded = new LinkedHashSet<>(prior.excludedCaseIds());
            Map<String, Integer> widths = new LinkedHashMap<>(prior.requestedQuestionsByCaseId());
            Map<String, String> reasons = new LinkedHashMap<>(prior.excludedReasons());
            for (String id : ids) {
                excluded.add(id);
                widths.put(id, 1);
                reasons.put(id, MISSING_ARM);
            }
            Map<String, Boolean> flags = new LinkedHashMap<>();
            workflowById.values().forEach(workflow -> flags.put(workflow, false));
            return new FrbEvidenceBundle(new AdjudicatedLoaded(facts, excluded, widths, reasons), widths,
                    flags, Set.of());
        }

        /** The class-A primaries only: the base run's class-B primary is dropped. */
        List<ResultsPipeline.PrimaryExport> classAPrimaries() {
            List<ResultsPipeline.PrimaryExport> all = base.frb().provenance().primaries();
            return List.copyOf(all.subList(0, all.size() - 1));
        }

        ResultsPipeline.PrimaryExport baseClassBPrimary() { return base.frb().provenance().primaries().getLast(); }

        ResultsPipeline.FrbInput frb(FrbEvidenceBundle bundle, List<ZeroPairExports.Declaration> declarations,
                Map<String, FrbClassificationInput> classifications) {
            return new ResultsPipeline.FrbInput(bundle, null, null,
                    new ResultsPipeline.ProvenanceLogs(classAPrimaries(), Map.of(), declarations), classifications);
        }

        /** Operator properties for a class-b-primary export of the current arm files into {@code output}. */
        Map<String, String> operatorProperties(Path output) throws Exception {
            Path secretFile = root.resolve("operator-secret.bin");
            if (!Files.exists(secretFile)) Files.write(secretFile, secret.raw());
            Map<String, String> props = new HashMap<>();
            props.put("repo", StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath().toString());
            props.put("mode", "class-b-primary");
            props.put("freeze", run.freeze().toString());
            props.put("freezeSha256", FreezeRecord.sha256(run.freeze()));
            props.put("manifest", manifest().toString());
            props.put("secret", secretFile.toString());
            props.put("packets", output.resolve("packets").toString());
            props.put("armKey", output.resolve("arm.jsonl").toString());
            props.put("exportId", EXPORT_ID);
            props.put("confirm", EXPORT_ID.replace(':', '-'));
            ResultsPipeline.ArmFiles[] arms = {run.baselineMini(), run.baseline41(), run.candidate()};
            for (int index = 0; index < arms.length; index++) {
                Stage1Receipt receipt = Stage1Receipt.read(arms[index].receipt());
                props.put("receipt." + (index + 1), arms[index].receipt().toString());
                props.put("delivered." + (index + 1), arms[index].delivered().toString());
                props.put("armLabel." + receipt.arm(), labels().get(receipt.arm()).name());
            }
            return props;
        }

        private ResultsPipeline.ArmFiles write(ArmBase source, boolean freshArm, Plan plan) throws Exception {
            Stage1Receipt old = source.receipt();
            List<Stage1Receipt.CaseRow> rows = new ArrayList<>(old.cases());
            List<String> outputs = new ArrayList<>(source.lines());
            for (int index = 0; index < ids.size(); index++) {
                String id = ids.get(index);
                Kind kind = plan.kind(freshArm, index);
                boolean failed = kind == Kind.FAILED || kind == Kind.UNKNOWN_FAILED || kind == Kind.OPERATIONAL_FAILED;
                String failure = kind == Kind.UNKNOWN_FAILED ? UNKNOWN_FAILURE
                        : kind == Kind.OPERATIONAL_FAILED ? OPERATIONAL_FAILURE : SCHEMA_FAILURE;
                JsonNode content = failed ? null : kind == Kind.NOT_TEXT ? JSON.valueToTree(7) : JSON.valueToTree(ADVICE);
                CaseArmOutcome.State state = failed ? CaseArmOutcome.State.FAILED : CaseArmOutcome.State.COMPLETE;
                String line = JSON.writeValueAsString(new DeliveredOutputs.Line(id, workflowById.get(id), old.arm(),
                        rowHashes.get(id), 0, state, failed ? failure : null, content));
                outputs.removeIf(existing -> existing.contains("\"caseId\":\"" + id + "\""));
                rows.removeIf(existing -> id.equals(existing.id()));
                outputs.add(line);
                List<Stage1Receipt.Signal> signals = failed && kind == Kind.UNKNOWN_FAILED ? List.of()
                        : List.of(new Stage1Receipt.Signal(!failed ? "SUCCESS" : failure, 1, 1,
                                kind == Kind.OPERATIONAL_FAILED ? 500 : 200));
                rows.add(new Stage1Receipt.CaseRow(id, workflowById.get(id), rowHashes.get(id), state, !failed, !failed,
                        failed ? failure : null, BigDecimal.ZERO, BigDecimal.ZERO, signals, List.of("body"),
                        FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)), null, null));
            }
            Files.writeString(source.files().delivered(), String.join(NEWLINE, outputs) + NEWLINE);
            new Stage1Receipt(old.head(), freezeHash, old.arm(), old.model(), old.stage(), old.startedAt(),
                    old.endedAt(), old.ledgerRecordCount(), old.unreconciled(), caseSetHash, rows, old.triggers(),
                    FreezeRecord.sha256(source.files().delivered())).write(source.files().receipt());
            return new ResultsPipeline.ArmFiles(source.files().receipt(), source.files().delivered(), null, null);
        }
    }

    private static ClassBCaseManifest.Case fixture(String id) {
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP, STRATUM, false,
                LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null);
    }

    static final String ASK_WORKFLOW = "ASK_COMPANION";
    static final String CRITIQUE_ROUTE = "CRITIQUE";

    private static ClassBCaseManifest.Case askFixture(String id) {
        var companion = new CompanionContent("Overview", "Strategy", "Mistakes", "Resources", List.of(), List.of());
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.ASK_COMPANION, STRATUM, false, null, null,
                null, null, companion, List.of(), "Current question?", true, null, null);
    }

    private static void detached(Path file) throws Exception {
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
    }

    private static ArmBase armBase(ResultsPipeline.ArmFiles files) throws Exception {
        return new ArmBase(files, Stage1Receipt.read(files.receipt()), new ArrayList<>(Files.readAllLines(files.delivered())));
    }

    /** {@code cases} class-B primary fixtures, both baseline and new-arm rows written by {@code plan}. */
    static Built build(Path temp, int cases, Plan plan) throws Exception {
        return build(temp, cases, plan, 0);
    }

    /**
     * With {@code askCases} above zero the run also freezes ASK_COMPANION as a second class-B workflow, alone on
     * route CRITIQUE (a class-B-only route), as ClassBWholeExcludedFrbPipelineTest.setup does.
     */
    static Built build(Path temp, int cases, Plan plan, int askCases) throws Exception {
        Path root = Files.createDirectories(temp.toRealPath().resolve("zero-pair-b-" + System.nanoTime()));
        FrbPipelineTest source = new FrbPipelineTest();
        source.temp = root.resolve("source");
        FrbPipelineTest.Fixture base = source.fixture(false, 0, 1, false, false, cases, List.of());
        ResultsPipeline.FrbRunInput original = base.run();
        Path manifest = original.manifests().get(PRIMARY_MANIFEST);
        List<String> ids = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        Map<String, String> hashes = new LinkedHashMap<>();
        Map<String, String> workflowById = new LinkedHashMap<>();
        for (int index = 0; index < cases; index++) {
            String id = index == 0 ? "tip" : "tip-" + index;
            String line = IntegritySupport.JSON.writeValueAsString(fixture(id));
            ids.add(id);
            lines.add(line);
            hashes.put(id, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
            workflowById.put(id, WORKFLOW);
        }
        for (int index = 0; index < askCases; index++) {
            String id = "ask-" + index;
            String line = IntegritySupport.JSON.writeValueAsString(askFixture(id));
            ids.add(id);
            lines.add(line);
            hashes.put(id, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
            workflowById.put(id, ASK_WORKFLOW);
        }
        if (askCases > 0) addAskWorkflow(original, askCases);
        Files.writeString(manifest, String.join(NEWLINE, lines) + NEWLINE);
        ClassBCaseManifest.loadRows(manifest);

        PlacementSecret secret = PlacementSecretTest.fixed();
        FreezeRecord old = FreezeRecord.load(original.freeze());
        Map<String, String> manifests = new HashMap<>(old.manifests());
        manifests.put(manifest.toAbsolutePath().toString(), FreezeRecord.sha256(manifest));
        Map<String, FreezeRecord.Arm> arms = new HashMap<>(old.arms());
        Map<String, BigDecimal> costs = new HashMap<>(old.costForecastUsdPerDeliveredCase());
        Map<String, String> routeArms = new HashMap<>(old.baselineModelsByRoute());
        Map<String, String> suites = new LinkedHashMap<>(old.compatibilitySuites());
        String parametersSha = old.parametersSha256();
        if (askCases > 0) {
            arms.clear();
            old.arms().forEach((name, arm) -> {
                List<String> names = new ArrayList<>(arm.workflows());
                if (names.contains(WORKFLOW)) names.add(ASK_WORKFLOW);
                arms.put(name, new FreezeRecord.Arm(arm.model(), names));
            });
            costs.put(ASK_WORKFLOW, BigDecimal.ONE);
            routeArms.put(CRITIQUE_ROUTE, old.arms().get(Stage1Receipt.read(original.baseline41().receipt()).arm())
                    .model());
            String suite = suites.entrySet().stream().filter(entry -> WORKFLOW.equals(entry.getValue()))
                    .findFirst().orElseThrow().getKey();
            suites.put(suite, ASK_WORKFLOW);
            parametersSha = FreezeRecord.sha256(original.parameters());
        }
        FreezeRecord updated = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(), parametersSha,
                manifests, old.prompts(), arms, routeArms, old.ownerApprovalDate(),
                old.recheckEligibleFailureClasses(), old.evidenceMappingSha256(), suites,
                costs, Map.of(EXPORT_ID, secret.commitment()));
        Files.write(original.freeze(), JSON.writeValueAsBytes(updated));
        detached(original.freeze());
        String freezeHash = FreezeRecord.sha256(original.freeze());
        String caseSetHash = ResultsPipeline.caseSetHash(ResultsPipeline.loadCases(original.manifests(),
                FreezeRecord.load(original.freeze())));
        // The base run's class-B rows carry the old manifest hash: every arm is rebuilt against the new one.
        Built built = new Built(root, base, List.copyOf(ids), Stage1Receipt.read(original.candidate().receipt()).arm(),
                Map.copyOf(hashes), Map.copyOf(workflowById), armBase(original.baselineMini()), armBase(original.baseline41()),
                armBase(original.candidate()), freezeHash, caseSetHash, original);
        // Mini carries no class-B row; it only needs the new freeze and case-set hash.
        Stage1Receipt mini = built.mini.receipt();
        new Stage1Receipt(mini.head(), freezeHash, mini.arm(), mini.model(), mini.stage(), mini.startedAt(),
                mini.endedAt(), mini.ledgerRecordCount(), mini.unreconciled(), caseSetHash, mini.cases(),
                mini.triggers(), FreezeRecord.sha256(built.mini.files().delivered())).write(built.mini.files().receipt());
        built.apply(plan);
        return built;
    }

    private static void addAskWorkflow(ResultsPipeline.FrbRunInput original, int askCases) throws Exception {
        com.fasterxml.jackson.databind.node.ObjectNode gates = (com.fasterxml.jackson.databind.node.ObjectNode)
                IntegritySupport.JSON.readTree(original.parameters().toFile());
        var workflows = (com.fasterxml.jackson.databind.node.ObjectNode) gates.path("workflows");
        var added = ((com.fasterxml.jackson.databind.node.ObjectNode) workflows.path(WORKFLOW)).deepCopy();
        added.put("primarySize", askCases);
        added.put("route", CRITIQUE_ROUTE);
        workflows.set(ASK_WORKFLOW, added);
        ((com.fasterxml.jackson.databind.node.ObjectNode) gates.path("routes")).set(CRITIQUE_ROUTE,
                IntegritySupport.JSON.valueToTree(Map.of("margin", 0, "workflows", List.of(ASK_WORKFLOW))));
        ((com.fasterxml.jackson.databind.node.ArrayNode) gates.path("frb").path("classBWorkflows")).add(ASK_WORKFLOW);
        Files.write(original.parameters(), IntegritySupport.JSON.writeValueAsBytes(gates));
        detached(original.parameters());
        Files.write(original.repoRoot().resolve(
                "backend/src/test/java/com/studysnap/backend/benchmark/frozen-route-gates.json"),
                Files.readAllBytes(original.parameters()));
    }

    static Set<String> sorted(List<String> ids) { return new java.util.TreeSet<>(ids); }
}
