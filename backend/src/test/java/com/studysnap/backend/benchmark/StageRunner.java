package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.studysnap.backend.config.StudySnapProperties;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Opt-in section 5/7 spend-safe runner for already-built case calls. */
final class StageRunner {
    private static final String MALFORMED_CAPS = "Malformed llm.benchmark.stageCaps";
    private static final String FALSE = "false";
    record RunInput(String model, String key, StageCapLedger.Stage stage,
                    Map<StageCapLedger.Stage, BigDecimal> approvedCaps,
                    Map<String, ForecastReservation> forecasts, BigDecimal priceIn,
                    BigDecimal priceOut, Path inputPath, Path outputDir,
                    ProviderBoundReservation providerBounds) {
        RunInput(String model, String key, StageCapLedger.Stage stage,
                 Map<StageCapLedger.Stage, BigDecimal> approvedCaps,
                 Map<String, ForecastReservation> forecasts, BigDecimal priceIn,
                 BigDecimal priceOut, Path inputPath, Path outputDir) {
            this(model, key, stage, approvedCaps, forecasts, priceIn, priceOut, inputPath, outputDir, null);
        }
        RunInput(String model, String key, StageCapLedger.Stage stage,
                 Map<String, ForecastReservation> forecasts, BigDecimal priceIn,
                 BigDecimal priceOut, Path inputPath, Path outputDir) {
            this(model, key, stage, null, forecasts, priceIn, priceOut, inputPath, outputDir, null);
        }
    }
    record AttemptRef(String generationId, int attempt) {}
    /** In-memory adapter result. A converted class-A harness throw is non-null, so the
     * three-consecutive-HTTP-errors result-null exemption does not apply to it. The runner
     * still ends the path in finally and retains the adapter class on a stopped ledger.
     */
    record CallResult(boolean delivered, Set<AttemptRef> parseSchemaFailures, String failureClass,
                      List<String> callGroupIds, Set<Integer> parseFailureCallIndices,
                      List<AttemptOutcome.Kind> signalKinds, List<Integer> signalAttempts,
                      Integer deliveredQuestionCount, String failureEvidence, EventCounts eventCounts) {
        CallResult(boolean delivered, Set<AttemptRef> parseSchemaFailures, String failureClass,
                   List<String> callGroupIds, Set<Integer> parseFailureCallIndices,
                   List<AttemptOutcome.Kind> signalKinds, List<Integer> signalAttempts,
                   Integer deliveredQuestionCount, String failureEvidence) {
            this(delivered, parseSchemaFailures, failureClass, callGroupIds, parseFailureCallIndices,
                    signalKinds, signalAttempts, deliveredQuestionCount, failureEvidence, null);
        }
        /** AX-4a: the same result carrying reporting-only counts; every other component is unchanged. */
        CallResult withEventCounts(EventCounts counts) {
            return new CallResult(delivered, parseSchemaFailures, failureClass, callGroupIds,
                    parseFailureCallIndices, signalKinds, signalAttempts, deliveredQuestionCount,
                    failureEvidence, counts);
        }
        CallResult(boolean delivered, Set<AttemptRef> parseSchemaFailures, String failureClass,
                   List<String> callGroupIds, Set<Integer> parseFailureCallIndices,
                   List<AttemptOutcome.Kind> signalKinds, List<Integer> signalAttempts,
                   Integer deliveredQuestionCount) {
            this(delivered, parseSchemaFailures, failureClass, callGroupIds, parseFailureCallIndices,
                    signalKinds, signalAttempts, deliveredQuestionCount, null);
        }
        CallResult(boolean delivered, Set<AttemptRef> parseSchemaFailures, String failureClass,
                   List<String> callGroupIds, Set<Integer> parseFailureCallIndices,
                   List<AttemptOutcome.Kind> signalKinds, List<Integer> signalAttempts) {
            this(delivered, parseSchemaFailures, failureClass, callGroupIds, parseFailureCallIndices,
                    signalKinds, signalAttempts, null);
        }
        CallResult(boolean delivered, Set<AttemptRef> parseSchemaFailures, String failureClass) {
            this(delivered, parseSchemaFailures, failureClass, List.of(), Set.of(), List.of(), List.of());
        }
    }
    interface CaseCall {
        String id();
        String cellId();
        String generationId();
        CallResult execute(RestClient client, StudySnapProperties properties,
                           ArmAssertingInterceptor path) throws Exception;
        default Object deliveredContent() { return null; }
    }
    interface RunPlanProvider {
        RunInput input();
        List<CaseCall> cases();
        default FreezeGuard.Verified verify() {
            throw new FreezeRecord.InvalidFreeze("A verified freeze record is required for a real run");
        }
        default void afterRun(RunSummary summary) throws Exception {}
    }
    record RunSummary(List<CaseArmOutcome> outcomes, StageCapLedger ledger,
                      Map<String, List<ArmAssertingInterceptor.CallReceipt>> callsByCase,
                      Map<String, Object> deliveredByCase) {
        RunSummary(List<CaseArmOutcome> outcomes, StageCapLedger ledger,
                   Map<String, List<ArmAssertingInterceptor.CallReceipt>> callsByCase) {
            this(outcomes, ledger, callsByCase, Map.of());
        }
    }

    @Test void stageRun() throws Exception {
        assumeTrue(Boolean.getBoolean("llm.benchmark.stageRun"), "opt-in stage runner skipped");
        String providerClass = System.getProperty("llm.benchmark.stageRun.provider");
        if (providerClass == null || providerClass.isBlank())
            throw new IllegalArgumentException("llm.benchmark.stageRun.provider is required");
        Map<StageCapLedger.Stage, BigDecimal> caps = parseCaps(requiredProperty("llm.benchmark.stageCaps"));
        Path file = Path.of(requiredProperty("llm.benchmark.stageLedger"));
        String initProperty = System.getProperty("llm.benchmark.stageLedger.init", FALSE);
        if (!"true".equals(initProperty) && !FALSE.equals(initProperty))
            throw new IllegalArgumentException("llm.benchmark.stageLedger.init must be true or false");
        RunPlanProvider provider = (RunPlanProvider) Class.forName(providerClass).getDeclaredConstructor().newInstance();
        RunInput input = provider.input();
        LlmModelBenchmark.Config.requireKeyForTest(input.key());
        if (input.approvedCaps() != null)
            throw new IllegalArgumentException("RunPlanProvider must not supply caps; use llm.benchmark.stageCaps");
        FreezeGuard.Verified verified = provider.verify();
        List<CaseCall> cases = provider.cases();
        try (StageCapLedger ledger = StageCapLedger.open(file, caps, Boolean.parseBoolean(initProperty))) {
            RunSummary summary = runVerified(input, cases, ledger, verified);
            provider.afterRun(summary);
        }
    }

    private static String requiredProperty(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " is required");
        return value;
    }
    static Map<StageCapLedger.Stage, BigDecimal> parseCaps(String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("llm.benchmark.stageCaps is required");
        Map<StageCapLedger.Stage, BigDecimal> caps = new EnumMap<>(StageCapLedger.Stage.class);
        for (String entry : text.split(",", -1)) {
            String[] parts = entry.split(":", -1);
            if (parts.length != 2 || !parts[1].matches("[0-9]+(\\.[0-9]+)?"))
                throw new IllegalArgumentException(MALFORMED_CAPS);
            StageCapLedger.Stage stage;
            try { stage = StageCapLedger.Stage.valueOf(parts[0]); }
            catch (IllegalArgumentException ex) { throw new IllegalArgumentException(MALFORMED_CAPS, ex); }
            BigDecimal cap = new BigDecimal(parts[1]);
            if (cap.signum() <= 0 || caps.putIfAbsent(stage, cap) != null)
                throw new IllegalArgumentException(MALFORMED_CAPS);
        }
        return Map.copyOf(caps);
    }

    static RunSummary run(RunInput input, ClientHttpRequestFactory requestFactory,
                          List<CaseCall> cases) throws Exception {
        if (input.approvedCaps() == null)
            throw new IllegalArgumentException("File-backed ledger required when RunInput carries no caps");
        return run(input, requestFactory, cases, new StageCapLedger(input.approvedCaps()));
    }

    static RunSummary run(RunInput input, ClientHttpRequestFactory requestFactory,
                          List<CaseCall> cases, StageCapLedger ledger) throws Exception {
        if (requestFactory == null || requestFactory instanceof SimpleClientHttpRequestFactory)
            throw new FreezeRecord.InvalidFreeze("Direct run requires an offline stub transport");
        return runInternal(input, requestFactory, cases, ledger, null);
    }

    static RunSummary run(StageRunner.RunInput input, ClientHttpRequestFactory requestFactory,
                          List<CaseCall> cases, StageCapLedger ledger,
                          StageCapLedger.Reservation budget) throws Exception {
        if (requestFactory == null || requestFactory instanceof SimpleClientHttpRequestFactory)
            throw new FreezeRecord.InvalidFreeze("Direct run requires an offline stub transport");
        return runInternal(input, requestFactory, cases, ledger, budget);
    }

    static RunSummary runVerified(RunInput input, List<CaseCall> cases,
                                  StageCapLedger ledger, FreezeGuard.Verified verified) throws Exception {
        if (verified == null || !verified.real())
            throw new FreezeRecord.InvalidFreeze("Verified real freeze record required");
        requireProviderBounds(input);
        return runInternal(input, null, cases, ledger, null);
    }

    static RunSummary runVerified(RunInput input, List<CaseCall> cases,
                                  StageCapLedger ledger, FreezeGuard.Verified verified,
                                  StageCapLedger.Reservation budget) throws Exception {
        if (verified == null || !verified.real())
            throw new FreezeRecord.InvalidFreeze("Verified real freeze record required");
        requireProviderBounds(input);
        return runInternal(input, null, cases, ledger, budget);
    }

    private static void requireProviderBounds(RunInput input) {
        if (input.providerBounds() == null)
            throw new StageCapLedger.SpendStop(ProviderBoundReservation.TABLE_REQUIRED);
    }

    private static RunSummary runInternal(RunInput input, ClientHttpRequestFactory requestFactory,
                          List<CaseCall> cases, StageCapLedger ledger,
                          StageCapLedger.Reservation budget) throws Exception {
        LlmModelBenchmark.Config.requireKeyForTest(input.key());
        if (input.approvedCaps() != null
                && !ledger.approvedCaps().equals(new StageCapLedger(input.approvedCaps()).approvedCaps()))
            throw new IllegalArgumentException("Ledger caps differ from run input");
        if (input.priceIn() == null || input.priceOut() == null
                || input.priceIn().signum() < 0 || input.priceOut().signum() < 0)
            throw new IllegalArgumentException("Prices must be nonnegative");
        if (input.providerBounds() == null)
            for (ForecastReservation forecast : input.forecasts().values())
                if (forecast.priceIn().compareTo(input.priceIn()) != 0
                        || forecast.priceOut().compareTo(input.priceOut()) != 0)
                    throw new IllegalArgumentException("Forecast prices differ from meter prices");
        if (ledger.cap(input.stage()) == null) throw new StageCapLedger.SpendStop("No approved cap for " + input.stage());
        Path repo = findRepo(Path.of("").toAbsolutePath().normalize());
        if (input.inputPath() != null) LlmModelBenchmark.Config.rejectInsideRepoForTest(input.inputPath(), repo);
        LlmModelBenchmark.Config.rejectInsideRepoForTest(input.outputDir(), repo);
        ObjectMapper mapper = new ObjectMapper();
        ArmAssertingInterceptor path = new ArmAssertingInterceptor(mapper, input.model(), input.key(),
                input.outputDir(), ledger, input.stage(), input.priceIn(), input.priceOut(),
                input.forecasts(), input.providerBounds(), budget);
        StudySnapProperties properties = ArmRouting.forModel(input.model(), input.key());
        if (requestFactory != null) properties.getLlm().getApi().setBaseUrl("https://offline.invalid");
        requireAllSlots(properties);
        Files.createDirectories(input.outputDir());
        RestClient client = RestClient.builder()
                .requestFactory(requestFactory == null ? productionFactory(properties) : requestFactory)
                .baseUrl(properties.getLlm().getApi().getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + input.key())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .requestInterceptor(path).build();
        List<CaseArmOutcome> outcomes = new ArrayList<>();
        Map<String, List<ArmAssertingInterceptor.CallReceipt>> callsByCase = new LinkedHashMap<>();
        Map<String, Object> deliveredByCase = new LinkedHashMap<>();
        for (CaseCall item : cases) {
            if (ledger.stopped()) {
                outcomes.add(CaseArmOutcome.classify(item.id(), List.of(), false, true, "INCONCLUSIVE"));
                continue;
            }
            int before = path.receipts().size();
            CallResult result = null;
            String failure = null;
            try {
                path.begin(item.generationId(), item.cellId());
                result = item.execute(client, properties, path);
            } catch (Exception ex) {
                failure = ex instanceof AbstractClassBAdapter.InputDefect ? "INPUT_DEFECT"
                        : ex instanceof ArmAssertingInterceptor.ArmMismatch ? "ARM_MISMATCH" : "HTTP_ERROR";
            } finally {
                path.end();
            }
            List<MeteringInterceptor.Call> newCalls = path.receipts().subList(before, path.receipts().size())
                    .stream().map(ArmAssertingInterceptor.CallReceipt::call).toList();
            callsByCase.put(item.id(), List.copyOf(path.receipts().subList(before, path.receipts().size())));
            Set<AttemptRef> parseFailures = result == null ? Set.of() : result.parseSchemaFailures();
            List<AttemptOutcome> attempts = new ArrayList<>();
            for (int index = 0; index < newCalls.size(); index++) {
                MeteringInterceptor.Call call = newCalls.get(index);
                boolean parseFailure = parseFailures.contains(new AttemptRef(call.generationId(), call.attempt()))
                        || result != null && result.parseFailureCallIndices().contains(index);
                AttemptOutcome original = AttemptOutcome.from(call, parseFailure);
                String groupId = result != null && index < result.callGroupIds().size()
                        ? result.callGroupIds().get(index) : original.generationId();
                AttemptOutcome.Kind signalKind = result != null && index < result.signalKinds().size()
                        ? result.signalKinds().get(index) : AttemptOutcome.Kind.OK;
                AttemptOutcome.Kind kind = signalKind == AttemptOutcome.Kind.OK ? original.kind() : signalKind;
                int signalAttempt = result != null && index < result.signalAttempts().size()
                        ? result.signalAttempts().get(index) : original.attempt();
                attempts.add(new AttemptOutcome(groupId, signalAttempt, kind,
                        original.parseSchemaFailure(), original.conservativeUsd(), original.billedUsd()));
            }
            boolean stoppedBeforeCompletion = ledger.stopped()
                    && !("Three consecutive HTTP errors".equals(ledger.stopReason()) && result == null);
            if (result != null && result.failureClass() != null
                    && result.failureClass().startsWith("INCONCLUSIVE_"))
                stoppedBeforeCompletion = true;
            String failureClass = result != null ? result.failureClass() : failure;
            outcomes.add(CaseArmOutcome.classify(item.id(), attempts,
                    result != null && result.delivered(), stoppedBeforeCompletion, failureClass,
                    result == null ? null : result.deliveredQuestionCount(),
                    result == null ? null : result.failureEvidence(),
                    result == null ? null : result.eventCounts()));
            if (result != null && result.delivered() && !stoppedBeforeCompletion
                    && item.deliveredContent() != null)
                deliveredByCase.put(item.id(), item.deliveredContent());
        }
        writeSummary(input, ledger, outcomes, mapper);
        return new RunSummary(List.copyOf(outcomes), ledger, Map.copyOf(callsByCase), Map.copyOf(deliveredByCase));
    }

    /** Same connect and read timeouts as production (preregistration section 3): a latency or timeout
     * result is only comparable if the benchmark client carries the configured deadlines. */
    static SimpleClientHttpRequestFactory productionFactory(StudySnapProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(java.time.Duration.ofSeconds(properties.getLlm().getApi().getConnectTimeoutSeconds()));
        factory.setReadTimeout(java.time.Duration.ofSeconds(properties.getLlm().getApi().getReadTimeoutSeconds()));
        return factory;
    }

    private static void requireAllSlots(StudySnapProperties properties) {
        var settings = properties.getSettings();
        for (String model : List.of(settings.getModelFree(), settings.getModelPremium(),
                settings.getModelInteractiveQuiz(), settings.getModelPaidInteractive(), settings.getModelCritique()))
            if (model == null || model.isBlank()) throw new IllegalArgumentException("Every arm model slot is required");
    }
    static Path findRepo(Path start) {
        for (Path path = start; path != null; path = path.getParent())
            if (Files.exists(path.resolve(".git"))) return path;
        throw new IllegalArgumentException("Cannot locate git working tree");
    }
    private static void writeSummary(RunInput input, StageCapLedger ledger,
                                     List<CaseArmOutcome> outcomes, ObjectMapper mapper) throws IOException {
        Map<String, Object> summary = new LinkedHashMap<>();
        Map<String, Object> stages = new LinkedHashMap<>();
        for (StageCapLedger.Stage stage : StageCapLedger.Stage.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("spent", ledger.spent(stage)); row.put("billed", ledger.billed(stage));
            row.put("inFlight", ledger.inFlight(stage)); row.put("attempts", ledger.attempts(stage));
            row.put("remaining", ledger.remaining(stage)); stages.put(stage.name(), row);
        }
        summary.put("stages", stages);
        summary.put("cellSpent", ledger.cellSpending());
        summary.put("largestSingleCallOvershoot", ledger.largestOvershoot());
        summary.put("ledgerRecordCount", ledger.recordCount());
        summary.put("unreconciled", ledger.unreconciled());
        if (ledger.createdAt() != null) summary.put("ledgerCreatedAt", ledger.createdAt().toString());
        summary.put("connectTimeoutSeconds", ArmRouting.forModel(input.model(), input.key()).getLlm().getApi().getConnectTimeoutSeconds());
        summary.put("readTimeoutSeconds", ArmRouting.forModel(input.model(), input.key()).getLlm().getApi().getReadTimeoutSeconds());
        summary.put("stopReason", ledger.stopReason());
        summary.put("outcomes", outcomes.stream().map(outcome -> Map.of(
                "caseArmId", outcome.caseArmId(), "state", outcome.state().name(),
                "firstAttemptClean", outcome.firstAttemptClean(), "finalSuccess", outcome.finalSuccess(),
                "retried", outcome.retried())).toList());
        summary.put("inconclusive", outcomes.stream().filter(o -> o.state() == CaseArmOutcome.State.INCONCLUSIVE)
                .map(CaseArmOutcome::caseArmId).toList());
        String text = mapper.writeValueAsString(summary).replace(input.key(), "[REDACTED]");
        Files.writeString(input.outputDir().resolve("summary.json"), text);
    }
}
