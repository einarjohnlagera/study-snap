package com.studysnap.backend.benchmark;

import com.studysnap.backend.service.impl.OpenAiLlmStudyPackService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import static org.assertj.core.api.Assertions.assertThat;

/** Cross-thread signal alignment for preregistration sections 5 and 7. */
class ProductionCallSignalsBatchTest {
    private static final String CASE_ID = "alignment";
    private static final String BATCH_ONE = "-batch-1";
    private static final String BATCH_TWO = "-batch-2";
    private static final String SUCCESS = "SUCCESS";
    private static final String PARSE = "SCHEMA_OR_PARSE";
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String MODEL = "gpt-6-luna";
    private static final String CRETRY_ONE = CASE_ID + "-cretry-1";
    private static final String CRETRY_TWO = CASE_ID + "-cretry-2";
    private static final String PREFIX = "action=llm_call operation=note_lib_long_exam route=INTERACTIVE_QUIZ "
            + "model=gpt-6-luna attempt=1 outcome=";

    @Test void alignsSignalWithinBatchEvenWhenGlobalOrderIsReversed() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            emit(CASE_ID + BATCH_TWO, SUCCESS);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_TWO), receipt(CASE_ID + BATCH_ONE)));
            assertThat(result.callGroupIds()).containsExactly(CASE_ID + BATCH_TWO, CASE_ID + BATCH_ONE);
            assertThat(result.parseFailureCallIndices()).isEqualTo(Set.of(1));
            assertThat(result.failureClass()).isNull();
        }
    }

    @Test void countMismatchInsideBatchIsInconclusiveEvenWhenTotalsMatch() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, SUCCESS);
            emit(CASE_ID + BATCH_ONE, SUCCESS);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE), receipt(CASE_ID + BATCH_TWO)));
            assertThat(result.delivered()).isFalse();
            assertThat(result.failureClass()).isEqualTo(ProductionCallSignals.SIGNAL_MISMATCH);
        }
    }

    /** Wrong-size retry stays SIGNAL_MISMATCH; the parent count alone never verifies a retry. */
    @Test void batchTaggedSuffixWithWrongSizeStillMismatches() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            MDC.put(BatchTaggingExecutor.MDC_KEY, CASE_ID + BATCH_ONE);
            try {
                LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(
                        "action=llm_call operation=note_lib_long_exam_consistency_retry "
                                + "route=INTERACTIVE_QUIZ model=gpt-6-luna attempt=1 outcome=SUCCESS");
            } finally {
                MDC.remove(BatchTaggingExecutor.MDC_KEY);
            }
            var result = signals.result(CASE_ID, true, null,
                    List.of(receipt(CASE_ID + BATCH_ONE), receipt(CASE_ID + BATCH_ONE)));
            assertThat(result.failureClass()).isEqualTo(ProductionCallSignals.SIGNAL_MISMATCH);
        }
    }

    /** A count-one batch retry keeps its parent's attempt and gets a cretry group; parse index 0 survives. */
    @Test void batchTaggedRetryUsesOwnGroupAndParentAttempt() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            emitRetry(CASE_ID + BATCH_ONE, 1, SUCCESS, ROUTE, MODEL);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE, 15), receipt(CASE_ID + BATCH_ONE, 1)));
            assertThat(result.callGroupIds()).containsExactly(CASE_ID + BATCH_ONE, CRETRY_ONE);
            assertThat(result.signalAttempts()).containsExactly(1, 1);
            assertThat(result.parseFailureCallIndices()).isEqualTo(Set.of(0));
        }
    }

    /** A deferred successful retry may log SCHEMA_OR_PARSE when a later item fails; its own
     * outcome does not undo verification against the batch parent. */
    @Test void batchRetryOwnParseOutcomeStillVerifies() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            emitRetry(CASE_ID + BATCH_ONE, 1, PARSE, ROUTE, MODEL);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE, 15), receipt(CASE_ID + BATCH_ONE, 1)));
            assertThat(result.callGroupIds()).containsExactly(CASE_ID + BATCH_ONE, CRETRY_ONE);
            assertThat(result.parseFailureCallIndices()).isEqualTo(Set.of(0, 1));
        }
    }

    /** Interleaved batch and sequential chains each retain their own parent; both retries are verified. */
    @Test void interleavedChainsDoNotShareParents() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            emit(CASE_ID + BATCH_TWO, SUCCESS);
            LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(PREFIX + SUCCESS);
            emitRetry(CASE_ID + BATCH_ONE, 1, SUCCESS, ROUTE, MODEL);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE), receipt(CASE_ID + BATCH_TWO),
                    receipt(CASE_ID + "-worker-1"), receipt(CASE_ID + BATCH_ONE, 1)));
            assertThat(result.callGroupIds()).containsExactly(CASE_ID + BATCH_ONE,
                    CASE_ID + BATCH_TWO, CASE_ID + "-seq-1", CRETRY_ONE);
        }
    }

    /** A retry does not advance batch attempts; wrapper attempt two becomes the next parent. */
    @Test void batchRetryDoesNotAdvanceAttemptAndAttemptTwoCanHaveOwnRetry() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            emitRetry(CASE_ID + BATCH_ONE, 1, SUCCESS, ROUTE, MODEL);
            emit(CASE_ID + BATCH_ONE, 2, PARSE);
            emitRetry(CASE_ID + BATCH_ONE, 2, SUCCESS, ROUTE, MODEL);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE, 10), receipt(CASE_ID + BATCH_ONE, 1),
                    receipt(CASE_ID + BATCH_ONE, 2, 10), receipt(CASE_ID + BATCH_ONE, 2, 1)));
            assertThat(result.callGroupIds()).containsExactly(CASE_ID + BATCH_ONE,
                    CRETRY_ONE, CASE_ID + BATCH_ONE, CRETRY_TWO);
            assertThat(result.signalAttempts()).containsExactly(1, 1, 2, 2);
        }
    }

    /** Wrong attempt, empty retry size, and route or model drift cannot verify a batch retry. */
    @Test void batchRetryRequiresSameAttemptPositiveSizeRouteAndModel() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            emitRetry(CASE_ID + BATCH_ONE, 2, SUCCESS, ROUTE, MODEL);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE), receipt(CASE_ID + BATCH_ONE, 2, 1)));
            assertThat(result.callGroupIds()).containsExactly(CASE_ID + BATCH_ONE, CASE_ID + BATCH_ONE);
            assertThat(result.signalAttempts()).containsExactly(1, 2);
        }
        assertBatchMismatch(1, 0, ROUTE, MODEL, 10);
        assertBatchMismatch(1, 1, "OTHER_ROUTE", MODEL, 10);
        assertBatchMismatch(1, 1, ROUTE, "other-model", 10);
    }

    /** A parent requesting one question permits one retry; a second is an ordinary invalid batch attempt. */
    @Test void batchRetryCapIsPerParent() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            emitRetry(CASE_ID + BATCH_ONE, 1, SUCCESS, ROUTE, MODEL);
            emitRetry(CASE_ID + BATCH_ONE, 1, SUCCESS, ROUTE, MODEL);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE, 1), receipt(CASE_ID + BATCH_ONE, 1),
                    receipt(CASE_ID + BATCH_ONE, 1)));
            assertThat(result.failureClass()).isEqualTo(ProductionCallSignals.SIGNAL_MISMATCH);
        }
    }

    /** Parent receipts outside [200,300) and a zero-question parent never verify a batch retry. */
    @Test void batchParentStatusAndCountBoundaries() {
        for (int status : List.of(199, 300)) {
            try (var signals = new ProductionCallSignals()) {
                emit(CASE_ID + BATCH_ONE, PARSE);
                emitRetry(CASE_ID + BATCH_ONE, 1, SUCCESS, ROUTE, MODEL);
                var result = signals.result(CASE_ID, true, null, List.of(
                        receipt(CASE_ID + BATCH_ONE, 1, 10, status), receipt(CASE_ID + BATCH_ONE, 1)));
                assertThat(result.failureClass()).isEqualTo(ProductionCallSignals.SIGNAL_MISMATCH);
            }
        }
        assertBatchMismatch(1, 1, ROUTE, MODEL, 0);
    }

    /** A successful parent or a different suffixed operation cannot verify a batch retry. */
    @Test void batchParentMustFailParseAndOperationMustMatch() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, SUCCESS);
            emitRetry(CASE_ID + BATCH_ONE, 1, SUCCESS, ROUTE, MODEL);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE), receipt(CASE_ID + BATCH_ONE, 1)));
            assertThat(result.failureClass()).isEqualTo(ProductionCallSignals.SIGNAL_MISMATCH);
        }
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            emitLine(CASE_ID + BATCH_ONE, "other_consistency_retry", 1, SUCCESS,
                    ROUTE, MODEL);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE), receipt(CASE_ID + BATCH_ONE, 1)));
            assertThat(result.failureClass()).isEqualTo(ProductionCallSignals.SIGNAL_MISMATCH);
        }
    }

    /** An extra unsuffixed batch call at attempt one is not silently treated as a retry. */
    @Test void unsuffixedExtraBatchCallStillMismatches() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            emit(CASE_ID + BATCH_ONE, SUCCESS);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE), receipt(CASE_ID + BATCH_ONE)));
            assertThat(result.failureClass()).isEqualTo(ProductionCallSignals.SIGNAL_MISMATCH);
        }
    }

    private static void assertBatchMismatch(int attempt, int count, String route, String model, int parentCount) {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, PARSE);
            emitRetry(CASE_ID + BATCH_ONE, attempt, SUCCESS, route, model);
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE, parentCount), receipt(CASE_ID + BATCH_ONE, count)));
            assertThat(result.failureClass()).isEqualTo(ProductionCallSignals.SIGNAL_MISMATCH);
        }
    }

    private static void emitRetry(String batch, int attempt, String outcome, String route, String model) {
        emitLine(batch, "note_lib_long_exam_consistency_retry", attempt, outcome, route, model);
    }

    private static void emit(String batch, int attempt, String outcome) {
        emitLine(batch, "note_lib_long_exam", attempt, outcome, ROUTE, MODEL);
    }

    private static void emitLine(String batch, String operation, int attempt, String outcome,
            String route, String model) {
        MDC.put(BatchTaggingExecutor.MDC_KEY, batch);
        try {
            LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(
                    "action=llm_call operation={} route={} model={} attempt={} outcome={}",
                    operation, route, model, attempt, outcome);
        } finally {
            MDC.remove(BatchTaggingExecutor.MDC_KEY);
        }
    }

    @Test void unbatchedLongFallbackReplacementUsesConsistencyGroup() {
        try (var signals = new ProductionCallSignals()) {
            emit(CASE_ID + BATCH_ONE, SUCCESS);
            LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(PREFIX + PARSE);
            LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(
                    "action=llm_call operation=note_lib_long_exam_consistency_retry "
                            + "route=INTERACTIVE_QUIZ model=gpt-6-luna attempt=1 outcome=SUCCESS");
            var result = signals.result(CASE_ID, true, null, List.of(
                    receipt(CASE_ID + BATCH_ONE), receipt(CASE_ID + "-worker-1"),
                    receipt(CASE_ID + "-worker-1", 1)));
            assertThat(result.callGroupIds()).containsExactly(
                    CASE_ID + BATCH_ONE, CASE_ID + "-seq-1", CRETRY_ONE);
        }
    }

    private static void emit(String batch, String outcome) {
        MDC.put(BatchTaggingExecutor.MDC_KEY, batch);
        try { LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(PREFIX + outcome); }
        finally { MDC.remove(BatchTaggingExecutor.MDC_KEY); }
    }

    private static ArmAssertingInterceptor.CallReceipt receipt(String generationId) {
        return receipt(generationId, 10);
    }

    private static ArmAssertingInterceptor.CallReceipt receipt(String generationId, int count) {
        return receipt(generationId, 1, count);
    }

    private static ArmAssertingInterceptor.CallReceipt receipt(String generationId, int attempt, int count) {
        return receipt(generationId, attempt, count, 200);
    }

    private static ArmAssertingInterceptor.CallReceipt receipt(String generationId, int attempt, int count,
            int status) {
        var call = new MeteringInterceptor.Call(generationId, "LONG_EXAM:synthetic", attempt, 1, status,
                null, 0, List.of(), 0, true, 0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, null, false);
        return new ArmAssertingInterceptor.CallReceipt(call, count, "digest");
    }
}
