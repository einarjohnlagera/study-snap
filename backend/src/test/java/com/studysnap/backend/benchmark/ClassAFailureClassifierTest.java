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
                           boolean parse, String errorCode, String errorType) {}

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
            var call = new MeteringInterceptor.Call(attempt.group(), leg, attempt.attempt(), 0,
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
}
