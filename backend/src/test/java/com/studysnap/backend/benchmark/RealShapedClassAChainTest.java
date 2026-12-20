package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.entity.LearnerLevel;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** File-backed two-baseline class-A chain, with no model or scorer invocation. */
class RealShapedClassAChainTest {
    private static final String MINI = "BASELINE_MINI";
    private static final String PAID = "BASELINE_41";
    private static final String LUNA = "LUNA";
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String INTERVIEW = "INTERVIEW_GENERATION";
    private static final String TIP = "STUDY_TIP";
    private static final String COMPANION = "COLLECTION_COMPANION";
    private static final String MINI_GOOD = "mini-good";
    private static final String MINI_SHORT = "mini-short";
    private static final String PAID_ONE = "paid-one";
    private static final String PAID_TWO = "paid-two";
    private static final String TIP_CASE = "tip";
    private static final String COMPANION_CASE = "companion";
    private static final String MISSING_ARM_OUTPUT = "MISSING_ARM_OUTPUT";
    private static final String SHORT = "SHORT_DELIVERY";
    private static final String PARSE = "SCHEMA_OR_PARSE";
    private static final String CLOCK = "2026-11-16T00:00:30Z";
    private static final String HEAD = "a".repeat(40);
    private static final String CASE_SET = "c".repeat(64);
    private static final String ROW_HASH = "e".repeat(64);
    private static final String NEWLINE = "\n";
    private static final Set<String> RECHECKABLE = Set.of(PARSE, SHORT, "DUPLICATE_DELIVERY",
            "EMPTY_DELIVERED_OUTPUT", "ASK_COMPANION_UNAVAILABLE", "PROVIDER_REJECTION");
    @TempDir Path temp;

    private record Source(Stage1Receipt receipt, Path delivered, RecheckReceipt rechecks, Path repeats) {
        ClassABlindPacketExport.ArmSource arm() {
            return new ClassABlindPacketExport.ArmSource(receipt, delivered, rechecks, repeats);
        }
    }
    private record Scenario(Path freeze, Path parameters, Path mapping, Path manifest,
                            Path miniPlan, Path paidPlan, Path sharedPlan,
                            Map<String, String> hashes, Source mini, Source paid, Source luna,
                            PlacementSecret miniSecret, PlacementSecret paidSecret) {}
    private record Assembled(ClassAAssembly evidence, ResultsPipeline.PrimaryExport provenance) {}

    @Test void bothScopedPairsSealLockOpenAssembleAndConvertOnlyTheirFrozenCases() throws Exception {
        Scenario scenario = scenario();
        assertThat(scenario.luna().receipt().cases()).extracting(Stage1Receipt.CaseRow::workflow)
                .contains(NOTE, INTERVIEW, TIP, COMPANION);
        Assembled miniExport = assemble(scenario, MINI, scenario.mini(), scenario.miniSecret(),
                Set.of(MINI_GOOD, MINI_SHORT), Set.of(NOTE));
        Assembled paidExport = assemble(scenario, PAID, scenario.paid(), scenario.paidSecret(),
                Set.of(PAID_ONE, PAID_TWO), Set.of(INTERVIEW));
        ResultsPipeline.FrbRunInput run = new ResultsPipeline.FrbRunInput(null, scenario.freeze(),
                null, null, null, null, null, null, null, null, null, null, null, false);
        FrbProvenance.verifyPlacement(run, new ResultsPipeline.ProvenanceLogs(
                List.of(miniExport.provenance(), paidExport.provenance()), Map.of()));
        ClassAAssembly mini = miniExport.evidence();
        ClassAAssembly paid = paidExport.evidence();
        assertThat(mini.facts().requestedQuestionsByCaseId()).containsOnlyKeys(MINI_GOOD, MINI_SHORT);
        assertThat(mini.facts().excludedReasons()).containsOnlyKeys(MINI_SHORT)
                .containsEntry(MINI_SHORT, MISSING_ARM_OUTPUT);
        Stage1Receipt.CaseRow shortRow = scenario.mini().receipt().cases().stream()
                .filter(row -> row.id().equals(MINI_SHORT)).findFirst().orElseThrow();
        Stage1Receipt.CaseRow candidateRow = scenario.luna().receipt().cases().stream()
                .filter(row -> row.id().equals(MINI_SHORT)).findFirst().orElseThrow();
        DeliveredOutputs.Line shortOutput = DeliveredOutputs.read(scenario.mini().delivered(),
                scenario.mini().receipt()).stream().filter(line -> line.caseId().equals(MINI_SHORT))
                .findFirst().orElseThrow();
        assertThat(shortOutput.content().isNull()).isTrue();
        assertThat(shortRow.deliveredQuestionCount()).isEqualTo(1);
        assertThat(ScopedOutputSelector.select(scenario.mini().receipt(), scenario.mini().delivered(),
                scenario.mini().rechecks(), scenario.mini().repeats(), MINI_GOOD, NOTE,
                scenario.hashes().get(MINI_GOOD), 2).content().get(0).path("question").asText())
                .startsWith("recovered-1");
        var pipelineFindings = ResultsPipeline.shortDeliveryFindings(MINI_SHORT, NOTE, shortRow,
                candidateRow, false, false, mini.facts().excludedCaseIds().contains(MINI_SHORT),
                mini.facts().excludedReasons().get(MINI_SHORT), 2, false);
        assertThat(pipelineFindings).singleElement().satisfies(finding -> {
            assertThat(finding.caseId()).isEqualTo(MINI_SHORT);
            assertThat(finding.unresolvedCause()).isEqualTo("SHORT_DELIVERY_BASELINE");
        });
        assertThat(mini.facts().get(MINI_GOOD, MINI)).isNotNull();
        assertThat(mini.facts().get(MINI_GOOD, LUNA)).isNotNull();
        assertThat(mini.facts().get(PAID_ONE, PAID)).isNull();
        assertThat(paid.facts().requestedQuestionsByCaseId()).containsOnlyKeys(PAID_ONE, PAID_TWO);
        assertThat(paid.facts().excludedReasons()).containsOnlyKeys(PAID_TWO)
                .containsEntry(PAID_TWO, MISSING_ARM_OUTPUT);
        assertThat(paid.facts().get(PAID_ONE, PAID)).isNotNull();
        assertThat(paid.facts().get(PAID_TWO, LUNA)).isNull();
        assertThat(paid.facts().get(MINI_GOOD, MINI)).isNull();
        assertThat(AdjudicatedLoaded.merge(List.of(mini.facts(), paid.facts()),
                Set.of(MINI_GOOD, MINI_SHORT, PAID_ONE, PAID_TWO)).excludedCaseIds())
                .containsExactlyInAnyOrder(MINI_SHORT, PAID_TWO);
        Stage1Receipt.CaseRow paidBaselineRow = scenario.paid().receipt().cases().stream()
                .filter(row -> row.id().equals(PAID_TWO)).findFirst().orElseThrow();
        Stage1Receipt.CaseRow paidCandidateRow = scenario.luna().receipt().cases().stream()
                .filter(row -> row.id().equals(PAID_TWO)).findFirst().orElseThrow();
        assertThat(ResultsPipeline.shortDeliveryFindings(PAID_TWO, INTERVIEW, paidBaselineRow,
                paidCandidateRow, false, true, paid.facts().excludedCaseIds().contains(PAID_TWO),
                paid.facts().excludedReasons().get(PAID_TWO), 2, false))
                .singleElement().satisfies(finding -> {
                    assertThat(finding.role()).isEqualTo("CANDIDATE");
                    assertThat(finding.unresolvedCause()).isNull();
                });
        RouteVerdictCalculator.ArmResult baselineArm = pipelineArm(PAID_TWO, INTERVIEW,
                scenario.paid(), scenario, paid.facts());
        RouteVerdictCalculator.ArmResult candidateArm = pipelineArm(PAID_TWO, INTERVIEW,
                scenario.luna(), scenario, paid.facts());
        assertThat(baselineArm.structuralSuccess()).isTrue();
        assertThat(baselineArm.finalFailureClass()).isNull();
        assertThat(candidateArm.structuralSuccess()).isFalse();
        assertThat(candidateArm.rechecks()).hasSize(2);
        assertThat(RouteVerdictCalculator.recheckTreatment(candidateArm, 2, true, true))
                .isEqualTo("REPRODUCED");
    }

    @Test void scopedExportRejectsWrongPlacementSecretBeforeWriting() throws Exception {
        Scenario scenario = scenario();
        Path root = temp.resolve("wrong-secret");
        Path packets = root.resolve("packets");
        Path key = root.resolve("key.jsonl");
        assertThatThrownBy(() -> ClassABlindPacketExport.exportScoped(scenario.mini().arm(),
                scenario.luna().arm(), MINI, LUNA, packets, key, scenario.freeze(),
                scenario.manifest(), "CLASS_A:" + MINI + "-" + LUNA, scenario.paidSecret()))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("secret differs from freeze");
        assertThat(Files.exists(key)).isFalse();
        assertThat(Files.exists(packets)).isFalse();
    }

    @Test void oneSharedPlanAssemblesBothBaselineExportsAgainstTheirOwnStems() throws Exception {
        Scenario scenario = scenario();
        Assembled mini = assemble(scenario, MINI, scenario.mini(), scenario.miniSecret(),
                Set.of(MINI_GOOD, MINI_SHORT), Set.of(NOTE), scenario.sharedPlan());
        Assembled paid = assemble(scenario, PAID, scenario.paid(), scenario.paidSecret(),
                Set.of(PAID_ONE, PAID_TWO), Set.of(INTERVIEW), scenario.sharedPlan());
        assertThat(mini.evidence().facts().requestedQuestionsByCaseId()).containsOnlyKeys(MINI_GOOD, MINI_SHORT);
        assertThat(paid.evidence().facts().requestedQuestionsByCaseId()).containsOnlyKeys(PAID_ONE, PAID_TWO);
    }

    private Scenario scenario() throws Exception {
        Path parameters = temp.resolve("parameters.json");
        ObjectNode gates = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(Path.of(
                "src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json")));
        ObjectNode workflows = (ObjectNode) gates.get("workflows");
        List<String> names = new ArrayList<>();
        workflows.fieldNames().forEachRemaining(names::add);
        names.stream().filter(name -> !Set.of(NOTE, INTERVIEW, TIP, COMPANION).contains(name))
                .forEach(workflows::remove);
        ((ObjectNode) workflows.get(NOTE)).put("primarySize", 2);
        ((ObjectNode) workflows.get(INTERVIEW)).put("primarySize", 2);
        ((ObjectNode) workflows.get(TIP)).put("primarySize", 1);
        ((ObjectNode) workflows.get(COMPANION)).put("primarySize", 1);
        ObjectNode routes = (ObjectNode) gates.get("routes");
        routes.removeAll();
        routes.set("INTERACTIVE_QUIZ", IntegritySupport.JSON.valueToTree(
                Map.of("margin", 0, "workflows", List.of(NOTE, TIP))));
        routes.set("PAID_INTERACTIVE", IntegritySupport.JSON.valueToTree(
                Map.of("margin", 0, "workflows", List.of(INTERVIEW, COMPANION))));
        ((ObjectNode) gates.get("frb")).set("classBWorkflows",
                IntegritySupport.JSON.valueToTree(List.of(TIP, COMPANION)));
        Files.write(parameters, IntegritySupport.JSON.writeValueAsBytes(gates));
        Files.writeString(parameters.resolveSibling("parameters.json.sha256"),
                FreezeRecord.sha256(parameters) + NEWLINE);
        Path mapping = temp.resolve("mapping.json");
        Files.copy(Path.of("src/test/java/com/studysnap/backend/benchmark/evidence-mapping.json"), mapping);
        Files.writeString(mapping.resolveSibling("mapping.json.sha256"),
                FreezeRecord.sha256(mapping) + NEWLINE);
        Path manifest = temp.resolve("class-a.jsonl");
        List<ClassACaseManifest.Case> cases = List.of(caseRow(MINI_GOOD,
                ClassACaseManifest.Workflow.NOTE_ADAPTIVE), caseRow(MINI_SHORT,
                ClassACaseManifest.Workflow.NOTE_ADAPTIVE), caseRow(PAID_ONE,
                ClassACaseManifest.Workflow.INTERVIEW_PRACTICE), caseRow(PAID_TWO,
                ClassACaseManifest.Workflow.INTERVIEW_PRACTICE));
        Map<String, String> hashes = new LinkedHashMap<>();
        List<String> raw = new ArrayList<>();
        for (ClassACaseManifest.Case item : cases) {
            String line = IntegritySupport.JSON.writeValueAsString(item);
            raw.add(line);
            hashes.put(item.caseId(), FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        hashes.put(TIP_CASE, "f".repeat(64));
        hashes.put(COMPANION_CASE, "1".repeat(64));
        Files.writeString(manifest, String.join(NEWLINE, raw) + NEWLINE);
        Path miniPlan = spotPlan(temp.resolve("mini-plan.json"), NOTE);
        Path paidPlan = spotPlan(temp.resolve("paid-plan.json"), INTERVIEW);
        Path sharedPlan = temp.resolve("shared-plan.json");
        Files.writeString(sharedPlan, "{\"stems\":[{\"stem\":\"" + NOTE + "\",\"count\":1},"
                + "{\"stem\":\"" + INTERVIEW + "\",\"count\":1}],\"expansion\":["
                + "{\"workflow\":\"" + NOTE + "\",\"stemPriority\":[\"" + NOTE
                + "\"],\"initialAllocation\":{\"" + NOTE + "\":3}},"
                + "{\"workflow\":\"" + INTERVIEW + "\",\"stemPriority\":[\"" + INTERVIEW
                + "\"],\"initialAllocation\":{\"" + INTERVIEW + "\":3}}]}");
        PlacementSecret miniSecret = PlacementSecretTest.fixed();
        byte[] otherSeed = new byte[32];
        for (int i = 0; i < otherSeed.length; i++) otherSeed[i] = (byte) (31 - i);
        PlacementSecret paidSecret = new PlacementSecret(otherSeed);
        Map<String, String> commitments = Map.of("CLASS_A:" + MINI + "-" + LUNA,
                miniSecret.commitment(), "CLASS_A:" + PAID + "-" + LUNA, paidSecret.commitment());
        Map<String, String> suites = new LinkedHashMap<>();
        List<String> allWorkflows = List.of(NOTE, TIP, INTERVIEW, COMPANION);
        for (int i = 0; i < 10; i++) suites.put("SyntheticSuite" + i,
                allWorkflows.get(i % allWorkflows.size()));
        FreezeRecord freezeRecord = new FreezeRecord(HEAD, "b".repeat(64), FreezeRecord.sha256(parameters),
                Map.of(manifest.toAbsolutePath().toString(), FreezeRecord.sha256(manifest),
                        miniPlan.toAbsolutePath().toString(), FreezeRecord.sha256(miniPlan),
                        paidPlan.toAbsolutePath().toString(), FreezeRecord.sha256(paidPlan),
                        sharedPlan.toAbsolutePath().toString(), FreezeRecord.sha256(sharedPlan)),
                Map.of("synthetic-prompt", "d".repeat(64)),
                Map.of(MINI, new FreezeRecord.Arm("synthetic-mini", List.of(NOTE, TIP)),
                        PAID, new FreezeRecord.Arm("synthetic-41", List.of(INTERVIEW, COMPANION)),
                        LUNA, new FreezeRecord.Arm("synthetic-luna", allWorkflows)),
                Map.of("INTERACTIVE_QUIZ", "synthetic-mini", "PAID_INTERACTIVE", "synthetic-41"),
                LocalDate.of(2026, 11, 19), RECHECKABLE, FreezeRecord.sha256(mapping), suites,
                Map.of(NOTE, BigDecimal.ONE, INTERVIEW, BigDecimal.ONE,
                        TIP, BigDecimal.ONE, COMPANION, BigDecimal.ONE), commitments);
        Path freeze = PlacementFreezeRecordTest.write(temp.resolve("freeze"), freezeRecord);
        FreezeRecord.load(freeze);
        String freezeHash = FreezeRecord.sha256(freeze);
        Source mini = source(MINI, "synthetic-mini", freezeHash, hashes);
        Source paid = source(PAID, "synthetic-41", freezeHash, hashes);
        Source luna = source(LUNA, "synthetic-luna", freezeHash, hashes);
        return new Scenario(freeze, parameters, mapping, manifest, miniPlan, paidPlan, sharedPlan,
                Map.copyOf(hashes), mini, paid,
                luna, miniSecret, paidSecret);
    }

    private static Path spotPlan(Path path, String stem) throws Exception {
        Files.writeString(path, "{\"stems\":[{\"stem\":\"" + stem + "\",\"count\":1}],"
                + "\"expansion\":[{\"workflow\":\"" + stem + "\",\"stemPriority\":[\""
                + stem + "\"],\"initialAllocation\":{\"" + stem + "\":3}}]}");
        return path;
    }

    private static ClassACaseManifest.Case caseRow(String id, ClassACaseManifest.Workflow workflow) {
        var source = new ClassACaseManifest.Source("Cells", ClassAScoreSchemaV2Test.SOURCE,
                "Boundary", List.of("membrane"), List.of("cells"), "Biology", "Biology", null,
                LearnerLevel.COLLEGE);
        return new ClassACaseManifest.Case(id, workflow, "synthetic", LearnerLevel.COLLEGE,
                null, "Biology", false, List.of(source), 2, null, false, null);
    }

    private Source source(String arm, String model, String freezeHash, Map<String, String> hashes)
            throws Exception {
        Path root = Files.createDirectories(temp.resolve(arm));
        Path delivered = root.resolve("delivered.jsonl");
        Path repeats = Files.createDirectories(root.resolve("rechecks"));
        List<String> lines = new ArrayList<>();
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        List<String> ids = arm.equals(MINI) ? List.of(MINI_GOOD, MINI_SHORT, TIP_CASE)
                : arm.equals(PAID) ? List.of(PAID_ONE, PAID_TWO, COMPANION_CASE)
                : List.of(MINI_GOOD, MINI_SHORT, PAID_ONE, PAID_TWO, TIP_CASE, COMPANION_CASE);
        for (String id : ids) {
            String workflow = id.equals(TIP_CASE) ? TIP : id.equals(COMPANION_CASE) ? COMPANION
                    : id.startsWith("paid") ? INTERVIEW : NOTE;
            boolean failed = arm.equals(MINI) && (id.equals(MINI_GOOD) || id.equals(MINI_SHORT))
                    || arm.equals(LUNA) && (id.equals(PAID_ONE) || id.equals(PAID_TWO));
            boolean shortDelivery = arm.equals(MINI) && id.equals(MINI_SHORT)
                    || arm.equals(LUNA) && id.equals(PAID_TWO);
            int count = shortDelivery ? 1 : 2;
            String failure = shortDelivery ? SHORT : failed ? PARSE : null;
            CaseArmOutcome.State state = failed ? CaseArmOutcome.State.FAILED : CaseArmOutcome.State.COMPLETE;
            JsonNode content = failed ? null
                    : id.equals(TIP_CASE) || id.equals(COMPANION_CASE)
                        ? IntegritySupport.JSON.getNodeFactory().textNode("synthetic class B answer")
                        : questions("synthetic-" + id, count);
            String line = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(id,
                    workflow, arm, hashes.get(id), 0, state, failure, content));
            lines.add(line);
            rows.add(new Stage1Receipt.CaseRow(id, workflow, hashes.get(id), state, !failed, !failed,
                    failure, BigDecimal.ONE, BigDecimal.ONE,
                    List.of(new Stage1Receipt.Signal(failed && !shortDelivery ? PARSE : "SUCCESS", 1, 1, 200)),
                    List.of(ROW_HASH), FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)),
                    shortDelivery ? 1 : null, null));
        }
        Files.writeString(delivered, String.join(NEWLINE, lines) + NEWLINE);
        Stage1Receipt receipt = new Stage1Receipt(HEAD, freezeHash, arm, model,
                StageCapLedger.Stage.STAGE_1, Instant.EPOCH, Instant.EPOCH, 1, false, CASE_SET,
                List.copyOf(rows), Map.of(), FreezeRecord.sha256(delivered));
        RecheckReceipt rechecks = null;
        if (arm.equals(MINI) || arm.equals(LUNA)) {
            String recovered = arm.equals(MINI) ? MINI_GOOD : PAID_ONE;
            String workflow = arm.equals(MINI) ? NOTE : INTERVIEW;
            List<RecheckReceipt.Repeat> retryRows = new ArrayList<>();
            for (int index = 1; index <= 2; index++) {
                String line = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(recovered,
                        workflow, arm, hashes.get(recovered), index, CaseArmOutcome.State.COMPLETE,
                        null, questions("recovered-" + index, 2)));
                Path file = Files.createDirectories(repeats.resolve(recovered)
                        .resolve("recheck-" + index)).resolve("delivered-outputs.jsonl");
                Files.writeString(file, line + NEWLINE);
                retryRows.add(new RecheckReceipt.Repeat(index, null, RouteVerdictCalculator.Evidence.SCORED,
                        null, FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)),
                        FreezeRecord.sha256(file), false, null, null));
            }
            List<RecheckReceipt.Case> recheckCases = new ArrayList<>();
            recheckCases.add(new RecheckReceipt.Case(recovered, PARSE, retryRows));
            if (arm.equals(LUNA)) {
                List<RecheckReceipt.Repeat> failedRows = new ArrayList<>();
                for (int index = 1; index <= 2; index++) {
                    String line = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(PAID_TWO,
                            INTERVIEW, arm, hashes.get(PAID_TWO), index, CaseArmOutcome.State.FAILED,
                            SHORT, null));
                    Path file = Files.createDirectories(repeats.resolve(PAID_TWO)
                            .resolve("recheck-" + index)).resolve("delivered-outputs.jsonl");
                    Files.writeString(file, line + NEWLINE);
                    failedRows.add(new RecheckReceipt.Repeat(index, SHORT,
                            RouteVerdictCalculator.Evidence.SCORED, null,
                            FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)),
                            FreezeRecord.sha256(file), false, null, null));
                }
                recheckCases.add(new RecheckReceipt.Case(PAID_TWO, SHORT, failedRows));
            }
            rechecks = new RecheckReceipt(HEAD, freezeHash, arm, model, RECHECKABLE,
                    recheckCases, CASE_SET);
        }
        return new Source(receipt, delivered, rechecks, repeats);
    }

    private static ArrayNode questions(String label, int count) {
        ArrayNode result = IntegritySupport.JSON.createArrayNode();
        for (int index = 0; index < count; index++) {
            ObjectNode question = ClassAScoreSchemaV2Test.packet("MCQ").question().deepCopy();
            question.put("question", label + " question " + index);
            question.put("explanation", label + " explanation " + index);
            result.add(question);
        }
        return result;
    }

    /** Uses the pipeline's private arm calculation on the exact receipt and exclusion from this export. */
    private static RouteVerdictCalculator.ArmResult pipelineArm(String id, String workflow,
            Source source, Scenario scenario, AdjudicatedLoaded facts) throws Exception {
        Map<String, Stage1Receipt.CaseRow> rows = new LinkedHashMap<>();
        source.receipt().cases().forEach(row -> rows.put(row.id(), row));
        Map<String, DeliveredOutputs.Line> outputs = new LinkedHashMap<>();
        DeliveredOutputs.read(source.delivered(), source.receipt())
                .forEach(line -> outputs.put(line.caseId(), line));
        ResultsPipeline.ArmEvidence arm = new ResultsPipeline.ArmEvidence(source.receipt(), rows,
                outputs, source.rechecks(), source.repeats());
        ResultsPipeline.FrozenCase frozen = new ResultsPipeline.FrozenCase(workflow, null, 2,
                scenario.hashes().get(id));
        Method method = ResultsPipeline.class.getDeclaredMethod("arm", String.class,
                ResultsPipeline.FrozenCase.class, ResultsPipeline.ArmEvidence.class,
                ScoreEvidence.Loaded.class, EvidenceMapping.class, AdjudicatedLoaded.class);
        method.setAccessible(true);
        return (RouteVerdictCalculator.ArmResult) method.invoke(null, id, frozen, arm,
                new ScoreEvidence.Loaded(Map.of(), Set.of(), Map.of()),
                EvidenceMapping.load(scenario.mapping()), facts);
    }

    private Assembled assemble(Scenario scenario, String baseline, Source source,
            PlacementSecret secret, Set<String> expectedCases, Set<String> expectedStems) throws Exception {
        return assemble(scenario, baseline, source, secret, expectedCases, expectedStems, null);
    }

    private Assembled assemble(Scenario scenario, String baseline, Source source,
            PlacementSecret secret, Set<String> expectedCases, Set<String> expectedStems,
            Path sharedPlan) throws Exception {
        Path root = Files.createDirectories(temp.resolve("export-" + baseline));
        String exportId = "CLASS_A:" + baseline + "-" + LUNA;
        var exported = ClassABlindPacketExport.exportScoped(source.arm(), scenario.luna().arm(),
                baseline, LUNA, root.resolve("packets"), root.resolve("key.jsonl"),
                scenario.freeze(), scenario.manifest(), exportId, secret);
        assertThat(exported.excluded().keySet()).isSubsetOf(expectedCases);
        assertThat(exported.packets()).extracting(path -> path.getFileName().toString())
                .containsExactly(expectedStems.iterator().next() + ".jsonl");
        assertThat(exported.exclusionsSha256()).isEqualTo(FreezeRecord.sha256(exported.exclusions()));
        PlacementSidecar.Reveal sidecar = PlacementSidecar.load(PlacementSidecar.beside(exported.armKey()));
        assertThat(sidecar.exportId()).isEqualTo(exportId);
        assertThat(sidecar.commitment()).isEqualTo(secret.commitment());
        assertThat(sidecar.freezeSha256()).isEqualTo(FreezeRecord.sha256(scenario.freeze()));
        assertThat(sidecar.excluded()).extracting(PlacementSidecar.Excluded::caseId)
                .containsExactlyInAnyOrderElementsOf(exported.excluded().keySet());
        Map<String, String> fileExclusions = new LinkedHashMap<>();
        for (String line : Files.readAllLines(exported.exclusions())) {
            JsonNode row = IntegritySupport.JSON.readTree(line);
            fileExclusions.put(row.path("caseId").asText(), row.path("reason").asText());
        }
        assertThat(fileExclusions).isEqualTo(exported.excluded());
        assertThat(sidecar.excluded()).extracting(PlacementSidecar.Excluded::reason)
                .containsExactlyInAnyOrderElementsOf(exported.excluded().values());
        PairMap pairs = PairMap.fromPackets(root.resolve("packets"));
        assertThat(pairs.pairs()).hasSize(expectedCases.size() - exported.excluded().size());
        if (baseline.equals(MINI)) {
            assertThat(Files.readString(exported.packets().getFirst()))
                    .contains("recovered-1 question 0").doesNotContain("recovered-2 question 0");
        }
        Path findings = Files.createDirectories(root.resolve("findings"));
        String stem = expectedStems.iterator().next();
        Path plan = sharedPlan == null
                ? baseline.equals(MINI) ? scenario.miniPlan() : scenario.paidPlan() : sharedPlan;
        Path freeze = scenario.freeze();
        Path registry = findings.resolve("seeds.json");
        Files.writeString(registry, "{\"seed\":\"synthetic-seed-123456789\",\"streams\":["
                + "{\"workflow\":\"" + stem + "\",\"purpose\":\"SPOT_CHECK\",\"rounds\":1},"
                + "{\"workflow\":\"" + stem + "\",\"purpose\":\"EXPANSION\",\"rounds\":3}]}");
        Files.writeString(registry.resolveSibling("seeds.json.sha256"), FreezeRecord.sha256(registry));
        Path draw = findings.resolve("draws.jsonl");
        DrawLog.Entry spot = PairSampler.draw(SeedStreamRegistry.load(registry), new DrawLog(draw), pairs, stem,
                SeedStreamRegistry.SPOT_CHECK, 1, pairs.pairs().stream().map(PairMap.Pair::id).toList(),
                1, CLOCK);
        List<String> pRows = new ArrayList<>(), sRows = new ArrayList<>(), hRows = new ArrayList<>();
        for (String id : pairs.blindItemIds().stream().sorted().toList()) {
            pRows.add(ClassAAdjudicationFixture.scorer(id, "P", "C", false).toString());
            sRows.add(ClassAAdjudicationFixture.scorer(id, "S", "C", false).toString());
            if (spot.selectedPairIds().contains(pairs.pairOf(id)))
                hRows.add(ClassAAdjudicationFixture.human(id, "C", false).toString());
        }
        Path p = findings.resolve("p.jsonl"), s = findings.resolve("s.jsonl");
        Path h = findings.resolve("human.jsonl");
        Files.write(p, pRows); Files.write(s, sRows); Files.write(h, hRows);
        Path seal = root.resolve("seal.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.seal(exported.armKey(), root.resolve("packets"), seal,
                ArmKeyGateFixtures.SEALED, PlacementSidecar.beside(exported.armKey()));
        assertThat(sealed.placementExportId()).isEqualTo(exportId);
        assertThat(sealed.placementCommitmentSha256()).isEqualTo(secret.commitment());
        assertThat(sealed.placementSidecarSha256())
                .isEqualTo(FreezeRecord.sha256(PlacementSidecar.beside(exported.armKey())));
        Path lock = root.resolve("lock.json");
        LockReadiness.ExpansionObligationContext obligation =
                new LockReadiness.ExpansionObligationContext(root.resolve("packets"), freeze,
                        scenario.manifest(), plan, registry, draw, p, s, h,
                        EvidenceMapping.load(scenario.mapping()), expectedStems,
                        scenario.parameters(), seal);
        ExpansionDecision.Context decision = new ExpansionDecision.Context(
                findings.resolve(ExpansionDecision.FILE_NAME), freeze, scenario.parameters(),
                seal, draw, registry);
        LockRecord.create(lock, LockRecord.Kind.PRIMARY, sealed.workflowStems(),
                List.of(p, s, h, draw, registry), sealed, seal,
                LockReadiness.asValidator(Map::of, Set::of, obligation, decision),
                ArmKeyGateFixtures.LOCKED);
        Path accessLog = root.resolve("access.jsonl");
        ArmKeyAccess.OpenedKey opened = ArmKeyAccess.open(exported.armKey(), seal,
                List.of(ArmKeyGateFixtures.binding(lock, seal, h)), Set.of(LockRecord.Kind.PRIMARY),
                accessLog, ArmKeyGateFixtures.OPENED, "two baseline chain");
        assertThat(opened.placement()).isNotNull();
        assertThat(opened.rows()).extracting(ArmKeyAccess.KeyRow::arm)
                .contains(baseline, LUNA).doesNotContain(baseline.equals(MINI) ? PAID : MINI);
        assertThat(opened.rows()).extracting(ArmKeyAccess.KeyRow::caseId)
                .containsExactlyInAnyOrderElementsOf(expectedCases.stream()
                        .filter(id -> !exported.excluded().containsKey(id))
                        .flatMap(id -> java.util.stream.Stream.of(id, id, id, id)).toList());
        ClassAExport export = new ClassAExport(root.resolve("packets"), p, s, h, opened, seal, lock,
                exported.exclusions(), exported.exclusionsSha256());
        ClassAAssembly evidence = ClassAEvidenceAssembler.assemble(new ClassASources(freeze, scenario.parameters(),
                scenario.mapping(), Map.of("classA.primary", scenario.manifest(),
                        "classA.spotCheckPlan", plan), export, draw, registry));
        // Release-session audit addition: the assembler's "stems differ" guard (ClassAEvidenceAssembler about 106) had
        // no test that reached it; the OTHER export's pinned spot plan carries the other baseline's stem.
        if (sharedPlan == null) {
            Path otherPlan = baseline.equals(MINI) ? scenario.paidPlan() : scenario.miniPlan();
            assertThatThrownBy(() -> ClassAEvidenceAssembler.assemble(new ClassASources(freeze, scenario.parameters(),
                    scenario.mapping(), Map.of("classA.primary", scenario.manifest(),
                    "classA.spotCheckPlan", otherPlan), export, draw, registry)))
                    .isInstanceOf(InvalidClassAAssembly.class)
                    .hasMessageContaining("stems differ from sealed export");
        }
        AdjudicatedLoaded converted = AdjudicatedConverter.classAWithDeclaredPending(opened,
                evidence.statuses(), evidence.pairs(), sealed.workflowStems(), expectedCases,
                new AdjudicatedConverter.Exclusions(exported.exclusions(), exported.exclusionsSha256()),
                evidence.facts().requestedQuestionsByCaseId(), evidence.declared());
        assertThat(converted).isEqualTo(evidence.facts());
        Set<String> tooWideScope = new java.util.HashSet<>(expectedCases);
        tooWideScope.add("foreign-case");
        Map<String, Integer> tooWideWidths = new LinkedHashMap<>(evidence.facts().requestedQuestionsByCaseId());
        tooWideWidths.put("foreign-case", 2);
        assertThatThrownBy(() -> AdjudicatedConverter.classAWithDeclaredPending(opened,
                evidence.statuses(), evidence.pairs(), sealed.workflowStems(), tooWideScope,
                new AdjudicatedConverter.Exclusions(exported.exclusions(), exported.exclusionsSha256()),
                tooWideWidths, evidence.declared()))
                .isInstanceOf(InvalidEvidence.class)
                .hasMessageContaining("frozen class-A scope");
        ResultsPipeline.PrimaryExport provenance = new ResultsPipeline.PrimaryExport(accessLog,
                seal, lock, findings, exported.exclusions(), exported.exclusionsSha256());
        return new Assembled(evidence, provenance);
    }
}
