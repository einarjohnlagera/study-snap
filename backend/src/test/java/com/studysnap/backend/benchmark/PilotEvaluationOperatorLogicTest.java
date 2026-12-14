package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Synthetic Revision-4 data through the real assembler and scoring run. */
class PilotEvaluationOperatorLogicTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-14T00:00:00Z"), ZoneOffset.UTC);
    private static final List<String> PACKETS = List.of("pilot-01", "pilot-02", "pilot-03", "pilot-04", "pilot-05", "pilot-06");
    private static final int[] SIZES = {7, 7, 10, 24, 30, 48};
    private static final String BARS_SOURCE = "src/test/java/com/studysnap/backend/benchmark/pilot-bars-test-only.json";
    @TempDir Path temp;

    private static List<PlantedType> pool(boolean openai) {
        Map<PlantedType, Integer> counts = new EnumMap<>(PlantedType.class);
        counts.put(PlantedType.WRONG_KEY, openai ? 3 : 3);
        counts.put(PlantedType.EXPLANATION_CONTRADICTS_KEY, openai ? 2 : 1);
        counts.put(PlantedType.SECOND_DEFENSIBLE_ANSWER, openai ? 2 : 3);
        counts.put(PlantedType.MATERIAL_AMBIGUITY_MULTI, 1);
        counts.put(PlantedType.MATERIAL_AMBIGUITY_ZERO, 1);
        counts.put(PlantedType.SOURCE_CONTRADICTION, openai ? 2 : 1);
        counts.put(PlantedType.MINOR_WORDING, openai ? 2 : 1);
        counts.put(PlantedType.NUMERIC_INCONSISTENCY, 1);
        counts.put(PlantedType.WEAK_DISTRACTOR, 2);
        counts.put(PlantedType.UNHELPFUL_EXPLANATION, openai ? 1 : 2);
        counts.put(PlantedType.CLEAN, openai ? 45 : 48);
        List<PlantedType> result = new ArrayList<>();
        counts.forEach((type, count) -> { for (int i = 0; i < count; i++) result.add(type); });
        result.sort(java.util.Comparator.comparingInt(Enum::ordinal));
        return result;
    }
    private static void writeJson(Path path, ObjectNode node) throws Exception {
        Files.writeString(path, node.toString());
        Files.writeString(IntegritySupport.detached(path), FreezeRecord.sha256(path));
    }
    private static final class Rig {
        final Path root, run, barsFile, mappingFile, report, packets, keyFile, templateP, templateS, ratings;
        final PilotBars bars;
        final PilotKey key;
        final String sealSha;
        final Map<String, String> check;
        final String variant;
        private int capture;
        Rig(Path root) throws Exception { this(root, "normal"); }
        Rig(Path root, String variant) throws Exception {
            this.variant = variant;
            this.root = root;
            Files.createDirectories(root);
            Path fixtures = Files.createDirectory(root.resolve("fixtures"));
            Path labels = root.resolve("labels.jsonl");
            List<String> labelsRows = new ArrayList<>();
            List<PlantedType> open = pool(true), other = pool(false);
            int a = 0, b = 0, serial = 0;
            boolean rootSet = false;
            for (int n = 0; n < SIZES.length; n++) {
                String packetId = PACKETS.get(n);
                boolean openai = n == 0 || n == 1 || n == 5;
                ObjectNode fixture = IntegritySupport.JSON.createObjectNode();
                fixture.put("packetId", packetId);
                fixture.putArray("sourceNoteTexts").add("Synthetic source " + packetId + ". " + ClassAScoreSchemaV2Test.QUOTE);
                ArrayNode questions = fixture.putArray("questions");
                for (int i = 0; i < SIZES[n]; i++) {
                    PlantedType type = openai ? open.get(a++) : other.get(b++);
                    boolean input = openai && type == PlantedType.WRONG_KEY && !rootSet;
                    if (input) rootSet = true;
                    ObjectNode question = ClassAScoreSchemaV2Test.packet("MCQ").question().deepCopy();
                    question.put("question", "Synthetic question " + (++serial));
                    question.putArray("choices").add("A").add("B");
                    question.put("correctIndex", 0).put("explanation", "Synthetic explanation " + serial);
                    ObjectNode item = questions.addObject();
                    item.set("question", question);
                    item.putObject("planted").put("plantedType", type.name())
                            .put("authoringFamily", openai ? "OPENAI" : "ANTHROPIC")
                            .put("rootCauseInput", input);
                }
                Path fixtureFile = fixtures.resolve(packetId + ".json");
                Files.writeString(fixtureFile, fixture.toString());
                String sha = FreezeRecord.sha256(fixtureFile);
                for (int i = 0; i < SIZES[n]; i++) labelsRows.add(IntegritySupport.JSON.createObjectNode()
                        .put("packetId", packetId).put("index", i)
                        .put("verifier", openai ? "ANTHROPIC" : "OPENAI")
                        .put("fixtureSha256", sha).put("verdict", "LABEL_CONFIRMED").put("code", "NONE").toString());
            }
            Files.writeString(labels, String.join("\n", labelsRows) + "\n");
            Path frozen = Files.createDirectory(root.resolve("frozen"));
            barsFile = frozen.resolve("bars.json");
            ObjectNode barsNode = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(Path.of(BARS_SOURCE)));
            barsNode.putObject("scorerFamilies").put("P", "OPENAI").put("S", "ANTHROPIC");
            for (String role : List.of("P", "S"))
                ((ObjectNode) barsNode.path("limits").path(role)).put("isolationDryRunPacketId", "pilot-01");
            writeJson(barsFile, barsNode);
            bars = PilotBars.load(barsFile);
            mappingFile = frozen.resolve("mapping.json");
            Files.copy(Path.of(ClassAScoreSchemaV2Test.MAPPING_FILE), mappingFile);
            Files.writeString(IntegritySupport.detached(mappingFile), FreezeRecord.sha256(mappingFile));
            templateP = frozen.resolve("template-p.txt"); templateS = frozen.resolve("template-s.txt");
            Files.writeString(templateP, "Review the packet.\n{{PACKET_JSONL}}\nReturn JSONL.\n");
            Files.writeString(templateS, "Review the packet.\n{{PACKET_JSONL}}\nReturn JSONL.\n");
            Path families = PilotFamiliesTest.write(root, PilotFamiliesTest.valid(
                    bars.limits("P").model(), bars.limits("S").model()));
            packets = root.resolve("packets");
            report = root.resolve("report.json");
            PilotFixtureAssembly.Assembled assembled = PilotFixtureAssembly.assembleWithFamilies(fixtures,
                    labels, packets, root.resolve("sealed"), 7L, report, families);
            keyFile = assembled.sealed();
            key = PilotKey.load(keyFile);
            key.requireRevision4Composition();
            run = root.resolve("scoring-run");
            Map<String, String> start = new HashMap<>();
            start.put("mode", "start"); start.put("run", run.toString());
            start.put("sealedKeyPath", keyFile.toString()); start.put("report", report.toString());
            start.put("bars", barsFile.toString()); start.put("mapping", mappingFile.toString());
            start.put("packets", packets.toString()); start.put("templateP", templateP.toString());
            start.put("templateS", templateS.toString());
            start.put("templatePSha256", FreezeRecord.sha256(templateP));
            start.put("templateSSha256", FreezeRecord.sha256(templateS));
            score(start);
            for (String role : List.of("P", "S")) for (String packet : PACKETS)
                score(Map.of("mode", "render", "run", run.toString(), "role", role, "packet", packet));
            Path captures = Files.createDirectory(root.resolve("captures"));
            for (String role : List.of("P", "S")) {
                record(captures, role, "pilot-01", "ISOLATION_DRY_RUN", "COMPLETED", "{}\n".getBytes(StandardCharsets.UTF_8));
                for (String packet : PACKETS) {
                    if (variant.equals("incomplete") && role.equals("S") && packet.equals("pilot-06")) {
                        record(captures, role, packet, "SCORING", "ERROR", null);
                        continue;
                    }
                    if (role.equals("P") && packet.equals("pilot-01")) {
                        record(captures, role, packet, "SCORING", "COMPLETED", new byte[]{(byte) 0xc3, 0x28});
                        record(captures, role, packet, "RETRY", "COMPLETED", output(role, packet));
                    } else record(captures, role, packet, "SCORING", "COMPLETED", output(role, packet));
                }
            }
            try { score(Map.of("mode", "ingest", "run", run.toString())); }
            catch (PilotScoringOperator.InvalidPilotScoring exception) {
                if (variant.equals("clean")) assertThat(exception.getMessage()).startsWith("Rationale sample refused:");
                else if (variant.equals("unloadable")) assertThat(exception.getMessage()).startsWith("Scores refused by the loader:");
                else throw exception;
            }
            score(Map.of("mode", "seal", "run", run.toString()));
            sealSha = FreezeRecord.sha256(run.resolve("scoring-seal.json"));
            ratings = root.resolve("ratings.json");
            ObjectNode sheet = IntegritySupport.JSON.createObjectNode();
            sheet.putObject("usageMeter").putNull("before");
            ((ObjectNode) sheet.path("usageMeter")).putNull("after").put("unit", "USD");
            ArrayNode full = sheet.putArray("fullReviews");
            for (String packet : List.of("pilot-01", "pilot-04", "pilot-05"))
                full.addObject().put("packetId", packet).put("questions", key.packetSizes().get(packet)).put("minutes", 5.0);
            sheet.putArray("flaggedOnlyReviews");
            ArrayNode ratingRows = sheet.putArray("rationaleRatings");
            if (Files.exists(run.resolve("rationale-sample.jsonl"))) {
                for (String line : Files.readAllLines(run.resolve("rationale-sample.jsonl"))) {
                    JsonNode sample = IntegritySupport.JSON.readTree(line);
                    ratingRows.addObject().put("itemId", sample.path("itemId").asText())
                            .put("scorerRole", sample.path("scorerRole").asText()).put("adequate", true);
                }
                Files.writeString(ratings, sheet.toString());
            }
            check = new HashMap<>();
            check.put("mode", "check"); check.put("run", run.toString()); check.put("sealSha256", sealSha);
            check.put("barsSha256", bars.sha256()); check.put("mappingSha256", FreezeRecord.sha256(mappingFile));
            if (Files.exists(ratings)) check.put("ratings", ratings.toString());
        }
        private void score(Map<String, String> properties) {
            PilotScoringOperator.run(properties, new PrintStream(new ByteArrayOutputStream()), CLOCK);
        }
        private byte[] output(String role, String packet) {
            StringBuilder body = new StringBuilder();
            boolean wrongRole = false;
            for (PilotKey.Row row : key.rows()) if (row.packetId().equals(packet)) {
                ObjectNode score = variant.equals("clean") ? ClassAScoreSchemaV2Test.scorer(row.id(), role)
                        : PilotTestKeys.score(row, role);
                if (variant.equals("unloadable") && role.equals("S") && !wrongRole) {
                    score.put("scorerRole", "P");
                    wrongRole = true;
                }
                if (variant.equals("fake_canary") && role.equals("S") && packet.equals("pilot-06") && !wrongRole) {
                    score.put("invocationId", "CANARY-ABCDEFGHIJKLMNOP");
                    wrongRole = true;
                }
                body.append(score).append('\n');
            }
            if (variant.equals("duplicate") && role.equals("S") && packet.equals("pilot-06"))
                body.append(body.toString().lines().findFirst().orElseThrow()).append('\n');
            if (variant.equals("stray") && role.equals("S") && packet.equals("pilot-06"))
                body.append(ClassAScoreSchemaV2Test.scorer("not-in-packet", role)).append('\n');
            return body.toString().getBytes(StandardCharsets.UTF_8);
        }
        private void record(Path captures, String role, String packet, String attempt, String outcome, byte[] bytes) throws Exception {
            Path file = null;
            if (bytes != null) {
                file = captures.resolve("capture-" + (++capture) + ".txt");
                Files.write(file, bytes);
            }
            Map<String, String> props = new HashMap<>();
            props.put("mode", "record"); props.put("run", run.toString()); props.put("role", role);
            props.put("packet", packet); props.put("attempt", attempt); props.put("outcome", outcome);
            if (file != null) props.put("output", file.toString());
            props.put("sessionId", role + "-session");
            props.put("requestedModel", bars.limits(role).model());
            props.put("reportedModel", bars.limits(role).model());
            props.put("reportedModelSource", role.equals("P") ? "CODEX_JSON" : "AGENT_RESULT");
            props.put("inputTokens", "100"); props.put("outputTokens", "20");
            props.put("startedAt", "2026-12-14T01:00:00Z");
            score(props);
        }
    }
    private Rig rig(String name) throws Exception { return new Rig(temp.resolve(name)); }
    private static String check(Rig rig, Map<String, String> properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        AtomicInteger calls = new AtomicInteger();
        assertThat(PilotEvaluationOperator.run(properties, new PrintStream(bytes), CLOCK,
                ignored -> { calls.incrementAndGet(); throw new AssertionError("Key opened"); }))
                .isEqualTo(PilotEvaluationOperator.Outcome.CHECKED);
        assertThat(calls).hasValue(0);
        assertThat(Files.exists(rig.run.resolveSibling(rig.run.getFileName() + ".evaluation"))).isFalse();
        return bytes.toString(StandardCharsets.UTF_8);
    }
    @Test void aRealPipelineRunChecksWithoutOpeningTheKey() throws Exception {
        Rig rig = rig("positive");
        String output = check(rig, rig.check);
        assertThat(output).contains("status READY coverage COMPLETE ratings " + FreezeRecord.sha256(rig.ratings));
        assertThat(output).doesNotContain(rig.key.canary(), rig.keyFile.toString());
        for (PilotKey.Row row : rig.key.rows()) assertThat(output).doesNotContain(row.id());
        for (String type : PilotLeakCheck.plantOnlyTypeNames()) assertThat(output).doesNotContain(type);
    }
    @Test void preflightPrintsBothDigestsAndRefusesLaxBars() throws Exception {
        Rig rig = rig("preflight");
        Map<String, String> props = Map.of("mode", "preflight", "bars", rig.barsFile.toString(),
                "mapping", rig.mappingFile.toString());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertThat(PilotEvaluationOperator.run(props, new PrintStream(bytes), CLOCK, ignored -> { throw new AssertionError(); }))
                .isEqualTo(PilotEvaluationOperator.Outcome.CHECKED);
        assertThat(bytes.toString()).contains(rig.bars.sha256(), FreezeRecord.sha256(rig.mappingFile));
        ObjectNode changed = node(rig.barsFile);
        ((ObjectNode) changed.path("bars")).put("minCriticalRecallCount", 18);
        writeJson(rig.barsFile, changed);
        assertThatThrownBy(() -> PilotEvaluationOperator.run(props, new PrintStream(new ByteArrayOutputStream()),
                CLOCK, ignored -> { throw new AssertionError(); }))
                .isInstanceOf(PilotEvaluationOperator.InvalidPilotEvaluation.class)
                .hasMessage("Bars differ from Revision 4: minCriticalRecallCount");
    }
    @Test void everyPreKeyCorruptionRefusesWithTheKeyNeverRead() throws Exception {
        record Row(String name, Consumer<Rig> corrupt, String message) {}
        List<Row> rows = List.of(
                new Row("unknown mode", r -> r.check.put("mode", "evaluate"), "Unknown pilot evaluation mode"),
                new Row("seal digest missing", r -> r.check.remove("sealSha256"), "Missing pilot evaluation property: sealSha256"),
                new Row("run property missing", r -> r.check.remove("run"), "Missing pilot evaluation property: run"),
                new Row("malformed digest", r -> r.check.put("barsSha256", "ABC"),
                        "Pilot evaluation digest must be 64 lowercase hex: barsSha256"),
                new Row("ratings in repository", r -> r.check.put("ratings", Path.of(ClassAScoreSchemaV2Test.MAPPING_FILE)
                        .toAbsolutePath().normalize().toString()), "Pilot evaluation path must be outside the repository: ratings"),
                new Row("relative ratings", r -> r.check.put("ratings", "relative.json"),
                        "Pilot evaluation path must be absolute and normalized: ratings"),
                new Row("wrong bars digest", r -> r.check.put("barsSha256", "0".repeat(64)),
                        "Frozen digest differs from the run record: bars"),
                new Row("wrong mapping digest", r -> r.check.put("mappingSha256", "0".repeat(64)),
                        "Frozen digest differs from the run record: mapping"),
                new Row("run record changed", r -> mutate(r.run.resolve("scoring-run.json")), "Run record missing or changed"),
                new Row("seal removed", r -> remove(r.run.resolve("scoring-seal.json")), "Run is not sealed"),
                new Row("seal sidecar changed", r -> mutate(IntegritySupport.detached(r.run.resolve("scoring-seal.json"))),
                        "Seal digest mismatch"),
                new Row("seal shape", PilotEvaluationOperatorLogicTest::editSealShape,
                        "Seal record invalid: files"),
                new Row("seal malformed JSON", PilotEvaluationOperatorLogicTest::invalidateSealJson,
                        "Seal record invalid: root"),
                new Row("seal packet shape", r -> editSeal(r, seal -> seal.put("packets", "bad")),
                        "Seal record invalid: packets"),
                new Row("seal run hash shape", r -> editSeal(r, seal -> seal.put("runRecordSha256", "bad")),
                        "Seal record invalid: runRecordSha256"),
                new Row("seal log binding", PilotEvaluationOperatorLogicTest::editSealLog,
                        "Seal does not bind the log"),
                new Row("seal run binding", r -> editSeal(r, seal -> seal.put("runRecordSha256", "0".repeat(64))),
                        "Seal does not bind the run record"),
                new Row("seal packet list", PilotEvaluationOperatorLogicTest::editSealPacket,
                        "Sealed packet list differs from the run record"),
                new Row("recorded seal changed", r -> r.check.put("sealSha256", "0".repeat(64)),
                        "Seal differs from the recorded seal digest"),
                new Row("unlisted file", r -> write(r.run.resolve("extra.txt"), "extra"),
                        "Run directory holds an unsealed file: extra.txt"),
                new Row("sample sidecar changed", r -> mutate(IntegritySupport.detached(r.run.resolve("rationale-sample.jsonl"))),
                        "Sealed file missing or changed: rationale-sample.jsonl.sha256"),
                new Row("packet changed", r -> mutate(r.packets.resolve("pilot-01.jsonl")),
                        "Packet digest differs from assembly report: pilot-01"),
                new Row("packet directory extra", r -> write(r.packets.resolve("pilot-07.jsonl"), "{}"),
                        "Packet directory must hold exactly the six pilot packets"),
                new Row("report sidecar missing", r -> remove(IntegritySupport.detached(r.report)),
                        "Pinned input changed since start: report"),
                new Row("bars changed", r -> mutate(r.barsFile), "Pinned input changed since start: bars"),
                new Row("mapping changed", r -> mutate(r.mappingFile), "Pinned input changed since start: mapping"),
                new Row("template changed", r -> mutate(r.templateP), "Pinned input changed since start: templateP"),
                new Row("template S changed", r -> mutate(r.templateS), "Pinned input changed since start: templateS"),
                new Row("report changed", r -> mutate(r.report), "Pinned input changed since start: report"),
                new Row("key sidecar changed", r -> mutate(IntegritySupport.detached(r.keyFile)),
                        "Sealed key digest differs from the run record"),
                new Row("key removed", r -> remove(r.keyFile), "Sealed key file missing"),
                new Row("key sidecar missing", r -> remove(IntegritySupport.detached(r.keyFile)),
                        "Sealed key digest differs from the run record"),
                new Row("raw output removed", r -> remove(r.run.resolve("raw/" +
                                FreezeRecord.sha256(new byte[]{(byte) 0xc3, 0x28}) + ".out")),
                        "Sealed file missing or changed: raw/" +
                                FreezeRecord.sha256(new byte[]{(byte) 0xc3, 0x28}) + ".out"),
                new Row("logged raw missing after reseal", PilotEvaluationOperatorLogicTest::removeLoggedRaw,
                        "Logged output missing from the seal: seq 2"),
                new Row("replacement differs", PilotEvaluationOperatorLogicTest::editReplacement,
                        "Replaced copy differs from its raw output: " +
                                FreezeRecord.sha256(new byte[]{(byte) 0xc3, 0x28})),
                new Row("replacement has no raw partner", r -> editSealed(r,
                        r.run.resolve("raw/" + "0".repeat(64) + ".replaced.txt"), "replacement\n"),
                        "Replaced copy differs from its raw output: " + "0".repeat(64)),
                new Row("scored output undecodable", PilotEvaluationOperatorLogicTest::bindUndecodableAsScored,
                        "Scored output is not decodable: S pilot-06"),
                new Row("ratings shape", r -> write(r.ratings, "{}"), "Cannot load owner ratings"),
                new Row("ratings digest changed", r -> r.check.put("ratingsSha256", "0".repeat(64)),
                        "Owner ratings differ from the recorded digest"),
                new Row("rating pair changed", PilotEvaluationOperatorLogicTest::editRatingPair,
                        "Owner ratings differ from the rationale sample"),
                new Row("duplicate rating", PilotEvaluationOperatorLogicTest::duplicateRating,
                        "Owner ratings differ from the rationale sample"),
                new Row("missing review size", PilotEvaluationOperatorLogicTest::missingReview,
                        "Owner timing sheet invalid: Missing required full review sizes"),
                new Row("ratings in run", r -> r.check.put("ratings", r.run.resolve("ratings.json").toString()),
                        "Pilot evaluation path must be separate from the sealed, run and packet directories: ratings"),
                new Row("ratings in sealed directory", r -> r.check.put("ratings", r.keyFile.getParent().resolve("ratings.json").toString()),
                        "Pilot evaluation path must be separate from the sealed, run and packet directories: ratings"),
                new Row("ratings is key file", r -> r.check.put("ratings", r.keyFile.toString()),
                        "Pilot evaluation path must be separate from the sealed, run and packet directories: ratings"),
                new Row("evaluation overlaps packets", PilotEvaluationOperatorLogicTest::overlapEvaluation,
                        "Pilot evaluation path must be separate from the sealed, run and packet directories: evaluation"),
                new Row("run symlink", r -> symlink(r.run.resolve("link"), r.root.resolve("captures")),
                        "Run directory holds a non-regular file: link"),
                new Row("sealed score changed", r -> editSealed(r, r.run.resolve("scores/P.jsonl"), "{}\n"),
                        "Sealed scores differ from a re-derivation: P"),
                new Row("human scores nonempty", r -> editSealed(r, r.run.resolve("scores/H.jsonl"), "{}\n"),
                        "Sealed scores differ from a re-derivation: H"),
                new Row("sealed sample changed", r -> editSealed(r, r.run.resolve("rationale-sample.jsonl"), "{}\n"),
                        "Sealed rationale sample differs from a re-derivation"),
                new Row("sealed sample absent", PilotEvaluationOperatorLogicTest::removeSample,
                        "Sealed rationale sample differs from a re-derivation"),
                new Row("sealed without ingest", PilotEvaluationOperatorLogicTest::removeIngest,
                        "Run was sealed without ingest"),
                new Row("unexpected prompt name", r -> editSealed(r, r.run.resolve("prompts/extra.prompt.txt"), "x"),
                        "Prompt directory holds an unexpected file: extra.prompt.txt"),
                new Row("prompt record changed", r -> editSealed(r,
                        r.run.resolve("prompts/P-pilot-01.prompt.txt.record.json"), "{}\n"),
                        "Rendered prompt changed since render: P pilot-01"),
                new Row("prompt record missing", PilotEvaluationOperatorLogicTest::removePromptRecord,
                        "Prompt or its record missing: P pilot-01"),
                new Row("prompt body changed", r -> editSealed(r,
                        r.run.resolve("prompts/P-pilot-01.prompt.txt"), "spliced\n"),
                        "Rendered prompt changed since render: P pilot-01"),
                new Row("prompt and record rewritten", PilotEvaluationOperatorLogicTest::splicePromptAndRecord,
                        "Rendered prompt changed since render: P pilot-01"),
                new Row("declared model differs", PilotEvaluationOperatorLogicTest::editBarModel,
                        "Invocation log refused: Declared scorer model differs from bars: P"),
                new Row("families changed", PilotEvaluationOperatorLogicTest::editFamilies,
                        "Sealed families differ from the run record"),
                new Row("families invalid", PilotEvaluationOperatorLogicTest::invalidateFamilies,
                        "Cannot load sealed families"),
                new Row("mapping invalid", PilotEvaluationOperatorLogicTest::invalidateMapping,
                        "Cannot load evidence mapping"),
                new Row("report family changed", PilotEvaluationOperatorLogicTest::editReportFamily,
                        "Assembly report differs from the run record: familiesSha256"),
                new Row("report packets changed", PilotEvaluationOperatorLogicTest::editReportPackets,
                        "Assembly report differs from the run record: packetSha256"),
                new Row("OD16 mapping", PilotEvaluationOperatorLogicTest::editOd16Mapping,
                        "Evidence mapping makes an OD-16 flag critical: OTHER"),
                new Row("wrong class", PilotEvaluationOperatorLogicTest::editClass,
                        "Sealed artifact class differs: scores/P.jsonl"),
                new Row("noncritical total", r -> editBars(r, "noncriticalTotal", 11),
                        "Bars composition differs from Revision 4: noncriticalTotal"),
                new Row("family bars absent", PilotEvaluationOperatorLogicTest::removeScorerFamilies,
                        "Family bars required"),
                new Row("cross fraction denominator", r -> editBarsFraction(r, 0.901),
                        "Cross-family fraction is not exact within 100"),
                new Row("cross fraction threshold", r -> editBarsFraction(r, 0.8),
                        "Bars differ from Revision 4: minCrossFamilyRecallFraction"),
                new Row("rated rationale threshold", r -> editBars(r, "ratedRationales", 9),
                        "Bars differ from Revision 4: ratedRationales"),
                new Row("noncritical threshold high", r -> editBars(r, "minNoncriticalFlaggedCount", 11),
                        "Bars differ from Revision 4: minNoncriticalFlaggedCount"),
                new Row("critical threshold", r -> editBars(r, "minCriticalRecallCount", 18),
                        "Bars differ from Revision 4: minCriticalRecallCount"),
                new Row("material threshold", r -> editBars(r, "minMaterialAmbiguityMaterialCount", 2),
                        "Bars differ from Revision 4: minMaterialAmbiguityMaterialCount"),
                new Row("minor threshold", r -> editBars(r, "minMinorWordingCount", 1),
                        "Bars differ from Revision 4: minMinorWordingCount"),
                new Row("noncritical threshold", r -> editBars(r, "minNoncriticalFlaggedCount", 9),
                        "Cannot load pilot bars"),
                new Row("clean threshold", r -> editBars(r, "maxCleanControlCriticalCount", 3),
                        "Bars differ from Revision 4: maxCleanControlCriticalCount"),
                new Row("clean reference", r -> editBars(r, "cleanQualityFailReference", 8),
                        "Bars differ from Revision 4: cleanQualityFailReference"),
                new Row("adequate threshold", r -> editBars(r, "minAdequateRationales", 7),
                        "Bars differ from Revision 4: minAdequateRationales"));
        for (Row row : rows) {
            Rig rig = rig("row-" + rows.indexOf(row));
            row.corrupt.accept(rig);
            AtomicInteger calls = new AtomicInteger();
            Path output = rig.run.resolveSibling(rig.run.getFileName() + ".evaluation");
            PrintStream sink = new PrintStream(new ByteArrayOutputStream());
            boolean keyPresent = Files.exists(rig.keyFile);
            if (keyPresent) Files.setPosixFilePermissions(rig.keyFile, PosixFilePermissions.fromString("---------"));
            try {
                assertThatThrownBy(() -> PilotEvaluationOperator.run(rig.check, sink, CLOCK,
                        ignored -> { calls.incrementAndGet(); throw new AssertionError("Key opened"); }))
                        .isInstanceOf(PilotEvaluationOperator.InvalidPilotEvaluation.class)
                        .hasMessage(row.message);
                assertThat(calls).hasValue(0);
                assertThat(Files.exists(output)).isFalse();
            } finally {
                if (keyPresent) Files.setPosixFilePermissions(rig.keyFile, PosixFilePermissions.fromString("rw-------"));
            }
        }
    }
    @Test void malformedLogAndModelMismatchAreInvalidWithoutOpeningTheKey() throws Exception {
        Rig malformed = rig("malformed-log");
        Path log = malformed.run.resolve("invocations.jsonl");
        List<String> lines = new ArrayList<>(Files.readAllLines(log));
        lines.set(lines.size() - 1, "not-json");
        Files.writeString(log, String.join("\n", lines) + "\n");
        reseal(malformed);
        assertThat(check(malformed, malformed.check)).contains("status INVALID", "INVALID_LINE");

        Rig mismatch = rig("model-mismatch");
        Path otherLog = mismatch.run.resolve("invocations.jsonl");
        lines = new ArrayList<>(Files.readAllLines(otherLog));
        ObjectNode last = (ObjectNode) IntegritySupport.JSON.readTree(lines.getLast());
        last.put("reportedModel", "different-model");
        lines.set(lines.size() - 1, last.toString());
        Files.writeString(otherLog, String.join("\n", lines) + "\n");
        reseal(mismatch);
        assertThat(check(mismatch, mismatch.check)).contains("status INVALID", "MODEL_MISMATCH");
    }
    @Test void ratingsAreComparedAsASet() throws Exception {
        Rig rig = rig("ratings-reordered");
        ObjectNode sheet = node(rig.ratings);
        ArrayNode ratings = (ArrayNode) sheet.path("rationaleRatings");
        JsonNode first = ratings.remove(0);
        ratings.add(first);
        write(rig.ratings, sheet.toString());
        assertThat(check(rig, rig.check)).contains("status READY coverage COMPLETE");
    }
    @Test void terminalAndIncompleteCheckStatusesNeverOpenTheKey() throws Exception {
        Rig noSample = new Rig(temp.resolve("no-sample"), "clean");
        assertThat(check(noSample, noSample.check)).contains("status NO_RATIONALE_SAMPLE");
        Rig unloadable = new Rig(temp.resolve("unloadable"), "unloadable");
        assertThat(check(unloadable, unloadable.check)).contains("status SCORES_UNLOADABLE");
        Rig incomplete = new Rig(temp.resolve("incomplete"), "incomplete");
        assertThat(check(incomplete, incomplete.check)).contains("status READY coverage INCOMPLETE");
    }
    @Test void ingestIntegrityFailuresRefuseInsteadOfBecomingTerminalStatuses() {
        for (String message : List.of("Raw output missing or differs from the log: seq 2",
                "Re-parse differs from the logged outcome: seq 2", "Invalid attempt kind",
                "Invalid scorer role", "Unknown pilot packet: pilot-07")) {
            assertThatThrownBy(() -> PilotEvaluationOperator.classifyIngestRefusal(message))
                    .isInstanceOf(PilotEvaluationOperator.InvalidPilotEvaluation.class)
                    .hasMessage("Scores cannot be re-derived: " + message);
        }
        assertThat(PilotEvaluationOperator.classifyIngestRefusal(PilotScoringOperator.SCORER_OUTPUT_REFUSED + "bad"))
                .isEqualTo("SCORES_UNLOADABLE");
        assertThat(PilotEvaluationOperator.classifyIngestRefusal(PilotScoringOperator.LOADER_REFUSED + "bad"))
                .isEqualTo("SCORES_UNLOADABLE");
        assertThat(PilotEvaluationOperator.classifyIngestRefusal(PilotScoringOperator.SAMPLE_REFUSED + "bad"))
                .isEqualTo("NO_RATIONALE_SAMPLE");
    }
    @Test void loaderRefusalStillComparesStagedScoresFirst() throws Exception {
        Rig rig = new Rig(temp.resolve("loader-score-mismatch"), "unloadable");
        editSealed(rig, rig.run.resolve("scores/P.jsonl"), "{}\n");
        assertThatThrownBy(() -> check(rig, rig.check))
                .isInstanceOf(PilotEvaluationOperator.InvalidPilotEvaluation.class)
                .hasMessage("Sealed scores differ from a re-derivation: P");
    }
    @Test void hiddenFinderFileIsValidButParentTraversalIsNot() throws Exception {
        Rig finder = rig("finder-file");
        editSealed(finder, finder.run.resolve(".DS_Store"), "finder\n");
        assertThat(check(finder, finder.check)).contains("status READY");
        editSealed(finder, finder.run.resolve("prompts/.DS_Store"), "finder\n");
        assertThat(check(finder, finder.check)).contains("status READY");
        Rig traversal = rig("parent-traversal");
        editSeal(traversal, seal -> ((ObjectNode) seal.path("files").path(0)).put("path", "../x"));
        assertThatThrownBy(() -> check(traversal, traversal.check))
                .isInstanceOf(PilotEvaluationOperator.InvalidPilotEvaluation.class)
                .hasMessage("Seal record invalid: files");
    }
    @Test void duplicateParsedRowRaisesStrayFlag() throws Exception {
        Rig rig = new Rig(temp.resolve("duplicate-row"), "duplicate");
        assertThat(PilotEvaluationOperator.prepare(rig.check).flags()).contains("STRAY_ROWS:S");
    }
    @Test void sealedSampleWithTooFewCandidatesRefuses() throws Exception {
        Rig rig = new Rig(temp.resolve("too-few-candidates"), "clean");
        editSealed(rig, rig.run.resolve("rationale-sample.jsonl"), "{}\n");
        assertThatThrownBy(() -> check(rig, rig.check))
                .isInstanceOf(PilotEvaluationOperator.InvalidPilotEvaluation.class)
                .hasMessage("Sealed rationale sample differs from a re-derivation");
    }


    @Test void preKeyFlagsAreDerivedFromTheRealScoringRun() throws Exception {
        Rig fakeCanary = new Rig(temp.resolve("fake-canary"), "fake_canary");
        assertThat(PilotEvaluationOperator.prepare(fakeCanary.check).flags()).contains("LOG_LEAK_HITS");
        String checkText = check(fakeCanary, fakeCanary.check);
        assertThat(checkText).doesNotContain("CANARY-ABCDEFGHIJKLMNOP", "LOG_LEAK_HITS");
        Rig stray = new Rig(temp.resolve("stray"), "stray");
        assertThat(PilotEvaluationOperator.prepare(stray.check).flags()).contains("STRAY_ROWS:S");
        Rig unscanned = rig("unscanned");
        Path copy = unscanned.run.resolve("raw/" + FreezeRecord.sha256(new byte[]{(byte) 0xc3, 0x28})
                + ".replaced.txt");
        Files.delete(copy);
        reseal(unscanned);
        assertThat(PilotEvaluationOperator.prepare(unscanned.check).flags()).contains("UNSCANNED_OUTPUT");
        Rig incomplete = new Rig(temp.resolve("incomplete-flags"), "incomplete");
        assertThat(PilotEvaluationOperator.prepare(incomplete.check).flags()).contains("INCOMPLETE_COVERAGE");
    }
    @Test void forgedLogHeaderKeyDigestIsInvalidAfterResealing() throws Exception {
        Rig rig = rig("forged-header");
        Path file = rig.run.resolve("invocations.jsonl");
        List<String> lines = new ArrayList<>(Files.readAllLines(file));
        ObjectNode header = (ObjectNode) IntegritySupport.JSON.readTree(lines.getFirst());
        header.put("keySha256", "0".repeat(64));
        lines.set(0, header.toString());
        for (int index = 1; index < lines.size(); index++) {
            ObjectNode line = (ObjectNode) IntegritySupport.JSON.readTree(lines.get(index));
            line.put("prevSha256", FreezeRecord.sha256(lines.get(index - 1).getBytes(StandardCharsets.UTF_8)));
            lines.set(index, line.toString());
        }
        Files.writeString(file, String.join("\n", lines) + "\n");
        reseal(rig);
        assertThat(check(rig, rig.check)).contains("status INVALID", "KEY_HASH_MISMATCH");
    }
    @Test void operatorSourceHasNoDirectKeyOpen() throws Exception {
        String source = Files.readString(Path.of("src/test/java/com/studysnap/backend/benchmark/PilotEvaluationOperator.java"));
        assertThat(source).doesNotContain("PilotKey.load(", "PilotKey::" + "load", "PilotLeakCheck.scan(",
                "PilotLeakCheck.scanAndPersist(");
    }

    private static void invalidateSealJson(Rig rig) { try {
        Path file = rig.run.resolve("scoring-seal.json");
        Files.writeString(file, "not-json");
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
        rig.check.put("sealSha256", FreezeRecord.sha256(file));
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void removeSample(Rig rig) {
        remove(rig.run.resolve("rationale-sample.jsonl"));
        remove(rig.run.resolve("rationale-sample.jsonl.sha256"));
        reseal(rig);
    }
    private static void removeScorerFamilies(Rig rig) { try {
        ObjectNode bars = node(rig.barsFile);
        bars.remove("scorerFamilies");
        save(rig.barsFile, bars);
        ObjectNode run = node(rig.run.resolve("scoring-run.json"));
        ((ObjectNode) run.path("bars")).put("sha256", FreezeRecord.sha256(rig.barsFile));
        save(rig.run.resolve("scoring-run.json"), run);
        rig.check.put("barsSha256", FreezeRecord.sha256(rig.barsFile));
        reseal(rig);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void removeLoggedRaw(Rig rig) {
        remove(rig.run.resolve("raw/" + FreezeRecord.sha256(new byte[]{(byte) 0xc3, 0x28}) + ".out"));
        reseal(rig);
    }
    private static void editReplacement(Rig rig) {
        editSealed(rig, rig.run.resolve("raw/" + FreezeRecord.sha256(new byte[]{(byte) 0xc3, 0x28}) + ".replaced.txt"), "different");
    }
    private static void bindUndecodableAsScored(Rig rig) { try {
        Path file = rig.run.resolve("invocations.jsonl");
        List<String> lines = new ArrayList<>(Files.readAllLines(file));
        ObjectNode last = (ObjectNode) IntegritySupport.JSON.readTree(lines.getLast());
        last.put("outputSha256", FreezeRecord.sha256(new byte[]{(byte) 0xc3, 0x28}));
        lines.set(lines.size() - 1, last.toString());
        Files.writeString(file, String.join("\n", lines) + "\n");
        reseal(rig);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void overlapEvaluation(Rig rig) {
        ObjectNode run = node(rig.run.resolve("scoring-run.json"));
        ((ObjectNode) run).put("packets", rig.run.resolveSibling(rig.run.getFileName() + ".evaluation").toString());
        save(rig.run.resolve("scoring-run.json"), run);
    }
    private static void removePromptRecord(Rig rig) {
        remove(rig.run.resolve("prompts/P-pilot-01.prompt.txt.record.json"));
        reseal(rig);
    }
    private static void invalidateFamilies(Rig rig) { try {
        Path file = rig.keyFile.getParent().resolve("pilot-families.json");
        ObjectNode node = node(file);
        ((ObjectNode) node.path("scorers").path("P")).put("family", "INVALID_FAMILY");
        save(file, node);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void invalidateMapping(Rig rig) { try {
        ObjectNode mapping = node(rig.mappingFile);
        mapping.remove("classACriticalTypes");
        save(rig.mappingFile, mapping);
        ObjectNode run = node(rig.run.resolve("scoring-run.json"));
        ((ObjectNode) run.path("mapping")).put("sha256", FreezeRecord.sha256(rig.mappingFile));
        save(rig.run.resolve("scoring-run.json"), run);
        rig.check.put("mappingSha256", FreezeRecord.sha256(rig.mappingFile));
        reseal(rig);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void editReportPackets(Rig rig) { try {
        ObjectNode report = node(rig.report);
        ((ObjectNode) report.path("packetSha256")).put("pilot-01", "0".repeat(64));
        save(rig.report, report);
        ObjectNode run = node(rig.run.resolve("scoring-run.json"));
        ((ObjectNode) run.path("report")).put("sha256", FreezeRecord.sha256(rig.report));
        save(rig.run.resolve("scoring-run.json"), run);
        reseal(rig);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void editBarsFraction(Rig rig, double value) { try {
        ObjectNode bars = node(rig.barsFile);
        ((ObjectNode) bars.path("bars")).put("minCrossFamilyRecallFraction", value);
        save(rig.barsFile, bars);
        ObjectNode run = node(rig.run.resolve("scoring-run.json"));
        ((ObjectNode) run.path("bars")).put("sha256", FreezeRecord.sha256(rig.barsFile));
        save(rig.run.resolve("scoring-run.json"), run);
        rig.check.put("barsSha256", FreezeRecord.sha256(rig.barsFile));
        reseal(rig);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void editRatingPair(Rig rig) {
        ObjectNode sheet = node(rig.ratings);
        ((ObjectNode) sheet.path("rationaleRatings").path(0)).put("itemId", "nonexistent");
        write(rig.ratings, sheet.toString());
    }
    private static void duplicateRating(Rig rig) {
        ObjectNode sheet = node(rig.ratings);
        ArrayNode rows = (ArrayNode) sheet.path("rationaleRatings");
        rows.add(rows.get(0).deepCopy());
        write(rig.ratings, sheet.toString());
    }
    private static void missingReview(Rig rig) {
        ObjectNode sheet = node(rig.ratings);
        ((ArrayNode) sheet.path("fullReviews")).remove(0);
        write(rig.ratings, sheet.toString());
    }
    private static void editSealShape(Rig rig) { editSeal(rig, seal -> seal.remove("files")); }
    private static void editSealLog(Rig rig) { editSeal(rig, seal -> seal.put("logSha256", "0".repeat(64))); }
    private static void editSealPacket(Rig rig) { editSeal(rig, seal ->
            ((ObjectNode) seal.path("packets").path(0)).put("sha256", "0".repeat(64))); }
    private static void editSeal(Rig rig, Consumer<ObjectNode> edit) { try {
        Path file = rig.run.resolve("scoring-seal.json");
        ObjectNode seal = node(file);
        edit.accept(seal);
        save(file, seal);
        rig.check.put("sealSha256", FreezeRecord.sha256(file));
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void splicePromptAndRecord(Rig rig) { try {
        Path prompt = rig.run.resolve("prompts/P-pilot-01.prompt.txt");
        Files.writeString(prompt, Files.readString(prompt) + "extra");
        Path record = rig.run.resolve("prompts/P-pilot-01.prompt.txt.record.json");
        ObjectNode node = node(record);
        node.put("renderedSha256", FreezeRecord.sha256(prompt));
        node.put("renderedBytes", Files.size(prompt));
        Files.writeString(record, node.toString());
        reseal(rig);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void editBarModel(Rig rig) { try {
        ObjectNode bars = node(rig.barsFile);
        ((ObjectNode) bars.path("limits").path("P")).put("model", "different-model");
        save(rig.barsFile, bars);
        ObjectNode run = node(rig.run.resolve("scoring-run.json"));
        ((ObjectNode) run.path("bars")).put("sha256", FreezeRecord.sha256(rig.barsFile));
        save(rig.run.resolve("scoring-run.json"), run);
        rig.check.put("barsSha256", FreezeRecord.sha256(rig.barsFile));
        reseal(rig);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static ObjectNode node(Path file) { try { return (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(file)); }
        catch (Exception e) { throw new IllegalStateException(e); } }
    private static void save(Path path, ObjectNode node) { try {
        Files.writeString(path, node.toString() + "\n");
        Files.writeString(IntegritySupport.detached(path), FreezeRecord.sha256(path) + "\n");
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void reseal(Rig rig) { try {
        Files.deleteIfExists(rig.run.resolve("scoring-seal.json"));
        Files.deleteIfExists(rig.run.resolve("scoring-seal.json.sha256"));
        PilotScoringOperator.run(Map.of("mode", "seal", "run", rig.run.toString()),
                new PrintStream(new ByteArrayOutputStream()), CLOCK);
        rig.check.put("sealSha256", FreezeRecord.sha256(rig.run.resolve("scoring-seal.json")));
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void editSealed(Rig rig, Path file, String body) { write(file, body); reseal(rig); }
    private static void editBars(Rig rig, String field, int value) { try {
        ObjectNode bars = node(rig.barsFile);
        ((ObjectNode) bars.path("bars")).put(field, value);
        save(rig.barsFile, bars);
        ObjectNode run = node(rig.run.resolve("scoring-run.json"));
        ((ObjectNode) run.path("bars")).put("sha256", FreezeRecord.sha256(rig.barsFile));
        save(rig.run.resolve("scoring-run.json"), run);
        rig.check.put("barsSha256", FreezeRecord.sha256(rig.barsFile));
        reseal(rig);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void editReportFamily(Rig rig) { try {
        ObjectNode report = node(rig.report);
        report.put("familiesSha256", "0".repeat(64));
        save(rig.report, report);
        ObjectNode run = node(rig.run.resolve("scoring-run.json"));
        ((ObjectNode) run.path("report")).put("sha256", FreezeRecord.sha256(rig.report));
        save(rig.run.resolve("scoring-run.json"), run);
        reseal(rig);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void editFamilies(Rig rig) { try {
        Path file = rig.keyFile.getParent().resolve("pilot-families.json");
        ObjectNode families = node(file);
        ((ObjectNode) families.path("scorers").path("P")).put("modelId", "changed-model");
        save(file, families);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void editOd16Mapping(Rig rig) { try {
        ObjectNode mapping = node(rig.mappingFile);
        ((ArrayNode) mapping.path("classACriticalTypes")).add("OTHER");
        save(rig.mappingFile, mapping);
        ObjectNode run = node(rig.run.resolve("scoring-run.json"));
        ((ObjectNode) run.path("mapping")).put("sha256", FreezeRecord.sha256(rig.mappingFile));
        save(rig.run.resolve("scoring-run.json"), run);
        rig.check.put("mappingSha256", FreezeRecord.sha256(rig.mappingFile));
        reseal(rig);
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void editClass(Rig rig) { try {
        Path seal = rig.run.resolve("scoring-seal.json");
        ObjectNode body = node(seal);
        for (JsonNode entry : body.path("files")) if (entry.path("path").asText().equals("scores/P.jsonl"))
            ((ObjectNode) entry).put("artifactClass", "PROMPT");
        save(seal, body);
        rig.check.put("sealSha256", FreezeRecord.sha256(seal));
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void removeIngest(Rig rig) { try {
        Files.delete(rig.run.resolve("scoring-seal.json"));
        Files.delete(rig.run.resolve("scoring-seal.json.sha256"));
        Files.delete(rig.run.resolve("rationale-sample.jsonl"));
        Files.delete(rig.run.resolve("rationale-sample.jsonl.sha256"));
        for (String role : List.of("P", "S", "H")) Files.delete(rig.run.resolve("scores/" + role + ".jsonl"));
        Files.delete(rig.run.resolve("scores"));
        PilotScoringOperator.run(Map.of("mode", "seal", "run", rig.run.toString()),
                new PrintStream(new ByteArrayOutputStream()), CLOCK);
        rig.check.put("sealSha256", FreezeRecord.sha256(rig.run.resolve("scoring-seal.json")));
    } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void symlink(Path path, Path target) { try { Files.createSymbolicLink(path, target); }
        catch (Exception e) { throw new IllegalStateException(e); } }
    private static void mutate(Path path) { try { Files.writeString(path, Files.readString(path) + "X"); } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void remove(Path path) { try { Files.delete(path); } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void write(Path path, String body) { try { Files.writeString(path, body); } catch (Exception e) { throw new IllegalStateException(e); } }
    private static void removeFirstRaw(Rig rig) { try {
        Path file = Files.list(rig.run.resolve("raw")).filter(p -> p.toString().endsWith(".out")).findFirst().orElseThrow();
        Files.delete(file);
    } catch (Exception e) { throw new IllegalStateException(e); } }
}
