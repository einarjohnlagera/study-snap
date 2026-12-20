package com.studysnap.backend.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The canonical run manifest: strict codec, path rules, role rules and the source table. */
class FrbRunManifestTest {
    private static final String ZEROS = "0".repeat(64);
    @TempDir Path temp;
    FrbRunFixtures.Whole whole;
    FrbRunManifest.Manifest manifest;
    Path repo;

    @BeforeEach void setUp() throws Exception {
        whole = FrbRunFixtures.whole(temp);
        manifest = FrbRunFixtures.manifest(whole, "a".repeat(64), "b".repeat(64));
        repo = whole.built().run.repoRoot();
    }

    private static <T extends Record> T with(T record, String name, Object value) {
        try {
            return FrbRunFixtures.with(record, name, value);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void refusedByValidate(FrbRunManifest.Manifest changed) {
        assertThatThrownBy(() -> FrbRunManifest.validate(changed, repo))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class);
    }

    private void refusedByParse(String text) {
        assertThatThrownBy(() -> FrbRunManifest.parse(text.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class);
    }

    // ---------------------------------------------------------------- codec

    @Test void theCanonicalTextRoundTripsAndValidates() {
        String text = FrbRunManifest.render(manifest);

        FrbRunManifest.Manifest parsed = FrbRunManifest.parse(text.getBytes(StandardCharsets.UTF_8));

        assertThat(parsed).isEqualTo(manifest);
        assertThat(FrbRunManifest.render(parsed)).isEqualTo(text);
        assertThat(text).doesNotContain("\n").startsWith("{\"schema\":2,\"freeze\":");
        FrbRunManifest.validate(parsed, repo);
    }

    @Test void onlyTheCanonicalTextIsAccepted() {
        String text = FrbRunManifest.render(manifest);

        refusedByParse(text + "\n");
        refusedByParse(text.replace("{\"schema\":2,", "{ \"schema\":2,"));
        refusedByParse(text.replace("{\"schema\":2,", "{\"schema\":2,\"extra\":1,"));
        refusedByParse(text.replace("\"schema\":2,", ""));
        refusedByParse(text.replace("\"schema\":2", "\"schema\":\"2\""));
        refusedByParse(text.replace("\"schema\":2", "\"schema\":2.0"));
        refusedByParse(text.replaceFirst("\"freeze\":\"[^\"]*\"", "\"freeze\":null"));
        refusedByParse(text.replaceFirst("\"inventorySha256\":", "\"schema\":2,\"inventorySha256\":"));
        refusedByParse("");
        refusedByParse("[]");
        refusedByParse("{");
    }

    @Test void aMapOrListOutOfOrderIsNotCanonicalText() {
        Map<String, String> unsorted = new java.util.LinkedHashMap<>();
        unsorted.put("b", "x");
        unsorted.put("a", "y");
        FrbRunManifest.Assumptions assumptions = new FrbRunManifest.Assumptions("s", "56", "u", unsorted);
        String text = FrbRunManifest.render(with(manifest, "costAssumptions", assumptions));

        assertThat(text).contains("{\"a\":\"y\",\"b\":\"x\"}");
        refusedByParse(text.replace("{\"a\":\"y\",\"b\":\"x\"}", "{\"b\":\"x\",\"a\":\"y\"}"));
    }

    @Test void theProducerManifestsMayLeaveTheTwoDigestsNullButEveryOtherComponentIsRequired() {
        FrbRunManifest.Manifest producer = with(with(manifest, "notedHeadsSha256", null), "costReportSha256", null);

        FrbRunManifest.Manifest parsed = FrbRunManifest.parse(
                FrbRunManifest.render(producer).getBytes(StandardCharsets.UTF_8));

        assertThat(parsed.notedHeadsSha256()).isNull();
        assertThat(parsed.costReportSha256()).isNull();
        assertThat(FrbRunManifest.render(with(manifest, "budgetManifestSha256", null))).contains("null");
        refusedByParse(FrbRunManifest.render(with(manifest, "budgetManifestSha256", null)));
        refusedByParse(FrbRunManifest.render(with(manifest, "owner", null)));
    }

    // ---------------------------------------------------------------- load

    @Test void loadRequiresTheRecordedDigestAndARegularFile() throws Exception {
        Path file = FrbRunFixtures.write(temp.resolve("owner-manifest.json"), manifest);
        String digest = FreezeRecord.sha256(file);

        assertThat(FrbRunManifest.load(file, digest, repo)).isEqualTo(manifest);
        assertThatThrownBy(() -> FrbRunManifest.load(file, ZEROS, repo))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class);
        assertThatThrownBy(() -> FrbRunManifest.load(file, "ABC", repo))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class);
        assertThatThrownBy(() -> FrbRunManifest.load(temp, digest, repo))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class);
        assertThatThrownBy(() -> FrbRunManifest.load(temp.resolve("missing.json"), digest, repo))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class);
        assertThatThrownBy(() -> FrbRunManifest.load(file, digest, null))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class);
    }

    @Test void classAInstrumentDirectoryIsRequiredAbsoluteExternalAndAnExistingDirectory() throws Exception {
        String canonical = FrbRunManifest.render(manifest);
        String missing = canonical.replaceFirst(",\\\"classAInstrumentsDir\\\":\\\"[^\\\"]*\\\"", "");
        refusedByParse(missing);
        Path file = temp.resolve("invalid-directory-manifest.json");
        Files.writeString(file, missing);
        assertThatThrownBy(() -> FrbRunManifest.load(file, FreezeRecord.sha256(file), repo))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class);
        refusedByValidate(with(manifest, "classAInstrumentsDir", Path.of("relative/class-a")));
        refusedByValidate(with(manifest, "classAInstrumentsDir", temp.resolve("absent-class-a")));
        refusedByValidate(with(manifest, "classAInstrumentsDir", manifest.freeze()));
        refusedByValidate(with(manifest, "classAInstrumentsDir", repo.resolve("inside-class-a")));
        for (Path directory : List.of(Path.of("relative/class-a"), temp.resolve("absent-class-a"),
                manifest.freeze())) {
            FrbRunFixtures.write(file, with(manifest, "classAInstrumentsDir", directory));
            assertThatThrownBy(() -> FrbRunManifest.load(file, FreezeRecord.sha256(file), repo))
                    .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class);
        }
    }

    // ---------------------------------------------------------------- paths

    @Test void everyPathMustBeAbsoluteCanonicalAndOutsideTheWorkingTree() throws IOException {
        Path real = temp.toRealPath().resolve("elsewhere");
        Path link = temp.resolve("link-to-real");
        Files.createDirectories(real);
        Files.createSymbolicLink(link, real);

        refusedByValidate(with(manifest, "freeze", Path.of("relative/freeze.json")));
        refusedByValidate(with(manifest, "freeze", real.resolve("a").resolve("..").resolve("freeze.json")));
        refusedByValidate(with(manifest, "freeze", repo.resolve("freeze.json")));
        refusedByValidate(with(manifest, "report", link.resolve("report.json")));
        refusedByValidate(with(manifest, "report", repo.resolve("inside").resolve("report.json")));
        FrbRunManifest.validate(with(manifest, "report", real.resolve("report.json")), repo);
    }

    @Test void onlyTheSurefireReportsDirectoryMayLieInsideTheTree() throws IOException {
        Path surefire = repo.toRealPath().resolve("backend").resolve("target").resolve("surefire-reports");

        FrbRunManifest.validate(with(manifest, "compatibilityReports", surefire), repo);

        refusedByValidate(with(manifest, "compatibilityReports", surefire.resolveSibling("other-reports")));
        refusedByValidate(with(manifest, "compatibilityReports", repo.toRealPath().resolve("backend")));
        refusedByValidate(with(manifest, "freeze", surefire.resolve("freeze.json")));
    }

    // ---------------------------------------------------------------- content

    @Test void digestsMustBeLowercaseHex64() {
        refusedByValidate(with(manifest, "inventorySha256", "A".repeat(64)));
        refusedByValidate(with(manifest, "inventorySha256", "a".repeat(63)));
        refusedByValidate(with(manifest, "budgetManifestSha256", "g".repeat(64)));
        refusedByValidate(with(manifest, "notedHeadsSha256", "x"));
        refusedByValidate(with(manifest, "costReportSha256", ""));
    }

    @Test void theHeadCommitTimeMustBeAUtcInstant() {
        refusedByValidate(with(manifest, "headCommitTime", "yesterday"));
        refusedByValidate(with(manifest, "headCommitTime", "2026-12-01T00:00:00+02:00"));
    }

    @Test void theSchemaAndTheRoleSetAreExact() {
        Map<String, Path> five = new TreeMap<>(manifest.manifests());
        Map<String, Path> four = new TreeMap<>(five);
        four.remove(FrbRunManifest.ROLES.get(0));
        Map<String, Path> six = new TreeMap<>(five);
        six.put("extra.role", five.get(FrbRunManifest.ROLES.get(0)));

        refusedByValidate(with(manifest, "schema", 1));
        refusedByValidate(with(manifest, "manifests", four));
        refusedByValidate(with(manifest, "manifests", six));
    }

    @Test void listsMustBeSortedAndFreeOfDuplicates() {
        List<FrbRunManifest.ZeroPair> reversed = new ArrayList<>(manifest.zeroPairs());
        java.util.Collections.reverse(reversed);
        List<FrbRunManifest.ZeroPair> duplicated = new ArrayList<>(manifest.zeroPairs());
        duplicated.add(duplicated.get(duplicated.size() - 1));

        refusedByValidate(with(manifest, "zeroPairs", reversed));
        refusedByValidate(with(manifest, "zeroPairs", duplicated));
        refusedByValidate(with(manifest, "owner", with(manifest.owner(), "baselineArms", List.of("B", "A"))));
        refusedByValidate(with(manifest, "owner", with(manifest.owner(), "candidateArms", List.of("A", "A"))));
    }

    @Test void primariesAndReservesFollowTheirRoleRules() throws IOException {
        Path base = temp.toRealPath().resolve("exports");
        FrbRunManifest.ClassAFiles files = new FrbRunManifest.ClassAFiles(base, base, base, base, base);
        FrbRunManifest.ClassBFiles bFiles = new FrbRunManifest.ClassBFiles(base, Map.of());
        FrbRunManifest.Stores stores = new FrbRunManifest.Stores(base, base, base);
        FrbRunManifest.Primary good = new FrbRunManifest.Primary(FrbRunManifest.CLASS_A, base.resolve("a.log"),
                base.resolve("a.note"), base.resolve("a.key"), base.resolve("a.seal"), base.resolve("a.lock"),
                base, base, base.resolve("a.exclusions.jsonl"), "a".repeat(64), files, null, stores);
        FrbRunManifest.Primary classB = new FrbRunManifest.Primary(FrbRunManifest.CLASS_B_PRIMARY,
                base.resolve("b.log"), base.resolve("b.note"), base.resolve("b.key"), base.resolve("b.seal"),
                base.resolve("b.lock"), base, base, null, null, null, bFiles, stores);

        FrbRunManifest.validate(with(manifest, "primaries", List.of(good, classB)), repo);

        refusedByValidate(with(manifest, "primaries", List.of(with(good, "role", "CLASS_C"))));
        refusedByValidate(with(manifest, "primaries", List.of(with(good, "classB", bFiles))));
        refusedByValidate(with(manifest, "primaries", List.of(with(good, "classA", null))));
        refusedByValidate(with(manifest, "primaries", List.of(with(classB, "classA", files))));
        refusedByValidate(with(manifest, "primaries", List.of(with(classB, "classB", null))));
        refusedByValidate(with(manifest, "primaries", List.of(with(good, "exclusionsFile", null))));
        refusedByValidate(with(manifest, "primaries", List.of(with(classB, "exclusionsFile",
                base.resolve("b.exclusions.jsonl")))));
        refusedByValidate(with(manifest, "primaries", List.of(good, with(classB, "key", good.key()))));
        refusedByValidate(with(manifest, "primaries", List.of(good, with(classB, "accessLog", good.accessLog()))));
        refusedByValidate(with(manifest, "primaries", List.of(classB, good)));
    }

    @Test void reserveExportsAndTheReserveArmsCoverTheSameWorkflows() throws IOException {
        Path base = temp.toRealPath().resolve("exports");
        FrbRunManifest.Stores stores = new FrbRunManifest.Stores(base, base, base);
        FrbRunManifest.Reserve reserve = new FrbRunManifest.Reserve("STUDY_TIP", base.resolve("r.log"),
                base.resolve("r.note"), base.resolve("r.key"), base.resolve("r.seal"), base.resolve("r1.lock"),
                base.resolve("r2.lock"), base, base, base.resolve("r.scores"), Map.of(), null, null, stores, stores);
        Map<String, FrbRunManifest.ReserveArms> arms = new TreeMap<>();
        arms.put("STUDY_TIP", new FrbRunManifest.ReserveArms(manifest.baselineMini(), manifest.candidate()));

        FrbRunManifest.validate(with(with(manifest, "reserveExports", List.of(reserve)), "reserves", arms), repo);

        refusedByValidate(with(manifest, "reserveExports", List.of(reserve)));
        refusedByValidate(with(manifest, "reserves", arms));
        refusedByValidate(with(with(manifest, "reserveExports", List.of(with(reserve, "expectedExclusionsSha256",
                "a".repeat(64)))), "reserves", arms));
    }

    @Test void theManifestHoldsNoWorkingTreeRootNoSyntheticFlagNoAlphaAndNoSolFlag() {
        Set<String> names = new java.util.HashSet<>();
        for (Class<?> type : FrbRunManifest.class.getDeclaredClasses())
            if (type.isRecord()) for (RecordComponent component : type.getRecordComponents())
                names.add(component.getName().toLowerCase(java.util.Locale.ROOT));

        assertThat(names).doesNotContain("reporoot", "synthetic", "alpha", "solrecommended", "workingtree");
    }

    // ---------------------------------------------------------------- the source table

    private static final List<Class<?>> COMPOSED = List.of(FrbOperator.Sources.class,
            FrbBundleAssembler.Sources.class, ResultsPipeline.FrbRunInput.class, ResultsPipeline.FrbInput.class,
            ResultsPipeline.ProvenanceLogs.class, ResultsPipeline.PrimaryExport.class,
            ResultsPipeline.ReserveExport.class, ResultsPipeline.ReserveVerification.class,
            ResultsPipeline.ArmFiles.class, ResultsPipeline.ReserveArms.class, ClassASources.class,
            ClassAExport.class, ZeroPairSources.class, ZeroPairExports.Declaration.class, ClassBSources.class,
            ClassBExport.class, PostLockContext.class, RouteClassificationInputs.RouteLedgers.class,
            RouteClassificationInputs.OwnerFacts.class, ProductionSwitchEligibility.CostLedgerInput.class,
            ProductionSwitchEligibility.CostApprovalInput.class, KeyDefectWorkload.Parameters.class);

    private static String qualified(Class<?> type) {
        return type.getName().substring(type.getPackageName().length() + 1).replace('$', '.');
    }

    @Test void everyComponentOfEveryComposedRecordHasASourceAndEverySourceNamesARealComponent() {
        Set<String> tableKeys = new java.util.TreeSet<>();
        for (String line : FrbRunManifest.SOURCE_TABLE.split("\n")) {
            int cut = line.indexOf('=');
            assertThat(cut).as(line).isPositive();
            assertThat(tableKeys.add(line.substring(0, cut))).as("duplicate " + line).isTrue();
            assertThat(line.substring(cut + 1)).as(line).isNotBlank();
        }
        Set<String> actual = new java.util.TreeSet<>();
        for (Class<?> type : COMPOSED) {
            assertThat(type.isRecord()).as(type.getName()).isTrue();
            for (RecordComponent component : type.getRecordComponents())
                actual.add(qualified(type) + "." + component.getName());
        }
        actual.add("FrbRunManifest.Manifest.classAInstrumentsDir");

        assertThat(tableKeys).isEqualTo(actual);
    }

    @Test void theSourceTableNamesEveryManifestFieldItReadsFrom() {
        Set<String> fields = new java.util.HashSet<>();
        for (RecordComponent component : FrbRunManifest.Manifest.class.getRecordComponents())
            fields.add(component.getName());
        String table = FrbRunManifest.SOURCE_TABLE;

        for (String field : List.of("freeze", "parameters", "mapping", "manifests", "baselineMini", "baseline41",
                "candidate", "reserves", "compatibilityReports", "classAInstrumentsDir", "headCommitTime", "ownerDispositions", "report",
                "reserveRecord", "verification", "zeroPairs", "primaries", "reserveExports", "costLedgers",
                "costReport", "notedHeads"))
            assertThat(fields).contains(field);
        assertThat(table).contains("zeroPairs").contains("primaries").contains("reserveExports")
                .contains("costLedgers").contains("notedHeads").contains("synthetic=fixed by the caller");
    }
}
