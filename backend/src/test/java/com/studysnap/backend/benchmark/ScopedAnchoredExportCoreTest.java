package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.studysnap.backend.entity.LearnerLevel;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Synthetic scoped evidence. The INCONCLUSIVE and UNSCORABLE verdict legs were read from
 * ResultsPipeline.runFrb, not executed here: its excluded && !recheckedFailure branch is inline.
 */
class ScopedAnchoredExportCoreTest {
    private static final String MINI = "BASELINE_MINI";
    private static final String LUNA = "LUNA";
    private static final String PAID = "BASELINE_41";
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String PLAN = "PLAN_ADAPTIVE";
    private static final String TEACHER = "TEACHER_QUIZ";
    private static final String CLASS_B = "STUDY_TIP";
    private static final String A = "a-one";
    private static final String B = "a-two";
    private static final String OTHER = "other-route";
    private static final String TEXT = "class-b";
    private static final String ID = "CLASS_A:BASELINE_MINI-LUNA";
    private static final String HEAD = "a".repeat(40);
    private static final String CASE_SET = "c".repeat(64);
    private static final String ROW_B = "d".repeat(64);
    private static final String SCHEMA_OR_PARSE = "SCHEMA_OR_PARSE";
    private static final String SHORT_DELIVERY = "SHORT_DELIVERY";
    private static final String MISSING_ARM_OUTPUT = "MISSING_ARM_OUTPUT";
    private static final String PACKETS = "packets";
    private static final String ARM_FILE = "arm.jsonl";
    private static final String RECHECK_OUTPUT_FILE = "delivered-outputs.jsonl";
    private static final String SYNTHETIC = "synthetic";
    private static final String NEWLINE = "\n";
    private static final String BIOLOGY = "Biology";
    private static final String CLASS_B_ANSWER = "Class B answer";
    private static final String HTTP_ERROR = "HTTP_ERROR";
    private static final String RECOVERED = "recovered";
    private static final String LATER = "later";
    private static final String SHORT = "short";
    private static final String LATER_QUESTION = "later question";
    private static final String SECOND_USABLE_QUESTION = "second-usable question";
    private static final String RECHECK_ONE = "recheck-1";
    private static final String ORIGINAL = "original";
    private static final String REPLACEMENT = "replacement";
    private static final String UNRELATED = "UNRELATED";
    private static final String QUESTION_FIELD = "question";
    private static final String EXPLANATION_FIELD = "explanation";
    private static final String ARM_OR_ID = "arm or id";
    private static final String IDENTITY = "identity";
    private static final String OUTCOME_DIFFERS = "outcome differs";
    private static final String INVENTED = "invented";
    private static final String MALFORMED = "malformed";
    private static final String EXPLANATION_MISSING = "explanation missing";
    private static final java.util.Set<String> RECHECKABLE = Set.of(SCHEMA_OR_PARSE, SHORT_DELIVERY,
            "PROVIDER_REJECTION");
    @TempDir Path temp;

    private static ClassABlindPacketExport.Export scoped(ClassABlindPacketExport.ArmSource first,
            ClassABlindPacketExport.ArmSource second, String firstArm, String secondArm,
            Path output, Path freeze, Path manifest, String id, PlacementSecret secret) throws Exception {
        return ClassABlindPacketExport.exportScoped(first, second, firstArm, secondArm,
                output.resolve(PACKETS), output.resolve(ARM_FILE), freeze, manifest, id, secret);
    }

    private static DeliveredOutputs.Line select(Source source, RecheckReceipt rechecks,
            String hash) {
        return ScopedOutputSelector.select(source.receipt(), source.delivered(), rechecks,
                source.recheckDirectory(), A, NOTE, hash, 2);
    }

    private static Stage1Receipt withArm(Stage1Receipt receipt, String arm) {
        return new Stage1Receipt(receipt.head(), receipt.freezeSha256(), arm, receipt.model(),
                receipt.stage(), receipt.startedAt(), receipt.endedAt(), receipt.ledgerRecordCount(),
                receipt.unreconciled(), receipt.caseSetSha256(), receipt.cases(), receipt.triggers(),
                receipt.deliveredOutputsFileSha256());
    }

    private record RepeatSpec(JsonNode content, String failure, String deviation, boolean rejected) {
        static RepeatSpec good(JsonNode content) { return new RepeatSpec(content, null, null, false); }
    }
    private record CaseSpec(JsonNode original, String failure, List<RepeatSpec> repeats) {
        static CaseSpec good(JsonNode content) { return new CaseSpec(content, null, List.of()); }
        static CaseSpec failed(String failure, RepeatSpec first, RepeatSpec second) {
            return new CaseSpec(null, failure, List.of(first, second));
        }
    }
    private record Source(Stage1Receipt receipt, Path delivered, RecheckReceipt rechecks,
                          Path recheckDirectory) {
        ClassABlindPacketExport.ArmSource arm() {
            return new ClassABlindPacketExport.ArmSource(receipt, delivered, rechecks, recheckDirectory);
        }
    }
    private record Fixture(Path manifest, Path freeze, PlacementSecret secret,
                           Source mini, Source luna, Map<String, String> hashes) {
        ClassABlindPacketExport.Export export(Path output) throws Exception {
            return ClassABlindPacketExport.exportScoped(mini.arm(), luna.arm(), MINI, LUNA,
                    output.resolve(PACKETS), output.resolve(ARM_FILE), freeze, manifest, ID, secret);
        }
    }

    private static JsonNode questions(String label, int count) {
        var array = IntegritySupport.JSON.createArrayNode();
        for (int index = 0; index < count; index++) {
            ObjectNode question = IntegritySupport.JSON.createObjectNode()
                    .put(QUESTION_FIELD, label + " question " + index)
                    .put(EXPLANATION_FIELD, label + " explanation " + index).put("correctIndex", 0);
            question.putArray("choices").add("answer").add("other 1").add("other 2").add("other 3");
            array.add(question);
        }
        return array;
    }

    private static ClassACaseManifest.Case fixture(String id, ClassACaseManifest.Workflow workflow,
            boolean reserve, int width) {
        var source = new ClassACaseManifest.Source("Cells", "Cells have membranes.", "Membrane",
                List.of("membrane"), List.of("cells"), BIOLOGY, BIOLOGY, null,
                LearnerLevel.COLLEGE);
        return new ClassACaseManifest.Case(id, workflow, SYNTHETIC, LearnerLevel.COLLEGE,
                null, BIOLOGY, false, List.of(source), width, null, reserve, null);
    }

    private Fixture fixture(Map<String, CaseSpec> miniChanges, Map<String, CaseSpec> lunaChanges,
            boolean reserve) throws Exception {
        return fixture(miniChanges, lunaChanges, reserve, 2);
    }

    private Fixture fixture(Map<String, CaseSpec> miniChanges, Map<String, CaseSpec> lunaChanges,
            boolean reserve, int width) throws Exception {
        return fixture(miniChanges, lunaChanges, reserve, width, false);
    }

    private Fixture fixture(Map<String, CaseSpec> miniChanges, Map<String, CaseSpec> lunaChanges,
            boolean reserve, int width, boolean separateStem) throws Exception {
        Path root = Files.createDirectories(temp.resolve("scenario-" + System.nanoTime()));
        Path manifest = root.resolve("class-a.jsonl");
        List<ClassACaseManifest.Case> cases = List.of(
                fixture(A, ClassACaseManifest.Workflow.NOTE_ADAPTIVE, reserve, width),
                fixture(B, separateStem ? ClassACaseManifest.Workflow.PLAN_ADAPTIVE
                        : ClassACaseManifest.Workflow.NOTE_ADAPTIVE, false, width),
                fixture(OTHER, ClassACaseManifest.Workflow.TEACHER_QUIZ, false, width));
        Map<String, String> hashes = new LinkedHashMap<>();
        List<String> raw = new ArrayList<>();
        for (ClassACaseManifest.Case item : cases) {
            String line = IntegritySupport.JSON.writeValueAsString(item);
            raw.add(line);
            hashes.put(item.caseId(), FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        hashes.put(TEXT, ROW_B);
        Files.writeString(manifest, String.join(NEWLINE, raw) + NEWLINE);
        FreezeRecord base = PlacementFreezeRecordTest.record(Map.of(ID,
                PlacementSecretTest.fixed().commitment()));
        List<String> workflows = separateStem ? List.of(NOTE, PLAN, TEACHER, CLASS_B)
                : List.of(NOTE, TEACHER, CLASS_B);
        Map<String, String> suites = new LinkedHashMap<>();
        for (int index = 0; index < 10; index++) suites.put("suite" + index,
                workflows.get(index % workflows.size()));
        Map<String, BigDecimal> costs = separateStem
                ? Map.of(NOTE, BigDecimal.ONE, PLAN, BigDecimal.ONE, TEACHER, BigDecimal.ONE,
                    CLASS_B, BigDecimal.ONE)
                : Map.of(NOTE, BigDecimal.ONE, TEACHER, BigDecimal.ONE, CLASS_B, BigDecimal.ONE);
        FreezeRecord freezeRecord = new FreezeRecord(base.gitCommit(), base.preregistrationSha256(),
                base.parametersSha256(), Map.of(manifest.toAbsolutePath().toString(), FreezeRecord.sha256(manifest)),
                base.prompts(), Map.of(MINI, new FreezeRecord.Arm(SYNTHETIC,
                            separateStem ? List.of(NOTE, PLAN, CLASS_B) : List.of(NOTE, CLASS_B)),
                        PAID, new FreezeRecord.Arm(SYNTHETIC, List.of(TEACHER)),
                        LUNA, new FreezeRecord.Arm(SYNTHETIC, workflows)),
                Map.of("interactive", SYNTHETIC), base.ownerApprovalDate(), RECHECKABLE,
                base.evidenceMappingSha256(), suites, costs, base.placementCommitments());
        Path freeze = PlacementFreezeRecordTest.write(root.resolve("freeze"), freezeRecord);
        String freezeHash = FreezeRecord.sha256(freeze);
        Source mini = source(root, MINI, freezeHash, hashes, miniChanges, separateStem);
        Source luna = source(root, LUNA, freezeHash, hashes, lunaChanges, separateStem);
        return new Fixture(manifest, freeze, PlacementSecretTest.fixed(), mini, luna, Map.copyOf(hashes));
    }

    private Source source(Path root, String arm, String freezeHash, Map<String, String> hashes,
            Map<String, CaseSpec> changes, boolean separateStem) throws Exception {
        Path armRoot = Files.createDirectories(root.resolve(arm));
        Path delivered = armRoot.resolve("delivered.jsonl");
        Path recheckDirectory = Files.createDirectories(armRoot.resolve("rechecks"));
        List<String> lines = new ArrayList<>();
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        List<RecheckReceipt.Case> recheckCases = new ArrayList<>();
        for (String id : List.of(A, B, OTHER, TEXT)) {
            String workflow = OTHER.equals(id) ? TEACHER : TEXT.equals(id) ? CLASS_B
                    : separateStem && B.equals(id) ? PLAN : NOTE;
            CaseSpec spec = changes.getOrDefault(id, CaseSpec.good(TEXT.equals(id)
                    ? IntegritySupport.JSON.getNodeFactory().textNode(CLASS_B_ANSWER)
                    : questions((MINI.equals(arm) ? "left-" : "right-") + id, 2)));
            CaseArmOutcome.State state = spec.failure() == null
                    ? CaseArmOutcome.State.COMPLETE : CaseArmOutcome.State.FAILED;
            String line = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(id, workflow,
                    arm, hashes.get(id), 0, state, spec.failure(), spec.original()));
            lines.add(line);
            rows.add(new Stage1Receipt.CaseRow(id, workflow, hashes.get(id), state,
                    spec.failure() == null, spec.failure() == null, spec.failure(), BigDecimal.ONE,
                    BigDecimal.ONE, List.of(new Stage1Receipt.Signal(spec.failure() == null ? "SUCCESS"
                            : spec.failure(), 1, 1, HTTP_ERROR.equals(spec.failure()) ? 400 : 200)),
                    List.of("e".repeat(64)),
                    FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)),
                    SHORT_DELIVERY.equals(spec.failure()) ? 1 : null, null));
            if (!spec.repeats().isEmpty()) {
                List<RecheckReceipt.Repeat> repeats = new ArrayList<>();
                for (int index = 1; index <= 2; index++) {
                    RepeatSpec repeat = spec.repeats().get(index - 1);
                    CaseArmOutcome.State repeatState = repeat.failure() == null
                            ? CaseArmOutcome.State.COMPLETE : CaseArmOutcome.State.FAILED;
                    String recheckLine = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(id,
                            workflow, arm, hashes.get(id), index, repeatState, repeat.failure(), repeat.content()));
                    Path directory = Files.createDirectories(recheckDirectory.resolve(id)
                            .resolve("recheck-" + index));
                    Path path = directory.resolve(RECHECK_OUTPUT_FILE);
                    Files.writeString(path, recheckLine + NEWLINE);
                    repeats.add(new RecheckReceipt.Repeat(index, repeat.failure(),
                            repeat.failure() == null ? RouteVerdictCalculator.Evidence.SCORED
                                    : RouteVerdictCalculator.Evidence.UNSCORABLE,
                            repeat.deviation(), FreezeRecord.sha256(recheckLine.getBytes(StandardCharsets.UTF_8)),
                            FreezeRecord.sha256(path), repeat.rejected()));
                }
                recheckCases.add(new RecheckReceipt.Case(id, spec.failure(), repeats));
            }
        }
        Files.writeString(delivered, String.join(NEWLINE, lines) + NEWLINE);
        Stage1Receipt receipt = new Stage1Receipt(HEAD, freezeHash, arm, SYNTHETIC,
                StageCapLedger.Stage.STAGE_1, Instant.EPOCH, Instant.EPOCH, 1, false, CASE_SET,
                List.copyOf(rows), Map.of(), FreezeRecord.sha256(delivered));
        RecheckReceipt rechecks = recheckCases.isEmpty() ? null : new RecheckReceipt(HEAD, freezeHash,
                arm, SYNTHETIC, RECHECKABLE, List.copyOf(recheckCases), CASE_SET);
        return new Source(receipt, delivered, rechecks, recheckDirectory);
    }

    @Test void selectsOnlyFrozenBaselineCaseIdsWhileBothReceiptsCarryOtherRouteAndClassB() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(), false);
        var export = fixture.export(temp.resolve("selected"));
        assertThat(export.itemCount()).isEqualTo(8);
        assertThat(export.excluded()).isEmpty();
        assertThat(export.packets()).extracting(path -> path.getFileName().toString())
                .containsExactly("NOTE_ADAPTIVE.jsonl");
        String packets = Files.readString(export.packets().getFirst());
        assertThat(packets).contains("left-a-one", "right-a-two")
                .doesNotContain(OTHER, CLASS_B_ANSWER);
    }

    @Test void firstGoodRecheckWinsAndBadFirstFallsThroughIncludingBaselineAndClassBNoise() throws Exception {
        JsonNode first = questions("FIRST", 2);
        JsonNode second = questions("SECOND", 2);
        CaseSpec candidate = CaseSpec.failed(SCHEMA_OR_PARSE, RepeatSpec.good(first),
                RepeatSpec.good(second));
        CaseSpec baseline = CaseSpec.failed(SCHEMA_OR_PARSE,
                new RepeatSpec(questions("SHORT", 1), null, null, false), RepeatSpec.good(second));
        CaseSpec classB = CaseSpec.failed(SCHEMA_OR_PARSE,
                RepeatSpec.good(IntegritySupport.JSON.getNodeFactory().textNode(RECOVERED)),
                RepeatSpec.good(IntegritySupport.JSON.getNodeFactory().textNode(LATER)));
        Fixture fixture = fixture(Map.of(B, baseline), Map.of(A, candidate, TEXT, classB), false);
        assertDifferential(fixture, fixture.mini(), B, 2, true);
        assertDifferential(fixture, fixture.luna(), A, 2, true);
        assertDifferential(fixture, fixture.luna(), TEXT, 1, true);
        var export = fixture.export(temp.resolve("rechecked"));
        assertThat(export.excluded()).isEmpty();
        String packets = Files.readString(export.packets().getFirst());
        assertThat(packets).contains("FIRST question", "SECOND question")
                .doesNotContain("SHORT question", LATER);
    }

    @Test void failedShortDeliveryAndFailedRechecksExcludeOnlyTheAffectedCase() throws Exception {
        CaseSpec failed = CaseSpec.failed(SCHEMA_OR_PARSE,
                new RepeatSpec(null, SCHEMA_OR_PARSE, null, false),
                new RepeatSpec(null, SCHEMA_OR_PARSE, null, false));
        Fixture shortDelivery = fixture(Map.of(A, new CaseSpec(null, SHORT_DELIVERY, List.of())),
                Map.of(), false);
        assertDifferential(shortDelivery, shortDelivery.mini(), A, 2, false);
        assertThat(shortDelivery.export(temp.resolve("short-excluded")).excluded())
                .containsEntry(A, MISSING_ARM_OUTPUT);
        Fixture failedRechecks = fixture(Map.of(), Map.of(B, failed), false);
        assertDifferential(failedRechecks, failedRechecks.luna(), B, 2, false);
        assertThat(failedRechecks.export(temp.resolve("recheck-excluded")).excluded())
                .containsEntry(B, MISSING_ARM_OUTPUT);
    }

    @Test void scopedSignatureHasNoCallerFixturesOrOutputs() {
        Method[] methods = ClassABlindPacketExport.class.getDeclaredMethods();
        assertThat(methods).filteredOn(method -> method.getName().equals("exportScoped"))
                .singleElement().satisfies(method -> assertThat(method.getParameterTypes())
                        .containsExactly(ClassABlindPacketExport.ArmSource.class,
                                ClassABlindPacketExport.ArmSource.class, String.class, String.class,
                                Path.class, Path.class, Path.class, Path.class, String.class,
                                PlacementSecret.class));
    }

    @Test void wrongIdAndReceiptArmAndReserveRefuseBeforeWriting() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(), false);
        Path output = temp.resolve("refused");
        var first = fixture.mini().arm();
        var second = fixture.luna().arm();
        Path freeze = fixture.freeze();
        Path manifest = fixture.manifest();
        PlacementSecret secret = fixture.secret();
        assertThatThrownBy(() -> scoped(first, second, MINI, LUNA, output, freeze, manifest,
                "CLASS_A:WRONG", secret))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        assertThatThrownBy(() -> scoped(first, second, LUNA, MINI, output, freeze, manifest,
                ID, secret))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class);
        var wrongFirst = new ClassABlindPacketExport.ArmSource(withArm(fixture.mini().receipt(),
                UNRELATED), fixture.mini().delivered(), null, null);
        assertThatThrownBy(() -> scoped(wrongFirst, second, MINI, LUNA, output, freeze, manifest, ID, secret))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(ARM_OR_ID);
        var wrongSecond = new ClassABlindPacketExport.ArmSource(withArm(fixture.luna().receipt(),
                UNRELATED), fixture.luna().delivered(), null, null);
        assertThatThrownBy(() -> scoped(first, wrongSecond, MINI, LUNA, output, freeze, manifest, ID, secret))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining(ARM_OR_ID);
        Fixture reserved = fixture(Map.of(), Map.of(), true);
        assertThatThrownBy(() -> reserved.export(output))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("reserve");
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void exactManifestPinAndRowHashAreRequired() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(), false);
        Path output = temp.resolve("pin-refused");
        Path alias = fixture.manifest().getParent().resolve(".").resolve(fixture.manifest().getFileName());
        var first = fixture.mini().arm();
        var second = fixture.luna().arm();
        Path freeze = fixture.freeze();
        PlacementSecret secret = fixture.secret();
        assertThatThrownBy(() -> scoped(first, second, MINI, LUNA, output, freeze, alias, ID, secret))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("exact path");
        Files.writeString(fixture.manifest(), Files.readString(fixture.manifest()) + NEWLINE);
        assertThatThrownBy(() -> fixture.export(output))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("pinned");
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void allExcludedExportsZeroPairWithOnlyTheExclusionsFile() throws Exception {
        CaseSpec failed = CaseSpec.failed(SCHEMA_OR_PARSE,
                new RepeatSpec(null, SCHEMA_OR_PARSE, null, false),
                new RepeatSpec(null, SCHEMA_OR_PARSE, null, false));
        Fixture fixture = fixture(Map.of(A, failed, B, failed), Map.of(), false);
        assertDifferential(fixture, fixture.mini(), A, 2, false);
        assertDifferential(fixture, fixture.mini(), B, 2, false);
        Path output = temp.resolve("empty-stem");
        ClassABlindPacketExport.Export exported = fixture.export(output);
        assertThat(exported.itemCount()).isZero();
        assertThat(exported.packets()).isEmpty();
        assertThat(exported.armKey()).isNull();
        assertThat(exported.excluded()).containsOnlyKeys(A, B);
        assertThat(Files.exists(output.resolve(PACKETS))).isFalse();
        assertThat(Files.exists(output.resolve(ARM_FILE))).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(output.resolve(ARM_FILE)))).isFalse();
        assertThat(IntegritySupport.detachedHash(exported.exclusions())).isEqualTo(exported.exclusionsSha256());
    }

    @Test void whollyExcludedScopedStemKeepsTheOtherPacket() throws Exception {
        CaseSpec failed = CaseSpec.failed(SCHEMA_OR_PARSE,
                new RepeatSpec(null, SCHEMA_OR_PARSE, null, false),
                new RepeatSpec(null, SCHEMA_OR_PARSE, null, false));
        Fixture fixture = fixture(Map.of(B, failed), Map.of(B, failed), false, 2, true);
        Path output = temp.resolve("whole-stem");
        ClassABlindPacketExport.Export exported = fixture.export(output);
        assertThat(Files.exists(output.resolve(PACKETS).resolve(NOTE + ".jsonl"))).isTrue();
        assertThat(Files.exists(output.resolve(PACKETS).resolve(PLAN + ".jsonl"))).isFalse();
        assertThat(exported.excluded()).containsEntry(B, MISSING_ARM_OUTPUT);
        PlacementSidecar.Reveal placement = PlacementSidecar.load(PlacementSidecar.beside(exported.armKey()));
        assertThat(placement.groups()).extracting(PlacementSidecar.Group::groupKey).containsExactly(NOTE);
        assertThat(placement.excluded()).extracting(PlacementSidecar.Excluded::caseId).containsExactly(B);
    }

    @Test void existingSidecarArmFileAndBothExclusionTargetsRefuseBeforeWriting() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(), false);
        for (int index = 0; index < 4; index++) {
            Path output = temp.resolve("occupied-" + index);
            Files.createDirectories(output);
            Path arm = output.resolve(ARM_FILE);
            Path exclusions = arm.resolveSibling("arm.jsonl.exclusions.jsonl");
            Path target = switch (index) {
                case 0 -> PlacementSidecar.beside(arm);
                case 1 -> arm;
                case 2 -> exclusions;
                default -> IntegritySupport.detached(exclusions);
            };
            Files.writeString(target, "occupied");
            assertThatThrownBy(() -> fixture.export(output))
                    .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                    .hasMessageContaining("already exists");
            assertThat(Files.exists(output.resolve(PACKETS))).isFalse();
        }
    }

    @Test void wrongSecretAndOtherFreezeHashRefuseBeforeWriting() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(), false);
        byte[] changed = fixture.secret().raw();
        changed[0] ^= 1;
        PlacementSecret wrong = new PlacementSecret(changed);
        Path output = temp.resolve("secret-refused");
        var first = fixture.mini().arm();
        var second = fixture.luna().arm();
        Path freeze = fixture.freeze();
        Path manifest = fixture.manifest();
        assertThatThrownBy(() -> scoped(first, second, MINI, LUNA, output, freeze, manifest, ID, wrong))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("secret");
        Stage1Receipt receipt = fixture.mini().receipt();
        Stage1Receipt otherFreeze = new Stage1Receipt(receipt.head(), "f".repeat(64), receipt.arm(),
                receipt.model(), receipt.stage(), receipt.startedAt(), receipt.endedAt(),
                receipt.ledgerRecordCount(), receipt.unreconciled(), receipt.caseSetSha256(),
                receipt.cases(), receipt.triggers(), receipt.deliveredOutputsFileSha256());
        var altered = new ClassABlindPacketExport.ArmSource(otherFreeze, fixture.mini().delivered(),
                fixture.mini().rechecks(), fixture.mini().recheckDirectory());
        PlacementSecret secret = fixture.secret();
        assertThatThrownBy(() -> scoped(altered, second, MINI, LUNA, output, freeze, manifest, ID, secret))
                .isInstanceOf(InvalidPlacementSeal.class);
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void missingSelectedReceiptRowAndMismatchedManifestRowHashRefuse() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(), false);
        Stage1Receipt receipt = fixture.mini().receipt();
        Stage1Receipt withoutA = new Stage1Receipt(receipt.head(), receipt.freezeSha256(), receipt.arm(),
                receipt.model(), receipt.stage(), receipt.startedAt(), receipt.endedAt(),
                receipt.ledgerRecordCount(), receipt.unreconciled(), receipt.caseSetSha256(),
                receipt.cases().stream().filter(row -> !A.equals(row.id())).toList(),
                receipt.triggers(), receipt.deliveredOutputsFileSha256());
        Path output = temp.resolve("missing-row");
        var first = new ClassABlindPacketExport.ArmSource(withoutA, fixture.mini().delivered(), null, null);
        var second = fixture.luna().arm();
        Path freeze = fixture.freeze();
        Path manifest = fixture.manifest();
        PlacementSecret secret = fixture.secret();
        assertThatThrownBy(() -> scoped(first, second, MINI, LUNA, output, freeze, manifest, ID, secret))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("lacks case");
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>(receipt.cases());
        Stage1Receipt.CaseRow row = rows.getFirst();
        rows.set(0, new Stage1Receipt.CaseRow(row.id(), row.workflow(), "f".repeat(64),
                row.state(), row.firstAttemptClean(), row.finalSuccess(), row.failureClass(),
                row.conservativeUsd(), row.billedUsd(), row.llmCalls(), row.attempt1BodyHashes(),
                row.deliveredOutputSha256(), row.deliveredQuestionCount(), row.failureEvidence()));
        Stage1Receipt wrongHash = new Stage1Receipt(receipt.head(), receipt.freezeSha256(), receipt.arm(),
                receipt.model(), receipt.stage(), receipt.startedAt(), receipt.endedAt(),
                receipt.ledgerRecordCount(), receipt.unreconciled(), receipt.caseSetSha256(),
                rows, receipt.triggers(), receipt.deliveredOutputsFileSha256());
        var changed = new ClassABlindPacketExport.ArmSource(wrongHash, fixture.mini().delivered(), null, null);
        assertThatThrownBy(() -> scoped(changed, second, MINI, LUNA, output, freeze, manifest, ID, secret))
                .isInstanceOf(DeliveredOutputs.InvalidOutput.class)
                .hasMessageContaining("pinned manifest");
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void completeNonArrayClassAAtWidthOneRefusesOnSelection() throws Exception {
        Fixture fixture = fixture(Map.of(A, CaseSpec.good(IntegritySupport.JSON.getNodeFactory()
                .textNode("not questions"))), Map.of(), false, 1);
        assertDifferential(fixture, fixture.mini(), A, 1, true);
        Path output = temp.resolve("non-array");
        assertThatThrownBy(() -> fixture.export(output))
                .isInstanceOf(ClassABlindPacketExport.InvalidScopedExport.class)
                .hasMessageContaining("not an array");
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void syntheticOnlyCompleteShortLineUsesExistingShortDeliveryExclusion() throws Exception {
        ClassACaseManifest.Case first = fixture(A, ClassACaseManifest.Workflow.NOTE_ADAPTIVE, false, 2);
        ClassACaseManifest.Case second = fixture(B, ClassACaseManifest.Workflow.NOTE_ADAPTIVE, false, 2);
        List<ClassABlindPacketExport.Output> outputs = List.of(
                new ClassABlindPacketExport.Output(A, MINI, questions(SHORT, 1)),
                new ClassABlindPacketExport.Output(A, LUNA, questions("full", 2)),
                new ClassABlindPacketExport.Output(B, MINI, questions("left", 2)),
                new ClassABlindPacketExport.Output(B, LUNA, questions("right", 2)));
        Path output = temp.resolve("synthetic-short");
        var exported = ClassABlindPacketExport.export(List.of(first, second), outputs, MINI, LUNA,
                output.resolve(PACKETS), output.resolve(ARM_FILE), 7);
        assertThat(exported.excluded()).containsEntry(A, SHORT_DELIVERY);
    }

    @Test void legacyUnsealedInvalidPacketRemainsUnwrapped() {
        ClassACaseManifest.Case item = fixture(A, ClassACaseManifest.Workflow.NOTE_ADAPTIVE, false, 2);
        JsonNode malformed = questions(MALFORMED, 2);
        ((ObjectNode) malformed.get(0)).remove(EXPLANATION_FIELD);
        List<ClassABlindPacketExport.Output> outputs = List.of(
                new ClassABlindPacketExport.Output(A, MINI, malformed),
                new ClassABlindPacketExport.Output(A, LUNA, questions("healthy", 2)));
        Path output = temp.resolve("invalid-packet");
        List<ClassACaseManifest.Case> fixtures = List.of(item);
        Path packets = output.resolve(PACKETS);
        Path arm = output.resolve(ARM_FILE);
        assertThatThrownBy(() -> ClassABlindPacketExport.export(fixtures, outputs, MINI, LUNA,
                packets, arm, 7))
                .isInstanceOf(ClassABlindPacketExport.InvalidPacket.class)
                .hasMessageContaining(EXPLANATION_MISSING);
    }

    @Test void scopedMalformedSelectedQuestionRaisesInvalidPacketBeforeWrites() throws Exception {
        JsonNode malformed = questions(MALFORMED, 2);
        ((ObjectNode) malformed.get(0)).remove(EXPLANATION_FIELD);
        Fixture fixture = fixture(Map.of(A, CaseSpec.good(malformed)), Map.of(), false);
        Path output = temp.resolve("scoped-invalid-packet");
        assertThatThrownBy(() -> fixture.export(output))
                .isInstanceOf(ClassABlindPacketExport.InvalidPacket.class)
                .hasMessageContaining(EXPLANATION_MISSING);
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void missingManifestIoExceptionIsNotSwallowed() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(), false);
        var first = fixture.mini().arm();
        var second = fixture.luna().arm();
        Path output = temp.resolve("missing-manifest");
        Path freeze = fixture.freeze();
        Path missing = fixture.manifest().resolveSibling("absent.jsonl");
        PlacementSecret secret = fixture.secret();
        assertThatThrownBy(() -> scoped(first, second, MINI, LUNA, output, freeze, missing, ID, secret))
                .isInstanceOf(java.io.IOException.class);
    }

    @Test void existingAnchoredOverloadStillRejectsCallerOutputThatReceiptDidNotDeliver() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(), false);
        List<ClassACaseManifest.Case> fixtures = ClassACaseManifest.load(fixture.manifest());
        List<ClassABlindPacketExport.Output> outputs = new ArrayList<>();
        outputs.addAll(ClassABlindPacketExport.load(fixture.mini().receipt(), fixture.mini().delivered()));
        outputs.addAll(ClassABlindPacketExport.load(fixture.luna().receipt(), fixture.luna().delivered()));
        outputs.add(new ClassABlindPacketExport.Output(INVENTED, MINI, questions(INVENTED, 2)));
        Path output = temp.resolve("old-overload-refused");
        List<Path> delivered = List.of(fixture.mini().delivered(), fixture.luna().delivered());
        List<Stage1Receipt> receipts = List.of(fixture.mini().receipt(), fixture.luna().receipt());
        Path packets = output.resolve(PACKETS);
        Path arm = output.resolve(ARM_FILE);
        Path freeze = fixture.freeze();
        PlacementSecret secret = fixture.secret();
        assertThatThrownBy(() -> ClassABlindPacketExport.export(fixtures, outputs, MINI, LUNA,
                packets, arm, delivered, freeze, receipts, ID, secret))
                .isInstanceOf(InvalidPlacementSeal.class);
        assertThat(Files.exists(output)).isFalse();
    }

    @Test void selectorMatchesPipelineUsableOutputOnOriginalAndRecheckBranches() throws Exception {
        CaseSpec failed = CaseSpec.failed(SCHEMA_OR_PARSE,
                new RepeatSpec(questions(SHORT, 1), null, null, false),
                RepeatSpec.good(questions("good", 3)));
        Fixture fixture = fixture(Map.of(), Map.of(A, failed), false);
        assertDifferential(fixture, fixture.mini(), A, 2, true);
        assertDifferential(fixture, fixture.luna(), A, 2, true);
        assertDifferential(fixture, fixture.luna(), B, 2, true);
    }

    @Test void overDeliveredOriginalAndRepeatRemainStructurallyComplete() throws Exception {
        Fixture original = fixture(Map.of(A, CaseSpec.good(questions("over-original", 3))),
                Map.of(), false);
        assertDifferential(original, original.mini(), A, 2, true);
        Fixture repeated = fixture(Map.of(), Map.of(A, CaseSpec.failed(SCHEMA_OR_PARSE,
                RepeatSpec.good(questions("over-repeat", 3)),
                RepeatSpec.good(questions(LATER, 2)))), false);
        assertDifferential(repeated, repeated.luna(), A, 2, true);
        assertThat(Files.readString(repeated.export(temp.resolve("over-export")).packets().getFirst()))
                .contains("over-repeat question").doesNotContain(LATER_QUESTION);
    }

    @Test void deviatedIncompleteAndRejectedFirstRepeatsFallThroughToSecond() throws Exception {
        JsonNode good = questions("second-usable", 2);
        Fixture deviated = fixture(Map.of(), Map.of(A, CaseSpec.failed(SCHEMA_OR_PARSE,
                new RepeatSpec(questions("deviated", 2), null, "different-input", false),
                RepeatSpec.good(good))), false);
        assertDifferential(deviated, deviated.luna(), A, 2, true);
        assertThat(Files.readString(deviated.export(temp.resolve("deviated-export")).packets().getFirst()))
                .contains(SECOND_USABLE_QUESTION).doesNotContain("deviated question");
        Fixture incomplete = fixture(Map.of(), Map.of(A, CaseSpec.failed(SCHEMA_OR_PARSE,
                new RepeatSpec(null, null, null, false), RepeatSpec.good(good))), false);
        assertDifferential(incomplete, incomplete.luna(), A, 2, true);
        Fixture rejected = fixture(Map.of(), Map.of(A, CaseSpec.failed(HTTP_ERROR,
                new RepeatSpec(questions("rejected", 2), null, null, true),
                RepeatSpec.good(good))), false);
        assertDifferential(rejected, rejected.luna(), A, 2, true);
        assertThat(Files.readString(rejected.export(temp.resolve("rejected-export")).packets().getFirst()))
                .contains(SECOND_USABLE_QUESTION).doesNotContain("rejected question");
    }

    @Test void successfulOriginalIsNeverReplacedByRecheck() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(A, new CaseSpec(questions(ORIGINAL, 2), null,
                List.of(RepeatSpec.good(questions(REPLACEMENT, 2)),
                        RepeatSpec.good(questions(LATER, 2))))), false);
        assertDifferential(fixture, fixture.luna(), A, 2, true);
        assertThat(Files.readString(fixture.export(temp.resolve("original-export")).packets().getFirst()))
                .contains("original question").doesNotContain("replacement question", LATER_QUESTION);
    }

    @Test void selectorRefusesEveryRecheckReceiptIdentityMismatch() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(A, CaseSpec.failed(SCHEMA_OR_PARSE,
                RepeatSpec.good(questions(RECOVERED, 2)), RepeatSpec.good(questions(LATER, 2)))), false);
        Source source = fixture.luna();
        RecheckReceipt receipt = source.rechecks();
        List<RecheckReceipt> changed = List.of(
                new RecheckReceipt(receipt.head(), receipt.freezeSha256(), MINI, receipt.model(),
                        receipt.recheckEligibleFailureClasses(), receipt.cases(), receipt.caseSetSha256()),
                new RecheckReceipt(receipt.head(), "e".repeat(64), receipt.arm(), receipt.model(),
                        receipt.recheckEligibleFailureClasses(), receipt.cases(), receipt.caseSetSha256()),
                new RecheckReceipt("b".repeat(40), receipt.freezeSha256(), receipt.arm(), receipt.model(),
                        receipt.recheckEligibleFailureClasses(), receipt.cases(), receipt.caseSetSha256()),
                new RecheckReceipt(receipt.head(), receipt.freezeSha256(), receipt.arm(), receipt.model(),
                        receipt.recheckEligibleFailureClasses(), receipt.cases(), "f".repeat(64)),
                new RecheckReceipt(receipt.head(), receipt.freezeSha256(), receipt.arm(), "other-model",
                        receipt.recheckEligibleFailureClasses(), receipt.cases(), receipt.caseSetSha256()));
        String hash = fixture.hashes().get(A);
        for (RecheckReceipt altered : changed)
            assertThatThrownBy(() -> select(source, altered, hash))
                    .isInstanceOf(DeliveredOutputs.InvalidOutput.class)
                    .hasMessageContaining(IDENTITY);
    }

    @Test void successfulOriginalStillChecksRecheckArmIdentityBeforeReturning() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(A, new CaseSpec(questions(ORIGINAL, 2), null,
                List.of(RepeatSpec.good(questions(REPLACEMENT, 2)),
                        RepeatSpec.good(questions(LATER, 2))))), false);
        Source source = fixture.luna();
        RecheckReceipt receipt = source.rechecks();
        RecheckReceipt wrongArm = new RecheckReceipt(receipt.head(), receipt.freezeSha256(), MINI,
                receipt.model(), receipt.recheckEligibleFailureClasses(), receipt.cases(),
                receipt.caseSetSha256());
        String hash = fixture.hashes().get(A);
        assertThatThrownBy(() -> select(source, wrongArm, hash))
                .isInstanceOf(DeliveredOutputs.InvalidOutput.class).hasMessageContaining(IDENTITY);
    }

    @Test void classBRecheckBeforeClassARecheckIsIgnoredByCaseId() throws Exception {
        CaseSpec classA = CaseSpec.failed(SCHEMA_OR_PARSE,
                RepeatSpec.good(questions(RECOVERED, 2)), RepeatSpec.good(questions(LATER, 2)));
        JsonNode text = IntegritySupport.JSON.getNodeFactory().textNode(CLASS_B_ANSWER);
        CaseSpec classB = CaseSpec.failed(SCHEMA_OR_PARSE,
                RepeatSpec.good(text), RepeatSpec.good(text));
        Fixture fixture = fixture(Map.of(), Map.of(A, classA, TEXT, classB), false);
        Source source = fixture.luna();
        RecheckReceipt receipt = source.rechecks();
        RecheckReceipt reversed = new RecheckReceipt(receipt.head(), receipt.freezeSha256(),
                receipt.arm(), receipt.model(), receipt.recheckEligibleFailureClasses(),
                List.of(receipt.cases().getLast(), receipt.cases().getFirst()), receipt.caseSetSha256());
        Source reordered = new Source(source.receipt(), source.delivered(), reversed,
                source.recheckDirectory());
        assertDifferential(fixture, reordered, A, 2, true);
        String hash = fixture.hashes().get(A);
        assertThat(select(source, reversed, hash).content().get(0).path(QUESTION_FIELD).asText())
                .contains(RECOVERED);
        var changed = new ClassABlindPacketExport.ArmSource(source.receipt(), source.delivered(),
                reversed, source.recheckDirectory());
        Path output = temp.resolve("class-b-before-class-a");
        var exported = scoped(fixture.mini().arm(), changed, MINI, LUNA, output,
                fixture.freeze(), fixture.manifest(), ID, fixture.secret());
        assertThat(exported.excluded()).isEmpty();
    }

    @Test void selectorRefusesOriginalFailureMismatchAndRecheckLineRowHashMismatch() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(A, CaseSpec.failed(SCHEMA_OR_PARSE,
                RepeatSpec.good(questions(RECOVERED, 2)), RepeatSpec.good(questions(LATER, 2)))), false);
        Source source = fixture.luna();
        RecheckReceipt receipt = source.rechecks();
        RecheckReceipt.Case firstCase = receipt.cases().getFirst();
        RecheckReceipt wrongOriginal = new RecheckReceipt(receipt.head(), receipt.freezeSha256(),
                receipt.arm(), receipt.model(), receipt.recheckEligibleFailureClasses(),
                List.of(new RecheckReceipt.Case(A, SHORT_DELIVERY, firstCase.repeats())),
                receipt.caseSetSha256());
        String hash = fixture.hashes().get(A);
        assertThatThrownBy(() -> select(source, wrongOriginal, hash))
                .isInstanceOf(DeliveredOutputs.InvalidOutput.class).hasMessageContaining("original failure");
        Path linePath = source.recheckDirectory().resolve(A).resolve(RECHECK_ONE)
                .resolve(RECHECK_OUTPUT_FILE);
        String changedLine = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(A, NOTE, LUNA,
                "f".repeat(64), 1, CaseArmOutcome.State.COMPLETE, null, questions(RECOVERED, 2)));
        Files.writeString(linePath, changedLine + NEWLINE);
        RecheckReceipt.Repeat old = firstCase.repeats().getFirst();
        RecheckReceipt.Repeat changedRepeat = new RecheckReceipt.Repeat(1, null,
                RouteVerdictCalculator.Evidence.SCORED, null,
                FreezeRecord.sha256(changedLine.getBytes(StandardCharsets.UTF_8)),
                FreezeRecord.sha256(linePath));
        RecheckReceipt changed = new RecheckReceipt(receipt.head(), receipt.freezeSha256(),
                receipt.arm(), receipt.model(), receipt.recheckEligibleFailureClasses(),
                List.of(new RecheckReceipt.Case(A, firstCase.originalFailureClass(),
                        List.of(changedRepeat, firstCase.repeats().getLast()))), receipt.caseSetSha256());
        assertThat(old).isNotNull();
        assertThatThrownBy(() -> select(source, changed, hash))
                .isInstanceOf(DeliveredOutputs.InvalidOutput.class).hasMessageContaining("row differs");
    }

    @Test void selectorRefusesRecheckStateThatDisagreesWithRepeat() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(A, CaseSpec.failed(SCHEMA_OR_PARSE,
                RepeatSpec.good(questions(RECOVERED, 2)), RepeatSpec.good(questions(LATER, 2)))), false);
        Source source = fixture.luna();
        RecheckReceipt receipt = source.rechecks();
        Path linePath = source.recheckDirectory().resolve(A).resolve(RECHECK_ONE)
                .resolve(RECHECK_OUTPUT_FILE);
        String changedLine = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(A, NOTE, LUNA,
                fixture.hashes().get(A), 1, CaseArmOutcome.State.FAILED, null, null));
        Files.writeString(linePath, changedLine + NEWLINE);
        RecheckReceipt.Repeat changedRepeat = new RecheckReceipt.Repeat(1, null,
                RouteVerdictCalculator.Evidence.SCORED, null,
                FreezeRecord.sha256(changedLine.getBytes(StandardCharsets.UTF_8)),
                FreezeRecord.sha256(linePath));
        RecheckReceipt.Case firstCase = receipt.cases().getFirst();
        RecheckReceipt changed = new RecheckReceipt(receipt.head(), receipt.freezeSha256(),
                receipt.arm(), receipt.model(), receipt.recheckEligibleFailureClasses(),
                List.of(new RecheckReceipt.Case(A, firstCase.originalFailureClass(),
                        List.of(changedRepeat, firstCase.repeats().getLast()))), receipt.caseSetSha256());
        String hash = fixture.hashes().get(A);
        assertThatThrownBy(() -> select(source, changed, hash))
                .isInstanceOf(DeliveredOutputs.InvalidOutput.class).hasMessageContaining(OUTCOME_DIFFERS);
    }

    @Test void selectorRefusesRecheckFailureClassThatDisagreesWithRepeat() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(A, CaseSpec.failed(SCHEMA_OR_PARSE,
                RepeatSpec.good(questions(RECOVERED, 2)), RepeatSpec.good(questions(LATER, 2)))), false);
        Source source = fixture.luna();
        RecheckReceipt receipt = source.rechecks();
        Path linePath = source.recheckDirectory().resolve(A).resolve(RECHECK_ONE)
                .resolve(RECHECK_OUTPUT_FILE);
        String changedLine = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(A, NOTE, LUNA,
                fixture.hashes().get(A), 1, CaseArmOutcome.State.COMPLETE, SCHEMA_OR_PARSE,
                questions(RECOVERED, 2)));
        Files.writeString(linePath, changedLine + NEWLINE);
        RecheckReceipt.Repeat changedRepeat = new RecheckReceipt.Repeat(1, null,
                RouteVerdictCalculator.Evidence.SCORED, null,
                FreezeRecord.sha256(changedLine.getBytes(StandardCharsets.UTF_8)),
                FreezeRecord.sha256(linePath));
        RecheckReceipt.Case original = receipt.cases().getFirst();
        RecheckReceipt changed = new RecheckReceipt(receipt.head(), receipt.freezeSha256(),
                receipt.arm(), receipt.model(), receipt.recheckEligibleFailureClasses(),
                List.of(new RecheckReceipt.Case(A, original.originalFailureClass(),
                        List.of(changedRepeat, original.repeats().getLast()))), receipt.caseSetSha256());
        String hash = fixture.hashes().get(A);
        assertThatThrownBy(() -> select(source, changed, hash))
                .isInstanceOf(DeliveredOutputs.InvalidOutput.class).hasMessageContaining(OUTCOME_DIFFERS);
    }

    /** Release-session audit additions (5h-3a-1): three selector guards that the brief's mutant floor left
     *  unexercised. Each is a mirror of a `ResultsPipeline.usableOutput` condition, so each is pinned through the
     *  same differential (selector and pipeline agree, and both refuse). Production reachability: only the
     *  non-SCORED repeat is reachable (`RecheckRunner` writes UNMETERED evidence with no failure class); a COMPLETE
     *  row without `finalSuccess` (`CaseArmOutcome` sets one from the other) and a recheck of a COMPLETE original
     *  (`RecheckPlan` refuses "Original case did not fail") are mirror pins only. */
    @Test void completeRowWithoutFinalSuccessIsNotUsableEvenWhenItsOutputIsComplete() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(), false);
        Source luna = fixture.luna();
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        for (Stage1Receipt.CaseRow row : luna.receipt().cases())
            rows.add(!A.equals(row.id()) ? row : new Stage1Receipt.CaseRow(row.id(), row.workflow(),
                    row.manifestRowSha256(), row.state(), false, false, row.failureClass(),
                    row.conservativeUsd(), row.billedUsd(), row.llmCalls(), row.attempt1BodyHashes(),
                    row.deliveredOutputSha256(), row.deliveredQuestionCount(), row.failureEvidence()));
        Stage1Receipt receipt = luna.receipt();
        Source changed = new Source(new Stage1Receipt(receipt.head(), receipt.freezeSha256(), receipt.arm(),
                receipt.model(), receipt.stage(), receipt.startedAt(), receipt.endedAt(),
                receipt.ledgerRecordCount(), receipt.unreconciled(), receipt.caseSetSha256(), List.copyOf(rows),
                receipt.triggers(), receipt.deliveredOutputsFileSha256()), luna.delivered(), luna.rechecks(),
                luna.recheckDirectory());
        assertDifferential(fixture, changed, A, 2, false);
    }

    @Test void unmeteredRepeatIsSkippedEvenWhenItsOutputIsComplete() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(A, CaseSpec.failed(SCHEMA_OR_PARSE,
                RepeatSpec.good(questions("unscored", 2)),
                new RepeatSpec(questions("failed-second", 2), SCHEMA_OR_PARSE, null, false))), false);
        Source luna = fixture.luna();
        List<RecheckReceipt.Case> cases = new ArrayList<>();
        for (RecheckReceipt.Case item : luna.rechecks().cases()) {
            List<RecheckReceipt.Repeat> repeats = new ArrayList<>();
            for (RecheckReceipt.Repeat repeat : item.repeats())
                repeats.add(repeat.recheckIndex() != 1 ? repeat : new RecheckReceipt.Repeat(1,
                        repeat.finalFailureClass(), RouteVerdictCalculator.Evidence.UNMETERED,
                        repeat.protocolDeviation(), repeat.deliveredOutputSha256(),
                        repeat.deliveredOutputsFileSha256(), repeat.providerRejected(), repeat.rejectedCalls(),
                        repeat.failureEvidence()));
            cases.add(new RecheckReceipt.Case(item.caseId(), item.originalFailureClass(), List.copyOf(repeats)));
        }
        RecheckReceipt original = luna.rechecks();
        Source changed = new Source(luna.receipt(), luna.delivered(), new RecheckReceipt(original.head(),
                original.freezeSha256(), original.arm(), original.model(), original.recheckEligibleFailureClasses(),
                List.copyOf(cases), original.caseSetSha256()), luna.recheckDirectory());
        assertDifferential(fixture, changed, A, 2, false);
    }

    @Test void completeShortOriginalIsNeverRescuedByARecheckEntry() throws Exception {
        Fixture fixture = fixture(Map.of(), Map.of(A, new CaseSpec(questions("short-original", 1), null,
                List.of(RepeatSpec.good(questions("would-rescue", 2)),
                        RepeatSpec.good(questions("would-rescue-2", 2))))), false);
        assertDifferential(fixture, fixture.luna(), A, 2, false);
    }

    private static void assertDifferential(Fixture fixture, Source source, String id,
            int required, boolean expected) throws Exception {
        String workflow = source.receipt().cases().stream().filter(row -> id.equals(row.id()))
                .findFirst().orElseThrow().workflow();
        DeliveredOutputs.Line selected = ScopedOutputSelector.select(source.receipt(), source.delivered(),
                source.rechecks(), source.recheckDirectory(), id, workflow, fixture.hashes().get(id), required);
        Class<?> frozenType = Class.forName(ResultsPipeline.class.getName() + "$FrozenCase");
        var frozenConstructor = frozenType.getDeclaredConstructor(String.class, String.class, int.class, String.class);
        frozenConstructor.setAccessible(true);
        Object frozen = frozenConstructor.newInstance(workflow, null, required, fixture.hashes().get(id));
        Class<?> evidenceType = Class.forName(ResultsPipeline.class.getName() + "$ArmEvidence");
        var constructor = evidenceType.getDeclaredConstructor(Stage1Receipt.class, Map.class,
                Map.class, RecheckReceipt.class, Path.class);
        constructor.setAccessible(true);
        Map<String, Stage1Receipt.CaseRow> rows = new HashMap<>();
        source.receipt().cases().forEach(row -> rows.put(row.id(), row));
        Map<String, DeliveredOutputs.Line> outputs = new HashMap<>();
        DeliveredOutputs.read(source.delivered(), source.receipt())
                .forEach(line -> outputs.put(line.caseId(), line));
        Object evidence = constructor.newInstance(source.receipt(), rows, outputs,
                source.rechecks(), source.recheckDirectory());
        Method method = ResultsPipeline.class.getDeclaredMethod("usableOutput", String.class,
                frozenType, evidenceType);
        method.setAccessible(true);
        assertThat(selected != null).isEqualTo(method.invoke(null, id, frozen, evidence))
                .isEqualTo(expected);
        Method eligible = ResultsPipeline.class.getDeclaredMethod("hasEligibleFailureWithRechecks",
                String.class, evidenceType, FreezeRecord.class);
        eligible.setAccessible(true);
        boolean rechecked = (boolean) eligible.invoke(null, id, evidence, FreezeRecord.load(fixture.freeze()));
        assertThat(rechecked).isEqualTo(rows.get(id).state() == CaseArmOutcome.State.FAILED
                && source.rechecks() != null && source.rechecks().cases().stream()
                    .anyMatch(item -> item.caseId().equals(id)));
    }
}
