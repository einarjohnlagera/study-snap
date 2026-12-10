package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.studysnap.backend.dto.QuizItem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** AX-4a: content-free per-invocation event counts for the preregistered separate counts
 * (rejection, retry, omission, short delivery, deduplication). Reporting only: no verdict,
 * failure class, state or denominator reads these counts.
 *
 * <p>A count is an observed integer, or null with exactly one {@code <field>:<REASON>} entry in
 * {@code unavailable}. Deduplication is never observable from an existing production event and is
 * always null with {@code deduplication:NOT_OBSERVABLE}. Entries are kept in natural String order.
 * Every key, including a null count, is written, so a missing key reads as null with no reason and
 * is refused.
 *
 * <p>Sources: {@code validatorRejections} counts the consistency lines that begin
 * {@code action=quiz_answer_explanation_consistency outcome=retrying } plus the
 * {@code outcome=omitted } lines ending in {@code questionHash=<int>} (a rejected replacement);
 * {@code omissions} counts every {@code outcome=omitted } line on that action; any other line on that
 * action makes both null with {@code UNRECOGNISED_EVENT}. Other actions (the statement-pair guard,
 * {@code statement_pair_verifier_replacement}, {@code challenge_quiz_generation_counts}) are not
 * counted. {@code providerRejections} counts this invocation's receipts with status 400 or 422;
 * {@code consistencyRetries} counts aligned call groups starting {@code <caseId>-cretry-} (the same
 * source the case outcome uses); {@code wrapperRetries} counts aligned calls with logged attempt 2 or
 * more outside a cretry group; {@code shortDelivery} is {@code max(0, requested - delivered)} only
 * when the workflow returned, else null with {@code WORKFLOW_THREW}.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"validatorRejections", "providerRejections", "consistencyRetries", "wrapperRetries",
        "omissions", "shortDelivery", "deduplication", "unavailable"})
record EventCounts(Integer validatorRejections, Integer providerRejections, Integer consistencyRetries,
                   Integer wrapperRetries, Integer omissions, Integer shortDelivery, Integer deduplication,
                   List<String> unavailable) {
    static final class InvalidEventCounts extends RuntimeException {
        InvalidEventCounts(String message) { super(message); }
    }

    static final String NOT_OBSERVABLE = "NOT_OBSERVABLE";
    static final String WORKFLOW_THREW = "WORKFLOW_THREW";
    static final String HARNESS_FAILURE = "HARNESS_FAILURE";
    static final String UNRECOGNISED_EVENT = "UNRECOGNISED_EVENT";
    static final String VALIDATOR_REJECTIONS = "validatorRejections";
    static final String PROVIDER_REJECTIONS = "providerRejections";
    static final String CONSISTENCY_RETRIES = "consistencyRetries";
    static final String WRAPPER_RETRIES = "wrapperRetries";
    static final String OMISSIONS = "omissions";
    static final String SHORT_DELIVERY = "shortDelivery";
    static final String DEDUPLICATION = "deduplication";
    /** Count fields in record order; each name is also the field part of an unavailable entry. */
    static final List<String> FIELDS = List.of(VALIDATOR_REJECTIONS, PROVIDER_REJECTIONS,
            CONSISTENCY_RETRIES, WRAPPER_RETRIES, OMISSIONS, SHORT_DELIVERY, DEDUPLICATION);
    static final String CONSISTENCY_ACTION = "action=quiz_answer_explanation_consistency";
    static final String RETRYING_PREFIX = CONSISTENCY_ACTION + " outcome=retrying ";
    static final String OMITTED_PREFIX = CONSISTENCY_ACTION + " outcome=omitted ";
    private static final String CRETRY = "-cretry-";
    private static final String SEPARATOR = ":";
    private static final Pattern QUESTION_HASH_SUFFIX = Pattern.compile(" questionHash=-?[0-9]+$");
    private static final Map<String, Set<String>> REASONS_BY_FIELD = Map.of(
            VALIDATOR_REJECTIONS, Set.of(HARNESS_FAILURE, UNRECOGNISED_EVENT),
            PROVIDER_REJECTIONS, Set.of(HARNESS_FAILURE),
            CONSISTENCY_RETRIES, Set.of(HARNESS_FAILURE),
            WRAPPER_RETRIES, Set.of(HARNESS_FAILURE),
            OMISSIONS, Set.of(HARNESS_FAILURE, UNRECOGNISED_EVENT),
            SHORT_DELIVERY, Set.of(HARNESS_FAILURE, WORKFLOW_THREW),
            DEDUPLICATION, Set.of(NOT_OBSERVABLE));

    EventCounts {
        if (unavailable == null) throw new InvalidEventCounts("Unavailable list is required");
        if (deduplication != null) throw new InvalidEventCounts("Deduplication is never an observed count");
        Map<String, String> reasons = new HashMap<>();
        for (String entry : unavailable) {
            if (entry == null) throw new InvalidEventCounts("Null unavailable entry");
            int split = entry.indexOf(SEPARATOR);
            String field = split < 0 ? entry : entry.substring(0, split);
            String reason = split < 0 ? "" : entry.substring(split + 1);
            Set<String> allowed = REASONS_BY_FIELD.get(field);
            if (allowed == null || !allowed.contains(reason))
                throw new InvalidEventCounts("Unknown unavailable entry: " + entry);
            if (reasons.putIfAbsent(field, reason) != null)
                throw new InvalidEventCounts("Duplicate unavailable field: " + field);
        }
        if (!unavailable.equals(unavailable.stream().sorted().toList()))
            throw new InvalidEventCounts("Unavailable entries are not sorted");
        List<Integer> counts = Arrays.asList(validatorRejections, providerRejections, consistencyRetries,
                wrapperRetries, omissions, shortDelivery, deduplication);
        for (int index = 0; index < FIELDS.size(); index++) {
            Integer count = counts.get(index);
            String field = FIELDS.get(index);
            if (count == null ? !reasons.containsKey(field) : count < 0 || reasons.containsKey(field))
                throw new InvalidEventCounts("Count needs exactly one of a value or a reason: " + field);
        }
        unavailable = List.copyOf(unavailable);
    }

    /** Counts observed for one class-A invocation, after quiescence, from this invocation only.
     * {@code delivered} is the workflow's returned list, or null when the workflow threw. The aligned
     * lists come from the same alignment the case outcome uses and must match the receipts by index;
     * when they do not, both retry counts are unavailable rather than guessed. */
    static EventCounts observe(List<String> messages, List<ArmAssertingInterceptor.CallReceipt> receipts,
            List<String> callGroupIds, List<Integer> signalAttempts, String caseId, int requested,
            List<QuizItem> delivered) {
        Map<String, String> missing = new HashMap<>();
        missing.put(DEDUPLICATION, NOT_OBSERVABLE);
        int rejections = 0;
        int omitted = 0;
        boolean unrecognised = false;
        for (String message : messages) {
            if (message == null || !(message.equals(CONSISTENCY_ACTION)
                    || message.startsWith(CONSISTENCY_ACTION + " "))) continue;
            if (message.startsWith(RETRYING_PREFIX)) rejections++;
            else if (message.startsWith(OMITTED_PREFIX)) {
                omitted++;
                if (QUESTION_HASH_SUFFIX.matcher(message).find()) rejections++;
            } else unrecognised = true;
        }
        Integer validator = rejections;
        Integer omissionCount = omitted;
        if (unrecognised) {
            validator = null;
            omissionCount = null;
            missing.put(VALIDATOR_REJECTIONS, UNRECOGNISED_EVENT);
            missing.put(OMISSIONS, UNRECOGNISED_EVENT);
        }
        int provider = 0;
        for (ArmAssertingInterceptor.CallReceipt receipt : receipts)
            if (receipt.call().status() == 400 || receipt.call().status() == 422) provider++;
        Integer consistency = null;
        Integer wrapper = null;
        if (callGroupIds.size() == receipts.size() && signalAttempts.size() == receipts.size()) {
            int cretries = 0;
            int wrappers = 0;
            for (int index = 0; index < callGroupIds.size(); index++) {
                if (callGroupIds.get(index).startsWith(caseId + CRETRY)) cretries++;
                else if (signalAttempts.get(index) >= 2) wrappers++;
            }
            consistency = cretries;
            wrapper = wrappers;
        } else {
            missing.put(CONSISTENCY_RETRIES, HARNESS_FAILURE);
            missing.put(WRAPPER_RETRIES, HARNESS_FAILURE);
        }
        Integer shortfall = null;
        if (delivered == null) missing.put(SHORT_DELIVERY, WORKFLOW_THREW);
        else shortfall = Math.max(0, requested - delivered.size());
        return new EventCounts(validator, provider, consistency, wrapper, omissionCount, shortfall, null,
                entries(missing));
    }

    /** The adapter's harness-failure catch: nothing in the invocation can be trusted. */
    static EventCounts harnessFailure() {
        Map<String, String> missing = new HashMap<>();
        for (String field : FIELDS) missing.put(field, HARNESS_FAILURE);
        missing.put(DEDUPLICATION, NOT_OBSERVABLE);
        return new EventCounts(null, null, null, null, null, null, null, entries(missing));
    }

    private static List<String> entries(Map<String, String> missing) {
        List<String> entries = new ArrayList<>();
        missing.forEach((field, reason) -> entries.add(field + SEPARATOR + reason));
        return entries.stream().sorted().toList();
    }
}
