package com.studysnap.backend.benchmark;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static com.studysnap.backend.benchmark.ResultsPipeline.SystematicAttribution.MODEL_FAILURE;
import static com.studysnap.backend.benchmark.ResultsPipeline.SystematicAttribution.NOT_FAILED;
import static com.studysnap.backend.benchmark.ResultsPipeline.SystematicAttribution.OPERATIONAL_SIGNAL;
import static com.studysnap.backend.benchmark.ResultsPipeline.SystematicAttribution.UNKNOWN;
import static org.assertj.core.api.Assertions.assertThat;

/** Revision 2.3 Part A original-row table. Each assertion states its expected attribution. */
class SystematicAttributionTest {
    private static final String PARSE = "SCHEMA_OR_PARSE";
    private static final String HTTP = "HTTP_ERROR";
    private static final String SUCCESS = "SUCCESS";
    private static final String EMPTY = "EMPTY";
    private static final String SHORT = "SHORT_DELIVERY";
    private static final String DUPLICATE = "DUPLICATE_DELIVERY";
    private static final String EQUIVALENT = "EQUIVALENT";
    private static final int RECHECK_COUNT = 2;

    private static Stage1Receipt.Signal call(String outcome, int status, String group) {
        return new Stage1Receipt.Signal(outcome, 1, 1, status, group);
    }

    private static Stage1Receipt.Signal rejection(int status, String code, String type) {
        return new Stage1Receipt.Signal(HTTP, 1, 1, status, "source", code, type, null);
    }

    private static Stage1Receipt.CaseRow row(CaseArmOutcome.State state, String failure,
            List<Stage1Receipt.Signal> calls, String evidence) {
        return new Stage1Receipt.CaseRow("case", "NOTE_ADAPTIVE", "hash", state, false, false,
                failure, BigDecimal.ZERO, BigDecimal.ZERO, calls, List.of(), null, null, evidence);
    }

    private static Stage1Receipt.CaseRow failed(String failure, Stage1Receipt.Signal... calls) {
        return row(CaseArmOutcome.State.FAILED, failure, List.of(calls), null);
    }

    private static ResultsPipeline.SystematicAttribution classify(Stage1Receipt.CaseRow row,
            boolean classB, RouteVerdictCalculator.Recheck... rechecks) {
        return ResultsPipeline.systematicAttribution(row, classB, List.of(rechecks), RECHECK_COUNT);
    }

    private static RouteVerdictCalculator.Recheck recheck(String equivalence, boolean delivered,
            String failure, boolean providerRejected) {
        return new RouteVerdictCalculator.Recheck(RouteVerdictCalculator.Evidence.SCORED,
                Set.of(), false, failure, 0, 0, providerRejected, equivalence, delivered);
    }

    private static RouteVerdictCalculator.Recheck same() {
        return recheck(EQUIVALENT, false, HTTP, true);
    }

    private record ClassCase(String label, String failure, boolean classB,
            ResultsPipeline.SystematicAttribution empty,
            ResultsPipeline.SystematicAttribution operational,
            ResultsPipeline.SystematicAttribution nullGroupParse) {}

    /** Every failure class is crossed with the receipt shapes that distinguish the four categories. */
    @Test void everyFailureClassAcrossCallShapes() {
        List<ClassCase> classes = List.of(
                new ClassCase("HTTP_ERROR", HTTP, false, UNKNOWN, OPERATIONAL_SIGNAL, UNKNOWN),
                new ClassCase("TIMEOUT", "TIMEOUT", false, UNKNOWN, OPERATIONAL_SIGNAL, UNKNOWN),
                new ClassCase("SCHEMA_OR_PARSE R3", PARSE, false, MODEL_FAILURE, UNKNOWN, MODEL_FAILURE),
                new ClassCase("SCHEMA_OR_PARSE CONSISTENCY", PARSE, false, MODEL_FAILURE, UNKNOWN, MODEL_FAILURE),
                new ClassCase(SHORT, SHORT, false, MODEL_FAILURE, UNKNOWN, MODEL_FAILURE),
                new ClassCase(DUPLICATE, DUPLICATE, false, MODEL_FAILURE, UNKNOWN, MODEL_FAILURE),
                new ClassCase("INPUT_COUNT_MISMATCH", "INPUT_COUNT_MISMATCH", false, UNKNOWN, UNKNOWN, UNKNOWN),
                new ClassCase("UNKNOWN", "UNKNOWN", false, UNKNOWN, UNKNOWN, UNKNOWN),
                new ClassCase("NO_RECEIPTS", "NO_RECEIPTS", false, UNKNOWN, UNKNOWN, UNKNOWN),
                new ClassCase("INPUT_DEFECT", "INPUT_DEFECT", false, UNKNOWN, UNKNOWN, UNKNOWN),
                new ClassCase("ARM_MISMATCH", "ARM_MISMATCH", false, UNKNOWN, UNKNOWN, UNKNOWN),
                new ClassCase("INCONCLUSIVE_SIGNAL_MISMATCH", "INCONCLUSIVE_SIGNAL_MISMATCH", false,
                        UNKNOWN, UNKNOWN, UNKNOWN),
                new ClassCase("INCONCLUSIVE_NON_QUIESCENT_BATCH", "INCONCLUSIVE_NON_QUIESCENT_BATCH",
                        false, UNKNOWN, UNKNOWN, UNKNOWN),
                new ClassCase("EMPTY_DELIVERED_OUTPUT", "EMPTY_DELIVERED_OUTPUT", true,
                        MODEL_FAILURE, UNKNOWN, UNKNOWN),
                new ClassCase("ASK_COMPANION_UNAVAILABLE", "ASK_COMPANION_UNAVAILABLE", true,
                        MODEL_FAILURE, UNKNOWN, UNKNOWN),
                new ClassCase("IllegalArgumentException", "IllegalArgumentException", true,
                        UNKNOWN, UNKNOWN, UNKNOWN),
                new ClassCase("AskCompanionUnavailableException", "AskCompanionUnavailableException", true,
                        UNKNOWN, UNKNOWN, UNKNOWN),
                new ClassCase("class-B catch-all", HTTP, true, UNKNOWN, OPERATIONAL_SIGNAL, UNKNOWN));
        for (ClassCase item : classes) {
            String failure = item.failure();
            boolean classB = item.classB();
            assertThat(classify(failed(failure, call(HTTP, 503, "g"), call(SUCCESS, 200, "g")), classB))
                    .as(item.label() + " recovered 503").isEqualTo(UNKNOWN);
            assertThat(classify(failed(failure, call(EMPTY, 200, "g")), classB))
                    .as(item.label() + " EMPTY").isEqualTo(item.empty());
            assertThat(classify(failed(failure, call(HTTP, 401, "g")), classB))
                    .as(item.label() + " 401").isEqualTo(UNKNOWN);
            for (int status : List.of(0, 429))
                assertThat(classify(failed(failure, call(HTTP, status, "g")), classB))
                        .as(item.label() + " HTTP " + status).isEqualTo(item.operational());
            assertThat(classify(failed(failure, call(PARSE, 200, null)), classB))
                    .as(item.label() + " null group").isEqualTo(item.nullGroupParse());
            assertThat(classify(failed(failure), classB))
                    .as(item.label() + " zero calls").isEqualTo(UNKNOWN);
            assertThat(classify(row(CaseArmOutcome.State.INCONCLUSIVE, failure,
                    List.of(call(PARSE, 200, "g")), null), classB))
                    .as(item.label() + " INCONCLUSIVE").isEqualTo(UNKNOWN);
            assertThat(classify(failed(failure, call("UNMETERED", 200, "g")), classB))
                    .as(item.label() + " UNMETERED").isEqualTo(UNKNOWN);
        }
    }

    /** Null and COMPLETE are NOT_FAILED; any present non-FAILED row is UNKNOWN. */
    @Test void failedGatePrecedesAdapterClass() {
        assertThat(classify(null, false)).isEqualTo(NOT_FAILED);
        assertThat(classify(row(CaseArmOutcome.State.COMPLETE, PARSE,
                List.of(call(PARSE, 200, "g")), null), false)).isEqualTo(NOT_FAILED);
        assertThat(classify(row(CaseArmOutcome.State.INCONCLUSIVE, PARSE,
                List.of(call(PARSE, 200, "g")), null), false)).isEqualTo(UNKNOWN);
    }

    /** A non-empty metered call list is required; zero calls and UNMETERED are UNKNOWN. */
    @Test void emptyAndUnmeteredCallsCannotProveModelFailure() {
        for (String failure : List.of(PARSE, SHORT, DUPLICATE, HTTP))
            assertThat(classify(failed(failure), false)).as(failure).isEqualTo(UNKNOWN);
        for (String failure : List.of(PARSE, SHORT, DUPLICATE))
            assertThat(classify(failed(failure, call(SUCCESS, 200, "g"),
                    call("UNMETERED", 200, "g")), false)).as(failure).isEqualTo(UNKNOWN);
        assertThat(classify(failed(PARSE, call("UNMETERED", 200, "g"),
                call(PARSE, 200, "g")), false)).isEqualTo(UNKNOWN);
    }

    /** R3 and CONSISTENCY parse rows count when terminal groups are 2xx with parse or empty evidence. */
    @Test void parseAndEmptyTerminalGroupsAreModelFailures() {
        assertThat(classify(failed(PARSE, call(PARSE, 200, "a")), false)).isEqualTo(MODEL_FAILURE);
        assertThat(classify(failed(PARSE, call(SUCCESS, 200, "a"), call(EMPTY, 204, "b")), false))
                .isEqualTo(MODEL_FAILURE);
        assertThat(classify(failed(PARSE, call(SUCCESS, 200, null), call(PARSE, 200, null)), false))
                .isEqualTo(MODEL_FAILURE);
        assertThat(classify(failed(PARSE, call(HTTP, 503, null), call(PARSE, 200, null)), false))
                .isEqualTo(MODEL_FAILURE);
        assertThat(classify(failed(PARSE, call(PARSE, 200, "a"), call(HTTP, 503, "a")), false))
                .isEqualTo(UNKNOWN);
        assertThat(classify(failed(PARSE, call(PARSE, 503, "a")), false)).isEqualTo(UNKNOWN);
        assertThat(classify(failed(PARSE, call(PARSE, 200, "a"), call(PARSE, 503, "b")), false))
                .isEqualTo(UNKNOWN);
        assertThat(classify(failed(PARSE, call(HTTP, 503, "a"), call(PARSE, 200, "a")), false))
                .isEqualTo(MODEL_FAILURE);
        assertThat(classify(failed(PARSE, call(SUCCESS, 200, "a")), false)).isEqualTo(UNKNOWN);
    }

    /** Structural failures require every call, not merely every terminal, to be 2xx and model-shaped. */
    @Test void structuralFailuresRequireEveryCall() {
        for (String failure : List.of(SHORT, DUPLICATE)) {
            assertThat(classify(failed(failure, call(SUCCESS, 200, "a")), false))
                    .as(failure).isEqualTo(MODEL_FAILURE);
            assertThat(classify(failed(failure, call(SUCCESS, 200, "a"),
                    call(HTTP, 503, "a"), call(SUCCESS, 200, "a")), false))
                    .as(failure).isEqualTo(UNKNOWN);
            assertThat(classify(failed(failure, call(SUCCESS, 200, "a"),
                    call(HTTP, 401, "b")), false)).as(failure).isEqualTo(UNKNOWN);
        }
    }

    /** Class-B blank and Ask failures count only on their single clean 2xx call. */
    @Test void classBOutputClassesAreNarrow() {
        for (String failure : List.of("EMPTY_DELIVERED_OUTPUT", "ASK_COMPANION_UNAVAILABLE")) {
            for (String outcome : List.of(SUCCESS, EMPTY))
                assertThat(classify(failed(failure, call(outcome, 200, "g")), true))
                        .as(failure + outcome).isEqualTo(MODEL_FAILURE);
            assertThat(classify(failed(failure, call(SUCCESS, 200, "g")), false))
                    .as(failure).isEqualTo(UNKNOWN);
            assertThat(classify(failed(failure, call(HTTP, 503, "g"),
                    call(SUCCESS, 200, "g")), true)).as(failure).isEqualTo(UNKNOWN);
        }
    }

    /** The exact 400 and 422 envelope with two equivalent SAME_REJECTION rechecks is MODEL_FAILURE. */
    @Test void envelopedEquivalentRejectionsCount() {
        for (int status : List.of(400, 422))
            assertThat(classify(failed(HTTP, rejection(status, "invalid_request", "request_error")),
                    false, same(), same())).as("HTTP " + status).isEqualTo(MODEL_FAILURE);
        assertThat(classify(failed(HTTP, rejection(400, "invalid_request", "request_error")),
                true, same(), same())).isEqualTo(MODEL_FAILURE);
    }

    /** Missing, partial, mixed, delivered and recovered rejection evidence remains UNKNOWN. */
    @Test void rejectionMustBeFullyReproducedWithoutDelivery() {
        Stage1Receipt.CaseRow original = failed(HTTP, rejection(400, "code", "type"));
        assertThat(classify(original, false)).isEqualTo(UNKNOWN);
        assertThat(classify(original, false, same())).isEqualTo(UNKNOWN);
        assertThat(classify(original, false, same(), recheck(EQUIVALENT, false, null, false)))
                .isEqualTo(UNKNOWN);
        assertThat(classify(original, false, same(), recheck(EQUIVALENT, true, null, true)))
                .isEqualTo(UNKNOWN);
        assertThat(classify(original, false, same(), recheck("NOT_EQUIVALENT", false, HTTP, true)))
                .isEqualTo(UNKNOWN);
        assertThat(classify(original, false, same(), recheck(null, false, HTTP, true)))
                .isEqualTo(UNKNOWN);
    }

    /** Missing envelopes, non-manifest 4xx, and operational mixtures cannot count. */
    @Test void rejectionEnvelopeAndMixedCallsFailClosed() {
        for (Stage1Receipt.Signal signal : List.of(rejection(400, null, "type"),
                rejection(422, " ", "type"), rejection(400, "code", null)))
            assertThat(classify(failed(HTTP, signal), false, same(), same())).isEqualTo(UNKNOWN);
        for (Stage1Receipt.Signal signal : List.of(call(HTTP, 0, "other"),
                call(HTTP, 429, "other"), call(HTTP, 503, "other"),
                call(HTTP, 401, "other"), call("TIMEOUT", 0, "other")))
            assertThat(classify(failed(HTTP, rejection(400, "code", "type"), signal),
                    false, same(), same())).as(signal.outcome() + signal.httpStatus()).isEqualTo(UNKNOWN);
    }

    /** Only a FAILED HTTP_ERROR or TIMEOUT with a terminal operational call is OPERATIONAL_SIGNAL. */
    @Test void operationalTerminalRequiresAllowedStatusAndNoModelMixture() {
        for (Stage1Receipt.Signal signal : List.of(call(HTTP, 0, "a"), call(HTTP, 429, "a"),
                call(HTTP, 503, "a"), call("TIMEOUT", 0, "a")))
            assertThat(classify(failed(HTTP, signal), true)).as(signal.outcome() + signal.httpStatus())
                    .isEqualTo(OPERATIONAL_SIGNAL);
        assertThat(classify(failed("TIMEOUT", call("TIMEOUT", 0, "a")), false))
                .isEqualTo(OPERATIONAL_SIGNAL);
        // Round 4 Q-A: a recovered operational failure in ANOTHER group (a Long batch 503 recovered by the fallback, with
        // a short result) STAYS operational; SUCCESS calls beside it do not make it UNKNOWN.
        assertThat(classify(failed(HTTP, call(SUCCESS, 200, "a"), call(HTTP, 503, "b")), false))
                .isEqualTo(OPERATIONAL_SIGNAL);
        assertThat(classify(failed(HTTP, call(HTTP, 503, "a"), call(SUCCESS, 200, "b"),
                call(SUCCESS, 200, "c")), true)).isEqualTo(OPERATIONAL_SIGNAL);
        // A 503 recovered by a SUCCESS in the SAME group leaves a SUCCESS group terminal: no operational terminal, UNKNOWN.
        assertThat(classify(failed(HTTP, call(HTTP, 503, "a"), call(SUCCESS, 200, "a")), true))
                .isEqualTo(UNKNOWN);
        // An actual 2xx model-failure signal beside an operational one is a mixed case: UNKNOWN.
        assertThat(classify(failed(HTTP, call(HTTP, 503, "a"), call(PARSE, 200, "b")), false))
                .isEqualTo(UNKNOWN);
        assertThat(classify(failed(HTTP, call(HTTP, 503, "a"), call(EMPTY, 200, "b")), false))
                .isEqualTo(UNKNOWN);
        assertThat(classify(failed(HTTP, call(HTTP, 503, "a"), call(HTTP, 401, "b")), false))
                .isEqualTo(UNKNOWN);
        assertThat(classify(failed(HTTP, call(SUCCESS, 200, "a")), true)).isEqualTo(UNKNOWN);
    }

    /** Every unsupported class, including raw class-B exceptions and catch-all 2xx, is UNKNOWN. */
    @Test void unsupportedClassesNeverDefaultToModelFailure() {
        for (String failure : List.of("INPUT_COUNT_MISMATCH", "UNKNOWN", "NO_RECEIPTS",
                "INPUT_DEFECT", "ARM_MISMATCH", "INCONCLUSIVE_SIGNAL_MISMATCH",
                "INCONCLUSIVE_NON_QUIESCENT_BATCH", "IllegalArgumentException",
                "AskCompanionUnavailableException"))
            assertThat(classify(failed(failure, call(PARSE, 200, "g")), true))
                    .as(failure).isEqualTo(UNKNOWN);
        assertThat(classify(failed(null, call(PARSE, 200, "g")), false)).isEqualTo(UNKNOWN);
        assertThat(classify(failed(HTTP, call(SUCCESS, 200, "g")), true)).isEqualTo(UNKNOWN);
    }

    /** Optional class-A evidence has no bearing on the attribution. */
    @Test void optionalFailureEvidenceDoesNotChangeAttribution() {
        Stage1Receipt.CaseRow without = failed(PARSE, call(PARSE, 200, "g"));
        Stage1Receipt.CaseRow with = row(CaseArmOutcome.State.FAILED, PARSE,
                List.of(call(PARSE, 200, "g")),
                "thrown=none;terminals=SCHEMA_OR_PARSE:200;rule=R3;delivered=0/1");
        assertThat(classify(without, false)).isEqualTo(MODEL_FAILURE);
        assertThat(classify(with, false)).isEqualTo(classify(without, false));
    }

    /** Release-session audit addition (U5-a): two surviving mutants. A rejection with a ZERO frozen recheck count is never
     *  vacuously reproduced, and a class-B output class needs exactly ONE call (two 2xx calls are UNKNOWN). */
    @Test void zeroRecheckCountAndMultiCallClassBOutputsStayUnknown() {
        Stage1Receipt.CaseRow rejected = failed(HTTP, rejection(400, "invalid_request", "request_error"));
        assertThat(ResultsPipeline.systematicAttribution(rejected, false, List.of(), 0)).isEqualTo(UNKNOWN);
        for (String failure : List.of("EMPTY_DELIVERED_OUTPUT", "ASK_COMPANION_UNAVAILABLE"))
            assertThat(classify(failed(failure, call(SUCCESS, 200, "g1"), call(SUCCESS, 200, "g2")), true))
                    .as(failure).isEqualTo(UNKNOWN);
    }
}
