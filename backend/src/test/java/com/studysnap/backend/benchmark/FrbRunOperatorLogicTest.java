package com.studysnap.backend.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Logic tests of the key-free run driver (5r-3b-1). The WHOLE RUN (three zero-pair exports, no seal, no lock, no
 * access log) is driven end to end through FrbRunOperator.execute: the driver has no key opener, so every test
 * here runs with ZERO opener calls by construction. Fixtures are the existing whole-run fixtures plus
 * FrbRunFixtures; the wording of the existing fixtures (arm names, route names) is reused as is.
 * D = S_r disjoint-union Z_r: receipts, bundle reserve parts and verdicts use D; provenance reserves,
 * locks, anchors, ledgers, opens, R28 and audits use S_r. Z_r requires a sealed CLASS_B_PRIMARY;
 * a zero-pair primary refuses every reserve declaration.
 */
class FrbRunOperatorLogicTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T00:00:00Z"), ZoneOffset.UTC);
    private static final String MODE = "mode";
    private static final String FAIL = " FAIL";
    private static final String STEP = "STEP ";
    private static final String RESULT_FAIL = "RESULT FAIL";
    private static final String RESULT_PASS = "RESULT PASS";
    private static final String ZEROS = "0".repeat(64);
    private static final String FREEZE_SENTINEL = "SENTINEL_FREEZE_TEXT";
    private static final String INSTRUMENT_SENTINEL = "SENTINEL_INSTRUMENT_BYTES";
    private static final List<String> RUN_STEPS = List.of("manifest", "freeze-guard", "inventory",
            "instruments", "compatibility-reports", "budget", "export-set", "locks", "blind-findings",
            "reserve-receipts", "owner-dispositions", "anchors", "ledgers", "cost-report",
            "open-plan", "outputs-absent", "shape", "audits", "verify-summary", "assemble", "provenance",
            "cross-check", "freeze-unchanged-before", "frb", "outcome-bound", "freeze-unchanged-after");
    @TempDir Path temp;

    record Result(int code, String text) {
        List<String> lines() { return Arrays.asList(text.split("\n")); }
        boolean has(String line) { return lines().contains(line); }
    }

    /** One owner session: the manifest chain, the properties, the environment. */
    final class Rig {
        final FrbRunFixtures.Whole whole;
        final Path owner;
        FrbRunManifest.Manifest manifest;
        Path manifestFile;
        final Map<String, String> properties = new HashMap<>();
        FrbRunOperator.Environment env;

        Rig() throws Exception {
            whole = FrbRunFixtures.whole(temp);
            owner = Files.createDirectories(temp.toRealPath().resolve("owner"));
            env = new FrbRunOperator.Environment(whole.built().run.repoRoot(), CLOCK, true,
                    (freeze, repo, arm, pinned, manifests, workflows) -> { }, FrbOperator::run);
            manifestFile = owner.resolve("manifest.json");
            manifest = FrbRunFixtures.manifest(whole, null, null);
            publish();
            assertThat(go("heads").code()).isZero();
            manifest = FrbRunFixtures.with(manifest, "notedHeadsSha256", FreezeRecord.sha256(manifest.notedHeads()));
            publish();
            assertThat(go("cost-report").code()).isZero();
            manifest = FrbRunFixtures.with(manifest, "costReportSha256", FreezeRecord.sha256(manifest.costReport()));
            publish();
        }

        void publish() throws IOException {
            FrbRunFixtures.write(manifestFile, manifest);
            properties.put("manifest", manifestFile.toString());
            properties.put("manifestSha256", FreezeRecord.sha256(manifestFile));
        }

        void rewrite(UnaryOperator<FrbRunManifest.Manifest> change) throws IOException {
            manifest = change.apply(manifest);
            publish();
        }

        Result go(String mode) {
            properties.put(MODE, mode);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            int code = FrbRunOperator.execute(properties, new PrintStream(bytes, true, StandardCharsets.UTF_8), env);
            return new Result(code, bytes.toString(StandardCharsets.UTF_8));
        }

        Map<String, String> snapshot() throws IOException {
            Map<String, String> files = new TreeMap<>();
            try (Stream<Path> walk = Files.walk(temp)) {
                for (Path path : walk.toList())
                    files.put(temp.relativize(path).toString(),
                            Files.isDirectory(path) ? "DIR" : FreezeRecord.sha256(path));
            }
            return files;
        }
    }

    // ---------------------------------------------------------------- the whole run, end to end

    private static Path instrument(Rig rig, int index) {
        if (index < FreezeInstruments.CLASS_B.size())
            return rig.env.repoRoot().resolve("backend/src/test/resources/benchmark")
                    .resolve(FreezeInstruments.CLASS_B.get(index));
        return rig.manifest.classAInstrumentsDir().resolve(index == 3 ? FreezeInstruments.P : FreezeInstruments.S);
    }

    private static void changeFreeze(Rig rig, int index, boolean remove) throws Exception {
        Path file = rig.manifest.freeze();
        ObjectNode json = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(file));
        ObjectNode listed = (ObjectNode) json.get("manifests");
        String path = instrument(rig, index).toString();
        if (remove) listed.remove(path);
        else listed.put(path, ZEROS);
        ((ObjectNode) json.get("prompts")).put(FREEZE_SENTINEL, ZEROS);
        Files.write(file, IntegritySupport.JSON.writeValueAsBytes(json));
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
    }

    private static void assertInstrumentFailure(Rig rig, String mode) {
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        PrintStream previous = System.err;
        Result result;
        try {
            System.setErr(new PrintStream(stderr, true, StandardCharsets.UTF_8));
            result = rig.go(mode);
        } finally {
            System.setErr(previous);
        }
        assertThat(result.code()).isEqualTo(1);
        assertThat(result.lines()).containsExactly("STEP manifest PASS", "STEP freeze-guard PASS",
                "STEP inventory PASS", "STEP instruments FAIL InvalidFrbRun "
                        + FrbRunOperator.Reason.INSTRUMENTS.text(), RESULT_FAIL);
        assertThat(result.text()).doesNotContain(FREEZE_SENTINEL, INSTRUMENT_SENTINEL,
                rig.manifest.classAInstrumentsDir().toString(), rig.env.repoRoot().toString());
        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .doesNotContain(FREEZE_SENTINEL, INSTRUMENT_SENTINEL);
        assertThat(rig.manifest.report()).doesNotExist();
        assertThat(rig.manifest.auditDirectory()).doesNotExist();
    }

    /** Kills five mutants that omit one required role from the binding check. */
    @ParameterizedTest @ValueSource(ints = {0, 1, 2, 3, 4})
    void eachOmittedInstrumentRefusesCheckBeforeLaterSteps(int index) throws Exception {
        Rig rig = new Rig();
        changeFreeze(rig, index, true);
        assertInstrumentFailure(rig, "check");
    }

    /** Kills five mutants that accept one listed but incorrect digest. */
    @ParameterizedTest @ValueSource(ints = {0, 1, 2, 3, 4})
    void eachWrongInstrumentDigestRefusesRunBeforeLaterSteps(int index) throws Exception {
        Rig rig = new Rig();
        changeFreeze(rig, index, false);
        assertInstrumentFailure(rig, "run");
    }

    /** Kills a missing-sidecar bypass and a mismatching-sidecar bypass. */
    @ParameterizedTest @ValueSource(booleans = {true, false})
    void classBSidecarMustExistAndMatch(boolean missing) throws Exception {
        Rig rig = new Rig();
        Path sidecar = instrument(rig, 0).resolveSibling(FreezeInstruments.CLASS_B.getFirst() + ".sha256");
        if (missing) Files.delete(sidecar);
        else Files.writeString(sidecar, ZEROS);
        assertInstrumentFailure(rig, "check");
    }

    /** Kills the mutant that trusts the freeze entry without the injected class-A owner pin. */
    @Test void classABytesMustMatchThePinEvenWhenTheFreezeListsTheirNewDigest() throws Exception {
        Rig rig = new Rig();
        Path file = instrument(rig, 3);
        Files.writeString(file, "changed synthetic class A\n");
        Path freeze = rig.manifest.freeze();
        ObjectNode json = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(freeze));
        ((ObjectNode) json.get("manifests")).put(file.toString(), FreezeRecord.sha256(file));
        Files.write(freeze, IntegritySupport.JSON.writeValueAsBytes(json));
        Files.writeString(IntegritySupport.detached(freeze), FreezeRecord.sha256(freeze));
        assertInstrumentFailure(rig, "run");
    }

    /** Kills the mutant that moves the instrument check ahead of inventory. */
    @Test void inventoryFailureWinsWhenTheFreezeAlsoOmitsAnInstrument() throws Exception {
        Rig rig = new Rig();
        changeFreeze(rig, 0, true);
        rig.manifest = FrbRunFixtures.with(rig.manifest, "inventorySha256", ZEROS);
        rig.publish();
        Result result = rig.go("check");
        assertThat(result.code()).isEqualTo(1);
        assertThat(result.lines()).contains("STEP manifest PASS", "STEP freeze-guard PASS")
                .anyMatch(line -> line.startsWith("STEP inventory FAIL"))
                .noneMatch(line -> line.startsWith("STEP instruments "));
    }

    @Test void wholeRunCompletesThroughTheOperatorWithZeroOpenerCalls() throws Exception {
        Rig rig = new Rig();
        Map<String, String> before = rig.snapshot();
        Result check = rig.go("check");
        assertThat(check.code()).isZero();
        assertThat(check.has("shape whole-run opens=0")).isTrue();
        assertThat(rig.snapshot()).as("check writes nothing").isEqualTo(before);

        Result run = rig.go("run");

        assertThat(run.code()).isZero();
        List<String> steps = run.lines().stream().filter(line -> line.startsWith(STEP))
                .map(line -> line.substring(STEP.length())).toList();
        assertThat(steps).containsExactlyElementsOf(RUN_STEPS.stream().map(name -> name + " PASS").toList());
        assertThat(run.has(RESULT_PASS)).isTrue();
        assertThat(run.text())
                .contains("route CRITIQUE classification=RETURN_TO_OWNER blocks=true")
                .contains("route INTERACTIVE_QUIZ classification=RETURN_TO_OWNER blocks=true")
                .contains("decision CRITIQUE eligible=false")
                .contains("decision INTERACTIVE_QUIZ eligible=false")
                .contains("advice for the owner's attended decision, never a switch");
        assertThat(rig.manifest.report()).exists();
        assertThat(rig.manifest.auditDirectory().resolve(EvaluationAudits.SUMMARY_FILE)).exists();
        Map<String, String> after = rig.snapshot();
        List<String> created = after.keySet().stream().filter(name -> !before.containsKey(name)).toList();
        assertThat(created).allMatch(name -> name.endsWith("whole-run-report.json") || name.contains("audits")
                || name.contains("report") || name.endsWith(".sha256"));
        before.forEach((name, digest) -> assertThat(after.get(name)).as(name).isEqualTo(digest));
        assertThat(created).noneMatch(name -> name.contains("access") || name.contains("key"));
    }

    @Test void aFailClassificationIsPrintedWhenEveryStepCompleted() throws Exception {
        Rig rig = new Rig();

        Result run = rig.go("run");

        assertThat(run.code()).isZero();
        assertThat(run.text()).contains("causes=[").contains("T1");
        assertThat(run.lines()).noneMatch(line -> line.endsWith(FAIL));
    }

    @Test void aSecondRunIsRefusedByTheOutputAbsenceRuleAndChangesNothing() throws Exception {
        Rig rig = new Rig();
        assertThat(rig.go("run").code()).isZero();
        Map<String, String> before = rig.snapshot();

        Result second = rig.go("run");

        assertThat(second.code()).isEqualTo(1);
        assertThat(second.has(STEP + "outputs-absent FAIL InvalidFrbRun " + FrbRunOperator.Reason.OUTPUT_EXISTS.text()))
                .isTrue();
        assertThat(second.has(RESULT_FAIL)).isTrue();
        assertThat(second.text()).doesNotContain("STEP audits");
        assertThat(rig.snapshot()).isEqualTo(before);
    }

    @Test void theCompletedRunPrintsNoPathAndNoFreeText() throws Exception {
        Rig rig = new Rig();

        Result run = rig.go("run");

        assertNoPaths(run.text());
        assertThat(run.text()).doesNotContain("Exception");
    }

    private void assertNoPaths(String text) throws IOException {
        assertThat(text).doesNotContain(temp.toString()).doesNotContain(temp.toRealPath().toString())
                .doesNotContain("/var/").doesNotContain("/private/").doesNotContain("/Users/");
    }

    // ---------------------------------------------------------------- the safety table

    /** Each case breaks one precondition; the run must stop at the named step with nothing written or changed. */
    enum Safety {
        BAD_MANIFEST_DIGEST("manifest", rig -> rig.properties.put("manifestSha256", ZEROS)),
        RELATIVE_MANIFEST_PATH("manifest", rig -> rig.properties.put("manifest", "manifest.json")),
        MISSING_MANIFEST_PROPERTY("manifest", rig -> rig.properties.remove("manifest")),
        FREEZE_GUARD_REFUSES("freeze-guard", rig -> rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(),
                CLOCK, true, (freeze, repo, arm, pinned, manifests, workflows) -> {
                    throw new IllegalStateException(rig.owner.toString());
                }, FrbOperator::run)),
        WRONG_INVENTORY_DIGEST("inventory", rig -> rig.rewrite(m -> with(m, "inventorySha256", "b".repeat(64)))),
        NO_COMPATIBILITY_DIRECTORY("compatibility-reports", FrbRunOperator.Reason.COMPATIBILITY_DIRECTORY,
                rig -> rig.rewrite(m -> with(m, "compatibilityReports", rig.owner.resolve("no-such-directory")))),
        WRONG_BUDGET_DIGEST("budget", rig -> rig.rewrite(m -> with(m, "budgetManifestSha256", "c".repeat(64)))),
        MISSING_DECLARATION("export-set", FrbRunOperator.Reason.EXPORT_SET, rig -> rig.rewrite(m -> with(m, "zeroPairs",
                m.zeroPairs().subList(1, m.zeroPairs().size())))),
        DECLARATION_DIGEST("export-set", FrbRunOperator.Reason.DECLARATION, rig -> rig.rewrite(m -> {
            List<FrbRunManifest.ZeroPair> list = new ArrayList<>(m.zeroPairs());
            list.set(0, with(list.get(0), "expectedExclusionsSha256", "d".repeat(64)));
            return with(m, "zeroPairs", list);
        })),
        DECLARATION_OUTSIDE_INVENTORY("export-set", FrbRunOperator.Reason.EXPORT_SET, rig -> rig.rewrite(m -> {
            List<FrbRunManifest.ZeroPair> list = new ArrayList<>(m.zeroPairs());
            list.add(with(list.get(0), "exportId", "ZZZ_NOT_IN_INVENTORY"));
            return with(m, "zeroPairs", list);
        })),
        RESERVE_ID_DECLARED_ZERO_PAIR("export-set", FrbRunOperator.Reason.EXPORT_SET, rig -> rig.rewrite(m -> {
            List<FrbRunManifest.ZeroPair> list = new ArrayList<>(m.zeroPairs());
            list.add(with(list.get(0), "exportId", FrbRunFixtures.RESERVE_ID));
            return with(with(m, "zeroPairs", list), "reserves", Map.of("STUDY_TIP",
                    new FrbRunManifest.ReserveArms(m.baselineMini(), m.candidate())));
        })),
        NOTED_HEADS_DIGEST("ledgers", FrbRunOperator.Reason.HEADS_FILE, rig -> rig.rewrite(m -> with(m, "notedHeadsSha256", "e".repeat(64)))),
        NOTED_HEADS_DIFFER("ledgers", FrbRunOperator.Reason.HEADS_DIFFER, rig -> {
            String text = "{\"schema\":1,\"heads\":{\"" + "f".repeat(64)
                    + "\":{\"safety\":{\"seq\":0,\"sha256\":\"" + ZEROS + "\"},\"disputes\":{\"seq\":0,\"sha256\":\""
                    + ZEROS + "\"},\"reviews\":{\"seq\":0,\"sha256\":\"" + ZEROS + "\"}}}}";
            Files.writeString(rig.manifest.notedHeads(), text);
            String digest = FreezeRecord.sha256(rig.manifest.notedHeads());
            rig.rewrite(m -> with(m, "notedHeadsSha256", digest));
        }),
        COST_REPORT_DIGEST("cost-report", FrbRunOperator.Reason.COST_REPORT, rig -> rig.rewrite(m -> with(m, "costReportSha256", "a".repeat(64)))),
        COST_REPORT_TAMPERED("cost-report", FrbRunOperator.Reason.COST_REPORT, rig -> Files.writeString(rig.manifest.costReport(), "tampered",
                java.nio.file.StandardOpenOption.APPEND)),
        COST_REPORT_REPLACED_AND_RECORDED("cost-report", FrbRunOperator.Reason.COST_REPORT, rig -> {
            Files.writeString(rig.manifest.costReport(), "replaced");
            String digest = FreezeRecord.sha256(rig.manifest.costReport());
            rig.rewrite(m -> with(m, "costReportSha256", digest));
        }),
        DECLARATION_WITH_ARM_FILE_BESIDE("export-set", FrbRunOperator.Reason.DECLARATION,
                rig -> Files.writeString(armBeside(rig), "x")),
        DECLARATION_WITH_SIDECAR_BESIDE("export-set", FrbRunOperator.Reason.DECLARATION,
                rig -> Files.writeString(PlacementSidecar.beside(armBeside(rig)), "x")),
        REPORT_EXISTS("outputs-absent", FrbRunOperator.Reason.OUTPUT_EXISTS, rig -> Files.writeString(rig.manifest.report(), "x")),
        AUDIT_DIRECTORY_EXISTS("outputs-absent", FrbRunOperator.Reason.OUTPUT_EXISTS, rig -> Files.createDirectory(rig.manifest.auditDirectory()));

        interface Break { void apply(Rig rig) throws Exception; }
        final String step;
        final FrbRunOperator.Reason reason;
        final Break change;
        Safety(String step, Break change) { this(step, null, change); }
        Safety(String step, FrbRunOperator.Reason reason, Break change) {
            this.step = step;
            this.reason = reason;
            this.change = change;
        }
    }

    private static Path armBeside(Rig rig) {
        Path file = rig.manifest.zeroPairs().get(0).exclusionsFile();
        String name = file.getFileName().toString();
        return file.resolveSibling(name.substring(0, name.length() - ".exclusions.jsonl".length()));
    }

    @SuppressWarnings("unchecked")
    private static <T extends Record> T with(T record, String name, Object value) {
        try {
            return FrbRunFixtures.with(record, name, value);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    @ParameterizedTest @EnumSource(Safety.class)
    void aFailedPreconditionStopsAtItsStepAndLeavesNothingWrittenOrChanged(Safety safety) throws Exception {
        Rig rig = new Rig();
        safety.change.apply(rig);
        Map<String, String> before = rig.snapshot();

        Result run = rig.go("run");

        assertThat(run.code()).isEqualTo(1);
        List<String> lines = run.lines();
        assertThat(lines).anyMatch(line -> line.startsWith(STEP + safety.step + FAIL));
        if (safety.reason != null)
            assertThat(lines).contains(STEP + safety.step + FAIL + " InvalidFrbRun " + safety.reason.text());
        assertThat(lines.get(lines.size() - 1)).isEqualTo(RESULT_FAIL);
        int failed = RUN_STEPS.indexOf(safety.step);
        assertThat(lines).noneMatch(line -> RUN_STEPS.subList(failed + 1, RUN_STEPS.size()).stream()
                .anyMatch(later -> line.startsWith(STEP + later + " ")));
        assertThat(rig.snapshot()).as("nothing written or changed").isEqualTo(before);
        assertThat(rig.manifest.report().toFile().exists() && safety != Safety.REPORT_EXISTS).isFalse();
        assertNoPaths(run.text());
        assertFixedFailureText(run);
    }

    private static void assertFixedFailureText(Result run) {
        Set<String> fixed = new java.util.HashSet<>();
        for (FrbRunOperator.Reason reason : FrbRunOperator.Reason.values()) fixed.add(reason.text());
        for (String line : run.lines()) {
            int cut = line.indexOf(FAIL + " ");
            if (!line.startsWith(STEP) || cut < 0) continue;
            String rest = line.substring(cut + FAIL.length() + 1);
            int space = rest.indexOf(' ');
            if (space < 0) continue;
            String name = rest.substring(0, space);
            String text = rest.substring(space + 1);
            assertThat(name).isIn("InvalidFrbRun", "InvalidFrbRunManifest", "OutcomeFailure");
            if (!"OutcomeFailure".equals(name) && !"InvalidFrbRunManifest".equals(name)) assertThat(fixed).contains(text);
        }
    }

    @Test void unknownModeAndMissingModeAreRefusedBeforeAnyStep() throws Exception {
        Rig rig = new Rig();
        Map<String, String> before = rig.snapshot();

        Result unknown = rig.go("open");
        rig.properties.remove(MODE);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int code = FrbRunOperator.execute(rig.properties, new PrintStream(bytes, true, StandardCharsets.UTF_8), rig.env);

        assertThat(unknown.code()).isEqualTo(1);
        assertThat(unknown.text()).contains(FrbRunOperator.Reason.UNKNOWN_MODE.text()).doesNotContain(STEP + "manifest");
        assertThat(code).isEqualTo(1);
        assertThat(rig.snapshot()).isEqualTo(before);
    }

    // ---------------------------------------------------------------- heads and cost-report modes

    @Test void headsModeRefusesAnExistingFileAndWritesNothing() throws Exception {
        Rig rig = new Rig();
        Map<String, String> before = rig.snapshot();

        Result heads = rig.go("heads");

        assertThat(heads.code()).isEqualTo(1);
        assertThat(heads.has(STEP + "ledgers FAIL InvalidFrbRun " + FrbRunOperator.Reason.OUTPUT_EXISTS.text())).isTrue();
        assertThat(rig.snapshot()).isEqualTo(before);
    }

    @Test void costReportModeRefusesAnExistingFileAndWritesNothing() throws Exception {
        Rig rig = new Rig();
        Map<String, String> before = rig.snapshot();

        Result report = rig.go("cost-report");

        assertThat(report.code()).isEqualTo(1);
        assertThat(report.has(STEP + "cost-report FAIL InvalidFrbRun " + FrbRunOperator.Reason.OUTPUT_EXISTS.text()))
                .isTrue();
        assertThat(rig.snapshot()).isEqualTo(before);
    }

    @Test void headsAndCostReportModesPrintTheDigestOfTheFileTheyWrote() throws Exception {
        Rig rig = new Rig();
        Files.delete(rig.manifest.notedHeads());
        Files.delete(rig.manifest.costReport());

        Result heads = rig.go("heads");
        Result report = rig.go("cost-report");

        assertThat(heads.text()).contains("sha256=" + rig.manifest.notedHeadsSha256());
        assertThat(report.text()).contains("sha256=" + rig.manifest.costReportSha256());
        assertThat(FreezeRecord.sha256(rig.manifest.notedHeads())).isEqualTo(rig.manifest.notedHeadsSha256());
    }

    @Test void headsFileRoundTripsAndRefusesANonCanonicalFile() {
        Map<String, FindingsLedger.ExternalHeads> none = Map.of();
        String text = FrbRunOperator.renderHeads(none);

        assertThat(FrbRunOperator.parseHeads(text.getBytes(StandardCharsets.UTF_8))).isEqualTo(none);
        assertThat(text).isEqualTo("{\"schema\":1,\"heads\":{}}");
        assertThatThrownBy(() -> FrbRunOperator.parseHeads((text + "\n").getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class);
    }

    @Test void nonCanonicalHeadsAreRefusedForEveryDeviation() {
        for (String bad : List.of("{\"schema\":2,\"heads\":{}}", "{\"heads\":{},\"schema\":1}",
                "{\"schema\":1,\"heads\":{},\"x\":1}", "{\"schema\":1,\"heads\":[]}", "{ \"schema\":1,\"heads\":{}}",
                "not json", ""))
            assertThatThrownBy(() -> FrbRunOperator.parseHeads(bad.getBytes(StandardCharsets.UTF_8)))
                    .as(bad).isInstanceOf(FrbRunOperator.InvalidFrbRun.class);
    }

    @Test void onlyPlainUpperCaseWordsOfOtherClassesAreEverPrinted() {
        assertThat(FrbRunOperator.printable(List.of("T1", "COST_REVIEW_UNDETERMINED:TEACHER_QUIZ",
                "a free text with /private/var/x", "lower", "")))
                .containsExactlyInAnyOrder("T1", "COST_REVIEW_UNDETERMINED:TEACHER_QUIZ", "UNPRINTABLE",
                        "UNPRINTABLE", "UNPRINTABLE");
    }

    // ---------------------------------------------------------------- the seams

    @Test void theSourcesHandedToTheOperatorCarryTheManifestFactsUnchanged() throws Exception {
        Rig rig = new Rig();
        List<FrbOperator.Sources> seen = new ArrayList<>();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(), sources -> {
            seen.add(sources);
            return FrbOperator.run(sources);
        });

        assertThat(rig.go("run").code()).isZero();

        FrbOperator.Sources sources = seen.get(0);
        assertThat(sources.costApproval()).isEqualTo(new ProductionSwitchEligibility.CostApprovalInput(
                rig.manifest.costReport(), rig.manifest.costReportSha256()));
        assertThat(sources.costLedgers()).isEqualTo(FrbRunOperator.costLedgers(rig.manifest));
        assertThat(sources.owner()).isEqualTo(FrbRunOperator.owner(rig.manifest));
        assertThat(sources.owner().solRecommended()).isFalse();
        assertThat(sources.run().synthetic()).isTrue();
        assertThat(sources.run().repoRoot()).isEqualTo(rig.env.repoRoot());
        assertThat(sources.run().report()).isEqualTo(rig.manifest.report());
        assertThat(sources.notedAnchorTextByAccessLog()).isEmpty();
        assertThat(sources.ledgers().notedHeadsByLockSha256()).isEqualTo(sources.freshNotedHeadsByLockSha256());
        assertThat(seen).hasSize(1);
    }

    @Test void theProductionEnvironmentIsNeverSyntheticAndUsesTheRealFreezeGuard() {
        FrbRunOperator.Environment real = FrbRunOperator.real(temp, CLOCK);

        assertThat(real.synthetic()).isFalse();
        assertThat(real.freezeCheck()).isSameAs(FrbRunOperator.REAL_FREEZE_CHECK);
        assertThat(real.repoRoot()).isEqualTo(temp);
    }

    @Test void aFreezeChangedAfterTheOperatorRanIsCaughtByTheFinalCheck() throws Exception {
        Rig rig = new Rig();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(), sources -> {
            FrbOperator.Outcome outcome = FrbOperator.run(sources);
            try {
                Files.writeString(rig.manifest.freeze(), " ", java.nio.file.StandardOpenOption.APPEND);
            } catch (IOException exception) {
                throw new IllegalStateException(exception);
            }
            return outcome;
        });

        Result run = rig.go("run");

        assertThat(run.code()).isEqualTo(1);
        assertThat(run.lines()).anyMatch(line -> line.startsWith(STEP + "freeze-unchanged-after FAIL"));
        assertThat(run.text()).doesNotContain("route ");
    }

    @Test void aCompletedOperatorRunThatFailedAStepIsAFailureAndPrintsNoClassification() throws Exception {
        Rig rig = new Rig();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(),
                sources -> new FrbOperator.Outcome(List.of(FrbOperator.Step.ANCHORS), FrbOperator.Step.ASSEMBLE,
                        "com.example.SomeFailure: " + rig.owner, null, null, null, null, null));

        Result run = rig.go("run");

        assertThat(run.code()).isEqualTo(1);
        assertThat(run.has(STEP + "frb FAIL OutcomeFailure ASSEMBLE SomeFailure")).isTrue();
        assertThat(run.text()).doesNotContain("route ").doesNotContain("decision ");
        assertNoPaths(run.text());
    }

    @Test void anOutcomeBuiltFromAnotherBundleThanTheOneAssembledIsRefused() throws Exception {
        Rig rig = new Rig();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(), sources -> {
            FrbOperator.Outcome real = FrbOperator.run(sources);
            FrbBundleAssembler.Assembled a = real.assembled();
            java.util.SortedMap<String, String> other = new TreeMap<>(a.digests());
            other.put("zzz.extra", "0".repeat(64));
            FrbBundleAssembler.Assembled changed = new FrbBundleAssembler.Assembled(a.bundle(),
                    a.expansionOutcomeByWorkflow(), a.expansionFindings(), a.classAAssemblies(), a.classB(), other,
                    a.zeroPairs());
            return new FrbOperator.Outcome(real.completedSteps(), real.failedStep(), real.failure(), changed,
                    real.built(), real.classifications(), real.decisions(), real.report());
        });

        Result run = rig.go("run");

        assertThat(run.code()).isEqualTo(1);
        assertThat(run.has(STEP + "outcome-bound FAIL InvalidFrbRun " + FrbRunOperator.Reason.OUTCOME.text())).isTrue();
        assertThat(run.text()).doesNotContain("route ");
    }

    @Test void anOperatorFailureIsAStepFailureAndPrintsOnlyTheClassName() throws Exception {
        Rig rig = new Rig();
        rig.env = new FrbRunOperator.Environment(rig.env.repoRoot(), CLOCK, true, rig.env.freezeCheck(), sources -> {
            throw new IllegalStateException(rig.owner.toString());
        });

        Result run = rig.go("run");

        assertThat(run.code()).isEqualTo(1);
        assertThat(run.has(STEP + "frb FAIL IllegalStateException")).isTrue();
        assertNoPaths(run.text());
    }

    // ---------------------------------------------------------------- the open plan (kinds, bindings, order)

    private ResultsPipeline.PrimaryExport primary(String tag) {
        return new ResultsPipeline.PrimaryExport(temp.resolve(tag + ".log"), temp.resolve(tag + ".seal"),
                temp.resolve(tag + ".lock"), temp.resolve(tag + "-findings"), null, null);
    }

    private ResultsPipeline.ReserveExport reserve(String workflow) {
        return new ResultsPipeline.ReserveExport(workflow, temp.resolve("r-" + workflow + ".log"),
                temp.resolve("r-" + workflow + ".seal"), temp.resolve("r-" + workflow + "-primary.lock"),
                temp.resolve("r-" + workflow + "-reserve.lock"), temp.resolve("r-" + workflow + "-findings"));
    }

    private Map<Path, Path> keysFor(ResultsPipeline.ProvenanceLogs logs) throws IOException {
        Map<Path, Path> keys = new HashMap<>();
        int index = 0;
        for (var export : logs.primaries()) keys.put(export.accessLog(), stand(index++));
        for (var export : logs.reserves().values()) keys.put(export.reserveKeyAccessLog(), stand(index++));
        return keys;
    }

    private Path stand(int index) throws IOException {
        Path file = temp.resolve("stand-" + index);
        Files.writeString(file, "x");
        return file;
    }

    @Test void aPrimaryWithZeroDrawnReservesOpensWithTheBareKindAndOnlyItsOwnLock() throws Exception {
        ResultsPipeline.PrimaryExport b = primary("b");
        ResultsPipeline.PrimaryExport a = primary("a");
        ResultsPipeline.ProvenanceLogs logs = new ResultsPipeline.ProvenanceLogs(List.of(b, a), Map.of(), List.of());

        FrbRunOperator.OpenPlan plan = FrbRunOperator.openPlan(logs, keysFor(logs), Instant.parse("2026-12-20T00:00:00Z"));

        assertThat(plan.openedAtUtc()).isEqualTo("2026-12-20T00:00:00Z");
        assertThat(plan.requests()).extracting(FrbRunOperator.OpenRequest::accessLog)
                .containsExactly(a.accessLog(), b.accessLog());
        for (FrbRunOperator.OpenRequest request : plan.requests()) {
            assertThat(request.kinds()).containsExactly(LockRecord.Kind.PRIMARY);
            assertThat(request.bindings()).hasSize(1);
            assertThat(request.purpose()).isEqualTo(FrbRunOperator.PURPOSE);
        }
    }

    @Test void aDrawnReserveAddsTheReserveKindAndItsLockToEveryPrimaryAndOpensItselfWithItsOwnLock() throws Exception {
        ResultsPipeline.PrimaryExport a = primary("a");
        ResultsPipeline.ReserveExport w = reserve("STUDY_TIP");
        ResultsPipeline.ProvenanceLogs logs = new ResultsPipeline.ProvenanceLogs(List.of(a), Map.of("STUDY_TIP", w),
                List.of());

        FrbRunOperator.OpenPlan plan = FrbRunOperator.openPlan(logs, keysFor(logs), Instant.parse("2026-12-20T00:00:00Z"));

        FrbRunOperator.OpenRequest primary = plan.requests().stream().filter(r -> r.accessLog().equals(a.accessLog()))
                .findFirst().orElseThrow();
        FrbRunOperator.OpenRequest reserve = plan.requests().stream()
                .filter(r -> r.accessLog().equals(w.reserveKeyAccessLog())).findFirst().orElseThrow();
        assertThat(primary.kinds()).containsExactlyInAnyOrder(LockRecord.Kind.PRIMARY, LockRecord.Kind.RESERVE);
        assertThat(primary.bindings()).containsExactly(
                new ArmKeyAccess.LockBinding(a.lockFile(), a.sealFile(), a.findingsDirectory()),
                new ArmKeyAccess.LockBinding(w.lockForPrimaryOpening(), w.sealFile(), w.findingsDirectory()));
        assertThat(reserve.kinds()).containsExactly(LockRecord.Kind.PRIMARY);
        assertThat(reserve.bindings()).containsExactly(
                new ArmKeyAccess.LockBinding(w.lockForReserveOpening(), w.sealFile(), w.findingsDirectory()));
        assertThat(reserve.seal()).isEqualTo(w.sealFile());
    }

    @Test void theOpenPlanRefusesAMissingKeyAKeyUsedTwiceAndMissingInputs() throws Exception {
        ResultsPipeline.PrimaryExport a = primary("a");
        ResultsPipeline.PrimaryExport b = primary("b");
        ResultsPipeline.ProvenanceLogs logs = new ResultsPipeline.ProvenanceLogs(List.of(a, b), Map.of(), List.of());
        Path shared = stand(0);
        Map<Path, Path> twice = Map.of(a.accessLog(), shared, b.accessLog(), shared);
        Map<Path, Path> missing = Map.of(a.accessLog(), shared);
        Map<Path, Path> notAFile = Map.of(a.accessLog(), shared, b.accessLog(), temp.resolve("absent"));
        Instant now = CLOCK.instant();

        assertThatThrownBy(() -> FrbRunOperator.openPlan(logs, twice, now)).isInstanceOf(FrbRunOperator.InvalidFrbRun.class);
        assertThatThrownBy(() -> FrbRunOperator.openPlan(logs, missing, now)).isInstanceOf(FrbRunOperator.InvalidFrbRun.class);
        assertThatThrownBy(() -> FrbRunOperator.openPlan(logs, notAFile, now)).isInstanceOf(FrbRunOperator.InvalidFrbRun.class);
        assertThatThrownBy(() -> FrbRunOperator.openPlan(logs, null, now)).isInstanceOf(FrbRunOperator.InvalidFrbRun.class);
        assertThatThrownBy(() -> FrbRunOperator.openPlan(logs, Map.of(), null)).isInstanceOf(FrbRunOperator.InvalidFrbRun.class);
    }

    // ---------------------------------------------------------------- the shape decision and the time rule

    @Test void onlyAProvenanceWithNoExportsAndAZeroPairClassBPrimaryIsAWholeRun() throws Exception {
        Rig rig = new Rig();
        ResultsPipeline.ProvenanceLogs whole = FrbRunOperator.provenance(rig.manifest);
        ResultsPipeline.ProvenanceLogs onePrimary = new ResultsPipeline.ProvenanceLogs(List.of(primary("a")),
                Map.of(), whole.zeroPairs());
        ResultsPipeline.ProvenanceLogs oneReserve = new ResultsPipeline.ProvenanceLogs(List.of(),
                Map.of("STUDY_TIP", reserve("STUDY_TIP")), whole.zeroPairs());
        ResultsPipeline.ProvenanceLogs noClassBDeclaration = new ResultsPipeline.ProvenanceLogs(List.of(), Map.of(),
                whole.zeroPairs().stream().filter(item -> !"CLASS_B_PRIMARY".equals(item.exportId())).toList());

        FrbRunOperator.requireKeyless(whole);

        for (ResultsPipeline.ProvenanceLogs keyed : List.of(onePrimary, oneReserve, noClassBDeclaration))
            assertThatThrownBy(() -> FrbRunOperator.requireKeyless(keyed))
                    .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                    .hasMessage(FrbRunOperator.Reason.KEYED_OWED.text());
    }

    @Test void aLockOrSealTimeEqualToTheRunInstantIsRefusedLikeALaterOne() {
        Instant instant = Instant.parse("2026-12-20T00:00:00Z");

        FrbRunOperator.requireStrictlyBefore(instant.minusSeconds(1), instant);
        for (Instant at : new Instant[] {instant, instant.plusSeconds(1), null})
            assertThatThrownBy(() -> FrbRunOperator.requireStrictlyBefore(at, instant))
                    .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                    .hasMessage(FrbRunOperator.Reason.TIME.text());
    }

    // ---------------------------------------------------------------- the exact-head rule

    private ObjectNode entry(String key) {
        ObjectNode node = IntegritySupport.JSON.createObjectNode();
        node.put("openedAtUtc", "2026-11-17T00:00:00Z").put("purpose", "frb-run");
        node.putArray("requiredKinds").add("PRIMARY");
        node.putArray("lockSha256s").add("a".repeat(64));
        node.put("armKeySha256", key);
        return node;
    }

    private LockAnchors.Noted noted(LockAnchors.LogHead head) {
        return new LockAnchors.Noted(List.of(new LockAnchors.Anchor(LockRecord.Kind.PRIMARY, "b".repeat(64),
                "c".repeat(64))), head);
    }

    @Test void aLogEqualToItsNotedHeadPassesAndAnyLaterEntryIsRefused() throws Exception {
        Path log = temp.resolve("access.log");
        LockAnchors.Noted empty = noted(LockAnchors.headOf(log));
        FrbRunOperator.requireExactHead(log, empty);
        ArmKeyAccess.append(log, entry("d".repeat(64)));
        LockAnchors.Noted one = noted(LockAnchors.headOf(log));
        FrbRunOperator.requireExactHead(log, one);

        ArmKeyAccess.append(log, entry("e".repeat(64)));

        assertThatThrownBy(() -> FrbRunOperator.requireExactHead(log, one))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class).hasMessage(FrbRunOperator.Reason.EXACT_HEAD.text());
        assertThatThrownBy(() -> FrbRunOperator.requireExactHead(log, empty))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class);
    }

    @Test void aNotedHeadWithTheSameCountButAnotherLastLineIsRefused() throws Exception {
        Path log = temp.resolve("access.log");
        Path other = temp.resolve("other.log");
        ArmKeyAccess.append(log, entry("d".repeat(64)));
        ArmKeyAccess.append(other, entry("f".repeat(64)));
        LockAnchors.Noted foreign = noted(LockAnchors.headOf(other));

        assertThatThrownBy(() -> FrbRunOperator.requireExactHead(log, foreign))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class);
    }

    // ---------------------------------------------------------------- export set and roles (rule d)

    private FreezeInventory.Verified inventory(Rig rig) {
        return FreezeInventory.verify(rig.manifest.inventory(), rig.manifest.inventorySha256(), rig.manifest.freeze(),
                rig.manifest.parameters(), rig.manifest.manifests(), rig.env.repoRoot());
    }

    private FrbRunManifest.Primary keyedPrimary(String role, String tag, Path lock) {
        boolean classA = FrbRunManifest.CLASS_A.equals(role);
        return new FrbRunManifest.Primary(role, temp.resolve(tag + ".log"), temp.resolve(tag + ".note"),
                temp.resolve(tag + ".key"), temp.resolve(tag + ".seal"), lock, temp.resolve(tag + "-f"),
                temp.resolve(tag + "-p"), null, null,
                classA ? new FrbRunManifest.ClassAFiles(temp, temp, temp, temp, temp) : null,
                classA ? null : new FrbRunManifest.ClassBFiles(temp, Map.of()),
                new FrbRunManifest.Stores(temp, temp, temp));
    }

    private FrbRunManifest.Manifest withoutDeclaration(FrbRunManifest.Manifest m, String id) {
        return with(m, "zeroPairs", m.zeroPairs().stream().filter(item -> !item.exportId().equals(id)).toList());
    }

    private String ofSeal(Map<String, String> byTag, Path seal) {
        String name = seal.getFileName().toString();
        return byTag.get(name.substring(0, name.length() - ".seal".length()));
    }

    private void expectExportRefusal(FrbRunManifest.Manifest m, FreezeInventory.Verified inventory,
            Map<String, String> ids, FrbRunOperator.Reason reason) {
        assertThatThrownBy(() -> FrbRunOperator.exportSet(m, inventory, seal -> ofSeal(ids, seal)))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class).hasMessage(reason.text());
    }

    @Test void theExportSetRulesRefuseEveryInconsistentRoleAndCoverage() throws Exception {
        Rig rig = new Rig();
        FreezeInventory.Verified inventory = inventory(rig);
        String classAId = rig.manifest.zeroPairs().stream().map(FrbRunManifest.ZeroPair::exportId)
                .filter(id -> id.startsWith("CLASS_A:")).findFirst().orElseThrow();
        Path bLock = temp.resolve("b.lock");
        FrbRunManifest.Verification verification = new FrbRunManifest.Verification(temp, temp.resolve("b.seal"), temp,
                Map.of(), List.of(), bLock);
        FrbRunManifest.Manifest noA = withoutDeclaration(rig.manifest, classAId);
        FrbRunManifest.Manifest keyedA = with(noA, "primaries", List.of(keyedPrimary("CLASS_A", "a", temp.resolve("a.lock"))));

        FrbRunOperator.ExportSet whole = FrbRunOperator.exportSet(rig.manifest, inventory, seal -> null);
        assertThat(whole.sealedIds()).isEmpty();
        assertThat(whole.drawn()).isEmpty();
        FrbRunOperator.ExportSet mixed = FrbRunOperator.exportSet(keyedA, inventory, seal -> classAId);
        assertThat(mixed.sealedIds()).containsExactly(classAId);

        expectExportRefusal(keyedA, inventory, Map.of(), FrbRunOperator.Reason.EXPORT_ROLE);
        expectExportRefusal(keyedA, inventory, Map.of("a", "CLASS_B_PRIMARY"), FrbRunOperator.Reason.EXPORT_ROLE);
        expectExportRefusal(keyedA, inventory, Map.of("a", classAId + "X"), FrbRunOperator.Reason.EXPORT_SET);
        expectExportRefusal(with(keyedA, "zeroPairs", rig.manifest.zeroPairs()), inventory, Map.of("a", classAId),
                FrbRunOperator.Reason.EXPORT_SET);
        expectExportRefusal(noA, inventory, Map.of(), FrbRunOperator.Reason.EXPORT_SET);

        FrbRunManifest.Manifest classBSealed = with(withoutDeclaration(noA, "CLASS_B_PRIMARY"), "primaries",
                List.of(keyedPrimary("CLASS_A", "a", temp.resolve("a.lock")),
                        keyedPrimary(FrbRunManifest.CLASS_B_PRIMARY, "b", bLock)));
        Map<String, String> ids = Map.of("a", classAId, "b", "CLASS_B_PRIMARY");
        expectExportRefusal(classBSealed, inventory, ids, FrbRunOperator.Reason.EXPORT_ROLE);
        expectExportRefusal(with(classBSealed, "verification", verification), inventory, ids,
                FrbRunOperator.Reason.RECORD_SHAPE);
        FrbRunManifest.Manifest wrongLock = with(classBSealed, "verification",
                with(verification, "primaryLock", temp.resolve("not-b.lock")));
        expectExportRefusal(wrongLock, inventory, ids, FrbRunOperator.Reason.EXPORT_ROLE);
        FrbRunManifest.Manifest classBWithRecord = with(with(rig.manifest, "verification", verification),
                "reserveRecord", temp.resolve("record.json"));
        expectExportRefusal(classBWithRecord, inventory, Map.of(), FrbRunOperator.Reason.RECORD_SHAPE);
    }

    @Test void aReserveExportMustCarryItsOwnReserveIdAndNeverSitsBesideAZeroPairClassBPrimary() throws Exception {
        Rig rig = new Rig();
        FreezeInventory.Verified inventory = inventory(rig);
        FrbRunManifest.Stores stores = new FrbRunManifest.Stores(temp, temp, temp);
        FrbRunManifest.Reserve reserve = new FrbRunManifest.Reserve("STUDY_TIP", temp.resolve("r.log"),
                temp.resolve("r.note"), temp.resolve("r.key"), temp.resolve("r.seal"), temp.resolve("r1.lock"),
                temp.resolve("r2.lock"), temp, temp, temp, Map.of(), null, null, stores, stores);
        FrbRunManifest.Manifest withReserve = with(rig.manifest, "reserveExports", List.of(reserve));

        expectExportRefusal(withReserve, inventory, Map.of("r", "CLASS_B_RESERVE:ASK_COMPANION"),
                FrbRunOperator.Reason.EXPORT_ROLE);
        expectExportRefusal(withReserve, inventory, Map.of("r", FrbRunFixtures.RESERVE_ID),
                FrbRunOperator.Reason.RECORD_SHAPE);
        expectExportRefusal(withReserve, inventory, Map.of(), FrbRunOperator.Reason.EXPORT_ROLE);
    }

    @Test void aClassAPrimaryOnTheClassBLockAndAClassBPrimaryOnTheWrongLockAreRefused() throws Exception {
        Rig rig = new Rig();
        FreezeInventory.Verified inventory = inventory(rig);
        String classAId = rig.manifest.zeroPairs().stream().map(FrbRunManifest.ZeroPair::exportId)
                .filter(id -> id.startsWith("CLASS_A:")).findFirst().orElseThrow();
        Path bLock = temp.resolve("b.lock");
        FrbRunManifest.Verification verification = new FrbRunManifest.Verification(temp, temp.resolve("b.seal"), temp,
                Map.of(), List.of(), bLock);
        FrbRunManifest.Manifest base = with(withoutDeclaration(withoutDeclaration(rig.manifest, classAId),
                "CLASS_B_PRIMARY"), "verification", verification);
        FrbRunManifest.Manifest sharedLock = with(with(base, "reserveRecord", temp.resolve("record.json")),
                "primaries", List.of(keyedPrimary("CLASS_A", "a", bLock)));

        expectExportRefusal(sharedLock, inventory, Map.of("a", classAId), FrbRunOperator.Reason.EXPORT_ROLE);
    }

    // ---------------------------------------------------------------- the cross-check (rule g), both directions

    private FrbRunOperator.AuditFacts audit() {
        return new FrbRunOperator.AuditFacts(List.of("CLASS_A:X-LUNA", "CLASS_B_PRIMARY"),
                Map.of("CLASS_A:X-LUNA", "1".repeat(64), "CLASS_B_PRIMARY", "2".repeat(64)),
                Map.of("CLASS_A:Y-LUNA", "3".repeat(64)), "4".repeat(64), List.of("STUDY_TIP"), "5".repeat(64),
                "6".repeat(64), "7".repeat(64), Map.of("r1", "8".repeat(64)));
    }

    private FrbRunOperator.ProvenanceFacts provenance() {
        List<String> roles = FrbRunManifest.ROLES;
        Map<String, String> manifests = new TreeMap<>();
        roles.forEach(role -> manifests.put(role, "8".repeat(64)));
        return new FrbRunOperator.ProvenanceFacts(
                Map.of("CLASS_A:X-LUNA", "1".repeat(64), "CLASS_B_PRIMARY", "2".repeat(64)),
                Set.of("CLASS_A:Y-LUNA"), Map.of("CLASS_A:Y-LUNA", "3".repeat(64)), "4".repeat(64), false, false, false,
                List.of("STUDY_TIP"), Set.of("STUDY_TIP"), Set.of("STUDY_TIP"), "5".repeat(64), "5".repeat(64),
                "7".repeat(64), "6".repeat(64), "6".repeat(64), manifests);
    }

    private FrbRunOperator.AuditFacts auditWithRoles() {
        Map<String, String> manifests = new TreeMap<>();
        FrbRunManifest.ROLES.forEach(role -> manifests.put(role, "8".repeat(64)));
        return with(audit(), "manifestSha256s", manifests);
    }

    private void expect(FrbRunOperator.AuditFacts a, FrbRunOperator.ProvenanceFacts p, FrbRunOperator.Reason reason) {
        assertThatThrownBy(() -> FrbRunOperator.crossCheck(a, p)).isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(reason.text());
    }

    @Test void theCrossCheckAcceptsMatchingFactsAndRefusesEveryDifferenceInBothDirections() {
        FrbRunOperator.AuditFacts a = auditWithRoles();
        FrbRunOperator.ProvenanceFacts p = provenance();
        FrbRunOperator.crossCheck(a, p);

        Map<String, String> morePSeals = new TreeMap<>(p.sealSha256ById());
        morePSeals.put("CLASS_A:Z-LUNA", "9".repeat(64));
        expect(a, with(p, "sealSha256ById", morePSeals), FrbRunOperator.Reason.CROSS_PROVENANCE_EXTRA);
        Map<String, String> fewerPSeals = new TreeMap<>(p.sealSha256ById());
        fewerPSeals.remove("CLASS_B_PRIMARY");
        expect(a, with(p, "sealSha256ById", fewerPSeals), FrbRunOperator.Reason.CROSS_SUMMARY_EXTRA);
        Map<String, String> otherSeal = new TreeMap<>(p.sealSha256ById());
        otherSeal.put("CLASS_B_PRIMARY", "9".repeat(64));
        expect(a, with(p, "sealSha256ById", otherSeal), FrbRunOperator.Reason.CROSS_SEAL);
        expect(a, with(p, "zeroPairIds", Set.of("CLASS_A:Y-LUNA", "CLASS_A:W-LUNA")),
                FrbRunOperator.Reason.CROSS_ZERO_PAIR_EXTRA);
        expect(with(a, "zeroPair", Map.of("CLASS_A:Y-LUNA", "3".repeat(64), "CLASS_A:V-LUNA", "3".repeat(64))), p,
                FrbRunOperator.Reason.CROSS_ZERO_PAIR_SUMMARY);
        expect(a, with(p, "zeroPairHashes", Map.of("CLASS_A:Y-LUNA", "9".repeat(64))),
                FrbRunOperator.Reason.CROSS_ZERO_PAIR_DIGEST);
        expect(a, with(p, "recordHashOrNull", "9".repeat(64)), FrbRunOperator.Reason.CROSS_RECORD_DIGEST);
        expect(a, with(p, "drawnFromDecisions", List.of()), FrbRunOperator.Reason.CROSS_DRAWN);
        expect(a, with(p, "provenanceReserveWorkflows", Set.of()), FrbRunOperator.Reason.CROSS_DRAWN);
        expect(a, with(p, "runReserveWorkflows", Set.of()), FrbRunOperator.Reason.CROSS_DRAWN);
        expect(a, with(p, "runFreezeSha256", "9".repeat(64)), FrbRunOperator.Reason.CROSS_FREEZE);
        expect(a, with(p, "inventoryFreezeSha256", "9".repeat(64)), FrbRunOperator.Reason.CROSS_FREEZE);
        expect(a, with(p, "parametersSha256", "9".repeat(64)), FrbRunOperator.Reason.CROSS_PARAMETERS);
        expect(a, with(p, "recordedInventorySha256", "9".repeat(64)), FrbRunOperator.Reason.CROSS_INVENTORY);
        expect(a, with(p, "verifiedInventorySha256", "9".repeat(64)), FrbRunOperator.Reason.CROSS_INVENTORY);
        Map<String, String> otherRole = new TreeMap<>(p.manifestSha256s());
        otherRole.put(FrbRunManifest.ROLES.get(0), "9".repeat(64));
        expect(a, with(p, "manifestSha256s", otherRole), FrbRunOperator.Reason.CROSS_MANIFESTS);
        Map<String, String> sixRoles = new TreeMap<>(p.manifestSha256s());
        sixRoles.put("extra", "8".repeat(64));
        expect(with(a, "manifestSha256s", sixRoles), with(p, "manifestSha256s", sixRoles),
                FrbRunOperator.Reason.CROSS_MANIFESTS);
    }

    @Test void theNoRecordMarkerIsAcceptedOnlyForAZeroPairClassBPrimaryWithNothingBesideIt() {
        FrbRunOperator.AuditFacts none = with(auditWithRoles(), "recordSha256", EvaluationAudits.NO_RECORD);
        FrbRunOperator.ProvenanceFacts base = with(with(provenance(), "recordHashOrNull", null), "recordNull", true);
        FrbRunOperator.ProvenanceFacts zeroB = with(with(with(base, "reserveRecordFileNull", true), "verificationNull",
                true), "zeroPairIds", Set.of("CLASS_A:Y-LUNA", "CLASS_B_PRIMARY"));
        Map<String, String> hashes = new TreeMap<>(zeroB.zeroPairHashes());
        hashes.put("CLASS_B_PRIMARY", "3".repeat(64));
        FrbRunOperator.ProvenanceFacts ok = with(with(with(zeroB, "zeroPairHashes", hashes), "drawnFromDecisions", List.of()),
                "provenanceReserveWorkflows", Set.of());
        ok = with(ok, "runReserveWorkflows", Set.of());
        Map<String, String> zeroA = new TreeMap<>(hashes);
        FrbRunOperator.AuditFacts a = with(with(none, "zeroPair", zeroA), "drawn", List.of());
        FrbRunOperator.crossCheck(a, ok);

        expect(a, with(ok, "recordHashOrNull", "4".repeat(64)), FrbRunOperator.Reason.CROSS_RECORD_BESIDE);
        expect(a, with(ok, "recordNull", false), FrbRunOperator.Reason.CROSS_RECORD_BESIDE);
        expect(a, with(ok, "reserveRecordFileNull", false), FrbRunOperator.Reason.CROSS_RECORD_BESIDE);
        expect(a, with(ok, "verificationNull", false), FrbRunOperator.Reason.CROSS_RECORD_BESIDE);
        Map<String, String> noClassB = new TreeMap<>(hashes);
        noClassB.remove("CLASS_B_PRIMARY");
        expect(with(a, "zeroPair", noClassB), with(with(ok, "zeroPairIds", Set.of("CLASS_A:Y-LUNA")),
                "zeroPairHashes", noClassB), FrbRunOperator.Reason.CROSS_NO_RECORD);
        expect(with(a, "recordSha256", "4".repeat(64)), ok, FrbRunOperator.Reason.CROSS_RECORD_DIGEST);
    }

    @Test void theCrossCheckOfTheRealWholeRunReadsTheSameFactsFromBothSides() throws Exception {
        Rig rig = new Rig();

        assertThat(rig.go("run").code()).isZero();

        EvaluationAudits.Verified verified = EvaluationAudits.verifySummary(
                rig.manifest.auditDirectory().resolve(EvaluationAudits.SUMMARY_FILE),
                FreezeRecord.sha256(rig.manifest.auditDirectory().resolve(EvaluationAudits.SUMMARY_FILE)),
                inventory(rig), Set.of(), FrbRunOperator.declarations(rig.manifest), null, rig.manifest.freeze(),
                rig.manifest.manifests(), Map.of(), rig.env.repoRoot());
        FrbRunOperator.AuditFacts facts = FrbRunOperator.auditFacts(verified);
        assertThat(facts.sealedIds()).isEmpty();
        assertThat(facts.zeroPair().keySet()).containsExactlyInAnyOrderElementsOf(
                rig.manifest.zeroPairs().stream().map(FrbRunManifest.ZeroPair::exportId).toList());
        assertThat(facts.recordSha256()).isEqualTo(EvaluationAudits.NO_RECORD);
        assertThat(facts.inventorySha256()).isEqualTo(rig.manifest.inventorySha256());
    }
}
