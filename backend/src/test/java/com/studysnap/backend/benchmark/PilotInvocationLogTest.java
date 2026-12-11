package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PilotInvocationLogTest {
    private static final String L_P = "P";
    private static final String L_TEST_PRIMARY = "test-primary";
    private static final String L_TEST_SECONDARY = "test-secondary";
    private static final String L_AGENT_RESULT = "AGENT_RESULT";
    private static final String L_LOG_JSONL = "log.jsonl";
    private static final String L_PACKET_0 = "packet-0";
    private static final String L_ISOLATION_DRY_RUN = "ISOLATION_DRY_RUN";
    private static final String L_PARSED = "PARSED";
    private static final String L_PACKET_1 = "packet-1";
    private static final String L_SCORING = "SCORING";
    private static final String L_WHOLE_OUTPUT_UNPARSEABLE = "WHOLE_OUTPUT_UNPARSEABLE";
    private static final String L_RETRY = "RETRY";
    private static final String L_S = "S";
    private static final String L_PACKET_2 = "packet-2";
    private static final String L_RETRY_NOT_AFTER_WHOLE_OUTPUT_FAILURE = "RETRY_NOT_AFTER_WHOLE_OUTPUT_FAILURE";
    private static final String L_REFUSAL = "REFUSAL";
    private static final String L_LIMIT_REACHED = "LIMIT_REACHED";
    private static final String L_ERROR = "ERROR";
    private static final String L_WRONG = "wrong";
    private static final String L_MODEL_MISMATCH = "MODEL_MISMATCH";
    private static final String L_MODEL_UNVERIFIABLE = "MODEL_UNVERIFIABLE";
    private static final String L_NONE = "NONE";
    private static final String L_INVOCATION_AFTER_STOP = "INVOCATION_AFTER_STOP";
    private static final String L_FIELD_SET_OR_KIND = "FIELD_SET_OR_KIND";
    private static final String L_INVALID_HEADER = "INVALID_HEADER";
    private static final String L_INVALID_INVOCATION = "INVALID_INVOCATION";
    private static final String L_INVALID_ENTRY_INVOCATION = "Invalid entry: [INVALID_INVOCATION]";
    private static final String L_INVALID_ENTRY_HEADER = "Invalid entry: [INVALID_HEADER]";
    private static final String L_BROKEN_LOG = "Broken log";
    private static final String L_FAMILIES_HASH_MISMATCH = "FAMILIES_HASH_MISMATCH";
    private static final String L_KEY_HASH_MISMATCH = "KEY_HASH_MISMATCH";
    private static final String L_SESSION_SHARED = "SESSION_SHARED_ACROSS_SCORERS";
    private static final String L_AUTHORING_SESSION = "SCORER_SESSION_IS_AUTHORING_SESSION";
    private static final String L_INPUTS_REQUIRED = "Validation inputs required";
    private static final String L_SESSIONID = "sessionId";
    private static final String L_OUTPUTSHA256 = "outputSha256";
    private static final String L_FAMILIESSHA256 = "familiesSha256";
    private static final String SESSION_P = "scorer-p-1";
    private static final String SESSION_S = "scorer-s-1";
    private static final String SHARED_SESSION = "scorer-shared";
    private static final String STAMP = "2026-11-16T00:00:00Z";
    private static final String DIGEST = sha("prompt");
    private static final String KEY_HASH = sha("key");
    private static final String OUTPUT = sha("output");
    private static final String OUTPUT_A = sha("output-a");
    private static final String OUTPUT_B = sha("output-b");
    private static final String OUTPUT_C = sha("output-c");
    private static final Path BARS_TEMPLATE = Path.of("src/test/java/com/studysnap/backend/benchmark/pilot-bars-test-only.json");
    private static final ObjectMapper JSON = new ObjectMapper();
    @TempDir Path temp;

    private record Run(Path file, PilotBars bars, PilotFamilies families,
                       Map<PilotInvocationLog.RolePacket, ScorerPromptRender.PromptRecord> prompts) {}

    private static String sha(String text) { return FreezeRecord.sha256(text.getBytes(StandardCharsets.UTF_8)); }
    /** The test-only bars with root-level scorerFamilies, written with a fresh sidecar (overwrites any prior copy). */
    private PilotBars bars() throws Exception {
        ObjectNode root = (ObjectNode) JSON.readTree(Files.readAllBytes(BARS_TEMPLATE));
        root.putObject("scorerFamilies").put(L_P, "OPENAI").put(L_S, "ANTHROPIC");
        Path file = temp.resolve("family-bars.json");
        Files.writeString(file, root.toString());
        Files.writeString(temp.resolve("family-bars.json.sha256"), FreezeRecord.sha256(Files.readAllBytes(file)) + "\n");
        return PilotBars.load(file);
    }
    private PilotFamilies families(Path directory, String pModel, String sModel) throws Exception {
        Files.createDirectories(directory);
        return PilotFamilies.load(PilotFamiliesTest.write(directory, PilotFamiliesTest.valid(pModel, sModel)));
    }
    private PilotFamilies families(PilotBars bars) throws Exception {
        return families(temp, bars.limits(L_P).model(), bars.limits(L_S).model());
    }
    private PilotInvocationLog.Invocation call(String role, String packet, String kind, String outcome) {
        String model = L_P.equals(role) ? L_TEST_PRIMARY : L_TEST_SECONDARY;
        return new PilotInvocationLog.Invocation(role, packet, L_P.equals(role) ? SESSION_P : SESSION_S, kind, model,
                model, L_AGENT_RESULT, DIGEST, OUTPUT, 100L, 20L, outcome, 0, STAMP);
    }
    private static PilotInvocationLog.Invocation with(PilotInvocationLog.Invocation base, String sessionId,
                                                      String outputSha256) {
        return new PilotInvocationLog.Invocation(base.role(), base.packetId(), sessionId, base.attemptKind(),
                base.requestedModel(), base.reportedModel(), base.reportedModelSource(), base.renderedPromptSha256(),
                outputSha256, base.inputTokens(), base.outputTokens(), base.outcome(), base.leakHits(), base.startedAt());
    }
    private static PilotInvocationLog.Invocation session(PilotInvocationLog.Invocation base, String sessionId) {
        return with(base, sessionId, base.outputSha256());
    }
    private static PilotInvocationLog.Invocation output(PilotInvocationLog.Invocation base, String outputSha256) {
        return with(base, base.sessionId(), outputSha256);
    }
    private Run write(List<PilotInvocationLog.Invocation> entries) throws Exception {
        PilotBars bars = bars();
        PilotFamilies families = families(bars);
        return write(new PilotInvocationLog.Header(bars.sha256(), KEY_HASH, families.sha256OfBytes(), STAMP),
                bars, families, entries);
    }
    private Run write(PilotInvocationLog.Header header, PilotBars bars, PilotFamilies families,
                      List<PilotInvocationLog.Invocation> entries) throws Exception {
        Path file = temp.resolve(L_LOG_JSONL);
        Files.deleteIfExists(file);
        PilotInvocationLog.append(file, header);
        Map<PilotInvocationLog.RolePacket, ScorerPromptRender.PromptRecord> prompts = new HashMap<>();
        for (var entry : entries) {
            prompts.put(new PilotInvocationLog.RolePacket(entry.role(), entry.packetId()),
                    new ScorerPromptRender.PromptRecord(entry.role(), DIGEST, DIGEST, temp.resolve("unused"), 0));
            PilotInvocationLog.append(file, entry);
        }
        return new Run(file, bars, families, prompts);
    }
    private static PilotInvocationLog.LogVerdict check(Run run) {
        return PilotInvocationLog.validate(run.file(), run.bars(), run.families(), run.prompts(), run.bars().sha256(),
                KEY_HASH);
    }
    private PilotInvocationLog.LogVerdict validate(List<PilotInvocationLog.Invocation> entries) throws Exception {
        return check(write(entries));
    }
    private void invalid(String violation, PilotInvocationLog.Invocation... entries) throws Exception {
        assertThat(validate(List.of(entries)).violations()).contains(violation);
    }
    private static List<ObjectNode> nodes(Path file) throws Exception {
        List<ObjectNode> nodes = new ArrayList<>();
        for (String line : Files.readAllLines(file)) nodes.add((ObjectNode) JSON.readTree(line));
        return nodes;
    }
    /** Re-derives seq and prevSha256 for every line exactly as append does, so only the edited field can be at fault. */
    private static List<String> rechain(List<ObjectNode> nodes) throws Exception {
        List<String> lines = new ArrayList<>();
        for (int index = 0; index < nodes.size(); index++) {
            ObjectNode node = nodes.get(index);
            node.put("seq", index);
            if (index == 0) node.putNull("prevSha256");
            else node.put("prevSha256", sha(lines.get(index - 1)));
            lines.add(JSON.writeValueAsString(node));
        }
        return lines;
    }
    private static void edit(Path file, int index, Consumer<ObjectNode> change) throws Exception {
        List<ObjectNode> nodes = nodes(file);
        change.accept(nodes.get(index));
        Files.writeString(file, String.join("\n", rechain(nodes)) + "\n");
    }
    private static long count(List<String> violations, String violation) {
        return Collections.frequency(violations, violation);
    }

    @Test void validLogAndAppendGeneratedChain() throws Exception {
        var run = write(List.of(call(L_P, L_PACKET_0, L_ISOLATION_DRY_RUN, L_PARSED),
                call(L_P, L_PACKET_1, L_SCORING, L_WHOLE_OUTPUT_UNPARSEABLE),
                call(L_P, L_PACKET_1, L_RETRY, L_PARSED), call(L_S, L_PACKET_0, L_SCORING, L_PARSED)));
        var verdict = check(run);
        assertThat(verdict.valid()).isTrue();
        assertThat(verdict.violations()).isEmpty();
        List<String> lines = Files.readAllLines(temp.resolve(L_LOG_JSONL));
        assertThat(lines.get(1)).contains("\"seq\":1");
        assertThat(lines.get(1)).contains(FreezeRecord.sha256(lines.get(0).getBytes(StandardCharsets.UTF_8)));
        assertThat(lines.get(0)).contains("\"familiesSha256\":\"" + run.families().sha256OfBytes() + "\"")
                .contains("\"keySha256\":\"" + KEY_HASH + "\"");
        assertThat(lines.get(1)).contains("\"sessionId\":\"" + SESSION_P + "\"")
                .contains("\"outputSha256\":\"" + OUTPUT + "\"");
        assertThat(lines.get(4)).contains("\"sessionId\":\"" + SESSION_S + "\"");
        assertThat(rechain(nodes(run.file()))).isEqualTo(lines);
        Path file = temp.resolve(L_LOG_JSONL);
        var second = new PilotInvocationLog.Header(DIGEST, KEY_HASH, run.families().sha256OfBytes(), STAMP);
        assertThatThrownBy(() -> PilotInvocationLog.append(file, second))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class);
    }
    @Test void editDeleteReorderAndInsertBreakChainAndAppendRefusesBrokenLog() throws Exception {
        var run = write(List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED),
                call(L_S, L_PACKET_2, L_SCORING, L_PARSED)));
        Path file = run.file();
        List<String> original = Files.readAllLines(file);
        List<List<String>> mutations = new ArrayList<>();
        List<String> edit = new ArrayList<>(original); edit.set(1, edit.get(1).replace(L_PACKET_1, "packet-9")); mutations.add(edit);
        List<String> delete = new ArrayList<>(original); delete.remove(1); mutations.add(delete);
        List<String> reorder = new ArrayList<>(original); java.util.Collections.swap(reorder, 1, 2); mutations.add(reorder);
        List<String> insert = new ArrayList<>(original); insert.add(1, original.get(1)); mutations.add(insert);
        PilotBars bars = bars();
        var next = call(L_P, "packet-3", L_SCORING, L_PARSED);
        for (List<String> lines : mutations) {
            Files.write(file, lines);
            var verdict = PilotInvocationLog.validate(file, bars, run.families(), Map.of(), bars.sha256(), KEY_HASH);
            assertThat(verdict.valid()).isFalse();
            assertThat(verdict.violations()).anyMatch(value -> value.contains("BROKEN"));
            assertThatThrownBy(() -> PilotInvocationLog.append(file, next))
                    .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class);
        }
    }
    @Test void retryRulesAndCaps() throws Exception {
        invalid(L_RETRY_NOT_AFTER_WHOLE_OUTPUT_FAILURE, call(L_P, L_PACKET_1, L_SCORING, L_PARSED),
                call(L_P, L_PACKET_1, L_RETRY, L_PARSED));
        invalid(L_RETRY_NOT_AFTER_WHOLE_OUTPUT_FAILURE, call(L_P, L_PACKET_1, L_SCORING, L_REFUSAL),
                call(L_P, L_PACKET_1, L_RETRY, L_PARSED));
        invalid(L_RETRY_NOT_AFTER_WHOLE_OUTPUT_FAILURE, call(L_P, L_PACKET_1, L_SCORING, L_ERROR),
                call(L_P, L_PACKET_1, L_RETRY, L_PARSED));
        invalid(L_RETRY_NOT_AFTER_WHOLE_OUTPUT_FAILURE, call(L_P, L_PACKET_1, L_RETRY, L_PARSED));
        invalid(L_RETRY_NOT_AFTER_WHOLE_OUTPUT_FAILURE, call(L_P, L_PACKET_1, L_SCORING, L_WHOLE_OUTPUT_UNPARSEABLE),
                call(L_P, L_PACKET_2, L_SCORING, L_PARSED), call(L_P, L_PACKET_1, L_RETRY, L_PARSED));
        assertThat(validate(List.of(call(L_P, L_PACKET_1, L_SCORING, L_WHOLE_OUTPUT_UNPARSEABLE),
                call(L_S, L_PACKET_2, L_SCORING, L_PARSED), call(L_P, L_PACKET_1, L_RETRY, L_PARSED))).violations())
                .doesNotContain(L_RETRY_NOT_AFTER_WHOLE_OUTPUT_FAILURE);
        invalid("RETRY_CAP_EXCEEDED", call(L_P, L_PACKET_1, L_SCORING, L_WHOLE_OUTPUT_UNPARSEABLE),
                call(L_P, L_PACKET_1, L_RETRY, L_WHOLE_OUTPUT_UNPARSEABLE),
                call(L_P, L_PACKET_1, L_RETRY, L_PARSED));
        invalid("DUPLICATE_SCORING", call(L_P, L_PACKET_1, L_SCORING, L_PARSED),
                call(L_P, L_PACKET_1, L_SCORING, L_PARSED));
    }
    @Test void dryRunModelPromptAndMetadataAreChecked() throws Exception {
        invalid("DRY_RUN_PACKET_MISMATCH", call(L_P, L_PACKET_1, L_ISOLATION_DRY_RUN, L_PARSED));
        var base = call(L_P, L_PACKET_1, L_SCORING, L_PARSED);
        invalid("REQUESTED_MODEL_MISMATCH", new PilotInvocationLog.Invocation(L_P, L_PACKET_1, SESSION_P, L_SCORING,
                L_WRONG, base.reportedModel(), base.reportedModelSource(), DIGEST, OUTPUT, 1L, 1L, L_PARSED, 0, STAMP));
        var mismatch = new PilotInvocationLog.Invocation(L_P, L_PACKET_1, SESSION_P, L_SCORING, base.requestedModel(),
                "other-model", L_AGENT_RESULT, DIGEST, OUTPUT, 1L, 1L, L_PARSED, 0, STAMP);
        assertThat(validate(List.of(mismatch)).stoppedByRole()).containsEntry(L_P, L_MODEL_MISMATCH)
                .containsEntry(L_S, L_MODEL_MISMATCH);
        invalid(L_MODEL_UNVERIFIABLE, new PilotInvocationLog.Invocation(L_P, L_PACKET_1, SESSION_P, L_SCORING,
                base.requestedModel(), null, L_NONE, DIGEST, OUTPUT, 1L, 1L, L_PARSED, 0, STAMP));
        invalid(L_MODEL_UNVERIFIABLE, new PilotInvocationLog.Invocation(L_P, L_PACKET_1, SESSION_P, L_SCORING,
                base.requestedModel(), null, L_AGENT_RESULT, DIGEST, OUTPUT, 1L, 1L, L_PARSED, 0, STAMP));
        invalid(L_MODEL_UNVERIFIABLE, new PilotInvocationLog.Invocation(L_P, L_PACKET_1, SESSION_P, L_SCORING,
                base.requestedModel(), base.reportedModel(), L_NONE, DIGEST, OUTPUT, 1L, 1L, L_PARSED, 0, STAMP));
        invalid("TOKEN_STOP_UNVERIFIABLE", new PilotInvocationLog.Invocation(L_P, L_PACKET_1, SESSION_P, L_SCORING,
                base.requestedModel(), base.reportedModel(), L_AGENT_RESULT, DIGEST, OUTPUT, null, 1L, L_PARSED, 0, STAMP));
        invalid("PROMPT_HASH_MISMATCH", new PilotInvocationLog.Invocation(L_P, L_PACKET_1, SESSION_P, L_SCORING,
                base.requestedModel(), base.reportedModel(), L_AGENT_RESULT, KEY_HASH, OUTPUT, 1L, 1L, L_PARSED, 0, STAMP));
    }
    @Test void capTokenStopAndRoleLocalStops() throws Exception {
        List<PilotInvocationLog.Invocation> entries = new ArrayList<>();
        for (int i = 0; i < 14; i++) entries.add(call(L_P, "packet-" + i, L_SCORING, L_PARSED));
        assertThat(validate(entries).violations()).contains(L_INVOCATION_AFTER_STOP, "INVOCATION_CAP_EXCEEDED");
        var base = call(L_P, L_PACKET_1, L_SCORING, L_PARSED);
        var crossing = new PilotInvocationLog.Invocation(L_P, L_PACKET_1, SESSION_P, L_SCORING, base.requestedModel(),
                base.reportedModel(), L_AGENT_RESULT, DIGEST, OUTPUT, 150001L, 0L, L_PARSED, 0, STAMP);
        var stopped = validate(List.of(crossing));
        assertThat(stopped.valid()).isTrue();
        assertThat(stopped.stoppedByRole()).containsEntry(L_P, "TOKEN_STOP").doesNotContainKey(L_S);
        invalid(L_INVOCATION_AFTER_STOP, crossing, call(L_P, L_PACKET_2, L_SCORING, L_PARSED));
        assertThat(validate(List.of(crossing, call(L_S, L_PACKET_2, L_SCORING, L_PARSED))).valid()).isTrue();
    }
    @Test void refusalLimitLeakAndMismatchStopFurtherInvocations() throws Exception {
        for (String outcome : List.of(L_REFUSAL, L_LIMIT_REACHED))
            invalid(L_INVOCATION_AFTER_STOP, call(L_P, L_PACKET_1, L_SCORING, outcome),
                    call(L_P, L_PACKET_2, L_SCORING, L_PARSED));
        var base = call(L_P, L_PACKET_1, L_SCORING, L_PARSED);
        var leak = new PilotInvocationLog.Invocation(L_P, L_PACKET_1, SESSION_P, L_SCORING, base.requestedModel(),
                base.reportedModel(), L_AGENT_RESULT, DIGEST, OUTPUT, 1L, 1L, L_PARSED, 1, STAMP);
        invalid(L_INVOCATION_AFTER_STOP, leak, call(L_S, L_PACKET_2, L_SCORING, L_PARSED));
        var mismatch = new PilotInvocationLog.Invocation(L_P, L_PACKET_1, SESSION_P, L_SCORING, base.requestedModel(),
                L_WRONG, L_AGENT_RESULT, DIGEST, OUTPUT, 1L, 1L, L_PARSED, 0, STAMP);
        invalid(L_INVOCATION_AFTER_STOP, mismatch, call(L_S, L_PACKET_2, L_SCORING, L_PARSED));
    }
    @Test void headerHashMustMatchFrozenBars() throws Exception {
        PilotBars bars = bars();
        PilotFamilies families = families(bars);
        Path file = temp.resolve("wrong-header.jsonl");
        PilotInvocationLog.append(file, new PilotInvocationLog.Header(KEY_HASH, KEY_HASH, families.sha256OfBytes(), STAMP));
        var verdict = PilotInvocationLog.validate(file, bars, families, Map.of(), bars.sha256(), KEY_HASH);
        assertThat(verdict.violations()).contains("BARS_HASH_MISMATCH");
    }

    // TESTS 2: old-format lines (one missing field each) with an intact seq/prevSha256 chain.
    @Test void oldFormatLinesAreRefusedWithAnIntactChain() throws Exception {
        record Missing(int line, String field) {}
        for (Missing missing : List.of(new Missing(0, L_FAMILIESSHA256), new Missing(1, L_SESSIONID),
                new Missing(1, L_OUTPUTSHA256))) {
            var run = write(List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED)));
            edit(run.file(), missing.line(), node -> node.remove(missing.field()));
            assertThat(Files.readString(run.file())).doesNotContain("\"" + missing.field() + "\"");
            var verdict = check(run);
            assertThat(verdict.valid()).isFalse();
            assertThat(verdict.violations()).as(missing.field()).contains(L_FIELD_SET_OR_KIND)
                    .doesNotContain("CHAIN_BROKEN", "SEQ_BROKEN");
            var next = call(L_P, L_PACKET_2, L_SCORING, L_PARSED);
            Path file = run.file();
            assertThatThrownBy(() -> PilotInvocationLog.append(file, next))
                    .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class)
                    .hasMessageContaining(L_BROKEN_LOG).hasMessageContaining(L_FIELD_SET_OR_KIND);
        }
    }
    // TESTS 3
    @Test void familiesHashMismatchIsTheOnlyViolation() throws Exception {
        PilotBars bars = bars();
        PilotFamilies families = families(bars);
        var header = new PilotInvocationLog.Header(bars.sha256(), KEY_HASH, sha("other families bytes"), STAMP);
        var run = write(header, bars, families, List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED)));
        assertThat(check(run).violations()).containsExactly(L_FAMILIES_HASH_MISMATCH);
    }
    // TESTS 4
    @Test void keyHashMismatchIsTheOnlyViolation() throws Exception {
        var run = write(List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED)));
        assertThat(PilotInvocationLog.validate(run.file(), run.bars(), run.families(), run.prompts(),
                run.bars().sha256(), sha("other key")).violations()).containsExactly(L_KEY_HASH_MISMATCH);
        var header = new PilotInvocationLog.Header(run.bars().sha256(), DIGEST, run.families().sha256OfBytes(), STAMP);
        var wrongHeader = write(header, run.bars(), run.families(), List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED)));
        assertThat(check(wrongHeader).violations()).containsExactly(L_KEY_HASH_MISMATCH);
    }
    // TESTS 5
    @Test void familiesDigestMustBeSixtyFourLowerHex() throws Exception {
        PilotBars bars = bars();
        PilotFamilies families = families(bars);
        Path file = temp.resolve("header-only.jsonl");
        for (String bad : List.of("not-a-digest", families.sha256OfBytes().toUpperCase(java.util.Locale.ROOT),
                families.sha256OfBytes().substring(1))) {
            var header = new PilotInvocationLog.Header(bars.sha256(), KEY_HASH, bad, STAMP);
            assertThatThrownBy(() -> PilotInvocationLog.append(file, header))
                    .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INVALID_ENTRY_HEADER);
        }
        var run = write(List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED)));
        edit(run.file(), 0, node -> node.put(L_FAMILIESSHA256, "not-a-digest"));
        assertThat(check(run).violations()).containsExactly(L_INVALID_HEADER);
        edit(run.file(), 0, node -> node.put(L_FAMILIESSHA256, 7));
        assertThat(check(run).violations()).containsExactly(L_INVALID_HEADER);
    }
    @Test void barsAndKeyDigestsMustBeSixtyFourLowerHex() throws Exception {
        PilotBars bars = bars();
        String familiesHash = families(bars).sha256OfBytes();
        Path file = temp.resolve("bad-header.jsonl");
        var badBars = new PilotInvocationLog.Header("not-hex", KEY_HASH, familiesHash, STAMP);
        assertThatThrownBy(() -> PilotInvocationLog.append(file, badBars))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INVALID_ENTRY_HEADER);
        var badKey = new PilotInvocationLog.Header(bars.sha256(), "not-hex", familiesHash, STAMP);
        assertThatThrownBy(() -> PilotInvocationLog.append(file, badKey))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INVALID_ENTRY_HEADER);
    }
    // TESTS 6 and A1: null session or output digest only on ERROR.
    @Test void nullSessionOrOutputDigestOnlyOnError() throws Exception {
        Path file = write(List.of()).file();
        for (String outcome : List.of(L_PARSED, L_WHOLE_OUTPUT_UNPARSEABLE, L_REFUSAL, L_LIMIT_REACHED)) {
            var base = call(L_P, L_PACKET_1, L_SCORING, outcome);
            var noSession = session(base, null);
            var noOutput = output(base, null);
            assertThatThrownBy(() -> PilotInvocationLog.append(file, noSession)).as(outcome)
                    .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INVALID_ENTRY_INVOCATION);
            assertThatThrownBy(() -> PilotInvocationLog.append(file, noOutput)).as(outcome)
                    .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INVALID_ENTRY_INVOCATION);
        }
        var error = call(L_P, L_PACKET_1, L_SCORING, L_ERROR);
        var verdict = validate(List.of(with(error, null, null)));
        assertThat(verdict.valid()).isTrue();
        assertThat(verdict.violations()).isEmpty();
        assertThat(Files.readAllLines(temp.resolve(L_LOG_JSONL)).get(1))
                .contains("\"sessionId\":null").contains("\"outputSha256\":null");
        assertThat(validate(List.of(session(error, null))).valid()).isTrue();
        assertThat(validate(List.of(output(error, null))).valid()).isTrue();
    }
    // TESTS 6: session text rules.
    @Test void sessionTextBoundsBlankAndControlCharacters() throws Exception {
        Path file = write(List.of()).file();
        var base = call(L_P, L_PACKET_1, L_SCORING, L_PARSED);
        for (String bad : List.of("", " ", "\t", "x".repeat(201), "bad\u0001id", "bad\u007fid", "bad\nid")) {
            var entry = session(base, bad);
            assertThatThrownBy(() -> PilotInvocationLog.append(file, entry)).as(bad)
                    .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INVALID_ENTRY_INVOCATION);
        }
        var errorBase = call(L_P, L_PACKET_1, L_SCORING, L_ERROR);
        var blankOnError = session(errorBase, " ");
        assertThatThrownBy(() -> PilotInvocationLog.append(file, blankOnError))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INVALID_ENTRY_INVOCATION);
        var longest = validate(List.of(session(base, "x".repeat(200))));
        assertThat(longest.valid()).isTrue();
        assertThat(Files.readAllLines(temp.resolve(L_LOG_JSONL)).get(1)).contains("x".repeat(200));
        var run = write(List.of(base));
        edit(run.file(), 1, node -> node.put(L_SESSIONID, 42));
        assertThat(check(run).violations()).containsExactly(L_INVALID_INVOCATION);
        run = write(List.of(errorBase));
        edit(run.file(), 1, node -> node.put(L_SESSIONID, false));
        assertThat(check(run).violations()).containsExactly(L_INVALID_INVOCATION);
    }
    // A1: output digest format.
    @Test void outputDigestMustBeSixtyFourLowerHex() throws Exception {
        Path file = write(List.of()).file();
        for (String outcome : List.of(L_PARSED, L_ERROR)) {
            var base = call(L_P, L_PACKET_1, L_SCORING, outcome);
            for (String bad : List.of("", "not-a-digest", OUTPUT.toUpperCase(java.util.Locale.ROOT), OUTPUT + "0")) {
                var entry = output(base, bad);
                assertThatThrownBy(() -> PilotInvocationLog.append(file, entry)).as(outcome + bad)
                        .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INVALID_ENTRY_INVOCATION);
            }
        }
        var run = write(List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED)));
        edit(run.file(), 1, node -> node.put(L_OUTPUTSHA256, 42));
        assertThat(check(run).violations()).containsExactly(L_INVALID_INVOCATION);
    }
    // TESTS 7 and A5/A6.
    @Test void sessionMayRepeatWithinRoleButNeverAcrossScorers() throws Exception {
        var shared = validate(List.of(session(call(L_P, L_PACKET_1, L_SCORING, L_PARSED), SHARED_SESSION),
                session(call(L_S, L_PACKET_1, L_SCORING, L_PARSED), SHARED_SESSION),
                session(call(L_P, L_PACKET_2, L_SCORING, L_PARSED), SHARED_SESSION)));
        assertThat(shared.valid()).isFalse();
        assertThat(count(shared.violations(), L_SESSION_SHARED)).isEqualTo(2);
        assertThat(shared.violations()).containsOnly(L_SESSION_SHARED);
        var sharedFromS = validate(List.of(session(call(L_S, L_PACKET_1, L_SCORING, L_PARSED), SHARED_SESSION),
                session(call(L_P, L_PACKET_1, L_SCORING, L_PARSED), SHARED_SESSION)));
        assertThat(sharedFromS.violations()).containsExactly(L_SESSION_SHARED);
        var withinRole = validate(List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED),
                call(L_P, L_PACKET_2, L_SCORING, L_PARSED), call(L_S, L_PACKET_1, L_SCORING, L_PARSED),
                call(L_S, L_PACKET_2, L_SCORING, L_PARSED)));
        assertThat(withinRole.valid()).isTrue();
        assertThat(withinRole.violations()).isEmpty();
        var bothNull = validate(List.of(session(call(L_P, L_PACKET_1, L_SCORING, L_ERROR), null),
                session(call(L_S, L_PACKET_1, L_SCORING, L_ERROR), null)));
        assertThat(bothNull.valid()).isTrue();
        assertThat(bothNull.violations()).doesNotContain(L_SESSION_SHARED);
        var literalNull = validate(List.of(session(call(L_P, L_PACKET_1, L_SCORING, L_ERROR), null),
                session(call(L_S, L_PACKET_1, L_SCORING, L_PARSED), "null")));
        assertThat(literalNull.violations()).isEmpty();
        var caseDiffers = validate(List.of(session(call(L_P, L_PACKET_1, L_SCORING, L_PARSED), "Scorer-X"),
                session(call(L_S, L_PACKET_1, L_SCORING, L_PARSED), "scorer-x")));
        assertThat(caseDiffers.violations()).isEmpty();
    }
    // TESTS 8 and A6.
    @Test void scorerSessionMustNotBeAnAuthoringOrVerifierSession() throws Exception {
        record Clash(String role, String sessionId) {}
        for (Clash clash : List.of(new Clash(L_P, "author-openai"), new Clash(L_S, "verifier-openai"),
                new Clash(L_P, "verifier-anthropic"), new Clash(L_S, "author-anthropic"))) {
            var verdict = validate(List.of(session(call(clash.role(), L_PACKET_1, L_SCORING, L_PARSED), clash.sessionId())));
            assertThat(verdict.violations()).as(clash.toString()).containsExactly(L_AUTHORING_SESSION);
        }
        var twice = validate(List.of(session(call(L_P, L_PACKET_1, L_SCORING, L_PARSED), "author-openai"),
                session(call(L_P, L_PACKET_2, L_SCORING, L_PARSED), "author-openai")));
        assertThat(count(twice.violations(), L_AUTHORING_SESSION)).isEqualTo(2);
        var near = validate(List.of(session(call(L_P, L_PACKET_1, L_SCORING, L_PARSED), "AUTHOR-OPENAI"),
                session(call(L_S, L_PACKET_1, L_SCORING, L_PARSED), "verifier-openai ")));
        assertThat(near.violations()).isEmpty();
    }
    // TESTS 9
    @Test void declaredScorerModelMustEqualTheBarsModelPerRole() throws Exception {
        var run = write(List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED)));
        Path file = run.file();
        PilotBars bars = run.bars();
        var prompts = run.prompts();
        String barsHash = bars.sha256();
        PilotFamilies otherP = families(temp.resolve("other-p"), "other", L_TEST_SECONDARY);
        assertThatThrownBy(() -> PilotInvocationLog.validate(file, bars, otherP, prompts, barsHash, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class)
                .hasMessage("Declared scorer model differs from bars: P");
        PilotFamilies otherS = families(temp.resolve("other-s"), L_TEST_PRIMARY, "other");
        assertThatThrownBy(() -> PilotInvocationLog.validate(file, bars, otherS, prompts, barsHash, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class)
                .hasMessage("Declared scorer model differs from bars: S");
    }
    // TESTS 10
    @Test void barsWithoutScorerFamiliesAreRefused() throws Exception {
        var run = write(List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED)));
        Path directory = temp.resolve("plain-bars");
        Files.createDirectories(directory);
        PilotBars plain = PilotTestKeys.bars(directory);
        assertThat(plain.scorerFamilies()).isNull();
        Path file = run.file();
        PilotFamilies families = run.families();
        var prompts = run.prompts();
        String barsHash = plain.sha256();
        assertThatThrownBy(() -> PilotInvocationLog.validate(file, plain, families, prompts, barsHash, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage("Family bars required");
    }
    // TESTS 11 and A9.
    @Test void nullAndMalformedInputsAreRefusedBeforeReading() throws Exception {
        var run = write(List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED)));
        Path file = run.file();
        PilotBars bars = run.bars();
        PilotFamilies families = run.families();
        var prompts = run.prompts();
        String barsHash = bars.sha256();
        assertThatThrownBy(() -> PilotInvocationLog.validate(file, bars, null, prompts, barsHash, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INPUTS_REQUIRED);
        assertThatThrownBy(() -> PilotInvocationLog.validate(file, bars, families, prompts, barsHash, null))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INPUTS_REQUIRED);
        assertThatThrownBy(() -> PilotInvocationLog.validate(file, bars, families, null, barsHash, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INPUTS_REQUIRED);
        assertThatThrownBy(() -> PilotInvocationLog.validate(null, bars, families, prompts, barsHash, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INPUTS_REQUIRED);
        assertThatThrownBy(() -> PilotInvocationLog.validate(file, null, families, prompts, barsHash, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INPUTS_REQUIRED);
        assertThatThrownBy(() -> PilotInvocationLog.validate(file, bars, families, prompts, null, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage(L_INPUTS_REQUIRED);
        for (String bad : List.of("not-hex", KEY_HASH.toUpperCase(java.util.Locale.ROOT), KEY_HASH.substring(1), "")) {
            assertThatThrownBy(() -> PilotInvocationLog.validate(file, bars, families, prompts, barsHash, bad))
                    .as(bad).isInstanceOf(PilotInvocationLog.InvalidPilotLog.class)
                    .hasMessage("Key file SHA-256 must be a 64-hex digest");
        }
        Path absent = temp.resolve("absent.jsonl");
        assertThat(absent).doesNotExist();
        assertThatThrownBy(() -> PilotInvocationLog.validate(absent, bars, families, prompts, barsHash, "not-hex"))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class)
                .hasMessage("Key file SHA-256 must be a 64-hex digest");
        Path directory = temp.resolve("plain-bars-unread");
        Files.createDirectories(directory);
        PilotBars plain = PilotTestKeys.bars(directory);
        assertThatThrownBy(() -> PilotInvocationLog.validate(absent, plain, families, prompts, barsHash, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage("Family bars required");
        PilotFamilies otherP = families(temp.resolve("other-p-unread"), "other", L_TEST_SECONDARY);
        assertThatThrownBy(() -> PilotInvocationLog.validate(absent, bars, otherP, prompts, barsHash, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class)
                .hasMessage("Declared scorer model differs from bars: P");
        assertThatThrownBy(() -> PilotInvocationLog.validate(absent, bars, families, prompts, barsHash, KEY_HASH))
                .isInstanceOf(PilotInvocationLog.InvalidPilotLog.class).hasMessage("Cannot validate invocation log");
    }
    // TESTS 12: a reported model other than the declared scorer model stops both roles.
    @Test void reportedModelOtherThanDeclaredScorerStopsBothRoles() throws Exception {
        var run = write(List.of(call(L_P, L_PACKET_1, L_SCORING, L_PARSED)));
        assertThat(run.families().scorers().get(L_P).modelId()).isEqualTo(L_TEST_PRIMARY);
        var base = call(L_S, L_PACKET_1, L_SCORING, L_PARSED);
        var other = new PilotInvocationLog.Invocation(L_S, L_PACKET_1, SESSION_S, L_SCORING, base.requestedModel(),
                L_TEST_PRIMARY, L_AGENT_RESULT, DIGEST, OUTPUT, 1L, 1L, L_PARSED, 0, STAMP);
        var verdict = validate(List.of(other));
        assertThat(verdict.stoppedByRole()).containsEntry(L_P, L_MODEL_MISMATCH).containsEntry(L_S, L_MODEL_MISMATCH);
    }
    // A1: LogVerdict.scoredOutputSha256.
    @Test void scoredOutputDigestIsTheLastNonDryRunParsedLinePerRoleAndPacket() throws Exception {
        var retried = validate(List.of(output(call(L_P, L_PACKET_1, L_SCORING, L_WHOLE_OUTPUT_UNPARSEABLE), OUTPUT_A),
                output(call(L_P, L_PACKET_1, L_RETRY, L_PARSED), OUTPUT_B),
                output(call(L_S, L_PACKET_2, L_SCORING, L_PARSED), OUTPUT_C)));
        assertThat(retried.valid()).isTrue();
        assertThat(retried.scoredOutputSha256()).containsExactlyInAnyOrderEntriesOf(Map.of(
                new PilotInvocationLog.RolePacket(L_P, L_PACKET_1), OUTPUT_B,
                new PilotInvocationLog.RolePacket(L_S, L_PACKET_2), OUTPUT_C));
        var twoParsed = validate(List.of(output(call(L_P, L_PACKET_1, L_SCORING, L_PARSED), OUTPUT_A),
                output(call(L_P, L_PACKET_1, L_RETRY, L_PARSED), OUTPUT_B)));
        assertThat(twoParsed.violations()).contains(L_RETRY_NOT_AFTER_WHOLE_OUTPUT_FAILURE);
        assertThat(twoParsed.scoredOutputSha256())
                .containsExactlyEntriesOf(Map.of(new PilotInvocationLog.RolePacket(L_P, L_PACKET_1), OUTPUT_B));
        var dryRunLast = validate(List.of(output(call(L_P, L_PACKET_0, L_SCORING, L_PARSED), OUTPUT_A),
                output(call(L_P, L_PACKET_0, L_ISOLATION_DRY_RUN, L_PARSED), OUTPUT_B)));
        assertThat(dryRunLast.valid()).isTrue();
        assertThat(dryRunLast.scoredOutputSha256())
                .containsExactlyEntriesOf(Map.of(new PilotInvocationLog.RolePacket(L_P, L_PACKET_0), OUTPUT_A));
        for (String outcome : List.of(L_WHOLE_OUTPUT_UNPARSEABLE, L_REFUSAL, L_LIMIT_REACHED, L_ERROR))
            assertThat(validate(List.of(output(call(L_P, L_PACKET_1, L_SCORING, outcome), OUTPUT_A)))
                    .scoredOutputSha256()).as(outcome).isEmpty();
    }
}
