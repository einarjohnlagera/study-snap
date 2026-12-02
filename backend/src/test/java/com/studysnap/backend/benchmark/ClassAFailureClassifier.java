package com.studysnap.backend.benchmark;

import com.studysnap.backend.exception.AppException;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure case-level attribution from aligned production signals. The caller handles INCONCLUSIVE first.
 * PRECONDITION: call only for a case that is NOT complete, i.e. only where an exception was caught, a
 * structural delivery failure was found or the request counts do not match; a COMPLETE case (for example a
 * Long batch 503 with a full fallback recovery) is outside this contract and would be misclassified here.
 * A 400/422 can be HTTP_ERROR only for a structured provider rejection of a manifest-built request:
 * receipt zero on a non-fan-out sequence, or any batch attempt in a fan-out case. A consistency
 * retry embeds earlier model output and its cretry group is never manifest-built, so later
 * sequential group names cannot establish that the request was manifest-built. This permits
 * Teacher, Note Adaptive, single-source Plan Adaptive and Interview at receipt zero, Board direct
 * receipt zero when unrecovered, and Long direct/pool batch calls. Board pool, aborted multi-source
 * sequences, later Board direct sources and all later sequential groups remain UNKNOWN. A batch
 * attempt two qualifies; a sequential retry does not. This does not prove the request was free of
 * application defects; the case-level baseline-success check remains necessary.
 *
 * Limits: a post-call application defect swallowed by an adapter can still look like eligible
 * SHORT_DELIVERY(0) when all calls succeeded; a non-LLM post-call exception can be logged by
 * production as SCHEMA_OR_PARSE and become eligible when swallowed. An invalid production validator
 * can also produce SCHEMA_OR_PARSE. The upstream
 * HTTP status is absent from production exceptions, so this uses the metered receipt. Interceptor
 * exception wrapping is unverified. Optional request-digest hardening is deferred. Class B is unchanged.
 * A mixed batch retry operational error is UNKNOWN only when a separate non-retry failure remains.
 * UNKNOWN is recheck eligible only when the freeze record explicitly allows that class.
 */
final class ClassAFailureClassifier {
    static final String NO_RECEIPTS = "NO_RECEIPTS";
    private static final String UNKNOWN = "UNKNOWN";
    private static final String INPUT_COUNT_MISMATCH = "INPUT_COUNT_MISMATCH";
    private static final String HTTP_ERROR = "HTTP_ERROR";
    private static final String TIMEOUT = "TIMEOUT";
    private static final String SCHEMA_OR_PARSE = "SCHEMA_OR_PARSE";
    private static final String SHORT_DELIVERY = "SHORT_DELIVERY";
    private static final String DUPLICATE_DELIVERY = "DUPLICATE_DELIVERY";
    private static final String SUCCESS = "SUCCESS";
    private static final String REQUEST_FAILED_CODE = "LLM_REQUEST_FAILED";
    private static final String UNAVAILABLE_CODE = "LLM_UNAVAILABLE";
    private static final String INVALID_OUTPUT_CODE = "LLM_INVALID_OUTPUT";
    private static final String CRETRY_MARKER = "-cretry-";
    private static final String BATCH_MARKER = "-batch-";
    private static final String CONSISTENCY_UNSEPARATED = "CONSISTENCY_UNSEPARATED";

    record Classification(String failureClass, Integer deliveredCount, String sourceEvidence) {}

    private record Terminal(String outcome, int status) {}

    static Classification classify(RuntimeException thrownOrNull,
            List<ArmAssertingInterceptor.CallReceipt> receipts, StageRunner.CallResult signals,
            int deliveredCount, boolean duplicateDelivered, int requestedCount,
            boolean requestCountsMatch, String caseId, boolean fanOut) {
        if (receipts.isEmpty())
            return result(thrownOrNull == null ? NO_RECEIPTS : UNKNOWN, null,
                    thrownOrNull, List.of(), "ZERO", deliveredCount, requestedCount);
        if (receipts.size() != signals.callGroupIds().size()
                || receipts.size() != signals.signalKinds().size()
                || receipts.size() != signals.signalAttempts().size())
            return result(UNKNOWN, null, thrownOrNull, List.of(), "ALIGNMENT", deliveredCount, requestedCount);

        Map<String, Terminal> latest = new LinkedHashMap<>();
        Map<String, Integer> latestIndices = new LinkedHashMap<>();
        int retries = 0;
        Set<Integer> staleParseIndices = new HashSet<>();
        boolean rejected = false;
        boolean validRejections = true;
        for (int index = 0; index < receipts.size(); index++) {
            MeteringInterceptor.Call call = receipts.get(index).call();
            String group = signals.callGroupIds().get(index);
            if (group.startsWith(caseId + CRETRY_MARKER)) {
                retries++;
                String chain = chainOf(receipts.get(index), caseId);
                for (int prior = index - 1; prior >= 0; prior--) {
                    if (!chainOf(receipts.get(prior), caseId).equals(chain)) continue;
                    String priorGroup = signals.callGroupIds().get(prior);
                    staleParseIndices.add(prior);
                    if (!priorGroup.startsWith(caseId + "-cretry-")) break;
                }
            }
            String outcome = switch (signals.signalKinds().get(index)) {
                case HTTP_ERROR -> HTTP_ERROR;
                case TIMEOUT -> TIMEOUT;
                case OK -> signals.parseFailureCallIndices().contains(index) ? SCHEMA_OR_PARSE : SUCCESS;
                default -> UNKNOWN;
            };
            latest.put(group, new Terminal(outcome, call.status()));
            latestIndices.put(group, index);
            if (call.status() == 400 || call.status() == 422) {
                rejected = true;
                boolean manifestBuilt = fanOut ? group.startsWith(caseId + BATCH_MARKER)
                        : index == 0 && group.equals(caseId + "-seq-1")
                                && signals.signalAttempts().get(index) == 1;
                validRejections &= call.errorType() != null && !call.errorType().isBlank()
                        && call.errorCode() != null && manifestBuilt;
            }
        }
        for (String group : latest.keySet()) {
            Terminal terminal = latest.get(group);
            if (staleParseIndices.contains(latestIndices.get(group))
                    && SCHEMA_OR_PARSE.equals(terminal.outcome()))
                latest.put(group, new Terminal(SUCCESS, terminal.status()));
        }
        List<Terminal> terminals = List.copyOf(latest.values());
        if (rejected && (!validRejections || deliveredCount > 0 || !requestCountsMatch))
            return withRetries(result(UNKNOWN, null, thrownOrNull, terminals, "REJECTION", deliveredCount, requestedCount), retries);
        if (!requestCountsMatch)
            return withRetries(result(INPUT_COUNT_MISMATCH, null, thrownOrNull, terminals, "COUNT", deliveredCount, requestedCount), retries);

        boolean http = terminals.stream().anyMatch(t -> HTTP_ERROR.equals(t.outcome()));
        boolean timeout = terminals.stream().anyMatch(t -> TIMEOUT.equals(t.outcome()));
        boolean parse = terminals.stream().anyMatch(t -> SCHEMA_OR_PARSE.equals(t.outcome()));
        if (thrownOrNull != null) {
            String code = thrownOrNull instanceof AppException app ? app.getCode() : null;
            boolean consistent = switch (code == null ? "" : code) {
                case REQUEST_FAILED_CODE -> terminals.stream()
                        .anyMatch(t -> HTTP_ERROR.equals(t.outcome()) && t.status() >= 400);
                case UNAVAILABLE_CODE -> terminals.stream().anyMatch(t -> TIMEOUT.equals(t.outcome())
                        || HTTP_ERROR.equals(t.outcome()) && t.status() == 0);
                case INVALID_OUTPUT_CODE -> parse;
                default -> false;
            };
            if (!consistent)
                return withRetries(result(UNKNOWN, null, thrownOrNull, terminals, "THROWN", deliveredCount, requestedCount), retries);
        }
        boolean batchRetryOnlyOperational = (http || timeout) && latest.entrySet().stream()
                .filter(entry -> HTTP_ERROR.equals(entry.getValue().outcome())
                        || TIMEOUT.equals(entry.getValue().outcome()))
                .allMatch(entry -> entry.getKey().startsWith(caseId + CRETRY_MARKER)
                        && !chainOf(receipts.get(latestIndices.get(entry.getKey())), caseId).isEmpty());
        boolean nonRetryFailure = latest.entrySet().stream().anyMatch(entry ->
                !entry.getKey().startsWith(caseId + CRETRY_MARKER)
                        && (SCHEMA_OR_PARSE.equals(entry.getValue().outcome())
                            || HTTP_ERROR.equals(entry.getValue().outcome())
                            || TIMEOUT.equals(entry.getValue().outcome())));
        if (batchRetryOnlyOperational && nonRetryFailure)
            return withRetries(result(UNKNOWN, null, thrownOrNull, terminals,
                    CONSISTENCY_UNSEPARATED, deliveredCount, requestedCount), retries);
        if (http) return withRetries(result(HTTP_ERROR, null, thrownOrNull, terminals, "R1", deliveredCount, requestedCount), retries);
        if (timeout) return withRetries(result(TIMEOUT, null, thrownOrNull, terminals, "R2", deliveredCount, requestedCount), retries);
        if (retries > 0 && thrownOrNull == null && duplicateDelivered)
            return withRetries(result(DUPLICATE_DELIVERY, null, null, terminals, "R4", deliveredCount, requestedCount), retries);
        if (retries > 0 && deliveredCount < requestedCount) {
            String leg = receipts.getFirst().call().leg();
            boolean separable = leg != null && (leg.startsWith("TEACHER_QUIZ:")
                    || leg.startsWith("NOTE_ADAPTIVE:"));
            boolean bounded = requestedCount - deliveredCount <= retries;
            boolean cleanTerminal = terminals.stream().allMatch(t -> SUCCESS.equals(t.outcome()));
            if (!separable || !bounded || (!cleanTerminal && !parse))
                return withRetries(result(UNKNOWN, null, thrownOrNull, terminals,
                        CONSISTENCY_UNSEPARATED, deliveredCount, requestedCount), retries);
            if (thrownOrNull == null && cleanTerminal)
                return withRetries(result(SCHEMA_OR_PARSE, null, null, terminals,
                        "CONSISTENCY", deliveredCount, requestedCount), retries);
        }
        if (parse && terminals.stream().allMatch(t -> SCHEMA_OR_PARSE.equals(t.outcome())
                || SUCCESS.equals(t.outcome())))
            return withRetries(result(SCHEMA_OR_PARSE, null, thrownOrNull, terminals, "R3", deliveredCount, requestedCount), retries);
        if (terminals.stream().allMatch(t -> SUCCESS.equals(t.outcome()))) {
            if (thrownOrNull != null)
                return withRetries(result(UNKNOWN, null, thrownOrNull, terminals, "THROWN", deliveredCount, requestedCount), retries);
            if (duplicateDelivered)
                return withRetries(result(DUPLICATE_DELIVERY, null, null, terminals, "R4", deliveredCount, requestedCount), retries);
            if (deliveredCount < requestedCount)
                return withRetries(result(SHORT_DELIVERY, deliveredCount, null, terminals, "R4", deliveredCount, requestedCount), retries);
            return withRetries(result(null, null, null, terminals, "SUCCESS", deliveredCount, requestedCount), retries);
        }
        return withRetries(result(UNKNOWN, null, thrownOrNull, terminals, "R5", deliveredCount, requestedCount), retries);
    }

    private static String chainOf(ArmAssertingInterceptor.CallReceipt receipt, String caseId) {
        String generationId = receipt.call().generationId();
        return generationId != null && generationId.startsWith(caseId + BATCH_MARKER) ? generationId : "";
    }

    private static Classification withRetries(Classification classification, int retries) {
        if (retries == 0) return classification;
        return new Classification(classification.failureClass(), classification.deliveredCount(),
                classification.sourceEvidence() + ";retries=" + retries);
    }

    private static Classification result(String failure, Integer count, RuntimeException thrown,
            List<Terminal> terminals, String rule, int delivered, int requested) {
        StringBuilder evidence = new StringBuilder("thrown=")
                .append(thrown == null ? "none" : thrown.getClass().getSimpleName());
        if (thrown instanceof AppException app) evidence.append(";code=").append(app.getCode());
        evidence.append(";terminals=");
        if (terminals.isEmpty()) evidence.append("none");
        for (int index = 0; index < terminals.size(); index++) {
            if (index > 0) evidence.append(',');
            Terminal terminal = terminals.get(index);
            evidence.append(terminal.outcome()).append(':').append(terminal.status());
        }
        evidence.append(";rule=").append(rule).append(";delivered=").append(delivered).append('/').append(requested);
        return new Classification(failure, count, evidence.toString());
    }
}
