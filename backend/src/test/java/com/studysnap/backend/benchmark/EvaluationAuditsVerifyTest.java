package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Brief 5g-2b tests for {@code EvaluationAudits.verifySummary}. The fixture is a COPY of the one in
 * EvaluationAuditsTest (that class is not edited): a freeze that passes {@code FreezeInventory.verify} (seven
 * distinct placement commitments, five pinned manifest roles, a copy of the real FRB parameters with a digest
 * sidecar) and REAL sealed, locked and opened exports whose sidecars bind that freeze; the summary under test is
 * written by the real {@code EvaluationAudits.run}. Every negative test starts from a summary that verifies (the
 * no-edit forgery is asserted to verify) and changes ONE thing. The only key openings and seals in this change
 * live in this test class. Names containing a banned word appear only where the real grammar requires them: the
 * arm names BASELINE_MINI, BASELINE_41 and LUNA, the export ids built from them, and the class-B arm labels
 * ClassBScoreAggregator.Arm.BASELINE and CANDIDATE used by the copied exporter calls.
 */
class EvaluationAuditsVerifyTest {
    private static final String MINI = "BASELINE_MINI";
    private static final String PAID = "BASELINE_41";
    private static final String LUNA = "LUNA";
    private static final String ID_A_MINI = "CLASS_A:BASELINE_MINI-LUNA";
    private static final String ID_A_PAID = "CLASS_A:BASELINE_41-LUNA";
    private static final String ID_PRIMARY = "CLASS_B_PRIMARY";
    private static final String ID_TIP = "CLASS_B_RESERVE:STUDY_TIP";
    private static final String ID_ASK = "CLASS_B_RESERVE:ASK_COMPANION";
    private static final String ID_COMPANION = "CLASS_B_RESERVE:COLLECTION_COMPANION";
    private static final String ID_CRITIQUE = "CLASS_B_RESERVE:INTERVIEW_CRITIQUE";
    private static final List<String> SEVEN = List.of(ID_A_MINI, ID_A_PAID, ID_PRIMARY, ID_ASK, ID_COMPANION,
            ID_CRITIQUE, ID_TIP);
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String PLAN = "PLAN_ADAPTIVE";
    private static final String TEACHER = "TEACHER_QUIZ";
    private static final String BOARD = "BOARD_EXAM";
    private static final String LONG_EXAM = "LONG_EXAM";
    private static final String INTERVIEW = "INTERVIEW_GENERATION";
    private static final String STUDY_TIP = "STUDY_TIP";
    private static final String ASK_COMPANION = "ASK_COMPANION";
    private static final String COLLECTION = "COLLECTION_COMPANION";
    private static final String CRITIQUE = "INTERVIEW_CRITIQUE";
    private static final String PAID_ROUTE = "PAID_INTERACTIVE";
    private static final String QUIZ_ROUTE = "INTERACTIVE_QUIZ";
    private static final String CRITIQUE_ROUTE = "CRITIQUE";
    private static final String ARM_NEW = "synthetic-new";
    private static final String ARM_MINI = "synthetic-mini";
    private static final String ARM_PAID = "synthetic-paid";
    private static final String HEX_A = "a".repeat(40);
    private static final String REAL_PARAMETERS =
            "src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json";
    private static final String NEWLINE = "\n";
    private static final String NOTE_TEXT = "A membrane is a boundary around a cell.";
    private static final String PACKETS = "packets";
    private static final String ARM_FILE = "arm.jsonl";
    private static final String VERIFIED = "VERIFIED";
    private static final String FREEZE = "FREEZE";
    private static final String PLAN_STEMS = "stems";
    private static final ObjectMapper FREEZE_JSON = new ObjectMapper().findAndRegisterModules();
    private static final Rational ALPHA = Rational.of(1, 100);

    @TempDir Path temp;
    private int counter;

    // ---------------------------------------------------------------- fixture

    private static final class Spec {
        int tips = 2;
        String newArmString = ARM_NEW;
    }

    private record Rig(Path dir, Path tree, Path freeze, String freezeSha, Map<String, Path> manifests,
                       Map<String, PlacementSecret> secrets, FreezeInventory.Verified verified,
                       List<ClassACaseManifest.Case> aMini, List<ClassACaseManifest.Case> aPaid,
                       List<ClassBCaseManifest.Case> bPrimary, List<ClassBCaseManifest.Case> bReserve) {}

    private record Sealed(ExportAudit audit, Path root, Path key, Path sidecar) {}

    private record ExportAudit(String id, Path packets, Path seal, ArmKeyAccess.OpenedKey opened) {
        EvaluationAudits.ExportAudit asInput() {
            return new EvaluationAudits.ExportAudit(id, packets, seal, opened);
        }
    }

    private static PlacementSecret secretFor(String id) throws Exception {
        return new PlacementSecret(MessageDigest.getInstance("SHA-256")
                .digest(("evaluation-audits-" + id).getBytes(StandardCharsets.UTF_8)));
    }

    private static String json(Object row) {
        try { return IntegritySupport.JSON.writeValueAsString(row); }
        catch (Exception exception) { throw new IllegalStateException(exception); }
    }

    private static ClassACaseManifest.Case classA(String id, ClassACaseManifest.Workflow workflow,
                                                  ClassACaseManifest.Subgroup subgroup) {
        var source = new ClassACaseManifest.Source("Cells", NOTE_TEXT, "Boundary", List.of("membrane"),
                List.of("cells"), "Biology", "Biology", null, LearnerLevel.COLLEGE);
        return new ClassACaseManifest.Case(id, workflow, "synthetic", LearnerLevel.COLLEGE, null, "Biology", false,
                List.of(source), 1, workflow == ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT ? "mixed" : null,
                false, subgroup);
    }

    private static ClassBCaseManifest.Case tip(String id, boolean reserve) {
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP, "synthetic", reserve,
                LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null);
    }

    private static ClassBCaseManifest.Case ask(String id, boolean reserve) {
        var companion = new CompanionContent("Overview", "Strategy", "Mistakes", "Resources", List.of(), List.of());
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.ASK_COMPANION, "synthetic", reserve,
                null, null, null, null, companion, List.of(), "Current question?", true, null, null);
    }

    private static Path lines(Path file, List<?> rows) throws Exception {
        List<String> text = rows.stream().map(EvaluationAuditsVerifyTest::json).toList();
        Files.writeString(file, text.isEmpty() ? "" : String.join(NEWLINE, text) + NEWLINE);
        return file;
    }

    private static String planText(List<String> stems) {
        StringBuilder rows = new StringBuilder();
        StringBuilder initial = new StringBuilder();
        StringBuilder priority = new StringBuilder();
        for (int index = 0; index < stems.size(); index++) {
            String comma = index == 0 ? "" : ",";
            rows.append(comma).append("{\"stem\":\"").append(stems.get(index)).append("\",\"count\":1}");
            priority.append(comma).append('"').append(stems.get(index)).append('"');
            initial.append(comma).append('"').append(stems.get(index)).append("\":").append(index == 0 ? 3 : 0);
        }
        return "{\"" + PLAN_STEMS + "\":[" + rows + "],\"expansion\":[{\"workflow\":\"ALL\",\"stemPriority\":["
                + priority + "],\"initialAllocation\":{" + initial + "}}]}";
    }

    private static String digestOf(Path file) {
        try { return FreezeRecord.sha256(file); }
        catch (Exception exception) { throw new IllegalStateException(exception); }
    }

    private Rig rig() throws Exception { return rig(new Spec()); }

    private Rig rig(Spec spec) throws Exception {
        Path dir = Files.createDirectories(temp.toRealPath().resolve("rig-" + counter++));
        Path tree = Files.createDirectories(dir.resolve("tree"));
        Path parameters = dir.resolve("parameters.json");
        Files.write(parameters, Files.readAllBytes(Path.of(REAL_PARAMETERS)));
        Files.writeString(IntegritySupport.detached(parameters), digestOf(parameters) + NEWLINE);
        List<ClassACaseManifest.Case> aMini = List.of(
                classA("a-note", ClassACaseManifest.Workflow.NOTE_ADAPTIVE, null),
                classA("a-plan", ClassACaseManifest.Workflow.PLAN_ADAPTIVE, null),
                classA("a-teacher", ClassACaseManifest.Workflow.TEACHER_QUIZ, null),
                classA("a-board", ClassACaseManifest.Workflow.BOARD_EXAM_DIRECT, null),
                classA("a-long-d", ClassACaseManifest.Workflow.LONG_EXAM, ClassACaseManifest.Subgroup.DIRECT),
                classA("a-long-p", ClassACaseManifest.Workflow.LONG_EXAM, ClassACaseManifest.Subgroup.LONG_EXAM_POOL),
                classA("a-long-b", ClassACaseManifest.Workflow.LONG_EXAM, ClassACaseManifest.Subgroup.BOARD_EXAM_POOL));
        List<ClassACaseManifest.Case> aPaid = List.of(
                classA("a-interview", ClassACaseManifest.Workflow.INTERVIEW_PRACTICE, null));
        List<ClassACaseManifest.Case> allA = new ArrayList<>(aMini);
        allA.addAll(aPaid);
        List<ClassBCaseManifest.Case> bPrimary = new ArrayList<>();
        for (int index = 1; index <= spec.tips; index++) bPrimary.add(tip("b-tip-" + index, false));
        bPrimary.add(ask("b-ask-1", false));
        List<ClassBCaseManifest.Case> bReserve = List.of(tip("r-tip-1", true), ask("r-ask-1", true));
        Path manifestDir = Files.createDirectories(dir.resolve("manifests"));
        Map<String, Path> manifests = new LinkedHashMap<>();
        manifests.put(FreezeInventory.ROLE_CLASS_A_PRIMARY, lines(manifestDir.resolve("a-primary.jsonl"), allA));
        manifests.put(FreezeInventory.ROLE_CLASS_A_RESERVE, lines(manifestDir.resolve("a-reserve.jsonl"), List.of()));
        manifests.put(FreezeInventory.ROLE_CLASS_B_PRIMARY, lines(manifestDir.resolve("b-primary.jsonl"), bPrimary));
        manifests.put(FreezeInventory.ROLE_CLASS_B_RESERVE, lines(manifestDir.resolve("b-reserve.jsonl"), bReserve));
        Path plan = manifestDir.resolve("plan.json");
        Files.writeString(plan, planText(List.of(NOTE, PLAN, TEACHER, BOARD, "LONG_EXAM_DIRECT",
                "LONG_EXAM_LONG_EXAM_POOL", "LONG_EXAM_BOARD_EXAM_POOL", INTERVIEW)));
        manifests.put(FreezeInventory.ROLE_SPOT_PLAN, plan);
        Map<String, String> pinned = new LinkedHashMap<>();
        manifests.forEach((role, file) -> pinned.put(file.toAbsolutePath().toString(), digestOf(file)));
        Map<String, PlacementSecret> secrets = new TreeMap<>();
        Map<String, String> commitments = new LinkedHashMap<>();
        for (String id : SEVEN) {
            PlacementSecret secret = secretFor(id);
            secrets.put(id, secret);
            commitments.put(id, secret.commitment());
        }
        List<String> workflows = List.of(NOTE, PLAN, TEACHER, BOARD, LONG_EXAM, STUDY_TIP, INTERVIEW, COLLECTION,
                ASK_COMPANION, CRITIQUE);
        Map<String, String> suites = new LinkedHashMap<>();
        for (int index = 0; index < 10; index++) suites.put("suite" + index, workflows.get(index));
        Map<String, BigDecimal> costs = new LinkedHashMap<>();
        workflows.forEach(workflow -> costs.put(workflow, BigDecimal.ONE));
        Map<String, FreezeRecord.Arm> arms = new LinkedHashMap<>();
        arms.put(MINI, new FreezeRecord.Arm(ARM_MINI, List.of(NOTE, PLAN, TEACHER, BOARD, LONG_EXAM, STUDY_TIP,
                ASK_COMPANION, CRITIQUE)));
        arms.put(PAID, new FreezeRecord.Arm(ARM_PAID, List.of(INTERVIEW, COLLECTION)));
        arms.put(LUNA, new FreezeRecord.Arm(spec.newArmString, workflows));
        Map<String, String> routes = new LinkedHashMap<>(Map.of(QUIZ_ROUTE, ARM_MINI, PAID_ROUTE, ARM_PAID,
                CRITIQUE_ROUTE, ARM_MINI));
        FreezeRecord record = new FreezeRecord(HEX_A, "b".repeat(64), digestOf(parameters), pinned,
                Map.of("synthetic-prompt", "d".repeat(64)), arms, routes, LocalDate.of(2026, 12, 9), Set.of(),
                "f".repeat(64), suites, costs, commitments);
        Path freeze = dir.resolve("freeze.json");
        byte[] bytes = FREEZE_JSON.writeValueAsBytes(record);
        Files.write(freeze, bytes);
        Files.writeString(IntegritySupport.detached(freeze), FreezeRecord.sha256(bytes));
        Path inventory = dir.resolve("inventory.json");
        Files.writeString(inventory, FreezeInventory.render(new FreezeInventory.Inventory(1,
                new ArrayList<>(new TreeSet<>(SEVEN)))));
        FreezeInventory.Verified verified = FreezeInventory.verifySyntheticAuditFixture(inventory, digestOf(inventory), freeze,
                parameters, manifests, tree);
        return new Rig(dir, tree, freeze, FreezeRecord.sha256(bytes), manifests, secrets, verified, aMini, aPaid,
                bPrimary, bReserve);
    }

    private static JsonNode questions(String explanation) {
        ObjectNode question = IntegritySupport.JSON.createObjectNode().put("question", "What surrounds cells?")
                .put("explanation", explanation).put("correctIndex", 0);
        question.putArray("choices").add("membrane").add("nucleus").add("wall").add("cytoplasm");
        return IntegritySupport.JSON.createArrayNode().add(question);
    }

    private Sealed sealed(Rig rig, String id) throws Exception { return sealed(rig, id, null, null); }

    /** Exports under the rig's freeze, optionally changes the written files, then seals, locks and opens. */
    private Sealed sealed(Rig rig, String id, Consumer<Path> changePackets, Consumer<Path> changeSidecar)
            throws Exception {
        Path root = Files.createDirectories(rig.dir().resolve("exports").resolve(id.replace(':', '-')));
        Path packets = root.resolve(PACKETS);
        Path key = root.resolve(ARM_FILE);
        PlacementSecret secret = rig.secrets().get(id);
        if (id.startsWith("CLASS_A:")) {
            String first = id.equals(ID_A_MINI) ? MINI : PAID;
            List<ClassACaseManifest.Case> fixtures = id.equals(ID_A_MINI) ? rig.aMini() : rig.aPaid();
            List<ClassABlindPacketExport.Output> outputs = new ArrayList<>();
            for (ClassACaseManifest.Case fixture : fixtures) {
                outputs.add(new ClassABlindPacketExport.Output(fixture.caseId(), first, questions("Short.")));
                outputs.add(new ClassABlindPacketExport.Output(fixture.caseId(), LUNA,
                        questions("A longer explanation for the second arm.")));
            }
            ClassABlindPacketExport.export(fixtures, outputs, first, LUNA, packets, key, id, secret,
                    secret.commitment(), rig.freezeSha());
        } else {
            boolean reserve = id.startsWith("CLASS_B_RESERVE:");
            List<ClassBCaseManifest.Case> fixtures = rig.bPrimary();
            if (reserve) fixtures = rig.bReserve().stream()
                    .filter(fixture -> id.endsWith(fixture.workflow().name())).toList();
            List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>();
            for (ClassBCaseManifest.Case fixture : fixtures) {
                outputs.add(new ClassBBlindPacketExport.Output(fixture.fixtureId(),
                        ClassBScoreAggregator.Arm.BASELINE, "Short."));
                outputs.add(new ClassBBlindPacketExport.Output(fixture.fixtureId(),
                        ClassBScoreAggregator.Arm.CANDIDATE, "A longer answer for the second arm."));
            }
            ClassBBlindPacketExport.export(fixtures, outputs, packets, key, id, secret, secret.commitment(),
                    rig.freezeSha());
        }
        Path sidecar = PlacementSidecar.beside(key);
        if (changePackets != null) changePackets.accept(packets);
        if (changeSidecar != null) changeSidecar.accept(sidecar);
        Path seal = root.resolve("seal.json");
        ArmKeySeal.seal(key, packets, seal, ArmKeyGateFixtures.SEALED, sidecar);
        Path finding = ArmKeyGateFixtures.findings(root);
        Path lock = ArmKeyGateFixtures.lock(root, seal, finding, LockRecord.Kind.PRIMARY);
        ArmKeyAccess.OpenedKey opened = ArmKeyAccess.open(key, seal,
                List.of(ArmKeyGateFixtures.binding(lock, seal, finding)), Set.of(LockRecord.Kind.PRIMARY),
                root.resolve("access.jsonl"), ArmKeyGateFixtures.OPENED, "evaluation audits test");
        return new Sealed(new ExportAudit(id, packets, seal, opened), root, key, sidecar);
    }

    private Path decisions(Rig rig, Set<String> drawn, boolean dropOneWorkflow) throws Exception {
        List<ReserveDecisionRecord.WorkflowDecision> rows = new ArrayList<>();
        String digest = "e".repeat(64);
        rows.add(new ReserveDecisionRecord.WorkflowDecision(STUDY_TIP, 2, drawn.contains(STUDY_TIP), false, digest));
        rows.add(new ReserveDecisionRecord.WorkflowDecision(ASK_COMPANION, 1, drawn.contains(ASK_COMPANION), false, digest));
        rows.add(new ReserveDecisionRecord.WorkflowDecision(COLLECTION, 0, false, true, digest));
        if (!dropOneWorkflow) rows.add(new ReserveDecisionRecord.WorkflowDecision(CRITIQUE, 0, false, true, digest));
        rows.sort(java.util.Comparator.comparing(ReserveDecisionRecord.WorkflowDecision::workflow));
        Path file = rig.dir().resolve("decisions-" + counter++ + ".json");
        IntegritySupport.create(file, IntegritySupport.JSON.writeValueAsBytes(new ReserveDecisionRecord(1, rows,
                "c".repeat(64), "d".repeat(64), "2026-11-16T00:03:00Z")));
        return file;
    }

    private ZeroPairExports.Declaration zeroPair(Rig rig, String id) throws Exception {
        Path folder = Files.createDirectories(rig.dir().resolve("zero-" + counter++));
        Path file = folder.resolve("export-" + id.replace(':', '-') + ".exclusions.jsonl");
        Files.writeString(file, "{\"row\":1}\n");
        return new ZeroPairExports.Declaration(id, file, digestOf(file));
    }

    private Path out(Rig rig) { return rig.dir().resolve("out-" + counter++); }

    private static List<EvaluationAudits.ExportAudit> inputs(Sealed... exports) {
        List<EvaluationAudits.ExportAudit> result = new ArrayList<>();
        for (Sealed export : exports) result.add(export.audit().asInput());
        return result;
    }

    private static Set<String> idsOf(List<EvaluationAudits.ExportAudit> exports) {
        Set<String> ids = new TreeSet<>();
        exports.forEach(export -> ids.add(export.exportId()));
        return ids;
    }

    private EvaluationAudits.Summary gate(Rig rig, List<EvaluationAudits.ExportAudit> exports,
                                          List<ZeroPairExports.Declaration> zeroPairs, Path record, Path out,
                                          Rational alpha) {
        return EvaluationAudits.run(exports, idsOf(exports), zeroPairs, record, rig.verified(), rig.freeze(),
                rig.manifests(), out, alpha, rig.tree());
    }

    private EvaluationAudits.Summary gate(Rig rig, List<EvaluationAudits.ExportAudit> exports,
                                          List<ZeroPairExports.Declaration> zeroPairs, Path record, Path out) {
        return gate(rig, exports, zeroPairs, record, out, ALPHA);
    }

    private EvaluationAudits.Summary gateWith(Rig rig, List<EvaluationAudits.ExportAudit> exports, Path record,
                                              Path out, EvaluationAudits.Audits audits,
                                              EvaluationAudits.FileWriter writer) {
        return EvaluationAudits.run(exports, idsOf(exports), List.of(), record, rig.verified(), rig.freeze(),
                rig.manifests(), out, ALPHA, rig.tree(), audits, writer);
    }

    /** The three non-reserve exports of the real design plus the drawn tip reserve, as sealed inputs. */
    private record Full(Sealed mini, Sealed paid, Sealed primary, Sealed tipReserve, Path record) {
        List<EvaluationAudits.ExportAudit> all() { return inputs(mini, paid, primary, tipReserve); }
    }

    private Full full(Rig rig) throws Exception {
        return new Full(sealed(rig, ID_A_MINI), sealed(rig, ID_A_PAID), sealed(rig, ID_PRIMARY),
                sealed(rig, ID_TIP), decisions(rig, Set.of(STUDY_TIP), false));
    }

    private static Map<String, byte[]> snapshot(Path dir) throws Exception {
        Map<String, byte[]> result = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path path : walk.toList())
                result.put(dir.relativize(path).toString(), Files.isRegularFile(path) ? Files.readAllBytes(path) : null);
        }
        return result;
    }

    private static Set<String> names(Path dir) throws Exception {
        try (Stream<Path> list = Files.list(dir)) {
            Set<String> result = new TreeSet<>();
            list.forEach(path -> result.add(path.getFileName().toString()));
            return result;
        }
    }

    // ---------------------------------------------------------------- scenes and calls
    private static final String F_PLACEMENT_FLAGS = "placementFlags";
    private static final String F_FEATURE_FLAGS = "featureFlags";
    private static final String F_ZERO_PAIR = "zeroPair";
    private static final String F_RECORD = "reserveDecisionRecordSha256";
    private static final String F_DRAWN = "drawnWorkflows";
    private static final String F_WORDS = "forbiddenWords";
    private static final String F_ROLES = "manifestSha256s";
    private static final String F_FLAGGED = "flagged";
    private static final String F_OVERALL = "overall";
    private static final String MISMATCH = "MISMATCH";
    private static final String UNANCHORED = "CALLER_SUPPLIED";
    private static final String M_DETACHED = "Detached digest file";
    private static final String M_CANONICAL = "not canonical";
    private static final String M_FIELDS = "Unexpected JSON fields";
    private static final String M_SCHEMA = "schema, alpha or limitations";
    private static final String M_DIGEST = "Summary digest differs";
    private static final String M_EXISTING = "against the existing ids";
    private static final String M_CARRY = "does not carry this export's frozen placement commitment";
    private static final String M_PACKET_SET = "Packet file set changed";

    private static final String SUMMARY = EvaluationAudits.SUMMARY_FILE;
    private static final String ZEROS = "0".repeat(64);
    private static final String PLACEMENT_SUFFIX = ".placement-audit.json";
    private static final String FEATURE_SUFFIX = ".feature-audit.json";
    private static final String SHA_SUFFIX = ".sha256";
    private static final String EXPORTS = "exports";
    private static final String EXPECTED_SET = "expected file set";

    /** One run of the real gate whose summary the tests verify; {@code full} is set only for the full scene. */
    private record Scene(Rig rig, Full full, List<EvaluationAudits.ExportAudit> exports,
                         List<ZeroPairExports.Declaration> zeroPairs, Path record, Path out,
                         EvaluationAudits.Summary summary) {
        Map<String, EvaluationAudits.ExportMaterial> material() {
            Map<String, EvaluationAudits.ExportMaterial> result = new TreeMap<>();
            exports.forEach(export -> result.put(export.exportId(),
                    new EvaluationAudits.ExportMaterial(export.packets(), export.seal())));
            return result;
        }
    }

    /** The ten arguments of verifySummary, defaulting to the honest values of a scene. */
    private static final class Call {
        Path summaryFile;
        String sha;
        FreezeInventory.Verified inventory;
        Set<String> existing;
        List<ZeroPairExports.Declaration> zeroPairs;
        Path record;
        Path freeze;
        Map<String, Path> manifests;
        Map<String, EvaluationAudits.ExportMaterial> material;
        Path root;

        Call(Scene scene) {
            summaryFile = scene.out().resolve(SUMMARY);
            sha = scene.summary().sha256();
            inventory = scene.rig().verified();
            existing = idsOf(scene.exports());
            zeroPairs = scene.zeroPairs();
            record = scene.record();
            freeze = scene.rig().freeze();
            manifests = scene.rig().manifests();
            material = scene.material();
            root = scene.rig().tree();
        }

        EvaluationAudits.Verified run() {
            return EvaluationAudits.verifySummary(summaryFile, sha, inventory, existing, zeroPairs, record, freeze,
                    manifests, material, root);
        }

        Path directory() { return summaryFile.getParent(); }
    }

    private Scene sceneOf(Rig rig, Full full, List<EvaluationAudits.ExportAudit> exports,
                          List<ZeroPairExports.Declaration> zeroPairs, Path record) {
        Path out = out(rig);
        return new Scene(rig, full, exports, zeroPairs, record, out, gate(rig, exports, zeroPairs, record, out));
    }

    private Scene fullScene() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        return sceneOf(rig, full, full.all(), List.of(), full.record());
    }

    /** Class A mini and the class-B primary sealed, the paid class-A pair declared zero-pair. */
    private Scene mixedScene() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed primary = sealed(rig, ID_PRIMARY);
        return sceneOf(rig, null, inputs(mini, primary), List.of(zeroPair(rig, ID_A_PAID)),
                decisions(rig, Set.of(), false));
    }

    private Scene wholeRunScene() throws Exception {
        Rig rig = rig();
        return sceneOf(rig, null, List.of(), List.of(zeroPair(rig, ID_A_MINI), zeroPair(rig, ID_A_PAID),
                zeroPair(rig, ID_PRIMARY)), null);
    }

    private static void refused(Call call, String message) {
        assertThatThrownBy(call::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessageContaining(message);
    }

    private static void writeWithDigest(Path file, byte[] bytes) throws Exception {
        Files.write(file, bytes);
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(bytes) + NEWLINE);
    }

    /** A copy of the output directory, so a test can change the written files and keep the original. */
    private Call copied(Scene scene) throws Exception {
        Path copy = Files.createDirectory(scene.rig().dir().resolve("copy-" + counter++));
        try (Stream<Path> files = Files.list(scene.out())) {
            for (Path file : files.toList()) Files.copy(file, copy.resolve(file.getFileName().toString()));
        }
        Call call = new Call(scene);
        call.summaryFile = copy.resolve(SUMMARY);
        return call;
    }

    private static void rewriteSummary(Call call, Consumer<ObjectNode> edit) throws Exception {
        ObjectNode root = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(call.summaryFile));
        edit.accept(root);
        byte[] bytes = IntegritySupport.JSON.writeValueAsBytes(root);
        writeWithDigest(call.summaryFile, bytes);
        call.sha = FreezeRecord.sha256(bytes);
    }

    private Call forged(Scene scene, Consumer<ObjectNode> edit) throws Exception {
        Call call = copied(scene);
        rewriteSummary(call, edit);
        return call;
    }

    private static ObjectNode entryOf(ObjectNode root, String id) { return (ObjectNode) root.path(EXPORTS).path(id); }

    /** Edits one report file of the copy (digests kept consistent) and then the summary around it. */
    private Call forgedReport(Scene scene, String id, String suffix, Consumer<ObjectNode> editReport,
                              Consumer<ObjectNode> editEntry) throws Exception {
        Call call = copied(scene);
        Path report = call.directory().resolve(id.replace(':', '-') + suffix);
        ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(report));
        editReport.accept(node);
        byte[] bytes = IntegritySupport.JSON.writeValueAsBytes(node);
        writeWithDigest(report, bytes);
        String field = PLACEMENT_SUFFIX.equals(suffix) ? "placementReportSha256" : "featureReportSha256";
        rewriteSummary(call, root -> {
            entryOf(root, id).put(field, FreezeRecord.sha256(bytes));
            editEntry.accept(entryOf(root, id));
        });
        return call;
    }

    private static String describe(EvaluationAudits.Verified verified) {
        StringBuilder text = new StringBuilder();
        text.append(verified.summarySha256()).append(verified.freezeSha256()).append(verified.inventorySha256())
                .append(verified.parametersSha256()).append(verified.zeroPair()).append(verified.manifestSha256s())
                .append(verified.reserveDecisionRecordSha256()).append(verified.drawnWorkflows())
                .append(verified.forbiddenWords()).append(verified.sealedExportIds());
        for (String id : verified.sealedExportIds())
            text.append(verified.sealSha256(id)).append(verified.armKeySha256(id))
                    .append(verified.placementCommitmentSha256(id)).append(verified.packetSetSha256(id))
                    .append(verified.placementReportSha256(id)).append(verified.featureReportSha256(id))
                    .append(verified.seedCheck(id)).append(verified.commitmentAnchor(id))
                    .append(verified.placementFlags(id)).append(verified.featureFlags(id));
        return text.toString();
    }

    private static class Delegating implements EvaluationAudits.Audits {
        @Override public PlacementAudit.Report placement(Path packets, Path seal, String arm,
                ArmKeyAccess.OpenedKey opened, Rational alpha, String exportId,
                Map<String, Set<String>> frozen, Path freezeFile) {
            return EvaluationAudits.REAL_AUDITS.placement(packets, seal, arm, opened, alpha, exportId,
                    frozen, freezeFile);
        }
        @Override public PacketFeatureAudit.Report features(Path packets, Path seal, String arm,
                ArmKeyAccess.OpenedKey opened, Rational alpha) {
            return EvaluationAudits.REAL_AUDITS.features(packets, seal, arm, opened, alpha);
        }
        @Override public void scan(Path packets, Set<String> words) { EvaluationAudits.REAL_AUDITS.scan(packets, words); }
    }

    /** Nine tips give real feature flags; a seam gives the class-B primary hand-built flagged placement rows. */
    private Scene flaggedScene() throws Exception {
        Spec spec = new Spec();
        spec.tips = 9;
        Rig rig = rig(spec);
        List<EvaluationAudits.ExportAudit> exports = inputs(sealed(rig, ID_A_MINI), sealed(rig, ID_A_PAID),
                sealed(rig, ID_PRIMARY));
        Path record = decisions(rig, Set.of(), false);
        PlacementAudit.Row flagged = new PlacementAudit.Row(9, 9, Rational.of(1, 256), false, true);
        PlacementAudit.Row quiet = new PlacementAudit.Row(1, 1, Rational.of(1, 1), false, false);
        EvaluationAudits.Audits seam = new Delegating() {
            @Override public PlacementAudit.Report placement(Path packets, Path seal, String arm,
                    ArmKeyAccess.OpenedKey opened, Rational alpha, String exportId,
                    Map<String, Set<String>> frozen, Path freezeFile) {
                PlacementAudit.Report real = super.placement(packets, seal, arm, opened, alpha, exportId,
                        frozen, freezeFile);
                if (!ID_PRIMARY.equals(exportId)) return real;
                Map<String, PlacementAudit.Row> stems = new LinkedHashMap<>();
                stems.put(STUDY_TIP, flagged);
                stems.put("OTHER", quiet);
                stems.put("ALPHA_STEM", flagged);
                return new PlacementAudit.Report(stems, flagged, Map.of(STUDY_TIP, flagged), flagged,
                        real.seedCheck(), real.seedReason(), real.limitation(), real.commitmentAnchor());
            }
        };
        Path out = out(rig);
        EvaluationAudits.Summary summary = gateWith(rig, exports, record, out, seam,
                EvaluationAudits.CREATE_NEW_WRITER);
        return new Scene(rig, null, exports, List.of(), record, out, summary);
    }

    // ---------------------------------------------------------------- a clean summary verifies

    @Test void aCleanSummaryVerifiesAndEveryAccessorEqualsTheSummaryAndTheMaterial() throws Exception {
        Scene scene = fullScene();
        Map<String, byte[]> before = snapshot(scene.rig().dir());
        EvaluationAudits.Verified verified = new Call(scene).run();
        Map<String, byte[]> after = snapshot(scene.rig().dir());
        assertThat(after.keySet()).isEqualTo(before.keySet());
        before.forEach((name, bytes) -> assertThat(after.get(name)).as(name).isEqualTo(bytes));
        EvaluationAudits.Summary summary = scene.summary();
        assertThat(verified.summarySha256()).isEqualTo(summary.sha256())
                .isEqualTo(digestOf(scene.out().resolve(SUMMARY)));
        assertThat(verified.freezeSha256()).isEqualTo(summary.freezeSha256()).isEqualTo(scene.rig().freezeSha());
        assertThat(verified.inventorySha256()).isEqualTo(summary.inventorySha256())
                .isEqualTo(scene.rig().verified().inventorySha256());
        assertThat(verified.parametersSha256()).isEqualTo(summary.parametersSha256());
        assertThat(verified.sealedExportIds()).containsExactly(ID_A_PAID, ID_A_MINI, ID_PRIMARY, ID_TIP);
        assertThat(verified.zeroPair()).isEmpty();
        assertThat(verified.reserveDecisionRecordSha256()).isEqualTo(IntegritySupport.detachedHash(scene.record()))
                .isEqualTo(summary.reserveDecisionRecordSha256());
        assertThat(verified.drawnWorkflows()).containsExactly(STUDY_TIP);
        assertThat(verified.manifestSha256s()).isEqualTo(summary.manifestSha256s());
        scene.rig().manifests().forEach((role, file) -> assertThat(verified.manifestSha256s().get(role))
                .isEqualTo(digestOf(file)));
        assertThat(verified.forbiddenWords()).isEqualTo(summary.forbiddenWords())
                .containsExactly(PAID, MINI, LUNA, ARM_MINI, ARM_NEW, ARM_PAID);
        for (EvaluationAudits.ExportAudit export : scene.exports()) {
            String id = export.exportId();
            EvaluationAudits.ExportEntry entry = summary.exports().get(id);
            ArmKeySeal.Seal seal = ArmKeySeal.load(export.seal());
            assertThat(verified.sealSha256(id)).isEqualTo(entry.sealSha256())
                    .isEqualTo(IntegritySupport.detachedHash(export.seal()));
            assertThat(verified.armKeySha256(id)).isEqualTo(entry.armKeySha256()).isEqualTo(seal.armKeySha256());
            assertThat(verified.placementCommitmentSha256(id)).isEqualTo(entry.placementCommitmentSha256())
                    .isEqualTo(scene.rig().secrets().get(id).commitment());
            StringBuilder pairs = new StringBuilder();
            for (ArmKeySeal.PacketFile file : seal.packetFiles())
                pairs.append(file.name()).append(':').append(digestOf(export.packets().resolve(file.name())))
                        .append(NEWLINE);
            assertThat(verified.packetSetSha256(id)).isEqualTo(entry.packetSetSha256()).isEqualTo(sha(pairs.toString()));
            String stem = id.replace(':', '-');
            assertThat(verified.placementReportSha256(id)).isEqualTo(entry.placementReportSha256())
                    .isEqualTo(digestOf(scene.out().resolve(stem + PLACEMENT_SUFFIX)));
            assertThat(verified.featureReportSha256(id)).isEqualTo(entry.featureReportSha256())
                    .isEqualTo(digestOf(scene.out().resolve(stem + FEATURE_SUFFIX)));
            assertThat(verified.seedCheck(id)).isEqualTo(VERIFIED);
            assertThat(verified.commitmentAnchor(id)).isEqualTo(FREEZE);
            assertThat(verified.placementFlags(id)).isEqualTo(entry.placementFlags()).isEmpty();
            assertThat(verified.featureFlags(id)).isEqualTo(entry.featureFlags()).isEmpty();
        }
        assertThatThrownBy(() -> verified.sealSha256("CLASS_A:NOT-HERE"))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class);
    }

    private static String sha(String text) { return FreezeRecord.sha256(text.getBytes(StandardCharsets.UTF_8)); }

    @Test void twoVerificationsGiveEqualResultsAndTheNoEditForgeryControlVerifies() throws Exception {
        Scene scene = fullScene();
        EvaluationAudits.Verified one = new Call(scene).run();
        EvaluationAudits.Verified two = new Call(scene).run();
        assertThat(describe(two)).isEqualTo(describe(one));
        Call control = forged(scene, root -> { });
        assertThat(control.sha).isEqualTo(scene.summary().sha256());
        assertThat(describe(control.run())).isEqualTo(describe(one));
    }

    @Test void aWholeRunSummaryWithNoExportsVerifies() throws Exception {
        Scene scene = wholeRunScene();
        EvaluationAudits.Verified verified = new Call(scene).run();
        assertThat(verified.sealedExportIds()).isEmpty();
        assertThat(verified.zeroPair()).containsOnlyKeys(ID_A_MINI, ID_A_PAID, ID_PRIMARY);
        scene.zeroPairs().forEach(declaration -> assertThat(verified.zeroPair().get(declaration.exportId()))
                .isEqualTo(declaration.expectedExclusionsSha256()));
        assertThat(verified.reserveDecisionRecordSha256()).isEqualTo(EvaluationAudits.NO_RECORD);
        assertThat(verified.drawnWorkflows()).isEmpty();
        assertThat(names(scene.out())).containsExactly(SUMMARY, SUMMARY + SHA_SUFFIX);
        assertThat(verified.summarySha256()).isEqualTo(scene.summary().sha256());
    }

    @Test void aMixedRunWithOneZeroPairExportVerifies() throws Exception {
        Scene scene = mixedScene();
        EvaluationAudits.Verified verified = new Call(scene).run();
        assertThat(verified.sealedExportIds()).containsExactly(ID_A_MINI, ID_PRIMARY);
        assertThat(verified.zeroPair()).containsOnlyKeys(ID_A_PAID);
        assertThat(verified.drawnWorkflows()).isEmpty();
    }

    @Test void flagsAndTheSeedCheckAreReDerivedFromTheReportBytes() throws Exception {
        Scene scene = flaggedScene();
        EvaluationAudits.Verified verified = new Call(scene).run();
        assertThat(verified.placementFlags(ID_PRIMARY)).containsExactly("PRIMARY:ALPHA_STEM", "PRIMARY:STUDY_TIP",
                "PRIMARY_OVERALL", "RESERVE:STUDY_TIP", "RESERVE_OVERALL");
        assertThat(verified.featureFlags(ID_PRIMARY)).containsExactly("PRIMARY:STUDY_TIP:outputChars",
                "PRIMARY_OVERALL:outputChars");
        assertThat(verified.placementFlags(ID_A_MINI)).isEmpty();
        assertThat(verified.seedCheck(ID_PRIMARY)).isEqualTo(VERIFIED);
        Call dropPlacement = forged(scene, root -> ((ArrayNode) entryOf(root, ID_PRIMARY).get(F_PLACEMENT_FLAGS))
                .remove(0));
        refused(dropPlacement, F_PLACEMENT_FLAGS);
        Call dropFeature = forged(scene, root -> ((ArrayNode) entryOf(root, ID_PRIMARY).get(F_FEATURE_FLAGS)).remove(1));
        refused(dropFeature, F_FEATURE_FLAGS);
        Call addFeature = forged(scene, root -> ((ArrayNode) entryOf(root, ID_A_MINI).get(F_FEATURE_FLAGS))
                .add("PRIMARY:NOTE_ADAPTIVE:outputChars"));
        refused(addFeature, F_FEATURE_FLAGS);
        Call clearPlacement = forgedReport(scene, ID_PRIMARY, PLACEMENT_SUFFIX,
                report -> ((ObjectNode) report.get(F_OVERALL)).put(F_FLAGGED, false), entry -> { });
        refused(clearPlacement, F_PLACEMENT_FLAGS);
        Call raiseFeature = forgedReport(scene, ID_A_MINI, FEATURE_SUFFIX,
                report -> ((ObjectNode) report.get(F_OVERALL).elements().next()).put(F_FLAGGED, true), entry -> { });
        refused(raiseFeature, F_FEATURE_FLAGS);
        Call reserveRow = forgedReport(scene, ID_A_PAID, PLACEMENT_SUFFIX,
                report -> ((ObjectNode) report.get("reserveOverall")).put(F_FLAGGED, true), entry -> { });
        refused(reserveRow, F_PLACEMENT_FLAGS);
    }

    @Test void aFlagRaisedInAnySectionOfAReportIsCaughtAgainstTheSummary() throws Exception {
        Scene scene = fullScene();
        String stemTip = STUDY_TIP;
        Call placementPrimary = forgedReport(scene, ID_PRIMARY, PLACEMENT_SUFFIX,
                report -> ((ObjectNode) report.get("workflows").get(stemTip)).put(F_FLAGGED, true), entry -> { });
        refused(placementPrimary, F_PLACEMENT_FLAGS);
        Call placementReserve = forgedReport(scene, ID_TIP, PLACEMENT_SUFFIX,
                report -> ((ObjectNode) report.get("reserveWorkflows").get(stemTip)).put(F_FLAGGED, true), entry -> { });
        refused(placementReserve, F_PLACEMENT_FLAGS);
        Call placementReserveOverall = forgedReport(scene, ID_TIP, PLACEMENT_SUFFIX,
                report -> ((ObjectNode) report.get("reserveOverall")).put(F_FLAGGED, true), entry -> { });
        refused(placementReserveOverall, F_PLACEMENT_FLAGS);
        Call placementOverall = forgedReport(scene, ID_PRIMARY, PLACEMENT_SUFFIX,
                report -> ((ObjectNode) report.get(F_OVERALL)).put(F_FLAGGED, true), entry -> { });
        refused(placementOverall, F_PLACEMENT_FLAGS);
        Call featurePrimary = forgedReport(scene, ID_PRIMARY, FEATURE_SUFFIX,
                report -> ((ObjectNode) report.get("workflows").get(stemTip).elements().next()).put(F_FLAGGED, true),
                entry -> { });
        refused(featurePrimary, F_FEATURE_FLAGS);
        Call featureOverall = forgedReport(scene, ID_PRIMARY, FEATURE_SUFFIX,
                report -> ((ObjectNode) report.get(F_OVERALL).elements().next()).put(F_FLAGGED, true), entry -> { });
        refused(featureOverall, F_FEATURE_FLAGS);
        Call featureReserve = forgedReport(scene, ID_TIP, FEATURE_SUFFIX,
                report -> ((ObjectNode) report.get("reserveWorkflows").get(stemTip).elements().next())
                        .put(F_FLAGGED, true), entry -> { });
        refused(featureReserve, F_FEATURE_FLAGS);
        Call featureReserveOverall = forgedReport(scene, ID_TIP, FEATURE_SUFFIX,
                report -> ((ObjectNode) report.get("reserveOverall").elements().next()).put(F_FLAGGED, true),
                entry -> { });
        refused(featureReserveOverall, F_FEATURE_FLAGS);
    }

    @Test void aHandOrderedFeatureReportStillVerifiesAgainstTheSortedFlagList() throws Exception {
        Scene scene = flaggedScene();
        ObjectNode flaggedFeature = IntegritySupport.JSON.createObjectNode().set("outputChars",
                IntegritySupport.JSON.createObjectNode().put(F_FLAGGED, true));
        Call call = forgedReport(scene, ID_PRIMARY, FEATURE_SUFFIX, report -> {
            ObjectNode groups = (ObjectNode) report.get("workflows");
            ObjectNode reordered = IntegritySupport.JSON.createObjectNode();
            reordered.set("ZZZ_STEM", flaggedFeature);
            groups.fieldNames().forEachRemaining(name -> reordered.set(name, groups.get(name)));
            report.set("workflows", reordered);
        }, entry -> {
            ArrayNode flags = entry.putArray(F_FEATURE_FLAGS);
            flags.add("PRIMARY:STUDY_TIP:outputChars").add("PRIMARY:ZZZ_STEM:outputChars")
                    .add("PRIMARY_OVERALL:outputChars");
        });
        assertThat(call.run().featureFlags(ID_PRIMARY)).containsExactly("PRIMARY:STUDY_TIP:outputChars",
                "PRIMARY:ZZZ_STEM:outputChars", "PRIMARY_OVERALL:outputChars");
    }

    @Test void aSummaryRecordingAnythingButAVerifiedFreezeAnchoredPlacementIsRefused() throws Exception {
        Scene scene = fullScene();
        Call mismatch = forgedReport(scene, ID_PRIMARY, PLACEMENT_SUFFIX, report -> report.put("seedCheck", MISMATCH),
                entry -> entry.put("seedCheck", MISMATCH));
        refused(mismatch, "not verified against the freeze");
        Call unanchored = forgedReport(scene, ID_PRIMARY, PLACEMENT_SUFFIX,
                report -> report.put("commitmentAnchor", UNANCHORED),
                entry -> entry.put("commitmentAnchor", UNANCHORED));
        refused(unanchored, "not verified against the freeze");
        Call missingField = forgedReport(scene, ID_PRIMARY, PLACEMENT_SUFFIX, report -> report.remove(F_OVERALL),
                entry -> { });
        refused(missingField, "Expected a JSON object");
        Call noFlagValue = forgedReport(scene, ID_PRIMARY, FEATURE_SUFFIX,
                report -> ((ObjectNode) report.get(F_OVERALL).elements().next()).remove(F_FLAGGED), entry -> { });
        refused(noFlagValue, "no flagged value");
    }

    // ---------------------------------------------------------------- the summary file itself

    @Test void theSummaryDigestTheDetachedLineAndTheFileNameAreChecked() throws Exception {
        Scene scene = fullScene();
        Call wrongDigest = new Call(scene);
        wrongDigest.sha = scene.summary().sha256().substring(0, 63) + (scene.summary().sha256().endsWith("0") ? "1" : "0");
        refused(wrongDigest, M_DIGEST);
        Call upper = new Call(scene);
        upper.sha = scene.summary().sha256().toUpperCase(java.util.Locale.ROOT);
        refused(upper, "lowercase SHA-256");
        Call changed = copied(scene);
        Files.writeString(changed.summaryFile, Files.readString(changed.summaryFile) + " ");
        refused(changed, M_DIGEST);
        Call line = copied(scene);
        Files.writeString(IntegritySupport.detached(line.summaryFile), ZEROS + NEWLINE);
        refused(line, M_DETACHED);
        Call noNewline = copied(scene);
        Files.writeString(IntegritySupport.detached(noNewline.summaryFile), scene.summary().sha256());
        refused(noNewline, M_DETACHED);
        Call noDetached = copied(scene);
        Files.delete(IntegritySupport.detached(noDetached.summaryFile));
        refused(noDetached, M_DETACHED);
        Call missing = copied(scene);
        Files.delete(missing.summaryFile);
        refused(missing, "regular file");
        Call renamed = copied(scene);
        Path other = renamed.directory().resolve("other.json");
        Files.move(renamed.summaryFile, other);
        renamed.summaryFile = other;
        refused(renamed, "regular file");
    }

    @Test void aSummaryInsideTheWorkingTreeOrThroughParentTraversalIsRefused() throws Exception {
        Scene scene = fullScene();
        Call inside = new Call(scene);
        inside.root = scene.rig().dir();
        refused(inside, "outside the working tree");
        Call alias = new Call(scene);
        alias.root = Files.createSymbolicLink(scene.rig().dir().resolve("dir-alias"), scene.rig().dir());
        refused(alias, "outside the working tree");
        Call traversal = new Call(scene);
        traversal.summaryFile = scene.out().resolve("..").resolve(scene.out().getFileName()).resolve(SUMMARY);
        refused(traversal, "Parent traversal");
    }

    @Test void aNonCanonicalOrUnknownShapedSummaryIsRefusedEvenWhenItsDigestIsRecorded() throws Exception {
        Scene scene = fullScene();
        Call pretty = copied(scene);
        ObjectNode tree = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(pretty.summaryFile));
        byte[] indented = IntegritySupport.JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(tree);
        writeWithDigest(pretty.summaryFile, indented);
        pretty.sha = FreezeRecord.sha256(indented);
        refused(pretty, M_CANONICAL);
        Call newline = copied(scene);
        byte[] withNewline = (Files.readString(newline.summaryFile) + NEWLINE).getBytes(StandardCharsets.UTF_8);
        writeWithDigest(newline.summaryFile, withNewline);
        newline.sha = FreezeRecord.sha256(withNewline);
        refused(newline, M_CANONICAL);
        Call reordered = forged(scene, root -> { root.remove("alpha"); root.put("alpha", "1/100"); });
        refused(reordered, M_CANONICAL);
        Call unsorted = forged(scene, root -> {
            ObjectNode roles = (ObjectNode) root.get(F_ROLES);
            JsonNode first = roles.remove("classA.primary");
            roles.set("classA.primary", first);
        });
        refused(unsorted, M_CANONICAL);
        Call extra = forged(scene, root -> root.put("extra", 1));
        assertThatThrownBy(extra::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasRootCauseMessage(M_FIELDS);
        Call lacking = forged(scene, root -> root.remove("limitations"));
        assertThatThrownBy(lacking::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasRootCauseMessage(M_FIELDS);
        Call entryExtra = forged(scene, root -> entryOf(root, ID_PRIMARY).put("extra", "x"));
        assertThatThrownBy(entryExtra::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasRootCauseMessage(M_FIELDS);
        Call badHash = forged(scene, root -> entryOf(root, ID_PRIMARY).put("sealSha256", "xyz"));
        assertThatThrownBy(badHash::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasRootCauseMessage("Invalid SHA-256 sealSha256");
        Call nonText = forged(scene, root -> ((ArrayNode) entryOf(root, ID_PRIMARY).get(F_PLACEMENT_FLAGS)).add(1));
        refused(nonText, "Expected text");
        Call nonObject = forged(scene, root -> root.put(F_ZERO_PAIR, "x"));
        refused(nonObject, "Expected a JSON object");
        Call keyMismatch = forged(scene, root -> entryOf(root, ID_PRIMARY).put("exportId", ID_TIP));
        refused(keyMismatch, "export key differs");
        Call text = forged(scene, root -> root.put("schema", "1"));
        refused(text, "not an integer");
        Call duplicate = copied(scene);
        String raw = Files.readString(duplicate.summaryFile).replace("\"alpha\":\"1/100\"",
                "\"alpha\":\"1/100\",\"alpha\":\"1/100\"");
        writeWithDigest(duplicate.summaryFile, raw.getBytes(StandardCharsets.UTF_8));
        duplicate.sha = sha(raw);
        assertThatThrownBy(duplicate::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class);
    }

    @Test void aSummaryWithAnotherSchemaAlphaOrLimitationIsRefused() throws Exception {
        Scene scene = fullScene();
        refused(forged(scene, root -> root.put("schema", 2)), M_SCHEMA);
        refused(forged(scene, root -> root.put("alpha", "1/50")), M_SCHEMA);
        refused(forged(scene, root -> ((ArrayNode) root.get("limitations")).remove(0)), M_SCHEMA);
    }

    // ---------------------------------------------------------------- the bindings above the exports

    @Test void theInventoryFreezeAndParametersDigestsAreChecked() throws Exception {
        Scene scene = fullScene();
        refused(forged(scene, root -> root.put("inventorySha256", ZEROS)), "inventorySha256");
        refused(forged(scene, root -> root.put("freezeSha256", ZEROS)), "freezeSha256 against the file");
        refused(forged(scene, root -> root.put("parametersSha256", ZEROS)), "parametersSha256");
    }

    @Test void aFreezeFileChangedAfterTheAuditOrAnInventoryForAnotherFreezeIsRefused() throws Exception {
        Scene changedFile = fullScene();
        Files.writeString(changedFile.rig().freeze(), Files.readString(changedFile.rig().freeze()) + " ");
        Call file = new Call(changedFile);
        assertThatThrownBy(file::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasCauseInstanceOf(FreezeInventory.InvalidFreezeInventory.class);
        Scene scene = fullScene();
        Call otherInventory = new Call(scene);
        otherInventory.inventory = rig().verified();
        assertThatThrownBy(otherInventory::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasCauseInstanceOf(FreezeInventory.InvalidFreezeInventory.class);
    }

    @Test void theSealedSetMustEqualTheExistingIdsAndTheMaterial() throws Exception {
        Scene scene = fullScene();
        Call extraId = new Call(scene);
        extraId.existing = new TreeSet<>(extraId.existing);
        extraId.existing.add(ID_ASK);
        refused(extraId, M_EXISTING);
        Call fewerIds = new Call(scene);
        fewerIds.existing = new TreeSet<>(fewerIds.existing);
        fewerIds.existing.remove(ID_TIP);
        refused(fewerIds, M_EXISTING);
        Call fewerMaterial = new Call(scene);
        fewerMaterial.material = new TreeMap<>(fewerMaterial.material);
        fewerMaterial.material.remove(ID_TIP);
        refused(fewerMaterial, "against the material");
        Call moreMaterial = new Call(scene);
        moreMaterial.material = new TreeMap<>(moreMaterial.material);
        moreMaterial.material.put(ID_ASK, moreMaterial.material.get(ID_TIP));
        refused(moreMaterial, "against the material");
        Call incomplete = new Call(scene);
        incomplete.material = new TreeMap<>(incomplete.material);
        incomplete.material.put(ID_TIP, new EvaluationAudits.ExportMaterial(null, null));
        refused(incomplete, "material is incomplete");
        Call summaryDropsOne = forged(scene, root -> ((ObjectNode) root.get(EXPORTS)).remove(ID_TIP));
        refused(summaryDropsOne, M_EXISTING);
    }

    @Test void theZeroPairMapIsRecomputedFromTheDeclarations() throws Exception {
        Scene scene = mixedScene();
        refused(forged(scene, root -> ((ObjectNode) root.get(F_ZERO_PAIR)).put(ID_A_PAID, ZEROS)), F_ZERO_PAIR);
        refused(forged(scene, root -> ((ObjectNode) root.get(F_ZERO_PAIR)).remove(ID_A_PAID)), F_ZERO_PAIR);
        refused(forged(scene, root -> ((ObjectNode) root.get(F_ZERO_PAIR)).put(ID_A_MINI, ZEROS)), F_ZERO_PAIR);
        Call noDeclarations = new Call(scene);
        noDeclarations.zeroPairs = List.of();
        refused(noDeclarations, "neither sealed nor declared");
        Call changedFile = new Call(scene);
        Files.writeString(changedFile.zeroPairs.getFirst().exclusionsFile(), "{\"row\":2}\n");
        refused(changedFile, "exclusions digest differs");
        Scene sibling = mixedScene();
        Path exclusions = sibling.zeroPairs().getFirst().exclusionsFile();
        String name = exclusions.getFileName().toString();
        Files.writeString(exclusions.resolveSibling(name.substring(0, name.length() - ".exclusions.jsonl".length())), "x");
        refused(new Call(sibling), "sealed-export artefact");
    }

    @Test void theDecisionRecordTheDrawnSetAndTheNoRecordMarkerAreRecomputed() throws Exception {
        Scene scene = fullScene();
        refused(forged(scene, root -> root.put(F_RECORD, ZEROS)), F_RECORD);
        refused(forged(scene, root -> root.put(F_RECORD, EvaluationAudits.NO_RECORD)),
                F_RECORD);
        refused(forged(scene, root -> ((ArrayNode) root.get(F_DRAWN)).remove(0)), F_DRAWN);
        refused(forged(scene, root -> ((ArrayNode) root.get(F_DRAWN)).add(ASK_COMPANION)), F_DRAWN);
        Call otherRecord = new Call(scene);
        otherRecord.record = decisions(scene.rig(), Set.of(), false);
        refused(otherRecord, "sealed reserve exports differ");
        Call noRecord = new Call(scene);
        noRecord.record = null;
        refused(noRecord, "decision record is required");
        Call rewritten = new Call(scene);
        Path source = scene.record();
        Path variant = scene.rig().dir().resolve("variant-" + counter++ + ".json");
        IntegritySupport.create(variant, Files.readString(source).replace("2026-11-16T00:03:00Z", "2026-11-16T00:04:00Z")
                .getBytes(StandardCharsets.UTF_8));
        rewritten.record = variant;
        refused(rewritten, F_RECORD);
        Scene whole = wholeRunScene();
        refused(forged(whole, root -> root.put(F_RECORD, ZEROS)), F_RECORD);
        Call suppliedRecord = new Call(whole);
        suppliedRecord.record = decisions(whole.rig(), Set.of(), false);
        refused(suppliedRecord, "leaves no decision record");
    }

    @Test void theForbiddenWordsTheRoleDigestsAndTheManifestsAreRecomputed() throws Exception {
        Scene scene = fullScene();
        refused(forged(scene, root -> ((ArrayNode) root.get(F_WORDS)).remove(0)), F_WORDS);
        refused(forged(scene, root -> ((ArrayNode) root.get(F_WORDS)).add("ZZZZ")), F_WORDS);
        refused(forged(scene, root -> ((ObjectNode) root.get(F_ROLES))
                .put(FreezeInventory.ROLE_CLASS_A_RESERVE, ZEROS)), F_ROLES);
        refused(forged(scene, root -> ((ObjectNode) root.get(F_ROLES)).remove(FreezeInventory.ROLE_SPOT_PLAN)),
                F_ROLES);
        Path manifest = scene.rig().manifests().get(FreezeInventory.ROLE_CLASS_B_PRIMARY);
        Files.writeString(manifest, Files.readString(manifest) + NEWLINE);
        refused(new Call(scene), "not pinned by the freeze or its digest differs");
        Scene other = fullScene();
        Call missing = new Call(other);
        missing.manifests = new LinkedHashMap<>(other.rig().manifests());
        missing.manifests.remove(FreezeInventory.ROLE_SPOT_PLAN);
        refused(missing, "missing or not a file");
    }

    // ---------------------------------------------------------------- one entry at a time

    @Test void everyRecordedFieldOfAnExportEntryIsRecomputedOrRebound() throws Exception {
        Scene scene = fullScene();
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("kind", "kind");
        expected.put("placementCommitmentSha256", "placementCommitmentSha256");
        expected.put("sealSha256", "sealSha256");
        expected.put("armKeySha256", "armKeySha256");
        expected.put("placementSidecarSha256", "placementSidecarSha256");
        expected.put("packetSetSha256", "packetSetSha256");
        expected.put("frozenMapSha256", "frozenMapSha256");
        expected.put("placementReportSha256", "placement-audit.json digest");
        expected.put("featureReportSha256", "feature-audit.json digest");
        expected.put("seedCheck", "seedCheck");
        expected.put("commitmentAnchor", "commitmentAnchor");
        for (Map.Entry<String, String> field : expected.entrySet()) {
            for (String id : List.of(ID_A_PAID, ID_PRIMARY, ID_TIP)) {
                String value = switch (field.getKey()) {
                    case "kind" -> id.startsWith("CLASS_A") ? "CLASS_B" : "CLASS_A";
                    case "seedCheck" -> MISMATCH;
                    case "commitmentAnchor" -> UNANCHORED;
                    default -> ZEROS;
                };
                Call call = forged(scene, root -> entryOf(root, id).put(field.getKey(), value));
                refused(call, field.getValue());
            }
        }
    }

    @Test void aPacketChangedAddedOrRemovedAfterTheAuditIsRefused() throws Exception {
        Scene scene = fullScene();
        Path packets = scene.full().primary().audit().packets();
        Path tip = packets.resolve("STUDY_TIP.jsonl");
        String original = Files.readString(tip);
        Files.writeString(tip, original + NEWLINE);
        assertThatThrownBy(new Call(scene)::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasCauseInstanceOf(ArmKeySeal.SealBroken.class).hasStackTraceContaining("Packet bytes changed");
        Files.writeString(tip, original);
        new Call(scene).run();
        Path extra = Files.writeString(packets.resolve("EXTRA.jsonl"), "");
        assertThatThrownBy(new Call(scene)::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasStackTraceContaining(M_PACKET_SET);
        Files.delete(extra);
        Files.delete(tip);
        assertThatThrownBy(new Call(scene)::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasStackTraceContaining(M_PACKET_SET);
    }

    @Test void aSealReplacedOrWithEditedFieldsOrForAnotherExportIsRefused() throws Exception {
        Scene replaced = fullScene();
        Sealed primary = replaced.full().primary();
        Files.delete(primary.audit().seal());
        Files.delete(IntegritySupport.detached(primary.audit().seal()));
        ArmKeySeal.seal(primary.key(), primary.audit().packets(), primary.audit().seal(), "2026-11-20T00:00:00Z",
                primary.sidecar());
        refused(new Call(replaced), "sealSha256");
        for (String field : List.of("placementCommitmentSha256", "placementExportId")) {
            Scene scene = fullScene();
            Path seal = scene.full().paid().audit().seal();
            ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(seal));
            node.put(field, "placementExportId".equals(field) ? ID_A_MINI : ZEROS);
            writeWithDigest(seal, IntegritySupport.JSON.writeValueAsBytes(node));
            refused(new Call(scene), M_CARRY);
        }
        Scene wrong = fullScene();
        Call call = new Call(wrong);
        call.material = new TreeMap<>(call.material);
        call.material.put(ID_A_MINI, new EvaluationAudits.ExportMaterial(wrong.full().primary().audit().packets(),
                wrong.full().primary().audit().seal()));
        refused(call, M_CARRY);
        Scene corrupt = fullScene();
        Files.writeString(corrupt.full().mini().audit().seal(), Files.readString(corrupt.full().mini().audit().seal()) + " ");
        assertThatThrownBy(new Call(corrupt)::run).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasCauseInstanceOf(ArmKeySeal.SealBroken.class);
    }

    @Test void everyReportFileAndItsDetachedDigestAreCheckedAndTheDirectoryHoldsNothingElse() throws Exception {
        Scene scene = fullScene();
        String stem = ID_PRIMARY.replace(':', '-');
        for (String suffix : List.of(PLACEMENT_SUFFIX, FEATURE_SUFFIX)) {
            Call changed = copied(scene);
            Path report = changed.directory().resolve(stem + suffix);
            Files.writeString(report, Files.readString(report) + " ");
            refused(changed, suffix.substring(1) + " digest");
            Call sidecar = copied(scene);
            Files.writeString(IntegritySupport.detached(sidecar.directory().resolve(stem + suffix)), ZEROS + NEWLINE);
            refused(sidecar, M_DETACHED);
            Call noSidecar = copied(scene);
            Files.delete(IntegritySupport.detached(noSidecar.directory().resolve(stem + suffix)));
            refused(noSidecar, M_DETACHED);
            Call missing = copied(scene);
            Files.delete(missing.directory().resolve(stem + suffix));
            refused(missing, "Report file is missing");
        }
        Call extraFile = copied(scene);
        Files.writeString(extraFile.directory().resolve("notes.txt"), "x");
        refused(extraFile, EXPECTED_SET);
        Call extraDirectory = copied(scene);
        Files.createDirectory(extraDirectory.directory().resolve("nested"));
        refused(extraDirectory, "not a file");
        Call unrelatedReport = copied(scene);
        Files.copy(unrelatedReport.directory().resolve(stem + PLACEMENT_SUFFIX),
                unrelatedReport.directory().resolve("CLASS_B_RESERVE-ASK_COMPANION" + PLACEMENT_SUFFIX));
        refused(unrelatedReport, EXPECTED_SET);
        Scene whole = wholeRunScene();
        Call wholeExtra = copied(whole);
        Files.writeString(wholeExtra.directory().resolve("leftover.json"), "{}");
        refused(wholeExtra, EXPECTED_SET);
    }

    @Test void aMissingInputIsRefusedAndNoInputIsModified() throws Exception {
        Scene scene = fullScene();
        Call honest = new Call(scene);
        assertThatThrownBy(() -> EvaluationAudits.verifySummary(null, honest.sha, honest.inventory, honest.existing,
                honest.zeroPairs, honest.record, honest.freeze, honest.manifests, honest.material, honest.root))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class).hasMessageContaining("Every input");
        Call nullMaterial = new Call(scene);
        nullMaterial.material = null;
        refused(nullMaterial, "Every input");
        Map<String, byte[]> before = snapshot(scene.rig().dir());
        for (int index = 0; index < 2; index++) new Call(scene).run();
        Call bad = new Call(scene);
        bad.sha = ZEROS;
        refused(bad, M_DIGEST);
        Map<String, byte[]> after = snapshot(scene.rig().dir());
        assertThat(after.keySet()).isEqualTo(before.keySet());
        before.forEach((name, bytes) -> assertThat(after.get(name)).as(name).isEqualTo(bytes));
    }

    @Test void aVerifiedHandleCannotBeConstructedOutsideVerifySummary() {
        assertThat(Modifier.isFinal(EvaluationAudits.Verified.class.getModifiers())).isTrue();
        Constructor<?>[] constructors = EvaluationAudits.Verified.class.getDeclaredConstructors();
        assertThat(constructors).isNotEmpty();
        for (Constructor<?> constructor : constructors)
            assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue();
    }
}
