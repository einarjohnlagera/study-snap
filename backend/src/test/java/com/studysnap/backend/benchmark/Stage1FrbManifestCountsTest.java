package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Non-dry run-plan count checks with a valid parameter file and a deliberately stale freeze binding. */
class Stage1FrbManifestCountsTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String LONG = "LONG_EXAM";
    private static final String TIP = "STUDY_TIP";
    private static final String COUNT = "Manifest counts differ from frozen parameters: ";
    private static final String LATER = "External parameter bytes differ from frozen parameters";
    @TempDir Path temp;

    private record Fixture(Path parameters, Path freeze, Map<String, Path> manifests) {
        Path manifest(String key) { return manifests.get(key); }
    }

    private Fixture fixture(boolean frb, boolean legacyReserves) throws Exception {
        ObjectNode gates = (ObjectNode) JSON.readTree(Files.readAllBytes(Path.of(
                "src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json")));
        ObjectNode workflows = (ObjectNode) gates.get("workflows");
        List<String> names = new ArrayList<>();
        workflows.fieldNames().forEachRemaining(names::add);
        names.stream().filter(name -> !List.of(LONG, TIP).contains(name)).forEach(workflows::remove);
        ((ObjectNode) workflows.get(LONG)).put("primarySize", 2);
        ((ObjectNode) workflows.get(LONG).get("subgroups")).removeAll().put("DIRECT", 2);
        ((ObjectNode) workflows.get(TIP)).put("primarySize", 2);
        ObjectNode routes = (ObjectNode) gates.get("routes");
        routes.removeAll().set("INTERACTIVE_QUIZ", JSON.valueToTree(
                Map.of("margin", 0, "workflows", List.of(LONG, TIP))));
        if (frb) ((ObjectNode) gates.get("frb")).set("classBWorkflows", JSON.valueToTree(List.of(TIP)));
        else gates.remove("frb");
        Path parameters = temp.resolve("parameters.json");
        byte[] bytes = JSON.writeValueAsBytes(gates);
        Files.write(parameters, bytes);
        Files.writeString(temp.resolve("parameters.json.sha256"), FreezeRecord.sha256(bytes));
        FrozenGateParameters.load(parameters);

        ObjectNode freeze = JSON.createObjectNode();
        freeze.put("gitCommit", "a".repeat(40));
        freeze.put("preregistrationSha256", "b".repeat(64));
        freeze.put("parametersSha256", "c".repeat(64));
        freeze.set("manifests", JSON.valueToTree(Map.of("classA.primary", "d".repeat(64))));
        freeze.set("prompts", JSON.valueToTree(Map.of("prompt", "e".repeat(64))));
        freeze.set("arms", JSON.valueToTree(Map.of("BASELINE_MINI",
                new FreezeRecord.Arm("gpt-4.1-mini", List.of(LONG, TIP)))));
        freeze.set("baselineModelsByRoute", JSON.valueToTree(Map.of("INTERACTIVE_QUIZ", "gpt-4.1-mini")));
        freeze.put("ownerApprovalDate", "2026-11-15");
        freeze.set("recheckEligibleFailureClasses", JSON.valueToTree(RecheckPlan.RECHECK_ALLOWLIST));
        freeze.put("evidenceMappingSha256", "f".repeat(64));
        freeze.set("compatibilitySuites", JSON.valueToTree(Map.of(
                "suite1", LONG, "suite2", TIP, "suite3", LONG, "suite4", TIP, "suite5", LONG,
                "suite6", TIP, "suite7", LONG, "suite8", TIP, "suite9", LONG, "suite10", TIP)));
        freeze.set("costForecastUsdPerDeliveredCase", JSON.valueToTree(Map.of(LONG, 1, TIP, 1)));
        Path freezeFile = temp.resolve("freeze.json");
        byte[] freezeBytes = JSON.writeValueAsBytes(freeze);
        Files.write(freezeFile, freezeBytes);
        Files.writeString(temp.resolve("freeze.json.sha256"), FreezeRecord.sha256(freezeBytes));
        FreezeRecord.load(freezeFile);

        List<String> primaryA = List.of(aRow("a-1", false, "DIRECT", LearnerLevel.COLLEGE),
                aRow("a-2", false, "DIRECT", LearnerLevel.BOARD_EXAM_REVIEW));
        List<String> reserveA = new ArrayList<>();
        if (legacyReserves) {
            for (int i = 0; i < 30; i++) reserveA.add(aRow("a-r-" + i, true,
                    i < 2 ? "DIRECT" : "LONG_EXAM_POOL", LearnerLevel.COLLEGE));
        }
        List<String> primaryB = List.of(bRow("b-1", false), bRow("b-2", false));
        List<String> reserveB = new ArrayList<>();
        for (int i = 0; i < 30; i++) reserveB.add(bRow("b-r-" + i, true));
        Map<String, Path> manifests = Map.of(
                "classA.primary", write("a-primary.jsonl", primaryA),
                "classA.reserve", write("a-reserve.jsonl", reserveA),
                "classB.primary", write("b-primary.jsonl", primaryB),
                "classB.reserve", write("b-reserve.jsonl", reserveB));
        return new Fixture(parameters, freezeFile, manifests);
    }

    private Path write(String name, List<String> lines) throws Exception {
        Path file = temp.resolve(name);
        Files.write(file, lines, StandardCharsets.UTF_8);
        return file;
    }

    private String aRow(String id, boolean reserve, String subgroup, LearnerLevel level) throws Exception {
        var source = new ClassACaseManifest.Source("Cells", "Cells have membranes.", "Membranes",
                List.of("Membranes"), List.of("cells"), "Biology", "Biology", null, level);
        return JSON.writeValueAsString(new ClassACaseManifest.Case(id,
                ClassACaseManifest.Workflow.LONG_EXAM, "synthetic", level, null, "Biology",
                false, List.of(source), 3, null, reserve,
                ClassACaseManifest.Subgroup.valueOf(subgroup)));
    }

    private String bRow(String id, boolean reserve) throws Exception {
        return JSON.writeValueAsString(new ClassBCaseManifest.Case(id,
                ClassBCaseManifest.Workflow.STUDY_TIP, "synthetic", reserve, LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null));
    }

    private Stage1RunPlan plan(Fixture fixture) {
        var input = new StageRunner.RunInput("gpt-4.1-mini", "fake-key", StageCapLedger.Stage.STAGE_1,
                Map.of(), Map.of(), BigDecimal.ONE, BigDecimal.ONE, null, temp.resolve("output"));
        return new Stage1RunPlan(new Stage1RunPlan.Config(input, "BASELINE_MINI", fixture.freeze(),
                fixture.parameters(), fixture.manifests(), null, false, List.of(),
                temp.resolve("receipt.json"), null));
    }

    private void reachesFreezeBinding(Fixture fixture) {
        assertThatThrownBy(() -> plan(fixture).verify())
                .isExactlyInstanceOf(FreezeRecord.InvalidFreeze.class).hasMessage(LATER);
    }

    private void refusesCount(Fixture fixture, String workflow) {
        assertThatThrownBy(() -> plan(fixture).verify())
                .isExactlyInstanceOf(Stage1RunPlan.InvalidRunPlan.class).hasMessage(COUNT + workflow);
    }

    @Test void frbEmptyClassAReserveReachesFreezeBinding() throws Exception {
        reachesFreezeBinding(fixture(true, false));
    }

    @Test void frbClassAReserveRowIsRefused() throws Exception {
        Fixture fixture = fixture(true, false);
        Files.writeString(fixture.manifest("classA.reserve"),
                aRow("a-extra", true, "LONG_EXAM_POOL", LearnerLevel.COLLEGE) + "\n");
        refusesCount(fixture, LONG);
    }

    @Test void frbClassASubgroupReserveRowIsRefused() throws Exception {
        Fixture fixture = fixture(true, false);
        Files.writeString(fixture.manifest("classA.reserve"),
                aRow("a-direct-extra", true, "DIRECT", LearnerLevel.COLLEGE) + "\n");
        refusesCount(fixture, LONG);
    }

    @Test void frbClassBReserveMustHaveThirtyRows() throws Exception {
        Fixture fixture = fixture(true, false);
        Files.write(fixture.manifest("classB.reserve"),
                Files.readAllLines(fixture.manifest("classB.reserve")).subList(0, 29));
        refusesCount(fixture, TIP);
    }

    @Test void legacyReserveRequirementAcceptsThirtyRowsForEachWorkflow() throws Exception {
        reachesFreezeBinding(fixture(false, true));
    }

    @Test void legacyEmptyClassAReserveIsRefusedByCount() throws Exception {
        refusesCount(fixture(false, false), LONG);
    }

    @Test void emptyClassAPrimaryStillUsesStrictLoader() throws Exception {
        Fixture fixture = fixture(true, false);
        Files.writeString(fixture.manifest("classA.primary"), "");
        assertThatThrownBy(() -> plan(fixture).verify())
                .isExactlyInstanceOf(IllegalArgumentException.class).hasMessage("Empty class-A manifest");
    }

    @Test void emptyClassBPrimaryIsRefusedByCount() throws Exception {
        Fixture fixture = fixture(true, false);
        Files.writeString(fixture.manifest("classB.primary"), "");
        refusesCount(fixture, TIP);
    }

    @Test void nonemptyClassAReserveStillUsesStrictLoader() throws Exception {
        Fixture fixture = fixture(true, false);
        Files.writeString(fixture.manifest("classA.reserve"), "\n");
        assertThatThrownBy(() -> plan(fixture).verify())
                .isExactlyInstanceOf(IllegalArgumentException.class).hasMessage("Blank class-A manifest row");
    }
}
