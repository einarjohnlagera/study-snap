package com.studysnap.backend.benchmark;

import com.studysnap.backend.exception.AppException;
import com.studysnap.backend.exception.GeneratedQuizGenerationFailedException;
import com.studysnap.backend.exception.InvalidInterviewPracticeRequestException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/** Synthetic CallReceipt and aligned CallResult fixtures mirror StageRunnerTest and ProductionCallSignalsBatchTest. */
class ClassAFailureClassifierTest {
    private static final String CASE_ID = "case-a";
    private static final String SEQ_1 = CASE_ID + "-seq-1";
    private static final String SEQ_2 = CASE_ID + "-seq-2";
    private static final String BATCH_1 = CASE_ID + "-batch-1";
    private static final String BATCH_2 = CASE_ID + "-batch-2";
    private static final String CRETRY_1 = CASE_ID + "-cretry-1";
    private static final String REQUEST_FAILED = "LLM_REQUEST_FAILED";
    private static final String UNAVAILABLE = "LLM_UNAVAILABLE";
    private static final String INVALID_OUTPUT = "LLM_INVALID_OUTPUT";
    private static final String EMPTY_RESPONSE = "LLM_EMPTY_RESPONSE";
    private static final String HTTP_ERROR = "HTTP_ERROR";
    private static final String TIMEOUT = "TIMEOUT";
    private static final String SCHEMA_OR_PARSE = "SCHEMA_OR_PARSE";
    private static final String UNKNOWN = "UNKNOWN";
    private static final String SHORT_DELIVERY = "SHORT_DELIVERY";
    private static final String INPUT_COUNT_MISMATCH = "INPUT_COUNT_MISMATCH";
    private static final String TYPE = "invalid_request_error";
    private static final String CODE = "invalid_json_schema";

    private record Attempt(String group, int attempt, AttemptOutcome.Kind kind, int status,
                           boolean parse, String errorCode, String errorType, String generationId) {
        Attempt(String group, int attempt, AttemptOutcome.Kind kind, int status,
                boolean parse, String errorCode, String errorType) {
            this(group, attempt, kind, status, parse, errorCode, errorType, group);
        }
    }

    private static Attempt batchRetry(String chain, AttemptOutcome.Kind kind, int status) {
        return new Attempt(CRETRY_1, 1, kind, status, false, null, null, chain);
    }

    private static Attempt success() { return new Attempt(SEQ_1, 1, AttemptOutcome.Kind.OK, 200, false, null, null); }
    private static Attempt parse() { return new Attempt(SEQ_1, 1, AttemptOutcome.Kind.OK, 200, true, null, null); }
    private static Attempt http(int status) {
        return new Attempt(SEQ_1, 1, AttemptOutcome.Kind.HTTP_ERROR, status, false, null, null);
    }
    private static Attempt rejection(String group, int attempt, int status, String code, String type) {
        return new Attempt(group, attempt, AttemptOutcome.Kind.HTTP_ERROR, status, false, code, type);
    }
    private static Attempt timeout() { return new Attempt(SEQ_1, 1, AttemptOutcome.Kind.TIMEOUT, 0, false, null, null); }
    private static AppException llm(String code) { return new AppException(code, "synthetic", HttpStatus.BAD_GATEWAY); }

    private static ClassAFailureClassifier.Classification classify(RuntimeException thrown, int delivered,
            boolean duplicate, boolean countsMatch, boolean fanOut, Attempt... attempts) {
        return classifyFor("synthetic", 5, thrown, delivered, duplicate, countsMatch, fanOut, attempts);
    }

    private static ClassAFailureClassifier.Classification classifyFor(String leg, int requested,
            RuntimeException thrown, int delivered, boolean duplicate, boolean countsMatch,
            boolean fanOut, Attempt... attempts) {
        List<ArmAssertingInterceptor.CallReceipt> receipts = new ArrayList<>();
        List<String> groups = new ArrayList<>();
        List<Integer> numbers = new ArrayList<>();
        List<AttemptOutcome.Kind> kinds = new ArrayList<>();
        Set<Integer> parseIndices = new HashSet<>();
        for (int index = 0; index < attempts.length; index++) {
            Attempt attempt = attempts[index];
            var call = new MeteringInterceptor.Call(attempt.generationId(), leg, attempt.attempt(), 0,
                    attempt.status(), null, 0, List.of(), 0, false, 0, 0, 0, BigDecimal.ZERO,
                    BigDecimal.ZERO, "", false, attempt.errorCode(), attempt.errorType());
            receipts.add(new ArmAssertingInterceptor.CallReceipt(call, 5, "synthetic-digest"));
            groups.add(attempt.group());
            numbers.add(attempt.attempt());
            kinds.add(attempt.kind());
            if (attempt.parse()) parseIndices.add(index);
        }
        var signals = new StageRunner.CallResult(false, Set.of(), null, groups, parseIndices, kinds, numbers);
        return ClassAFailureClassifier.classify(thrown, receipts, signals, delivered, duplicate,
                requested, countsMatch, CASE_ID, fanOut);
    }

    private static void isClass(String expected, RuntimeException thrown, int delivered,
            boolean duplicate, boolean countsMatch, boolean fanOut, Attempt... attempts) {
        assertThat(classify(thrown, delivered, duplicate, countsMatch, fanOut, attempts).failureClass())
                .isEqualTo(expected);
    }

    @Test void httpWinsOverTimeoutInDifferentGroups() {
        isClass(HTTP_ERROR, null, 0, false, true, true,
                new Attempt(BATCH_1, 1, AttemptOutcome.Kind.TIMEOUT, 0, false, null, null),
                new Attempt(CASE_ID + "-batch-2", 1, AttemptOutcome.Kind.HTTP_ERROR, 503, false, null, null));
    }

    @Test void terminalAttemptControlsOutcomeAndParseIsNotShortDelivery() {
        isClass(SCHEMA_OR_PARSE, null, 3, false, true, true,
                new Attempt(BATCH_1, 1, AttemptOutcome.Kind.HTTP_ERROR, 503, false, null, null),
                new Attempt(BATCH_1, 2, AttemptOutcome.Kind.OK, 200, true, null, null),
                new Attempt(CASE_ID + "-batch-2", 1, AttemptOutcome.Kind.OK, 200, false, null, null));
        isClass(SCHEMA_OR_PARSE, null, 0, false, true, false, parse(),
                new Attempt(SEQ_2, 1, AttemptOutcome.Kind.OK, 200, false, null, null));
    }

    @Test void timeoutAndOperationalHttpNeverBecomeModelClasses() {
        isClass(TIMEOUT, null, 0, false, true, false, timeout());
        isClass(HTTP_ERROR, null, 0, false, true, false, http(503));
        isClass(HTTP_ERROR, null, 0, false, true, false, http(429));
    }

    @Test void allSuccessKeepsStructuralClassesAndNoFailure() {
        var shortResult = classify(null, 3, false, true, false, success());
        assertThat(shortResult.failureClass()).isEqualTo(SHORT_DELIVERY);
        assertThat(shortResult.deliveredCount()).isEqualTo(3);
        isClass("DUPLICATE_DELIVERY", null, 5, true, true, false, success());
        isClass(null, null, 5, false, true, false, success());
    }

    @Test void matchingLlmCodesRequireMatchingTerminalSignals() {
        isClass(HTTP_ERROR, llm(REQUEST_FAILED), 0, false, true, false, http(503));
        isClass(TIMEOUT, llm(UNAVAILABLE), 0, false, true, false, timeout());
        isClass(HTTP_ERROR, llm(UNAVAILABLE), 0, false, true, false, http(0));
        isClass(SCHEMA_OR_PARSE, llm(INVALID_OUTPUT), 0, false, true, false, parse());
        isClass(UNKNOWN, llm(REQUEST_FAILED), 0, false, true, false, parse());
        isClass(UNKNOWN, llm(REQUEST_FAILED), 0, false, true, false, http(0));
        isClass(UNKNOWN, llm(UNAVAILABLE), 0, false, true, false, http(503));
        isClass(UNKNOWN, llm(INVALID_OUTPUT), 0, false, true, false, success());
        isClass(UNKNOWN, llm(EMPTY_RESPONSE), 0, false, true, false, parse());
    }

    @Test void namedExceptionSubclassesMustNotBeClassifiedByInheritance() {
        isClass(UNKNOWN, new GeneratedQuizGenerationFailedException(), 0, false, true, false, parse());
        isClass(UNKNOWN, new GeneratedQuizGenerationFailedException(), 0, false, true, false, http(503));
        isClass(UNKNOWN, new GeneratedQuizGenerationFailedException(), 0, false, true, false, success());
        isClass(UNKNOWN, new InvalidInterviewPracticeRequestException("synthetic"),
                0, false, true, false, success());
        isClass(UNKNOWN, new IllegalStateException("synthetic"), 0, false, true, false,
                rejection(SEQ_1, 1, 400, CODE, TYPE));
        isClass(UNKNOWN, new IllegalStateException("synthetic"), 0, false, true, false, success());
        var unknown = classify(new IllegalStateException("synthetic"), 0, false, true, false, success());
        assertThat(unknown.sourceEvidence()).contains("thrown=IllegalStateException", "rule=THROWN");
    }

    @Test void unexpectedSignalKindFallsThroughToUnknown() {
        isClass(UNKNOWN, null, 0, false, true, false,
                new Attempt(SEQ_1, 1, AttemptOutcome.Kind.EMPTY, 200, false, null, null));
    }

    @Test void zeroReceiptsAreUnknownIfThrownAndMarkerOtherwise() {
        isClass(UNKNOWN, llm(INVALID_OUTPUT), 0, false, true, false);
        isClass(ClassAFailureClassifier.NO_RECEIPTS, null, 0, false, true, false);
    }

    @Test void countMismatchIsPreservedForOperationalAndSuccessfulSignals() {
        isClass(INPUT_COUNT_MISMATCH, null, 0, false, false, false, http(503));
        isClass(INPUT_COUNT_MISMATCH, null, 0, false, false, false, success());
        isClass(INPUT_COUNT_MISMATCH, null, 0, false, false, false, timeout());
    }

    /** Release-session audit addition: two surviving mutants (dropping 422 from the rejection check; matching
     *  "-batch-" without the case id). A 422 without the envelope must be UNKNOWN, a recovered 422 must be
     *  UNKNOWN, and a batch group of ANOTHER case never qualifies. */
    @Test void rejection422AndCaseIdPrefixBoundaries() {
        isClass(UNKNOWN, null, 0, false, true, false, rejection(SEQ_1, 1, 422, null, null));
        isClass(UNKNOWN, null, 1, false, true, false, rejection(SEQ_1, 1, 422, CODE, TYPE));
        isClass(UNKNOWN, null, 0, false, true, false, success(), rejection(SEQ_2, 1, 422, CODE, TYPE));
        isClass(UNKNOWN, null, 0, false, true, true,
                new Attempt("other-case-batch-1", 1, AttemptOutcome.Kind.HTTP_ERROR, 400, false, CODE, TYPE));
        isClass(HTTP_ERROR, null, 0, false, true, true,
                new Attempt(BATCH_1, 1, AttemptOutcome.Kind.HTTP_ERROR, 422, false, CODE, TYPE));
    }

    @Test void firstSequentialEnvelopedRejectionQualifiesOnlyWhenNotRecovered() {
        isClass(HTTP_ERROR, null, 0, false, true, false, rejection(SEQ_1, 1, 400, CODE, TYPE));
        isClass(HTTP_ERROR, null, 0, false, true, false, rejection(SEQ_1, 1, 422, "", TYPE));
        isClass(UNKNOWN, null, 1, false, true, false, rejection(SEQ_1, 1, 400, CODE, TYPE));
        isClass(UNKNOWN, null, 0, false, false, false, rejection(SEQ_1, 1, 400, CODE, TYPE));
    }

    @Test void laterSequentialAndFanOutFallbackRejectionsAreUnknown() {
        isClass(UNKNOWN, null, 0, false, true, false, success(), rejection(SEQ_2, 1, 400, CODE, TYPE));
        isClass(UNKNOWN, null, 0, false, true, false, rejection(SEQ_2, 1, 400, CODE, TYPE));
        isClass(UNKNOWN, null, 0, false, true, true, rejection(SEQ_1, 1, 400, CODE, TYPE));
        isClass(UNKNOWN, null, 0, false, true, false,
                success(), rejection(SEQ_1, 2, 400, CODE, TYPE));
    }

    @Test void batchRejectionsQualifyAtEitherAttempt() {
        isClass(HTTP_ERROR, null, 0, false, true, true, rejection(BATCH_1, 1, 400, CODE, TYPE));
        isClass(HTTP_ERROR, null, 0, false, true, true,
                rejection(BATCH_1, 1, 503, null, null), rejection(BATCH_1, 2, 422, CODE, TYPE));
    }

    @Test void everyRejectionNeedsAnEnvelopeEvenBesideA503() {
        isClass(UNKNOWN, null, 0, false, true, false, rejection(SEQ_1, 1, 400, null, null));
        isClass(UNKNOWN, null, 0, false, true, false, rejection(SEQ_1, 1, 400, null, TYPE));
        isClass(UNKNOWN, null, 0, false, true, false, rejection(SEQ_1, 1, 400, "", ""));
        isClass(UNKNOWN, null, 0, false, true, true,
                rejection(BATCH_1, 1, 400, null, null),
                new Attempt(CASE_ID + "-batch-2", 1, AttemptOutcome.Kind.HTTP_ERROR, 503, false, null, null));
    }

    @Test void recoveredOperationalFailureKeepsClassAndPartialCountInEvidence() {
        var secondSuccess = new Attempt(SEQ_2, 1, AttemptOutcome.Kind.OK, 200, false, null, null);
        var http = classify(null, 3, false, true, true, http(503), secondSuccess);
        assertThat(http.failureClass()).isEqualTo(HTTP_ERROR);
        assertThat(http.sourceEvidence()).contains("delivered=3/5");
        var timedOut = classify(null, 3, false, true, true, timeout(), secondSuccess);
        assertThat(timedOut.failureClass()).isEqualTo(TIMEOUT);
        assertThat(timedOut.sourceEvidence()).contains("delivered=3/5");
        var partialParse = classify(null, 3, false, true, true, parse(), secondSuccess);
        assertThat(partialParse.failureClass()).isEqualTo(SCHEMA_OR_PARSE);
        assertThat(partialParse.sourceEvidence()).contains("delivered=3/5");
        assertThat(partialParse.deliveredCount()).isNull();
    }

    @Test void verifiedRetryShortfallNeedsBoundedSeparableWorkflowAndNoThrow() {
        Attempt replacement = new Attempt(CRETRY_1, 1, AttemptOutcome.Kind.OK, 200, false, null, null);
        var teacher = classifyFor("TEACHER_QUIZ:synthetic", 5, null, 4, false, true, false,
                parse(), replacement);
        assertThat(teacher.failureClass()).isEqualTo(SCHEMA_OR_PARSE);
        assertThat(teacher.sourceEvidence()).contains("rule=CONSISTENCY", "delivered=4/5", "retries=1");
        assertThat(teacher.deliveredCount()).isNull();
        var labelOnly = classifyFor("NOTE_ADAPTIVE:synthetic", 5, null, 4, false, true, false,
                success(), replacement);
        assertThat(labelOnly.failureClass()).isEqualTo(SCHEMA_OR_PARSE);
        assertThat(labelOnly.sourceEvidence()).contains("rule=CONSISTENCY");
        var unbounded = classifyFor("TEACHER_QUIZ:synthetic", 5, null, 3, false, true, false,
                parse(), replacement);
        assertThat(unbounded.failureClass()).isEqualTo(UNKNOWN);
        assertThat(unbounded.sourceEvidence()).contains("rule=CONSISTENCY_UNSEPARATED");
        var plan = classifyFor("PLAN_ADAPTIVE:synthetic", 5, null, 4, false, true, false,
                parse(), replacement);
        assertThat(plan.failureClass()).isEqualTo(UNKNOWN);
        assertThat(plan.sourceEvidence()).contains("rule=CONSISTENCY_UNSEPARATED", "delivered=4/5");
        var pool = classifyFor("LONG_EXAM:synthetic", 24, null, 0, false, true, false,
                parse(), replacement);
        assertThat(pool.failureClass()).isEqualTo(UNKNOWN);
        assertThat(pool.sourceEvidence()).contains("rule=CONSISTENCY_UNSEPARATED", "delivered=0/24");
        var interview = classifyFor("INTERVIEW_PRACTICE:synthetic", 5,
                new InvalidInterviewPracticeRequestException("synthetic"), 4, false, true, false,
                parse(), replacement);
        assertThat(interview.failureClass()).isEqualTo(UNKNOWN);
        assertThat(interview.sourceEvidence()).contains("rule=THROWN", "retries=1");
    }

    @Test void retryNeutralisesStaleParentBeforeDuplicateRule() {
        var result = classifyFor("NOTE_ADAPTIVE:synthetic", 5, null, 5, true, true, false,
                parse(), new Attempt(CRETRY_1, 1, AttemptOutcome.Kind.OK, 200, false, null, null));
        assertThat(result.failureClass()).isEqualTo("DUPLICATE_DELIVERY");
        assertThat(result.sourceEvidence()).contains("rule=R4", "retries=1");
    }

    @Test void laterWrapperParseInParentGroupIsNotStale() {
        var result = classifyFor("TEACHER_QUIZ:synthetic", 5, null, 4, false, true, false,
                parse(), new Attempt(CRETRY_1, 1, AttemptOutcome.Kind.OK, 200, false, null, null),
                new Attempt(SEQ_1, 2, AttemptOutcome.Kind.OK, 200, true, null, null));
        assertThat(result.failureClass()).isEqualTo(SCHEMA_OR_PARSE);
        assertThat(result.sourceEvidence()).contains("rule=R3", "retries=1", "delivered=4/5");
    }

    /** Release-session audit additions (AX-1c-a): four surviving mutants (shortfall `<` vs `<=`, the thrown guard on
     *  the duplicate-with-retry rule, evidence on a zero-retry case). A complete case is never a shortfall; a thrown
     *  invalid-output exception with a surviving later parse stays a parse failure even with duplicates; a case
     *  without verified retries carries no `retries=` token. */
    @Test void completeCaseWithVerifiedRetryIsNotAShortfall() {
        var result = classifyFor("TEACHER_QUIZ:synthetic", 5, null, 5, false, true, false,
                parse(), new Attempt(CRETRY_1, 1, AttemptOutcome.Kind.OK, 200, false, null, null));
        assertThat(result.failureClass()).isNull();
        assertThat(result.sourceEvidence()).contains("retries=1");
    }

    @Test void thrownInvalidOutputWithDuplicatesAndRetryStaysParseNotDuplicate() {
        var result = classifyFor("TEACHER_QUIZ:synthetic", 5, llm(INVALID_OUTPUT), 5, true, true, false,
                parse(), new Attempt(CRETRY_1, 1, AttemptOutcome.Kind.OK, 200, false, null, null),
                new Attempt(SEQ_1, 2, AttemptOutcome.Kind.OK, 200, true, null, null));
        assertThat(result.failureClass()).isEqualTo(SCHEMA_OR_PARSE);
        assertThat(result.sourceEvidence()).contains("rule=R3", "retries=1");
    }

    @Test void noVerifiedRetryMeansNoRetriesToken() {
        assertThat(classify(null, 3, false, true, false, http(503)).sourceEvidence()).doesNotContain("retries=");
        assertThat(classify(null, 5, false, true, false, success()).sourceEvidence()).doesNotContain("retries=");
    }

    /** A batch retry neutralises only its own parent; the earlier sequential parse stays SCHEMA_OR_PARSE. */
    @Test void batchRetryDoesNotNeutraliseSequentialTerminal() {
        var result = classify(llm(INVALID_OUTPUT), 5, false, true, true,
                parse(), new Attempt(BATCH_1, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                batchRetry(BATCH_1, AttemptOutcome.Kind.OK, 200));
        assertThat(result.failureClass()).isEqualTo(SCHEMA_OR_PARSE);
        assertThat(result.sourceEvidence()).contains("terminals=SCHEMA_OR_PARSE:200,SUCCESS:200,SUCCESS:200",
                "retries=1");
    }

    /** Release-session audit addition (AX-1c-b): a surviving mutant (the walk-back's chain filter). With a sequential
     *  SCHEMA_OR_PARSE interleaved between a batch parent and its retry, the walk-back must SKIP the other chain,
     *  neutralise the batch parent and leave the genuine sequential parse failure intact. */
    @Test void walkBackSkipsAnInterleavedSequentialCallOfAnotherChain() {
        var result = classify(llm(INVALID_OUTPUT), 5, false, true, true,
                new Attempt(BATCH_1, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                parse(), batchRetry(BATCH_1, AttemptOutcome.Kind.OK, 200));
        assertThat(result.failureClass()).isEqualTo(SCHEMA_OR_PARSE);
        assertThat(result.sourceEvidence()).contains("terminals=SUCCESS:200,SCHEMA_OR_PARSE:200,SUCCESS:200",
                "retries=1");
    }

    /** A retry in batch one cannot neutralise the still-failing parent of batch two. */
    @Test void batchRetryDoesNotCrossIntoOtherBatch() {
        var result = classify(llm(INVALID_OUTPUT), 5, false, true, true,
                new Attempt(BATCH_1, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                new Attempt(BATCH_2, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                batchRetry(BATCH_1, AttemptOutcome.Kind.OK, 200));
        assertThat(result.failureClass()).isEqualTo(SCHEMA_OR_PARSE);
        assertThat(result.sourceEvidence()).contains("terminals=SUCCESS:200,SCHEMA_OR_PARSE:200,SUCCESS:200");
    }

    /** Mixed batch failure is UNKNOWN while preserving the retry's HTTP_ERROR:503 terminal evidence. */
    @Test void batchRetryHttpWithIndependentParseUsesRuleB() {
        var result = classify(null, 4, false, true, true,
                new Attempt(BATCH_1, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                new Attempt(BATCH_2, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                batchRetry(BATCH_1, AttemptOutcome.Kind.HTTP_ERROR, 503));
        assertThat(result.failureClass()).isEqualTo(UNKNOWN);
        assertThat(result.sourceEvidence()).contains("rule=CONSISTENCY_UNSEPARATED",
                "terminals=SUCCESS:200,SCHEMA_OR_PARSE:200,HTTP_ERROR:503", "retries=1");
    }

    /** Mixed batch timeout is UNKNOWN and retains TIMEOUT:0 in evidence. */
    @Test void batchRetryTimeoutWithIndependentParseUsesRuleB() {
        var result = classify(null, 4, false, true, true,
                new Attempt(BATCH_1, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                new Attempt(BATCH_2, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                batchRetry(BATCH_1, AttemptOutcome.Kind.TIMEOUT, 0));
        assertThat(result.failureClass()).isEqualTo(UNKNOWN);
        assertThat(result.sourceEvidence()).contains("rule=CONSISTENCY_UNSEPARATED", "TIMEOUT:0", "retries=1");
    }

    /** A causal batch retry HTTP error alone keeps R1; a causal timeout alone keeps R2. */
    @Test void causalBatchRetryOperationalErrorsKeepR1R2() {
        Attempt parent = new Attempt(BATCH_1, 1, AttemptOutcome.Kind.OK, 200, true, null, null);
        var http = classify(null, 4, false, true, true,
                parent, batchRetry(BATCH_1, AttemptOutcome.Kind.HTTP_ERROR, 503));
        assertThat(http.failureClass()).isEqualTo(HTTP_ERROR);
        assertThat(http.sourceEvidence()).contains("rule=R1", "HTTP_ERROR:503");
        var timedOut = classify(null, 4, false, true, true,
                parent, batchRetry(BATCH_1, AttemptOutcome.Kind.TIMEOUT, 0));
        assertThat(timedOut.failureClass()).isEqualTo(TIMEOUT);
        assertThat(timedOut.sourceEvidence()).contains("rule=R2", "TIMEOUT:0");
    }

    /** An independently established batch HTTP error preserves R1 even beside a retry 503. */
    @Test void independentHttpKeepsR1BesideBatchRetry503() {
        var result = classify(null, 4, false, true, true,
                new Attempt(BATCH_1, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                new Attempt(BATCH_2, 1, AttemptOutcome.Kind.HTTP_ERROR, 503, false, null, null),
                batchRetry(BATCH_1, AttemptOutcome.Kind.HTTP_ERROR, 503));
        assertThat(result.failureClass()).isEqualTo(HTTP_ERROR);
        assertThat(result.sourceEvidence()).contains("rule=R1", "terminals=SUCCESS:200,HTTP_ERROR:503,HTTP_ERROR:503");
    }

    /** A sequential retry 503 is not covered by Rule B, even with a separate parse failure. */
    @Test void sequentialRetryHttpKeepsR1() {
        var result = classify(null, 4, false, true, false,
                parse(), new Attempt(SEQ_2, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                new Attempt(CRETRY_1, 1, AttemptOutcome.Kind.HTTP_ERROR, 503, false, null, null, SEQ_1));
        assertThat(result.failureClass()).isEqualTo(HTTP_ERROR);
        assertThat(result.sourceEvidence()).contains("rule=R1", "HTTP_ERROR:503");
    }

    /** An unrelated EMPTY terminal does not satisfy Rule B's non-cretry failure condition;
     * retry HTTP_ERROR:503 remains causal R1 in evidence. */
    @Test void unrelatedEmptyTerminalDoesNotTriggerRuleB() {
        var result = classify(null, 4, false, true, true,
                new Attempt(BATCH_1, 1, AttemptOutcome.Kind.OK, 200, true, null, null),
                new Attempt(BATCH_2, 1, AttemptOutcome.Kind.EMPTY, 200, false, null, null),
                batchRetry(BATCH_1, AttemptOutcome.Kind.HTTP_ERROR, 503));
        assertThat(result.failureClass()).isEqualTo(HTTP_ERROR);
        assertThat(result.sourceEvidence()).contains("rule=R1", "terminals=SUCCESS:200,UNKNOWN:200,HTTP_ERROR:503");
    }
}
