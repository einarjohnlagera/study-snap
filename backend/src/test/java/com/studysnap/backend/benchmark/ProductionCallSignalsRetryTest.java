package com.studysnap.backend.benchmark;

import com.studysnap.backend.service.impl.OpenAiLlmStudyPackService;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;

/** Synthetic logged signals and metered receipts pin every sequential recognition condition. */
class ProductionCallSignalsRetryTest {
    private static final String CASE_ID = "retry-case";
    private static final String OPERATION = "note_lib_teacher_quiz";
    private static final String RETRY = OPERATION + "_consistency_retry";
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String MODEL = "gpt-6-luna";
    private static final String PARSE = "SCHEMA_OR_PARSE";
    private static final String SUCCESS = "SUCCESS";
    private static final String HTTP_ERROR = "HTTP_ERROR";

    private record Fixture(String operation, String route, String model, int attempt,
                           String outcome, int status, int count) {}

    private static Fixture parent(int attempt, String outcome, int status, int count) {
        return new Fixture(OPERATION, ROUTE, MODEL, attempt, outcome, status, count);
    }

    private static Fixture retry(int attempt, String outcome, int status, int count) {
        return new Fixture(RETRY, ROUTE, MODEL, attempt, outcome, status, count);
    }

    private static StageRunner.CallResult align(Fixture... fixtures) {
        try (var signals = new ProductionCallSignals()) {
            List<ArmAssertingInterceptor.CallReceipt> receipts = new java.util.ArrayList<>();
            for (Fixture fixture : fixtures) {
                LoggerFactory.getLogger(OpenAiLlmStudyPackService.class).info(
                        "action=llm_call operation={} route={} model={} attempt={} outcome={}",
                        fixture.operation(), fixture.route(), fixture.model(),
                        fixture.attempt(), fixture.outcome());
                var call = new MeteringInterceptor.Call(CASE_ID + "-worker-1", "TEACHER_QUIZ:synthetic",
                        fixture.attempt(), 1, fixture.status(), null, 0, List.of(), 0,
                        true, 0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, null, false);
                receipts.add(new ArmAssertingInterceptor.CallReceipt(call, fixture.count(), "digest"));
            }
            return signals.result(CASE_ID, false, null, receipts);
        }
    }

    private static void ordinary(Fixture candidate) {
        StageRunner.CallResult result = align(parent(1, PARSE, 200, 10), candidate);
        assertThat(result.callGroupIds()).containsExactly(CASE_ID + "-seq-1", CASE_ID + "-seq-2");
        assertThat(result.failureClass()).isNull();
    }

    @Test void verifiedRetryKeepsLoggedAttemptAndDoesNotAdvanceSequenceOrParentAttempt() {
        var result = align(parent(1, PARSE, 200, 10), retry(1, SUCCESS, 200, 1),
                parent(2, SUCCESS, 200, 10));
        assertThat(result.callGroupIds()).containsExactly(
                CASE_ID + "-seq-1", CASE_ID + "-cretry-1", CASE_ID + "-seq-1");
        assertThat(result.signalAttempts()).containsExactly(1, 1, 2);
    }

    @Test void failedEarlierRetryStillAllowsSecondReplacement() {
        var result = align(parent(1, PARSE, 200, 10), retry(1, HTTP_ERROR, 503, 1),
                retry(1, SUCCESS, 200, 1));
        assertThat(result.callGroupIds()).containsExactly(
                CASE_ID + "-seq-1", CASE_ID + "-cretry-1", CASE_ID + "-cretry-2");
    }

    @Test void wrongSizeOutcomeOperationRouteModelAndAttemptAreNotExcused() {
        ordinary(retry(1, SUCCESS, 200, 2));
        ordinary(new Fixture("other_consistency_retry", ROUTE, MODEL, 1, SUCCESS, 200, 1));
        ordinary(new Fixture(RETRY, "PAID_INTERACTIVE", MODEL, 1, SUCCESS, 200, 1));
        ordinary(new Fixture(RETRY, ROUTE, "other-model", 1, SUCCESS, 200, 1));
        var wrongAttempt = align(parent(1, PARSE, 200, 10), retry(2, SUCCESS, 200, 1));
        assertThat(wrongAttempt.callGroupIds()).containsExactly(CASE_ID + "-seq-1", CASE_ID + "-seq-1");
        assertThat(wrongAttempt.signalAttempts()).containsExactly(1, 2);
    }

    @Test void nonParseAndNon2xxParentAreNotExcused() {
        assertThat(align(parent(1, SUCCESS, 200, 10), retry(1, SUCCESS, 200, 1)).callGroupIds())
                .containsExactly(CASE_ID + "-seq-1", CASE_ID + "-seq-2");
        assertThat(align(parent(1, PARSE, 503, 10), retry(1, SUCCESS, 200, 1)).callGroupIds())
                .containsExactly(CASE_ID + "-seq-1", CASE_ID + "-seq-2");
    }

    @Test void perParentCapRejectsExcessRetry() {
        var result = align(parent(1, PARSE, 200, 1), retry(1, SUCCESS, 200, 1),
                retry(1, SUCCESS, 200, 1));
        assertThat(result.callGroupIds()).containsExactly(
                CASE_ID + "-seq-1", CASE_ID + "-cretry-1", CASE_ID + "-seq-2");
    }

    /** Release-session audit addition (AX-1c-a): a surviving mutant (the parent's 2xx lower bound): a parent receipt
     *  with a status below 200 is not a returned response and its retry is NOT excused. */
    @Test void parentStatusBelow200IsNotExcused() {
        assertThat(align(parent(1, PARSE, 199, 10), retry(1, SUCCESS, 200, 1)).callGroupIds())
                .containsExactly(CASE_ID + "-seq-1", CASE_ID + "-seq-2");
        assertThat(align(parent(1, PARSE, 0, 10), retry(1, SUCCESS, 200, 1)).callGroupIds())
                .containsExactly(CASE_ID + "-seq-1", CASE_ID + "-seq-2");
    }
}
