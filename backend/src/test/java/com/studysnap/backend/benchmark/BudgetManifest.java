package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * An owner-written, hash-bound plan and recorded-spend verifier. Nothing in the runner consults
 * this manifest: a paid command can still use another ledger or caps. The owner declarations
 * {@code ownerAuthorized} and {@code authorizationRef} cannot prove an approval or its time. The
 * digest identifies bytes, not when the owner recorded it outside the repository. A manifest is
 * pre-run verifiable only before its first ledger starts; later approvals need a re-issued manifest.
 * The run identity binds the freeze, parameters and mapping files, not ledger INIT rows, which
 * contain no freeze hash. Runner caps come from a system property, not the approved-caps file;
 * a changed command is detectable only after the fact, or before a stage if its ledger exists.
 * Replayed conservative spend includes pending forecasts and is the ledger's cap figure; the
 * provider billing page remains the owner's manual cross-check. Budget lines verify shared
 * constraints but impose no runtime ceiling. CostEvidenceProducer already reports cap, amendment,
 * stop, resume, unresolved reservation and in-flight flags; this class preserves all of them.
 */
final class BudgetManifest {
    static final class InvalidBudgetManifest extends RuntimeException {
        InvalidBudgetManifest(String message) { super(message); }
        InvalidBudgetManifest(String message, Throwable cause) { super(message, cause); }
    }
    enum State { PLANNED, COMPLETED }
    record RunIdentity(String freezeSha256, String parametersSha256, String mappingSha256) {}
    record BudgetLine(String budgetId, BigDecimal ceilingUsd, List<String> ledgerIds) {}
    record LedgerEntry(String ledgerId, State state, boolean ownerAuthorized, String authorizationRef,
                       Path ledgerPath, Path approvedCapsPath, String approvedCapsSha256,
                       String ledgerSha256, Map<StageCapLedger.Stage, BigDecimal> stageCapsUsd) {}
    record ManifestModel(int schema, String previousManifestSha256, RunIdentity runIdentity,
                         BigDecimal overallCeilingUsd, List<BudgetLine> budgets,
                         List<LedgerEntry> ledgers) {}
    record Rendered(byte[] bytes, String sha256) {}
    record Verified(ManifestModel model, BigDecimal totalMaximumApprovedExposure,
                    Map<String, BigDecimal> budgetLineExposure, String manifestSha256) {}
    record PostRun(boolean withinBudget, List<String> violations, List<String> unusedLedgerIds,
                   Map<String, SortedSet<String>> flagsByLedgerId,
                   Map<String, Map<StageCapLedger.Stage, BigDecimal>> spentByLedgerAndStage,
                   Map<String, BigDecimal> spentByBudgetLine, BigDecimal totalSpent) {}

    private static final String SCHEMA = "schema";
    private static final String PREVIOUS = "previousManifestSha256";
    private static final String RUN_IDENTITY = "runIdentity";
    private static final String OVERALL = "overallCeilingUsd";
    private static final String BUDGETS = "budgets";
    private static final String LEDGERS = "ledgers";
    private static final String FREEZE_SHA = "freezeSha256";
    private static final String PARAMETERS_SHA = "parametersSha256";
    private static final String MAPPING_SHA = "mappingSha256";
    private static final String BUDGET_ID = "budgetId";
    private static final String CEILING = "ceilingUsd";
    private static final String LEDGER_IDS = "ledgerIds";
    private static final String LEDGER_ID = "ledgerId";
    private static final String STATE = "state";
    private static final String AUTHORIZED = "ownerAuthorized";
    private static final String AUTH_REF = "authorizationRef";
    private static final String LEDGER_PATH = "ledgerPath";
    private static final String CAPS_PATH = "approvedCapsPath";
    private static final String CAPS_SHA = "approvedCapsSha256";
    private static final String LEDGER_SHA = "ledgerSha256";
    private static final String STAGE_CAPS = "stageCapsUsd";
    private static final Set<String> ROOT_FIELDS = Set.of(SCHEMA, PREVIOUS, RUN_IDENTITY, OVERALL, BUDGETS, LEDGERS);
    private static final Set<String> IDENTITY_FIELDS = Set.of(FREEZE_SHA, PARAMETERS_SHA, MAPPING_SHA);
    private static final Set<String> BUDGET_FIELDS = Set.of(BUDGET_ID, CEILING, LEDGER_IDS);
    private static final Set<String> LEDGER_FIELDS = Set.of(LEDGER_ID, STATE, AUTHORIZED, AUTH_REF,
            LEDGER_PATH, CAPS_PATH, CAPS_SHA, LEDGER_SHA, STAGE_CAPS);
    private static final String LEDGER_FLAG = "LEDGER_FLAG:";
    private static final String SPEND_WITHOUT_CAP = "SPEND_WITHOUT_CAP:";
    private static final String LEDGER_OVER = "LEDGER_SPEND_OVER_CAP:";
    private static final String LINE_OVER = "BUDGET_LINE_OVER_CEILING:";
    private static final String TOTAL_OVER = "OVERALL_OVER_CEILING:";
    private static final String UNKNOWN_STAGE = "Unknown stage";
    private static final String COMPLETED_MISSING = "Completed ledger missing: ";
    private static final String COMPLETED_PIN_DIFFERS = "Completed ledger pin differs: ";
    private static final String ABSOLUTE_PATH_REQUIRED = "Path must be absolute";
    private static final String PARENT_SEGMENT = "..";
    private static final String PARENT_SEGMENT_ERROR = "Path contains parent segment";
    private static final String INVALID_AMOUNT = "Invalid amount";
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private BudgetManifest() {}

    static Rendered render(ManifestModel model) {
        validate(model, null);
        try {
            ObjectNode root = IntegritySupport.JSON.createObjectNode();
            root.put(SCHEMA, 1);
            nullable(root, PREVIOUS, model.previousManifestSha256());
            ObjectNode identity = root.putObject(RUN_IDENTITY);
            identity.put(FREEZE_SHA, model.runIdentity().freezeSha256());
            identity.put(PARAMETERS_SHA, model.runIdentity().parametersSha256());
            identity.put(MAPPING_SHA, model.runIdentity().mappingSha256());
            root.put(OVERALL, amount(model.overallCeilingUsd()));
            ArrayNode budgets = root.putArray(BUDGETS);
            model.budgets().stream().sorted(java.util.Comparator.comparing(BudgetLine::budgetId)).forEach(line -> {
                ObjectNode row = budgets.addObject();
                row.put(BUDGET_ID, line.budgetId());
                row.put(CEILING, amount(line.ceilingUsd()));
                ArrayNode ids = row.putArray(LEDGER_IDS);
                line.ledgerIds().stream().sorted().forEach(ids::add);
            });
            ArrayNode ledgers = root.putArray(LEDGERS);
            model.ledgers().stream().sorted(java.util.Comparator.comparing(LedgerEntry::ledgerId)).forEach(entry -> {
                ObjectNode row = ledgers.addObject();
                row.put(LEDGER_ID, entry.ledgerId());
                row.put(STATE, entry.state().name());
                row.put(AUTHORIZED, entry.ownerAuthorized());
                row.put(AUTH_REF, entry.authorizationRef());
                row.put(LEDGER_PATH, entry.ledgerPath().toString());
                row.put(CAPS_PATH, entry.approvedCapsPath().toString());
                row.put(CAPS_SHA, entry.approvedCapsSha256());
                nullable(row, LEDGER_SHA, entry.ledgerSha256());
                ObjectNode caps = row.putObject(STAGE_CAPS);
                for (StageCapLedger.Stage stage : StageCapLedger.Stage.values()) {
                    BigDecimal cap = entry.stageCapsUsd().get(stage);
                    if (cap != null) caps.put(stage.name(), amount(cap));
                }
            });
            byte[] bytes = IntegritySupport.JSON.writeValueAsBytes(root);
            return new Rendered(bytes, FreezeRecord.sha256(bytes));
        } catch (IOException exception) {
            throw new InvalidBudgetManifest("Cannot render manifest", exception);
        }
    }

    static Verified parse(byte[] bytes) {
        try {
            JsonNode root = IntegritySupport.JSON.readTree(bytes);
            IntegritySupport.fields(root, ROOT_FIELDS);
            if (!root.path(SCHEMA).isInt() || root.path(SCHEMA).intValue() != 1)
                throw invalid("Invalid schema");
            JsonNode identity = root.get(RUN_IDENTITY);
            IntegritySupport.fields(identity, IDENTITY_FIELDS);
            RunIdentity run = new RunIdentity(IntegritySupport.hash(identity, FREEZE_SHA),
                    IntegritySupport.hash(identity, PARAMETERS_SHA), IntegritySupport.hash(identity, MAPPING_SHA));
            List<BudgetLine> budgets = new ArrayList<>();
            for (JsonNode row : array(root.get(BUDGETS), BUDGETS)) {
                IntegritySupport.fields(row, BUDGET_FIELDS);
                List<String> ids = new ArrayList<>();
                for (JsonNode id : array(row.get(LEDGER_IDS), LEDGER_IDS)) {
                    if (!id.isTextual()) throw invalid("Invalid ledger id");
                    ids.add(id.asText());
                }
                budgets.add(new BudgetLine(IntegritySupport.string(row, BUDGET_ID),
                        parseAmount(row.get(CEILING)), ids));
            }
            List<LedgerEntry> ledgers = new ArrayList<>();
            for (JsonNode row : array(root.get(LEDGERS), LEDGERS)) {
                IntegritySupport.fields(row, LEDGER_FIELDS);
                if (!row.path(AUTHORIZED).isBoolean()) throw invalid("Invalid owner authorization");
                JsonNode capsNode = row.get(STAGE_CAPS);
                if (capsNode == null || !capsNode.isObject()) throw invalid("Invalid stage caps");
                EnumMap<StageCapLedger.Stage, BigDecimal> caps = new EnumMap<>(StageCapLedger.Stage.class);
                capsNode.fields().forEachRemaining(field -> {
                    StageCapLedger.Stage stage;
                    try { stage = StageCapLedger.Stage.valueOf(field.getKey()); }
                    catch (IllegalArgumentException exception) { throw invalid(UNKNOWN_STAGE); }
                    caps.put(stage, parseAmount(field.getValue()));
                });
                ledgers.add(new LedgerEntry(IntegritySupport.string(row, LEDGER_ID),
                        State.valueOf(IntegritySupport.string(row, STATE)), row.get(AUTHORIZED).booleanValue(),
                        IntegritySupport.string(row, AUTH_REF), Path.of(IntegritySupport.string(row, LEDGER_PATH)),
                        Path.of(IntegritySupport.string(row, CAPS_PATH)), IntegritySupport.hash(row, CAPS_SHA),
                        nullableHash(row.get(LEDGER_SHA)), caps));
            }
            ManifestModel model = new ManifestModel(1, nullableHash(root.get(PREVIOUS)), run,
                    parseAmount(root.get(OVERALL)), budgets, ledgers);
            validate(model, null);
            if (!java.util.Arrays.equals(bytes, render(model).bytes())) throw invalid("Noncanonical manifest bytes");
            Exposure exposure = exposure(model, Map.of());
            return new Verified(model, exposure.total(), exposure.lines(), FreezeRecord.sha256(bytes));
        } catch (InvalidBudgetManifest exception) {
            throw exception;
        } catch (Exception exception) {
            throw new InvalidBudgetManifest("Cannot parse manifest", exception);
        }
    }

    static Verified verifyBeforeRun(Path manifestFile, String expectedManifestSha256,
                                    Path freezeFile, Path parametersFile, Path mappingFile,
                                    Path repoRoot) throws IOException {
        Verified parsed = readManifest(manifestFile, expectedManifestSha256, repoRoot);
        ManifestModel model = parsed.model();
        RunIdentity actual = new RunIdentity(FreezeRecord.sha256(freezeFile),
                FreezeRecord.sha256(parametersFile), FreezeRecord.sha256(mappingFile));
        if (!model.runIdentity().equals(actual)) throw invalid("Run identity differs from files");
        FreezeRecord freeze;
        try { freeze = FreezeRecord.load(freezeFile); }
        catch (FreezeRecord.InvalidFreeze exception) { throw new InvalidBudgetManifest("Invalid freeze record", exception); }
        if (!freeze.parametersSha256().equals(actual.parametersSha256())
                || !freeze.evidenceMappingSha256().equals(actual.mappingSha256()))
            throw invalid("Freeze record differs from parameters or mapping");
        Map<String, BigDecimal> completedSpend = new HashMap<>();
        for (LedgerEntry entry : model.ledgers()) {
            ApprovedCaps approved = approved(entry, repoRoot);
            Path path = canonicalStored(entry.ledgerPath(), repoRoot);
            if (!entry.ownerAuthorized()) {
                if (Files.exists(path)) throw invalid("Unauthorized ledger exists: " + entry.ledgerId());
                continue;
            }
            if (!Files.exists(path)) {
                if (entry.state() == State.COMPLETED) throw invalid(COMPLETED_MISSING + entry.ledgerId());
                continue;
            }
            if (!Files.isRegularFile(path)) throw invalid("Ledger is not a regular file: " + entry.ledgerId());
            CostEvidence evidence = CostEvidenceProducer.produce(path, approved);
            validateEvidenceAmounts(evidence);
            if (entry.state() == State.PLANNED) {
                if (evidence.recordCount() != 1 || !evidence.flags().isEmpty()
                        || !capsEqual(evidence.capByStage(), entry.stageCapsUsd()))
                    throw invalid("Planned ledger is not INIT-only: " + entry.ledgerId());
            } else {
                if (!entry.ledgerSha256().equals(evidence.ledgerSha256()))
                    throw invalid(COMPLETED_PIN_DIFFERS + entry.ledgerId());
                completedSpend.put(entry.ledgerId(), sum(evidence.spentByStage().values()));
            }
        }
        Exposure exposure = exposure(model, completedSpend);
        return new Verified(model, exposure.total(), exposure.lines(), parsed.manifestSha256());
    }

    static PostRun verifyAfterRun(Path manifestFile, String expectedManifestSha256, Path repoRoot,
                                  List<ProductionSwitchEligibility.CostLedgerInput> suppliedLedgers)
            throws IOException {
        ManifestModel model = readManifest(manifestFile, expectedManifestSha256, repoRoot).model();
        if (suppliedLedgers == null) throw invalid("Supplied ledgers required");
        Map<Path, ProductionSwitchEligibility.CostLedgerInput> supplied = new HashMap<>();
        for (ProductionSwitchEligibility.CostLedgerInput input : suppliedLedgers) {
            if (input == null || input.ledgerFile() == null || input.approved() == null)
                throw invalid("Incomplete supplied ledger");
            Path path = canonical(input.ledgerFile());
            if (supplied.putIfAbsent(path, input) != null) throw invalid("Ledger supplied twice: " + path);
        }
        Map<Path, LedgerEntry> declared = new HashMap<>();
        for (LedgerEntry entry : model.ledgers()) declared.put(canonicalStored(entry.ledgerPath(), repoRoot), entry);
        if (!declared.keySet().containsAll(supplied.keySet())) throw invalid("Extra supplied ledger");
        List<String> unused = new ArrayList<>();
        Map<String, SortedSet<String>> flags = new TreeMap<>();
        Map<String, Map<StageCapLedger.Stage, BigDecimal>> spent = new TreeMap<>();
        Map<String, BigDecimal> ledgerTotals = new HashMap<>();
        SortedSet<String> violations = new TreeSet<>();
        for (LedgerEntry entry : model.ledgers()) {
            Path path = canonicalStored(entry.ledgerPath(), repoRoot);
            boolean exists = Files.exists(path);
            ProductionSwitchEligibility.CostLedgerInput input = supplied.get(path);
            if (!entry.ownerAuthorized() && (exists || input != null))
                throw invalid("Unauthorized ledger exists or supplied: " + entry.ledgerId());
            if (exists != (input != null)) throw invalid(exists
                    ? "Existing ledger was not supplied: " + entry.ledgerId()
                    : "Supplied ledger is missing: " + entry.ledgerId());
            if (!exists) {
                if (entry.state() == State.COMPLETED) throw invalid(COMPLETED_MISSING + entry.ledgerId());
                unused.add(entry.ledgerId());
                continue;
            }
            ApprovedCaps approved = approved(entry, repoRoot);
            if (!approved.sourceSha256().equals(input.approved().sourceSha256())
                    || !capsEqual(approved.caps(), input.approved().caps()))
                throw invalid("Supplied approval differs: " + entry.ledgerId());
            CostEvidence evidence = CostEvidenceProducer.produce(path, approved);
            validateEvidenceAmounts(evidence);
            if (entry.state() == State.COMPLETED && !entry.ledgerSha256().equals(evidence.ledgerSha256()))
                throw invalid(COMPLETED_PIN_DIFFERS + entry.ledgerId());
            flags.put(entry.ledgerId(), Collections.unmodifiableSortedSet(new TreeSet<>(evidence.flags())));
            spent.put(entry.ledgerId(), Map.copyOf(evidence.spentByStage()));
            for (String flag : evidence.flags()) violations.add(LEDGER_FLAG + entry.ledgerId() + ":" + flag);
            for (StageCapLedger.Stage stage : StageCapLedger.Stage.values()) {
                BigDecimal value = evidence.spentByStage().getOrDefault(stage, ZERO);
                if (value.signum() == 0) continue;
                if (!evidence.capByStage().containsKey(stage)
                        || !entry.stageCapsUsd().containsKey(stage))
                    violations.add(SPEND_WITHOUT_CAP + entry.ledgerId() + ":" + stage);
                BigDecimal cap = evidence.capByStage().containsKey(stage)
                        ? entry.stageCapsUsd().getOrDefault(stage, ZERO) : ZERO;
                if (value.compareTo(cap) > 0)
                    violations.add(LEDGER_OVER + entry.ledgerId() + ":" + stage + ":" +
                            quantity(value) + ">" + quantity(cap));
            }
            ledgerTotals.put(entry.ledgerId(), sum(evidence.spentByStage().values()));
        }
        Map<String, BigDecimal> lineSpend = new TreeMap<>();
        BigDecimal total = ZERO;
        for (BudgetLine line : model.budgets()) {
            BigDecimal value = ZERO;
            for (String id : line.ledgerIds()) value = value.add(ledgerTotals.getOrDefault(id, ZERO));
            lineSpend.put(line.budgetId(), value);
            total = total.add(value);
            if (value.compareTo(line.ceilingUsd()) > 0)
                violations.add(LINE_OVER + line.budgetId() + ":" + amount(value) + ">" + amount(line.ceilingUsd()));
        }
        if (total.compareTo(model.overallCeilingUsd()) > 0)
            violations.add(TOTAL_OVER + amount(total) + ">" + amount(model.overallCeilingUsd()));
        Collections.sort(unused);
        return new PostRun(violations.isEmpty(), List.copyOf(violations), List.copyOf(unused),
                Map.copyOf(flags), Map.copyOf(spent), Map.copyOf(lineSpend), total);
    }

    private static Verified readManifest(Path file, String digest, Path repoRoot) throws IOException {
        if (!IntegritySupport.digest(digest)) throw invalid("Invalid expected manifest digest");
        Path path = canonical(file);
        if (path.startsWith(canonical(repoRoot))) throw invalid("Manifest inside repository");
        if (!Files.isRegularFile(path)) throw invalid("Manifest missing or not a regular file");
        byte[] bytes = Files.readAllBytes(path);
        if (!FreezeRecord.sha256(bytes).equals(digest)) throw invalid("Manifest digest differs");
        Verified parsed = parse(bytes);
        validate(parsed.model(), repoRoot);
        return parsed;
    }

    private static ApprovedCaps approved(LedgerEntry entry, Path repoRoot) throws IOException {
        Path path = canonicalStored(entry.approvedCapsPath(), repoRoot);
        ApprovedCaps approved = ApprovedCaps.load(path);
        if (!approved.sourceSha256().equals(entry.approvedCapsSha256()))
            throw invalid("Approved caps bytes differ: " + entry.ledgerId());
        checkCaps(approved.caps());
        if (!capsEqual(approved.caps(), entry.stageCapsUsd()))
            throw invalid("Approved caps differ: " + entry.ledgerId());
        return approved;
    }

    private static void validate(ManifestModel model, Path repoRoot) {
        if (model == null || model.schema() != 1 || model.runIdentity() == null
                || model.budgets() == null || model.budgets().isEmpty()
                || model.ledgers() == null || model.ledgers().isEmpty()) throw invalid("Incomplete manifest");
        if (model.previousManifestSha256() != null && !IntegritySupport.digest(model.previousManifestSha256()))
            throw invalid("Invalid previous manifest digest");
        RunIdentity identity = model.runIdentity();
        if (!IntegritySupport.digest(identity.freezeSha256()) || !IntegritySupport.digest(identity.parametersSha256())
                || !IntegritySupport.digest(identity.mappingSha256())) throw invalid("Invalid run identity");
        checkAmount(model.overallCeilingUsd());
        Map<String, LedgerEntry> byId = new HashMap<>();
        Set<Path> paths = new HashSet<>();
        for (LedgerEntry entry : model.ledgers()) {
            if (entry == null || !validId(entry.ledgerId()) || entry.state() == null
                    || entry.authorizationRef() == null || !entry.authorizationRef().matches("[ -~]{1,200}")
                    || !IntegritySupport.digest(entry.approvedCapsSha256())
                    || (entry.state() == State.COMPLETED) != IntegritySupport.digest(entry.ledgerSha256()))
                throw invalid("Invalid ledger entry");
            if (byId.putIfAbsent(entry.ledgerId(), entry) != null) throw invalid("Duplicate ledger id");
            Path path = checkPath(entry.ledgerPath(), repoRoot);
            checkPath(entry.approvedCapsPath(), repoRoot);
            if (!paths.add(path)) throw invalid("Duplicate canonical ledger path");
            checkCaps(entry.stageCapsUsd());
        }
        Set<String> budgetIds = new HashSet<>();
        Set<String> assigned = new HashSet<>();
        for (BudgetLine line : model.budgets()) {
            if (line == null || !validId(line.budgetId()) || !budgetIds.add(line.budgetId())
                    || line.ledgerIds() == null || line.ledgerIds().isEmpty()) throw invalid("Invalid budget line");
            checkAmount(line.ceilingUsd());
            for (String id : line.ledgerIds()) {
                LedgerEntry entry = byId.get(id);
                if (entry == null || !entry.ownerAuthorized() || !assigned.add(id))
                    throw invalid("Invalid budget membership: " + id);
            }
        }
        for (LedgerEntry entry : model.ledgers()) {
            if (entry.ownerAuthorized() != assigned.contains(entry.ledgerId())
                    || !entry.ownerAuthorized() && entry.state() != State.PLANNED)
                throw invalid("Invalid ledger authorization: " + entry.ledgerId());
        }
        exposure(model, Map.of());
    }

    private static Exposure exposure(ManifestModel model, Map<String, BigDecimal> completedSpend) {
        Map<String, LedgerEntry> entries = new HashMap<>();
        for (LedgerEntry entry : model.ledgers()) entries.put(entry.ledgerId(), entry);
        Map<String, BigDecimal> lines = new TreeMap<>();
        BigDecimal total = ZERO;
        for (BudgetLine line : model.budgets()) {
            BigDecimal value = ZERO;
            for (String id : line.ledgerIds()) {
                LedgerEntry entry = entries.get(id);
                if (entry.state() == State.PLANNED) value = value.add(sum(entry.stageCapsUsd().values()));
                else value = value.add(completedSpend.getOrDefault(id, ZERO));
            }
            if (value.compareTo(line.ceilingUsd()) > 0) throw invalid("Budget line exceeds ceiling: " + line.budgetId());
            lines.put(line.budgetId(), value);
            total = total.add(value);
        }
        if (total.compareTo(model.overallCeilingUsd()) > 0) throw invalid("Overall exposure exceeds ceiling");
        return new Exposure(total, Map.copyOf(lines));
    }
    private record Exposure(BigDecimal total, Map<String, BigDecimal> lines) {}

    private static Path checkPath(Path path, Path repoRoot) {
        try {
            if (path == null || !path.isAbsolute()) throw invalid(ABSOLUTE_PATH_REQUIRED);
            for (Path segment : path) if (segment.toString().equals(PARENT_SEGMENT)) throw invalid(PARENT_SEGMENT_ERROR);
            Path result = canonical(path);
            if (!path.equals(result)) throw invalid("Noncanonical path: " + path);
            if (repoRoot != null && result.startsWith(canonical(repoRoot)))
                throw invalid("Path inside repository: " + path);
            return result;
        } catch (IOException exception) { throw new InvalidBudgetManifest("Cannot validate path", exception); }
    }
    private static Path canonicalStored(Path path, Path repoRoot) throws IOException {
        checkPath(path, repoRoot);
        return canonical(path);
    }
    private static Path canonical(Path path) throws IOException {
        if (path == null || !path.isAbsolute()) throw invalid(ABSOLUTE_PATH_REQUIRED);
        for (Path segment : path) if (segment.toString().equals(PARENT_SEGMENT)) throw invalid(PARENT_SEGMENT_ERROR);
        Path ancestor = path;
        while (!Files.exists(ancestor)) ancestor = ancestor.getParent();
        return ancestor.toRealPath().resolve(ancestor.relativize(path));
    }
    private static boolean validId(String value) {
        return value != null && value.matches("[a-z0-9-]{1,40}");
    }
    private static String amount(BigDecimal value) {
        checkAmount(value);
        return quantity(value);
    }
    private static String quantity(BigDecimal value) { return value.stripTrailingZeros().toPlainString(); }
    private static void checkAmount(BigDecimal value) {
        if (value == null || value.signum() <= 0 || value.stripTrailingZeros().scale() > 6)
            throw invalid(INVALID_AMOUNT);
    }
    private static BigDecimal parseAmount(JsonNode node) {
        if (node == null || !node.isTextual()) throw invalid("Amount must be a string");
        String raw = node.asText();
        try {
            BigDecimal value = new BigDecimal(raw);
            if (!amount(value).equals(raw)) throw invalid("Noncanonical amount");
            return value;
        } catch (NumberFormatException exception) { throw new InvalidBudgetManifest(INVALID_AMOUNT, exception); }
    }
    private static void checkCaps(Map<StageCapLedger.Stage, BigDecimal> caps) {
        if (caps == null || caps.isEmpty()) throw invalid("Stage caps required");
        caps.forEach((stage, value) -> {
            if (stage == null) throw invalid(UNKNOWN_STAGE);
            checkAmount(value);
        });
    }
    private static void validateEvidenceAmounts(CostEvidence evidence) {
        checkCaps(evidence.capByStage());
    }
    private static boolean capsEqual(Map<StageCapLedger.Stage, BigDecimal> left,
                                     Map<StageCapLedger.Stage, BigDecimal> right) {
        if (!left.keySet().equals(right.keySet())) return false;
        for (StageCapLedger.Stage stage : left.keySet())
            if (left.get(stage).compareTo(right.get(stage)) != 0) return false;
        return true;
    }
    private static BigDecimal sum(Iterable<BigDecimal> amounts) {
        BigDecimal result = ZERO;
        for (BigDecimal value : amounts) result = result.add(value);
        return result;
    }
    private static Iterable<JsonNode> array(JsonNode node, String name) {
        if (node == null || !node.isArray()) throw invalid("Invalid array: " + name);
        return node;
    }
    private static String nullableHash(JsonNode node) {
        if (node == null) throw invalid("Missing hash field");
        if (node.isNull()) return null;
        if (!node.isTextual() || !IntegritySupport.digest(node.asText())) throw invalid("Invalid digest");
        return node.asText();
    }
    private static void nullable(ObjectNode node, String field, String value) {
        if (value == null) node.putNull(field);
        else node.put(field, value);
    }
    private static InvalidBudgetManifest invalid(String message) { return new InvalidBudgetManifest(message); }
}
