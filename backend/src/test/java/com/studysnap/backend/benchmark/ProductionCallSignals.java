package com.studysnap.backend.benchmark;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.studysnap.backend.service.impl.OpenAiLlmStudyPackService;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.slf4j.LoggerFactory;

/** Captures and aligns all production calls by batch for preregistration sections 5 and 7.
 * A verified retry may itself log SCHEMA_OR_PARSE after a later item fails validation; its own
 * outcome does not affect recognition against the parent in the same receipt chain.
 */
final class ProductionCallSignals implements AutoCloseable {
    static final String SIGNAL_MISMATCH = "INCONCLUSIVE_SIGNAL_MISMATCH";
    private static final String SCHEMA_OR_PARSE = "SCHEMA_OR_PARSE";
    private static final String HTTP_ERROR = "HTTP_ERROR";
    private static final String TIMEOUT = "TIMEOUT";
    private static final String CONSISTENCY_RETRY = "_consistency_retry";
    private static final String MISSING_FIELD = "Missing production signal field: ";
    record Signal(String operation, String route, String model, int attempt, String outcome, String batchId) {}
    private record Chain(Signal parent, ArmAssertingInterceptor.CallReceipt parentReceipt, int retries) {}
    private final Logger logger = (Logger) LoggerFactory.getLogger(OpenAiLlmStudyPackService.class);
    private final Queue<ILoggingEvent> events = new ConcurrentLinkedQueue<>();
    private final AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
        @Override protected void append(ILoggingEvent event) {
            event.prepareForDeferredProcessing();
            events.add(event);
        }
    };

    ProductionCallSignals() {
        appender.start();
        logger.addAppender(appender);
    }

    List<Signal> signals() {
        List<Signal> result = new ArrayList<>();
        for (ILoggingEvent event : events) {
            String line = event.getFormattedMessage();
            if (!line.startsWith("action=llm_call ")) continue;
            result.add(new Signal(between(line, " operation=", " route="), field(line, "route"),
                    field(line, "model"), Integer.parseInt(field(line, "attempt")),
                    field(line, "outcome"), event.getMDCPropertyMap().get(BatchTaggingExecutor.MDC_KEY)));
        }
        return List.copyOf(result);
    }

    /** AX-4a: the formatted message of every event this per-call appender captured (worker threads
     * included), in capture order, each exactly once. A snapshot; null messages are kept as null. */
    List<String> messages() {
        List<String> result = new ArrayList<>();
        for (ILoggingEvent event : events) result.add(event.getFormattedMessage());
        return java.util.Collections.unmodifiableList(result);
    }

    StageRunner.CallResult result(String caseId, boolean delivered, String failureClass,
            List<ArmAssertingInterceptor.CallReceipt> receipts) {
        return result(caseId, delivered, failureClass, receipts, null);
    }

    StageRunner.CallResult result(String caseId, boolean delivered, String failureClass,
            List<ArmAssertingInterceptor.CallReceipt> receipts, Integer deliveredQuestionCount) {
        List<Signal> signals = signals();
        if (signals.size() != receipts.size()) return mismatch();
        Map<String, Queue<Signal>> tagged = new HashMap<>();
        Queue<Signal> sequential = new ArrayDeque<>();
        for (Signal signal : signals) {
            if (signal.batchId() == null) sequential.add(signal);
            else tagged.computeIfAbsent(signal.batchId(), ignored -> new ArrayDeque<>()).add(signal);
        }
        List<String> groupIds = new ArrayList<>();
        List<AttemptOutcome.Kind> kinds = new ArrayList<>();
        List<Integer> attempts = new ArrayList<>();
        Set<Integer> parseFailures = new HashSet<>();
        Map<String, Integer> lastAttempt = new HashMap<>();
        int sequence = 0;
        int retrySequence = 0;
        String sequentialGroup = null;
        Map<String, Chain> chains = new HashMap<>();
        for (int index = 0; index < receipts.size(); index++) {
            ArmAssertingInterceptor.CallReceipt receipt = receipts.get(index);
            MeteringInterceptor.Call call = receipt.call();
            String batch = call.generationId().startsWith(caseId + "-batch-") ? call.generationId() : null;
            Queue<Signal> matching = batch == null ? sequential : tagged.get(batch);
            Signal signal = matching == null ? null : matching.poll();
            if (signal == null || !Set.of("SUCCESS", SCHEMA_OR_PARSE, HTTP_ERROR, TIMEOUT)
                    .contains(signal.outcome())) return mismatch();
            String key = batch == null ? "" : batch;
            Chain chain = chains.get(key);
            boolean verifiedRetry = chain != null
                    && signal.operation().equals(chain.parent().operation() + CONSISTENCY_RETRY)
                    && receipt.questionCount() == 1
                    && signal.route().equals(chain.parent().route())
                    && signal.model().equals(chain.parent().model())
                    && signal.attempt() == chain.parent().attempt()
                    && SCHEMA_OR_PARSE.equals(chain.parent().outcome())
                    && chain.parentReceipt().call().status() >= 200
                    && chain.parentReceipt().call().status() < 300
                    && chain.retries() < chain.parentReceipt().questionCount();
            if (verifiedRetry) {
                chains.put(key, new Chain(chain.parent(), chain.parentReceipt(), chain.retries() + 1));
                groupIds.add(caseId + "-cretry-" + ++retrySequence);
                attempts.add(signal.attempt());
                kinds.add(switch (signal.outcome()) {
                    case HTTP_ERROR -> AttemptOutcome.Kind.HTTP_ERROR;
                    case TIMEOUT -> AttemptOutcome.Kind.TIMEOUT;
                    default -> AttemptOutcome.Kind.OK;
                });
                if (SCHEMA_OR_PARSE.equals(signal.outcome())) parseFailures.add(index);
                continue;
            }
            String group;
            if (batch == null) {
                if (signal.attempt() == 1) sequentialGroup = caseId + "-seq-" + ++sequence;
                group = sequentialGroup;
            } else {
                group = batch;
            }
            chains.put(key, new Chain(signal, receipt, 0));
            if (group == null || signal.attempt() != lastAttempt.getOrDefault(group, 0) + 1)
                return mismatch();
            lastAttempt.put(group, signal.attempt());
            groupIds.add(group);
            attempts.add(signal.attempt());
            kinds.add(switch (signal.outcome()) {
                case HTTP_ERROR -> AttemptOutcome.Kind.HTTP_ERROR;
                case TIMEOUT -> AttemptOutcome.Kind.TIMEOUT;
                default -> AttemptOutcome.Kind.OK;
            });
            if (SCHEMA_OR_PARSE.equals(signal.outcome())) parseFailures.add(index);
        }
        if (!sequential.isEmpty() || tagged.values().stream().anyMatch(queue -> !queue.isEmpty()))
            return mismatch();
        return new StageRunner.CallResult(delivered, Set.of(), failureClass,
                List.copyOf(groupIds), Set.copyOf(parseFailures), List.copyOf(kinds), List.copyOf(attempts),
                deliveredQuestionCount);
    }

    private static StageRunner.CallResult mismatch() {
        return new StageRunner.CallResult(false, Set.of(), SIGNAL_MISMATCH);
    }

    private static String field(String line, String name) {
        String marker = " " + name + "=";
        int start = line.indexOf(marker);
        if (start < 0) throw new IllegalArgumentException(MISSING_FIELD + name);
        start += marker.length();
        int end = line.indexOf(' ', start);
        return line.substring(start, end < 0 ? line.length() : end);
    }

    private static String between(String line, String prefix, String suffix) {
        int start = line.indexOf(prefix);
        if (start < 0) throw new IllegalArgumentException(MISSING_FIELD + prefix);
        start += prefix.length();
        int end = line.indexOf(suffix, start);
        if (end < 0) throw new IllegalArgumentException(MISSING_FIELD + suffix);
        return line.substring(start, end);
    }

    @Override public void close() {
        logger.detachAppender(appender);
        appender.stop();
    }
}
