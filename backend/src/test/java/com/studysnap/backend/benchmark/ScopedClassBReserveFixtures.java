package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Key-free synthetic Stage 1/2 evidence. Copies receipt, delivered-line and recheck construction
 * from ScopedClassBFixtureBuilder; the fixture and source shapes remain independent of the exporter.
 */
final class ScopedClassBReserveFixtures {
    static final String MINI = ScopedClassBFixtureBuilder.MINI;
    static final String PAID = ScopedClassBFixtureBuilder.PAID;
    static final String LUNA = ScopedClassBFixtureBuilder.LUNA;
    static final String TIP = ScopedClassBFixtureBuilder.TIP;
    static final String ASK = ScopedClassBFixtureBuilder.ASK;
    static final String COLLECTION = "COLLECTION_COMPANION";
    static final String INTERVIEW = "INTERVIEW_CRITIQUE";
    static final String TIP_A = "reserve-tip-a";
    static final String TIP_B = "reserve-tip-b";
    static final String TIP_C = "reserve-tip-c";
    static final String COLLECTION_A = "reserve-collection-a";
    static final String FAILURE = "SCHEMA_OR_PARSE";
    private static final String HEAD = "a".repeat(40);
    private static final String CASE_SET = "c".repeat(64);
    private static final String MODEL = "synthetic";
    private static final String NEWLINE = "\n";
    private static final String RECHECK_OUTPUT = "delivered-outputs.jsonl";
    private static final Set<String> RECHECKABLE = Set.of(FAILURE, "PROVIDER_REJECTION");
    private ScopedClassBReserveFixtures() {}

    record RepeatSpec(JsonNode content, String failure) {
        static RepeatSpec good(String value) { return new RepeatSpec(IntegritySupport.JSON.getNodeFactory().textNode(value), null); }
        static RepeatSpec failed() { return new RepeatSpec(null, FAILURE); }
    }
    record Spec(JsonNode content, String failure, List<RepeatSpec> repeats) {
        static Spec good(String value) { return new Spec(IntegritySupport.JSON.getNodeFactory().textNode(value), null, List.of()); }
        static Spec failed() { return new Spec(null, FAILURE, List.of()); }
        static Spec content(JsonNode value) { return new Spec(value, null, List.of()); }
        static Spec recovered() { return new Spec(null, FAILURE, List.of(RepeatSpec.good("recovered answer"), RepeatSpec.good("again"))); }
        static Spec mixed() { return new Spec(null, FAILURE, List.of(RepeatSpec.failed(), RepeatSpec.good("late answer"))); }
    }
    record Source(Stage1Receipt receipt, Path receiptFile, Path delivered, RecheckReceipt rechecks,
                  Path recheckFile, Path recheckDirectory) {
        ClassABlindPacketExport.ArmSource armSource(boolean useRecheck) {
            return new ClassABlindPacketExport.ArmSource(receipt, delivered,
                    useRecheck ? rechecks : null, useRecheck ? recheckDirectory : null);
        }
    }
    record Fixture(Path root, Path freeze, Path primaryManifest, Path reserveManifest,
                   Path parameters, Path mapping, PlacementSecret primarySecret,
                   PlacementSecret tipSecret, PlacementSecret collectionSecret,
                   Map<String, Map<String, Source>> sources, Map<String, String> hashes) {
        List<ClassABlindPacketExport.ArmSource> arms(String workflow, boolean useRecheck) {
            String baseline = COLLECTION.equals(workflow) ? PAID : MINI;
            return List.of(sources.get(workflow).get(baseline).armSource(useRecheck),
                    sources.get(workflow).get(LUNA).armSource(useRecheck));
        }
        Map<String, ClassBScoreAggregator.Arm> labels(String workflow) {
            return Map.of(COLLECTION.equals(workflow) ? PAID : MINI, ClassBScoreAggregator.Arm.BASELINE,
                    LUNA, ClassBScoreAggregator.Arm.CANDIDATE);
        }
        List<ClassABlindPacketExport.ArmSource> primaryArms() {
            return List.of(sources.get("PRIMARY").get(MINI).armSource(false),
                    sources.get("PRIMARY").get(PAID).armSource(false),
                    sources.get("PRIMARY").get(LUNA).armSource(false));
        }
        Map<String, ClassBScoreAggregator.Arm> primaryLabels() {
            return Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE,
                    PAID, ClassBScoreAggregator.Arm.BASELINE, LUNA, ClassBScoreAggregator.Arm.CANDIDATE);
        }
    }

    static Fixture build(Path root, Map<String, Map<String, Spec>> changes) throws Exception {
        return build(root, changes, 3);
    }

    static Fixture build(Path root, Map<String, Map<String, Spec>> changes, int tipReserveSize) throws Exception {
        Files.createDirectories(root);
        Path parameters = root.resolve("parameters.json");
        Path mapping = root.resolve("mapping.json");
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
        Path data = repo.resolve("backend/src/test/java/com/studysnap/backend/benchmark");
        Files.copy(data.resolve("frozen-route-gates-frb.json"), parameters);
        Files.copy(data.resolve("evidence-mapping.json"), mapping);
        Files.writeString(IntegritySupport.detached(parameters), FreezeRecord.sha256(parameters));
        Files.writeString(IntegritySupport.detached(mapping), FreezeRecord.sha256(mapping));
        Path primaryManifest = root.resolve("classB.primary.jsonl");
        Path reserveManifest = root.resolve("classB.reserve.jsonl");
        List<ObjectNode> primary = List.of(tip("primary-tip", false), ask("primary-ask"),
                collection("primary-collection", false), interview("primary-interview"));
        List<ObjectNode> reserve = new ArrayList<>(List.of(tip(TIP_A, true), tip(TIP_B, true),
                tip(TIP_C, true), collection(COLLECTION_A, true)));
        for (int index = 3; index < tipReserveSize; index++)
            reserve.add(tip("reserve-tip-" + index, true));
        Map<String, String> hashes = new LinkedHashMap<>();
        writeManifest(primaryManifest, primary, hashes);
        writeManifest(reserveManifest, reserve, hashes);
        PlacementSecret primarySecret = PlacementSecretTest.fixed();
        PlacementSecret tipSecret = secret(30);
        PlacementSecret collectionSecret = secret(70);
        FreezeRecord base = PlacementFreezeRecordTest.record(Map.of("CLASS_B_PRIMARY", primarySecret.commitment()));
        Map<String, FreezeRecord.Arm> arms = Map.of(
                MINI, new FreezeRecord.Arm(MODEL, List.of(TIP, ASK, INTERVIEW)),
                PAID, new FreezeRecord.Arm(MODEL, List.of(COLLECTION)),
                LUNA, new FreezeRecord.Arm(MODEL, List.of(TIP, ASK, INTERVIEW, COLLECTION)));
        Map<String, String> commits = Map.of("CLASS_B_PRIMARY", primarySecret.commitment(),
                "CLASS_B_RESERVE:" + TIP, tipSecret.commitment(),
                "CLASS_B_RESERVE:" + COLLECTION, collectionSecret.commitment());
        Map<String, String> suites = new LinkedHashMap<>();
        List<String> workflows = List.of(TIP, ASK, COLLECTION, INTERVIEW);
        for (int index = 0; index < 10; index++) suites.put("suite" + index, workflows.get(index % workflows.size()));
        Map<String, BigDecimal> forecasts = Map.of(TIP, BigDecimal.ONE, ASK, BigDecimal.ONE,
                COLLECTION, BigDecimal.ONE, INTERVIEW, BigDecimal.ONE);
        FreezeRecord record = new FreezeRecord(base.gitCommit(), base.preregistrationSha256(),
                FreezeRecord.sha256(parameters), Map.of(primaryManifest.toString(), FreezeRecord.sha256(primaryManifest),
                        reserveManifest.toString(), FreezeRecord.sha256(reserveManifest)),
                base.prompts(), arms, base.baselineModelsByRoute(), base.ownerApprovalDate(), RECHECKABLE,
                FreezeRecord.sha256(mapping), suites, forecasts, commits);
        Path freeze = PlacementFreezeRecordTest.write(root.resolve("freeze"), record);
        FreezeRecord.load(freeze);
        String freezeHash = FreezeRecord.sha256(freeze);
        Map<String, Map<String, Source>> sources = new LinkedHashMap<>();
        sources.put("PRIMARY", Map.of(MINI, source(root, "primary-mini", MINI, primary, freezeHash, hashes,
                        Map.of(), StageCapLedger.Stage.STAGE_1),
                PAID, source(root, "primary-paid", PAID, primary, freezeHash, hashes,
                        Map.of(), StageCapLedger.Stage.STAGE_1),
                LUNA, source(root, "primary-luna", LUNA, primary, freezeHash, hashes,
                        Map.of(), StageCapLedger.Stage.STAGE_1)));
        for (String workflow : List.of(TIP, COLLECTION)) {
            List<ObjectNode> rows = reserve.stream().filter(row -> row.path("workflow").asText().equals(workflow)).toList();
            String baseline = workflow.equals(COLLECTION) ? PAID : MINI;
            Map<String, Source> pair = Map.of(baseline, source(root, "reserve-" + workflow + "-base", baseline,
                            rows, freezeHash, hashes, changes.getOrDefault(baseline, Map.of()), StageCapLedger.Stage.STAGE_2),
                    LUNA, source(root, "reserve-" + workflow + "-luna", LUNA,
                            rows, freezeHash, hashes, changes.getOrDefault(LUNA, Map.of()), StageCapLedger.Stage.STAGE_2));
            sources.put(workflow, pair);
        }
        return new Fixture(root, freeze, primaryManifest, reserveManifest, parameters, mapping,
                primarySecret, tipSecret, collectionSecret, Map.copyOf(sources), Map.copyOf(hashes));
    }

    private static PlacementSecret secret(int start) {
        byte[] bytes = new byte[32];
        for (int index = 0; index < bytes.length; index++) bytes[index] = (byte) (start + index);
        return new PlacementSecret(bytes);
    }
    private static void writeManifest(Path file, List<ObjectNode> rows, Map<String, String> hashes) throws Exception {
        List<String> lines = rows.stream().map(ObjectNode::toString).toList();
        Files.writeString(file, String.join(NEWLINE, lines) + NEWLINE);
        ClassBCaseManifest.loadRows(file);
        for (int index = 0; index < rows.size(); index++)
            hashes.put(rows.get(index).path("fixtureId").asText(),
                    FreezeRecord.sha256(lines.get(index).getBytes(StandardCharsets.UTF_8)));
    }
    private static ObjectNode base(String id, String workflow, boolean reserve) {
        return IntegritySupport.JSON.createObjectNode().put("fixtureId", id).put("workflow", workflow)
                .put("stratum", MODEL).put("reserve", reserve);
    }
    private static ObjectNode tip(String id, boolean reserve) {
        ObjectNode row = base(id, TIP, reserve).put("sourceLevel", "COLLEGE");
        row.putArray("incorrectQuestions").addObject().put("question", "Question?")
                .put("correctAnswer", "Answer").put("explanation", "Explanation.");
        return row;
    }
    private static ObjectNode ask(String id) {
        ObjectNode row = base(id, ASK, false).put("question", "Question?").put("answerableFromCompanion", true);
        row.putObject("companion").put("overview", "Synthetic context.").putArray("faq");
        row.putArray("priorTurns");
        return row;
    }
    private static ObjectNode collection(String id, boolean reserve) {
        ObjectNode row = base(id, COLLECTION, reserve);
        row.putArray("requestedSections").add("OVERVIEW");
        ObjectNode context = row.putObject("companionContext");
        context.put("title", "Synthetic collection").put("description", "Synthetic description")
                .put("courseProgram", "Synthetic program");
        context.putArray("subjectPlans");
        context.putArray("notes").addObject().put("title", "Synthetic note")
                .put("description", "Synthetic description");
        return row;
    }
    private static ObjectNode interview(String id) {
        ObjectNode row = base(id, INTERVIEW, false).put("selectedChoiceIndex", 1);
        ObjectNode question = row.putObject("interviewQuestion");
        question.put("question", "Synthetic scenario?").put("correctIndex", 0)
                .put("concept", "Synthetic concept").put("explanation", "Synthetic explanation");
        question.putArray("choices").add("A").add("B").add("C").add("D");
        return row;
    }
    private static Source source(Path root, String dirname, String arm, List<ObjectNode> fixtures,
            String freezeHash, Map<String, String> hashes, Map<String, Spec> changes,
            StageCapLedger.Stage stage) throws Exception {
        Path directory = Files.createDirectories(root.resolve(dirname));
        Path delivered = directory.resolve("delivered.jsonl");
        Path recheckDirectory = Files.createDirectories(directory.resolve("rechecks"));
        List<String> lines = new ArrayList<>();
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        List<RecheckReceipt.Case> retryCases = new ArrayList<>();
        for (ObjectNode fixture : fixtures) {
            String id = fixture.path("fixtureId").asText();
            String workflow = fixture.path("workflow").asText();
            String hash = hashes.get(id);
            Spec spec = changes.getOrDefault(id, Spec.good("synthetic "
                    + (arm.equals(LUNA) ? "right" : "left") + " answer for " + id));
            CaseArmOutcome.State state = spec.failure() == null ? CaseArmOutcome.State.COMPLETE : CaseArmOutcome.State.FAILED;
            String line = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(
                    id, workflow, arm, hash, 0, state, spec.failure(), spec.content()));
            lines.add(line);
            rows.add(new Stage1Receipt.CaseRow(id, workflow, hash, state,
                    spec.failure() == null, spec.failure() == null, spec.failure(), BigDecimal.ONE,
                    BigDecimal.ONE, List.of(new Stage1Receipt.Signal(spec.failure() == null ? "SUCCESS" : FAILURE,
                    1, 1, 200)), List.of("e".repeat(64)),
                    FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)), null, null));
            if (!spec.repeats().isEmpty()) {
                List<RecheckReceipt.Repeat> repeats = new ArrayList<>();
                for (int index = 1; index <= spec.repeats().size(); index++) {
                    RepeatSpec repeat = spec.repeats().get(index - 1);
                    CaseArmOutcome.State retryState = repeat.failure() == null
                            ? CaseArmOutcome.State.COMPLETE : CaseArmOutcome.State.FAILED;
                    String retryLine = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(
                            id, workflow, arm, hash, index, retryState, repeat.failure(), repeat.content()));
                    Path retryFile = Files.createDirectories(recheckDirectory.resolve(id)
                            .resolve("recheck-" + index)).resolve(RECHECK_OUTPUT);
                    Files.writeString(retryFile, retryLine + NEWLINE);
                    repeats.add(new RecheckReceipt.Repeat(index, repeat.failure(),
                            repeat.failure() == null ? RouteVerdictCalculator.Evidence.SCORED
                                    : RouteVerdictCalculator.Evidence.UNSCORABLE,
                            null, FreezeRecord.sha256(retryLine.getBytes(StandardCharsets.UTF_8)),
                            FreezeRecord.sha256(retryFile), false, null, null));
                }
                retryCases.add(new RecheckReceipt.Case(id, spec.failure(), repeats));
            }
        }
        Files.writeString(delivered, String.join(NEWLINE, lines) + NEWLINE);
        Stage1Receipt receipt = new Stage1Receipt(HEAD, freezeHash, arm, MODEL, stage,
                Instant.EPOCH, Instant.EPOCH, 1, false, CASE_SET, List.copyOf(rows),
                Map.of(), FreezeRecord.sha256(delivered));
        Path receiptFile = directory.resolve("receipt.json");
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        IntegritySupport.create(receiptFile, mapper.writeValueAsBytes(receipt));
        RecheckReceipt rechecks = retryCases.isEmpty() ? null : new RecheckReceipt(HEAD, freezeHash,
                arm, MODEL, RECHECKABLE, List.copyOf(retryCases), CASE_SET);
        Path recheckFile = null;
        if (rechecks != null) {
            recheckFile = directory.resolve("recheck.json");
            IntegritySupport.create(recheckFile, mapper.writeValueAsBytes(rechecks));
        }
        return new Source(receipt, receiptFile, delivered, rechecks, recheckFile, recheckDirectory);
    }
}
