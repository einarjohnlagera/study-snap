package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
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
 * Brief 5g-2a tests for {@link EvaluationAudits}. ONE real-shaped fixture: a freeze that passes
 * {@code FreezeInventory.verify} (seven distinct placement commitments, five pinned manifest roles, a copy
 * of the real FRB parameters with a digest sidecar) and REAL sealed, locked and opened exports whose
 * sidecars bind that same freeze. Reused from existing tests (copied into this class, named here): the
 * freeze, parameters, manifest and plan builders of FreezeInventoryTest; the class-A and class-B case rows
 * of FreezeInventoryTest (originally RealShapedClassAChainTest and ScopedClassBFixtureBuilder); the lock,
 * finding, binding and timestamps of ArmKeyGateFixtures; the tamper-then-reseal pattern of
 * PlacementSealIntegrationTest. The only key openings and seals in the new code live in this test class.
 * Arm names (BASELINE_MINI, BASELINE_41, LUNA) and the class-B CANDIDATE label are the real grammar.
 * D = S_r disjoint-union Z_r: receipts, bundle parts and verdicts use D; provenance reserves, locks,
 * anchors, ledgers, opens, R28 and audits use S_r. Z_r requires sealed CLASS_B_PRIMARY; a zero-pair
 * primary refuses every reserve declaration.
 */
class EvaluationAuditsTest {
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
    private static final String CANDIDATE = "CANDIDATE";
    private static final String VERIFIED = "VERIFIED";
    private static final String FREEZE = "FREEZE";
    private static final String PLAN_STEMS = "stems";
    private static final String EXPECTED_MINI_MAP = "{\"BOARD_EXAM\":[\"a-board\"],"
            + "\"LONG_EXAM_BOARD_EXAM_POOL\":[\"a-long-b\"],\"LONG_EXAM_DIRECT\":[\"a-long-d\"],"
            + "\"LONG_EXAM_LONG_EXAM_POOL\":[\"a-long-p\"],\"NOTE_ADAPTIVE\":[\"a-note\"],"
            + "\"PLAN_ADAPTIVE\":[\"a-plan\"],\"TEACHER_QUIZ\":[\"a-teacher\"]}";
    private static final String EXPECTED_PAID_MAP = "{\"INTERVIEW_GENERATION\":[\"a-interview\"]}";
    private static final String EXPECTED_PRIMARY_MAP =
            "{\"ASK_COMPANION\":[\"b-ask-1\"],\"STUDY_TIP\":[\"b-tip-1\",\"b-tip-2\"]}";
    private static final String EXPECTED_TIP_RESERVE_MAP = "{\"STUDY_TIP\":[\"r-tip-1\"]}";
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
        List<String> text = rows.stream().map(EvaluationAuditsTest::json).toList();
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

    private void refuseAndWriteNothing(Rig rig, List<EvaluationAudits.ExportAudit> exports, Set<String> existing,
                                       List<ZeroPairExports.Declaration> zeroPairs, Path record, String message) {
        Path out = out(rig);
        assertThatThrownBy(() -> EvaluationAudits.run(exports, existing, zeroPairs, record, rig.verified(),
                rig.freeze(), rig.manifests(), out, ALPHA, rig.tree()))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class).hasMessageContaining(message);
        assertThat(out).doesNotExist();
    }

    private void refuse(Rig rig, List<EvaluationAudits.ExportAudit> exports,
                        List<ZeroPairExports.Declaration> zeroPairs, Path record, String message) {
        refuseAndWriteNothing(rig, exports, idsOf(exports), zeroPairs, record, message);
    }

    // ---------------------------------------------------------------- the clean run

    @Test void aCleanSealedRunWritesReportsAndACanonicalSummaryBoundToTheFreezeAndTheMaterial() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Map<String, byte[]> before = snapshot(rig.dir());
        Path out = out(rig);
        EvaluationAudits.Summary summary = gate(rig, full.all(), List.of(), full.record(), out);
        Map<String, byte[]> after = snapshot(rig.dir());
        before.forEach((name, bytes) -> assertThat(after.get(name)).as(name).isEqualTo(bytes));
        assertThat(names(out)).hasSize(18).contains(EvaluationAudits.SUMMARY_FILE,
                EvaluationAudits.SUMMARY_FILE + ".sha256", "CLASS_A-BASELINE_41-LUNA.placement-audit.json",
                "CLASS_A-BASELINE_MINI-LUNA.feature-audit.json.sha256",
                "CLASS_B_RESERVE-STUDY_TIP.placement-audit.json", "CLASS_B_PRIMARY.feature-audit.json");
        assertThat(summary.exports().keySet()).containsExactly(ID_A_PAID, ID_A_MINI, ID_PRIMARY, ID_TIP);
        for (EvaluationAudits.ExportEntry entry : summary.exports().values()) {
            String stem = entry.exportId().replace(':', '-');
            Path placement = out.resolve(stem + ".placement-audit.json");
            Path features = out.resolve(stem + ".feature-audit.json");
            assertThat(entry.placementReportSha256()).isEqualTo(digestOf(placement))
                    .isEqualTo(Files.readString(IntegritySupport.detached(placement)).trim());
            assertThat(entry.featureReportSha256()).isEqualTo(digestOf(features));
            assertThat(Files.readString(IntegritySupport.detached(features))).isEqualTo(digestOf(features) + NEWLINE);
            assertThat(entry.placementCommitmentSha256()).isEqualTo(rig.secrets().get(entry.exportId()).commitment());
            Sealed source = switch (entry.exportId()) {
                case ID_A_MINI -> full.mini();
                case ID_A_PAID -> full.paid();
                case ID_PRIMARY -> full.primary();
                default -> full.tipReserve();
            };
            ArmKeySeal.Seal seal = ArmKeySeal.load(source.audit().seal());
            assertThat(entry.sealSha256()).isEqualTo(IntegritySupport.detachedHash(source.audit().seal()));
            assertThat(entry.armKeySha256()).isEqualTo(seal.armKeySha256());
            assertThat(entry.placementSidecarSha256()).isEqualTo(seal.placementSidecarSha256());
            StringBuilder pairs = new StringBuilder();
            for (ArmKeySeal.PacketFile file : seal.packetFiles())
                pairs.append(file.name()).append(':').append(digestOf(source.audit().packets().resolve(file.name())))
                        .append(NEWLINE);
            assertThat(entry.packetSetSha256()).isEqualTo(FreezeRecord.sha256(pairs.toString()
                    .getBytes(StandardCharsets.UTF_8)));
            assertThat(entry.seedCheck()).isEqualTo(VERIFIED);
            assertThat(entry.commitmentAnchor()).isEqualTo(FREEZE);
            assertThat(entry.kind()).isEqualTo(entry.exportId().startsWith("CLASS_A") ? "CLASS_A" : "CLASS_B");
        }
        assertThat(summary.exports().get(ID_A_MINI).frozenMapSha256()).isEqualTo(sha(EXPECTED_MINI_MAP));
        assertThat(summary.exports().get(ID_A_PAID).frozenMapSha256()).isEqualTo(sha(EXPECTED_PAID_MAP));
        assertThat(summary.exports().get(ID_PRIMARY).frozenMapSha256()).isEqualTo(sha(EXPECTED_PRIMARY_MAP));
        assertThat(summary.exports().get(ID_TIP).frozenMapSha256()).isEqualTo(sha(EXPECTED_TIP_RESERVE_MAP));
        assertThat(summary.freezeSha256()).isEqualTo(rig.freezeSha()).isEqualTo(rig.verified().freezeSha256());
        assertThat(summary.inventorySha256()).isEqualTo(rig.verified().inventorySha256());
        assertThat(summary.parametersSha256()).isEqualTo(rig.verified().parametersSha256());
        assertThat(summary.manifestSha256s()).containsOnlyKeys(FreezeInventory.ROLE_CLASS_A_PRIMARY,
                FreezeInventory.ROLE_CLASS_A_RESERVE, FreezeInventory.ROLE_CLASS_B_PRIMARY,
                FreezeInventory.ROLE_CLASS_B_RESERVE, FreezeInventory.ROLE_SPOT_PLAN);
        rig.manifests().forEach((role, file) -> assertThat(summary.manifestSha256s().get(role))
                .isEqualTo(digestOf(file)));
        assertThat(summary.forbiddenWords()).containsExactly(PAID, MINI, LUNA, ARM_MINI, ARM_NEW, ARM_PAID)
                .doesNotHaveDuplicates();
        assertThat(summary.zeroPair()).isEmpty();
        assertThat(summary.drawnWorkflows()).containsExactly(STUDY_TIP);
        assertThat(summary.reserveDecisionRecordSha256()).isEqualTo(IntegritySupport.detachedHash(full.record()));
        assertThat(summary.alpha()).isEqualTo("1/100");
        byte[] summaryBytes = Files.readAllBytes(out.resolve(EvaluationAudits.SUMMARY_FILE));
        assertThat(new String(summaryBytes, StandardCharsets.UTF_8)).isEqualTo(EvaluationAudits.render(summary))
                .doesNotEndWith(NEWLINE);
        assertThat(summary.sha256()).isEqualTo(FreezeRecord.sha256(summaryBytes))
                .isEqualTo(IntegritySupport.detachedHash(out.resolve(EvaluationAudits.SUMMARY_FILE)));
        assertNoLeaks(out, rig);
    }

    private static String sha(String text) { return FreezeRecord.sha256(text.getBytes(StandardCharsets.UTF_8)); }

    private void assertNoLeaks(Path out, Rig rig) throws Exception {
        for (Path file : Files.list(out).toList()) {
            String text = Files.readString(file);
            assertThat(text).as(file.getFileName().toString()).doesNotContain(out.toString(), temp.toString(),
                    "case-", "blind-", "sealedAtUtc", ArmKeyGateFixtures.SEALED, ArmKeyGateFixtures.OPENED);
            rig.secrets().values().forEach(secret -> assertThat(text).doesNotContain(secret.hex()));
        }
    }

    @Test void subgroupedStemsAndTheReserveRowsAreReportedUnderTheirPacketStems() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Path out = out(rig);
        gate(rig, full.all(), List.of(), full.record(), out);
        JsonNode mini = IntegritySupport.JSON.readTree(out.resolve("CLASS_A-BASELINE_MINI-LUNA.placement-audit.json")
                .toFile());
        assertThat(mini.path("workflows").fieldNames()).toIterable().containsExactly(BOARD,
                "LONG_EXAM_BOARD_EXAM_POOL", "LONG_EXAM_DIRECT", "LONG_EXAM_LONG_EXAM_POOL", NOTE, PLAN, TEACHER);
        JsonNode reserve = IntegritySupport.JSON.readTree(out.resolve("CLASS_B_RESERVE-STUDY_TIP.placement-audit.json")
                .toFile());
        assertThat(reserve.path("workflows").size()).isZero();
        assertThat(reserve.path("reserveWorkflows").fieldNames()).toIterable().containsExactly(STUDY_TIP);
    }

    @Test void twoRunsIntoDifferentDirectoriesAreByteIdentical() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Path first = out(rig);
        Path second = out(rig);
        EvaluationAudits.Summary one = gate(rig, full.all(), List.of(), full.record(), first);
        EvaluationAudits.Summary two = gate(rig, full.all(), List.of(), full.record(), second);
        assertThat(two).isEqualTo(one);
        assertThat(names(second)).isEqualTo(names(first));
        for (String name : names(first))
            assertThat(Files.readAllBytes(second.resolve(name))).as(name).isEqualTo(Files.readAllBytes(first.resolve(name)));
    }

    @Test void aTwoOverTwoHundredAlphaIsAcceptedAndWritesTheSameBytesAsOneOverOneHundred() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Path plain = out(rig);
        Path unreduced = out(rig);
        gate(rig, full.all(), List.of(), full.record(), plain);
        gate(rig, full.all(), List.of(), full.record(), unreduced, Rational.of(2, 200));
        for (String name : names(plain))
            assertThat(Files.readAllBytes(unreduced.resolve(name))).as(name).isEqualTo(Files.readAllBytes(plain.resolve(name)));
        assertThat(Files.readString(plain.resolve("CLASS_B_PRIMARY.feature-audit.json")))
                .contains("\"alpha\":{\"num\":1,\"den\":100}");
    }

    @Test void anyOtherAlphaOrAMissingInputIsRefusedBeforeAnythingIsWritten() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        for (Rational alpha : List.of(Rational.of(1, 20), Rational.of(1, 101), Rational.of(2, 100).dividedBy(1))) {
            Path out = out(rig);
            List<EvaluationAudits.ExportAudit> exports = full.all();
            assertThatThrownBy(() -> gate(rig, exports, List.of(), full.record(), out, alpha))
                    .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class);
            assertThat(out).doesNotExist();
        }
        Path out = out(rig);
        List<EvaluationAudits.ExportAudit> exports = full.all();
        assertThatThrownBy(() -> EvaluationAudits.run(exports, idsOf(exports), List.of(), full.record(),
                rig.verified(), rig.freeze(), rig.manifests(), out, null, rig.tree()))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class);
        assertThat(out).doesNotExist();
    }

    // ---------------------------------------------------------------- whole run and zero-pair

    @Test void aWholeRunWithEveryExportZeroPairIsLegalAndStillWritesASummary() throws Exception {
        Rig rig = rig();
        List<ZeroPairExports.Declaration> declared = List.of(zeroPair(rig, ID_A_MINI), zeroPair(rig, ID_A_PAID),
                zeroPair(rig, ID_PRIMARY));
        Path out = out(rig);
        EvaluationAudits.Summary summary = gate(rig, List.of(), declared, null, out);
        assertThat(summary.exports()).isEmpty();
        assertThat(summary.zeroPair()).containsOnlyKeys(ID_A_MINI, ID_A_PAID, ID_PRIMARY);
        declared.forEach(declaration -> assertThat(summary.zeroPair().get(declaration.exportId()))
                .isEqualTo(declaration.expectedExclusionsSha256()));
        assertThat(summary.reserveDecisionRecordSha256()).isEqualTo("NONE_ZERO_PAIR_CLASS_B_PRIMARY");
        assertThat(summary.drawnWorkflows()).isEmpty();
        assertThat(names(out)).containsExactly(EvaluationAudits.SUMMARY_FILE, EvaluationAudits.SUMMARY_FILE + ".sha256");
    }

    @Test void oneZeroPairClassAExportBesideSealedExportsIsLegal() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed primary = sealed(rig, ID_PRIMARY);
        ZeroPairExports.Declaration declaration = zeroPair(rig, ID_A_PAID);
        Path record = decisions(rig, Set.of(), false);
        Path out = out(rig);
        EvaluationAudits.Summary summary = gate(rig, inputs(mini, primary), List.of(declaration), record, out);
        assertThat(summary.exports().keySet()).containsExactly(ID_A_MINI, ID_PRIMARY);
        assertThat(summary.zeroPair()).containsOnlyKeys(ID_A_PAID);
        assertThat(summary.drawnWorkflows()).isEmpty();
        assertThat(names(out)).hasSize(10);
    }

    @Test void aZeroPairClassBPrimaryRefusesARecordAndARecordLessSealedPrimaryRefusesToo() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed paid = sealed(rig, ID_A_PAID);
        ZeroPairExports.Declaration primary = zeroPair(rig, ID_PRIMARY);
        refuse(rig, inputs(mini, paid), List.of(primary), decisions(rig, Set.of(), false), "no decision record");
        Sealed sealedPrimary = sealed(rig, ID_PRIMARY);
        refuse(rig, inputs(mini, paid, sealedPrimary), List.of(), null, "decision record is required");
    }

    @Test void aZeroPairClassBPrimaryRefusesAnyReserveExport() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed paid = sealed(rig, ID_A_PAID);
        Sealed reserve = sealed(rig, ID_TIP);
        refuse(rig, inputs(mini, paid, reserve), List.of(zeroPair(rig, ID_PRIMARY)), null,
                "reserve export cannot exist");
    }

    @Test void aRecordMissingAClassBWorkflowIsRefused() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        refuse(rig, full.all(), List.of(), decisions(rig, Set.of(STUDY_TIP), true), "decision record workflows");
    }

    @Test void drawnReservesMustBeExportedAndUndrawnReservesMustNotBe() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed paid = sealed(rig, ID_A_PAID);
        Sealed primary = sealed(rig, ID_PRIMARY);
        Sealed tip = sealed(rig, ID_TIP);
        refuse(rig, inputs(mini, paid, primary), List.of(), decisions(rig, Set.of(STUDY_TIP), false),
                "sealed reserve exports differ");
        refuse(rig, inputs(mini, paid, primary, tip), List.of(), decisions(rig, Set.of(), false),
                "sealed reserve exports differ");
        Sealed ask = sealed(rig, ID_ASK);
        refuse(rig, inputs(mini, paid, primary, tip, ask), List.of(), decisions(rig, Set.of(STUDY_TIP), false),
                "sealed reserve exports differ");
    }

    @Test void aDerivedNonReserveExportNeitherSealedNorDeclaredIsRefused() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed primary = sealed(rig, ID_PRIMARY);
        refuse(rig, inputs(mini, primary), List.of(), decisions(rig, Set.of(), false), "neither sealed nor declared");
    }

    @Test void anExportOutsideTheDerivedSetADuplicateAndAnExistingSetMismatchAreRefused() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        EvaluationAudits.ExportAudit stray = new EvaluationAudits.ExportAudit("CLASS_A:BASELINE_MINI-OTHER",
                full.mini().audit().packets(), full.mini().audit().seal(), full.mini().audit().opened());
        List<EvaluationAudits.ExportAudit> withStray = new ArrayList<>(full.all());
        withStray.add(stray);
        refuse(rig, withStray, List.of(), full.record(), "outside the derived export-id set");
        List<EvaluationAudits.ExportAudit> duplicated = new ArrayList<>(full.all());
        duplicated.add(full.mini().audit().asInput());
        refuseAndWriteNothing(rig, duplicated, idsOf(full.all()), List.of(), full.record(), "incomplete or duplicated");
        Set<String> existing = new TreeSet<>(idsOf(full.all()));
        existing.add(ID_ASK);
        refuseAndWriteNothing(rig, full.all(), existing, List.of(), full.record(), "differ from the declared");
    }

    @Test void everyZeroPairPreCheckRefusesWithNothingWritten() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed paid = sealed(rig, ID_A_PAID);
        Sealed primary = sealed(rig, ID_PRIMARY);
        Path record = decisions(rig, Set.of(), false);
        ZeroPairExports.Declaration declared = zeroPair(rig, ID_A_PAID);
        refuse(rig, inputs(mini, paid, primary), List.of(declared), record, "both sealed and declared");
        refuse(rig, inputs(mini, primary), List.of(zeroPair(rig, ID_TIP)), record,
                "zero-pair reserve export is not drawn: " + STUDY_TIP);
        ZeroPairExports.Declaration again = zeroPair(rig, ID_A_PAID);
        refuse(rig, inputs(mini, primary), List.of(again, again), record, "incomplete or duplicated");
        refuse(rig, inputs(mini, primary), List.of(zeroPair(rig, "CLASS_A:ZZZZ-LUNA")), record, "non-reserve derived set");
        ZeroPairExports.Declaration wrongDigest = new ZeroPairExports.Declaration(ID_A_PAID,
                declared.exclusionsFile(), "0".repeat(64));
        refuse(rig, inputs(mini, primary), List.of(wrongDigest), record, "digest differs");
        ZeroPairExports.Declaration badDigest = new ZeroPairExports.Declaration(ID_A_PAID,
                declared.exclusionsFile(), "NOT-A-DIGEST");
        refuse(rig, inputs(mini, primary), List.of(badDigest), record, "digest differs");
        Path plain = Files.writeString(Files.createDirectories(rig.dir().resolve("plain")).resolve("x.jsonl"), "x\n");
        refuse(rig, inputs(mini, primary), List.of(new ZeroPairExports.Declaration(ID_A_PAID, plain, digestOf(plain))),
                record, "exclusions file name");
        Path bare = Files.writeString(Files.createDirectories(rig.dir().resolve("bare")).resolve(".exclusions.jsonl"),
                "x\n");
        refuse(rig, inputs(mini, primary), List.of(new ZeroPairExports.Declaration(ID_A_PAID, bare, digestOf(bare))),
                record, "exclusions file name");
        refuse(rig, inputs(mini, primary), List.of(new ZeroPairExports.Declaration(ID_A_PAID, null, "0".repeat(64))),
                record, "incomplete or duplicated");
    }

    @Test void eachSiblingArtefactBesideAZeroPairExclusionsFileRefuses() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed primary = sealed(rig, ID_PRIMARY);
        Path record = decisions(rig, Set.of(), false);
        for (int sibling = 0; sibling < 3; sibling++) {
            ZeroPairExports.Declaration declaration = zeroPair(rig, ID_A_PAID);
            String name = declaration.exclusionsFile().getFileName().toString();
            Path armFile = declaration.exclusionsFile().resolveSibling(name.substring(0,
                    name.length() - ".exclusions.jsonl".length()));
            Path artefact = switch (sibling) {
                case 0 -> armFile;
                case 1 -> PlacementSidecar.beside(armFile);
                default -> BlindLeakRules.reportPath(armFile);
            };
            Files.writeString(artefact, "x");
            refuse(rig, inputs(mini, primary), List.of(declaration), record, "sealed-export artefact");
        }
    }

    @Test void aSealForADeclaredZeroPairIdRefuses() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed paid = sealed(rig, ID_A_PAID);
        Sealed primary = sealed(rig, ID_PRIMARY);
        EvaluationAudits.ExportAudit relabelled = new EvaluationAudits.ExportAudit(ID_A_MINI,
                paid.audit().packets(), paid.audit().seal(), paid.audit().opened());
        refuse(rig, List.of(relabelled, primary.audit().asInput()), List.of(zeroPair(rig, ID_A_PAID)),
                decisions(rig, Set.of(), false), "seal names a declared zero-pair");
        assertThat(mini.audit().id()).isEqualTo(ID_A_MINI);
    }

    // ---------------------------------------------------------------- the per-export checks (rule g)

    @Test void anOpenedKeyOrSealFromAnotherExportIsRefused() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        EvaluationAudits.ExportAudit wrongKey = new EvaluationAudits.ExportAudit(ID_A_MINI,
                full.mini().audit().packets(), full.mini().audit().seal(), full.paid().audit().opened());
        List<EvaluationAudits.ExportAudit> keyed = replace(full.all(), wrongKey);
        refuse(rig, keyed, List.of(), full.record(), "opened key does not carry");
        EvaluationAudits.ExportAudit wrongSeal = new EvaluationAudits.ExportAudit(ID_A_MINI,
                full.mini().audit().packets(), full.paid().audit().seal(), full.mini().audit().opened());
        refuse(rig, replace(full.all(), wrongSeal), List.of(), full.record(), "seal does not carry");
    }

    private static List<EvaluationAudits.ExportAudit> replace(List<EvaluationAudits.ExportAudit> all,
                                                              EvaluationAudits.ExportAudit changed) {
        List<EvaluationAudits.ExportAudit> result = new ArrayList<>();
        for (EvaluationAudits.ExportAudit export : all)
            result.add(export.exportId().equals(changed.exportId()) ? changed : export);
        return result;
    }

    @Test void aLegacyExportWithoutAPlacementDeclarationIsRefused() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed paid = sealed(rig, ID_A_PAID);
        Path root = Files.createDirectories(rig.dir().resolve("legacy"));
        List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>();
        for (ClassBCaseManifest.Case fixture : rig.bPrimary()) {
            outputs.add(new ClassBBlindPacketExport.Output(fixture.fixtureId(), ClassBScoreAggregator.Arm.BASELINE, "Short."));
            outputs.add(new ClassBBlindPacketExport.Output(fixture.fixtureId(), ClassBScoreAggregator.Arm.CANDIDATE,
                    "A longer answer for the second arm."));
        }
        ClassBBlindPacketExport.export(rig.bPrimary(), outputs, root.resolve(PACKETS), root.resolve(ARM_FILE), 17L);
        Path seal = root.resolve("seal.json");
        ArmKeySeal.seal(root.resolve(ARM_FILE), root.resolve(PACKETS), seal, ArmKeyGateFixtures.SEALED);
        Path finding = ArmKeyGateFixtures.findings(root);
        Path lock = ArmKeyGateFixtures.lock(root, seal, finding, LockRecord.Kind.PRIMARY);
        ArmKeyAccess.OpenedKey opened = ArmKeyAccess.open(root.resolve(ARM_FILE), seal,
                List.of(ArmKeyGateFixtures.binding(lock, seal, finding)), Set.of(LockRecord.Kind.PRIMARY),
                root.resolve("access.jsonl"), ArmKeyGateFixtures.OPENED, "legacy export test");
        List<EvaluationAudits.ExportAudit> exports = new ArrayList<>(inputs(mini, paid));
        exports.add(new EvaluationAudits.ExportAudit(ID_PRIMARY, root.resolve(PACKETS), seal, opened));
        refuse(rig, exports, List.of(), decisions(rig, Set.of(), false), "seal does not carry");
    }

    @Test void aRevealWhoseArmsDifferFromTheIdIsRefused() throws Exception {
        // Unreachable behind the exporter (it derives the id from the arms); built by editing the sidecar
        // before sealing, which is the only way a seal and a reveal can disagree with the id.
        Rig rig = rig();
        Sealed forged = sealed(rig, ID_A_MINI, null, sidecar -> {
            try { Files.writeString(sidecar, Files.readString(sidecar).replace("\"firstArm\":\"BASELINE_MINI\"",
                    "\"firstArm\":\"BASELINE_41\"")); }
            catch (Exception exception) { throw new IllegalStateException(exception); }
        });
        Sealed paid = sealed(rig, ID_A_PAID);
        Sealed primary = sealed(rig, ID_PRIMARY);
        refuse(rig, inputs(forged, paid, primary), List.of(), decisions(rig, Set.of(), false), "arms differ from the export id");
    }

    @Test void aClassBRevealWhoseKindDiffersFromTheIdIsRefused() throws Exception {
        // Forged by editing the sidecar before sealing; the exporter never writes this combination.
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed paid = sealed(rig, ID_A_PAID);
        Sealed forged = sealed(rig, ID_PRIMARY, null, sidecar -> {
            try { Files.writeString(sidecar, Files.readString(sidecar).replace("\"kind\":\"CLASS_B\"",
                    "\"kind\":\"CLASS_A\"")); }
            catch (Exception exception) { throw new IllegalStateException(exception); }
        });
        refuse(rig, inputs(mini, paid, forged), List.of(), decisions(rig, Set.of(), false), "kind differs");
    }

    // ---------------------------------------------------------------- each integrity failure blocks and writes nothing

    @Test void aTamperedPacketAfterSealingAndAnUnreadablePacketDirectoryBlock() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Files.writeString(full.primary().audit().packets().resolve("STUDY_TIP.jsonl"),
                Files.readString(full.primary().audit().packets().resolve("STUDY_TIP.jsonl")) + NEWLINE);
        refuse(rig, full.all(), List.of(), full.record(), "SealBroken");
        Rig other = rig();
        Full second = full(other);
        try (Stream<Path> files = Files.list(second.mini().audit().packets())) {
            for (Path file : files.toList()) Files.delete(file);
        }
        Files.delete(second.mini().audit().packets());
        refuse(other, second.all(), List.of(), second.record(), "SealBroken");
    }

    @Test void aCorruptSealBlocks() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Files.writeString(full.paid().audit().seal(), Files.readString(full.paid().audit().seal()) + " ");
        refuse(rig, full.all(), List.of(), full.record(), "SealBroken");
    }

    @Test void aTamperedPlacementThatIsResealedBlocksWithAMismatch() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed paid = sealed(rig, ID_A_PAID);
        Sealed primary = sealed(rig, ID_PRIMARY, packets -> flipFirstPlacement(packets.resolve("STUDY_TIP.jsonl")), null);
        Path record = decisions(rig, Set.of(), false);
        PlacementAudit.Report report = PlacementAudit.run(primary.audit().packets(), primary.audit().seal(), CANDIDATE,
                primary.audit().opened(), ALPHA, ID_PRIMARY, Map.of(STUDY_TIP, Set.of("b-tip-1", "b-tip-2"),
                        ASK_COMPANION, Set.of("b-ask-1")), rig.freeze());
        assertThat(report.seedCheck()).isEqualTo("MISMATCH");
        refuse(rig, inputs(mini, paid, primary), List.of(), record, "not verified against the freeze");
    }

    private static void flipFirstPlacement(Path packet) {
        try {
            List<String> lines = new ArrayList<>(Files.readAllLines(packet));
            ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(lines.getFirst());
            for (JsonNode output : node.path("outputs")) {
                ObjectNode shown = (ObjectNode) output;
                shown.put("placement", "A".equals(shown.path("placement").asText()) ? "B" : "A");
            }
            lines.set(0, node.toString());
            Files.writeString(packet, String.join(NEWLINE, lines) + NEWLINE);
        } catch (Exception exception) { throw new IllegalStateException(exception); }
    }

    @Test void aMetadataProblemBlocksAfterPlacementWasVerified() throws Exception {
        Rig rig = rig();
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed paid = sealed(rig, ID_A_PAID);
        Sealed primary = sealed(rig, ID_PRIMARY, packets -> addFixtureKey(packets.resolve("STUDY_TIP.jsonl")), null);
        Path record = decisions(rig, Set.of(), false);
        PlacementAudit.Report report = PlacementAudit.run(primary.audit().packets(), primary.audit().seal(), CANDIDATE,
                primary.audit().opened(), ALPHA, ID_PRIMARY, Map.of(STUDY_TIP, Set.of("b-tip-1", "b-tip-2"),
                        ASK_COMPANION, Set.of("b-ask-1")), rig.freeze());
        assertThat(report.seedCheck()).isEqualTo(VERIFIED);
        Path out = out(rig);
        List<EvaluationAudits.ExportAudit> exports = inputs(mini, paid, primary);
        assertThatThrownBy(() -> gate(rig, exports, List.of(), record, out))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasCauseInstanceOf(PacketMetadataScan.MetadataLeak.class);
        assertThat(out).doesNotExist();
    }

    private static void addFixtureKey(Path packet) {
        try {
            List<String> lines = new ArrayList<>(Files.readAllLines(packet));
            ObjectNode node = (ObjectNode) IntegritySupport.JSON.readTree(lines.getFirst());
            ((ObjectNode) node.path("fixture")).put("extraKey", "x");
            lines.set(0, node.toString());
            Files.writeString(packet, String.join(NEWLINE, lines) + NEWLINE);
        } catch (Exception exception) { throw new IllegalStateException(exception); }
    }

    @Test void theForbiddenWordSetComesFromTheFreezeArmNamesAndArmStrings() throws Exception {
        for (String word : List.of(ARM_NEW, ARM_PAID, ARM_MINI)) {
            Rig rig = rig();
            Sealed mini = sealed(rig, ID_A_MINI, packets -> addSourceText(packets.resolve("NOTE_ADAPTIVE.jsonl"), word), null);
            Sealed paid = sealed(rig, ID_A_PAID);
            Sealed primary = sealed(rig, ID_PRIMARY);
            Path record = decisions(rig, Set.of(), false);
            Path out = out(rig);
            List<EvaluationAudits.ExportAudit> exports = inputs(mini, paid, primary);
            Throwable failure = org.assertj.core.api.Assertions.catchThrowable(() -> gate(rig, exports, List.of(), record, out));
            assertThat(failure).isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                    .hasCauseInstanceOf(PacketMetadataScan.MetadataLeak.class);
            assertThat(((PacketMetadataScan.MetadataLeak) failure.getCause()).problems().toString())
                    .contains("forbidden token " + word);
            assertThat(out).doesNotExist();
        }
    }

    private static void addSourceText(Path packet, String word) {
        try {
            List<String> lines = new ArrayList<>(Files.readAllLines(packet));
            lines.set(0, lines.getFirst().replace(NOTE_TEXT, NOTE_TEXT + " " + word));
            Files.writeString(packet, String.join(NEWLINE, lines) + NEWLINE);
        } catch (Exception exception) { throw new IllegalStateException(exception); }
    }

    @Test void aShortArmStringIsRefusedNotFilteredOut() throws Exception {
        Spec spec = new Spec();
        spec.newArmString = "abc";
        Rig rig = rig(spec);
        Full full = full(rig);
        refuse(rig, full.all(), List.of(), full.record(), "at least four characters");
    }

    @Test void theBlockingSeamPassesOnlyAVerifiedPlacementAgainstTheFreezeAnchor() {
        PlacementAudit.Row row = new PlacementAudit.Row(2, 1, Rational.of(1, 1), false, false);
        PlacementAudit.Report good = new PlacementAudit.Report(Map.of(), row, Map.of(), row, VERIFIED, "ok", "l", FREEZE);
        EvaluationAudits.requireVerifiedPlacement(good);
        for (String state : List.of("MISMATCH", "COMMITMENT_NOT_PROVIDED", "UNVERIFIABLE_NO_SEALED_SEED")) {
            PlacementAudit.Report report = new PlacementAudit.Report(Map.of(), row, Map.of(), row, state, "x", "l", FREEZE);
            assertThatThrownBy(() -> EvaluationAudits.requireVerifiedPlacement(report))
                    .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class);
        }
        PlacementAudit.Report unanchored = new PlacementAudit.Report(Map.of(), row, Map.of(), row, VERIFIED, "x", "l",
                "CALLER_SUPPLIED");
        assertThatThrownBy(() -> EvaluationAudits.requireVerifiedPlacement(unanchored))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class);
        assertThatThrownBy(() -> EvaluationAudits.requireVerifiedPlacement(null))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class);
    }

    /** Through run, with a hand-built placement report (the real audit can only return VERIFIED or MISMATCH here). */
    @Test void everyNonVerifiedPlacementStateBlocksThroughRunAndWritesNothing() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        for (String state : List.of("MISMATCH", "COMMITMENT_NOT_PROVIDED", "UNVERIFIABLE_NO_SEALED_SEED")) {
            Path out = out(rig);
            EvaluationAudits.Audits seam = new Delegating() {
                @Override public PlacementAudit.Report placement(Path packets, Path seal, String candidateArm,
                        ArmKeyAccess.OpenedKey opened, Rational alpha, String exportId,
                        Map<String, Set<String>> frozen, Path freezeFile) {
                    PlacementAudit.Report real = super.placement(packets, seal, candidateArm, opened, alpha,
                            exportId, frozen, freezeFile);
                    return new PlacementAudit.Report(real.workflows(), real.overall(), real.reserveWorkflows(),
                            real.reserveOverall(), state, "x", real.limitation(), FREEZE);
                }
            };
            List<EvaluationAudits.ExportAudit> exports = full.all();
            assertThatThrownBy(() -> gateWith(rig, exports, full.record(), out, seam, EvaluationAudits.CREATE_NEW_WRITER))
                    .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                    .hasMessageContaining("not verified against the freeze");
            assertThat(out).doesNotExist();
        }
    }

    private static class Delegating implements EvaluationAudits.Audits {
        @Override public PlacementAudit.Report placement(Path packets, Path seal, String candidateArm,
                ArmKeyAccess.OpenedKey opened, Rational alpha, String exportId,
                Map<String, Set<String>> frozen, Path freezeFile) {
            return EvaluationAudits.REAL_AUDITS.placement(packets, seal, candidateArm, opened, alpha, exportId,
                    frozen, freezeFile);
        }
        @Override public PacketFeatureAudit.Report features(Path packets, Path seal, String candidateArm,
                ArmKeyAccess.OpenedKey opened, Rational alpha) {
            return EvaluationAudits.REAL_AUDITS.features(packets, seal, candidateArm, opened, alpha);
        }
        @Override public void scan(Path packets, Set<String> words) { EvaluationAudits.REAL_AUDITS.scan(packets, words); }
    }

    // ---------------------------------------------------------------- flags are reported and never block

    @Test void flaggedFeaturesAreReportedWithTheirLevelAndStemAndDoNotBlock() throws Exception {
        Spec spec = new Spec();
        spec.tips = 9;
        Rig rig = rig(spec);
        Sealed mini = sealed(rig, ID_A_MINI);
        Sealed paid = sealed(rig, ID_A_PAID);
        Sealed primary = sealed(rig, ID_PRIMARY);
        Path record = decisions(rig, Set.of(), false);
        Path out = out(rig);
        EvaluationAudits.Summary summary = gate(rig, inputs(mini, paid, primary), List.of(), record, out);
        assertThat(summary.exports().get(ID_PRIMARY).featureFlags()).containsExactly("PRIMARY:STUDY_TIP:outputChars",
                "PRIMARY_OVERALL:outputChars");
        assertThat(summary.exports().get(ID_A_MINI).featureFlags()).isEmpty();
        assertThat(summary.exports().get(ID_PRIMARY).seedCheck()).isEqualTo(VERIFIED);
    }

    @Test void placementFlagsUseTheLevelAndStemNamesAndDoNotBlock() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        PlacementAudit.Row flagged = new PlacementAudit.Row(9, 9, Rational.of(1, 256), false, true);
        PlacementAudit.Row quiet = new PlacementAudit.Row(1, 1, Rational.of(1, 1), false, false);
        EvaluationAudits.Audits seam = new Delegating() {
            @Override public PlacementAudit.Report placement(Path packets, Path seal, String candidateArm,
                    ArmKeyAccess.OpenedKey opened, Rational alpha, String exportId,
                    Map<String, Set<String>> frozen, Path freezeFile) {
                PlacementAudit.Report real = super.placement(packets, seal, candidateArm, opened, alpha, exportId,
                        frozen, freezeFile);
                if (!ID_TIP.equals(exportId)) return real;
                Map<String, PlacementAudit.Row> stems = new java.util.LinkedHashMap<>();
                stems.put(STUDY_TIP, flagged);
                stems.put("OTHER", quiet);
                stems.put("ALPHA_STEM", flagged);
                return new PlacementAudit.Report(stems, flagged,
                        Map.of(STUDY_TIP, flagged), flagged, real.seedCheck(), real.seedReason(),
                        real.limitation(), real.commitmentAnchor());
            }
        };
        Path out = out(rig);
        EvaluationAudits.Summary summary = gateWith(rig, full.all(), full.record(), out, seam,
                EvaluationAudits.CREATE_NEW_WRITER);
        assertThat(summary.exports().get(ID_TIP).placementFlags()).containsExactly("PRIMARY:ALPHA_STEM",
                "PRIMARY:STUDY_TIP", "PRIMARY_OVERALL", "RESERVE:STUDY_TIP", "RESERVE_OVERALL");
        assertThat(summary.exports().get(ID_PRIMARY).placementFlags()).isEmpty();
    }

    // ---------------------------------------------------------------- freeze, output and write failures

    @Test void aFreezeChangedAfterTheInventoryWasVerifiedBlocksTheRun() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Files.writeString(rig.freeze(), Files.readString(rig.freeze()) + " ");
        refuse(rig, full.all(), List.of(), full.record(), "InvalidFreezeInventory");
    }

    @Test void aFreezeChangedBetweenTheAuditsAndTheWriteBlocksAndWritesNothing() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Path out = out(rig);
        int[] scans = {0};
        EvaluationAudits.Audits seam = new Delegating() {
            @Override public void scan(Path packets, Set<String> words) {
                super.scan(packets, words);
                if (++scans[0] == 4) {
                    try { Files.writeString(rig.freeze(), Files.readString(rig.freeze()) + " "); }
                    catch (Exception exception) { throw new IllegalStateException(exception); }
                }
            }
        };
        List<EvaluationAudits.ExportAudit> exports = full.all();
        assertThatThrownBy(() -> gateWith(rig, exports, full.record(), out, seam, EvaluationAudits.CREATE_NEW_WRITER))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessageContaining("InvalidFreezeInventory");
        assertThat(scans[0]).isEqualTo(4);
        assertThat(out).doesNotExist();
    }

    @Test void aWriteFailurePartWayRollsBackEveryFileAndTheDirectory() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Path out = out(rig);
        int[] written = {0};
        EvaluationAudits.FileWriter failing = (file, bytes) -> {
            if (++written[0] == 7) throw new java.io.IOException("disk full");
            EvaluationAudits.CREATE_NEW_WRITER.write(file, bytes);
        };
        List<EvaluationAudits.ExportAudit> exports = full.all();
        assertThatThrownBy(() -> gateWith(rig, exports, full.record(), out, EvaluationAudits.REAL_AUDITS, failing))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasCauseInstanceOf(java.io.IOException.class);
        assertThat(written[0]).isEqualTo(7);
        assertThat(out).doesNotExist();
    }

    @Test void anExistingOutputDirectoryIsNeverReusedOrOverwritten() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Path out = Files.createDirectory(rig.dir().resolve("existing-out"));
        Path marker = Files.writeString(out.resolve("marker.txt"), "keep");
        List<EvaluationAudits.ExportAudit> exports = full.all();
        assertThatThrownBy(() -> gate(rig, exports, List.of(), full.record(), out))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessageContaining("must not exist");
        assertThat(names(out)).containsExactly("marker.txt");
        assertThat(Files.readString(marker)).isEqualTo("keep");
    }

    @Test void anOutputDirectoryInsideTheWorkingTreeIsRefusedThroughAnAliasedRoot() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Path alias = Files.createSymbolicLink(rig.dir().resolve("tree-alias"), rig.tree());
        Path out = rig.tree().resolve("out");
        List<EvaluationAudits.ExportAudit> exports = full.all();
        assertThatThrownBy(() -> EvaluationAudits.run(exports, idsOf(exports), List.of(), full.record(),
                rig.verified(), rig.freeze(), rig.manifests(), out, ALPHA, alias))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessageContaining("outside the working tree");
        assertThat(out).doesNotExist();
        Path traversal = rig.dir().resolve("a").resolve("..").resolve("out-up");
        assertThatThrownBy(() -> gate(rig, exports, List.of(), full.record(), traversal))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessageContaining("Parent traversal");
        Path orphan = rig.dir().resolve("no-parent").resolve("out");
        assertThatThrownBy(() -> gate(rig, exports, List.of(), full.record(), orphan))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessageContaining("existing parent");
    }

    @Test void aManifestThatIsNotPinnedOrWasChangedBlocks() throws Exception {
        Rig rig = rig();
        Full full = full(rig);
        Path manifest = rig.manifests().get(FreezeInventory.ROLE_CLASS_B_PRIMARY);
        Files.writeString(manifest, Files.readString(manifest) + NEWLINE);
        refuse(rig, full.all(), List.of(), full.record(), "not pinned by the freeze or its digest differs");
        Rig other = rig();
        Full second = full(other);
        Map<String, Path> missing = new LinkedHashMap<>(other.manifests());
        missing.remove(FreezeInventory.ROLE_SPOT_PLAN);
        Path out = out(other);
        List<EvaluationAudits.ExportAudit> exports = second.all();
        assertThatThrownBy(() -> EvaluationAudits.run(exports, idsOf(exports), List.of(), second.record(),
                other.verified(), other.freeze(), missing, out, ALPHA, other.tree()))
                .isInstanceOf(EvaluationAudits.InvalidEvaluationAudits.class)
                .hasMessageContaining("missing or not a file");
        assertThat(out).doesNotExist();
    }
}
