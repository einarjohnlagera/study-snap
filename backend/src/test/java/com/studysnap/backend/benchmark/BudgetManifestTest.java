package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BudgetManifestTest {
    private static final StageCapLedger.Stage ONE = StageCapLedger.Stage.STAGE_1;
    private static final StageCapLedger.Stage TWO = StageCapLedger.Stage.STAGE_2;
    private static final StageCapLedger.Stage THREE = StageCapLedger.Stage.STAGE_3;
    private static final BigDecimal ONE_DOLLAR = new BigDecimal("1");
    private static final BigDecimal HALF = new BigDecimal("0.5");
    private static final BigDecimal TWO_DOLLARS = new BigDecimal("2");
    private static final String REF = "owner-declaration-stage-1";
    private static final String A = "a";
    private static final String B = "b";
    private static final String LINE = "stage-one";
    private static final String CELL = "synthetic-cell";
    private static final String NL = "\n";
    private static final String HASH = "a".repeat(64);
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    private static final String LEDGER_SUFFIX = ".jsonl";
    private static final String JSON_SUFFIX = ".json";
    private static final String NOTE_ADAPTIVE = "NOTE_ADAPTIVE";
    private static final String SYNTHETIC_MODEL = "synthetic-model";
    private static final String A_LEDGER_FILE = "a.jsonl";
    private static final String B_LEDGER_FILE = "b.jsonl";
    private static final String ONE_MICRO_TEXT = "0.000001";
    private static final String TWELVE_TEXT = "12";
    private static final String STAGE_ONE_ID = "stage1";
    private static final String LUNA_RESERVE_ID = "luna-reserve";
    private static final String LUNA_RECHECK_ID = "luna-recheck";
    private static final String TWENTY_TWO_HALF_TEXT = "22.5";
    private static final String NON_SOL_LINE = "stage-two-non-sol";
    private static final String TEN_HALF_TEXT = "10.5";
    private static final String SOL_RESERVE_ID = "sol-reserve";
    private static final String JAVA_TEMP_PROPERTY = "java.io.tmpdir";
    private static final String ONE_HALF_TEXT = "1.5";
    private static final String LINE_OVER_TEXT = "BUDGET_LINE_OVER_CEILING:stage-one:1.5>1";
    private static final String OVERALL_OVER_TEXT = "OVERALL_OVER_CEILING:1.5>1";
    private static final String SUPPLIED_APPROVAL_DIFFERS = "Supplied approval differs";
    private static final String OPERATOR_STOP = "operator stop";
    private static final String STOPPED_ID = "stopped";
    private static final String UNMETERED_ID = "unmetered";
    private static final String PENDING_ID = "pending";
    private static final String RAISED_ID = "raised";
    private static final String CAPLESS_ID = "capless";
    private static final String UNAUTHORIZED_LEDGER_EXISTS = "Unauthorized ledger exists or supplied";
    private static final String OVERALL_ONE_JSON = "\"overallCeilingUsd\":\"1\"";
    private static final String OVERALL_ONE_DECIMAL_JSON = "\"overallCeilingUsd\":\"1.0\"";
    private static final String SCHEMA_ONE_JSON = "\"schema\":1,";
    private static final String A_ID_JSON = "\"ledgerId\":\"a\"";
    private static final String FREEZE_FIELD_PREFIX = "\"freezeSha256\":";
    private static final String INVALID_AMOUNT_TEXT = "Invalid amount";
    private static final String BAD_DIGEST = "not-a-digest";
    @TempDir Path temp;

    @BeforeEach void useRealTemporaryPath() throws Exception { temp = temp.toRealPath(); }

    /** Copies the private ledger and approved-caps builder shape in CostEvidenceProducerTest. */
    private final class CostFixtures {
        Path ledger(String name, Map<StageCapLedger.Stage, BigDecimal> caps) {
            Path path = temp.resolve(name + LEDGER_SUFFIX);
            try (StageCapLedger ignored = StageCapLedger.open(path, caps, true)) { return path; }
        }
        private CapsFile approved(Map<StageCapLedger.Stage, BigDecimal> caps) throws Exception {
            Path path = temp.resolve("approved-" + UUID.randomUUID() + JSON_SUFFIX);
            StringBuilder json = new StringBuilder("{\"schema\":1,\"caps\":{");
            for (var entry : caps.entrySet()) {
                if (json.charAt(json.length() - 1) != '{') json.append(',');
                json.append('"').append(entry.getKey()).append("\":\"").append(entry.getValue()).append('"');
            }
            Files.writeString(path, json.append("}}").toString());
            return new CapsFile(path, ApprovedCaps.load(path));
        }
    }
    private record CapsFile(Path path, ApprovedCaps value) {}
    private record IdentityFiles(Path freeze, Path parameters, Path mapping, BudgetManifest.RunIdentity identity) {}
    private record Written(Path path, String digest) {}

    /** Copies FrbPipelineTest's complete ten-suite synthetic FreezeRecord fixture. */
    private IdentityFiles identity() throws Exception {
        Path parameters = temp.resolve("parameters-" + UUID.randomUUID() + JSON_SUFFIX);
        Path mapping = temp.resolve("mapping-" + UUID.randomUUID() + JSON_SUFFIX);
        Files.writeString(parameters, "{\"synthetic\":1}");
        Files.writeString(mapping, "{\"synthetic\":2}");
        Map<String, String> suites = new LinkedHashMap<>();
        for (int i = 0; i < 10; i++) suites.put("SyntheticSuite" + i, NOTE_ADAPTIVE);
        FreezeRecord record = new FreezeRecord("a".repeat(40), HASH, FreezeRecord.sha256(parameters),
                Map.of("primary", HASH), Map.of("prompt", HASH),
                Map.of("LUNA", new FreezeRecord.Arm(SYNTHETIC_MODEL, List.of(NOTE_ADAPTIVE))),
                Map.of("INTERACTIVE_QUIZ", SYNTHETIC_MODEL), LocalDate.of(2026, 11, 17),
                Set.of("SCHEMA_OR_PARSE"), FreezeRecord.sha256(mapping), suites,
                Map.of(NOTE_ADAPTIVE, ONE_DOLLAR));
        Path freeze = temp.resolve("freeze-" + UUID.randomUUID() + JSON_SUFFIX);
        Files.write(freeze, JSON.writeValueAsBytes(record));
        Files.writeString(IntegritySupport.detached(freeze), FreezeRecord.sha256(freeze) + NL);
        return new IdentityFiles(freeze, parameters, mapping,
                new BudgetManifest.RunIdentity(FreezeRecord.sha256(freeze), FreezeRecord.sha256(parameters),
                        FreezeRecord.sha256(mapping)));
    }
    private BudgetManifest.LedgerEntry entry(String id, Path path, CapsFile approved,
                                              Map<StageCapLedger.Stage, BigDecimal> caps,
                                              BudgetManifest.State state, boolean authorized, String pin) {
        return new BudgetManifest.LedgerEntry(id, state, authorized, REF, path, approved.path(),
                approved.value().sourceSha256(), pin, caps);
    }
    private BudgetManifest.LedgerEntry planned(String id, CapsFile approved,
                                               Map<StageCapLedger.Stage, BigDecimal> caps) {
        return entry(id, temp.resolve(id + LEDGER_SUFFIX), approved, caps, BudgetManifest.State.PLANNED, true, null);
    }
    private BudgetManifest.ManifestModel model(BudgetManifest.RunIdentity identity,
                                                BigDecimal overall, List<BudgetManifest.BudgetLine> lines,
                                                List<BudgetManifest.LedgerEntry> entries) {
        return new BudgetManifest.ManifestModel(1, null, identity, overall, lines, entries);
    }
    private BudgetManifest.BudgetLine line(String id, BigDecimal ceiling, String... ids) {
        return new BudgetManifest.BudgetLine(id, ceiling, List.of(ids));
    }
    private Written write(BudgetManifest.ManifestModel model) throws Exception {
        BudgetManifest.Rendered rendered = BudgetManifest.render(model);
        Path path = temp.resolve("manifest-" + UUID.randomUUID() + JSON_SUFFIX);
        Files.write(path, rendered.bytes());
        return new Written(path, rendered.sha256());
    }
    private static ThrowingCallable renderCall(BudgetManifest.ManifestModel candidate) {
        return () -> BudgetManifest.render(candidate);
    }
    private static ThrowingCallable parseCall(String raw) {
        byte[] bytes = raw.getBytes(StandardCharsets.UTF_8);
        return () -> BudgetManifest.parse(bytes);
    }
    private Path unresolvedRepo() { return temp.resolve("unresolved-repo"); }
    private BudgetManifest.Verified before(Written written, IdentityFiles files) throws Exception {
        return BudgetManifest.verifyBeforeRun(written.path(), written.digest(), files.freeze(),
                files.parameters(), files.mapping(), unresolvedRepo());
    }
    private BudgetManifest.PostRun after(Written written,
                                         ProductionSwitchEligibility.CostLedgerInput... inputs) throws Exception {
        return BudgetManifest.verifyAfterRun(written.path(), written.digest(), unresolvedRepo(), List.of(inputs));
    }
    private ThrowingCallable afterCall(Written written,
                                       ProductionSwitchEligibility.CostLedgerInput... inputs) {
        return () -> after(written, inputs);
    }
    private static ThrowingCallable verifyBeforeCall(Path manifest, String digest, Path freeze,
                                                      Path parameters, Path mapping, Path repo) {
        return () -> BudgetManifest.verifyBeforeRun(manifest, digest, freeze, parameters, mapping, repo);
    }
    private ProductionSwitchEligibility.CostLedgerInput input(Path path, CapsFile approved) {
        return new ProductionSwitchEligibility.CostLedgerInput(path, approved.value());
    }

    @Test void canonicalModelAndStrictJsonRejectAllNoncanonicalForms() throws Exception {
        IdentityFiles files = identity();
        CapsFile approved = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        BudgetManifest.ManifestModel value = model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(planned(A, approved, Map.of(ONE, ONE_DOLLAR))));
        byte[] bytes = BudgetManifest.render(value).bytes();
        assertThat(BudgetManifest.render(value).bytes()).isEqualTo(bytes);
        assertThat(BudgetManifest.parse(bytes).model()).isEqualTo(value);
        String text = new String(bytes, StandardCharsets.UTF_8);
        String freezeField = "\"freezeSha256\":\"" + files.identity().freezeSha256() + "\",";
        for (String changed : List.of(text + NL, text.replace(SCHEMA_ONE_JSON, "\"schema\":1,\"schema\":1,"),
                text.replace(SCHEMA_ONE_JSON, "\"schema\":1,\"extra\":true,"),
                text.replace(SCHEMA_ONE_JSON, ""),
                text.replace(FREEZE_FIELD_PREFIX, "\"extra\":true,\"freezeSha256\":"),
                text.replace(freezeField, ""),
                text.replace("\"budgetId\":\"stage-one\",", ""),
                text.replace("\"ledgerId\":\"a\",", ""),
                text.replace(OVERALL_ONE_JSON, "\"overallCeilingUsd\":1"),
                text.replace(OVERALL_ONE_JSON, OVERALL_ONE_DECIMAL_JSON),
                text.replace(OVERALL_ONE_JSON, "\"overallCeilingUsd\":\"1E+0\""),
                text.replace(OVERALL_ONE_JSON, "\"overallCeilingUsd\":\"+1\""),
                text.replace(OVERALL_ONE_JSON, "\"overallCeilingUsd\":\"01\""),
                text.replace(OVERALL_ONE_JSON, "\"overallCeilingUsd\":\"1.000000\""),
                text.replace(OVERALL_ONE_JSON, "\"overallCeilingUsd\":\"0.0000001\""),
                text.replace(OVERALL_ONE_JSON, "\"overallCeilingUsd\":\"0\""),
                text.replace(OVERALL_ONE_JSON, "\"overallCeilingUsd\":\"-1\""),
                text.replace("\"STAGE_1\"", "\"STAGE_4\""),
                text.replace(A_ID_JSON, "\"ledgerId\":\"A\""),
                text.replace("\"budgetId\":\"stage-one\"", "\"budgetId\":\"Bad_Id\""),
                text.replace("\"ledgerSha256\":null", "\"ledgerSha256\":\"" + HASH + "\""),
                text.replace(FREEZE_FIELD_PREFIX, "\"unknown\":1,\"freezeSha256\":"),
                text.replace("\"ledgerPath\":", "\"unknown\":1,\"ledgerPath\":"),
                text.replace("\"budgetId\":", "\"unknown\":1,\"budgetId\":"),
                text.replace("\"approvedCapsSha256\":", "\"approvedCapsSha256Missing\":"))) {
            assertThatThrownBy(parseCall(changed))
                    .as(changed).isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        }
        String reordered = text.replace("\"schema\":1,\"previousManifestSha256\":null",
                "\"previousManifestSha256\":null,\"schema\":1");
        assertThatThrownBy(parseCall(reordered))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        String formatted = JSON.writerWithDefaultPrettyPrinter().writeValueAsString(JSON.readTree(bytes));
        assertThatThrownBy(parseCall(formatted))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        for (String raw : List.of("12.0", "1E+1", "+12", "012", "12.000000")) {
            String changed = text.replace(OVERALL_ONE_JSON,
                    "\"overallCeilingUsd\":\"" + raw + "\"");
            assertThatThrownBy(parseCall(changed))
                    .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        }
        String spelledWithTrailingZero = text.replace(OVERALL_ONE_JSON,
                OVERALL_ONE_DECIMAL_JSON);
        assertThatThrownBy(parseCall(spelledWithTrailingZero))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining("Noncanonical amount");
        BudgetManifest.LedgerEntry completed = entry(A, temp.resolve(A_LEDGER_FILE), approved,
                Map.of(ONE, ONE_DOLLAR), BudgetManifest.State.COMPLETED, true, null);
        BudgetManifest.ManifestModel missingPin = model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(completed));
        assertThatThrownBy(() -> BudgetManifest.render(missingPin))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
    }

    @Test void sortingMembershipAuthorizationAndBoundarySums() throws Exception {
        IdentityFiles files = identity();
        CapsFile first = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        CapsFile second = new CostFixtures().approved(Map.of(TWO, ONE_DOLLAR));
        BudgetManifest.LedgerEntry a = planned(A, first, Map.of(ONE, ONE_DOLLAR));
        BudgetManifest.LedgerEntry b = planned(B, second, Map.of(TWO, ONE_DOLLAR));
        BudgetManifest.ManifestModel sorted = model(files.identity(), TWO_DOLLARS,
                List.of(line(LINE, TWO_DOLLARS, B, A)), List.of(b, a));
        String text = new String(BudgetManifest.render(sorted).bytes(), StandardCharsets.UTF_8);
        assertThat(text.indexOf(A_ID_JSON)).isLessThan(text.indexOf("\"ledgerId\":\"b\""));
        assertThat(text).contains("\"ledgerIds\":[\"a\",\"b\"]");
        assertThat(BudgetManifest.parse(BudgetManifest.render(sorted).bytes()).totalMaximumApprovedExposure())
                .isEqualByComparingTo(TWO_DOLLARS);
        BudgetManifest.LedgerEntry unauthorized = entry(B, b.ledgerPath(), second,
                b.stageCapsUsd(), BudgetManifest.State.PLANNED, false, null);
        assertThatThrownBy(renderCall(model(files.identity(), TWO_DOLLARS,
                List.of(line(LINE, TWO_DOLLARS, A, B)), List.of(a, unauthorized))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        assertThat(BudgetManifest.parse(BudgetManifest.render(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(a, unauthorized))).bytes())
                .totalMaximumApprovedExposure()).isEqualByComparingTo(ONE_DOLLAR);
        assertThatThrownBy(renderCall(model(files.identity(), TWO_DOLLARS,
                List.of(line(LINE, TWO_DOLLARS, A), line("other", TWO_DOLLARS, A)), List.of(a, b))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        assertThatThrownBy(renderCall(model(files.identity(), TWO_DOLLARS,
                List.of(line(LINE, TWO_DOLLARS, A)), List.of(a, b))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        assertThatThrownBy(renderCall(model(files.identity(), TWO_DOLLARS,
                List.of(line(LINE, ONE_DOLLAR, A, B)), List.of(a, b))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        BigDecimal oneMicroAbove = TWO_DOLLARS.add(new BigDecimal(ONE_MICRO_TEXT));
        assertThatThrownBy(renderCall(model(files.identity(), oneMicroAbove,
                List.of(line(LINE, TWO_DOLLARS, A, B)),
                List.of(a, entry(B, b.ledgerPath(), second,
                        Map.of(TWO, ONE_DOLLAR.add(new BigDecimal(ONE_MICRO_TEXT))),
                        BudgetManifest.State.PLANNED, true, null)))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        assertThatThrownBy(renderCall(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, TWO_DOLLARS, A, B)), List.of(a, b))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        assertThatThrownBy(renderCall(model(files.identity(), TWO_DOLLARS,
                List.of(line(LINE, TWO_DOLLARS, A, B)), List.of(a, a))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        BudgetManifest.LedgerEntry samePath = entry(B, a.ledgerPath(), second, b.stageCapsUsd(),
                BudgetManifest.State.PLANNED, true, null);
        assertThatThrownBy(renderCall(model(files.identity(), TWO_DOLLARS,
                List.of(line(LINE, TWO_DOLLARS, A, B)), List.of(a, samePath))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        BudgetManifest.ManifestModel reverseLines = model(files.identity(), TWO_DOLLARS,
                List.of(line("z-last", ONE_DOLLAR, B), line("a-first", ONE_DOLLAR, A)), List.of(b, a));
        String orderedLines = new String(BudgetManifest.render(reverseLines).bytes(), StandardCharsets.UTF_8);
        assertThat(orderedLines.indexOf("\"budgetId\":\"a-first\""))
                .isLessThan(orderedLines.indexOf("\"budgetId\":\"z-last\""));
        for (BigDecimal invalidCap : List.of(BigDecimal.ZERO, ONE_DOLLAR.negate())) {
            BudgetManifest.ManifestModel invalid = model(files.identity(), ONE_DOLLAR,
                    List.of(line(LINE, ONE_DOLLAR, A)),
                    List.of(planned(A, first, Map.of(ONE, invalidCap))));
            assertThatThrownBy(renderCall(invalid)).isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                    .hasMessageContaining(INVALID_AMOUNT_TEXT);
        }
    }

    @Test void pathRulesAndReadinessBudgetLines() throws Exception {
        IdentityFiles files = identity();
        CapsFile approved = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        BudgetManifest.LedgerEntry valid = planned(A, approved, Map.of(ONE, ONE_DOLLAR));
        Path symlink = temp.resolve("alias");
        Files.createSymbolicLink(symlink, temp.toRealPath());
        for (Path path : List.of(symlink.resolve(A_LEDGER_FILE), Path.of("relative.jsonl"),
                temp.resolve("x/../a.jsonl"))) {
            BudgetManifest.LedgerEntry changed = entry(A, path, approved, valid.stageCapsUsd(),
                    BudgetManifest.State.PLANNED, true, null);
            BudgetManifest.ManifestModel invalid = model(files.identity(), ONE_DOLLAR,
                    List.of(line(LINE, ONE_DOLLAR, A)), List.of(changed));
            assertThatThrownBy(() -> BudgetManifest.render(invalid))
                    .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        }
        BudgetManifest.LedgerEntry inside = entry(A, unresolvedRepo().resolve("inside.jsonl"),
                approved, valid.stageCapsUsd(), BudgetManifest.State.PLANNED, true, null);
        Written insideManifest = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(inside)));
        assertThatThrownBy(() -> before(insideManifest, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        if (temp.toRealPath().toString().startsWith("/private/var/")) {
            Path alias = Path.of(temp.toRealPath().toString().replaceFirst("^/private/var/", "/var/"))
                    .resolve(A_LEDGER_FILE);
            BudgetManifest.LedgerEntry changed = entry(A, alias, approved, valid.stageCapsUsd(),
                    BudgetManifest.State.PLANNED, true, null);
            assertThatThrownBy(renderCall(model(files.identity(), ONE_DOLLAR,
                    List.of(line(LINE, ONE_DOLLAR, A)), List.of(changed))))
                    .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        }
        CapsFile twelve = new CostFixtures().approved(Map.of(ONE, new BigDecimal(TWELVE_TEXT)));
        CapsFile reserve = new CostFixtures().approved(Map.of(TWO, new BigDecimal("5")));
        CapsFile recheck = new CostFixtures().approved(Map.of(ONE, new BigDecimal("5.5")));
        BudgetManifest.LedgerEntry stage1 = planned(STAGE_ONE_ID, twelve, twelve.value().caps());
        BudgetManifest.LedgerEntry lunaReserve = planned(LUNA_RESERVE_ID, reserve, reserve.value().caps());
        BudgetManifest.LedgerEntry lunaRecheck = planned(LUNA_RECHECK_ID, recheck, recheck.value().caps());
        BudgetManifest.ManifestModel luna = model(files.identity(), new BigDecimal(TWENTY_TWO_HALF_TEXT),
                List.of(line(LINE, new BigDecimal(TWELVE_TEXT), STAGE_ONE_ID),
                        line(NON_SOL_LINE, new BigDecimal(TEN_HALF_TEXT), LUNA_RESERVE_ID, LUNA_RECHECK_ID)),
                List.of(stage1, lunaReserve, lunaRecheck));
        assertThat(BudgetManifest.parse(BudgetManifest.render(luna).bytes()).totalMaximumApprovedExposure())
                .isEqualByComparingTo(new BigDecimal(TWENTY_TWO_HALF_TEXT));
        CapsFile solCaps = new CostFixtures().approved(Map.of(TWO, new BigDecimal("1"), THREE, new BigDecimal("1")));
        BudgetManifest.LedgerEntry sol = planned(SOL_RESERVE_ID, solCaps, solCaps.value().caps());
        assertThatThrownBy(renderCall(model(files.identity(), new BigDecimal("24.5"),
                List.of(line(LINE, new BigDecimal(TWELVE_TEXT), STAGE_ONE_ID),
                        line(NON_SOL_LINE, new BigDecimal(TEN_HALF_TEXT), LUNA_RESERVE_ID, LUNA_RECHECK_ID, SOL_RESERVE_ID)),
                List.of(stage1, lunaReserve, lunaRecheck, sol))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
    }

    @Test void approvedCapsAndManifestPathsUseTheSameExternalCanonicalBoundary() throws Exception {
        IdentityFiles files = identity();
        CapsFile approved = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        BudgetManifest.LedgerEntry original = planned(A, approved, approved.value().caps());
        Path alias = temp.resolve("caps-alias");
        Files.createSymbolicLink(alias, temp.toRealPath());
        for (Path badCapsPath : List.of(alias.resolve(approved.path().getFileName()),
                Path.of("relative-caps.json"), temp.resolve("x/../" + approved.path().getFileName()))) {
            BudgetManifest.LedgerEntry changed = new BudgetManifest.LedgerEntry(A,
                    BudgetManifest.State.PLANNED, true, REF, original.ledgerPath(), badCapsPath,
                    approved.value().sourceSha256(), null, approved.value().caps());
            BudgetManifest.ManifestModel invalid = model(files.identity(), ONE_DOLLAR,
                    List.of(line(LINE, ONE_DOLLAR, A)), List.of(changed));
            assertThatThrownBy(renderCall(invalid)).isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        }
        BudgetManifest.LedgerEntry inside = new BudgetManifest.LedgerEntry(A,
                BudgetManifest.State.PLANNED, true, REF, original.ledgerPath(),
                unresolvedRepo().resolve("caps.json"), approved.value().sourceSha256(),
                null, approved.value().caps());
        Written capsInside = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(inside)));
        assertThatThrownBy(() -> before(capsInside, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining("Path inside repository");
        Path apparentRepo = Files.createDirectories(unresolvedRepo());
        BudgetManifest.Rendered rendered = BudgetManifest.render(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(original)));
        Path manifestInside = apparentRepo.resolve("manifest.json");
        Files.write(manifestInside, rendered.bytes());
        Written insideManifest = new Written(manifestInside, rendered.sha256());
        assertThatThrownBy(() -> before(insideManifest, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining("Manifest inside repository");
    }

    @Test void beforeRunChecksIdentityApprovalAndLedgerStatesWithoutWriting() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        BudgetManifest.LedgerEntry a = planned(A, caps, caps.value().caps());
        BudgetManifest.ManifestModel model = model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(a));
        Written written = write(model);
        assertThat(before(written, files).totalMaximumApprovedExposure()).isEqualByComparingTo(ONE_DOLLAR);
        assertThatThrownBy(verifyBeforeCall(written.path(), HASH,
                files.freeze(), files.parameters(), files.mapping(), unresolvedRepo()))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        Path missing = temp.resolve("missing.json");
        assertThatThrownBy(verifyBeforeCall(missing, written.digest(),
                files.freeze(), files.parameters(), files.mapping(), unresolvedRepo()))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        for (int i = 0; i < 3; i++) {
            BudgetManifest.RunIdentity changed = switch (i) {
                case 0 -> new BudgetManifest.RunIdentity(HASH, files.identity().parametersSha256(), files.identity().mappingSha256());
                case 1 -> new BudgetManifest.RunIdentity(files.identity().freezeSha256(), HASH, files.identity().mappingSha256());
                default -> new BudgetManifest.RunIdentity(files.identity().freezeSha256(), files.identity().parametersSha256(), HASH);
            };
            Written other = write(model(changed, ONE_DOLLAR, List.of(line(LINE, ONE_DOLLAR, A)), List.of(a)));
            assertThatThrownBy(() -> before(other, files)).isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                    .hasMessageContaining("Run identity differs from files");
        }
        Path ledger = new CostFixtures().ledger(A, caps.value().caps());
        FileTime modified = Files.getLastModifiedTime(ledger);
        long size = Files.size(ledger);
        byte[] ledgerBytes = Files.readAllBytes(ledger);
        byte[] manifestBytes = Files.readAllBytes(written.path());
        byte[] capsBytes = Files.readAllBytes(caps.path());
        byte[] freezeBytes = Files.readAllBytes(files.freeze());
        byte[] parametersBytes = Files.readAllBytes(files.parameters());
        byte[] mappingBytes = Files.readAllBytes(files.mapping());
        Set<String> directoryBefore = directoryNames(temp);
        Path tempRoot = Path.of(System.getProperty(JAVA_TEMP_PROPERTY));
        Set<String> copies = temporaryCopies(tempRoot);
        assertThat(before(written, files).totalMaximumApprovedExposure()).isEqualByComparingTo(ONE_DOLLAR);
        assertThat(Files.getLastModifiedTime(ledger)).isEqualTo(modified);
        assertThat(Files.size(ledger)).isEqualTo(size);
        assertThat(Files.readAllBytes(ledger)).isEqualTo(ledgerBytes);
        assertThat(Files.readAllBytes(written.path())).isEqualTo(manifestBytes);
        assertThat(Files.readAllBytes(caps.path())).isEqualTo(capsBytes);
        assertThat(Files.readAllBytes(files.freeze())).isEqualTo(freezeBytes);
        assertThat(Files.readAllBytes(files.parameters())).isEqualTo(parametersBytes);
        assertThat(Files.readAllBytes(files.mapping())).isEqualTo(mappingBytes);
        assertThat(directoryNames(temp)).isEqualTo(directoryBefore);
        assertThat(temporaryCopies(tempRoot)).isEqualTo(copies);
        try (StageCapLedger opened = StageCapLedger.open(ledger, caps.value().caps(), false)) {
            opened.reserve(ONE, CELL, HALF).settle(HALF);
        }
        assertThatThrownBy(() -> before(written, files)).isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining(A);
        BudgetManifest.LedgerEntry completed = entry(A, ledger, caps, caps.value().caps(),
                BudgetManifest.State.COMPLETED, true, FreezeRecord.sha256(ledger));
        BudgetManifest.LedgerEntry future = planned(B, caps, caps.value().caps());
        Written reissued = write(model(files.identity(), new BigDecimal(ONE_HALF_TEXT),
                List.of(line(LINE, new BigDecimal(ONE_HALF_TEXT), A, B)), List.of(completed, future)));
        assertThat(before(reissued, files).totalMaximumApprovedExposure()).isEqualByComparingTo(new BigDecimal(ONE_HALF_TEXT));
        Files.writeString(ledger, " ", java.nio.file.StandardOpenOption.APPEND);
        assertThatThrownBy(() -> before(reissued, files)).isInstanceOf(RuntimeException.class);
    }

    private static Set<String> temporaryCopies(Path root) throws Exception {
        try (Stream<Path> paths = Files.list(root)) {
            Set<String> names = new TreeSet<>();
            paths.map(path -> path.getFileName().toString()).filter(name -> name.startsWith("cost-evidence-"))
                    .forEach(names::add);
            return names;
        }
    }

    private static Set<String> directoryNames(Path root) throws Exception {
        try (Stream<Path> paths = Files.list(root)) {
            Set<String> names = new TreeSet<>();
            paths.map(path -> path.getFileName().toString()).forEach(names::add);
            return names;
        }
    }

    @Test void afterRunReportsCleanUnusedAndExactOvershootViolations() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        Path ledger = new CostFixtures().ledger(A, caps.value().caps());
        BudgetManifest.LedgerEntry a = planned(A, caps, caps.value().caps());
        BudgetManifest.LedgerEntry b = planned(B, caps, caps.value().caps());
        Written written = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(a,
                        entry(B, b.ledgerPath(), caps, b.stageCapsUsd(), BudgetManifest.State.PLANNED, false, null))));
        BudgetManifest.PostRun clean = after(written, input(ledger, caps));
        assertThat(clean.withinBudget()).isTrue();
        assertThat(clean.violations()).isEmpty();
        assertThat(clean.unusedLedgerIds()).containsExactly(B);
        assertThat(clean.flagsByLedgerId().get(A)).isEmpty();
        try (StageCapLedger opened = StageCapLedger.open(ledger, caps.value().caps(), false)) {
            opened.reserve(ONE, CELL, HALF).settle(new BigDecimal(ONE_HALF_TEXT));
        }
        BudgetManifest.PostRun over = after(written, input(ledger, caps));
        assertThat(over.withinBudget()).isFalse();
        assertThat(over.totalSpent()).isEqualByComparingTo(new BigDecimal(ONE_HALF_TEXT));
        assertThat(over.violations()).containsExactly(
                LINE_OVER_TEXT,
                "LEDGER_FLAG:a:COST_SPEND_OVER_CAP:STAGE_1",
                "LEDGER_SPEND_OVER_CAP:a:STAGE_1:1.5>1",
                OVERALL_OVER_TEXT);
    }

    /** Release-session audit addition: spend EXACTLY equal to the stage cap, the line ceiling and the overall
     *  ceiling is within budget (three `>` to `>=` mutants survived the original suite). */
    @Test void spendExactlyAtCapLineAndOverallCeilingIsNotAViolation() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        Path ledger = new CostFixtures().ledger(A, caps.value().caps());
        Written written = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(planned(A, caps, caps.value().caps()))));
        try (StageCapLedger opened = StageCapLedger.open(ledger, caps.value().caps(), false)) {
            opened.reserve(ONE, CELL, BigDecimal.ONE).settle(BigDecimal.ONE);
        }
        BudgetManifest.PostRun atCeiling = after(written, input(ledger, caps));
        assertThat(atCeiling.totalSpent()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(atCeiling.violations()).isEmpty();
        assertThat(atCeiling.withinBudget()).isTrue();
    }

    @Test void afterRunRejectsLedgerSetAndApprovalMismatches() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        Path ledger = new CostFixtures().ledger(A, caps.value().caps());
        Written written = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(planned(A, caps, caps.value().caps()))));
        ProductionSwitchEligibility.CostLedgerInput input = input(ledger, caps);
        assertThatThrownBy(afterCall(written)).isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining("Existing ledger was not supplied");
        assertThatThrownBy(afterCall(written, input, input)).isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining("Ledger supplied twice");
        Path extra = new CostFixtures().ledger("extra", caps.value().caps());
        assertThatThrownBy(afterCall(written, input, input(extra, caps)))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class).hasMessageContaining("Extra supplied ledger");
        CapsFile wrongAmount = new CostFixtures().approved(Map.of(ONE, TWO_DOLLARS));
        CapsFile wrongStage = new CostFixtures().approved(Map.of(TWO, ONE_DOLLAR));
        CapsFile sameContentNewFile = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        assertThatThrownBy(afterCall(written, input(ledger, wrongAmount)))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class).hasMessageContaining(SUPPLIED_APPROVAL_DIFFERS);
        assertThatThrownBy(afterCall(written, input(ledger, wrongStage)))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class).hasMessageContaining(SUPPLIED_APPROVAL_DIFFERS);
        assertThat(sameContentNewFile.value().sourceSha256()).isEqualTo(caps.value().sourceSha256());
        Files.writeString(sameContentNewFile.path(), NL, java.nio.file.StandardOpenOption.APPEND);
        ApprovedCaps changedBytes = ApprovedCaps.load(sameContentNewFile.path());
        assertThatThrownBy(afterCall(written,
                new ProductionSwitchEligibility.CostLedgerInput(ledger, changedBytes)))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class).hasMessageContaining(SUPPLIED_APPROVAL_DIFFERS);
        Files.delete(ledger);
        assertThatThrownBy(afterCall(written, input)).isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining("Supplied ledger is missing");
    }

    @Test void singleStageProducerHasZeroForOtherStages() throws Exception {
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        Path ledger = new CostFixtures().ledger(A, caps.value().caps());
        try (StageCapLedger opened = StageCapLedger.open(ledger, caps.value().caps(), false)) {
            assertThat(opened.spent(TWO)).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(opened.billed(TWO)).isEqualByComparingTo(BigDecimal.ZERO);
            assertThatThrownBy(() -> opened.reserve(TWO, CELL, HALF))
                    .isInstanceOf(StageCapLedger.SpendStop.class);
        }
        CostEvidence evidence = CostEvidenceProducer.produce(ledger, caps.value());
        assertThat(evidence.flags()).isEmpty();
        assertThat(evidence.spentByStage().get(TWO)).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(evidence.spentByStage().get(THREE)).isEqualByComparingTo(BigDecimal.ZERO);
        Path invalid = new CostFixtures().ledger(B, caps.value().caps());
        Files.writeString(invalid, "{\"type\":\"RESERVE\",\"reservationId\":\"synthetic\",\"stage\":\"STAGE_2\"}" + NL,
                java.nio.file.StandardOpenOption.APPEND);
        assertThatThrownBy(() -> StageCapLedger.open(invalid, caps.value().caps(), false))
                .isInstanceOf(StageCapLedger.LedgerFailure.class);
    }

    @Test void sixDecimalBoundaryAndCapsPrecisionAndEquality() throws Exception {
        IdentityFiles files = identity();
        BigDecimal micro = new BigDecimal(ONE_MICRO_TEXT);
        CapsFile cap = new CostFixtures().approved(Map.of(ONE, micro));
        BudgetManifest.LedgerEntry a = planned(A, cap, cap.value().caps());
        assertThat(BudgetManifest.parse(BudgetManifest.render(model(files.identity(), micro,
                List.of(line(LINE, micro, A)), List.of(a))).bytes()).totalMaximumApprovedExposure())
                .isEqualByComparingTo(micro);
        assertThatThrownBy(renderCall(model(files.identity(), micro,
                List.of(line(LINE, micro, A)),
                List.of(planned(A, cap, Map.of(ONE, micro.add(micro)))))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        BigDecimal seven = new BigDecimal("1.0000001");
        CapsFile tooPrecise = new CostFixtures().approved(Map.of(ONE, seven));
        BudgetManifest.LedgerEntry declared = entry(A, temp.resolve(A_LEDGER_FILE), tooPrecise,
                Map.of(ONE, ONE_DOLLAR), BudgetManifest.State.PLANNED, true, null);
        Written written = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(declared)));
        assertThatThrownBy(() -> before(written, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        CapsFile sameValueDifferentScale = new CostFixtures().approved(Map.of(ONE, new BigDecimal("1.0")));
        BudgetManifest.LedgerEntry scaled = entry(A, temp.resolve(A_LEDGER_FILE), sameValueDifferentScale,
                Map.of(ONE, ONE_DOLLAR), BudgetManifest.State.PLANNED, true, null);
        Written scaledManifest = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(scaled)));
        assertThat(before(scaledManifest, files).totalMaximumApprovedExposure()).isEqualByComparingTo(ONE_DOLLAR);
        new CostFixtures().ledger(A, Map.of(ONE, new BigDecimal("1.000000001")));
        assertThatThrownBy(() -> before(scaledManifest, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
    }

    @Test void beforeRunRejectsChangedApprovalUnauthorizedLedgerAndMissingCompleted() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        BudgetManifest.LedgerEntry a = planned(A, caps, caps.value().caps());
        Written written = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(a)));
        Files.writeString(caps.path(), NL, java.nio.file.StandardOpenOption.APPEND);
        assertThatThrownBy(() -> before(written, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        CapsFile fresh = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        BudgetManifest.LedgerEntry authorized = planned(A, fresh, fresh.value().caps());
        BudgetManifest.LedgerEntry unauthorized = entry(B, temp.resolve(B_LEDGER_FILE), fresh, fresh.value().caps(),
                BudgetManifest.State.PLANNED, false, null);
        Written mixed = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(authorized, unauthorized)));
        new CostFixtures().ledger(B, fresh.value().caps());
        assertThatThrownBy(() -> before(mixed, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining("Unauthorized ledger exists");
        Files.delete(temp.resolve(B_LEDGER_FILE));
        BudgetManifest.LedgerEntry completed = entry(A, temp.resolve(A_LEDGER_FILE), fresh, fresh.value().caps(),
                BudgetManifest.State.COMPLETED, true, HASH);
        Written missing = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(completed)));
        assertThatThrownBy(() -> before(missing, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class).hasMessageContaining(A);
    }

    @Test void beforeRunRejectsCapsStageSetInitAndValidPinDrift() throws Exception {
        IdentityFiles files = identity();
        CapsFile actual = new CostFixtures().approved(Map.of(ONE, TWO_DOLLARS));
        BudgetManifest.LedgerEntry declared = entry(A, temp.resolve(A_LEDGER_FILE), actual,
                Map.of(ONE, ONE_DOLLAR), BudgetManifest.State.PLANNED, true, null);
        Written amountMismatch = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(declared)));
        assertThatThrownBy(() -> before(amountMismatch, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        CapsFile otherStage = new CostFixtures().approved(Map.of(TWO, ONE_DOLLAR));
        BudgetManifest.LedgerEntry stageMismatch = entry(A, temp.resolve(A_LEDGER_FILE), otherStage,
                Map.of(ONE, ONE_DOLLAR), BudgetManifest.State.PLANNED, true, null);
        Written wrongStage = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(stageMismatch)));
        assertThatThrownBy(() -> before(wrongStage, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        CapsFile approved = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        Path ledger = new CostFixtures().ledger(A, Map.of(ONE, TWO_DOLLARS));
        BudgetManifest.LedgerEntry planned = entry(A, ledger, approved, Map.of(ONE, ONE_DOLLAR),
                BudgetManifest.State.PLANNED, true, null);
        Written badInit = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(planned)));
        assertThatThrownBy(() -> before(badInit, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class).hasMessageContaining(A);
        Files.delete(ledger);
        new CostFixtures().ledger(A, approved.value().caps());
        BudgetManifest.LedgerEntry completed = entry(A, ledger, approved, approved.value().caps(),
                BudgetManifest.State.COMPLETED, true, FreezeRecord.sha256(ledger));
        Written pinned = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(completed)));
        try (StageCapLedger opened = StageCapLedger.open(ledger, approved.value().caps(), false)) {
            opened.stop(OPERATOR_STOP);
        }
        assertThatThrownBy(() -> before(pinned, files))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class).hasMessageContaining(A);
    }

    @Test void freezeRecordHashesMustAgreeWithActualFiles() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        BudgetManifest.LedgerEntry a = planned(A, caps, caps.value().caps());
        FreezeRecord original = FreezeRecord.load(files.freeze());
        for (boolean parametersWrong : List.of(true, false)) {
            FreezeRecord changed = new FreezeRecord(original.gitCommit(), original.preregistrationSha256(),
                    parametersWrong ? HASH : original.parametersSha256(), original.manifests(), original.prompts(),
                    original.arms(), original.baselineModelsByRoute(), original.ownerApprovalDate(),
                    original.recheckEligibleFailureClasses(),
                    parametersWrong ? original.evidenceMappingSha256() : HASH,
                    original.compatibilitySuites(), original.costForecastUsdPerDeliveredCase());
            Path alteredFreeze = temp.resolve("altered-" + parametersWrong + JSON_SUFFIX);
            Files.write(alteredFreeze, JSON.writeValueAsBytes(changed));
            Files.writeString(IntegritySupport.detached(alteredFreeze), FreezeRecord.sha256(alteredFreeze) + NL);
            BudgetManifest.RunIdentity identity = new BudgetManifest.RunIdentity(FreezeRecord.sha256(alteredFreeze),
                    files.identity().parametersSha256(), files.identity().mappingSha256());
            Written manifest = write(model(identity, ONE_DOLLAR, List.of(line(LINE, ONE_DOLLAR, A)), List.of(a)));
            Path freeze = alteredFreeze;
            assertThatThrownBy(verifyBeforeCall(manifest.path(), manifest.digest(), freeze,
                    files.parameters(), files.mapping(), unresolvedRepo()))
                    .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        }
    }

    @Test void afterRunFlagsAreNotDowngradedAndPendingForecastCounts() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        Path stopped = new CostFixtures().ledger(STOPPED_ID, caps.value().caps());
        try (StageCapLedger opened = StageCapLedger.open(stopped, caps.value().caps(), false)) {
            opened.stop(OPERATOR_STOP);
            opened.resume();
        }
        BudgetManifest.LedgerEntry stopEntry = entry(STOPPED_ID, stopped, caps, caps.value().caps(),
                BudgetManifest.State.PLANNED, true, null);
        Written stopManifest = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, STOPPED_ID)), List.of(stopEntry)));
        BudgetManifest.PostRun stop = after(stopManifest, input(stopped, caps));
        assertThat(stop.withinBudget()).isFalse();
        assertThat(stop.violations()).containsExactly(
                "LEDGER_FLAG:stopped:COST_RESUMED", "LEDGER_FLAG:stopped:COST_STOP_RECORDED:OTHER");
        Path unmetered = new CostFixtures().ledger(UNMETERED_ID, caps.value().caps());
        try (StageCapLedger opened = StageCapLedger.open(unmetered, caps.value().caps(), false)) {
            opened.reserve(ONE, CELL, HALF).settle(null, null);
        }
        BudgetManifest.LedgerEntry unmeteredEntry = entry(UNMETERED_ID, unmetered, caps, caps.value().caps(),
                BudgetManifest.State.PLANNED, true, null);
        Written unmeteredManifest = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, UNMETERED_ID)), List.of(unmeteredEntry)));
        assertThat(after(unmeteredManifest, input(unmetered, caps)).violations()).containsExactly(
                "LEDGER_FLAG:unmetered:COST_STOP_RECORDED:UNMETERED");
        Path pending = new CostFixtures().ledger(PENDING_ID, caps.value().caps());
        try (StageCapLedger opened = StageCapLedger.open(pending, caps.value().caps(), false)) {
            opened.reserve(ONE, CELL, HALF);
        }
        BudgetManifest.LedgerEntry pendingEntry = entry(PENDING_ID, pending, caps, caps.value().caps(),
                BudgetManifest.State.PLANNED, true, null);
        Written pendingManifest = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, PENDING_ID)), List.of(pendingEntry)));
        BudgetManifest.PostRun pendingResult = after(pendingManifest, input(pending, caps));
        assertThat(pendingResult.totalSpent()).isEqualByComparingTo(HALF);
        assertThat(pendingResult.violations()).containsExactly(
                "LEDGER_FLAG:pending:COST_IN_FLIGHT_AT_END:STAGE_1",
                "LEDGER_FLAG:pending:COST_UNRECONCILED_RESERVATION");
    }

    @Test void amendmentsReportCaplessSpendAndSharedCeilingBreaches() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        Path raised = new CostFixtures().ledger(RAISED_ID, caps.value().caps());
        try (StageCapLedger opened = StageCapLedger.open(raised, caps.value().caps(), false)) {
            opened.amendCaps(Map.of(ONE, TWO_DOLLARS));
            opened.reserve(ONE, CELL, ONE_DOLLAR).settle(new BigDecimal(ONE_HALF_TEXT));
        }
        BudgetManifest.LedgerEntry raisedEntry = entry(RAISED_ID, raised, caps, caps.value().caps(),
                BudgetManifest.State.PLANNED, true, null);
        Written raisedManifest = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, RAISED_ID)), List.of(raisedEntry)));
        assertThat(after(raisedManifest, input(raised, caps)).violations()).containsExactly(
                LINE_OVER_TEXT,
                "LEDGER_FLAG:raised:COST_CAPS_DIFFER_FROM_APPROVAL:STAGE_1",
                "LEDGER_FLAG:raised:COST_CAP_AMENDED:STAGE_1",
                "LEDGER_FLAG:raised:COST_SPEND_OVER_CAP:STAGE_1",
                "LEDGER_SPEND_OVER_CAP:raised:STAGE_1:1.5>1",
                OVERALL_OVER_TEXT);
        Map<StageCapLedger.Stage, BigDecimal> both = Map.of(ONE, ONE_DOLLAR, TWO, ONE_DOLLAR);
        CapsFile bothCaps = new CostFixtures().approved(both);
        Path capless = new CostFixtures().ledger(CAPLESS_ID, both);
        try (StageCapLedger opened = StageCapLedger.open(capless, both, false)) {
            opened.reserve(ONE, CELL, HALF).settle(HALF);
            opened.amendCaps(Map.of(TWO, ONE_DOLLAR));
        }
        BudgetManifest.LedgerEntry caplessEntry = entry(CAPLESS_ID, capless, bothCaps, both,
                BudgetManifest.State.PLANNED, true, null);
        Written caplessManifest = write(model(files.identity(), TWO_DOLLARS,
                List.of(line(LINE, TWO_DOLLARS, CAPLESS_ID)), List.of(caplessEntry)));
        assertThat(after(caplessManifest, input(capless, bothCaps)).violations()).containsExactly(
                "LEDGER_FLAG:capless:COST_CAPS_DIFFER_FROM_APPROVAL:STAGE_1",
                "LEDGER_FLAG:capless:COST_CAP_AMENDED:STAGE_1",
                "LEDGER_SPEND_OVER_CAP:capless:STAGE_1:0.5>0",
                "SPEND_WITHOUT_CAP:capless:STAGE_1");
    }

    @Test void completedLedgerPinAndNoWriteAfterRun() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        Path ledger = new CostFixtures().ledger(A, caps.value().caps());
        BudgetManifest.LedgerEntry completed = entry(A, ledger, caps, caps.value().caps(),
                BudgetManifest.State.COMPLETED, true, FreezeRecord.sha256(ledger));
        Written written = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(completed)));
        FileTime modified = Files.getLastModifiedTime(ledger);
        long size = Files.size(ledger);
        byte[] ledgerBytes = Files.readAllBytes(ledger);
        byte[] manifestBytes = Files.readAllBytes(written.path());
        byte[] capsBytes = Files.readAllBytes(caps.path());
        Set<String> directoryBefore = directoryNames(temp);
        Path tempRoot = Path.of(System.getProperty(JAVA_TEMP_PROPERTY));
        Set<String> copies = temporaryCopies(tempRoot);
        assertThat(after(written, input(ledger, caps)).withinBudget()).isTrue();
        assertThat(Files.getLastModifiedTime(ledger)).isEqualTo(modified);
        assertThat(Files.size(ledger)).isEqualTo(size);
        assertThat(Files.readAllBytes(ledger)).isEqualTo(ledgerBytes);
        assertThat(Files.readAllBytes(written.path())).isEqualTo(manifestBytes);
        assertThat(Files.readAllBytes(caps.path())).isEqualTo(capsBytes);
        assertThat(directoryNames(temp)).isEqualTo(directoryBefore);
        assertThat(temporaryCopies(tempRoot)).isEqualTo(copies);
        try (StageCapLedger opened = StageCapLedger.open(ledger, caps.value().caps(), false)) {
            opened.stop(OPERATOR_STOP);
        }
        assertThatThrownBy(afterCall(written, input(ledger, caps)))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class).hasMessageContaining(A);
    }

    @Test void afterRunRefusesUnauthorizedDeclaredLedgerThatExists() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        Path ledger = new CostFixtures().ledger(A, caps.value().caps());
        BudgetManifest.LedgerEntry authorized = planned(A, caps, caps.value().caps());
        BudgetManifest.LedgerEntry unauthorized = entry(B, temp.resolve(B_LEDGER_FILE), caps, caps.value().caps(),
                BudgetManifest.State.PLANNED, false, null);
        Written written = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(authorized, unauthorized)));
        new CostFixtures().ledger(B, caps.value().caps());
        assertThatThrownBy(afterCall(written, input(ledger, caps)))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining(UNAUTHORIZED_LEDGER_EXISTS);
    }

    @Test void modelRequiresNonemptyUnambiguousBudgetMembershipAndStatePins() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        BudgetManifest.LedgerEntry authorized = planned(A, caps, caps.value().caps());
        BudgetManifest.LedgerEntry unauthorized = entry(B, temp.resolve(B_LEDGER_FILE), caps,
                caps.value().caps(), BudgetManifest.State.PLANNED, false, null);
        assertThatThrownBy(renderCall(model(files.identity(), ONE_DOLLAR,
                List.of(), List.of(authorized)))).isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        assertThatThrownBy(renderCall(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of())))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        assertThatThrownBy(renderCall(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, B)), List.of(authorized))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        assertThatThrownBy(renderCall(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A), line(LINE, ONE_DOLLAR, B)),
                List.of(authorized, unauthorized))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        BudgetManifest.LedgerEntry second = entry(B, unauthorized.ledgerPath(), caps,
                caps.value().caps(), BudgetManifest.State.PLANNED, true, null);
        BudgetManifest.ManifestModel duplicateMembership = model(files.identity(), new BigDecimal("3"),
                List.of(line(LINE, TWO_DOLLARS, A, B), line("second", ONE_DOLLAR, A)),
                List.of(authorized, second));
        assertThatThrownBy(() -> BudgetManifest.render(duplicateMembership))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining("Invalid budget membership");
        BudgetManifest.LedgerEntry illegalPin = entry(A, authorized.ledgerPath(), caps,
                caps.value().caps(), BudgetManifest.State.PLANNED, true, HASH);
        assertThatThrownBy(renderCall(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(illegalPin))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        BudgetManifest.LedgerEntry unauthorizedCompleted = entry(B, unauthorized.ledgerPath(), caps,
                caps.value().caps(), BudgetManifest.State.COMPLETED, false, HASH);
        assertThatThrownBy(renderCall(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(authorized, unauthorizedCompleted))))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        BigDecimal sevenDecimals = new BigDecimal("0.0000001");
        BudgetManifest.ManifestModel precise = model(files.identity(), sevenDecimals,
                List.of(line(LINE, sevenDecimals, A)),
                List.of(planned(A, caps, Map.of(ONE, sevenDecimals))));
        assertThatThrownBy(() -> BudgetManifest.render(precise))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining(INVALID_AMOUNT_TEXT);
    }

    @Test void suppliedUnauthorizedMissingLedgerAndCapsOnlyFlagAreDistinguished() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        CapsFile larger = new CostFixtures().approved(Map.of(ONE, TWO_DOLLARS));
        BudgetManifest.LedgerEntry authorized = planned(A, caps, caps.value().caps());
        BudgetManifest.LedgerEntry unauthorized = entry(B, temp.resolve(B_LEDGER_FILE), caps,
                caps.value().caps(), BudgetManifest.State.PLANNED, false, null);
        Written written = write(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(authorized, unauthorized)));
        assertThatThrownBy(afterCall(written, input(unauthorized.ledgerPath(), caps)))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining(UNAUTHORIZED_LEDGER_EXISTS);
        Path ledger = new CostFixtures().ledger(A, larger.value().caps());
        BudgetManifest.PostRun result = after(written, input(ledger, caps));
        assertThat(result.withinBudget()).isFalse();
        assertThat(result.violations()).containsExactly(
                "LEDGER_FLAG:a:COST_CAPS_DIFFER_FROM_APPROVAL:STAGE_1");
        assertThat(result.flagsByLedgerId().get(A)).containsExactly("COST_CAPS_DIFFER_FROM_APPROVAL:STAGE_1");
    }

    @Test void completedAndPlannedExposureUsesReplayAndAllLedgersInSharedLine() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        Path first = new CostFixtures().ledger(A, caps.value().caps());
        try (StageCapLedger opened = StageCapLedger.open(first, caps.value().caps(), false)) {
            opened.reserve(ONE, CELL, HALF).settle(HALF);
        }
        BudgetManifest.LedgerEntry completed = entry(A, first, caps, caps.value().caps(),
                BudgetManifest.State.COMPLETED, true, FreezeRecord.sha256(first));
        BudgetManifest.LedgerEntry future = planned(B, caps, caps.value().caps());
        Written accepted = write(model(files.identity(), new BigDecimal(ONE_HALF_TEXT),
                List.of(line(LINE, new BigDecimal(ONE_HALF_TEXT), A, B)), List.of(completed, future)));
        BudgetManifest.Verified verified = before(accepted, files);
        assertThat(verified.totalMaximumApprovedExposure()).isEqualByComparingTo(new BigDecimal(ONE_HALF_TEXT));
        assertThat(verified.budgetLineExposure().get(LINE)).isEqualByComparingTo(new BigDecimal(ONE_HALF_TEXT));
        assertThat(after(accepted, input(first, caps)).unusedLedgerIds()).containsExactly(B);
        Path second = new CostFixtures().ledger(B, caps.value().caps());
        try (StageCapLedger opened = StageCapLedger.open(second, caps.value().caps(), false)) {
            opened.reserve(ONE, CELL, HALF).settle(HALF);
        }
        BudgetManifest.PostRun result = after(accepted, input(first, caps), input(second, caps));
        assertThat(result.withinBudget()).isTrue();
        assertThat(result.spentByBudgetLine().get(LINE)).isEqualByComparingTo(ONE_DOLLAR);
        assertThat(result.totalSpent()).isEqualByComparingTo(ONE_DOLLAR);
        assertThat(result.spentByLedgerAndStage().get(A).get(ONE)).isEqualByComparingTo(HALF);
        assertThat(result.spentByLedgerAndStage().get(B).get(ONE)).isEqualByComparingTo(HALF);
    }

    @Test void approvalMetadataAndBudgetIdsFailClosed() throws Exception {
        IdentityFiles files = identity();
        CapsFile caps = new CostFixtures().approved(Map.of(ONE, ONE_DOLLAR));
        BudgetManifest.LedgerEntry first = planned(A, caps, caps.value().caps());
        BudgetManifest.LedgerEntry second = planned(B, caps, caps.value().caps());
        BudgetManifest.ManifestModel duplicateBudgetId = model(files.identity(), TWO_DOLLARS,
                List.of(line(LINE, ONE_DOLLAR, A), line(LINE, ONE_DOLLAR, B)), List.of(first, second));
        assertThatThrownBy(renderCall(duplicateBudgetId))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class)
                .hasMessageContaining("Invalid budget line");
        BudgetManifest.ManifestModel badPrevious = new BudgetManifest.ManifestModel(1, BAD_DIGEST,
                files.identity(), ONE_DOLLAR, List.of(line(LINE, ONE_DOLLAR, A)), List.of(first));
        assertThatThrownBy(renderCall(badPrevious))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        for (String ref : List.of("line\nbreak", "é", "x".repeat(201))) {
            BudgetManifest.LedgerEntry changed = new BudgetManifest.LedgerEntry(A,
                    BudgetManifest.State.PLANNED, true, ref, first.ledgerPath(), first.approvedCapsPath(),
                    first.approvedCapsSha256(), null, first.stageCapsUsd());
            BudgetManifest.ManifestModel invalid = model(files.identity(), ONE_DOLLAR,
                    List.of(line(LINE, ONE_DOLLAR, A)), List.of(changed));
            assertThatThrownBy(renderCall(invalid)).isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        }
        BudgetManifest.LedgerEntry badCapsHash = new BudgetManifest.LedgerEntry(A,
                BudgetManifest.State.PLANNED, true, REF, first.ledgerPath(), first.approvedCapsPath(),
                BAD_DIGEST, null, first.stageCapsUsd());
        BudgetManifest.ManifestModel invalidHash = model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(badCapsHash));
        assertThatThrownBy(renderCall(invalidHash))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        String raw = new String(BudgetManifest.render(model(files.identity(), ONE_DOLLAR,
                List.of(line(LINE, ONE_DOLLAR, A)), List.of(first))).bytes(), StandardCharsets.UTF_8);
        assertThatThrownBy(parseCall(raw.replace("\"state\":\"PLANNED\"", "\"state\":\"UNKNOWN\"")))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
        assertThatThrownBy(parseCall(raw.replace("\"ownerAuthorized\":true", "\"ownerAuthorized\":1")))
                .isInstanceOf(BudgetManifest.InvalidBudgetManifest.class);
    }
}
