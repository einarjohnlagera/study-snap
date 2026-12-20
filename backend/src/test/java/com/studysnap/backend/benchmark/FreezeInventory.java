package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Brief 5g-1: the freeze export-id inventory verifier. It derives the complete export-id set a freeze
 * must carry BEFORE generation, from the frozen arm table and the frozen FRB parameters, independently
 * of any owner-written file, and requires the freeze's placement-commitment id set and the owner's
 * inventory file to EQUAL that derived set exactly (no extras, no omissions).
 *
 * <p>Honest limits. (1) The verifier checks the freeze and the inventory against a derived set; it
 * cannot know whether an operator will try to export something the derivation does not cover (such an
 * export has no commitment and the exporter refuses it). (2) Sol is not part of this evaluation; any
 * Sol evaluation needs a new preregistration and freeze: a freeze that declares a Sol arm or a Sol
 * commitment id is refused with {@value #UNSUPPORTED_ARM_CONTRACT} before any other comparison.
 * (3) A verified inventory proves the id set at the time of the call; a freeze file changed afterwards
 * is detected only by {@link #requireFreezeUnchanged}, which every later stage must call. (4) The
 * freeze file is read twice (once by the freeze loader, once to digest it); a file swapped between
 * the two reads is not detected here. (5) Both this class and its audit sibling must be merged BEFORE
 * the freeze is cut: the freeze guard requires HEAD to equal the frozen commit with a clean benchmark
 * directory. (6) Frozen manifests are screened, checked for declared counts and role shape, and
 * the spot-check plan is checked for frozen stems, preregistered counts and expansion shape; none
 * of these checks proves the rows are good evidence.
 *
 * <p>The parameters file passed to {@link #verify} is loaded through {@code FrozenGateParameters.load},
 * which derives its repository check from the WORKING DIRECTORY, ignores the {@code repoRoot} argument
 * and refuses repository paths, including the real test-tree resource: pass an EXTERNAL COPY with its
 * {@code .sha256} sidecar, as every FRB flow does.
 *
 * <p>Retention (owner ruling D3): the placement secret file and the placement sidecar need equivalent
 * confidentiality protection and ONE retention lifecycle: keep both until the evaluation record is
 * closed, then destroy; never reuse an export id. This class reads neither and enforces nothing.
 */
final class FreezeInventory {
    /** The fixed message of the executable-Sol refusal (DC-01). */
    static final String UNSUPPORTED_ARM_CONTRACT = "SOL_CONTRACT_NOT_DEFINED";
    static final String ROLE_CLASS_A_PRIMARY = "classA.primary";
    static final String ROLE_CLASS_A_RESERVE = "classA.reserve";
    static final String ROLE_CLASS_B_PRIMARY = "classB.primary";
    static final String ROLE_CLASS_B_RESERVE = "classB.reserve";
    static final String ROLE_SPOT_PLAN = "classA.spotCheckPlan";
    static final String CLASS_B_PRIMARY_ID = "CLASS_B_PRIMARY";
    static final String CLASS_B_RESERVE_PREFIX = "CLASS_B_RESERVE:";
    static final String ID_GRAMMAR = "CLASS_A:[A-Za-z0-9_]+-[A-Za-z0-9_]+|CLASS_B_PRIMARY|CLASS_B_RESERVE:[A-Z][A-Z0-9_]*";

    private static final String MINI = "BASELINE_MINI";
    private static final String PAID = "BASELINE_41";
    private static final String LUNA = "LUNA";
    private static final String SCHEMA = "schema";
    private static final String EXPORT_IDS = "exportIds";
    private static final String ARM_SOL_PREFIX = "SOL";
    private static final String CLASS_A_PREFIX = "CLASS_A:";
    private static final String MISSING_FROM = "Export id missing from ";
    private static final String NOT_DERIVED = "Export id not derived from the freeze: ";
    private static final String ROW_NUMBER = "row ";
    private static final Pattern ID = Pattern.compile(ID_GRAMMAR);
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern ROW_ID = Pattern.compile("[A-Za-z0-9._:-]{1,100}");
    private static final Pattern SOL_COMMITMENT = Pattern.compile(
            "^CLASS_A:(?i:SOL)[A-Za-z0-9_]*-|-(?i:SOL)[A-Za-z0-9_]*$");
    private static final Set<String> INVENTORY_FIELDS = Set.of(SCHEMA, EXPORT_IDS);
    private static final List<String> MANIFEST_ROLES = List.of(ROLE_CLASS_A_PRIMARY, ROLE_CLASS_A_RESERVE,
            ROLE_CLASS_B_PRIMARY, ROLE_CLASS_B_RESERVE);
    private static final ObjectMapper ROW_JSON = new ObjectMapper().findAndRegisterModules();
    private static final Rational PREDECLARED_ALPHA = Rational.of(1, 100);
    // Preregistration sections 6 and 7.3: three spot pairs per non-Long workflow,
    // one per Long Exam subgroup (18 pairs across the eight frozen stems).
    static final int SPOT_PAIRS_PER_WORKFLOW = 3;
    static final int SPOT_PAIRS_PER_LONG_SUBGROUP = 1;
    static final int TOTAL_SPOT_PAIRS = 18;

    private FreezeInventory() {}

    static final class InvalidFreezeInventory extends RuntimeException {
        InvalidFreezeInventory(String message) { super(message); }
        InvalidFreezeInventory(String message, Throwable cause) { super(message, cause); }
    }

    /** The owner's record of the derived set. It is not an input to the derivation. */
    record Inventory(int schema, List<String> exportIds) {
        Inventory {
            if (schema != 1) throw new InvalidFreezeInventory("Unsupported inventory schema");
            if (exportIds == null || exportIds.isEmpty() || exportIds.stream().anyMatch(java.util.Objects::isNull))
                throw new InvalidFreezeInventory("Inventory needs at least one export id");
            exportIds = List.copyOf(exportIds);
            for (int index = 0; index < exportIds.size(); index++) {
                if (!ID.matcher(exportIds.get(index)).matches())
                    throw new InvalidFreezeInventory("Inventory id outside the export-id grammar: " + exportIds.get(index));
                if (index > 0 && exportIds.get(index - 1).compareTo(exportIds.get(index)) >= 0)
                    throw new InvalidFreezeInventory("Inventory ids must be sorted and unique: " + exportIds.get(index));
            }
        }
    }

    /** Canonical compact JSON: fixed key order, sorted ids, no timestamps, no trailing newline. */
    static String render(Inventory inventory) {
        if (inventory == null) throw new InvalidFreezeInventory("Inventory required");
        try {
            ObjectNode root = IntegritySupport.JSON.createObjectNode();
            root.put(SCHEMA, inventory.schema());
            ArrayNode ids = root.putArray(EXPORT_IDS);
            inventory.exportIds().forEach(ids::add);
            return IntegritySupport.JSON.writeValueAsString(root);
        } catch (IOException exception) {
            throw new InvalidFreezeInventory("Cannot render inventory", exception);
        }
    }

    /** Strict parse, rebuild, re-render and byte compare: only the canonical text is accepted. */
    static Inventory parse(byte[] bytes) {
        if (bytes == null) throw new InvalidFreezeInventory("Inventory bytes required");
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            JsonNode root = IntegritySupport.JSON.readTree(text);
            IntegritySupport.fields(root, INVENTORY_FIELDS);
            if (!root.get(SCHEMA).isInt()) throw new InvalidFreezeInventory("Invalid inventory schema");
            JsonNode ids = root.get(EXPORT_IDS);
            if (!ids.isArray()) throw new InvalidFreezeInventory("Invalid inventory id list");
            List<String> values = new ArrayList<>();
            for (JsonNode id : ids) {
                if (!id.isTextual()) throw new InvalidFreezeInventory("Invalid inventory id");
                values.add(id.asText());
            }
            Inventory inventory = new Inventory(root.get(SCHEMA).asInt(), values);
            if (!render(inventory).equals(text)) throw new InvalidFreezeInventory("Inventory is not canonical");
            return inventory;
        } catch (CharacterCodingException | IllegalArgumentException exception) {
            throw new InvalidFreezeInventory("Inventory is not valid UTF-8 text", exception);
        } catch (IOException exception) {
            throw new InvalidFreezeInventory("Inventory is not canonical JSON", exception);
        }
    }

    /** Alpha is predeclared at exactly 1/100, compared by value ({@code Rational} does not normalise). */
    static void requirePredeclaredAlpha(Rational alpha) {
        if (alpha == null || !alpha.num().multiply(BigInteger.valueOf(100)).equals(alpha.den()))
            throw new InvalidFreezeInventory("Alpha must equal exactly 1/100");
    }

    /** The recorded freeze digest must still be the freeze file's digest (no silent freeze edit). */
    static void requireFreezeUnchanged(Path freezeFile, String recordedFreezeSha256) {
        if (freezeFile == null || recordedFreezeSha256 == null || !DIGEST.matcher(recordedFreezeSha256).matches())
            throw new InvalidFreezeInventory("Freeze file and a recorded SHA-256 are required");
        try {
            if (!FreezeRecord.sha256(freezeFile).equals(recordedFreezeSha256))
                throw new InvalidFreezeInventory("Freeze differs from the recorded digest");
        } catch (IOException exception) {
            throw new InvalidFreezeInventory("Cannot read the freeze file", exception);
        }
    }

    /**
     * Verifies the inventory against the freeze, the parameters and the pinned manifests, in order:
     * (1) the inventory file, (2) the freeze, (3) the Sol refusal, (4) the parameters, (5) the arm
     * table, (6) the manifests (digests, role shape, counts, leak screen and spot-check plan),
     * (7) the derived set, (8) set equality against the freeze and the inventory. Writes nothing.
     *
     * @param manifests roles {@code classA.primary}, {@code classA.reserve}, {@code classB.primary},
     *                  {@code classB.reserve} and {@code classA.spotCheckPlan}, each file pinned in the
     *                  freeze under its absolute path
     */
    static Verified verify(Path inventoryFile, String expectedInventorySha256, Path freezeFile,
                           Path parametersFile, Map<String, Path> manifests, Path repoRoot) {
        return verify(inventoryFile, expectedInventorySha256, freezeFile, parametersFile, manifests, repoRoot, true);
    }

    /** Historical audit fixtures contain miniature manifests and are not tests of manifest shape. */
    static Verified verifySyntheticAuditFixture(Path inventoryFile, String expectedInventorySha256, Path freezeFile,
                           Path parametersFile, Map<String, Path> manifests, Path repoRoot) {
        return verify(inventoryFile, expectedInventorySha256, freezeFile, parametersFile, manifests, repoRoot, false);
    }

    private static Verified verify(Path inventoryFile, String expectedInventorySha256, Path freezeFile,
                           Path parametersFile, Map<String, Path> manifests, Path repoRoot, boolean strictShape) {
        Inventory inventory = readInventory(inventoryFile, expectedInventorySha256, repoRoot);
        FreezeRecord freeze = loadFreeze(freezeFile);
        refuseUnsupportedArms(freeze);
        FrozenGateParameters parameters = loadParameters(parametersFile, freeze);
        requireArmTable(freeze, parameters);
        requireManifests(freeze, parameters, manifests, strictShape);
        Set<String> classAPairs = new TreeSet<>();
        Set<String> derived = derive(freeze, parameters, classAPairs);
        Set<String> committed = new TreeSet<>(freeze.placementCommitments().keySet());
        requireEqual(derived, committed, "freeze");
        requireEqual(derived, new TreeSet<>(inventory.exportIds()), "inventory");
        String freezeSha256;
        try { freezeSha256 = FreezeRecord.sha256(freezeFile); }
        catch (IOException exception) { throw new InvalidFreezeInventory("Cannot read the freeze file", exception); }
        return new Verified(expectedInventorySha256, freezeSha256, parameters.sha256,
                List.copyOf(derived), List.copyOf(classAPairs),
                List.copyOf(new TreeSet<>(parameters.frbClassBWorkflows)));
    }

    private static Inventory readInventory(Path inventoryFile, String expectedSha256, Path repoRoot) {
        if (inventoryFile == null || repoRoot == null || expectedSha256 == null
                || !DIGEST.matcher(expectedSha256).matches())
            throw new InvalidFreezeInventory("Inventory file, repository root and a lowercase SHA-256 are required");
        if (!Files.isRegularFile(inventoryFile))
            throw new InvalidFreezeInventory("Inventory must be a regular file");
        for (Path segment : inventoryFile)
            if ("..".equals(segment.toString())) throw new InvalidFreezeInventory("Parent traversal refused");
        try {
            if (inventoryFile.toRealPath().startsWith(repoRoot.toRealPath()))
                throw new InvalidFreezeInventory("Inventory must be outside the working tree");
            byte[] bytes = Files.readAllBytes(inventoryFile);
            if (!FreezeRecord.sha256(bytes).equals(expectedSha256))
                throw new InvalidFreezeInventory("Inventory digest differs from the recorded SHA-256");
            return parse(bytes);
        } catch (IOException exception) {
            throw new InvalidFreezeInventory("Cannot read the inventory", exception);
        }
    }

    private static FreezeRecord loadFreeze(Path freezeFile) {
        if (freezeFile == null) throw new InvalidFreezeInventory("Freeze file required");
        try {
            FreezeRecord freeze = FreezeRecord.load(freezeFile);
            if (freeze.placementCommitments() == null)
                throw new InvalidFreezeInventory("Freeze carries no placement commitments");
            return freeze;
        } catch (FreezeRecord.InvalidFreeze exception) {
            throw new InvalidFreezeInventory("Freeze cannot be loaded: " + exception.getMessage(), exception);
        }
    }

    private static void refuseUnsupportedArms(FreezeRecord freeze) {
        for (String arm : freeze.arms().keySet())
            if (arm.startsWith(ARM_SOL_PREFIX)) throw new InvalidFreezeInventory(UNSUPPORTED_ARM_CONTRACT);
        for (String id : freeze.placementCommitments().keySet())
            if (SOL_COMMITMENT.matcher(id).find()) throw new InvalidFreezeInventory(UNSUPPORTED_ARM_CONTRACT);
    }

    private static FrozenGateParameters loadParameters(Path parametersFile, FreezeRecord freeze) {
        if (parametersFile == null) throw new InvalidFreezeInventory("Parameters file required");
        try {
            FrozenGateParameters parameters = FrozenGateParameters.load(parametersFile);
            if (!parameters.frbEnabled) throw new InvalidFreezeInventory("Parameters are not an FRB file");
            if (!parameters.sha256.equals(freeze.parametersSha256()))
                throw new InvalidFreezeInventory("Parameters digest differs from the freeze");
            return parameters;
        } catch (FrozenGateParameters.InvalidParameters exception) {
            throw new InvalidFreezeInventory("Parameters cannot be loaded: " + exception.getMessage(), exception);
        }
    }

    /** Reuses ArmPlan exactly: its ledger argument is read only in the Sol branch, which step 3 excludes. */
    private static void requireArmTable(FreezeRecord freeze, FrozenGateParameters parameters) {
        if (!freeze.arms().keySet().equals(Set.of(MINI, PAID, LUNA)))
            throw new InvalidFreezeInventory("Freeze arms must be exactly " + MINI + ", " + PAID + " and " + LUNA);
        if (!parameters.routes.keySet().equals(freeze.baselineModelsByRoute().keySet()))
            throw new InvalidFreezeInventory("Freeze route assignments differ from the parameters routes");
        try {
            ArmPlan plan = new ArmPlan(freeze, parameters);
            for (String arm : List.of(MINI, PAID, LUNA))
                plan.workflows(arm, freeze.arms().get(arm).model(), false, null);
        } catch (FreezeRecord.InvalidFreeze | ArmPlan.WrongBaseline exception) {
            throw new InvalidFreezeInventory("Freeze arm table is invalid: " + exception.getMessage(), exception);
        }
    }

    private static void requireManifests(FreezeRecord freeze, FrozenGateParameters parameters,
                                         Map<String, Path> manifests, boolean strictShape) {
        if (manifests == null) throw new InvalidFreezeInventory("Manifest roles required");
        try {
            for (String role : MANIFEST_ROLES) requirePinned(freeze, manifests, role);
            requireDistinctClassB(manifests);
            if (!Files.readAllLines(manifests.get(ROLE_CLASS_A_RESERVE), StandardCharsets.UTF_8).isEmpty())
                throw new InvalidFreezeInventory("Class-A reserve manifest must be empty under FRB");
            Map<String, List<ManifestShape.Row>> shape = ManifestShape.read(manifests, InvalidFreezeInventory::new);
            ManifestShape.unique(shape, InvalidFreezeInventory::new, true);
            Map<String, ResultsPipeline.FrozenCase> frozen = ResultsPipeline.loadCases(manifests, freeze);
            ResultsPipeline.loadReserveCases(manifests, freeze);
            screenClassA(ROLE_CLASS_A_PRIMARY, manifests.get(ROLE_CLASS_A_PRIMARY), parameters);
            screenClassB(ROLE_CLASS_B_PRIMARY, manifests.get(ROLE_CLASS_B_PRIMARY), parameters);
            screenClassB(ROLE_CLASS_B_RESERVE, manifests.get(ROLE_CLASS_B_RESERVE), parameters);
            requirePlanStems(freeze, parameters, manifests, frozen, strictShape);
            if (strictShape) ManifestShape.counts(parameters, shape, InvalidFreezeInventory::new, true);
        } catch (ResultsPipeline.InvalidInput exception) {
            throw new InvalidFreezeInventory("Frozen manifests cannot be loaded: " + exception.getMessage(), exception);
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            // The parser message quotes row text: no cause is kept, so nothing from a row reaches a log.
            throw new InvalidFreezeInventory("A frozen manifest row cannot be parsed");
        } catch (IOException exception) {
            throw new InvalidFreezeInventory("Cannot read a frozen manifest", exception);
        }
    }

    private static void requireDistinctClassB(Map<String, Path> manifests)
            throws IOException {
        Path primary = manifests.get(ROLE_CLASS_B_PRIMARY).toAbsolutePath().normalize();
        Path reserve = manifests.get(ROLE_CLASS_B_RESERVE).toAbsolutePath().normalize();
        if (primary.equals(reserve) || FreezeRecord.sha256(primary).equals(FreezeRecord.sha256(reserve)))
            throw new InvalidFreezeInventory("Class-B primary and reserve roles need different files and content");
    }

    private static Path requirePinned(FreezeRecord freeze, Map<String, Path> manifests, String role)
            throws IOException {
        Path file = manifests.get(role);
        if (file == null || !Files.isRegularFile(file))
            throw new InvalidFreezeInventory("Manifest role missing or not a file: " + role);
        String pinned = freeze.manifests().get(file.toAbsolutePath().toString());
        if (pinned == null || !FreezeRecord.sha256(file).equals(pinned))
            throw new InvalidFreezeInventory("Manifest is not pinned by the freeze or its digest differs: " + role);
        return file;
    }

    private static void screenClassA(String role, Path file, FrozenGateParameters parameters) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int index = 0; index < lines.size(); index++) {
            ClassACaseManifest.Case row = parse(role, index, lines.get(index), ClassACaseManifest.Case.class);
            String workflow = row.workflow() == null ? null : Stage1RunPlan.workflowName(row.workflow().name());
            if (workflow == null || !parameters.workflows.containsKey(workflow)
                    || parameters.frbClassBWorkflows.contains(workflow))
                throw new InvalidFreezeInventory("Frozen " + role + " " + describe(row.caseId(), index)
                        + " has a workflow outside the class-A set");
            requireClean(role, describe(row.caseId(), index), screenRow(role, index,
                    () -> BlindLeakRules.screenClassAFrozenInput(row)));
        }
    }

    private static void screenClassB(String role, Path file, FrozenGateParameters parameters) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int index = 0; index < lines.size(); index++) {
            ClassBCaseManifest.Case row = parse(role, index, lines.get(index), ClassBCaseManifest.Case.class);
            if (row.workflow() == null || !parameters.frbClassBWorkflows.contains(row.workflow().name()))
                throw new InvalidFreezeInventory("Frozen " + role + " " + describe(row.fixtureId(), index)
                        + " has a workflow outside the class-B set");
            requireClean(role, describe(row.fixtureId(), index), screenRow(role, index,
                    () -> BlindLeakRules.screenClassBFrozenInput(row)));
        }
    }

    /** A parse failure never carries the row's text or the parser's message (it could quote the row). */
    private static <T> T parse(String role, int index, String line, Class<T> type) {
        try {
            T row = ROW_JSON.readValue(line, type);
            if (row == null) throw new InvalidFreezeInventory("Frozen " + role + " " + ROW_NUMBER + (index + 1) + " is empty");
            return row;
        } catch (IOException exception) {
            throw new InvalidFreezeInventory("Frozen " + role + " " + ROW_NUMBER + (index + 1) + " cannot be parsed");
        }
    }

    private static List<BlindLeakRules.Hit> screenRow(String role, int index,
                                                     java.util.function.Supplier<List<BlindLeakRules.Hit>> screen) {
        try {
            return screen.get();
        } catch (RuntimeException exception) {
            throw new InvalidFreezeInventory("Frozen " + role + " " + ROW_NUMBER + (index + 1) + " cannot be screened");
        }
    }

    private static void requireClean(String role, String rowId, List<BlindLeakRules.Hit> hits) {
        if (hits.isEmpty()) return;
        BlindLeakRules.Hit hit = hits.getFirst();
        throw new InvalidFreezeInventory("Frozen input fails the leak screen: " + role + " " + rowId + " "
                + hit.jsonPath() + " " + hit.rule());
    }

    private static String describe(String id, int index) {
        return id != null && ROW_ID.matcher(id).matches() ? id : ROW_NUMBER + (index + 1);
    }

    /** The frozen spot-check plan stem set must EQUAL the frozen class-A stem set (workflow, or workflow_subgroup). */
    private static void requirePlanStems(FreezeRecord freeze, FrozenGateParameters parameters,
                                         Map<String, Path> manifests,
                                         Map<String, ResultsPipeline.FrozenCase> frozen,
                                         boolean strictShape) throws IOException {
        Set<String> stems = new TreeSet<>();
        for (ResultsPipeline.FrozenCase row : frozen.values())
            if (!parameters.frbClassBWorkflows.contains(row.workflow()))
                stems.add(row.workflow() + (row.subgroup() == null ? "" : "_" + row.subgroup()));
        Path plan = requirePinned(freeze, manifests, ROLE_SPOT_PLAN);
        ClassAEvidenceAssembler.SpotPlan spot;
        try {
            spot = ClassAEvidenceAssembler.spotPlan(plan);
        } catch (InvalidClassAAssembly exception) {
            throw new InvalidFreezeInventory("Spot-check plan cannot be read");
        }
        Set<String> planned = new TreeSet<>(spot.stems().keySet());
        for (String stem : stems)
            if (!planned.contains(stem)) throw new InvalidFreezeInventory("Spot-check plan lacks the frozen stem: " + stem);
        for (String stem : planned)
            if (!stems.contains(stem))
                throw new InvalidFreezeInventory("Spot-check plan names a stem outside the frozen class-A set: " + stem);
        if (!strictShape) return;
        int total = 0;
        for (var entry : spot.stems().entrySet()) {
            int required = entry.getKey().startsWith("LONG_EXAM_")
                    ? SPOT_PAIRS_PER_LONG_SUBGROUP : SPOT_PAIRS_PER_WORKFLOW;
            if (entry.getValue() != required)
                throw new InvalidFreezeInventory("Spot-check count differs from preregistration: " + entry.getKey());
            total += entry.getValue();
        }
        if (stems.size() == 8 && total != TOTAL_SPOT_PAIRS)
            throw new InvalidFreezeInventory("Spot-check total differs from preregistration");
        try {
            ExpansionObligation.validateShape(spot,
                    ClassAEvidenceAssembler.workflowStems(manifests.get(ROLE_CLASS_A_PRIMARY), stems));
        } catch (InvalidClassAAssembly exception) {
            throw new InvalidFreezeInventory("Spot-check expansion shape differs from frozen workflows");
        }
    }

    private static Set<String> derive(FreezeRecord freeze, FrozenGateParameters parameters, Set<String> pairs) {
        Set<String> ids = new TreeSet<>();
        Set<String> classB = parameters.frbClassBWorkflows;
        for (String baseline : List.of(MINI, PAID))
            if (freeze.arms().get(baseline).workflows().stream().anyMatch(workflow -> !classB.contains(workflow))) {
                ids.add(CLASS_A_PREFIX + baseline + "-" + LUNA);
                pairs.add(baseline);
            }
        if (!classB.isEmpty()) ids.add(CLASS_B_PRIMARY_ID);
        for (String workflow : new TreeSet<>(classB)) ids.add(CLASS_B_RESERVE_PREFIX + workflow);
        return ids;
    }

    private static void requireEqual(Set<String> derived, Set<String> actual, String side) {
        for (String id : derived)
            if (!actual.contains(id)) throw new InvalidFreezeInventory(MISSING_FROM + side + ": " + id);
        for (String id : actual)
            if (!derived.contains(id)) throw new InvalidFreezeInventory(NOT_DERIVED + id + " (extra in " + side + ")");
    }

    /** Produced only by {@link #verify}; a verified inventory. */
    static final class Verified {
        private final String inventorySha256;
        private final String freezeSha256;
        private final String parametersSha256;
        private final List<String> exportIds;
        private final List<String> classAPairArms;
        private final List<String> classBWorkflows;

        private Verified(String inventorySha256, String freezeSha256, String parametersSha256,
                         List<String> exportIds, List<String> classAPairArms, List<String> classBWorkflows) {
            this.inventorySha256 = inventorySha256;
            this.freezeSha256 = freezeSha256;
            this.parametersSha256 = parametersSha256;
            this.exportIds = exportIds;
            this.classAPairArms = classAPairArms;
            this.classBWorkflows = classBWorkflows;
        }
        String inventorySha256() { return inventorySha256; }
        String freezeSha256() { return freezeSha256; }
        String parametersSha256() { return parametersSha256; }
        List<String> exportIds() { return exportIds; }
        /** Every derived id except the class-B reserve ids: what must exist for the evaluation to be whole. */
        List<String> nonReserveExportIds() {
            return exportIds.stream().filter(id -> !id.startsWith(CLASS_B_RESERVE_PREFIX)).toList();
        }
        List<String> reserveExportIds() {
            return exportIds.stream().filter(id -> id.startsWith(CLASS_B_RESERVE_PREFIX)).toList();
        }
        /** The reference arms that have at least one class-A workflow, sorted. */
        List<String> classAPairArms() { return classAPairArms; }
        List<String> classBWorkflows() { return classBWorkflows; }
    }
}
