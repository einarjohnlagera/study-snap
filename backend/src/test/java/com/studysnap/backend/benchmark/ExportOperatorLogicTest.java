package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.studysnap.backend.entity.LearnerLevel;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Synthetic logic tests for ExportOperator. The class-A and class-B fixtures copy the receipt, delivered-output
 * and freeze construction of AnchoredPlacementExportTest and ScopedClassBFixtureBuilder (the latter is used directly).
 * Every refusal asserts the printed exception CLASS name so that a pre-check moved after an exporter cannot hide.
 */
class ExportOperatorLogicTest {
    private static final String ID_A = "CLASS_A:BASELINE_MINI-LUNA";
    private static final String ID_B = "CLASS_B_PRIMARY";
    private static final String TIP = ScopedClassBFixtureBuilder.TIP;
    private static final String MINI = ScopedClassBFixtureBuilder.MINI;
    private static final String PAID = ScopedClassBFixtureBuilder.PAID;
    private static final String LUNA = ScopedClassBFixtureBuilder.LUNA;
    private static final String OPERATION = "InvalidExportOperation";
    private static final String SCOPED = "InvalidScopedExport";
    private static final String SEAL_CLASS = "InvalidPlacementSeal";
    private static final String CLASS_A = "class-a";
    private static final String CLASS_B = "class-b-primary";
    private static final String DO_NOT_REUSE = "do not reuse the packet directory or key path after failure";
    private static final String LEAK_REPORT = "private leak report exists beside the key";
    private static final String CASE_A = "case-a";
    private static final String CASE_B = "case-b";
    private static final String CASE_P = "case-p";
    private static final String BASE = "backend/src/test/java/com/studysnap/backend/benchmark/";
    private static final String EXCLUSIONS = ".exclusions.jsonl";
    private static final String EXCLUSIONS_LOCATION = "exclusions file written beside the key (hash it from inside the mounted volume)";
    @TempDir Path temp;

    private record Fixture(Map<String, String> props, Path root, Path freeze, Path manifest,
            Path packets, Path key, PlacementSecret secret) {}
    private record ACase(String id, ClassACaseManifest.Workflow workflow, boolean candidateFails) {}
    private record ASpec(List<ACase> cases, boolean reserve, boolean committed, String leakText) {
        static ASpec single() {
            return new ASpec(List.of(new ACase(CASE_A, ClassACaseManifest.Workflow.NOTE_ADAPTIVE, false)),
                    false, true, null);
        }
        ASpec with(ACase... added) {
            List<ACase> all = new ArrayList<>(cases);
            all.addAll(List.of(added));
            return new ASpec(all, reserve, committed, leakText);
        }
    }
    private interface ClassBBuild {
        ScopedClassBFixtureBuilder.Fixture build(Path root) throws Exception;
    }

    private static Map<String, String> common(Path repo, Path root, Path freeze, Path manifest,
            Path secretFile, String mode, String id) throws Exception {
        Map<String, String> props = new HashMap<>();
        props.put("repo", repo.toString());
        props.put("mode", mode);
        props.put("freeze", freeze.toString());
        props.put("freezeSha256", FreezeRecord.sha256(freeze));
        props.put("manifest", manifest.toString());
        props.put("secret", secretFile.toString());
        props.put("packets", root.resolve("packets").toString());
        props.put("armKey", root.resolve("arm.jsonl").toString());
        props.put("exportId", id);
        props.put("confirm", id.replace(':', '-'));
        return props;
    }
    private static Path repo() throws Exception {
        return StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath();
    }
    private Fixture classB(Map<String, Map<String, ScopedClassBFixtureBuilder.Spec>> changes) throws Exception {
        return classB(root -> ScopedClassBFixtureBuilder.build(root, changes));
    }
    private Fixture classB(ClassBBuild builder) throws Exception {
        Path root = Files.createDirectories(temp.toRealPath().resolve("b-" + System.nanoTime()));
        var evidence = builder.build(root.resolve("evidence"));
        Path secret = root.resolve("secret.bin");
        Files.write(secret, evidence.secret().raw());
        Map<String, String> props = common(repo(), root.resolve("output"), evidence.freeze(),
                evidence.manifest(), secret, CLASS_B, ID_B);
        for (int index = 0; index < evidence.arms().size(); index++) {
            var source = evidence.arms().get(index);
            int n = index + 1;
            Path receipt = source.deliveredOutputs().getParent().resolve("receipt.json");
            source.receipt().write(receipt);
            props.put("receipt." + n, receipt.toString());
            props.put("delivered." + n, source.deliveredOutputs().toString());
            props.put("armLabel." + source.receipt().arm(),
                    evidence.labels().get(source.receipt().arm()).name());
            if (source.rechecksOrNull() != null) {
                Path recheck = source.deliveredOutputs().getParent().resolve("recheck.json");
                source.rechecksOrNull().write(recheck);
                props.put("recheck." + n, recheck.toString());
                props.put("recheckDir." + n, source.recheckDirectoryOrNull().toString());
            }
        }
        Path output = root.resolve("output");
        return new Fixture(props, root, evidence.freeze(), evidence.manifest(),
                output.resolve("packets"), output.resolve("arm.jsonl"), evidence.secret());
    }
    private Fixture classA() throws Exception { return classA(ASpec.single()); }

    /** Copies the class-A freeze, receipt and delivered-output construction of AnchoredPlacementExportTest. */
    private Fixture classA(ASpec spec) throws Exception {
        Path root = Files.createDirectories(temp.toRealPath().resolve("a-" + System.nanoTime()));
        Path manifest = root.resolve("manifest.jsonl");
        var source = new ClassACaseManifest.Source("Cells", "Cells have membranes.", "Membrane",
                List.of("membrane"), List.of("cells"), "Biology", "Biology", null, LearnerLevel.COLLEGE);
        Map<String, String> rowHashes = new HashMap<>();
        List<String> rawRows = new ArrayList<>();
        for (ACase item : spec.cases()) {
            var fixture = new ClassACaseManifest.Case(item.id(), item.workflow(),
                    "synthetic", LearnerLevel.COLLEGE, null, "Biology", false,
                    List.of(source), 1, null, spec.reserve(), null);
            String raw = IntegritySupport.JSON.writeValueAsString(fixture);
            rawRows.add(raw);
            rowHashes.put(item.id(), FreezeRecord.sha256(raw.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(manifest, String.join("\n", rawRows) + "\n");
        PlacementSecret secret = PlacementSecretTest.fixed();
        Path secretFile = root.resolve("secret.bin");
        Files.write(secretFile, secret.raw());
        FreezeRecord base = PlacementFreezeRecordTest.record(
                spec.committed() ? Map.of(ID_A, secret.commitment()) : Map.of(ID_B, secret.commitment()));
        Map<String, FreezeRecord.Arm> arms = Map.of(
                MINI, new FreezeRecord.Arm("synthetic", List.of("NOTE_ADAPTIVE", "PLAN_ADAPTIVE")),
                PAID, new FreezeRecord.Arm("synthetic", List.of("STUDY_TIP")),
                LUNA, new FreezeRecord.Arm("synthetic", List.of("NOTE_ADAPTIVE", "PLAN_ADAPTIVE", "STUDY_TIP")));
        Map<String, String> suites = new HashMap<>(base.compatibilitySuites());
        suites.put("suite0", "NOTE_ADAPTIVE");
        suites.put("suite1", "PLAN_ADAPTIVE");
        FreezeRecord frozen = new FreezeRecord(base.gitCommit(), base.preregistrationSha256(),
                base.parametersSha256(), Map.of(manifest.toString(), FreezeRecord.sha256(manifest)),
                base.prompts(), arms, base.baselineModelsByRoute(), base.ownerApprovalDate(), Set.of(),
                base.evidenceMappingSha256(), suites,
                Map.of("NOTE_ADAPTIVE", BigDecimal.ONE, "PLAN_ADAPTIVE", BigDecimal.ONE, "STUDY_TIP", BigDecimal.ONE),
                base.placementCommitments());
        Path freeze = PlacementFreezeRecordTest.write(root.resolve("freeze"), frozen);
        Map<String, String> props = common(repo(), root.resolve("output"), freeze, manifest,
                secretFile, CLASS_A, ID_A);
        for (int index = 0; index < 2; index++) {
            String arm = index == 0 ? MINI : LUNA;
            Path armRoot = Files.createDirectories(root.resolve(arm));
            List<String> lines = new ArrayList<>();
            List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
            for (ACase item : spec.cases()) {
                boolean fails = index == 1 && item.candidateFails();
                String workflow = item.workflow().name();
                String hash = rowHashes.get(item.id());
                var question = IntegritySupport.JSON.createObjectNode()
                        .put("question", spec.leakText() == null ? "Which boundary?" : spec.leakText())
                        .put("explanation", "A membrane is a boundary.").put("correctIndex", 0);
                question.putArray("choices").add("membrane").add("nucleus").add("wall").add("fluid");
                JsonNode content = fails ? null : IntegritySupport.JSON.createArrayNode().add(question);
                CaseArmOutcome.State state = fails ? CaseArmOutcome.State.FAILED : CaseArmOutcome.State.COMPLETE;
                String line = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(
                        item.id(), workflow, arm, hash, 0, state, fails ? "SCHEMA_OR_PARSE" : null, content));
                lines.add(line);
                rows.add(new Stage1Receipt.CaseRow(item.id(), workflow, hash, state, !fails, !fails,
                        fails ? "SCHEMA_OR_PARSE" : null, BigDecimal.ONE, BigDecimal.ONE,
                        List.of(new Stage1Receipt.Signal(fails ? "SCHEMA_OR_PARSE" : "SUCCESS", 1, 1, 200)),
                        List.of("e".repeat(64)), FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)),
                        null, null));
            }
            Path delivered = armRoot.resolve("delivered.jsonl");
            Files.writeString(delivered, String.join("\n", lines) + "\n");
            var receipt = new Stage1Receipt("a".repeat(40), FreezeRecord.sha256(freeze), arm,
                    "synthetic", StageCapLedger.Stage.STAGE_1, Instant.EPOCH, Instant.EPOCH,
                    1, false, "c".repeat(64), rows, Map.of(), FreezeRecord.sha256(delivered));
            Path receiptFile = armRoot.resolve("receipt.json");
            receipt.write(receiptFile);
            props.put("receipt." + (index + 1), receiptFile.toString());
            props.put("delivered." + (index + 1), delivered.toString());
        }
        Path output = root.resolve("output");
        return new Fixture(props, root, freeze, manifest, output.resolve("packets"),
                output.resolve("arm.jsonl"), secret);
    }
    private static String run(Map<String, String> props) {
        var bytes = new ByteArrayOutputStream();
        try { ExportOperator.run(props, new PrintStream(bytes), Clock.systemUTC()); }
        catch (AssertionError failure) { throw new AssertionError(bytes.toString(StandardCharsets.UTF_8)); }
        return bytes.toString(StandardCharsets.UTF_8);
    }
    /** Runs a call that must fail, returns the captured output and checks the class name and redaction. */
    private static String refused(String label, Fixture f, Map<String, String> props, String step,
            String... classNames) {
        var bytes = new ByteArrayOutputStream();
        try {
            ExportOperator.run(props, new PrintStream(bytes), Clock.systemUTC());
            throw new IllegalStateException("[" + label + "] was not refused");
        } catch (AssertionError expected) {
            assertThat(expected).as(label).isNotNull();
        }
        String output = bytes.toString(StandardCharsets.UTF_8);
        assertThat(output).as(label).startsWith(step + " FAIL ");
        for (String name : classNames) assertThat(output).as(label).contains(name);
        assertSafe(f, output);
        return output;
    }
    private static void assertSafe(Fixture f, String output) {
        assertThat(Pattern.compile("\\b[0-9a-fA-F]{64}\\b").matcher(output).find()).isFalse();
        assertThat(output).doesNotContain("exclusionsSha256=");
        assertThat(output).doesNotContain(f.root().toString(), f.secret().hex(), "Scoped export",
                "Scoped class", "Scoped receipt", "Packet would", "Written packet", CASE_A, CASE_B, CASE_P,
                "tip-a", "ask-a", "/", ".jsonl");
        String user = System.getProperty("user.name");
        if (user != null && user.length() > 3) assertThat(output).doesNotContain(user);
    }
    private static void assertNothingWritten(Fixture f) throws Exception {
        assertThat(Files.exists(f.key())).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(f.key()))).isFalse();
        assertThat(Files.exists(f.key().resolveSibling(f.key().getFileName() + EXCLUSIONS))).isFalse();
        assertThat(Files.exists(BlindLeakRules.reportPath(f.key()))).isFalse();
        if (Files.exists(f.packets())) try (Stream<Path> children = Files.list(f.packets())) {
            assertThat(children.toList()).isEmpty();
        }
    }
    /** Counts blind items written to the packets, to compare with the printed item count. */
    private static long items(Path directory) throws Exception {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(path -> path.toString().endsWith(".jsonl")).mapToLong(path -> {
                try { return Pattern.compile("\"itemId\"").matcher(Files.readString(path)).results().count(); }
                catch (java.io.IOException exception) { throw new java.io.UncheckedIOException(exception); }
            }).sum();
        }
    }

    // ---------------------------------------------------------------- class A

    @Test void classAExportsAndCanBeSealedLockedAndOpened() throws Exception {
        Fixture f = classA();
        String output = run(f.props());
        String emptyFileDigest = FreezeRecord.sha256(new byte[0]);
        assertThat(output).contains("class-a PASS items=2 excluded=0 " + EXCLUSIONS_LOCATION);
        Path emptyExclusions = f.key().resolveSibling(f.key().getFileName() + EXCLUSIONS);
        assertThat(Files.size(emptyExclusions)).isZero();
        assertThat(IntegritySupport.detachedHash(emptyExclusions)).isEqualTo(emptyFileDigest);
        assertThat(items(f.packets())).isEqualTo(2);
        assertThat(Files.isRegularFile(f.key())).isTrue();
        Path sidecar = PlacementSidecar.beside(f.key());
        assertThat(PlacementSidecar.load(sidecar).commitment()).isEqualTo(f.secret().commitment());
        Path seal = f.root().resolve("seal.json");
        ArmSealOperatorTest.realSeal(f.key(), f.packets(), seal, ArmKeyGateFixtures.SEALED, sidecar);
        assertThat(ArmKeySeal.load(seal).placementExportId()).isEqualTo(ID_A);
        assertThat(PlacementSidecar.load(sidecar).exportId()).isEqualTo(ID_A);
        Path finding = ArmKeyGateFixtures.findings(f.root());
        Path lock = ArmKeyGateFixtures.lock(f.root(), seal, finding, LockRecord.Kind.PRIMARY);
        var opened = ArmKeyAccess.open(f.key(), seal,
                List.of(ArmKeyGateFixtures.binding(lock, seal, finding)), Set.of(LockRecord.Kind.PRIMARY),
                f.root().resolve("access.jsonl"), ArmKeyGateFixtures.OPENED, "synthetic operator audit");
        assertThat(opened).isNotNull();
        assertSafe(f, output);
        assertThat(output).doesNotContain(MINI, LUNA);
    }

    @Test void classAOneExcludedFixtureCountsWithoutPrintingTheExclusionsDigest() throws Exception {
        Fixture f = classA(ASpec.single().with(
                new ACase(CASE_B, ClassACaseManifest.Workflow.NOTE_ADAPTIVE, true)));
        String output = run(f.props());
        Path exclusions = f.key().resolveSibling(f.key().getFileName() + EXCLUSIONS);
        assertThat(Files.isRegularFile(exclusions)).isTrue();
        assertThat(output).contains("class-a PASS items=2 excluded=1 " + EXCLUSIONS_LOCATION)
                .doesNotContain(IntegritySupport.detachedHash(exclusions), MINI, LUNA);
        assertThat(items(f.packets())).isEqualTo(2);
        assertSafe(f, output);
    }

    @Test void classAWholeStemExcludedStillExportsAndNoPairedCaseRefuses() throws Exception {
        Fixture whole = classA(ASpec.single().with(
                new ACase(CASE_P, ClassACaseManifest.Workflow.PLAN_ADAPTIVE, true)));
        String output = run(whole.props());
        assertThat(output).contains("class-a PASS items=2 excluded=1 " + EXCLUSIONS_LOCATION);
        assertSafe(whole, output);
        Fixture none = classA(new ASpec(List.of(
                new ACase(CASE_A, ClassACaseManifest.Workflow.NOTE_ADAPTIVE, true)), false, true, null));
        // ENG-25c-1a: a class-A export in which no case is paired is no longer refused; it writes only the
        // exclusions file and detached hash and prints ZERO_PAIR (never PASS).
        String zero = run(none.props());
        assertThat(zero).contains("class-a ZERO_PAIR excluded=1 " + EXCLUSIONS_LOCATION).doesNotContain("PASS");
        Path exclusions = none.key().resolveSibling(none.key().getFileName() + EXCLUSIONS);
        assertThat(Files.isRegularFile(exclusions)).isTrue();
        assertThat(Files.exists(none.key())).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(none.key()))).isFalse();
        assertSafe(none, zero);
    }

    @Test void classARefusalsNameTheirClassAndWriteNothing() throws Exception {
        for (String change : List.of("freeze", "id", "secret", "receipt", "arm", "manifest",
                "packet", "key", "sidecar", "exclusions", "exclusionsDigest", "inside", "relative",
                "traversal", "repo", "unresolved", "confirm", "index", "half", "idShape", "packetFile", "symlink", "thirdArm")) {
            Fixture f = classA();
            Map<String, String> props = new HashMap<>(f.props());
            String expected = SCOPED;
            boolean preexisting = false;
            switch (change) {
                case "freeze" -> { props.put("freezeSha256", "0".repeat(64)); expected = OPERATION; }
                case "id" -> { /* handled below with an uncommitted freeze */ }
                case "secret" -> {
                    byte[] bytes = f.secret().raw();
                    bytes[0] ^= 1;
                    Files.write(Path.of(props.get("secret")), bytes);
                }
                case "receipt", "arm" -> {
                    Path file = Path.of(props.get("receipt.1"));
                    Stage1Receipt old = Stage1Receipt.read(file);
                    Stage1Receipt changed = new Stage1Receipt(old.head(),
                            change.equals("receipt") ? "0".repeat(64) : old.freezeSha256(),
                            change.equals("arm") ? "OTHER" : old.arm(), old.model(), old.stage(),
                            old.startedAt(), old.endedAt(), old.ledgerRecordCount(), old.unreconciled(),
                            old.caseSetSha256(), old.cases(), old.triggers(), old.deliveredOutputsFileSha256());
                    changed.write(file);
                    expected = change.equals("receipt") ? SEAL_CLASS : SCOPED;
                }
                case "manifest" -> {
                    Path copy = f.root().resolve("unlisted.jsonl");
                    Files.copy(f.manifest(), copy);
                    props.put("manifest", copy.toString());
                }
                case "packet" -> {
                    Files.createDirectories(f.packets());
                    Files.writeString(f.packets().resolve("existing.jsonl"), "occupied");
                    expected = OPERATION;
                    preexisting = true;
                }
                case "key" -> {
                    Files.createDirectories(f.key().getParent());
                    Files.writeString(f.key(), "occupied");
                    preexisting = true;
                }
                case "sidecar" -> {
                    Files.createDirectories(f.key().getParent());
                    Files.writeString(PlacementSidecar.beside(f.key()), "occupied");
                    preexisting = true;
                }
                case "exclusions", "exclusionsDigest" -> {
                    Files.createDirectories(f.key().getParent());
                    Path target = f.key().resolveSibling(f.key().getFileName() + EXCLUSIONS);
                    Files.writeString(change.equals("exclusions") ? target : IntegritySupport.detached(target),
                            "occupied");
                    preexisting = true;
                }
                case "inside" -> { props.put("armKey", f.packets().resolve("arm.jsonl").toString()); expected = OPERATION; }
                case "relative" -> { props.put("packets", "relative/packets"); expected = OPERATION; }
                case "traversal" -> {
                    props.put("packets", f.root().resolve("output/../packets").toString());
                    expected = OPERATION;
                }
                case "repo" -> {
                    props.put("packets", repo().resolve("docs/zz-export-operator-probe/packets").toString());
                    expected = OPERATION;
                }
                case "unresolved" -> {
                    Path unresolved = temp.toRealPath().resolve("unresolved-root");
                    props.put("repo", unresolved.toString());
                    props.put("packets", unresolved.resolve("packets").toString());
                    expected = OPERATION;
                }
                case "confirm" -> { props.put("confirm", "stale"); expected = OPERATION; }
                case "index" -> {
                    props.put("receipt.3", props.get("receipt.2"));
                    expected = OPERATION;
                }
                case "half" -> { props.put("recheck.1", f.root().resolve("none.json").toString()); expected = OPERATION; }
                case "thirdArm" -> {
                    props.put("receipt.3", props.get("receipt.2"));
                    props.put("delivered.3", props.get("delivered.2"));
                    expected = OPERATION;
                }
                case "idShape" -> {
                    props.put("exportId", "CLASS_A:BASELINE_MINI");
                    props.put("confirm", "CLASS_A-BASELINE_MINI");
                    expected = OPERATION;
                }
                case "packetFile" -> {
                    Files.createDirectories(f.packets().getParent());
                    Files.writeString(f.packets(), "occupied");
                    expected = OPERATION;
                    preexisting = true;
                }
                case "symlink" -> {
                    Path output = Files.createDirectories(f.root().resolve("output"));
                    Path link = Files.createSymbolicLink(temp.resolve("link-" + System.nanoTime()), output);
                    props.put("packets", link.resolve("packets").toString());
                    expected = OPERATION;
                }
                default -> throw new AssertionError(change);
            }
            if (change.equals("id")) {
                Fixture uncommitted = classA(new ASpec(ASpec.single().cases(), false, false, null));
                refused("classA-id-not-in-freeze", uncommitted, uncommitted.props(), CLASS_A, SEAL_CLASS);
                assertNothingWritten(uncommitted);
                continue;
            }
            String output = refused("classA-" + change, f, props, CLASS_A, expected);
            boolean exporterRefusal = !OPERATION.equals(expected);
            if (exporterRefusal) assertThat(output).contains(DO_NOT_REUSE);
            else assertThat(output).doesNotContain(DO_NOT_REUSE);
            if (!preexisting) assertNothingWritten(f);
            if (change.equals("repo")) assertThat(Files.exists(repo().resolve("docs/zz-export-operator-probe"))).isFalse();
            if (change.equals("unresolved")) assertThat(Files.exists(temp.toRealPath().resolve("unresolved-root"))).isFalse();
            if (change.equals("key")) assertThat(Files.readString(f.key())).isEqualTo("occupied");
        }
    }

    @Test void classAReserveFixtureAndLeakAreRefused() throws Exception {
        Fixture reserve = classA(new ASpec(ASpec.single().cases(), true, true, null));
        refused("classA-reserve-fixture", reserve, reserve.props(), CLASS_A, SCOPED);
        assertNothingWritten(reserve);
        Fixture leak = classA(new ASpec(ASpec.single().cases(), false, true, "BASELINE_MINI leak text"));
        String output = refused("classA-leak", leak, leak.props(), CLASS_A, "LeakAbort", LEAK_REPORT, DO_NOT_REUSE);
        assertThat(output).doesNotContain("BASELINE_MINI", "leak text");
        Path report = BlindLeakRules.reportPath(leak.key());
        assertThat(Files.isRegularFile(report)).isTrue();
        byte[] before = Files.readAllBytes(report);
        String again = refused("classA-leak-rerun", leak, leak.props(), CLASS_A, SEAL_CLASS);
        assertThat(again).doesNotContain("LeakAbort");
        assertThat(Files.readAllBytes(report)).isEqualTo(before);
    }

    // ---------------------------------------------------------------- class B

    @Test void classBUsesManyToOneLabelsAndPrintsOnlyExclusionAndPairCounts() throws Exception {
        Fixture f = classB(Map.of(LUNA, Map.of(ScopedClassBFixtureBuilder.TIP_A,
                ScopedClassBFixtureBuilder.Spec.failed())));
        String output = run(f.props());
        assertThat(output).contains("class-b-primary PASS items=6 excluded=1 pairsByWorkflow={ASK_COMPANION=1, STUDY_TIP=2}");
        assertThat(output).contains(EXCLUSIONS_LOCATION)
                .doesNotContain(IntegritySupport.detachedHash(
                        f.key().resolveSibling(f.key().getFileName() + EXCLUSIONS)), MINI, PAID, LUNA);
        assertThat(items(f.packets())).isEqualTo(6);
        assertSafe(f, output);
        assertThat(output).doesNotContain(MINI, PAID, LUNA);
    }

    @Test void classBWholeWorkflowExcludedStillExportsAndNothingPairedWritesOnlyTheExclusions() throws Exception {
        Fixture whole = classB(Map.of(LUNA, Map.of(ScopedClassBFixtureBuilder.ASK_A,
                ScopedClassBFixtureBuilder.Spec.failed())));
        String output = run(whole.props());
        assertThat(output).contains("class-b-primary PASS items=6 excluded=1 pairsByWorkflow={STUDY_TIP=3}");
        Map<String, ScopedClassBFixtureBuilder.Spec> all = new HashMap<>();
        for (String id : List.of(ScopedClassBFixtureBuilder.TIP_A, ScopedClassBFixtureBuilder.TIP_B,
                ScopedClassBFixtureBuilder.TIP_C, ScopedClassBFixtureBuilder.ASK_A))
            all.put(id, ScopedClassBFixtureBuilder.Spec.failed());
        Fixture none = classB(Map.of(LUNA, all));
        // ENG-25c-2a: a class-B export in which no fixture is paired is no longer refused; it writes only the
        // exclusions file and detached hash and prints ZERO_PAIR (never PASS).
        String zero = run(none.props());
        assertThat(zero).contains("class-b-primary ZERO_PAIR excluded=4 " + EXCLUSIONS_LOCATION).doesNotContain("PASS");
        Path exclusions = none.key().resolveSibling(none.key().getFileName() + EXCLUSIONS);
        assertThat(Files.isRegularFile(exclusions)).isTrue();
        assertThat(Files.exists(IntegritySupport.detached(exclusions))).isTrue();
        assertThat(Files.exists(none.key())).isFalse();
        assertThat(Files.exists(PlacementSidecar.beside(none.key()))).isFalse();
        assertThat(Files.exists(none.packets())).isFalse();
        assertSafe(none, zero);
    }

    @Test void recheckedFailureUsesRepeatAndPairedCount() throws Exception {
        Fixture f = classB(Map.of(LUNA, Map.of(ScopedClassBFixtureBuilder.TIP_A,
                ScopedClassBFixtureBuilder.Spec.retried(
                        ScopedClassBFixtureBuilder.RepeatSpec.good(
                                IntegritySupport.JSON.getNodeFactory().textNode("recovered answer")),
                        ScopedClassBFixtureBuilder.RepeatSpec.bad()))));
        String output = run(f.props());
        assertThat(output).contains("items=8 excluded=0 pairsByWorkflow={ASK_COMPANION=1, STUDY_TIP=3} " + EXCLUSIONS_LOCATION)
                .doesNotContain(FreezeRecord.sha256(new byte[0]));
        assertThat(Files.size(f.key().resolveSibling(f.key().getFileName() + EXCLUSIONS))).isZero();
        assertThat(Files.readString(f.packets().resolve(TIP + ".jsonl"))).contains("recovered answer");
        Fixture omitted = classB(Map.of(LUNA, Map.of(ScopedClassBFixtureBuilder.TIP_A,
                ScopedClassBFixtureBuilder.Spec.retried(
                        ScopedClassBFixtureBuilder.RepeatSpec.good(
                                IntegritySupport.JSON.getNodeFactory().textNode("recovered answer")),
                        ScopedClassBFixtureBuilder.RepeatSpec.bad()))));
        Map<String, String> props = new HashMap<>(omitted.props());
        props.remove("recheck.3");
        props.remove("recheckDir.3");
        assertThat(props).doesNotContainKeys("recheck.3", "recheckDir.3");
        assertThat(run(props)).contains("items=6 excluded=1");
    }

    @Test void classBHalfRecheckPairsRefuseBeforeTheExporterSeesThem() throws Exception {
        for (String dropped : List.of("recheckDir.3", "recheck.3")) {
            Fixture f = classB(Map.of(LUNA, Map.of(ScopedClassBFixtureBuilder.TIP_A,
                    ScopedClassBFixtureBuilder.Spec.retried(
                            ScopedClassBFixtureBuilder.RepeatSpec.good(
                                    IntegritySupport.JSON.getNodeFactory().textNode("recovered answer")),
                            ScopedClassBFixtureBuilder.RepeatSpec.bad()))));
            Map<String, String> props = new HashMap<>(f.props());
            assertThat(props.remove(dropped)).isNotNull();
            String output = refused("classB-half-recheck-" + dropped, f, props, CLASS_B, OPERATION);
            assertThat(output).doesNotContain(DO_NOT_REUSE);
            assertNothingWritten(f);
        }
    }

    @Test void classBRefusalsNameTheirClassAndWriteNothing() throws Exception {
        for (String change : List.of("confirm", "freezeSha256", "badLabel", "missingLabel", "badDelivered",
                "missingId", "wrongId", "key", "sidecar", "exclusions", "exclusionsDigest", "packet",
                "indexGap", "extraDelivered", "secret", "manifest", "receipt")) {
            Fixture f = classB(Map.of());
            Map<String, String> props = new HashMap<>(f.props());
            String expected = OPERATION;
            boolean preexisting = false;
            switch (change) {
                case "confirm", "freezeSha256" -> props.put(change, "bad");
                case "badLabel" -> props.put("armLabel." + MINI, "bad");
                case "missingLabel" -> props.remove("armLabel." + MINI);
                case "badDelivered" -> { props.put("delivered.1", "bad"); }
                case "missingId" -> props.remove("exportId");
                case "wrongId" -> { props.put("exportId", "CLASS_B_RESERVE:STUDY_TIP");
                    props.put("confirm", "CLASS_B_RESERVE-STUDY_TIP"); }
                case "key" -> { Files.createDirectories(f.key().getParent()); Files.writeString(f.key(), "x");
                    expected = SCOPED; preexisting = true; }
                case "sidecar" -> { Files.createDirectories(f.key().getParent());
                    Files.writeString(PlacementSidecar.beside(f.key()), "x"); expected = SCOPED; preexisting = true; }
                case "exclusions", "exclusionsDigest" -> {
                    Files.createDirectories(f.key().getParent());
                    Path target = f.key().resolveSibling(f.key().getFileName() + EXCLUSIONS);
                    Files.writeString(change.equals("exclusions") ? target : IntegritySupport.detached(target), "x");
                    expected = SCOPED; preexisting = true;
                }
                case "packet" -> { Files.createDirectories(f.packets());
                    Files.writeString(f.packets().resolve("a.jsonl"), "x"); preexisting = true; }
                case "secret" -> {
                    byte[] bytes = f.secret().raw();
                    bytes[0] ^= 1;
                    Files.write(Path.of(props.get("secret")), bytes);
                    expected = SCOPED;
                }
                case "manifest" -> {
                    Path copy = f.root().resolve("unlisted.jsonl");
                    Files.copy(f.manifest(), copy);
                    props.put("manifest", copy.toString());
                    expected = SCOPED;
                }
                case "receipt" -> {
                    Path file = Path.of(props.get("receipt.1"));
                    Stage1Receipt old = Stage1Receipt.read(file);
                    new Stage1Receipt(old.head(), "0".repeat(64), old.arm(), old.model(), old.stage(),
                            old.startedAt(), old.endedAt(), old.ledgerRecordCount(), old.unreconciled(),
                            old.caseSetSha256(), old.cases(), old.triggers(), old.deliveredOutputsFileSha256())
                            .write(file);
                    expected = SEAL_CLASS;
                }
                case "indexGap" -> { props.put("receipt.5", props.get("receipt.1")); }
                case "extraDelivered" -> { props.put("delivered.4", props.get("delivered.1")); }
                default -> throw new AssertionError(change);
            }
            String output = refused("classB-" + change, f, props, CLASS_B, expected);
            if (!OPERATION.equals(expected)) assertThat(output).contains(DO_NOT_REUSE);
            else assertThat(output).doesNotContain(DO_NOT_REUSE);
            if (!preexisting) assertNothingWritten(f);
        }
    }

    @Test void classBRejectsReserveRowNonTextAndHalfRecheck() throws Exception {
        Fixture reserve = classB(root -> ScopedClassBFixtureBuilder.buildWithReserveRow(root, Map.of()));
        refused("classB-reserve-row", reserve, reserve.props(), CLASS_B, SCOPED, DO_NOT_REUSE);
        assertNothingWritten(reserve);
        Fixture nonText = classB(Map.of(LUNA, Map.of(ScopedClassBFixtureBuilder.TIP_A,
                ScopedClassBFixtureBuilder.Spec.content(IntegritySupport.JSON.createArrayNode().add("text")))));
        refused("classB-non-text", nonText, nonText.props(), CLASS_B, SCOPED, DO_NOT_REUSE);
        assertNothingWritten(nonText);
        Fixture half = classB(Map.of());
        Map<String, String> props = new HashMap<>(half.props());
        props.put("recheck.1", half.root().resolve("missing.json").toString());
        String output = refused("classB-half-recheck-missing-file", half, props, CLASS_B, OPERATION);
        assertThat(output).doesNotContain(DO_NOT_REUSE);
        assertNothingWritten(half);
    }

    @Test void leakAbortNamesClassAndKeepsPrivateReportUnchangedForRefusedRerun() throws Exception {
        Fixture f = classB(Map.of(LUNA, Map.of(ScopedClassBFixtureBuilder.TIP_A,
                ScopedClassBFixtureBuilder.Spec.good("BASELINE_MINI identity leak"))));
        String output = refused("classB-leak", f, f.props(), CLASS_B, "LeakAbort", LEAK_REPORT, DO_NOT_REUSE);
        assertThat(output).doesNotContain("BASELINE_MINI", "identity leak");
        Path report = BlindLeakRules.reportPath(f.key());
        assertThat(Files.isRegularFile(report)).isTrue();
        byte[] before = Files.readAllBytes(report);
        byte[] beforeDigest = Files.readAllBytes(IntegritySupport.detached(report));
        String again = refused("classB-leak-rerun", f, f.props(), CLASS_B, SEAL_CLASS, DO_NOT_REUSE);
        assertThat(again).doesNotContain("LeakAbort");
        assertThat(Files.readAllBytes(report)).isEqualTo(before);
        assertThat(Files.readAllBytes(IntegritySupport.detached(report))).isEqualTo(beforeDigest);
    }

    // ---------------------------------------------------------------- modes and sources

    @Test void reserveModeRefusesWithTheFixedMessageAndUnknownModeDoesNot() throws Exception {
        Fixture f = classB(Map.of());
        Path reserveBase = temp.toRealPath();
        var reserveFixture = ScopedClassBReserveFixtures.build(
                Files.createDirectories(reserveBase.resolve("reserve-evidence")), Map.of());
        var primary = ClassBReserveChainTest.primary(reserveBase.resolve("reserve-primary"), reserveFixture);
        Path reserveRoot = Files.createDirectories(reserveBase.resolve("reserve-output"));
        Path secret = reserveRoot.resolve("secret.bin");
        Files.write(secret, reserveFixture.tipSecret().raw());
        Map<String, String> reserve = common(repo(), reserveRoot, reserveFixture.freeze(),
                reserveFixture.reserveManifest(), secret, "class-b-reserve", "CLASS_B_RESERVE:" + TIP);
        reserve.put("parameters", reserveFixture.parameters().toString());
        reserve.put("mapping", reserveFixture.mapping().toString());
        reserve.put("reserveDecisionRecord", primary.decision().toString());
        reserve.put("primaryPackets", primary.packets().toString());
        reserve.put("primarySeal", primary.seal().toString());
        reserve.put("primaryScores", primary.scores().toString());
        reserve.put("primaryLock", primary.lock().toString());
        reserve.put("scorer.HUMAN_OWNER", "HUMAN");
        var reserveSources = reserveFixture.sources().get(TIP);
        reserve.put("receipt.1", reserveSources.get(MINI).receiptFile().toString());
        reserve.put("delivered.1", reserveSources.get(MINI).delivered().toString());
        reserve.put("receipt.2", reserveSources.get(LUNA).receiptFile().toString());
        reserve.put("delivered.2", reserveSources.get(LUNA).delivered().toString());
        reserve.put("armLabel." + MINI, "BASELINE");
        reserve.put("armLabel." + LUNA, "CANDIDATE");
        ByteArrayOutputStream reserveOutput = new ByteArrayOutputStream();
        try { ExportOperator.run(reserve, new PrintStream(reserveOutput, true, StandardCharsets.UTF_8), Clock.systemUTC()); }
        catch (AssertionError error) { throw new AssertionError(reserveOutput.toString(StandardCharsets.UTF_8), error); }
        assertThat(reserveOutput.toString(StandardCharsets.UTF_8))
                .contains("class-b-reserve PASS items=", "pairs=", EXCLUSIONS_LOCATION, "seal the key and packets next")
                .doesNotContain("FAIL", "CLASS_B_RESERVE_SCOPED_EXPORT_NOT_AVAILABLE");
        assertThat(Files.isRegularFile(reserveRoot.resolve("arm.jsonl"))).isTrue();
        Map<String, String> mismatch = new HashMap<>(reserve);
        mismatch.put("packets", temp.resolve("reserve-confirm-packets").toString());
        mismatch.put("armKey", temp.resolve("reserve-confirm-key.jsonl").toString());
        mismatch.put("confirm", "wrong");
        ByteArrayOutputStream refusal = new ByteArrayOutputStream();
        assertThatThrownBy(() -> ExportOperator.run(mismatch,
                new PrintStream(refusal, true, StandardCharsets.UTF_8), Clock.systemUTC()))
                .isInstanceOf(AssertionError.class);
        assertThat(refusal.toString(StandardCharsets.UTF_8)).contains("InvalidExportOperation export refused")
                .doesNotContain(DO_NOT_REUSE);
        assertThat(Files.exists(temp.resolve("reserve-confirm-key.jsonl"))).isFalse();
        for (String mode : List.of("typo", "", "CLASS-A", "class-a ")) {
            Map<String, String> changed = new HashMap<>(f.props());
            changed.put("mode", mode);
            String typo = refused("mode-" + mode, f, changed, "export", OPERATION, "export refused");
            assertThat(typo).doesNotContain("RESERVE", DO_NOT_REUSE);
            assertNothingWritten(f);
        }
        Map<String, String> missing = new HashMap<>(f.props());
        missing.remove("mode");
        refused("mode-missing", f, missing, "export", OPERATION, "export refused");
    }

    @Test void driverIsOptInWithTheDocumentedPrefixAndSourcesAreKeyFreeAndAnchoredOnly() throws Exception {
        Path base = repo().resolve(BASE);
        String driver = Files.readString(base.resolve("ExportOperatorTest.java"));
        assertThat(driver).contains("assumeTrue(System.getProperty(\"export.operator.mode\") != null)");
        assertThat(Files.readString(base.resolve("DecisionOperatorTest.java")))
                .contains("assumeTrue(System.getProperty(\"decision.operator.mode\") != null)");
        List<Pattern> counted = List.of(
                Pattern.compile("\\bArmKeyAccess\\s*\\.\\s*open\\s*\\("), Pattern.compile("\\bArmKeySeal\\s*\\.\\s*(?:seal|verifyKeyBytes)\\s*\\("),
                Pattern.compile("\\bPilotKey\\s*\\.\\s*load\\s*\\("), Pattern.compile("\\bClassAScoreFilesV2\\s*\\.\\s*load\\s*\\("),
                Pattern.compile("\\breadKey\\s*\\("), Pattern.compile("\\bparseKey\\s*\\("),
                Pattern.compile("\\bPlacementSidecar\\s*\\.\\s*load\\s*\\("), Pattern.compile("\\.placement\\.json"),
                Pattern.compile("\\bScoreEvidence\\s*\\.\\s*load\\s*\\("), Pattern.compile("\\bResultsPipeline\\s*\\.\\s*run\\s*\\("),
                Pattern.compile("\\bFiles\\s*\\.\\s*(?:readAllLines|lines|readString|readAllBytes)\\s*\\([^;\\n)]*(?i:key)[^;\\n)]*\\)"),
                Pattern.compile("(?:ArmKeyAccess|ArmKeySeal)\\s*::"),
                Pattern.compile("import\\s+static\\s+com\\.studysnap\\.backend\\.benchmark\\.(?:ArmKeyAccess|ArmKeySeal)"));
        for (String name : List.of("ExportOperator.java", "DecisionOperator.java",
                "ExportOperatorTest.java", "DecisionOperatorTest.java")) {
            String source = Files.readString(base.resolve(name));
            for (Pattern pattern : counted) assertThat(pattern.matcher(source).find())
                    .as(name + " " + pattern).isFalse();
        }
        String export = Files.readString(base.resolve("ExportOperator.java"));
        assertThat(Pattern.compile("Class[AB]BlindPacketExport\\s*\\.\\s*export(?!Scoped)\\w*\\s*\\(").matcher(export).find())
                .isFalse();
        assertThat(export).contains("ClassABlindPacketExport.exportScoped(", "ClassBBlindPacketExport.exportScoped(");
        assertThat(Pattern.compile("exportScoped\\(").matcher(export).results().count()).isEqualTo(2);
        assertThat(Pattern.compile("ClassBBlindPacketExport\\.exportScopedReserve\\(")
                .matcher(export).results().count()).isEqualTo(1);
        assertThat(Pattern.compile("Stage1RunPlan\\.verifyFrbReserveTrigger\\(")
                .matcher(export).results().count()).isEqualTo(1);
    }
}
