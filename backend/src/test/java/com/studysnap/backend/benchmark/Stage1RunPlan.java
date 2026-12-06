package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.client.MockClientHttpRequest;

/** Sections 5, 6 and 10 ordered primary and triggered-reserve execution provider. */
final class Stage1RunPlan implements StageRunner.RunPlanProvider {
    static final class InvalidRunPlan extends RuntimeException {
        InvalidRunPlan(String message) { super(message); }
        InvalidRunPlan(String message, Throwable cause) { super(message, cause); }
    }
    interface OfflineTransport {
        MockClientHttpRequest createMockRequest(java.net.URI uri, HttpMethod method) throws IOException;
    }
    record Config(StageRunner.RunInput input, String arm, Path freezeFile, Path parametersFile,
                  Map<String, Path> manifests, String reserveWorkflow, boolean explicitlySelected,
                  List<Path> baselineReceipts, Path receiptFile, FreezeRecord dryRecord,
                  Path t2TriggerRecord, ReserveTrigger reserveTrigger) {
        Config(StageRunner.RunInput input, String arm, Path freezeFile, Path parametersFile,
               Map<String, Path> manifests, String reserveWorkflow, boolean explicitlySelected,
               List<Path> baselineReceipts, Path receiptFile, FreezeRecord dryRecord,
               Path t2TriggerRecord) {
            this(input, arm, freezeFile, parametersFile, manifests, reserveWorkflow,
                    explicitlySelected, baselineReceipts, receiptFile, dryRecord, t2TriggerRecord, null);
        }
        Config(StageRunner.RunInput input, String arm, Path freezeFile, Path parametersFile,
               Map<String, Path> manifests, String reserveWorkflow, boolean explicitlySelected,
               List<Path> baselineReceipts, Path receiptFile, FreezeRecord dryRecord) {
            this(input, arm, freezeFile, parametersFile, manifests, reserveWorkflow,
                    explicitlySelected, baselineReceipts, receiptFile, dryRecord, null);
        }
    }
    record ReserveTrigger(Path decisionRecord, Path classBPacketDirectory, Path classBSealFile,
                          Path classBScoresFile, Map<String, ClassBScoreFiles.ScorerKind> scorers,
                          Path primaryLockFile, Path mappingFile) {}
    private static final String FRB_WORKFLOW_REFUSAL = "Workflow is not an FRB class-B workflow";
    private static final String FRB_INPUT_REFUSAL = "Incomplete FRB reserve trigger inputs";
    private static final String FRB_EVIDENCE_REFUSAL = "FRB reserve trigger evidence is invalid";
    private static final String FRB_MAPPING_REFUSAL = "FRB reserve trigger mapping differs from freeze";
    private static final String FRB_LOCK_REFUSAL = "FRB primary lock workflows differ from freeze parameters";
    private static final String FRB_UNDRAWN_REFUSAL = "FRB reserve was not drawn for workflow";
    private static final String FRB_PLACEMENT_REFUSAL = "FRB primary placement differs from freeze";

    /** Verifies a blind primary chain against the decision and this freeze's anchored export.
     * This rejects unanchored, wrong, and stale exports, but detached hashes are not signatures:
     * a hand-edited seal with recomputed hashes cannot be detected here. The placement sidecar
     * is outside this reader's boundary. The run plan checks the parameters hash before this seam.
     */
    static ReserveDecisionRecord verifyFrbReserveTrigger(ReserveTrigger trigger, FreezeRecord freeze,
                                        FrozenGateParameters parameters, String workflow) {
        if (trigger == null || freeze == null || parameters == null || workflow == null
                || trigger.decisionRecord() == null || trigger.classBPacketDirectory() == null
                || trigger.classBSealFile() == null || trigger.classBScoresFile() == null
                || trigger.scorers() == null || trigger.scorers().isEmpty()
                || trigger.primaryLockFile() == null || trigger.mappingFile() == null)
            throw new InvalidRunPlan(FRB_INPUT_REFUSAL);
        if (!parameters.frbEnabled || !parameters.frbClassBWorkflows.contains(workflow))
            throw new Stage1Receipt.ProtocolDeviation(FRB_WORKFLOW_REFUSAL);
        try {
            ReserveDecisionRecord decision = ReserveDecisionRecord.load(trigger.decisionRecord());
            LockRecord lock = LockRecord.load(trigger.primaryLockFile());
            EvidenceMapping mapping = EvidenceMapping.load(trigger.mappingFile());
            ClassBScoreFiles.Validated scores = ClassBScoreFiles.validate(trigger.classBScoresFile(),
                    ReserveDecisionRecord.manifestFromPackets(trigger.classBPacketDirectory()), trigger.scorers());
            if (!mapping.sha256.equals(freeze.evidenceMappingSha256()))
                throw new Stage1Receipt.ProtocolDeviation(FRB_MAPPING_REFUSAL);
            Set<String> decisionWorkflows = decision.decisions().stream()
                    .map(ReserveDecisionRecord.WorkflowDecision::workflow)
                    .collect(java.util.stream.Collectors.toSet());
            Set<String> positiveWorkflows = decision.decisions().stream()
                    .filter(item -> item.primaryPairs() > 0)
                    .map(ReserveDecisionRecord.WorkflowDecision::workflow)
                    .collect(java.util.stream.Collectors.toSet());
            if (!decisionWorkflows.equals(parameters.frbClassBWorkflows)
                    || !Set.copyOf(lock.workflows()).equals(positiveWorkflows))
                throw new Stage1Receipt.ProtocolDeviation(FRB_LOCK_REFUSAL);
            ReserveDecisionRecord.verify(decision, trigger.classBPacketDirectory(), trigger.classBSealFile(),
                    scores, mapping, Set.copyOf(parameters.frbClassBWorkflows), trigger.classBScoresFile(),
                    lock, trigger.primaryLockFile());
            if (!Boolean.TRUE.equals(decision.reserveDrawnByWorkflow().get(workflow)))
                throw new Stage1Receipt.ProtocolDeviation(FRB_UNDRAWN_REFUSAL);
            ArmKeySeal.Seal seal = ArmKeySeal.load(trigger.classBSealFile());
            if (!"CLASS_B_PRIMARY".equals(seal.placementExportId())
                    || seal.placementCommitmentSha256() == null
                    || freeze.placementCommitments() == null
                    || !seal.placementCommitmentSha256().equals(
                            freeze.placementCommitments().get("CLASS_B_PRIMARY")))
                throw new Stage1Receipt.ProtocolDeviation(FRB_PLACEMENT_REFUSAL);
            return decision;
        } catch (InvalidReserveRecord | LockRecord.InvalidLock
                | LockRecord.LockBroken | ArmKeySeal.InvalidSeal | ArmKeySeal.SealBroken
                | ClassBScoreFiles.InvalidScore | EvidenceMapping.InvalidMapping exception) {
            throw new Stage1Receipt.ProtocolDeviation(FRB_EVIDENCE_REFUSAL);
        }
    }
    private record RunFile(String arm, String model, StageCapLedger.Stage stage,
                           BigDecimal priceIn, BigDecimal priceOut,
                           Map<String, ForecastReservation> forecasts,
                           ProviderBoundReservation providerBounds, Path outputDir,
                           Path receiptFile, Path freezeFile, Path parametersFile,
                           Map<String, Path> manifests, String reserveWorkflow,
                           boolean explicitlySelected, List<Path> baselineReceipts, Path t2TriggerRecord,
                           ReserveTrigger reserveTrigger) {}
    private record Row(String id, String workflow, boolean reserve, boolean classA, String hash, String raw) {}
    private static final String CLASS_A_PRIMARY = "classA.primary";
    private static final String CLASS_B_PRIMARY = "classB.primary";
    private static final String CLASS_A_RESERVE = "classA.reserve";
    private static final String CLASS_B_RESERVE = "classB.reserve";
    private static final String DRY_RUN = "DRY_RUN";
    private static final String LUNA = "LUNA";
    private static final String SOL = "SOL";
    private static final String RESERVE = "reserve";
    private static final List<String> FILE_ORDER = List.of(CLASS_A_PRIMARY, CLASS_B_PRIMARY,
            CLASS_A_RESERVE, CLASS_B_RESERVE);
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private final Config config;
    private FreezeGuard.Verified verified;
    private FrozenGateParameters parameters;
    private List<Row> planned;
    private String caseSetHash;
    private Instant started;

    Stage1RunPlan() {
        this(readConfig());
    }

    Stage1RunPlan(Config config) { this.config = config; }

    @Override public StageRunner.RunInput input() { return config.input(); }

    @Override public FreezeGuard.Verified verify() {
        if (config.freezeFile() == null) throw new FreezeRecord.InvalidFreeze("Real run requires freeze record");
        return prepare(false);
    }

    FreezeGuard.Verified verifyFresh() {
        if (config.freezeFile() == null)
            throw new FreezeRecord.InvalidFreeze("Real recheck requires freeze record");
        prepare(false);
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
        List<String> workflows = planned.stream().map(Row::workflow).distinct().toList();
        FreezeGuard.Verified fresh = FreezeGuard.verify(config.freezeFile(), repo, config.arm(),
                input().model(), config.manifests(), workflows);
        if (!fresh.sha256().equals(verified.sha256()) || !fresh.head().equals(verified.head()))
            throw new FreezeRecord.InvalidFreeze("Freeze changed since run-plan preparation");
        if (input().providerBounds() == null)
            throw new StageCapLedger.SpendStop(ProviderBoundReservation.TABLE_REQUIRED);
        verified = fresh;
        return fresh;
    }

    private FreezeGuard.Verified prepare(boolean dry) {
        if (planned != null) return verified;
        if (config.reserveWorkflow() == null && config.reserveTrigger() != null)
            throw new InvalidRunPlan("Reserve trigger requires reserve workflow");
        try {
            var input = config.input();
            Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
            if (config.receiptFile() == null || config.receiptFile().getParent() == null
                    || !Files.isDirectory(config.receiptFile().getParent()))
                throw new InvalidRunPlan("Receipt directory must exist before dispatch");
            LlmModelBenchmark.Config.rejectInsideRepoForTest(config.receiptFile(), repo);
            parameters = FrozenGateParameters.load(config.parametersFile());
            Map<String, List<Row>> byFile = new LinkedHashMap<>();
            for (String key : FILE_ORDER) {
                Path file = config.manifests().get(key);
                if (file == null) throw new InvalidRunPlan("Missing manifest " + key);
                byFile.put(key, readRows(file, key));
            }
            List<Row> allPrimary = new ArrayList<>();
            allPrimary.addAll(byFile.get(CLASS_A_PRIMARY));
            allPrimary.addAll(byFile.get(CLASS_B_PRIMARY));
            if (!dry) validateCounts(byFile);
            StringBuilder signature = new StringBuilder();
            for (Row row : allPrimary) signature.append(row.id()).append(':').append(row.hash()).append('\n');
            caseSetHash = FreezeRecord.sha256(signature.toString().getBytes(StandardCharsets.UTF_8));
            FreezeRecord record = dry ? config.dryRecord() : FreezeRecord.load(config.freezeFile());
            if (record == null) throw new InvalidRunPlan("DRY_RUN requires a synthetic arm table");
            if (!dry && !parameters.sha256.equals(record.parametersSha256()))
                throw new FreezeRecord.InvalidFreeze("External parameter bytes differ from frozen parameters");
            ArmPlan arms = new ArmPlan(record, parameters);
            StageCapLedger capCheck = new StageCapLedger(input.approvedCaps() == null
                    ? StageRunner.parseCaps(System.getProperty("llm.benchmark.stageCaps")) : input.approvedCaps());
            List<String> selected = arms.workflows(config.arm(), input.model(), config.explicitlySelected(), capCheck);
            boolean reserve = config.reserveWorkflow() != null;
            if (reserve && input.stage() != StageCapLedger.Stage.STAGE_2)
                throw new InvalidRunPlan("Reserve confirmation requires STAGE_2");
            if (config.arm().startsWith(SOL) && input.stage() != StageCapLedger.Stage.STAGE_3 && !reserve)
                throw new InvalidRunPlan("SOL primary run requires STAGE_3");
            if (!reserve && !config.arm().startsWith(SOL) && input.stage() != StageCapLedger.Stage.STAGE_1)
                throw new InvalidRunPlan("Primary baseline and LUNA require STAGE_1");
            if (reserve && !selected.contains(config.reserveWorkflow()))
                throw new InvalidRunPlan("Reserve workflow is not on selected arm");
            if (reserve) requireTrigger(config.reserveWorkflow(), record, dry, allPrimary);
            if (config.arm().equals(LUNA) && !reserve) {
                List<Stage1Receipt> baselines = config.baselineReceipts().stream().map(Stage1Receipt::read).toList();
                Map<String, String> plannedHashes = new HashMap<>();
                for (Row row : allPrimary) plannedHashes.put(row.id(), row.hash());
                Stage1Receipt.requireCompleteBaselines(baselines, caseSetHash, plannedHashes,
                        record, dry ? DRY_RUN : FreezeRecord.sha256(config.freezeFile()),
                        dry ? DRY_RUN : record.gitCommit());
            }
            List<Row> candidates = reserve ? List.of() : allPrimary;
            if (reserve) {
                candidates = new ArrayList<>();
                candidates.addAll(byFile.get(CLASS_A_RESERVE));
                candidates.addAll(byFile.get(CLASS_B_RESERVE));
            }
            List<Row> selectedRows = candidates.stream().filter(row -> selected.contains(row.workflow())
                    && (!reserve || row.workflow().equals(config.reserveWorkflow()))).toList();
            if (selectedRows.isEmpty()) throw new InvalidRunPlan("No cases for selected arm");
            if (!dry) {
                verified = FreezeGuard.verify(config.freezeFile(), repo, config.arm(), input.model(),
                        config.manifests(), selected);
                if (!verified.record().equals(record)) throw new FreezeRecord.InvalidFreeze("Freeze changed during verification");
            }
            planned = selectedRows;
            return verified;
        } catch (IOException exception) {
            throw new InvalidRunPlan("Cannot prepare run plan", exception);
        }
    }

    private void requireTrigger(String workflow, FreezeRecord record, boolean dry,
                                List<Row> allPrimary) throws IOException {
        if (parameters.frbEnabled) {
            if (!parameters.frbClassBWorkflows.contains(workflow))
                throw new Stage1Receipt.ProtocolDeviation("FRB has no class-A reserve");
            if (config.reserveTrigger() == null)
                throw new Stage1Receipt.ProtocolDeviation("FRB class-B reserve requires a reserve decision trigger");
            if (config.t2TriggerRecord() != null)
                throw new Stage1Receipt.ProtocolDeviation("legacy T2 trigger not accepted for an FRB class-B reserve");
            ReserveDecisionRecord decision = verifyFrbReserveTrigger(config.reserveTrigger(), record,
                    parameters, workflow);
            int primaryPairs = decision.decisions().stream()
                    .filter(item -> workflow.equals(item.workflow()))
                    .findFirst().orElseThrow(() -> new Stage1Receipt.ProtocolDeviation(
                            FRB_EVIDENCE_REFUSAL)).primaryPairs();
            if (primaryPairs > parameters.workflows.get(workflow).primarySize())
                throw new Stage1Receipt.ProtocolDeviation("FRB primary pairs exceed frozen size");
            if (dry) throw new Stage1Receipt.ProtocolDeviation("FRB reserve trigger requires a real freeze");
            requireFrbReceipts(workflow, record, allPrimary);
            return;
        }
        if (config.reserveTrigger() != null)
            throw new Stage1Receipt.ProtocolDeviation("FRB reserve trigger requires FRB parameters");
        if (config.baselineReceipts() == null || config.baselineReceipts().size() != 3)
            throw new Stage1Receipt.ProtocolDeviation("Reserve requires baseline-versus-candidate receipts");
        if (config.t2TriggerRecord() == null)
            throw new Stage1Receipt.ProtocolDeviation("Reserve requires pipeline T2 trigger record");
        T2TriggerRecord trigger = T2TriggerRecord.readAndVerify(config.t2TriggerRecord(), workflow);
        if (!trigger.linkedPath(T2TriggerRecord.CANDIDATE).equals(
                    config.baselineReceipts().get(2).toAbsolutePath().normalize())
                || !trigger.linkedPath(T2TriggerRecord.MINI).equals(
                    config.baselineReceipts().get(0).toAbsolutePath().normalize())
                || !trigger.linkedPath(T2TriggerRecord.FOUR_ONE).equals(
                    config.baselineReceipts().get(1).toAbsolutePath().normalize())
                || !trigger.linkedPath(T2TriggerRecord.PARAMETERS).equals(
                    config.parametersFile().toAbsolutePath().normalize()))
            throw new Stage1Receipt.ProtocolDeviation("Reserve trigger links differ from run inputs");
        if (!FreezeRecord.sha256(trigger.linkedPath(T2TriggerRecord.MAPPING))
                    .equals(record.evidenceMappingSha256())
                || !FreezeRecord.sha256(trigger.linkedPath(T2TriggerRecord.PARAMETERS))
                    .equals(record.parametersSha256()))
            throw new Stage1Receipt.ProtocolDeviation("Reserve trigger mapping or parameters differ from freeze");
        List<Stage1Receipt> receipts = config.baselineReceipts().stream().map(Stage1Receipt::read).toList();
        Map<String, String> hashes = new HashMap<>();
        allPrimary.forEach(row -> hashes.put(row.id(), row.hash()));
        String freezeHash = dry ? trigger.freezeSha256() : FreezeRecord.sha256(config.freezeFile());
        String head = record.gitCommit();
        Stage1Receipt.requireCompleteBaselines(receipts.subList(0, 2), caseSetHash,
                hashes, record, freezeHash, head);
        Stage1Receipt candidate = receipts.get(2);
        if (!candidate.arm().equals(LUNA) || candidate.unreconciled()
                || !caseSetHash.equals(candidate.caseSetSha256())
                || !freezeHash.equals(candidate.freezeSha256()) || !head.equals(candidate.head())
                || candidate.cases().size() != hashes.size()
                || !candidate.cases().stream().map(Stage1Receipt.CaseRow::id).collect(java.util.stream.Collectors.toSet())
                    .equals(hashes.keySet())
                || candidate.cases().stream().anyMatch(row -> !row.manifestRowSha256().equals(hashes.get(row.id()))))
            throw new Stage1Receipt.ProtocolDeviation("Reserve lacks recorded T2 trigger for " + workflow);
        Stage1Receipt baseline = receipts.subList(0, 2).stream()
                .filter(receipt -> receipt.cases().stream().anyMatch(row -> workflow.equals(row.workflow())))
                .findFirst().orElseThrow(() -> new Stage1Receipt.ProtocolDeviation(
                        "No baseline for reserve workflow " + workflow));
        Set<String> paired = new HashSet<>();
        for (Stage1Receipt.CaseRow row : candidate.cases())
            if (workflow.equals(row.workflow())) paired.add(row.id());
        if (paired.isEmpty() || baseline.cases().stream().noneMatch(row -> paired.contains(row.id()))
                || Stage1Receipt.compare(baseline, candidate).stream()
                    .anyMatch(result -> paired.contains(result.caseId())
                            && result.result() != Stage1Receipt.Comparison.MATCH))
            throw new Stage1Receipt.ProtocolDeviation("Reserve trigger lacks comparable paired inputs for " + workflow);
    }

    private void requireFrbReceipts(String workflow, FreezeRecord record,
                                    List<Row> allPrimary) throws IOException {
        if (config.baselineReceipts() == null || config.baselineReceipts().size() != 3)
            throw new Stage1Receipt.ProtocolDeviation("Reserve requires baseline-versus-candidate receipts");
        List<Stage1Receipt> receipts = config.baselineReceipts().stream().map(Stage1Receipt::read).toList();
        Map<String, String> hashes = new HashMap<>();
        allPrimary.forEach(row -> hashes.put(row.id(), row.hash()));
        String freezeHash = FreezeRecord.sha256(config.freezeFile());
        String head = record.gitCommit();
        Stage1Receipt.requireCompleteBaselines(receipts.subList(0, 2), caseSetHash,
                hashes, record, freezeHash, head);
        Stage1Receipt candidate = receipts.get(2);
        if (!candidate.arm().equals(LUNA) || candidate.unreconciled()
                || !caseSetHash.equals(candidate.caseSetSha256())
                || !freezeHash.equals(candidate.freezeSha256()) || !head.equals(candidate.head())
                || candidate.cases().size() != hashes.size()
                || !candidate.cases().stream().map(Stage1Receipt.CaseRow::id)
                    .collect(java.util.stream.Collectors.toSet()).equals(hashes.keySet())
                || candidate.cases().stream().anyMatch(row -> !row.manifestRowSha256().equals(hashes.get(row.id()))))
            throw new Stage1Receipt.ProtocolDeviation("Reserve lacks recorded T2 trigger for " + workflow);
        Stage1Receipt baseline = receipts.subList(0, 2).stream()
                .filter(receipt -> receipt.cases().stream().anyMatch(row -> workflow.equals(row.workflow())))
                .findFirst().orElseThrow(() -> new Stage1Receipt.ProtocolDeviation(
                        "No baseline for reserve workflow " + workflow));
        Set<String> paired = new HashSet<>();
        for (Stage1Receipt.CaseRow row : candidate.cases())
            if (workflow.equals(row.workflow())) paired.add(row.id());
        if (paired.isEmpty() || baseline.cases().stream().noneMatch(row -> paired.contains(row.id()))
                || Stage1Receipt.compare(baseline, candidate).stream()
                    .anyMatch(result -> paired.contains(result.caseId())
                            && result.result() != Stage1Receipt.Comparison.MATCH))
            throw new Stage1Receipt.ProtocolDeviation("Reserve trigger lacks comparable paired inputs for " + workflow);
    }

    @Override public List<StageRunner.CaseCall> cases() {
        if (planned == null || config.freezeFile() != null && verified == null)
            throw new FreezeRecord.InvalidFreeze("Verify freeze before building adapters");
        started = Instant.now();
        List<StageRunner.CaseCall> calls = new ArrayList<>();
        for (Row row : planned) {
            if (!row.classA()) {
                ClassBCaseManifest.Case item;
                try { item = JSON.readValue(row.raw(), ClassBCaseManifest.Case.class); }
                catch (IOException exception) { throw new InvalidRunPlan("Malformed class-B case " + row.id(), exception); }
                calls.add(switch (item.workflow()) {
                    case STUDY_TIP -> new QuickReviewStudyTipAdapter(item);
                    case COLLECTION_COMPANION -> new CollectionCompanionAdapter(item);
                    case ASK_COMPANION -> new AskCompanionAdapter(item);
                    case INTERVIEW_CRITIQUE -> new InterviewCritiqueAdapter(item);
                });
            } else {
                ClassACaseManifest.Case item;
                try { item = JSON.readValue(row.raw(), ClassACaseManifest.Case.class); }
                catch (IOException exception) { throw new InvalidRunPlan("Malformed class-A case " + row.id(), exception); }
                calls.add(ClassAAdapters.from(item));
            }
        }
        return List.copyOf(calls);
    }

    Map<String, String> currentManifestHashes() {
        if (planned == null) throw new FreezeRecord.InvalidFreeze("Verify freeze before reading manifest hashes");
        Map<String, String> hashes = new LinkedHashMap<>();
        planned.forEach(row -> hashes.put(row.id(), row.hash()));
        return Map.copyOf(hashes);
    }

    @Override public void afterRun(StageRunner.RunSummary summary) throws IOException {
        Map<String, String> hashes = new HashMap<>();
        Map<String, String> workflows = new HashMap<>();
        planned.forEach(row -> { hashes.put(row.id(), row.hash()); workflows.put(row.id(), row.workflow()); });
        DeliveredOutputs.Written delivered = DeliveredOutputs.write(
                input().outputDir().resolve("delivered-outputs.jsonl"), config.arm(), 0,
                summary.outcomes(), workflows, hashes, summary.deliveredByCase());
        Stage1Receipt receipt = Stage1Receipt.fromRun(verified, config.arm(), input().model(),
                input().stage(), started == null ? Instant.now() : started,
                caseSetHash, hashes, workflows, summary, delivered);
        receipt.write(config.receiptFile());
    }

    Stage1Receipt dryRun(OfflineTransport transport, StageCapLedger ledger) throws Exception {
        if (config.freezeFile() != null || config.dryRecord() == null
                || !input().key().startsWith("fake-"))
            throw new InvalidRunPlan("DRY_RUN needs a fake key, synthetic arm table and no freeze file");
        prepare(true);
        started = Instant.now();
        ClientHttpRequestFactory sealed = (uri, method) -> {
            if (!"offline.invalid".equals(uri.getHost()))
                throw new InvalidRunPlan("DRY_RUN cannot use a real base URL");
            return transport.createMockRequest(uri, method);
        };
        StageRunner.RunSummary summary = StageRunner.run(input(), sealed, cases(), ledger);
        Map<String, String> hashes = new HashMap<>();
        Map<String, String> workflows = new HashMap<>();
        planned.forEach(row -> { hashes.put(row.id(), row.hash()); workflows.put(row.id(), row.workflow()); });
        DeliveredOutputs.Written delivered = DeliveredOutputs.write(
                input().outputDir().resolve("delivered-outputs.jsonl"), config.arm(), 0,
                summary.outcomes(), workflows, hashes, summary.deliveredByCase());
        Stage1Receipt receipt = Stage1Receipt.fromRun(
                FreezeGuard.dryEvidence(config.dryRecord(), DRY_RUN, DRY_RUN),
                config.arm(), input().model(), input().stage(), started, caseSetHash, hashes, workflows,
                summary, delivered);
        if (config.receiptFile() != null) receipt.write(config.receiptFile());
        return receipt;
    }

    private static List<Row> readRows(Path file, String key) throws IOException {
        List<Row> rows = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        boolean isA = key.startsWith("classA");
        boolean reserve = key.endsWith(RESERVE);
        if (isA) {
            if (!(CLASS_A_RESERVE.equals(key)
                    && Files.readAllLines(file, StandardCharsets.UTF_8).isEmpty())) ClassACaseManifest.load(file);
        } else ClassBCaseManifest.loadRows(file);
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            JsonNode json = JSON.readTree(line);
            String id = json.path(isA ? "caseId" : "fixtureId").asText();
            if (!id.matches("[A-Za-z0-9._:-]{1,100}"))
                throw new InvalidRunPlan("Case identifier must be opaque and short: " + file);
            String workflow = json.path("workflow").asText();
            workflow = workflowName(workflow);
            if (json.path(RESERVE).asBoolean(!reserve) != reserve || !ids.add(id))
                throw new InvalidRunPlan("Invalid reserve flag or duplicate case in " + file);
            List<BlindLeakRules.Hit> hits = isA
                    ? BlindLeakRules.screenClassAFrozenInput(JSON.readValue(line, ClassACaseManifest.Case.class))
                    : BlindLeakRules.screenClassBFrozenInput(JSON.readValue(line, ClassBCaseManifest.Case.class));
            if (!hits.isEmpty()) {
                BlindLeakRules.Hit hit = hits.getFirst();
                throw new InvalidRunPlan("Frozen input fails the leak screen: " + key + " " + id + " "
                        + hit.jsonPath() + " " + hit.rule());
            }
            rows.add(new Row(id, workflow, reserve, isA,
                    FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)), line));
        }
        return List.copyOf(rows);
    }

    static String workflowName(String workflow) {
        return switch (workflow) {
                case "BOARD_EXAM_DIRECT" -> "BOARD_EXAM";
                case "INTERVIEW_PRACTICE" -> "INTERVIEW_GENERATION";
                default -> workflow;
        };
    }

    private void validateCounts(Map<String, List<Row>> byFile) throws IOException {
        Set<String> ids = new HashSet<>();
        for (String key : FILE_ORDER) for (Row row : byFile.get(key))
            if (!ids.add(row.id())) throw new InvalidRunPlan("Duplicate case across manifests: " + row.id());
        for (var entry : parameters.workflows.entrySet()) {
            String workflow = entry.getKey();
            int primary = byFile.get(CLASS_A_PRIMARY).stream().filter(row -> workflow.equals(row.workflow())).toList().size()
                    + byFile.get(CLASS_B_PRIMARY).stream().filter(row -> workflow.equals(row.workflow())).toList().size();
            int reserve = byFile.get(CLASS_A_RESERVE).stream().filter(row -> workflow.equals(row.workflow())).toList().size()
                    + byFile.get(CLASS_B_RESERVE).stream().filter(row -> workflow.equals(row.workflow())).toList().size();
            boolean classAUnderFrb = parameters.frbEnabled && !parameters.frbClassBWorkflows.contains(workflow);
            int expectedReserve = classAUnderFrb ? 0 : parameters.reserveSize;
            if (primary != entry.getValue().primarySize() || reserve != expectedReserve)
                throw new InvalidRunPlan("Manifest counts differ from frozen parameters: " + workflow);
            if (!entry.getValue().subgroups().isEmpty()) {
                for (var subgroup : entry.getValue().subgroups().entrySet()) {
                    int primarySubgroup = subgroupCount(byFile.get(CLASS_A_PRIMARY), workflow, subgroup.getKey());
                    int reserveSubgroup = subgroupCount(byFile.get(CLASS_A_RESERVE), workflow, subgroup.getKey());
                    if (primarySubgroup != subgroup.getValue()
                            || reserveSubgroup != (classAUnderFrb ? 0 : subgroup.getValue()))
                        throw new InvalidRunPlan("Subgroup allocation differs from freeze: "
                                + workflow + "/" + subgroup.getKey());
                }
            }
        }
        Map<String, List<Row>> aWorkflows = new HashMap<>();
        for (Row row : byFile.get(CLASS_A_PRIMARY))
            aWorkflows.computeIfAbsent(row.workflow(), ignored -> new ArrayList<>()).add(row);
        for (var entry : aWorkflows.entrySet()) {
            int college = 0;
            int boardReview = 0;
            Map<String, Integer> strata = new HashMap<>();
            for (Row row : entry.getValue()) {
                JsonNode json = JSON.readTree(row.raw());
                String level = json.path("noteLevel").asText();
                if ("COLLEGE".equals(level)) college++;
                if ("BOARD_EXAM_REVIEW".equals(level)) boardReview++;
                strata.merge(json.path("stratum").asText(), 1, Integer::sum);
            }
            int expectedPerLevel = parameters.workflows.get(entry.getKey()).primarySize() / 2;
            if (college != expectedPerLevel || boardReview != expectedPerLevel
                    || strata.values().stream().anyMatch(count -> count > 10))
                throw new InvalidRunPlan("Class-A level or stratum allocation differs from preregistration: "
                        + entry.getKey());
        }
    }

    private static int subgroupCount(List<Row> rows, String workflow, String subgroup) throws IOException {
        int count = 0;
        for (Row row : rows)
            if (workflow.equals(row.workflow()) && subgroup.equals(JSON.readTree(row.raw()).path("subgroup").asText()))
                count++;
        return count;
    }

    private static Config readConfig() {
        String location = System.getProperty("llm.benchmark.stageRun.plan");
        if (location == null || location.isBlank())
            throw new InvalidRunPlan("llm.benchmark.stageRun.plan is required");
        return readConfig(Path.of(location), System.getenv("LLM_API_KEY"));
    }

    static Config readConfig(Path path, String key) {
        try {
            Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
            LlmModelBenchmark.Config.rejectInsideRepoForTest(path, repo);
            RunFile file = JSON.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(path.toFile(), RunFile.class);
            if (file.arm() == null || file.model() == null || file.stage() == null
                    || file.priceIn() == null || file.priceOut() == null
                    || file.forecasts() == null && file.providerBounds() == null
                    || file.outputDir() == null || file.receiptFile() == null || file.freezeFile() == null
                    || file.parametersFile() == null || file.manifests() == null
                    || file.baselineReceipts() == null
                    || file.reserveWorkflow() != null && file.t2TriggerRecord() == null
                        && file.reserveTrigger() == null)
                throw new InvalidRunPlan("Incomplete real-run input");
            if (file.reserveWorkflow() != null && file.t2TriggerRecord() != null
                    && file.reserveTrigger() != null)
                throw new InvalidRunPlan("Reserve run cannot include both trigger types");
            if (file.reserveWorkflow() == null && file.reserveTrigger() != null)
                throw new InvalidRunPlan("Reserve trigger requires reserve workflow");
            var input = new StageRunner.RunInput(file.model(), key, file.stage(),
                    null, file.forecasts() == null ? Map.of() : file.forecasts(),
                    file.priceIn(), file.priceOut(), path, file.outputDir(),
                    file.providerBounds());
            return new Config(input, file.arm(), file.freezeFile(), file.parametersFile(), file.manifests(),
                    file.reserveWorkflow(), file.explicitlySelected(), file.baselineReceipts(),
                    file.receiptFile(), null, file.t2TriggerRecord(), file.reserveTrigger());
        } catch (IOException exception) {
            throw new InvalidRunPlan("Cannot read real-run input", exception);
        }
    }
}
