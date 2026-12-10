package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.studysnap.backend.dto.QuizItem;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AX-4a: event-count grammar, producer shape, the classify differential and the reader guards. */
class EventCountsTest {
    private static final String CASE = "synthetic-counts";
    private static final String DEDUP = "deduplication:NOT_OBSERVABLE";
    private static final String SOURCE_DIRECTORY = "backend/src/test/java/com/studysnap/backend/benchmark";
    private static final String ACTION = "action=quiz_answer_explanation_consistency";
    private static final String RETRYING = ACTION + " outcome=retrying operation=Teacher quiz questionHash=-12";
    private static final String OMITTED_HASH = ACTION + " outcome=omitted operation=Teacher quiz questionHash=345";
    private static final String OMITTED_COUNT = ACTION + " outcome=omitted operation=Teacher quiz reason=invalid_retry_count";
    private static final String OMITTED_CODE = ACTION + " outcome=omitted operation=Teacher quiz reason=LLM_REQUEST_FAILED";
    private static final String UNKNOWN = "UNKNOWN";
    private static final String UNRECOGNISED_OMISSIONS = "omissions:UNRECOGNISED_EVENT";
    private static final String UNRECOGNISED_REJECTIONS = "validatorRejections:UNRECOGNISED_EVENT";
    private static final String THREW = "shortDelivery:WORKFLOW_THREW";
    private static final String SEQ_ONE = CASE + "-seq-1";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final List<String> NOT_COUNTED = List.of(
            "action=quiz_statement_pair_consistency outcome=retrying operation=Challenge quiz reason=x questionHash=1",
            "action=quiz_statement_pair_consistency outcome=omitted operation=Challenge quiz reason=x questionHash=1",
            "action=statement_pair_verifier_replacement outcome=omitted operation=Challenge quiz index=0 reason=X",
            "action=statement_pair_verifier_replacement outcome=omitted operation=Challenge quiz reason=X",
            "action=challenge_quiz_generation_counts rejected=4 retried=4 omitted=4",
            "action=quiz_answer_explanation_consistency_retry outcome=retrying operation=x questionHash=1",
            "action=llm_call operation=note_lib_teacher_quiz route=INTERACTIVE_QUIZ model=m attempt=1 outcome=SUCCESS");

    private record Reader(int count, String reason) {}

    private static ArmAssertingInterceptor.CallReceipt receipt(int status) {
        var call = new MeteringInterceptor.Call(CASE, "cell", 1, 1, status, null, 0, List.of(), 0, true,
                0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, null, false);
        return new ArmAssertingInterceptor.CallReceipt(call, 1, "digest");
    }

    private static List<QuizItem> delivered(int size) {
        return Collections.nCopies(size, null);
    }

    private static List<Integer> values(EventCounts counts) {
        return Arrays.asList(counts.validatorRejections(), counts.providerRejections(),
                counts.consistencyRetries(), counts.wrapperRetries(), counts.omissions(),
                counts.shortDelivery(), counts.deduplication());
    }

    private static EventCounts clean() {
        return EventCounts.observe(List.of(), List.of(), List.of(), List.of(), CASE, 5, delivered(5));
    }

    @Test void observedCountsFollowTheAnchoredDefinitions() {
        List<String> messages = new ArrayList<>(List.of(RETRYING, OMITTED_HASH, OMITTED_COUNT, OMITTED_CODE));
        messages.addAll(NOT_COUNTED);
        messages.add(null);
        List<ArmAssertingInterceptor.CallReceipt> receipts = List.of(receipt(200), receipt(400),
                receipt(422), receipt(429), receipt(500), receipt(0));
        List<String> groups = List.of(SEQ_ONE, SEQ_ONE, CASE + "-cretry-1", CASE + "-cretry-2",
                CASE + "-seq-2", CASE + "-batch-1");
        List<Integer> attempts = List.of(1, 2, 2, 1, 1, 3);
        EventCounts counts = EventCounts.observe(messages, receipts, groups, attempts, CASE, 10, delivered(7));
        // 2 rejections (retrying + rejected replacement), 2 provider (400, 422), 2 cretry, 2 wrapper
        // (attempt 2 and 3 outside cretry; the cretry at attempt 2 is not a wrapper retry), 3 omissions.
        assertThat(values(counts)).containsExactly(2, 2, 2, 2, 3, 3, null);
        assertThat(counts.unavailable()).containsExactly(DEDUP);
    }

    @Test void anOmittedReplacementIsARejectionUnlikeAReasonFormOmission() {
        EventCounts hash = EventCounts.observe(List.of(RETRYING, OMITTED_HASH), List.of(), List.of(),
                List.of(), CASE, 5, delivered(4));
        assertThat(values(hash)).containsExactly(2, 0, 0, 0, 1, 1, null);
        EventCounts code = EventCounts.observe(List.of(RETRYING, OMITTED_CODE), List.of(), List.of(),
                List.of(), CASE, 5, delivered(4));
        assertThat(values(code)).containsExactly(1, 0, 0, 0, 1, 1, null);
        EventCounts trailing = EventCounts.observe(List.of(
                ACTION + " outcome=omitted operation=x questionHash=12 reason=y",
                ACTION + " outcome=omitted operation=x questionHash=12a"), List.of(), List.of(),
                List.of(), CASE, 5, delivered(5));
        assertThat(values(trailing)).containsExactly(0, 0, 0, 0, 2, 0, null);
    }

    @Test void otherActionsAndChallengeOnlyLinesAreNeverCounted() {
        EventCounts counts = EventCounts.observe(NOT_COUNTED, List.of(), List.of(), List.of(), CASE, 5,
                delivered(5));
        assertThat(values(counts)).containsExactly(0, 0, 0, 0, 0, 0, null);
        assertThat(counts.unavailable()).containsExactly(DEDUP);
    }

    @Test void anUnrecognisedLineOnTheActionNullsBothLogCountsWithAReason() {
        for (String line : List.of(ACTION + " outcome=accepted operation=x questionHash=1", ACTION,
                ACTION + " outcome=retrying", ACTION + " operation=x outcome=retrying questionHash=1")) {
            EventCounts counts = EventCounts.observe(List.of(RETRYING, line), List.of(receipt(400)),
                    List.of(SEQ_ONE), List.of(1), CASE, 5, delivered(5));
            assertThat(values(counts)).as(line).containsExactly(null, 1, 0, 0, null, 0, null);
            assertThat(counts.unavailable()).as(line)
                    .containsExactly(DEDUP, UNRECOGNISED_OMISSIONS, UNRECOGNISED_REJECTIONS);
        }
    }

    @Test void shortDeliveryExistsOnlyWhenTheWorkflowReturned() {
        assertThat(EventCounts.observe(List.of(), List.of(), List.of(), List.of(), CASE, 5, delivered(2))
                .shortDelivery()).isEqualTo(3);
        assertThat(EventCounts.observe(List.of(), List.of(), List.of(), List.of(), CASE, 5, delivered(7))
                .shortDelivery()).isZero();
        assertThat(EventCounts.observe(List.of(), List.of(), List.of(), List.of(), CASE, 5, delivered(0))
                .shortDelivery()).isEqualTo(5);
        EventCounts thrown = EventCounts.observe(List.of(), List.of(), List.of(), List.of(), CASE, 5, null);
        assertThat(values(thrown)).containsExactly(0, 0, 0, 0, 0, null, null);
        assertThat(thrown.unavailable()).containsExactly(DEDUP, THREW);
    }

    @Test void unalignedRetryCountsAreUnavailableRatherThanZero() {
        EventCounts counts = EventCounts.observe(List.of(), List.of(receipt(200)), List.of(), List.of(),
                CASE, 5, delivered(5));
        assertThat(values(counts)).containsExactly(0, 0, null, null, 0, 0, null);
        assertThat(counts.unavailable()).containsExactly("consistencyRetries:HARNESS_FAILURE", DEDUP,
                "wrapperRetries:HARNESS_FAILURE");
    }

    @Test void harnessFailureNullsEveryCountAndKeepsTheDeduplicationReason() {
        EventCounts counts = EventCounts.harnessFailure();
        assertThat(values(counts)).containsOnlyNulls().hasSize(7);
        assertThat(counts.unavailable()).containsExactly("consistencyRetries:HARNESS_FAILURE", DEDUP,
                "omissions:HARNESS_FAILURE", "providerRejections:HARNESS_FAILURE",
                "shortDelivery:HARNESS_FAILURE", "validatorRejections:HARNESS_FAILURE",
                "wrapperRetries:HARNESS_FAILURE");
    }

    private static void refused(Integer validator, Integer omissions, Integer deduplication, List<String> unavailable) {
        assertThatThrownBy(() -> new EventCounts(validator, 0, 0, 0, omissions, 0, deduplication, unavailable))
                .as("%s %s %s %s", validator, omissions, deduplication, unavailable)
                .isInstanceOf(EventCounts.InvalidEventCounts.class);
    }

    @Test void theRecordRefusesEveryInvalidShape() {
        refused(-1, 0, null, List.of(DEDUP));
        refused(null, 0, null, List.of(DEDUP));
        refused(1, 0, null, List.of(DEDUP, UNRECOGNISED_REJECTIONS));
        refused(0, 0, 0, List.of());
        refused(0, 0, 0, List.of(DEDUP));
        refused(0, 0, null, List.of());
        refused(0, 0, null, List.of("deduplication:NO_PRODUCTION_EVENT"));
        refused(0, 0, null, List.of("deduplication:HARNESS_FAILURE"));
        refused(null, null, null, List.of(UNRECOGNISED_OMISSIONS, DEDUP, UNRECOGNISED_REJECTIONS));
        refused(null, 0, null, List.of(DEDUP, "validatorRejections:WORKFLOW_THREW"));
        refused(null, 0, null, List.of(DEDUP, "validatorRejections:NOT_OBSERVABLE"));
        refused(null, 0, null, List.of(DEDUP, "validatorRejections:SOMETHING_ELSE"));
        refused(0, 0, null, List.of(DEDUP, "unknownField:HARNESS_FAILURE"));
        refused(0, 0, null, List.of("deduplication"));
        refused(0, 0, null, List.of(DEDUP, DEDUP));
        refused(null, 0, null, List.of(DEDUP, UNRECOGNISED_REJECTIONS, "validatorRejections:HARNESS_FAILURE"));
        refused(0, 0, null, null);
        refused(0, 0, null, Arrays.asList(DEDUP, null));
    }

    @Test void validShapesAreAcceptedAndTheListIsImmutable() {
        List<String> mutable = new ArrayList<>(List.of(DEDUP, UNRECOGNISED_OMISSIONS, UNRECOGNISED_REJECTIONS));
        EventCounts counts = new EventCounts(null, 0, 0, 0, null, 0, null, mutable);
        mutable.clear();
        assertThat(counts.unavailable()).hasSize(3);
        List<String> view = counts.unavailable();
        assertThatThrownBy(view::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThat(new EventCounts(0, 0, 0, 0, 0, 0, null, List.of(DEDUP)).unavailable()).containsExactly(DEDUP);
    }

    @Test void fieldNamesAreTheRecordComponentsInJsonOrder() {
        List<String> components = Arrays.stream(EventCounts.class.getRecordComponents())
                .map(RecordComponent::getName).toList();
        List<String> expected = new ArrayList<>(EventCounts.FIELDS);
        expected.add("unavailable");
        assertThat(components).isEqualTo(expected);
        assertThat(EventCounts.class.getAnnotation(JsonPropertyOrder.class).value()).containsExactlyElementsOf(expected);
        assertThat(Arrays.stream(EventCounts.class.getRecordComponents())
                .filter(component -> !"unavailable".equals(component.getName()))
                .map(RecordComponent::getType).distinct().toList()).containsExactly(Integer.class);
    }

    @Test void everyKeyIsWrittenEvenUnderANonNullMapperAndRoundTrips() throws Exception {
        EventCounts counts = EventCounts.observe(List.of(RETRYING, OMITTED_HASH), List.of(receipt(400)),
                List.of(SEQ_ONE), List.of(1), CASE, 5, null);
        String expected = "{\"validatorRejections\":2,\"providerRejections\":1,\"consistencyRetries\":0,"
                + "\"wrapperRetries\":0,\"omissions\":1,\"shortDelivery\":null,\"deduplication\":null,"
                + "\"unavailable\":[\"" + DEDUP + "\",\"" + THREW + "\"]}";
        assertThat(JSON.writeValueAsString(counts)).isEqualTo(expected);
        ObjectMapper nonNull = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);
        assertThat(nonNull.writeValueAsString(counts)).isEqualTo(expected);
        assertThat(JSON.readValue(expected, EventCounts.class)).isEqualTo(counts);
        assertThat(JSON.writeValueAsString(JSON.readValue(expected, EventCounts.class))).isEqualTo(expected);
    }

    @Test void aMissingKeyWithNoReasonIsRefusedOnRead() throws Exception {
        String full = JSON.writeValueAsString(clean());
        for (String field : EventCounts.FIELDS) {
            if (EventCounts.DEDUPLICATION.equals(field)) continue;
            String missing = full.replaceFirst("\"" + field + "\":[0-9]+,", "");
            assertThat(missing).as(field).isNotEqualTo(full);
            assertThatThrownBy(() -> JSON.readValue(missing, EventCounts.class)).as(field)
                    .hasRootCauseInstanceOf(EventCounts.InvalidEventCounts.class);
        }
        String integerDedup = full.replace("\"deduplication\":null", "\"deduplication\":0");
        assertThatThrownBy(() -> JSON.readValue(integerDedup, EventCounts.class))
                .hasRootCauseInstanceOf(EventCounts.InvalidEventCounts.class);
        String unsorted = JSON.writeValueAsString(EventCounts.harnessFailure())
                .replace("\"consistencyRetries:HARNESS_FAILURE\",\"" + DEDUP + "\"",
                        "\"" + DEDUP + "\",\"consistencyRetries:HARNESS_FAILURE\"");
        assertThatThrownBy(() -> JSON.readValue(unsorted, EventCounts.class))
                .hasRootCauseInstanceOf(EventCounts.InvalidEventCounts.class);
    }

    private static List<Object> withoutCounts(CaseArmOutcome outcome) throws Exception {
        List<Object> values = new ArrayList<>();
        for (RecordComponent component : CaseArmOutcome.class.getRecordComponents())
            if (!"eventCounts".equals(component.getName())) values.add(component.getAccessor().invoke(outcome));
        return values;
    }

    @Test void classifyIsIdenticalWithAndWithoutCountsAndDropsThemWhenInconclusive() throws Exception {
        EventCounts heavy = new EventCounts(7, 2, 3, 2, 4, 5, null, List.of(DEDUP));
        AttemptOutcome clean = new AttemptOutcome(SEQ_ONE, 1, AttemptOutcome.Kind.OK, false,
                BigDecimal.ONE, BigDecimal.ONE);
        AttemptOutcome parse = new AttemptOutcome(SEQ_ONE, 1, AttemptOutcome.Kind.OK, true,
                BigDecimal.ONE, BigDecimal.ONE);
        AttemptOutcome retry = new AttemptOutcome(SEQ_ONE, 2, AttemptOutcome.Kind.OK, false,
                BigDecimal.TEN, BigDecimal.TEN);
        int checked = 0;
        for (List<AttemptOutcome> attempts : List.of(List.<AttemptOutcome>of(), List.of(clean),
                List.of(parse, retry)))
            for (boolean delivered : List.of(true, false))
                for (boolean stopped : List.of(false, true))
                    for (String failureClass : Arrays.asList(null, "SHORT_DELIVERY", UNKNOWN))
                        for (Integer count : Arrays.asList(null, 3))
                            for (String evidence : Arrays.asList(null, "thrown=none;rule=HARNESS")) {
                                CaseArmOutcome bare = CaseArmOutcome.classify(CASE, attempts, delivered,
                                        stopped, failureClass, count, evidence);
                                CaseArmOutcome counted = CaseArmOutcome.classify(CASE, attempts, delivered,
                                        stopped, failureClass, count, evidence, heavy);
                                assertThat(withoutCounts(counted)).isEqualTo(withoutCounts(bare));
                                assertThat(bare.eventCounts()).isNull();
                                assertThat(counted.eventCounts()).isEqualTo(
                                        counted.state() == CaseArmOutcome.State.INCONCLUSIVE ? null : heavy);
                                checked++;
                            }
        assertThat(checked).isEqualTo(144);
        CaseArmOutcome complete = CaseArmOutcome.classify(CASE, List.of(clean), true, false, null, null, null,
                heavy);
        assertThat(complete.state()).isEqualTo(CaseArmOutcome.State.COMPLETE);
        assertThat(complete.firstAttemptClean()).isTrue();
        assertThat(complete.eventCounts()).isSameAs(heavy);
    }

    @Test void legacyFormsCarryNoCountsAndTheCarryKeepsEveryOtherComponent() {
        List<StageRunner.CallResult> results = List.of(
                new StageRunner.CallResult(false, Set.of(), UNKNOWN),
                new StageRunner.CallResult(false, Set.of(), UNKNOWN, List.of(), Set.of(), List.of(), List.of()),
                new StageRunner.CallResult(false, Set.of(), UNKNOWN, List.of(), Set.of(), List.of(), List.of(), 0),
                new StageRunner.CallResult(false, Set.of(), UNKNOWN, List.of(), Set.of(), List.of(), List.of(),
                        0, "thrown=none;rule=HARNESS"));
        assertThat(results).allSatisfy(result -> assertThat(result.eventCounts()).isNull());
        StageRunner.CallResult source = new StageRunner.CallResult(true, Set.of(), null, List.of(SEQ_ONE),
                Set.of(0), List.of(AttemptOutcome.Kind.OK), List.of(1), 4, "thrown=none;rule=HARNESS");
        EventCounts counts = clean();
        StageRunner.CallResult carried = source.withEventCounts(counts);
        assertThat(carried.eventCounts()).isSameAs(counts);
        assertThat(carried.withEventCounts(null)).isEqualTo(source);
        List<CaseArmOutcome> outcomes = List.of(
                new CaseArmOutcome(CASE, List.of(), false, false, false, UNKNOWN,
                        CaseArmOutcome.State.FAILED, BigDecimal.ZERO, BigDecimal.ZERO),
                new CaseArmOutcome(CASE, List.of(), false, false, false, UNKNOWN,
                        CaseArmOutcome.State.FAILED, BigDecimal.ZERO, BigDecimal.ZERO, 0),
                new CaseArmOutcome(CASE, List.of(), false, false, false, UNKNOWN,
                        CaseArmOutcome.State.FAILED, BigDecimal.ZERO, BigDecimal.ZERO, 0, "e"),
                CaseArmOutcome.classify(CASE, List.of(), false, false, UNKNOWN),
                CaseArmOutcome.classify(CASE, List.of(), false, false, UNKNOWN, 0),
                CaseArmOutcome.classify(CASE, List.of(), false, false, UNKNOWN, 0, "e"));
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.eventCounts()).isNull());
    }

    private static Path directory() {
        return StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).resolve(SOURCE_DIRECTORY);
    }

    /** Modelled on FailureEvidenceReceiptTest.onlyThreeHarnessSitesReadTheOutcomeEvidence. AX-4a pins the
     * single in-memory carry; AX-4b added Stage1Receipt (fromRun) and RecheckRunner (Repeat) here. */
    @Test void onlyTheStageRunnerReadsTheOutcomeCounts() throws Exception {
        Map<String, Reader> allowed = Map.of(
                "StageRunner.java", new Reader(1, "Carries adapter counts into the in-memory outcome"),
                "Stage1Receipt.java", new Reader(1, "Persists stage outcome counts in its private receipt (fromRun)"),
                "RecheckRunner.java", new Reader(1, "Persists repeat outcome counts in its private receipt (Repeat)"));
        int inspected = 0;
        try (var files = Files.list(directory())) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")
                    && !path.toString().endsWith("Test.java")).toList()) {
                inspected++;
                String source = Files.readString(file);
                int count = source.split("\\.eventCounts\\(\\)", -1).length - 1;
                Reader reader = allowed.get(file.getFileName().toString());
                assertThat(count).as(file.getFileName().toString()).isEqualTo(reader == null ? 0 : reader.count());
                assertThat(source).as(file.getFileName().toString()).doesNotContain("::eventCounts");
            }
        }
        assertThat(inspected).isPositive();
        for (var entry : allowed.entrySet()) {
            assertThat(Files.isRegularFile(directory().resolve(entry.getKey()))).isTrue();
            assertThat(entry.getValue().reason()).isNotBlank();
        }
    }

    @Test void theCountsTypeAppearsOnlyInTheAllowlistedHarnessFiles() throws Exception {
        Set<String> allowlist = Set.of("EventCounts.java", "ProductionCallSignals.java",
                "AbstractClassAAdapter.java", "StageRunner.java", "CaseArmOutcome.java",
                "Stage1Receipt.java", "RecheckReceipt.java", "RecheckRunner.java");
        Set<String> requiredNow = Set.of("EventCounts.java", "AbstractClassAAdapter.java",
                "StageRunner.java", "CaseArmOutcome.java");
        Pattern token = Pattern.compile("\\bEventCounts\\b");
        List<String> users = new ArrayList<>();
        try (var files = Files.list(directory())) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")
                    && !path.toString().endsWith("Test.java")).toList())
                if (token.matcher(Files.readString(file)).find()) users.add(file.getFileName().toString());
        }
        assertThat(allowlist).containsAll(users);
        assertThat(users).containsAll(requiredNow);
        for (String name : allowlist) assertThat(Files.isRegularFile(directory().resolve(name))).as(name).isTrue();
    }
}
