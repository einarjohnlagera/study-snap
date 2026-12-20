package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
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

/**
 * Synthetic FRB run for a WHOLE run in which every export is zero-pair (ENG-25c-2b): both class-A exports
 * (NOTE_ADAPTIVE on the free reference arm, TEACHER_QUIZ on the paid reference arm) and the class-B primary
 * (STUDY_TIP). It starts from FrbPipelineTest's sealed run only for its frozen files, receipts and manifests; none
 * of that run's seals, locks, scores or keys is used and this class opens no key. It composes the techniques of
 * ZeroPairFixtures and ZeroPairClassBFixtures: the manifests grow to the requested sizes, the frozen spot-check plan
 * is pinned with a stem for EVERY class-A workflow, the freeze is written ONCE after every manifest and parameter
 * edit holding every declared non-reserve id with its own distinct placement secret, every receipt is re-stamped
 * against that freeze, and every frozen workflow's rows are rewritten from a per-workflow Plan. With
 * {@code zeroClassB == false} the class-B rows, manifest and sealed export of the base run are kept (the caller
 * builds the sealed class-B sources). Exports are produced by the real scoped exporters.
 */
final class WholeRunZeroPairFixtures {
    static final String NOTE = "NOTE_ADAPTIVE";
    static final String TEACHER = "TEACHER_QUIZ";
    static final String TIP = "STUDY_TIP";
    static final String ROUTE = "INTERACTIVE_QUIZ";
    static final String SECOND_ROUTE = "CRITIQUE";
    static final String CLASS_B_ID = "CLASS_B_PRIMARY";
    static final String SCHEMA_FAILURE = "SCHEMA_OR_PARSE";
    static final String UNKNOWN_FAILURE = "INPUT_COUNT_MISMATCH";
    static final String SPOT_PLAN = "classA.spotCheckPlan";
    static final String PRIMARY_MANIFEST = "classA.primary";
    static final String CLASS_B_MANIFEST = "classB.primary";
    static final KeyDefectWorkload.Parameters WORKLOAD = new KeyDefectWorkload.Parameters(
            BigDecimal.valueOf(30), BigDecimal.ONE, BigDecimal.TEN, BigDecimal.valueOf(4));
    private static final String PARAMS = "backend/src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json";
    private static final String NEWLINE = "\n";
    private static final String SYNTHETIC = "synthetic";
    private static final String BIOLOGY = "Biology";
    private static final String ADVICE = "Useful study advice.";
    private static final String WORKFLOWS_FIELD = "workflows";
    private static final String CLASS_A_PREFIX = "CLASS_A:";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private WholeRunZeroPairFixtures() {}

    enum Kind { GOOD, FAILED, UNKNOWN_FAILED }

    @FunctionalInterface interface Plan { Kind kind(String workflow, boolean freshArm, int index); }

    /** The new arm fails every case of every workflow by a receipt-established class; the reference arm delivers. */
    static final Plan FRESH_FAILS = (workflow, fresh, index) -> fresh ? Kind.FAILED : Kind.GOOD;
    /** Only the reference arm fails: unpaired, but never a new-arm failure. */
    static final Plan REFERENCE_FAILS = (workflow, fresh, index) -> fresh ? Kind.GOOD : Kind.FAILED;
    /** The new arm fails by a class the receipts cannot attribute. */
    static final Plan FRESH_UNKNOWN = (workflow, fresh, index) -> fresh ? Kind.UNKNOWN_FAILED : Kind.GOOD;

    /** Case counts per workflow; {@code notes} is at least two (the base run's two class-A cases). */
    record Sizes(int notes, int teacher, int tips) {}

    private record ArmBase(ResultsPipeline.ArmFiles files, Stage1Receipt receipt, List<String> lines) {}

    private record Row(String id, String workflow, String hash) {}

    /** A whole-run export that is not empty: the fixture's plan produced a usable pair. */
    static final class NotZeroPair extends RuntimeException {
        NotZeroPair(String message) { super(message); }
    }

    /** The three real zero-pair exports of a whole run; {@code classB} is null when class B is sealed. */
    record Exports(ZeroPairExports.Declaration classAMini, ZeroPairExports.Declaration classAPaid,
            ZeroPairExports.Declaration classB) {
        List<ZeroPairExports.Declaration> classADeclarations() { return List.of(classAMini, classAPaid); }
        List<ZeroPairExports.Declaration> all() {
            List<ZeroPairExports.Declaration> all = new ArrayList<>(classADeclarations());
            if (classB != null) all.add(classB);
            return all;
        }
    }

    static final class Built {
        final Path root;
        final FrbPipelineTest.Fixture base;
        final Sizes sizes;
        final boolean zeroClassB;
        final String freshArm;
        final String miniArm;
        final String paidArm;
        final String miniId;
        final String paidId;
        final List<String> noteIds;
        final List<String> teacherIds;
        final List<String> tipIds;
        final PlacementSecret miniSecret = secret(100);
        final PlacementSecret paidSecret = PlacementSecretTest.fixed();
        final PlacementSecret classBSecret = secret(50);
        ResultsPipeline.FrbRunInput run;
        private final List<Row> rows;
        private final ArmBase mini;
        private final ArmBase paid;
        private final ArmBase fresh;
        private final String freezeHash;
        private final String caseSetHash;

        private Built(Path root, FrbPipelineTest.Fixture base, Sizes sizes, boolean zeroClassB, List<Row> rows,
                ArmBase mini, ArmBase paid, ArmBase fresh, String freezeHash, String caseSetHash,
                ResultsPipeline.FrbRunInput run) {
            this.root = root; this.base = base; this.sizes = sizes; this.zeroClassB = zeroClassB; this.rows = rows;
            this.mini = mini; this.paid = paid; this.fresh = fresh; this.freezeHash = freezeHash;
            this.caseSetHash = caseSetHash; this.run = run;
            this.freshArm = fresh.receipt().arm();
            this.miniArm = mini.receipt().arm();
            this.paidArm = paid.receipt().arm();
            this.miniId = CLASS_A_PREFIX + miniArm + "-" + freshArm;
            this.paidId = CLASS_A_PREFIX + paidArm + "-" + freshArm;
            this.noteIds = ids(NOTE);
            this.teacherIds = ids(TEACHER);
            this.tipIds = ids(TIP);
        }

        private List<String> ids(String workflow) {
            return rows.stream().filter(row -> row.workflow().equals(workflow)).map(Row::id).toList();
        }

        /** Rewrites every arm's rows for every frozen workflow from {@code plan}, re-stamping each receipt. */
        void apply(Plan plan) throws Exception {
            ResultsPipeline.ArmFiles miniFiles = write(mini, false, List.of(NOTE), plan);
            ResultsPipeline.ArmFiles paidFiles = write(paid, false, zeroClassB ? List.of(TEACHER, TIP)
                    : List.of(TEACHER), plan);
            ResultsPipeline.ArmFiles freshFiles = write(fresh, true, zeroClassB ? List.of(NOTE, TEACHER, TIP)
                    : List.of(NOTE, TEACHER), plan);
            run = withArms(run, miniFiles, paidFiles, freshFiles);
        }

        private static ClassABlindPacketExport.ArmSource source(ResultsPipeline.ArmFiles files) {
            return new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(files.receipt()), files.delivered(),
                    null, null);
        }

        /** The real scoped exporters over the run's current arm files; every export must come out empty. */
        Exports export(Path out) throws Exception {
            Files.createDirectories(out);
            ResultsPipeline.ArmFiles[] arms = arms(run);
            ClassABlindPacketExport.Export miniExport = ClassABlindPacketExport.exportScoped(source(arms[0]),
                    source(arms[2]), miniArm, freshArm, out.resolve("mini-packets"), out.resolve("mini-arm.jsonl"),
                    run.freeze(), run.manifests().get(PRIMARY_MANIFEST), miniId, miniSecret);
            ClassABlindPacketExport.Export paidExport = ClassABlindPacketExport.exportScoped(source(arms[1]),
                    source(arms[2]), paidArm, freshArm, out.resolve("paid-packets"), out.resolve("paid-arm.jsonl"),
                    run.freeze(), run.manifests().get(PRIMARY_MANIFEST), paidId, paidSecret);
            if (miniExport.itemCount() != 0 || paidExport.itemCount() != 0)
                throw new NotZeroPair("A whole-run class-A export must be empty");
            ZeroPairExports.Declaration classB = null;
            if (zeroClassB) {
                ClassBBlindPacketExport.ScopedExport scoped = ClassBBlindPacketExport.exportScoped(
                        List.of(source(arms[0]), source(arms[1]), source(arms[2])),
                        Map.of(miniArm, ClassBScoreAggregator.Arm.BASELINE, paidArm, ClassBScoreAggregator.Arm.BASELINE,
                                freshArm, ClassBScoreAggregator.Arm.CANDIDATE),
                        out.resolve("b-packets"), out.resolve("b-arm.jsonl"), run.freeze(),
                        run.manifests().get(CLASS_B_MANIFEST), classBSecret);
                classB = new ZeroPairExports.Declaration(CLASS_B_ID, scoped.exclusionsFile(),
                        scoped.exclusionsSha256());
            }
            return new Exports(
                    new ZeroPairExports.Declaration(miniId, miniExport.exclusions(), miniExport.exclusionsSha256()),
                    new ZeroPairExports.Declaration(paidId, paidExport.exclusions(), paidExport.exclusionsSha256()),
                    classB);
        }

        /** The key-free bundle sources: no sealed class-A part, a zero-pair class-B part. */
        FrbBundleAssembler.Sources bundleSources(Exports exports) {
            List<ZeroPairSources> zeros = new ArrayList<>();
            for (ZeroPairExports.Declaration declaration : exports.classADeclarations())
                zeros.add(new ZeroPairSources(run.freeze(), run.parameters(), run.mapping(), run.manifests(),
                        declaration));
            ClassBSources b = new ClassBSources(run.freeze(), run.parameters(), run.mapping(),
                    arms(run)[2].receipt(), run.manifests(), null, Map.of(), null, null, null, exports.classB());
            return new FrbBundleAssembler.Sources(List.of(), b, zeros);
        }

        /** Keyless provenance: no primary, no reserve, every declaration. */
        ResultsPipeline.FrbInput frb(Exports exports, FrbEvidenceBundle bundle) {
            return new ResultsPipeline.FrbInput(bundle, null, null,
                    new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(), exports.all()));
        }

        /** The whole run's operator sources: empty notes, empty ledgers, empty heads, keyless provenance. */
        FrbOperator.Sources operatorSources(Exports exports) {
            FrbBundleAssembler.Sources sources = bundleSources(exports);
            FrbBundleAssembler.Assembled assembled = FrbBundleAssembler.assemble(sources);
            return new FrbOperator.Sources(sources, run, frb(exports, assembled.bundle()), Map.of(),
                    new RouteClassificationInputs.RouteLedgers(Map.of(), Map.of()), Map.of(), owner(), null);
        }

        RouteClassificationInputs.OwnerFacts owner() {
            return new RouteClassificationInputs.OwnerFacts(WORKLOAD, Set.of(freshArm), Set.of(miniArm, paidArm), false);
        }

        private ResultsPipeline.ArmFiles write(ArmBase source, boolean isFresh, List<String> workflows, Plan plan)
                throws Exception {
            Stage1Receipt old = source.receipt();
            List<Stage1Receipt.CaseRow> receiptRows = new ArrayList<>(old.cases());
            List<String> outputs = new ArrayList<>(source.lines());
            Map<String, Integer> counters = new HashMap<>();
            for (Row row : rows) {
                if (!workflows.contains(row.workflow())) continue;
                int index = counters.merge(row.workflow(), 1, Integer::sum) - 1;
                Kind kind = plan.kind(row.workflow(), isFresh, index);
                boolean failed = kind != Kind.GOOD;
                String failure = kind == Kind.UNKNOWN_FAILED ? UNKNOWN_FAILURE : SCHEMA_FAILURE;
                JsonNode content = failed ? null : TIP.equals(row.workflow()) ? JSON.valueToTree(ADVICE)
                        : questions(row.id());
                CaseArmOutcome.State state = failed ? CaseArmOutcome.State.FAILED : CaseArmOutcome.State.COMPLETE;
                String line = JSON.writeValueAsString(new DeliveredOutputs.Line(row.id(), row.workflow(), old.arm(),
                        row.hash(), 0, state, failed ? failure : null, content));
                outputs.removeIf(existing -> existing.contains("\"caseId\":\"" + row.id() + "\""));
                receiptRows.removeIf(existing -> row.id().equals(existing.id()));
                outputs.add(line);
                List<Stage1Receipt.Signal> signals = kind == Kind.UNKNOWN_FAILED ? List.of()
                        : List.of(new Stage1Receipt.Signal(failed ? failure : "SUCCESS", 1, 1, 200));
                receiptRows.add(new Stage1Receipt.CaseRow(row.id(), row.workflow(), row.hash(), state, !failed,
                        !failed, failed ? failure : null, BigDecimal.ZERO, BigDecimal.ZERO, signals, List.of("body"),
                        FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)), null, null));
            }
            Files.writeString(source.files().delivered(), String.join(NEWLINE, outputs) + NEWLINE);
            new Stage1Receipt(old.head(), freezeHash, old.arm(), old.model(), old.stage(), old.startedAt(),
                    old.endedAt(), old.ledgerRecordCount(), old.unreconciled(), caseSetHash, receiptRows,
                    old.triggers(), FreezeRecord.sha256(source.files().delivered())).write(source.files().receipt());
            return new ResultsPipeline.ArmFiles(source.files().receipt(), source.files().delivered(), null, null);
        }
    }

    private static PlacementSecret secret(int offset) {
        byte[] bytes = new byte[32];
        for (int index = 0; index < bytes.length; index++) bytes[index] = (byte) (index + offset);
        return new PlacementSecret(bytes);
    }

    // The only places that name the run's three arm files: FrbRunInput's own accessor names.
    private static ResultsPipeline.ArmFiles[] arms(ResultsPipeline.FrbRunInput run) {
        return new ResultsPipeline.ArmFiles[] {run.baselineMini(), run.baseline41(), run.candidate()};
    }

    static ResultsPipeline.FrbRunInput withArms(ResultsPipeline.FrbRunInput run, ResultsPipeline.ArmFiles mini,
            ResultsPipeline.ArmFiles paid, ResultsPipeline.ArmFiles fresh) {
        return new ResultsPipeline.FrbRunInput(run.repoRoot(), run.freeze(), run.parameters(), run.mapping(),
                run.manifests(), mini, paid, fresh, run.reserves(), run.compatibilityReports(),
                run.headCommitTime(), run.ownerDispositions(), run.report(), run.synthetic());
    }

    static JsonNode questions(String label) {
        ArrayNode array = IntegritySupport.JSON.createArrayNode();
        ObjectNode question = IntegritySupport.JSON.createObjectNode()
                .put("question", label + " question 0").put("explanation", label + " explanation 0")
                .put("correctIndex", 0);
        question.putArray("choices").add("answer").add("other 1").add("other 2").add("other 3");
        array.add(question);
        return array;
    }

    private static ClassACaseManifest.Case teacherCase(String id) {
        var source = new ClassACaseManifest.Source("Cells", "Cells have membranes.", "Membrane",
                List.of("membrane"), List.of("cells"), BIOLOGY, BIOLOGY, null, LearnerLevel.COLLEGE);
        return new ClassACaseManifest.Case(id, ClassACaseManifest.Workflow.TEACHER_QUIZ, SYNTHETIC,
                LearnerLevel.COLLEGE, null, BIOLOGY, false, List.of(source), 1, null, false, null);
    }

    private static ClassBCaseManifest.Case tipCase(String id) {
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP, SYNTHETIC, false,
                LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null);
    }

    private static void detached(Path file) throws Exception {
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
    }

    private static ArmBase armBase(ResultsPipeline.ArmFiles files) throws Exception {
        return new ArmBase(files, Stage1Receipt.read(files.receipt()),
                new ArrayList<>(Files.readAllLines(files.delivered())));
    }

    static String spotPlanText() {
        StringBuilder stems = new StringBuilder();
        StringBuilder expansion = new StringBuilder();
        for (String workflow : List.of(NOTE, TEACHER)) {
            if (stems.length() > 0) {
                stems.append(',');
                expansion.append(',');
            }
            stems.append("{\"stem\":\"").append(workflow).append("\",\"count\":3}");
            expansion.append("{\"workflow\":\"").append(workflow).append("\",\"stemPriority\":[\"").append(workflow)
                    .append("\"],\"initialAllocation\":{\"").append(workflow).append("\":3}}");
        }
        return "{\"stems\":[" + stems + "],\"expansion\":[" + expansion + "]}";
    }

    /**
     * Builds the run. {@code separateRoute} puts TEACHER_QUIZ alone on a second route (as ZeroPairFixtures does);
     * otherwise it joins the route that carries the class-B workflow (as every real route does, and as a route
     * must to be composable). The run is rewritten from {@code plan} before it is returned.
     */
    static Built build(Path temp, Sizes sizes, boolean zeroClassB, boolean separateRoute, Plan plan)
            throws Exception {
        Path root = Files.createDirectories(temp.toRealPath().resolve("whole-run-" + System.nanoTime()));
        FrbPipelineTest source = new FrbPipelineTest();
        source.temp = root.resolve("source");
        List<String> extraNotes = new ArrayList<>();
        for (int index = 0; index < sizes.notes() - 2; index++) extraNotes.add("a-x" + index);
        FrbPipelineTest.Fixture base = source.fixture(false, 0, 1, false, false, sizes.tips(), extraNotes);
        ResultsPipeline.FrbRunInput original = base.run();

        ObjectNode gates = (ObjectNode) IntegritySupport.JSON.readTree(original.parameters().toFile());
        ObjectNode workflows = (ObjectNode) gates.path(WORKFLOWS_FIELD);
        ObjectNode added = ((ObjectNode) workflows.path(NOTE)).deepCopy();
        added.put("primarySize", sizes.teacher());
        added.put("route", separateRoute ? SECOND_ROUTE : ROUTE);
        workflows.set(TEACHER, added);
        if (separateRoute) ((ObjectNode) gates.path("routes")).set(SECOND_ROUTE,
                IntegritySupport.JSON.valueToTree(Map.of("margin", 0, WORKFLOWS_FIELD, List.of(TEACHER))));
        else ((ArrayNode) gates.path("routes").path(ROUTE).path(WORKFLOWS_FIELD)).add(TEACHER);
        Files.write(original.parameters(), IntegritySupport.JSON.writeValueAsBytes(gates));
        detached(original.parameters());
        Files.write(original.repoRoot().resolve(PARAMS), Files.readAllBytes(original.parameters()));

        Path aManifest = original.manifests().get(PRIMARY_MANIFEST);
        List<String> aLines = new ArrayList<>(Files.readAllLines(aManifest));
        List<Row> rows = new ArrayList<>();
        for (String line : aLines)
            rows.add(new Row(IntegritySupport.JSON.readTree(line).path("caseId").asText(), NOTE,
                    FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8))));
        for (int index = 0; index < sizes.teacher(); index++) {
            String id = "zp-" + index;
            String line = JSON.writeValueAsString(teacherCase(id));
            aLines.add(line);
            rows.add(new Row(id, TEACHER, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8))));
        }
        Files.writeString(aManifest, String.join(NEWLINE, aLines) + NEWLINE);
        Path bManifest = original.manifests().get(CLASS_B_MANIFEST);
        if (zeroClassB) {
            List<String> bLines = new ArrayList<>();
            for (int index = 0; index < sizes.tips(); index++) {
                String id = index == 0 ? "tip" : "tip-" + index;
                String line = IntegritySupport.JSON.writeValueAsString(tipCase(id));
                bLines.add(line);
                rows.add(new Row(id, TIP, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8))));
            }
            Files.writeString(bManifest, String.join(NEWLINE, bLines) + NEWLINE);
            ClassBCaseManifest.loadRows(bManifest);
        }
        Path planFile = root.resolve("spot-plan.json");
        Files.writeString(planFile, spotPlanText());

        ArmBase mini = armBase(original.baselineMini());
        ArmBase paid = armBase(original.baseline41());
        ArmBase fresh = armBase(original.candidate());
        String freshArm = fresh.receipt().arm();
        String miniArm = mini.receipt().arm();
        String paidArm = paid.receipt().arm();
        FreezeRecord old = FreezeRecord.load(original.freeze());
        Map<String, String> manifests = new HashMap<>(old.manifests());
        manifests.put(aManifest.toAbsolutePath().toString(), FreezeRecord.sha256(aManifest));
        manifests.put(bManifest.toAbsolutePath().toString(), FreezeRecord.sha256(bManifest));
        manifests.put(planFile.toAbsolutePath().toString(), FreezeRecord.sha256(planFile));
        Map<String, FreezeRecord.Arm> arms = new HashMap<>();
        old.arms().forEach((name, arm) -> {
            List<String> names = new ArrayList<>(arm.workflows());
            if (name.equals(paidArm) || name.equals(freshArm)) names.add(TEACHER);
            arms.put(name, new FreezeRecord.Arm(arm.model(), names));
        });
        Map<String, BigDecimal> costs = new HashMap<>(old.costForecastUsdPerDeliveredCase());
        costs.put(TEACHER, BigDecimal.ONE);
        Map<String, String> routeArms = new HashMap<>(old.baselineModelsByRoute());
        if (separateRoute) routeArms.put(SECOND_ROUTE, old.arms().get(paidArm).model());
        Map<String, String> suites = new LinkedHashMap<>(old.compatibilitySuites());
        String suite = suites.entrySet().stream().filter(entry -> NOTE.equals(entry.getValue()))
                .map(Map.Entry::getKey).sorted().reduce((first, last) -> last).orElseThrow();
        suites.put(suite, TEACHER);
        PlacementSecret miniSecret = secret(100);
        PlacementSecret paidSecret = PlacementSecretTest.fixed();
        Map<String, String> commitments = new LinkedHashMap<>();
        commitments.put(CLASS_A_PREFIX + miniArm + "-" + freshArm, miniSecret.commitment());
        commitments.put(CLASS_A_PREFIX + paidArm + "-" + freshArm, paidSecret.commitment());
        if (zeroClassB) commitments.put(CLASS_B_ID, secret(50).commitment());
        FreezeRecord updated = new FreezeRecord(old.gitCommit(), old.preregistrationSha256(),
                FreezeRecord.sha256(original.parameters()), manifests, old.prompts(), arms, routeArms,
                old.ownerApprovalDate(), old.recheckEligibleFailureClasses(), old.evidenceMappingSha256(), suites,
                costs, commitments);
        Files.write(original.freeze(), JSON.writeValueAsBytes(updated));
        detached(original.freeze());
        String freezeHash = FreezeRecord.sha256(original.freeze());
        String caseSetHash = ResultsPipeline.caseSetHash(ResultsPipeline.loadCases(original.manifests(),
                FreezeRecord.load(original.freeze())));
        Map<String, Path> runManifests = new HashMap<>(original.manifests());
        runManifests.put(SPOT_PLAN, planFile);
        ResultsPipeline.FrbRunInput run = new ResultsPipeline.FrbRunInput(original.repoRoot(), original.freeze(),
                original.parameters(), original.mapping(), Map.copyOf(runManifests), original.baselineMini(),
                original.baseline41(), original.candidate(), original.reserves(), original.compatibilityReports(),
                original.headCommitTime(), original.ownerDispositions(), root.resolve("whole-run-report.json"),
                original.synthetic());
        Built built = new Built(root, base, sizes, zeroClassB, List.copyOf(rows), mini, paid, fresh, freezeHash,
                caseSetHash, run);
        built.apply(plan);
        return built;
    }
}
