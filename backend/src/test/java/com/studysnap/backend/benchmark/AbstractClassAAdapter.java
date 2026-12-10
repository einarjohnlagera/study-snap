package com.studysnap.backend.benchmark;

import com.studysnap.backend.config.StudySnapProperties;
import com.studysnap.backend.dto.QuizItem;
import com.studysnap.backend.util.QuizDeduplicationUtils;
import java.time.Duration;
import java.util.List;
import org.springframework.web.client.RestClient;

/** Production caller bridge and signal receipt for preregistration sections 3 and 7. */
abstract class AbstractClassAAdapter implements StageRunner.CaseCall {
    private static final String NON_QUIESCENT = "INCONCLUSIVE_NON_QUIESCENT_BATCH";
    private static final String SHORT_DELIVERY = "SHORT_DELIVERY";
    protected final ClassACaseManifest.Case item;
    private List<QuizItem> deliveredQuestions = List.of();
    private List<ProductionCallSignals.Signal> signals = List.of();
    private List<String> requestBodyDigests = List.of();
    private ClassAServiceHarness harness;

    AbstractClassAAdapter(ClassACaseManifest.Case item, ClassACaseManifest.Workflow workflow) {
        if (item.workflow() != workflow) throw new IllegalArgumentException("Wrong class-A workflow");
        this.item = item;
    }

    @Override public String id() { return item.caseId(); }
    @Override public String cellId() { return item.workflow().name() + ":" + item.stratum(); }
    @Override public String generationId() { return item.caseId(); }
    List<QuizItem> deliveredQuestions() { return deliveredQuestions; }
    @Override public Object deliveredContent() { return deliveredQuestions; }
    List<ProductionCallSignals.Signal> signals() { return signals; }
    List<String> requestBodyDigests() { return requestBodyDigests; }
    ClassAServiceHarness harness() { return harness; }

    @Override public final StageRunner.CallResult execute(RestClient client, StudySnapProperties properties,
            ArmAssertingInterceptor path) {
        String failureClass = null;
        try {
            harness = new ClassAServiceHarness(item, client, properties);
            int before = path.receipts().size();
            RuntimeException thrown = null;
            List<QuizItem> returned = null;
            try (ProductionCallSignals production = new ProductionCallSignals()) {
                try {
                    deliveredQuestions = List.copyOf(invoke(harness));
                    returned = deliveredQuestions;
                } catch (RuntimeException exception) {
                    thrown = exception;
                    failureClass = exception.getClass().getSimpleName();
                }
                BatchTaggingExecutor executor = harness.batchExecutor();
                if (executor != null) {
                    if (!executor.awaitQuiescence(quiescenceBound())) {
                        failureClass = NON_QUIESCENT;
                        path.stopRun(failureClass);
                    }
                    executor.close();
                }
                signals = production.signals();
                List<ArmAssertingInterceptor.CallReceipt> receipts = path.receipts()
                        .subList(before, path.receipts().size());
                requestBodyDigests = receipts.stream().map(ArmAssertingInterceptor.CallReceipt::bodyDigest).toList();
                if (NON_QUIESCENT.equals(failureClass))
                    return new StageRunner.CallResult(false, java.util.Set.of(), failureClass);
                StageRunner.CallResult result = production.result(generationId(),
                        failureClass == null && !deliveredQuestions.isEmpty(), failureClass, receipts);
                if (result.failureClass() != null && result.failureClass().startsWith("INCONCLUSIVE_"))
                    return result;
                // AX-4a: counted once, after quiescence, from this call's own appender and receipts.
                EventCounts counts = EventCounts.observe(production.messages(), receipts,
                        result.callGroupIds(), result.signalAttempts(), generationId(),
                        item.requestedQuestionCount(), returned);
                boolean countsMatch = requestCountsMatch(receipts, result);
                String structural = structuralFailure(deliveredQuestions, item.requestedQuestionCount());
                if (thrown == null && countsMatch && structural == null) return result.withEventCounts(counts);
                StageRunner.CallResult today = !countsMatch
                        ? production.result(generationId(), false, "INPUT_COUNT_MISMATCH", receipts)
                        : thrown != null ? result
                        : production.result(generationId(), false, structural, receipts,
                                SHORT_DELIVERY.equals(structural) ? deliveredQuestions.size() : null);
                ClassAFailureClassifier.Classification classification = ClassAFailureClassifier.classify(
                        thrown, receipts, result, deliveredQuestions.size(),
                        "DUPLICATE_DELIVERY".equals(structural), item.requestedQuestionCount(),
                        countsMatch, generationId(), harness.batchExecutor() != null);
                if (ClassAFailureClassifier.NO_RECEIPTS.equals(classification.failureClass())
                        || classification.failureClass() == null)
                    return new StageRunner.CallResult(today.delivered(), today.parseSchemaFailures(),
                            today.failureClass(), today.callGroupIds(), today.parseFailureCallIndices(),
                            today.signalKinds(), today.signalAttempts(), today.deliveredQuestionCount(),
                            classification.sourceEvidence(), counts);
                return new StageRunner.CallResult(false, result.parseSchemaFailures(),
                        classification.failureClass(), result.callGroupIds(), result.parseFailureCallIndices(),
                        result.signalKinds(), result.signalAttempts(), classification.deliveredCount(),
                        classification.sourceEvidence(), counts);
            }
        } catch (RuntimeException harnessFailure) {
            if (NON_QUIESCENT.equals(failureClass))
                return new StageRunner.CallResult(false, java.util.Set.of(), NON_QUIESCENT);
            return new StageRunner.CallResult(false, java.util.Set.of(), "UNKNOWN", List.of(),
                    java.util.Set.of(), List.of(), List.of(), null,
                    "thrown=" + harnessFailure.getClass().getSimpleName() + ";rule=HARNESS",
                    EventCounts.harnessFailure());
        }
    }

    protected Duration quiescenceBound() { return Duration.ofSeconds(10); }

    static String structuralFailure(List<QuizItem> delivered, int requested) {
        if (QuizDeduplicationUtils.uniqueQuestions(delivered, java.util.Set.of()).size() != delivered.size())
            return "DUPLICATE_DELIVERY";
        return delivered.size() < requested ? SHORT_DELIVERY : null;
    }

    protected boolean requestCountsMatch(List<ArmAssertingInterceptor.CallReceipt> receipts,
            StageRunner.CallResult result) {
        int requested = 0;
        for (int index = 0; index < receipts.size(); index++)
            if (result.signalAttempts().get(index) == 1
                    && !result.callGroupIds().get(index).startsWith(item.caseId() + "-cretry-"))
                requested += receipts.get(index).questionCount();
        return requested == item.requestedQuestionCount();
    }

    protected abstract List<QuizItem> invoke(ClassAServiceHarness harness);
}
