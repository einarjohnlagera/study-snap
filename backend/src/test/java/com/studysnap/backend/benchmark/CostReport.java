package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Deterministic receipt-and-ledger financial disclosure, not a financial approval or a gate.
 * Receipts are trusted only to the extent of the reused readers and checks. The digest identifies
 * bytes, not when an owner reviewed them. Projections are arithmetic on owner-supplied assumptions.
 * Zero-dollar attempts may have unknown provider charges. Per-arm figures cover frozen primary
 * cases only; reserve and recheck spend is excluded and cannot reconcile to ledger stage totals.
 */
final class CostReport {
    static final class InvalidCostReportInput extends RuntimeException {
        InvalidCostReportInput(String message) { super(message); }
        InvalidCostReportInput(String message, Throwable cause) { super(message, cause); }
    }

    private static final String BASELINE = "BASELINE";
    private static final String CANDIDATE = "CANDIDATE";
    private static final String SHORT_DELIVERY = "SHORT_DELIVERY";
    private static final String NO_ASSUMPTIONS = "no projection assumptions supplied";
    private static final String NO_VOLUME = "no usage assumption supplied";
    private static final String NO_LEDGER = "no ledger evidence supplied";
    private static final String SCOPE_NOTE = "Owner financial review: means, reliability, recorded spend, uncertain usage, assumptions and outstanding uncertainties. The review means and ratio use finalSuccess rows only; failed, short-delivered and inconclusive rows do not enter them. A cheap cost per delivered case does not establish commercial acceptability of an unreliable workflow. Projections are arithmetic on owner-supplied assumptions and never gate inputs. The digest identifies bytes, not when the owner reviewed them. The owner decides financially when a review is TRIGGERED or UNDETERMINED.";
    private static final List<String> HEADERS = List.of("Baseline and candidate mean costs",
            "Delivered and attempted cases and cost ratio", "Recorded costs, attempts, retries and failed cases",
            "Missing and uncertain provider usage", "Owner-assumed monthly USD and PHP exposure",
            "Outstanding financial uncertainties");
    private static final String ZERO_NOTE = "TIMEOUT and transport-failure attempts are recorded at zero dollars; actual provider charge unknown. UNMETERED signals have uncertain usage: malformed partial usage can retain a nonzero recorded amount, and receipts do not expose per-signal dollars. Other HTTP_ERROR signals may have unknown usage. SCHEMA_OR_PARSE can mask an unmetered attempt. billedUsd is the non-additive input-plus-output figure and omits earlier no-usage failed-attempt charges. Failed-attempt spend within a delivered case cannot be isolated because the receipt stores only case totals.";
    private static final String CHECK_NOTE = "This report repeats receipt arm-label, model and primary manifest-row checks. It does not repeat FreezeGuard.verify or recheck eligible-failure-class checks, and does not perform FRB provenance, score, compatibility or classification checks. Neither this report nor ResultsPipeline.runFrb directly checks the receipt unreconciled flag. Receipt completeness beyond reused checks is unproved.";
    private static final String EXCLUSION_NOTE = "Per-arm figures cover frozen primary cases only. Recheck and reserve spend is excluded and will not reconcile with ledger stage totals.";
    private static final String RETRY_NOTE = "Retries count signals with attempt > 1. Attempts reset per generation id; reuse of a generation id across begins is unverified and could undercount retries.";
    private static final String ROUNDING_NOTE = "Derived USD and rates use 6 decimal places; PHP uses 2 decimal places; all use HALF_UP. Review figures retain their exact BigDecimal scale.";
    private static final String FLAG_NOTE = "Ledger flags are not approvable by a financial approval.";

    record Assumptions(String exchangeRateSource, BigDecimal usdToPhp, String usageSource,
                       Map<String, BigDecimal> monthlyCasesByWorkflow) {}
    record Rendered(byte[] bytes, String sha256) {}
    record Verified(String sha256, Map<String, OperationalCostReview.Result> reviewFigures,
                    Map<String, String> costFigureByWorkflow, Map<String, String> baselineChoiceByWorkflow,
                    String freezeSha256, String parametersSha256, String mappingSha256,
                    List<String> ledgerFlags) {}
    record Inputs(String freezeSha256, String parametersSha256, String mappingSha256,
                  String miniReceiptSha256, String paidReceiptSha256, String candidateReceiptSha256) {}
    record Review(BigDecimal candidateMeanUsd, BigDecimal baselineMeanUsd, int candidateDelivered,
                  int baselineDelivered, BigDecimal ratio, String status, BigDecimal triggerMultiplier) {
        static Review of(OperationalCostReview.Result result) {
            return new Review(result.candidateMeanUsd(), result.baselineMeanUsd(), result.candidateDelivered(),
                    result.baselineDelivered(), result.ratio(), result.status().name(), result.triggerMultiplier());
        }
        OperationalCostReview.Result result() {
            return new OperationalCostReview.Result(candidateMeanUsd, baselineMeanUsd, candidateDelivered,
                    baselineDelivered, ratio, OperationalCostReview.Status.valueOf(status), triggerMultiplier);
        }
    }
    record Reliability(int baselineDelivered, int baselineAttempted, BigDecimal baselineRate,
                       int candidateDelivered, int candidateAttempted, BigDecimal candidateRate) {}
    record Arm(int frozen, int attempted, int missing, int delivered, int failed, int shortDelivered,
               int shortDeliveredNullCount, int inconclusive, BigDecimal deliveryRate,
               BigDecimal deliveredBilledUsd, BigDecimal nonDeliveredBilledUsd, BigDecimal totalBilledUsd,
               BigDecimal deliveredConservativeUsd, BigDecimal nonDeliveredConservativeUsd,
               BigDecimal totalConservativeUsd,
               BigDecimal costPerDeliveredCaseUsd, BigDecimal costPerAttemptedCaseUsd,
               int llmCalls, int retries, Map<String, Integer> outcomes,
               int unmetered, int timeout, int transportFailure, int otherHttpError) {}
    record Projection(BigDecimal monthlyCases, BigDecimal baselineUsd, BigDecimal candidateUsd,
                      BigDecimal differenceUsd, BigDecimal baselinePhp, BigDecimal candidatePhp,
                      BigDecimal differencePhp, String exchangeRateSource, BigDecimal usdToPhp,
                      String usageSource) {}
    record Workflow(String name, String route, String status, Review review, String costFigure,
                    String baselineChoice, Reliability reliability, Arm baseline, Arm candidate,
                    Projection projection, String projectionNote) {}
    record Stage(String name, BigDecimal approvedCapUsd, BigDecimal finalCapUsd,
                 BigDecimal spentUsd, BigDecimal billedUsd) {}
    record Ledger(String sha256, int recordCount, List<String> flags, List<Stage> stages) {}
    record Disclosures(String scope, List<String> headers, String zeroDollarUsage, String runChecks,
                       String excludedSpend, String retryAccounting, String rounding,
                       String ledgerFlags) {}
    record ReportModel(int schema, Inputs inputs, List<Workflow> workflows, List<Ledger> ledgers,
                       String ledgerNote, List<String> ledgerFlags, List<String> uncertainties,
                       String projectionNote, Assumptions assumptions, Disclosures disclosures) {}

    private static final String TEXT_EMPTY = "";
    private static final String TEXT_SHA256 = ".sha256";
    private static final String TEXT_EMPTY_2 = ":";
    private static final String TEXT_BASELINE_41 = "BASELINE_41";
    private static final String TEXT_BASELINE_MINI = "BASELINE_MINI";
    private CostReport() {}

    @FunctionalInterface
    interface LedgerSnapshotHook {
        void afterRead(Path source) throws IOException;
    }

    /** The loader consumes copies of exactly the bytes whose digests enter the report. */
    private static final class Snapshot implements AutoCloseable {
        final Path directory;
        final byte[] freezeBytes, parameterBytes, mappingBytes, miniBytes, paidBytes, candidateBytes;
        final Path freeze, parameters, mapping, mini, paid, candidate;

        Snapshot(ResultsPipeline.FrbRunInput run) throws IOException {
            directory = Files.createTempDirectory("cost-report-snapshot-");
            try {
                freezeBytes = Files.readAllBytes(run.freeze());
                parameterBytes = Files.readAllBytes(run.parameters());
                mappingBytes = Files.readAllBytes(run.mapping());
                miniBytes = Files.readAllBytes(run.baselineMini().receipt());
                paidBytes = Files.readAllBytes(run.baseline41().receipt());
                candidateBytes = Files.readAllBytes(run.candidate().receipt());
                freeze = copy("freeze.json", freezeBytes, run.freeze());
                parameters = copy("parameters.json", parameterBytes, run.parameters());
                mapping = copy("mapping.json", mappingBytes, run.mapping());
                mini = copy("mini.json", miniBytes, null);
                paid = copy("paid.json", paidBytes, null);
                candidate = copy("candidate.json", candidateBytes, null);
            } catch (IOException | RuntimeException exception) {
                close();
                throw exception;
            }
        }

        private Path copy(String name, byte[] bytes, Path declarationSource) throws IOException {
            Path target = directory.resolve(name);
            Files.write(target, bytes, StandardOpenOption.CREATE_NEW);
            if (declarationSource != null) {
                Path declaration = declarationSource.resolveSibling(declarationSource.getFileName() + TEXT_SHA256);
                Files.write(directory.resolve(name + TEXT_SHA256), Files.readAllBytes(declaration),
                        StandardOpenOption.CREATE_NEW);
            }
            return target;
        }

        ResultsPipeline.ArmFiles arm(ResultsPipeline.ArmFiles original, Path receipt) {
            return new ResultsPipeline.ArmFiles(receipt, original.delivered(), original.recheckReceipt(),
                    original.recheckDirectory());
        }

        @Override public void close() throws IOException {
            try (var paths = Files.list(directory)) {
                for (Path path : paths.toList()) Files.delete(path);
            }
            Files.delete(directory);
        }
    }

    static Rendered render(ResultsPipeline.FrbRunInput run,
            List<ProductionSwitchEligibility.CostLedgerInput> ledgersOrNull, Assumptions assumptionsOrNull) {
        return render(run, ledgersOrNull, assumptionsOrNull, ignored -> { });
    }

    /** Test seam for proving that ledger evidence comes from the captured bytes. */
    static Rendered render(ResultsPipeline.FrbRunInput run,
            List<ProductionSwitchEligibility.CostLedgerInput> ledgersOrNull, Assumptions assumptionsOrNull,
            LedgerSnapshotHook afterLedgerRead) {
        if (run == null) throw new InvalidCostReportInput("Run required");
        if (afterLedgerRead == null) throw new InvalidCostReportInput("Ledger snapshot hook required");
        try (Snapshot snapshot = new Snapshot(run)) {
            FrozenGateParameters parameters = FrozenGateParameters.load(snapshot.parameters);
            validateAssumptions(assumptionsOrNull, parameters.workflows.keySet());
            FreezeRecord freeze = FreezeRecord.load(snapshot.freeze);
            EvidenceMapping mapping = EvidenceMapping.load(snapshot.mapping);
            if (!parameters.sha256.equals(freeze.parametersSha256())
                    || !mapping.sha256.equals(freeze.evidenceMappingSha256()))
                throw new InvalidCostReview("Cost review freeze parameter or mapping SHA-256 differs");
            Map<String, ResultsPipeline.FrozenCase> frozen = ResultsPipeline.loadCases(run.manifests(), freeze);
            String freezeHash = FreezeRecord.sha256(snapshot.freezeBytes);
            String caseSetHash = ResultsPipeline.caseSetHash(frozen);
            ResultsPipeline.ArmEvidence mini = ResultsPipeline.loadArm(snapshot.arm(run.baselineMini(), snapshot.mini), freezeHash,
                    caseSetHash, freeze.gitCommit());
            ResultsPipeline.ArmEvidence paid = ResultsPipeline.loadArm(snapshot.arm(run.baseline41(), snapshot.paid), freezeHash,
                    caseSetHash, freeze.gitCommit());
            ResultsPipeline.ArmEvidence candidate = ResultsPipeline.loadArm(snapshot.arm(run.candidate(), snapshot.candidate), freezeHash,
                    caseSetHash, freeze.gitCommit());
            if (!TEXT_BASELINE_MINI.equals(mini.receipt().arm()) || !TEXT_BASELINE_41.equals(paid.receipt().arm())
                    || !freeze.arms().containsKey(candidate.receipt().arm())
                    || !freeze.arms().get(TEXT_BASELINE_MINI).model().equals(mini.receipt().model())
                    || !freeze.arms().get(TEXT_BASELINE_41).model().equals(paid.receipt().model())
                    || !freeze.arms().get(candidate.receipt().arm()).model().equals(candidate.receipt().model()))
                throw new InvalidCostReportInput("Receipt arm or model differs from freeze");
            for (var item : frozen.entrySet()) {
                String id = item.getKey();
                ResultsPipeline.ArmEvidence baseline = OperationalCostReview.usesPaidBaseline(freeze,
                        item.getValue().workflow()) ? paid : mini;
                requireRow(item.getValue(), baseline.rows().get(id));
                requireRow(item.getValue(), candidate.rows().get(id));
            }
            Map<String, OperationalCostReview.Result> review = ResultsPipeline.operationalCostReview(
                    parameters, freeze, mapping, frozen, mini, paid, candidate);
            TreeSet<String> uncertainties = new TreeSet<>();
            List<Workflow> workflows = new ArrayList<>();
            for (String name : new TreeSet<>(parameters.workflows.keySet())) {
                boolean paidBaseline = OperationalCostReview.usesPaidBaseline(freeze, name);
                Arm baseline = arm(name, frozen, paidBaseline ? paid : mini, mapping, BASELINE, uncertainties);
                Arm target = arm(name, frozen, candidate, mapping, CANDIDATE, uncertainties);
                OperationalCostReview.Result result = review.get(name);
                if (result.status() == OperationalCostReview.Status.UNDETERMINED)
                    uncertainties.add("UNDETERMINED:" + name);
                BigDecimal volume = assumptionsOrNull == null ? null
                        : assumptionsOrNull.monthlyCasesByWorkflow().get(name);
                Projection projection = volume == null ? null : projection(volume, baseline, target, assumptionsOrNull);
                workflows.add(new Workflow(name, parameters.workflows.get(name).route(), result.status().name(),
                        Review.of(result), mapping.costFigure, paidBaseline ? "PAID" : "MINI",
                        new Reliability(baseline.delivered(), baseline.attempted(), baseline.deliveryRate(),
                                target.delivered(), target.attempted(), target.deliveryRate()), baseline, target,
                        projection, volume == null ? NO_VOLUME : null));
            }
            if (assumptionsOrNull == null) uncertainties.add(NO_ASSUMPTIONS);
            List<Ledger> ledgers = ledgerRows(ledgersOrNull, uncertainties, afterLedgerRead);
            TreeSet<String> flags = new TreeSet<>();
            ledgers.forEach(row -> flags.addAll(row.flags()));
            Inputs inputs = new Inputs(freezeHash, FreezeRecord.sha256(snapshot.parameterBytes),
                    FreezeRecord.sha256(snapshot.mappingBytes), FreezeRecord.sha256(snapshot.miniBytes),
                    FreezeRecord.sha256(snapshot.paidBytes), FreezeRecord.sha256(snapshot.candidateBytes));
            ReportModel model = new ReportModel(1, inputs, List.copyOf(workflows), ledgers,
                    ledgers.isEmpty() ? NO_LEDGER : null, List.copyOf(flags), List.copyOf(uncertainties),
                    assumptionsOrNull == null ? NO_ASSUMPTIONS : null, assumptionsOrNull,
                    new Disclosures(SCOPE_NOTE, HEADERS, ZERO_NOTE, CHECK_NOTE, EXCLUSION_NOTE,
                            RETRY_NOTE, ROUNDING_NOTE, FLAG_NOTE));
            byte[] bytes = render(model);
            return new Rendered(bytes, FreezeRecord.sha256(bytes));
        } catch (IOException exception) {
            throw new InvalidCostReportInput("Cannot read report input", exception);
        }
    }

    private static void requireRow(ResultsPipeline.FrozenCase fixture, Stage1Receipt.CaseRow row) {
        if (row != null && (!fixture.workflow().equals(row.workflow())
                || !fixture.manifestRowSha256().equals(row.manifestRowSha256())))
            throw new ResultsPipeline.InvalidInput("Receipt row differs from frozen manifest: " + row.id());
    }

    private static void validateAssumptions(Assumptions assumptions, Set<String> workflows) {
        if (assumptions == null) return;
        if (!source(assumptions.exchangeRateSource()) || !source(assumptions.usageSource())
                || assumptions.usdToPhp() == null || assumptions.usdToPhp().signum() <= 0
                || assumptions.monthlyCasesByWorkflow() == null)
            throw new InvalidCostReportInput("Invalid projection assumptions");
        assumptions.monthlyCasesByWorkflow().forEach((name, volume) -> {
            if (!workflows.contains(name) || volume == null || volume.signum() < 0)
                throw new InvalidCostReportInput("Invalid workflow volume");
        });
    }

    private static boolean source(String source) {
        if (source == null || source.isBlank() || source.length() > 200) return false;
        for (int i = 0; i < source.length(); i++)
            if (source.charAt(i) < 32 || source.charAt(i) > 126) return false;
        return true;
    }

    private static BigDecimal fixed(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.HALF_UP);
    }

    private static BigDecimal rate(int delivered, int attempted) {
        return attempted == 0 ? null : fixed(BigDecimal.valueOf(delivered).divide(
                BigDecimal.valueOf(attempted), MathContext.DECIMAL128), 6);
    }

    private static Arm arm(String workflow, Map<String, ResultsPipeline.FrozenCase> frozen,
            ResultsPipeline.ArmEvidence evidence, EvidenceMapping mapping, String role,
            TreeSet<String> uncertainties) {
        int count = 0, attempted = 0, delivered = 0, failed = 0, shortDelivered = 0, missing = 0;
        int nullCount = 0, inconclusive = 0, calls = 0, retries = 0;
        int unmetered = 0, timeout = 0, transport = 0, otherHttp = 0;
        BigDecimal deliveredBilled = BigDecimal.ZERO, otherBilled = BigDecimal.ZERO;
        BigDecimal deliveredConservative = BigDecimal.ZERO, otherConservative = BigDecimal.ZERO;
        BigDecimal selected = BigDecimal.ZERO;
        Map<String, Integer> outcomes = new TreeMap<>();
        for (var item : frozen.entrySet()) {
            if (!workflow.equals(item.getValue().workflow())) continue;
            count++;
            Stage1Receipt.CaseRow row = evidence.rows().get(item.getKey());
            if (row == null) {
                uncertainties.add("MISSING:" + workflow + TEXT_EMPTY_2 + role + TEXT_EMPTY_2 + (++missing));
                continue;
            }
            attempted++;
            if (row.finalSuccess() != (row.state() == CaseArmOutcome.State.COMPLETE))
                throw new InvalidCostReportInput("Inconsistent final success and state");
            if (row.finalSuccess()) {
                delivered++;
                deliveredBilled = deliveredBilled.add(row.billedUsd());
                deliveredConservative = deliveredConservative.add(row.conservativeUsd());
            } else {
                otherBilled = otherBilled.add(row.billedUsd());
                otherConservative = otherConservative.add(row.conservativeUsd());
                if (SHORT_DELIVERY.equals(row.failureClass()) && row.deliveredQuestionCount() == null)
                    nullCount++;
                if (row.state() == CaseArmOutcome.State.INCONCLUSIVE) inconclusive++;
                else if (SHORT_DELIVERY.equals(row.failureClass())) shortDelivered++;
                else failed++;
            }
            selected = selected.add(mapping.cost(row));
            for (Stage1Receipt.Signal signal : row.llmCalls()) {
                calls++;
                if (signal.attempt() > 1) retries++;
                outcomes.merge(signal.outcome(), 1, Integer::sum);
                switch (signal.outcome()) {
                    case "UNMETERED" -> unmetered++;
                    case "TIMEOUT" -> timeout++;
                    case "HTTP_ERROR" -> { if (signal.httpStatus() == 0) transport++; else otherHttp++; }
                    default -> { }
                }
            }
        }
        if (nullCount > 0) uncertainties.add("SHORT_DELIVERY_COUNT_UNKNOWN:" + workflow + TEXT_EMPTY_2 + role + TEXT_EMPTY_2 + nullCount);
        if (unmetered + timeout + transport > 0)
            uncertainties.add("UNCERTAIN_USAGE:" + workflow + TEXT_EMPTY_2 + role + TEXT_EMPTY_2 + (unmetered + timeout + transport));
        BigDecimal deliveredCost = "billedUsd".equals(mapping.costFigure) ? deliveredBilled : deliveredConservative;
        return new Arm(count, attempted, missing, delivered, failed, shortDelivered, nullCount, inconclusive,
                rate(delivered, attempted), deliveredBilled, otherBilled, deliveredBilled.add(otherBilled),
                deliveredConservative, otherConservative, deliveredConservative.add(otherConservative),
                delivered == 0 ? null : fixed(deliveredCost.divide(
                        BigDecimal.valueOf(delivered), MathContext.DECIMAL128), 6),
                attempted == 0 ? null : fixed(selected.divide(BigDecimal.valueOf(attempted),
                        MathContext.DECIMAL128), 6), calls, retries, Map.copyOf(outcomes),
                unmetered, timeout, transport, otherHttp);
    }

    private static Projection projection(BigDecimal volume, Arm baseline, Arm candidate, Assumptions assumptions) {
        BigDecimal b = baseline.costPerAttemptedCaseUsd() == null ? null
                : fixed(volume.multiply(baseline.costPerAttemptedCaseUsd()), 6);
        BigDecimal c = candidate.costPerAttemptedCaseUsd() == null ? null
                : fixed(volume.multiply(candidate.costPerAttemptedCaseUsd()), 6);
        BigDecimal difference = b == null || c == null ? null : fixed(c.subtract(b), 6);
        BigDecimal baselinePhp = b == null ? null : fixed(b.multiply(assumptions.usdToPhp()), 2);
        BigDecimal candidatePhp = c == null ? null : fixed(c.multiply(assumptions.usdToPhp()), 2);
        return new Projection(volume, b, c, difference, baselinePhp, candidatePhp,
                baselinePhp == null || candidatePhp == null ? null : candidatePhp.subtract(baselinePhp),
                assumptions.exchangeRateSource(), assumptions.usdToPhp(), assumptions.usageSource());
    }

    private static List<Ledger> ledgerRows(List<ProductionSwitchEligibility.CostLedgerInput> supplied,
            TreeSet<String> uncertainties, LedgerSnapshotHook afterLedgerRead) throws IOException {
        if (supplied == null || supplied.isEmpty()) return List.of();
        Set<Path> seen = new HashSet<>();
        List<Ledger> rows = new ArrayList<>();
        for (var item : supplied) {
            if (item == null || item.ledgerFile() == null)
                throw new InvalidCostReportInput("Missing ledger input");
            CostEvidenceProducer.requireExternal(item.ledgerFile());
            if (!seen.add(item.ledgerFile().toRealPath()))
                throw new InvalidCostReportInput("Duplicate ledger file");
            byte[] before = Files.readAllBytes(item.ledgerFile());
            afterLedgerRead.afterRead(item.ledgerFile());
            Path copy = Files.createTempFile("cost-report-ledger-", ".jsonl");
            CostEvidence evidence;
            try {
                Files.write(copy, before);
                evidence = CostEvidenceProducer.produce(copy, item.approved());
            } finally {
                Files.delete(copy);
            }
            if (!evidence.ledgerSha256().equals(FreezeRecord.sha256(before)))
                throw new InvalidCostReportInput("Ledger snapshot digest differs");
            List<Stage> stages = new ArrayList<>();
            for (StageCapLedger.Stage stage : StageCapLedger.Stage.values())
                stages.add(new Stage(stage.name(), item.approved().caps().get(stage),
                        evidence.capByStage().get(stage), evidence.spentByStage().get(stage),
                        evidence.billedByStage().get(stage)));
            List<String> flags = List.copyOf(evidence.flags());
            flags.forEach(flag -> uncertainties.add("LEDGER_FLAG:" + flag));
            rows.add(new Ledger(evidence.ledgerSha256(), evidence.recordCount(), flags, List.copyOf(stages)));
        }
        rows.sort(java.util.Comparator.comparing(Ledger::sha256));
        return List.copyOf(rows);
    }

    private static byte[] render(ReportModel model) {
        try { return IntegritySupport.JSON.writeValueAsBytes(json(model)); }
        catch (Exception exception) { throw new InvalidCostReportInput("Cannot render report", exception); }
    }

    private static JsonNode json(Object value) throws ReflectiveOperationException {
        if (value == null) return IntegritySupport.JSON.nullNode();
        if (value instanceof String string) return IntegritySupport.JSON.getNodeFactory().textNode(string);
        if (value instanceof BigDecimal decimal)
            return IntegritySupport.JSON.getNodeFactory().textNode(decimal.toString());
        if (value instanceof Number number) return IntegritySupport.JSON.getNodeFactory().numberNode(number.intValue());
        if (value instanceof List<?> list) {
            ArrayNode result = IntegritySupport.JSON.createArrayNode();
            for (Object item : list) result.add(json(item));
            return result;
        }
        if (value instanceof Map<?, ?> map) {
            ObjectNode result = IntegritySupport.JSON.createObjectNode();
            TreeMap<String, Object> sorted = new TreeMap<>();
            map.forEach((name, item) -> sorted.put((String) name, item));
            for (var item : sorted.entrySet()) result.set(item.getKey(), json(item.getValue()));
            return result;
        }
        if (!value.getClass().isRecord()) throw new InvalidCostReportInput("Unsupported report value");
        ObjectNode result = IntegritySupport.JSON.createObjectNode();
        for (RecordComponent component : value.getClass().getRecordComponents())
            result.set(component.getName(), json(component.getAccessor().invoke(value)));
        return result;
    }

    static Verified verify(Path reportFile, String expectedSha256) {
        try {
            if (!IntegritySupport.digest(expectedSha256))
                throw new InvalidCostReportInput("Invalid expected digest");
            Path repo = StageRunner.findRepo(Path.of(TEXT_EMPTY).toAbsolutePath()).toRealPath();
            requireOutside(reportFile, repo);
            if (!Files.isRegularFile(reportFile)) throw new InvalidCostReportInput("Report must be a regular file");
            byte[] bytes = Files.readAllBytes(reportFile);
            if (bytes.length == 0 || !FreezeRecord.sha256(bytes).equals(expectedSha256))
                throw new InvalidCostReportInput("Report digest differs");
            ReportModel model = (ReportModel) parse(IntegritySupport.JSON.readTree(bytes), ReportModel.class);
            if (model.schema() != 1 || model.inputs() == null || model.disclosures() == null)
                throw new InvalidCostReportInput("Invalid report schema");
            if (!SCOPE_NOTE.equals(model.disclosures().scope())
                    || !HEADERS.equals(model.disclosures().headers())
                    || !ZERO_NOTE.equals(model.disclosures().zeroDollarUsage())
                    || !CHECK_NOTE.equals(model.disclosures().runChecks())
                    || !EXCLUSION_NOTE.equals(model.disclosures().excludedSpend())
                    || !RETRY_NOTE.equals(model.disclosures().retryAccounting())
                    || !ROUNDING_NOTE.equals(model.disclosures().rounding())
                    || !FLAG_NOTE.equals(model.disclosures().ledgerFlags()))
                throw new InvalidCostReportInput("Report disclosure differs");
            for (String digest : List.of(model.inputs().freezeSha256(), model.inputs().parametersSha256(),
                    model.inputs().mappingSha256(), model.inputs().miniReceiptSha256(),
                    model.inputs().paidReceiptSha256(), model.inputs().candidateReceiptSha256()))
                if (!IntegritySupport.digest(digest)) throw new InvalidCostReportInput("Invalid input digest");
            if (!Arrays.equals(bytes, render(model)))
                throw new InvalidCostReportInput("Noncanonical report bytes");
            Map<String, OperationalCostReview.Result> figures = new TreeMap<>();
            Map<String, String> costFigures = new TreeMap<>();
            Map<String, String> baselineChoices = new TreeMap<>();
            for (Workflow workflow : model.workflows()) {
                if (figures.putIfAbsent(workflow.name(), workflow.review().result()) != null)
                    throw new InvalidCostReportInput("Duplicate workflow");
                costFigures.put(workflow.name(), workflow.costFigure());
                baselineChoices.put(workflow.name(), workflow.baselineChoice());
            }
            return new Verified(expectedSha256, Map.copyOf(figures), Map.copyOf(costFigures),
                    Map.copyOf(baselineChoices), model.inputs().freezeSha256(),
                    model.inputs().parametersSha256(), model.inputs().mappingSha256(),
                    List.copyOf(model.ledgerFlags()));
        } catch (InvalidCostReportInput exception) { throw exception; }
        catch (Exception exception) { throw new InvalidCostReportInput("Cannot verify report", exception); }
    }

    private static Object parse(JsonNode node, Type type) throws Exception {
        if (node == null || node.isNull()) return null;
        if (type == String.class) {
            if (!node.isTextual()) throw new InvalidCostReportInput("Expected string");
            return node.asText();
        }
        if (type == BigDecimal.class) {
            if (!node.isTextual()) throw new InvalidCostReportInput("Expected decimal string");
            return new BigDecimal(node.asText());
        }
        if (type == int.class || type == Integer.class) {
            if (!node.isInt()) throw new InvalidCostReportInput("Expected integer");
            return node.intValue();
        }
        if (type instanceof ParameterizedType parameterized) {
            if (parameterized.getRawType() == List.class) {
                if (!node.isArray()) throw new InvalidCostReportInput("Expected list");
                List<Object> result = new ArrayList<>();
                for (JsonNode child : node) result.add(parse(child, parameterized.getActualTypeArguments()[0]));
                return List.copyOf(result);
            }
            if (parameterized.getRawType() == Map.class) {
                if (!node.isObject()) throw new InvalidCostReportInput("Expected map");
                Map<String, Object> result = new TreeMap<>();
                node.fields().forEachRemaining(entry -> {
                    try { result.put(entry.getKey(), parse(entry.getValue(), parameterized.getActualTypeArguments()[1])); }
                    catch (Exception exception) { throw new InvalidCostReportInput("Invalid map value", exception); }
                });
                return Map.copyOf(result);
            }
        }
        if (!(type instanceof Class<?> recordClass) || !recordClass.isRecord())
            throw new InvalidCostReportInput("Unsupported report type");
        RecordComponent[] components = recordClass.getRecordComponents();
        Set<String> fields = new HashSet<>();
        for (RecordComponent component : components) fields.add(component.getName());
        IntegritySupport.fields(node, fields);
        Object[] args = new Object[components.length];
        Class<?>[] types = new Class<?>[components.length];
        for (int index = 0; index < components.length; index++) {
            args[index] = parse(node.get(components[index].getName()), components[index].getGenericType());
            types[index] = components[index].getType();
        }
        return recordClass.getDeclaredConstructor(types).newInstance(args);
    }

    static void requireOutside(Path file, Path repoRoot) {
        try {
            if (file == null || repoRoot == null || file.getFileName() == null)
                throw new InvalidCostReportInput("Report path required");
            for (Path segment : file)
                if ("..".equals(segment.toString())) throw new InvalidCostReportInput("Parent traversal refused");
            Path root = repoRoot.toRealPath();
            Path path = Files.exists(file, LinkOption.NOFOLLOW_LINKS)
                    ? file.toRealPath() : file.toAbsolutePath().getParent().toRealPath().resolve(file.getFileName());
            if (path.startsWith(root)) throw new InvalidCostReportInput("Report inside repository");
        } catch (InvalidCostReportInput exception) { throw exception; }
        catch (IOException exception) { throw new InvalidCostReportInput("Cannot resolve report path", exception); }
    }

    static void writeNew(Path reportFile, Rendered rendered) {
        writeNew(reportFile, rendered, () -> verify(reportFile, rendered.sha256()));
    }

    /** Test seam for a failed post-write verification. */
    static void writeNew(Path reportFile, Rendered rendered, Runnable reverify) {
        if (rendered == null || rendered.bytes() == null || reverify == null
                || !IntegritySupport.digest(rendered.sha256())
                || !FreezeRecord.sha256(rendered.bytes()).equals(rendered.sha256()))
            throw new InvalidCostReportInput("Invalid rendered report");
        Path repo = StageRunner.findRepo(Path.of(TEXT_EMPTY).toAbsolutePath());
        requireOutside(reportFile, repo);
        if (Files.exists(reportFile, LinkOption.NOFOLLOW_LINKS))
            throw new InvalidCostReportInput("Report target already exists");
        Path target;
        try { target = reportFile.toAbsolutePath().getParent().toRealPath().resolve(reportFile.getFileName()); }
        catch (IOException exception) { throw new InvalidCostReportInput("Cannot resolve report parent", exception); }
        boolean created = false;
        try {
            try (FileChannel channel = FileChannel.open(target, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE)) {
                created = true;
                ByteBuffer content = ByteBuffer.wrap(rendered.bytes());
                while (content.hasRemaining()) channel.write(content);
            }
            reverify.run();
        } catch (Exception exception) {
            if (created) try { Files.delete(target); }
            catch (IOException deleteFailure) { exception.addSuppressed(deleteFailure); }
            if (exception instanceof InvalidCostReportInput invalid) throw invalid;
            throw new InvalidCostReportInput("Cannot write and verify report", exception);
        }
    }
}
