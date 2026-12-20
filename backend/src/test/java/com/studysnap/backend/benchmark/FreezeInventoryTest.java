package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.dto.CompanionSection;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import com.studysnap.backend.service.model.CompanionGenerationContext;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Brief 5g-1 tests for {@link FreezeInventory}. Fixtures are built here from the REAL FRB parameters
 * (copied to a temporary directory, with a detached digest) and real-shaped manifests; the helpers are
 * adapted from RealShapedClassAChainTest (parameters copy, spot-check plan, class-A case rows),
 * ScopedClassBFixtureBuilder (class-B case rows) and PlacementFreezeRecordTest (freeze writer); the
 * freeze needs no placement secret because the inventory verifier reads only commitment ids.
 */
class FreezeInventoryTest {
    // Arm names and export ids: the real arm-table and export-id grammar requires them.
    private static final String MINI = "BASELINE_MINI";
    private static final String PAID = "BASELINE_41";
    private static final String LUNA = "LUNA";
    private static final String ID_A_MINI = "CLASS_A:BASELINE_MINI-LUNA";
    private static final String ID_A_PAID = "CLASS_A:BASELINE_41-LUNA";
    private static final String ID_PRIMARY = "CLASS_B_PRIMARY";
    private static final String ID_TIP = "CLASS_B_RESERVE:STUDY_TIP";
    private static final String ID_COMPANION = "CLASS_B_RESERVE:COLLECTION_COMPANION";
    private static final String ID_ASK = "CLASS_B_RESERVE:ASK_COMPANION";
    private static final String ID_CRITIQUE = "CLASS_B_RESERVE:INTERVIEW_CRITIQUE";
    private static final List<String> SEVEN = List.of(ID_A_PAID, ID_A_MINI, ID_PRIMARY, ID_ASK, ID_COMPANION,
            ID_CRITIQUE, ID_TIP);
    /** The one literal the executable-arm refusal is allowed to carry (DC-01). */
    private static final String REFUSAL = "SOL_CONTRACT_NOT_DEFINED";
    private static final String SPECIAL_ARM = "SOL_ROUTE";
    private static final String SPECIAL_ARM_SHORT = "SOL";
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String INTERVIEW = "INTERVIEW_GENERATION";
    private static final String LONG_EXAM = "LONG_EXAM";
    private static final String STUDY_TIP = "STUDY_TIP";
    private static final String ASK_COMPANION = "ASK_COMPANION";
    private static final String COLLECTION = "COLLECTION_COMPANION";
    private static final String CRITIQUE = "INTERVIEW_CRITIQUE";
    private static final String BOARD = "BOARD_EXAM";
    private static final String PLAN_WORKFLOW = "PLAN_ADAPTIVE";
    private static final String TEACHER = "TEACHER_QUIZ";
    private static final String ARM_NEW = "synthetic-new";
    private static final String ARM_MINI = "synthetic-mini";
    private static final String ARM_PAID = "synthetic-paid";
    private static final String STEM_BOARD_POOL = "LONG_EXAM_BOARD_EXAM_POOL";
    private static final String STEM_DIRECT = "LONG_EXAM_DIRECT";
    private static final String STEM_POOL = "LONG_EXAM_LONG_EXAM_POOL";
    private static final List<String> DEFAULT_STEMS = List.of(NOTE, PLAN_WORKFLOW, TEACHER, BOARD,
            STEM_DIRECT, STEM_POOL, STEM_BOARD_POOL, INTERVIEW);
    private static final String HEX_A = "a".repeat(40);
    private static final String REAL_PARAMETERS =
            "src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json";
    private static final String LEAK_TEXT = "the BASELINE_41 trial";
    private static final String NEWLINE = "\n";
    private static final String FRB = "frb";
    private static final String WORKFLOWS = "workflows";
    private static final String ROUTES = "routes";
    private static final String PAID_ROUTE = "PAID_INTERACTIVE";
    private static final String QUIZ_ROUTE = "INTERACTIVE_QUIZ";
    private static final String CRITIQUE_ROUTE = "CRITIQUE";
    private static final String CLASS_B_FIELD = "classBWorkflows";
    private static final String ROLE_A_PRIMARY = FreezeInventory.ROLE_CLASS_A_PRIMARY;
    private static final String ROLE_A_RESERVE = FreezeInventory.ROLE_CLASS_A_RESERVE;
    private static final String ROLE_B_PRIMARY = FreezeInventory.ROLE_CLASS_B_PRIMARY;
    private static final String ROLE_B_RESERVE = FreezeInventory.ROLE_CLASS_B_RESERVE;
    private static final String ROLE_PLAN = FreezeInventory.ROLE_SPOT_PLAN;
    private static final String ONE_SOURCE_NOTE = "A membrane is a boundary around a cell.";
    private static final ObjectMapper FREEZE_JSON = new ObjectMapper().findAndRegisterModules();

    @TempDir Path temp;
    private int counter;

    // ---------------------------------------------------------------- fixture

    /** Everything a test may vary; the defaults are the real FRB design (seven export ids). */
    private static final class Spec {
        Map<String, String> commitments = commitmentsOf(SEVEN);
        Map<String, FreezeRecord.Arm> arms = defaultArms();
        Map<String, String> routes = defaultRoutes();
        Consumer<ObjectNode> parameterEdit = node -> { };
        boolean bindParameters = true;
        int sidecar;
        List<String> classAPrimary = defaultClassA();
        List<String> classAReserve = List.of();
        List<String> classBPrimary = defaultClassBPrimary();
        List<String> classBReserve = defaultClassBReserve();
        List<String> planStems = DEFAULT_STEMS;
        String planText;
        Set<String> unpinned = Set.of();
        List<String> inventoryIds = SEVEN;
    }

    private record Built(Path dir, Path tree, Path inventory, String inventoryDigest, Path freeze,
                         Path parameters, Map<String, Path> manifests) {
        FreezeInventory.Verified verify() {
            return FreezeInventory.verify(inventory, inventoryDigest, freeze, parameters, manifests, tree);
        }
    }

    private static Map<String, String> commitmentsOf(List<String> ids) {
        Map<String, String> result = new LinkedHashMap<>();
        ids.forEach(id -> result.put(id, FreezeRecord.sha256(("commitment-" + id).getBytes(StandardCharsets.UTF_8))));
        return result;
    }

    private static Map<String, FreezeRecord.Arm> defaultArms() {
        Map<String, FreezeRecord.Arm> arms = new LinkedHashMap<>();
        arms.put(MINI, new FreezeRecord.Arm(ARM_MINI, List.of(NOTE, PLAN_WORKFLOW, TEACHER, BOARD,
                LONG_EXAM, STUDY_TIP, ASK_COMPANION, CRITIQUE)));
        arms.put(PAID, new FreezeRecord.Arm(ARM_PAID, List.of(INTERVIEW, COLLECTION)));
        arms.put(LUNA, new FreezeRecord.Arm(ARM_NEW, List.of(NOTE, PLAN_WORKFLOW, TEACHER, BOARD, LONG_EXAM,
                STUDY_TIP, INTERVIEW, COLLECTION, ASK_COMPANION, CRITIQUE)));
        return arms;
    }

    private static Map<String, String> defaultRoutes() {
        return new LinkedHashMap<>(Map.of(QUIZ_ROUTE, ARM_MINI, PAID_ROUTE, ARM_PAID, CRITIQUE_ROUTE, ARM_MINI));
    }

    private static List<String> defaultClassA() {
        List<String> templates = List.of(classA("a-note", ClassACaseManifest.Workflow.NOTE_ADAPTIVE, null, ONE_SOURCE_NOTE),
                classA("a-plan", ClassACaseManifest.Workflow.PLAN_ADAPTIVE, null, ONE_SOURCE_NOTE),
                classA("a-teacher", ClassACaseManifest.Workflow.TEACHER_QUIZ, null, ONE_SOURCE_NOTE),
                classA("a-board", ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT, null, ONE_SOURCE_NOTE),
                classA("a-long-d", ClassACaseManifest.Workflow.LONG_EXAM, ClassACaseManifest.Subgroup.DIRECT,
                        ONE_SOURCE_NOTE),
                classA("a-long-p", ClassACaseManifest.Workflow.LONG_EXAM,
                        ClassACaseManifest.Subgroup.LONG_EXAM_POOL, ONE_SOURCE_NOTE),
                classA("a-long-b", ClassACaseManifest.Workflow.LONG_EXAM,
                        ClassACaseManifest.Subgroup.BOARD_EXAM_POOL, ONE_SOURCE_NOTE),
                classA("a-interview", ClassACaseManifest.Workflow.INTERVIEW_PRACTICE, null, ONE_SOURCE_NOTE));
        List<String> rows = new ArrayList<>();
        for (int stem = 0; stem < templates.size(); stem++) {
            int count = stem >= 4 && stem <= 6 ? 10 : 30;
            for (int index = 0; index < count; index++)
                rows.add(copyWithId(templates.get(stem), "caseId", "a-" + stem + "-" + index));
        }
        return List.copyOf(rows);
    }

    private static List<String> defaultClassBPrimary() {
        return classBRows(false);
    }

    private static List<String> defaultClassBReserve() {
        return classBRows(true);
    }

    private static List<String> classBRows(boolean reserve) {
        String prefix = reserve ? "r" : "b";
        List<ClassBCaseManifest.Case> templates = List.of(
                tip(prefix + "-tip", reserve, "Question?"),
                collection(prefix + "-collection", reserve), ask(prefix + "-ask", reserve),
                critique(prefix + "-critique", reserve));
        List<String> rows = new ArrayList<>();
        int[] counts = reserve ? new int[] {30, 30, 30, 30} : new int[] {30, 12, 12, 12};
        for (int role = 0; role < templates.size(); role++) {
            String raw = classB(templates.get(role));
            for (int index = 0; index < counts[role]; index++)
                rows.add(copyWithId(raw, "fixtureId", prefix + "-" + role + "-" + index));
        }
        return List.copyOf(rows);
    }

    private static String copyWithId(String raw, String field, String id) {
        try {
            ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(raw);
            node.put(field, id);
            return IntegritySupport.JSON.writeValueAsString(node);
        } catch (Exception exception) { throw new IllegalStateException(exception); }
    }

    private static String classA(String id, ClassACaseManifest.Workflow workflow,
                                 ClassACaseManifest.Subgroup subgroup, String noteText) {
        var source = new ClassACaseManifest.Source("Cells", noteText, "Boundary", List.of("membrane"),
                List.of("cells"), "Biology", "Biology", null, LearnerLevel.COLLEGE);
        return json(new ClassACaseManifest.Case(id, workflow, "synthetic", LearnerLevel.COLLEGE, null,
                "Biology", false, List.of(source), 2, workflow == ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT
                        ? "mixed" : null, false, subgroup));
    }

    private static ClassBCaseManifest.Case tip(String id, boolean reserve, String question) {
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP, "synthetic", reserve,
                LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest(question, "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null);
    }

    private static ClassBCaseManifest.Case ask(String id, boolean reserve) {
        var companion = new CompanionContent("Overview", "Strategy", "Mistakes", "Resources", List.of(), List.of());
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.ASK_COMPANION, "synthetic", reserve,
                null, null, null, null, companion, List.of(), "Current question?", true, null, null);
    }

    private static ClassBCaseManifest.Case collection(String id, boolean reserve) {
        var context = new CompanionGenerationContext("Collection", ONE_SOURCE_NOTE, "Program", List.of(),
                List.of(new CompanionGenerationContext.CompanionContextItem("Note", ONE_SOURCE_NOTE)));
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.COLLECTION_COMPANION,
                "synthetic", reserve, null, null, List.of(CompanionSection.OVERVIEW), context,
                null, null, null, null, null, null);
    }

    private static ClassBCaseManifest.Case critique(String id, boolean reserve) {
        var question = new ClassBCaseManifest.Question("Interview question?", List.of("A", "B", "C", "D"),
                0, "Concept", "Explanation");
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.INTERVIEW_CRITIQUE,
                "synthetic", reserve, null, null, null, null, null, null, null, null, question, 1);
    }

    private static String classB(ClassBCaseManifest.Case row) { return json(row); }

    private static String json(Object row) {
        try { return IntegritySupport.JSON.writeValueAsString(row); }
        catch (Exception exception) { throw new IllegalStateException(exception); }
    }

    private static String planText(List<String> stems) {
        StringBuilder rows = new StringBuilder();
        Map<String, List<String>> byWorkflow = new LinkedHashMap<>();
        for (int index = 0; index < stems.size(); index++) {
            String comma = index == 0 ? "" : ",";
            rows.append(comma).append("{\"stem\":\"").append(stems.get(index)).append("\",\"count\":")
                    .append(stems.get(index).startsWith("LONG_EXAM_") ? 1 : 3).append('}');
            String workflow = stems.get(index).startsWith("LONG_EXAM_") ? LONG_EXAM : stems.get(index);
            byWorkflow.computeIfAbsent(workflow, ignored -> new ArrayList<>()).add(stems.get(index));
        }
        List<String> expansion = new ArrayList<>();
        byWorkflow.forEach((workflow, priority) -> {
            Map<String, Integer> initial = new LinkedHashMap<>();
            for (String stem : priority) initial.put(stem, stem.equals(priority.getFirst()) ? 3 : 0);
            expansion.add("{\"workflow\":\"" + workflow + "\",\"stemPriority\":" + json(priority)
                    + ",\"initialAllocation\":" + json(initial) + "}");
        });
        return "{\"stems\":[" + rows + "],\"expansion\":[" + String.join(",", expansion) + "]}";
    }

    private Built build(Spec spec) throws Exception {
        Path dir = Files.createDirectories(temp.toRealPath().resolve("rig-" + counter++));
        Path tree = Files.createDirectories(dir.resolve("tree"));
        ObjectNode gates = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(Path.of(REAL_PARAMETERS)));
        spec.parameterEdit.accept(gates);
        Path parameters = dir.resolve("parameters.json");
        Files.write(parameters, IntegritySupport.JSON.writeValueAsBytes(gates));
        if (spec.sidecar == 0) Files.writeString(IntegritySupport.detached(parameters),
                FreezeRecord.sha256(parameters) + NEWLINE);
        else if (spec.sidecar == 1) Files.writeString(IntegritySupport.detached(parameters), "0".repeat(64));
        Path manifestDir = Files.createDirectories(dir.resolve("manifests"));
        Map<String, Path> manifests = new LinkedHashMap<>();
        manifests.put(ROLE_A_PRIMARY, lines(manifestDir.resolve("a-primary.jsonl"), spec.classAPrimary));
        manifests.put(ROLE_A_RESERVE, lines(manifestDir.resolve("a-reserve.jsonl"), spec.classAReserve));
        manifests.put(ROLE_B_PRIMARY, lines(manifestDir.resolve("b-primary.jsonl"), spec.classBPrimary));
        manifests.put(ROLE_B_RESERVE, lines(manifestDir.resolve("b-reserve.jsonl"), spec.classBReserve));
        Path plan = manifestDir.resolve("plan.json");
        Files.writeString(plan, spec.planText == null ? planText(spec.planStems) : spec.planText);
        manifests.put(ROLE_PLAN, plan);
        Map<String, String> pinned = new LinkedHashMap<>();
        manifests.forEach((role, file) -> {
            if (!spec.unpinned.contains(role)) pinned.put(file.toAbsolutePath().toString(), digestOf(file));
        });
        Map<String, String> suites = new LinkedHashMap<>();
        List<String> workflows = List.of(NOTE, PLAN_WORKFLOW, TEACHER, BOARD, LONG_EXAM, STUDY_TIP, INTERVIEW,
                COLLECTION, ASK_COMPANION, CRITIQUE);
        for (int index = 0; index < 10; index++) suites.put("suite" + index, workflows.get(index));
        Map<String, BigDecimal> costs = new LinkedHashMap<>();
        workflows.forEach(workflow -> costs.put(workflow, BigDecimal.ONE));
        FreezeRecord freezeRecord = new FreezeRecord(HEX_A, "b".repeat(64),
                spec.bindParameters ? digestOf(parameters) : "c".repeat(64), pinned,
                Map.of("synthetic-prompt", "d".repeat(64)), spec.arms, spec.routes,
                LocalDate.of(2026, 12, 9), Set.of(), "f".repeat(64), suites, costs, spec.commitments);
        Path freeze = dir.resolve("freeze.json");
        byte[] freezeBytes = FREEZE_JSON.writeValueAsBytes(freezeRecord);
        Files.write(freeze, freezeBytes);
        Files.writeString(IntegritySupport.detached(freeze), FreezeRecord.sha256(freezeBytes));
        Path inventory = dir.resolve("inventory.json");
        Files.writeString(inventory, FreezeInventory.render(new FreezeInventory.Inventory(1, spec.inventoryIds)));
        return new Built(dir, tree, inventory, digestOf(inventory), freeze, parameters, manifests);
    }

    private static Path lines(Path file, List<String> rows) throws Exception {
        Files.writeString(file, rows.isEmpty() ? "" : String.join(NEWLINE, rows) + NEWLINE);
        return file;
    }

    private static String digestOf(Path file) {
        try { return FreezeRecord.sha256(file); }
        catch (Exception exception) { throw new IllegalStateException(exception); }
    }

    private static String changedField(String raw, String field, String value) throws Exception {
        ObjectNode node = (ObjectNode) FREEZE_JSON.readTree(raw);
        node.put(field, value);
        return FREEZE_JSON.writeValueAsString(node);
    }

    private static String changedFlag(String raw, boolean reserve) throws Exception {
        ObjectNode node = (ObjectNode) FREEZE_JSON.readTree(raw);
        node.put("reserve", reserve);
        return FREEZE_JSON.writeValueAsString(node);
    }

    @Test void freezeRejectsWrongPrimaryCountsForBothClasses() throws Exception {
        Spec classA = new Spec();
        classA.classAPrimary = new ArrayList<>(classA.classAPrimary);
        classA.classAPrimary.removeFirst();
        assertThatThrownBy(build(classA)::verify).hasMessageContaining("Manifest counts differ from frozen parameters: " + NOTE);
        Spec classB = new Spec();
        classB.classBPrimary = new ArrayList<>(classB.classBPrimary);
        classB.classBPrimary.removeFirst();
        assertThatThrownBy(build(classB)::verify).hasMessageContaining("Manifest counts differ from frozen parameters: " + STUDY_TIP);
    }

    @Test void freezeRejectsWrongLongExamSubgroupEvenWhenTheTotalIsCorrect() throws Exception {
        Spec spec = new Spec();
        List<String> rows = new ArrayList<>(spec.classAPrimary);
        int index = java.util.stream.IntStream.range(0, rows.size())
                .filter(i -> rows.get(i).contains("\"subgroup\":\"DIRECT\"")).findFirst().orElseThrow();
        rows.set(index, changedField(rows.get(index), "subgroup", "BOARD_EXAM_POOL"));
        spec.classAPrimary = rows;
        assertThatThrownBy(build(spec)::verify).hasMessageContaining("Subgroup allocation differs from freeze: LONG_EXAM/DIRECT");
    }

    @Test void freezeRejectsWrongRoleFlagsAndDuplicateIdsWithoutExposingTheId() throws Exception {
        Spec reserveFlag = new Spec();
        List<String> reserveRows = new ArrayList<>(reserveFlag.classBReserve);
        reserveRows.set(0, changedFlag(reserveRows.get(0), false));
        reserveFlag.classBReserve = reserveRows;
        assertThatThrownBy(build(reserveFlag)::verify).hasMessageContaining("reserve");
        Spec primaryFlag = new Spec();
        List<String> primaryRows = new ArrayList<>(primaryFlag.classBPrimary);
        primaryRows.set(0, changedFlag(primaryRows.get(0), true));
        primaryFlag.classBPrimary = primaryRows;
        assertThatThrownBy(build(primaryFlag)::verify).hasMessageContaining("reserve");
        Spec duplicate = new Spec();
        List<String> repeated = new ArrayList<>(duplicate.classBReserve);
        repeated.set(0, changedField(repeated.get(0), "fixtureId", "SENTINEL_PRIVATE_ID"));
        primaryRows = new ArrayList<>(duplicate.classBPrimary);
        primaryRows.set(0, changedField(primaryRows.get(0), "fixtureId", "SENTINEL_PRIVATE_ID"));
        duplicate.classBPrimary = primaryRows;
        duplicate.classBReserve = repeated;
        assertThatThrownBy(build(duplicate)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Duplicate case across manifest roles")
                .hasMessageNotContaining("SENTINEL_PRIVATE_ID").hasNoCause();
    }

    @Test void freezeRejectsSameClassBFileForBothRoles() throws Exception {
        Built built = build(new Spec());
        Map<String, Path> roles = new LinkedHashMap<>(built.manifests());
        roles.put(ROLE_B_RESERVE, roles.get(ROLE_B_PRIMARY));
        assertThatThrownBy(() -> FreezeInventory.verify(built.inventory(), built.inventoryDigest(), built.freeze(),
                built.parameters(), roles, built.tree()))
                .hasMessage("Class-B primary and reserve roles need different files and content");
    }

    @Test void freezeRejectsSameClassBContentAndReserveCountDrift() throws Exception {
        Built identical = build(new Spec());
        Path primary = identical.manifests().get(ROLE_B_PRIMARY);
        Path reserve = identical.manifests().get(ROLE_B_RESERVE);
        Files.write(reserve, Files.readAllBytes(primary));
        rewriteFreeze(identical, node -> ((ObjectNode) node.path("manifests"))
                .put(reserve.toAbsolutePath().toString(), digestOf(reserve)));
        assertThatThrownBy(identical::verify)
                .hasMessage("Class-B primary and reserve roles need different files and content");
        Spec shortReserve = new Spec();
        shortReserve.classBReserve = new ArrayList<>(shortReserve.classBReserve);
        shortReserve.classBReserve.removeFirst();
        assertThatThrownBy(build(shortReserve)::verify)
                .hasMessageContaining("Manifest counts differ from frozen parameters: " + STUDY_TIP);
    }

    @Test void freezeRejectsDuplicateInsideOneRoleWithoutExposingTheCaseId() throws Exception {
        Spec spec = new Spec();
        List<String> rows = new ArrayList<>(spec.classBPrimary);
        rows.set(0, changedField(rows.get(0), "fixtureId", "SENTINEL_PRIVATE_ID"));
        rows.set(1, changedField(rows.get(1), "fixtureId", "SENTINEL_PRIVATE_ID"));
        spec.classBPrimary = rows;
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Duplicate case across manifest roles")
                .hasMessageNotContaining("SENTINEL_PRIVATE_ID").hasNoCause();
    }

    @Test void freezeRequiresThePreregisteredSpotCountsAndExpansionShape() throws Exception {
        assertThat(ClassAEvidenceAssembler.spotPlan(build(new Spec()).manifests().get(ROLE_PLAN)).stems()
                .values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(18);
        for (String stem : List.of(NOTE, STEM_DIRECT)) {
            Spec spec = new Spec();
            ObjectNode plan = (ObjectNode) FREEZE_JSON.readTree(planText(spec.planStems));
            for (var row : plan.withArray("stems")) if (stem.equals(row.path("stem").asText()))
                ((ObjectNode) row).put("count", stem.equals(NOTE) ? 1 : 3);
            spec.planText = json(plan);
            assertThatThrownBy(build(spec)::verify).hasMessageContaining("Spot-check count differs from preregistration: " + stem);
        }
        for (String mutation : List.of("workflow", "priority", "sum2", "sum4", "keys")) {
            Spec spec = new Spec();
            ObjectNode plan = (ObjectNode) FREEZE_JSON.readTree(planText(spec.planStems));
            ObjectNode expansion = (ObjectNode) plan.withArray("expansion").get(0);
            switch (mutation) {
                case "workflow" -> expansion.put("workflow", "OTHER_WORKFLOW");
                case "priority" -> ((ObjectNode) plan.withArray("expansion").get(4))
                        .withArray("stemPriority").remove(0);
                case "sum2" -> ((ObjectNode) expansion.path("initialAllocation")).put(NOTE, 2);
                case "sum4" -> ((ObjectNode) expansion.path("initialAllocation")).put(NOTE, 4);
                case "keys" -> {
                    ((ObjectNode) expansion.path("initialAllocation")).remove(NOTE);
                    ((ObjectNode) expansion.path("initialAllocation")).put("OTHER_STEM", 3);
                }
                default -> throw new IllegalStateException(mutation);
            }
            spec.planText = json(plan);
            assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                    .hasMessageContaining("Spot-check").hasMessageNotContaining("SENTINEL_PRIVATE_ID");
        }
    }

    @Test void legacyParametersRemainRefusedByTheFrbInventory() throws Exception {
        Built built = build(new Spec());
        Path legacy = built.dir().resolve("legacy-parameters.json");
        Files.copy(Path.of("src/test/java/com/studysnap/backend/benchmark/frozen-route-gates.json"), legacy);
        Files.writeString(IntegritySupport.detached(legacy), FreezeRecord.sha256(legacy));
        assertThatThrownBy(() -> FreezeInventory.verify(built.inventory(), built.inventoryDigest(), built.freeze(),
                legacy, built.manifests(), built.tree()))
                .hasMessage("Parameters are not an FRB file");
    }

    @Test void theOneEightStemPlanAllowsBothBaselineExportScopesAndRejectsWrongScopes() throws Exception {
        Built built = build(new Spec());
        FreezeRecord freeze = FreezeRecord.load(built.freeze());
        Path primary = built.manifests().get(ROLE_A_PRIMARY);
        Set<String> mini = Set.of(NOTE, PLAN_WORKFLOW, TEACHER, BOARD,
                STEM_DIRECT, STEM_POOL, STEM_BOARD_POOL);
        Set<String> paid = Set.of(INTERVIEW);
        assertThat(ClassAEvidenceAssembler.spotPlan(built.manifests().get(ROLE_PLAN)).stems()).hasSize(8);
        ClassAEvidenceAssembler.requireBaselineStemScope(primary, freeze, MINI, mini);
        ClassAEvidenceAssembler.requireBaselineStemScope(primary, freeze, PAID, paid);
        assertThatThrownBy(() -> ClassAEvidenceAssembler.requireBaselineStemScope(primary, freeze,
                MINI, Set.of(NOTE, PLAN_WORKFLOW, TEACHER, BOARD, STEM_DIRECT, STEM_POOL)))
                .hasMessage("Export stems differ from frozen baseline scope");
        assertThatThrownBy(() -> ClassAEvidenceAssembler.requireBaselineStemScope(primary, freeze,
                PAID, Set.of(INTERVIEW, NOTE)))
                .hasMessage("Export stems differ from frozen baseline scope");
    }

    @Test void oneSyntheticFrbFreezePassesBothGuardAndInventoryWithTheRealFrbFilename() throws Exception {
        Built built = build(new Spec());
        Path repoFrb = built.tree().resolve(
                "backend/src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json");
        Files.createDirectories(repoFrb.getParent());
        Files.copy(built.parameters(), repoFrb);
        Path prereg = built.tree().resolve(
                "docs/claude-plans/2026-11-12-v0182-llm-migration-preregistration.md");
        Files.createDirectories(prereg.getParent());
        Files.writeString(prereg, "synthetic preregistration");
        Path mapping = built.tree().resolve("backend/src/test/java/com/studysnap/backend/benchmark/evidence-mapping.json");
        Files.writeString(mapping, "synthetic mapping");
        String promptRole = "backend/src/main/resources/prompts/study-pack-v1/system.txt";
        Path prompt = built.tree().resolve(promptRole);
        Files.createDirectories(prompt.getParent());
        Files.writeString(prompt, "synthetic prompt");
        rewriteFreeze(built, node -> {
            node.put("preregistrationSha256", digestOf(prereg));
            node.put("evidenceMappingSha256", digestOf(mapping));
            node.set("prompts", FREEZE_JSON.valueToTree(Map.of(promptRole, digestOf(prompt))));
        });
        FreezeGuard.verify(built.freeze(), built.tree(), LUNA, ARM_NEW, built.manifests(),
                List.of(NOTE, PLAN_WORKFLOW, TEACHER, BOARD, LONG_EXAM, STUDY_TIP, INTERVIEW,
                        COLLECTION, ASK_COMPANION, CRITIQUE), HEX_A);
        assertThat(built.verify().exportIds()).hasSize(7);
    }

    private static void rewriteFreeze(Built built, Consumer<ObjectNode> edit) throws Exception {
        ObjectNode node = (ObjectNode) FREEZE_JSON.readTree(built.freeze().toFile());
        edit.accept(node);
        byte[] bytes = FREEZE_JSON.writeValueAsBytes(node);
        Files.write(built.freeze(), bytes);
        Files.writeString(IntegritySupport.detached(built.freeze()), FreezeRecord.sha256(bytes));
    }

    private static Map<String, byte[]> snapshot(Path dir) throws Exception {
        Map<String, byte[]> result = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path path : walk.toList())
                result.put(dir.relativize(path).toString(), Files.isRegularFile(path) ? Files.readAllBytes(path) : null);
        }
        return result;
    }

    /** The parameters variant: the paid arm's only class-A workflow is removed, so that arm holds class B only. */
    private static Spec variantWithoutPaidClassA() {
        Spec spec = new Spec();
        spec.parameterEdit = node -> {
            ((ObjectNode) node.get(WORKFLOWS)).remove(INTERVIEW);
            ArrayNode only = ((ObjectNode) node.get(ROUTES).get(PAID_ROUTE)).putArray(WORKFLOWS);
            only.add(COLLECTION);
        };
        spec.arms.put(PAID, new FreezeRecord.Arm(ARM_PAID, List.of(COLLECTION)));
        spec.arms.put(LUNA, new FreezeRecord.Arm(ARM_NEW, List.of(NOTE, PLAN_WORKFLOW, TEACHER, BOARD, LONG_EXAM,
                STUDY_TIP, COLLECTION, ASK_COMPANION, CRITIQUE)));
        List<String> rows = new ArrayList<>(defaultClassA());
        rows.removeIf(row -> row.contains("\"workflow\":\"INTERVIEW_PRACTICE\""));
        spec.classAPrimary = rows;
        spec.planStems = DEFAULT_STEMS.subList(0, 7);
        List<String> ids = new ArrayList<>(SEVEN);
        ids.remove(ID_A_PAID);
        spec.commitments = commitmentsOf(ids);
        spec.inventoryIds = ids;
        return spec;
    }

    private static Spec withCommitments(List<String> ids) {
        Spec spec = new Spec();
        spec.commitments = commitmentsOf(ids);
        return spec;
    }

    private static List<String> without(List<String> ids, String id) {
        List<String> copy = new ArrayList<>(ids);
        copy.remove(id);
        return copy;
    }

    // ---------------------------------------------------------------- inventory text

    @Test void renderParseRoundTripIsCanonicalAndByteStable() {
        FreezeInventory.Inventory inventory = new FreezeInventory.Inventory(1, new ArrayList<>(
                new TreeSet<>(SEVEN)));
        String first = FreezeInventory.render(inventory);
        String second = FreezeInventory.render(inventory);
        assertThat(first).isEqualTo(second).doesNotEndWith(NEWLINE)
                .startsWith("{\"schema\":1,\"exportIds\":[\"CLASS_A:BASELINE_41-LUNA\"");
        assertThat(FreezeInventory.parse(first.getBytes(StandardCharsets.UTF_8))).isEqualTo(inventory);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"schema\":1,\"exportIds\":[\"CLASS_B_PRIMARY\",\"CLASS_A:X-Y\"]}",
            "{\"schema\":1,\"exportIds\":[\"CLASS_A:X-Y\",\"CLASS_A:X-Y\"]}",
            "{\"schema\":1,\"exportIds\":[\"NOT_AN_ID\"]}",
            "{\"schema\":1,\"exportIds\":[\"CLASS_B_RESERVE:lower\"]}",
            "{\"schema\":1,\"exportIds\":[]}",
            "{\"schema\":2,\"exportIds\":[\"CLASS_B_PRIMARY\"]}",
            "{\"schema\":\"1\",\"exportIds\":[\"CLASS_B_PRIMARY\"]}",
            "{\"schema\":1,\"exportIds\":\"CLASS_B_PRIMARY\"}",
            "{\"schema\":1,\"exportIds\":[1]}",
            "{\"schema\":1,\"exportIds\":[\"CLASS_B_PRIMARY\"],\"extra\":true}",
            "{\"exportIds\":[\"CLASS_B_PRIMARY\"]}",
            "{\"exportIds\":[\"CLASS_B_PRIMARY\"],\"schema\":1}",
            "{\"schema\":1,\"exportIds\":[\"CLASS_B_PRIMARY\"]}\n",
            "{ \"schema\": 1, \"exportIds\": [\"CLASS_B_PRIMARY\"] }",
            "{\"schema\":1,\"exportIds\":[\"CLASS_B_PRIMARY\"]} {}",
            "[]",
            "{\"schema\":1,\"schema\":1,\"exportIds\":[\"CLASS_B_PRIMARY\"]}"})
    void refusesEveryNonCanonicalInventoryForm(String text) {
        assertThatThrownBy(() -> FreezeInventory.parse(text.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class);
    }

    @Test void refusesInventoryBytesThatAreNotUtf8() {
        assertThatThrownBy(() -> FreezeInventory.parse(new byte[] {'{', (byte) 0xC3, (byte) 0x28, '}'}))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class);
    }

    @Test void inventoryRecordRefusesUnsortedDuplicateAndOutOfGrammarIdsDirectly() {
        assertThatThrownBy(() -> new FreezeInventory.Inventory(1, List.of(ID_PRIMARY, ID_A_MINI)))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("sorted");
        assertThatThrownBy(() -> new FreezeInventory.Inventory(1, List.of(ID_PRIMARY, ID_PRIMARY)))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("unique");
        assertThatThrownBy(() -> new FreezeInventory.Inventory(1, List.of("CLASS_A:X")))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("grammar");
    }

    // ---------------------------------------------------------------- verify: the real design

    @Test void passesForTheRealDesignWithExactlySevenDerivedIds() throws Exception {
        Built built = build(new Spec());
        FreezeInventory.Verified verified = built.verify();
        assertThat(verified.exportIds()).containsExactlyElementsOf(new TreeSet<>(SEVEN));
        assertThat(verified.exportIds()).hasSize(7);
        assertThat(verified.nonReserveExportIds()).containsExactly(ID_A_PAID, ID_A_MINI, ID_PRIMARY);
        assertThat(verified.reserveExportIds()).containsExactly(ID_ASK, ID_COMPANION, ID_CRITIQUE, ID_TIP);
        assertThat(verified.classAPairArms()).containsExactly(PAID, MINI);
        assertThat(verified.classBWorkflows()).containsExactly(ASK_COMPANION, COLLECTION, CRITIQUE, STUDY_TIP);
        assertThat(verified.inventorySha256()).isEqualTo(built.inventoryDigest());
        assertThat(verified.freezeSha256()).isEqualTo(digestOf(built.freeze()));
        assertThat(verified.parametersSha256()).isEqualTo(digestOf(built.parameters()));
    }

    @Test void theRealParametersDeriveTheSevenIdsIndependentlyOfTheOwnerFiles() throws Exception {
        Built built = build(new Spec());
        ObjectNode gates = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(built.parameters()));
        assertThat(gates.get(FRB).get(CLASS_B_FIELD)).hasSize(4);
        assertThat(built.verify().exportIds()).containsExactlyInAnyOrderElementsOf(SEVEN);
    }

    @Test void verifyWritesNothingAndModifiesNoInput() throws Exception {
        Built built = build(new Spec());
        Map<String, byte[]> before = snapshot(built.dir());
        built.verify();
        Map<String, byte[]> after = snapshot(built.dir());
        assertThat(after.keySet()).isEqualTo(before.keySet());
        before.forEach((name, bytes) -> assertThat(after.get(name)).isEqualTo(bytes));
    }

    // ---------------------------------------------------------------- step 1: the inventory file

    @Test void refusesADigestDifferingByOneCharacterAndAMalformedDigest() throws Exception {
        Built built = build(new Spec());
        String digest = built.inventoryDigest();
        String flipped = digest.substring(0, 63) + (digest.charAt(63) == '0' ? '1' : '0');
        assertThatThrownBy(() -> FreezeInventory.verify(built.inventory(), flipped, built.freeze(),
                built.parameters(), built.manifests(), built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("digest differs");
        assertThatThrownBy(() -> FreezeInventory.verify(built.inventory(), digest.toUpperCase(), built.freeze(),
                built.parameters(), built.manifests(), built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("lowercase");
        assertThatThrownBy(() -> FreezeInventory.verify(built.inventory(), null, built.freeze(),
                built.parameters(), built.manifests(), built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class);
    }

    @Test void refusesAMissingFileAndADirectory() throws Exception {
        Built built = build(new Spec());
        assertThatThrownBy(() -> FreezeInventory.verify(built.dir().resolve("absent.json"), built.inventoryDigest(),
                built.freeze(), built.parameters(), built.manifests(), built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("regular file");
        assertThatThrownBy(() -> FreezeInventory.verify(built.tree(), built.inventoryDigest(),
                built.freeze(), built.parameters(), built.manifests(), built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("regular file");
    }

    @Test void refusesAnInventoryInsideTheWorkingTree() throws Exception {
        Built built = build(new Spec());
        Path inside = built.tree().resolve("inventory.json");
        Files.copy(built.inventory(), inside);
        assertThatThrownBy(() -> FreezeInventory.verify(inside, built.inventoryDigest(), built.freeze(),
                built.parameters(), built.manifests(), built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("outside the working tree");
    }

    @Test void refusesParentTraversalInsideAndOutsideTheTree() throws Exception {
        Built built = build(new Spec());
        Path inside = built.tree().resolve("inventory.json");
        Files.copy(built.inventory(), inside);
        Files.createDirectories(built.tree().resolve("sub"));
        Path throughInside = built.tree().resolve("sub").resolve("..").resolve("inventory.json");
        Path throughOutside = built.tree().resolve("sub").resolve("..").resolve("..").resolve("inventory.json");
        for (Path path : List.of(throughInside, throughOutside))
            assertThatThrownBy(() -> FreezeInventory.verify(path, built.inventoryDigest(), built.freeze(),
                    built.parameters(), built.manifests(), built.tree()))
                    .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                    .hasMessageContaining("Parent traversal");
    }

    @Test void refusesASymlinkFromOutsideThatPointsIntoTheTree() throws Exception {
        Built built = build(new Spec());
        Path inside = built.tree().resolve("inventory.json");
        Files.copy(built.inventory(), inside);
        Path link = built.dir().resolve("link.json");
        Files.createSymbolicLink(link, inside);
        assertThatThrownBy(() -> FreezeInventory.verify(link, built.inventoryDigest(), built.freeze(),
                built.parameters(), built.manifests(), built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("outside the working tree");
    }

    @Test void refusesAnInventoryInsideATreeNamedThroughASymlinkedRoot() throws Exception {
        Built built = build(new Spec());
        Path inside = built.tree().resolve("inventory.json");
        Files.copy(built.inventory(), inside);
        Path linkedRoot = built.dir().resolve("linked-tree");
        Files.createSymbolicLink(linkedRoot, built.tree());
        Path viaLink = linkedRoot.resolve("inventory.json");
        assertThatThrownBy(() -> FreezeInventory.verify(viaLink, built.inventoryDigest(), built.freeze(),
                built.parameters(), built.manifests(), linkedRoot))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("outside the working tree");
        assertThatThrownBy(() -> FreezeInventory.verify(inside, built.inventoryDigest(), built.freeze(),
                built.parameters(), built.manifests(), linkedRoot))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("outside the working tree");
    }

    @Test void refusesANonCanonicalInventoryFileWithItsOwnDigest() throws Exception {
        Built built = build(new Spec());
        Path reindented = built.dir().resolve("pretty.json");
        Files.writeString(reindented, FreezeInventory.render(new FreezeInventory.Inventory(1, SEVEN.stream()
                .sorted().toList())) + NEWLINE);
        assertThatThrownBy(() -> FreezeInventory.verify(reindented, digestOf(reindented), built.freeze(),
                built.parameters(), built.manifests(), built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("canonical");
    }

    // ---------------------------------------------------------------- step 2: the freeze

    @Test void refusesAFreezeWithNoPlacementCommitments() throws Exception {
        Spec spec = new Spec();
        spec.commitments = null;
        Built built = build(spec);
        assertThatThrownBy(built::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("no placement commitments");
    }

    @Test void refusesAFreezeThatCannotBeLoaded() throws Exception {
        Built built = build(new Spec());
        Files.writeString(IntegritySupport.detached(built.freeze()), "0".repeat(64));
        assertThatThrownBy(built::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Freeze cannot be loaded");
    }

    // ---------------------------------------------------------------- step 3: the executable-arm refusal

    @Test void refusesAFreezeDeclaringAnExecutableArmBeforeAnyOtherComparison() throws Exception {
        for (String arm : List.of(SPECIAL_ARM, SPECIAL_ARM_SHORT)) {
            Spec spec = new Spec();
            spec.arms.put(arm, new FreezeRecord.Arm("synthetic-x", List.of(NOTE)));
            spec.arms.put("OTHER", new FreezeRecord.Arm("synthetic-y", List.of(NOTE)));
            spec.parameterEdit = node -> node.remove(FRB);
            spec.bindParameters = false;
            spec.commitments = commitmentsOf(List.of(ID_PRIMARY));
            spec.classAReserve = List.of(classA("x", ClassACaseManifest.Workflow.NOTE_ADAPTIVE, null, "t"));
            Built built = build(spec);
            assertThatThrownBy(built::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                    .hasMessage(REFUSAL);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLASS_A:SOL_X-LUNA", "CLASS_A:sol_x-LUNA", "CLASS_A:Sol-LUNA",
            "CLASS_A:BASELINE_MINI-SOL_ROUTE", "CLASS_A:BASELINE_MINI-sol_route", "CLASS_A:BASELINE_MINI-Sol"})
    void refusesACommitmentIdNamingAnExecutableArmInEveryFormBeforeTheArmTable(String id) throws Exception {
        List<String> ids = new ArrayList<>(SEVEN);
        ids.add(id);
        Spec spec = withCommitments(ids);
        spec.arms.put("OTHER", new FreezeRecord.Arm("synthetic-y", List.of(NOTE)));
        spec.parameterEdit = node -> node.remove(FRB);
        Built built = build(spec);
        assertThatThrownBy(built::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessage(REFUSAL);
    }

    @Test void theArmRefusalIsPrefixBasedAndCaseSensitiveLikeTheArmPlan() throws Exception {
        Spec prefixed = new Spec();
        prefixed.arms.put("SOLID", new FreezeRecord.Arm("synthetic-y", List.of(NOTE)));
        assertThatThrownBy(build(prefixed)::verify).hasMessage(REFUSAL);
        Spec lower = new Spec();
        lower.arms.put("sol_x", new FreezeRecord.Arm("synthetic-y", List.of(NOTE)));
        assertThatThrownBy(build(lower)::verify).hasMessageContaining("Freeze arms must be exactly");
    }

    @Test void theInventoryAndFreezeChecksComeBeforeTheRefusal() throws Exception {
        Spec spec = new Spec();
        spec.arms.put(SPECIAL_ARM, new FreezeRecord.Arm("synthetic-x", List.of(NOTE)));
        Built built = build(spec);
        String digest = built.inventoryDigest();
        String flipped = digest.substring(0, 63) + (digest.charAt(63) == '0' ? '1' : '0');
        assertThatThrownBy(() -> FreezeInventory.verify(built.inventory(), flipped, built.freeze(),
                built.parameters(), built.manifests(), built.tree()))
                .hasMessageContaining("digest differs");
        Files.writeString(IntegritySupport.detached(built.freeze()), "0".repeat(64));
        assertThatThrownBy(built::verify).hasMessageContaining("Freeze cannot be loaded");
    }

    // ---------------------------------------------------------------- step 4: the parameters

    @Test void refusesANonFrbParametersFileEvenWhenItsDigestIsBoundToTheFreeze() throws Exception {
        Spec spec = new Spec();
        spec.parameterEdit = node -> node.remove(FRB);
        Built built = build(spec);
        assertThatThrownBy(built::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("not an FRB file");
    }

    @Test void refusesAParametersFileWhoseDigestDiffersFromTheFreeze() throws Exception {
        Spec spec = new Spec();
        spec.bindParameters = false;
        Built built = build(spec);
        assertThatThrownBy(built::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Parameters digest differs from the freeze");
    }

    @Test void refusesParametersWithAWrongOrMissingDetachedDigestAndRepositoryPaths() throws Exception {
        Spec wrong = new Spec();
        wrong.sidecar = 1;
        assertThatThrownBy(build(wrong)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Parameters cannot be loaded");
        Spec missing = new Spec();
        missing.sidecar = 2;
        assertThatThrownBy(build(missing)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Parameters cannot be loaded");
        Built built = build(new Spec());
        Path inTree = Path.of(REAL_PARAMETERS);
        assertThatThrownBy(() -> FreezeInventory.verify(built.inventory(), built.inventoryDigest(), built.freeze(),
                inTree, built.manifests(), built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Parameters cannot be loaded");
    }

    @Test void checksTheParametersBeforeTheArmTable() throws Exception {
        Spec spec = new Spec();
        spec.arms.put("OTHER", new FreezeRecord.Arm("synthetic-y", List.of(NOTE)));
        spec.parameterEdit = node -> node.remove(FRB);
        Built built = build(spec);
        assertThatThrownBy(built::verify).hasMessageContaining("not an FRB file");
    }

    // ---------------------------------------------------------------- step 5: the arm table

    @Test void refusesAnArmKeyOutsideTheThreeFrozenArms() throws Exception {
        Spec spec = new Spec();
        spec.arms.put("OTHER", new FreezeRecord.Arm("synthetic-y", List.of(NOTE)));
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Freeze arms must be exactly");
    }

    @Test void refusesAMissingNewArm() throws Exception {
        Spec spec = new Spec();
        spec.arms.remove(LUNA);
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Freeze arms must be exactly");
    }

    @Test void refusesAnArmNotCoveringAllFrozenWorkflows() throws Exception {
        Spec spec = new Spec();
        spec.arms.put(LUNA, new FreezeRecord.Arm(ARM_NEW, List.of(NOTE, PLAN_WORKFLOW)));
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("must cover all frozen workflows");
    }

    @Test void refusesAnArmHoldingTheWrongWorkflows() throws Exception {
        Spec spec = new Spec();
        spec.arms.put(PAID, new FreezeRecord.Arm(ARM_PAID, List.of(INTERVIEW)));
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("omits or adds frozen workflows");
    }

    @Test void refusesSwappedArmRouteAssignments() throws Exception {
        Spec spec = new Spec();
        spec.arms.put(MINI, new FreezeRecord.Arm(ARM_PAID, spec.arms.get(MINI).workflows()));
        spec.arms.put(PAID, new FreezeRecord.Arm(ARM_MINI, spec.arms.get(PAID).workflows()));
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Freeze arm table is invalid").hasCauseInstanceOf(ArmPlan.WrongBaseline.class);
    }

    @Test void refusesRouteAssignmentsWhoseKeysDifferFromTheParametersRoutes() throws Exception {
        Spec spec = new Spec();
        spec.routes.put("EXTRA_ROUTE", ARM_MINI);
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("route assignments differ from the parameters routes");
        Spec fewer = new Spec();
        fewer.routes.remove(CRITIQUE_ROUTE);
        assertThatThrownBy(build(fewer)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("route assignments differ from the parameters routes");
    }

    @Test void checksTheArmTableBeforeTheManifests() throws Exception {
        Spec spec = new Spec();
        spec.arms.put("OTHER", new FreezeRecord.Arm("synthetic-y", List.of(NOTE)));
        Built built = build(spec);
        Files.writeString(built.manifests().get(ROLE_A_RESERVE), "tampered");
        assertThatThrownBy(built::verify).hasMessageContaining("Freeze arms must be exactly");
    }

    // ---------------------------------------------------------------- step 6: the manifests

    @ParameterizedTest
    @ValueSource(strings = {"classA.primary", "classA.reserve", "classB.primary", "classB.reserve"})
    void refusesATamperedManifestForEachRole(String role) throws Exception {
        Built built = build(new Spec());
        Files.writeString(built.manifests().get(role), "tampered" + NEWLINE, java.nio.file.StandardOpenOption.APPEND);
        assertThatThrownBy(built::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("digest differs: " + role);
    }

    @ParameterizedTest
    @ValueSource(strings = {"classA.primary", "classA.reserve", "classB.primary", "classB.reserve"})
    void refusesAMissingManifestRole(String role) throws Exception {
        Built built = build(new Spec());
        Map<String, Path> fewer = new LinkedHashMap<>(built.manifests());
        fewer.remove(role);
        assertThatThrownBy(() -> FreezeInventory.verify(built.inventory(), built.inventoryDigest(), built.freeze(),
                built.parameters(), fewer, built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("role missing or not a file: " + role);
    }

    @ParameterizedTest
    @ValueSource(strings = {"classA.primary", "classA.reserve", "classB.primary", "classB.reserve"})
    void refusesAManifestTheFreezeDoesNotPin(String role) throws Exception {
        Spec spec = new Spec();
        spec.unpinned = Set.of(role);
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("not pinned by the freeze or its digest differs: " + role);
    }

    @Test void refusesAnAbsentManifestRoleMap() throws Exception {
        Built built = build(new Spec());
        assertThatThrownBy(() -> FreezeInventory.verify(built.inventory(), built.inventoryDigest(), built.freeze(),
                built.parameters(), null, built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("Manifest roles required");
    }

    @Test void refusesAnyClassAReserveRowUnderFrb() throws Exception {
        Spec spec = new Spec();
        spec.classAReserve = List.of(classA("a-reserve-1", ClassACaseManifest.Workflow.NOTE_ADAPTIVE, null,
                ONE_SOURCE_NOTE));
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Class-A reserve manifest must be empty");
        Spec blank = new Spec();
        blank.classAReserve = List.of("");
        assertThatThrownBy(build(blank)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Class-A reserve manifest must be empty");
    }

    @Test void refusesAFrozenClassAPrimaryRowCarryingAnArmLabelWithoutQuotingIt() throws Exception {
        Spec spec = new Spec();
        List<String> rows = new ArrayList<>(spec.classAPrimary);
        rows.set(1, classA("a-leaky", ClassACaseManifest.Workflow.PLAN_ADAPTIVE, null, LEAK_TEXT));
        spec.classAPrimary = rows;
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("fails the leak screen").hasMessageContaining(ROLE_A_PRIMARY)
                .hasMessageContaining("a-leaky").hasMessageContaining("sources[0].noteText")
                .hasMessageContaining("CONTENT_IDENTITY").hasMessageNotContaining(PAID);
    }

    @Test void refusesAFrozenClassBPrimaryRowCarryingAnArmLabelWithoutQuotingIt() throws Exception {
        Spec spec = new Spec();
        List<String> rows = new ArrayList<>(spec.classBPrimary);
        rows.set(0, classB(tip("b-leaky", false, LEAK_TEXT)));
        spec.classBPrimary = rows;
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("fails the leak screen").hasMessageContaining(ROLE_B_PRIMARY)
                .hasMessageContaining("b-leaky").hasMessageContaining("incorrectQuestions")
                .hasMessageContaining("CONTENT_IDENTITY").hasMessageNotContaining(PAID);
    }

    @Test void refusesAFrozenClassBReserveRowCarryingAnArmLabelWithoutQuotingIt() throws Exception {
        Spec spec = new Spec();
        List<String> rows = new ArrayList<>(spec.classBReserve);
        rows.set(0, classB(tip("r-leaky", true, LEAK_TEXT)));
        spec.classBReserve = rows;
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("fails the leak screen").hasMessageContaining(ROLE_B_RESERVE)
                .hasMessageContaining("r-leaky").hasMessageNotContaining(PAID);
    }

    @Test void refusesAnUnparseableFrozenRowWithoutQuotingIt() throws Exception {
        Spec spec = new Spec();
        List<String> rows = new ArrayList<>(spec.classBReserve);
        rows.add("{\"fixtureId\":\"secret-id\",\"workflow\":");
        spec.classBReserve = rows;
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessage("A frozen manifest row cannot be parsed").hasNoCause()
                .hasMessageNotContaining("secret-id");
        Spec shaped = new Spec();
        List<String> primary = new ArrayList<>(shaped.classBPrimary);
        primary.set(0, "{\"fixtureId\":\"x\",\"unknownField\":\"" + LEAK_TEXT + "\"}");
        shaped.classBPrimary = primary;
        assertThatThrownBy(build(shaped)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageNotContaining(PAID).hasMessageContaining("Invalid reserve flag");
    }

    @Test void refusesAClassARowOutsideTheClassASet() throws Exception {
        Spec toClassB = new Spec();
        toClassB.parameterEdit = node -> ((ArrayNode) node.get(FRB).get(CLASS_B_FIELD)).add(NOTE);
        assertThatThrownBy(build(toClassB)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("outside the class-A set");
    }

    @Test void refusesAClassBRowOutsideTheClassBSet() throws Exception {
        Spec spec = new Spec();
        spec.parameterEdit = node -> {
            ArrayNode only = ((ObjectNode) node.get(FRB)).putArray(CLASS_B_FIELD);
            only.add(STUDY_TIP).add(COLLECTION).add(CRITIQUE);
        };
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("outside the class-B set");
    }

    @Test void checksTheManifestsBeforeTheSetEquality() throws Exception {
        Spec spec = withCommitments(without(SEVEN, ID_TIP));
        spec.classAReserve = List.of("");
        assertThatThrownBy(build(spec)::verify).hasMessageContaining("Class-A reserve manifest must be empty");
    }

    // ---------------------------------------------------------------- step 6: the spot-check plan stems

    @Test void acceptsAPlanWhoseStemsEqualTheFrozenClassAStems() throws Exception {
        Built built = build(new Spec());
        assertThat(built.verify().exportIds()).hasSize(7);
    }

    @Test void refusesAPlanMissingAFrozenStem() throws Exception {
        Spec spec = new Spec();
        spec.planStems = DEFAULT_STEMS.subList(0, 7);
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("lacks the frozen stem: " + INTERVIEW);
    }

    @Test void refusesAPlanNamingAnExtraStem() throws Exception {
        Spec spec = new Spec();
        List<String> stems = new ArrayList<>(DEFAULT_STEMS);
        stems.add("EXTRA_STEM");
        spec.planStems = stems;
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("outside the frozen class-A set: EXTRA_STEM");
        Spec classB = new Spec();
        List<String> withClassB = new ArrayList<>(DEFAULT_STEMS);
        withClassB.add(STUDY_TIP);
        classB.planStems = withClassB;
        assertThatThrownBy(build(classB)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("outside the frozen class-A set: " + STUDY_TIP);
    }

    @Test void refusesAPlanThatNamesASubgroupedWorkflowByItsBareNameOrDropsOneSubgroupStem() throws Exception {
        Spec bare = new Spec();
        List<String> stems = new ArrayList<>(DEFAULT_STEMS.subList(0, 4));
        stems.add(LONG_EXAM);
        stems.add(INTERVIEW);
        bare.planStems = stems;
        assertThatThrownBy(build(bare)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("lacks the frozen stem: " + STEM_BOARD_POOL);
        Spec dropped = new Spec();
        dropped.planStems = without(DEFAULT_STEMS, STEM_BOARD_POOL);
        assertThatThrownBy(build(dropped)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("lacks the frozen stem: " + STEM_BOARD_POOL);
        Spec extraBare = new Spec();
        List<String> both = new ArrayList<>(DEFAULT_STEMS);
        both.add(LONG_EXAM);
        extraBare.planStems = both;
        assertThatThrownBy(build(extraBare)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("outside the frozen class-A set: " + LONG_EXAM);
    }

    @Test void refusesAPlanWhoseBytesChangedAfterTheFreezePinnedIt() throws Exception {
        Built built = build(new Spec());
        Files.writeString(built.manifests().get(ROLE_PLAN), NEWLINE, java.nio.file.StandardOpenOption.APPEND);
        assertThatThrownBy(built::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("digest differs: " + ROLE_PLAN);
    }

    @Test void refusesAnEmptyClassAPrimaryManifestBecauseThePlanStemsThenHaveNothingToEqual() throws Exception {
        Spec spec = new Spec();
        spec.classAPrimary = List.of();
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Spot-check plan names a stem outside the frozen class-A set");
        Spec planless = new Spec();
        planless.classAPrimary = List.of();
        planless.planText = "{\"stems\":[],\"expansion\":[]}";
        assertThatThrownBy(build(planless)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Spot-check plan cannot be read");
    }

    @Test void refusesAPlanThatIsMissingUnpinnedOrUnreadable() throws Exception {
        Built built = build(new Spec());
        Map<String, Path> fewer = new LinkedHashMap<>(built.manifests());
        fewer.remove(ROLE_PLAN);
        assertThatThrownBy(() -> FreezeInventory.verify(built.inventory(), built.inventoryDigest(), built.freeze(),
                built.parameters(), fewer, built.tree()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("role missing or not a file: " + ROLE_PLAN);
        Spec unpinned = new Spec();
        unpinned.unpinned = Set.of(ROLE_PLAN);
        assertThatThrownBy(build(unpinned)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("not pinned by the freeze or its digest differs: " + ROLE_PLAN);
        Spec garbage = new Spec();
        garbage.planText = "{\"stems\":[]}";
        assertThatThrownBy(build(garbage)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Spot-check plan cannot be read");
    }

    // ---------------------------------------------------------------- steps 7 and 8: derived set equality

    @ParameterizedTest
    @ValueSource(strings = {ID_A_MINI, ID_A_PAID, ID_PRIMARY, ID_TIP, ID_COMPANION, ID_ASK, ID_CRITIQUE})
    void refusesEachDerivedIdMissingFromTheFreeze(String id) throws Exception {
        Spec spec = withCommitments(without(SEVEN, id));
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessage("Export id missing from freeze: " + id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLASS_B_RESERVE:OTHER_WORKFLOW", "CLASS_A:BASELINE_MINI-OTHER", "CLASS_A:OTHER-LUNA"})
    void refusesAnExtraFreezeIdTheDerivationDoesNotProduce(String id) throws Exception {
        List<String> ids = new ArrayList<>(SEVEN);
        ids.add(id);
        assertThatThrownBy(build(withCommitments(ids))::verify)
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessage("Export id not derived from the freeze: " + id + " (extra in freeze)");
    }

    @ParameterizedTest
    @ValueSource(strings = {ID_A_MINI, ID_A_PAID, ID_PRIMARY, ID_TIP, ID_COMPANION, ID_ASK, ID_CRITIQUE})
    void refusesAnInventoryMissingADerivedId(String id) throws Exception {
        Spec spec = new Spec();
        spec.inventoryIds = without(SEVEN, id).stream().sorted().toList();
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessage("Export id missing from inventory: " + id);
    }

    @Test void refusesAnInventoryWithAnExtraId() throws Exception {
        Spec spec = new Spec();
        List<String> ids = new ArrayList<>(SEVEN);
        ids.add("CLASS_B_RESERVE:OTHER_WORKFLOW");
        spec.inventoryIds = ids.stream().sorted().toList();
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessage("Export id not derived from the freeze: CLASS_B_RESERVE:OTHER_WORKFLOW (extra in inventory)");
    }

    @Test void refusesAFreezeWithOneIdSwappedForAnotherOfTheSameCount() throws Exception {
        List<String> ids = new ArrayList<>(without(SEVEN, ID_TIP));
        ids.add("CLASS_B_RESERVE:OTHER_WORKFLOW");
        assertThatThrownBy(build(withCommitments(ids))::verify)
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessage("Export id missing from freeze: " + ID_TIP);
    }

    @Test void theParametersVariantDerivesNoPaidClassAIdAndRefusesAFreezeThatCarriesIt() throws Exception {
        Built built = build(variantWithoutPaidClassA());
        FreezeInventory.Verified verified = built.verify();
        assertThat(verified.exportIds()).hasSize(6).doesNotContain(ID_A_PAID).contains(ID_A_MINI);
        assertThat(verified.classAPairArms()).containsExactly(MINI);
        Spec carried = variantWithoutPaidClassA();
        carried.commitments = commitmentsOf(SEVEN);
        assertThatThrownBy(build(carried)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessage("Export id not derived from the freeze: " + ID_A_PAID + " (extra in freeze)");
        Spec listed = variantWithoutPaidClassA();
        listed.inventoryIds = SEVEN;
        assertThatThrownBy(build(listed)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessage("Export id not derived from the freeze: " + ID_A_PAID + " (extra in inventory)");
    }

    @Test void emptyClassBRolesCannotPretendToBeDistinctFrozenContent() throws Exception {
        Spec spec = new Spec();
        spec.parameterEdit = node -> ((ObjectNode) node.get(FRB)).putArray(CLASS_B_FIELD);
        spec.classBPrimary = List.of();
        spec.classBReserve = List.of();
        spec.commitments = commitmentsOf(List.of(ID_A_PAID, ID_A_MINI));
        spec.inventoryIds = List.of(ID_A_PAID, ID_A_MINI);
        assertThatThrownBy(build(spec)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Class-B primary and reserve roles need different files and content");
        Spec extra = new Spec();
        extra.parameterEdit = spec.parameterEdit;
        extra.classBPrimary = List.of();
        extra.classBReserve = List.of();
        extra.commitments = commitmentsOf(List.of(ID_A_PAID, ID_A_MINI, ID_PRIMARY));
        assertThatThrownBy(build(extra)::verify).isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("Class-B primary and reserve roles need different files and content");
    }

    @Test void theFreezeIsComparedBeforeTheInventory() throws Exception {
        Spec spec = withCommitments(without(SEVEN, ID_TIP));
        spec.inventoryIds = without(SEVEN, ID_ASK).stream().sorted().toList();
        assertThatThrownBy(build(spec)::verify).hasMessage("Export id missing from freeze: " + ID_TIP);
    }

    // ---------------------------------------------------------------- later stages and construction

    @Test void requireFreezeUnchangedPassesForTheRecordedDigestAndRefusesAOneByteChange() throws Exception {
        Built built = build(new Spec());
        String recorded = built.verify().freezeSha256();
        FreezeInventory.requireFreezeUnchanged(built.freeze(), recorded);
        rewriteFreeze(built, node -> node.put("ownerApprovalDate", "2026-12-10"));
        assertThatThrownBy(() -> FreezeInventory.requireFreezeUnchanged(built.freeze(), recorded))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class)
                .hasMessageContaining("differs from the recorded digest");
    }

    @Test void requireFreezeUnchangedRefusesMalformedInputs() throws Exception {
        Built built = build(new Spec());
        String recorded = digestOf(built.freeze());
        assertThatThrownBy(() -> FreezeInventory.requireFreezeUnchanged(built.freeze(), recorded.toUpperCase()))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class);
        assertThatThrownBy(() -> FreezeInventory.requireFreezeUnchanged(built.freeze(), null))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class);
        assertThatThrownBy(() -> FreezeInventory.requireFreezeUnchanged(built.dir().resolve("absent.json"), recorded))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("Cannot read");
    }

    @Test void alphaMustEqualOneHundredthByValue() {
        FreezeInventory.requirePredeclaredAlpha(Rational.of(1, 100));
        FreezeInventory.requirePredeclaredAlpha(Rational.of(2, 200));
        FreezeInventory.requirePredeclaredAlpha(Rational.of(7, 700));
        for (Rational other : List.of(Rational.of(1, 50), Rational.of(1, 101), Rational.of(2, 100),
                Rational.of(99, 10000), Rational.of(0, 1), Rational.of(1, 1)))
            assertThatThrownBy(() -> FreezeInventory.requirePredeclaredAlpha(other))
                    .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class).hasMessageContaining("1/100");
        assertThatThrownBy(() -> FreezeInventory.requirePredeclaredAlpha(null))
                .isInstanceOf(FreezeInventory.InvalidFreezeInventory.class);
    }

    @Test void verifiedCannotBeConstructedOutsideVerify() {
        assertThat(Modifier.isFinal(FreezeInventory.Verified.class.getModifiers())).isTrue();
        Constructor<?>[] constructors = FreezeInventory.Verified.class.getDeclaredConstructors();
        assertThat(constructors).isNotEmpty();
        for (Constructor<?> constructor : constructors)
            assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue();
    }

    @Test void theHandlesAreImmutable() throws Exception {
        FreezeInventory.Verified verified = build(new Spec()).verify();
        assertThatThrownBy(() -> verified.exportIds().add("CLASS_B_PRIMARY"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> verified.reserveExportIds().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
