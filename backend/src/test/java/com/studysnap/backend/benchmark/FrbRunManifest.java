package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The canonical, typed run manifest of the FRB run driver (brief 5r-3b, part 1). One compact JSON object,
 * fixed key order (the record component order), maps sorted by key, lists sorted by their identifying field, no
 * trailing newline. It is parsed strictly (exact field set at every level, a null only where this class says so),
 * rebuilt, re-rendered and compared byte for byte, so only the canonical text is accepted. Every path is absolute,
 * has no parent segment, has exactly the spelling of its real path (deepest existing ancestor plus the remaining
 * names) and lies outside the working tree; the one exception is the compatibility-reports directory, which may
 * equal {@code <repoRoot>/backend/target/surefire-reports} (where the build writes them) and nothing else inside
 * the tree. The working-tree root, the synthetic flag and the alpha of the audits are NOT manifest fields: the root
 * comes from the working directory, the flag is fixed by the caller and alpha is the constant 1/100.
 *
 * <p>Honest limits. The manifest and every path in it are owner-supplied. This class reads only the manifest file
 * itself; it opens no file named in it. A path of the wrong kind placed in a slot is caught only by the check that
 * later reads that slot.
 * D = S_r disjoint-union Z_r: receipts, bundle reserve parts and verdicts use drawn workflows D;
 * provenance reserves, locks, anchors, ledgers, opens, R28 and audits use sealed workflows S_r.
 * Z_r requires a sealed CLASS_B_PRIMARY; a zero-pair primary refuses every reserve declaration.
 */
final class FrbRunManifest {
    static final class InvalidFrbRunManifest extends RuntimeException {
        InvalidFrbRunManifest(String message) { super(message); }
    }

    static final int SCHEMA = 2;
    static final String CLASS_A = "CLASS_A";
    static final String CLASS_B_PRIMARY = "CLASS_B_PRIMARY";
    static final List<String> ROLES = List.of(FreezeInventory.ROLE_CLASS_A_PRIMARY,
            FreezeInventory.ROLE_CLASS_A_RESERVE, FreezeInventory.ROLE_CLASS_B_PRIMARY,
            FreezeInventory.ROLE_CLASS_B_RESERVE, FreezeInventory.ROLE_SPOT_PLAN);
    private static final String SURE_FIRE = "backend/target/surefire-reports";
    private static final String REFUSED_SHAPE = "The run manifest is not a canonical manifest";
    private static final String REFUSED_PATH = "A run manifest path is not an absolute canonical path outside the working tree";
    private static final String REFUSED_CONTENT = "The run manifest content is inconsistent";
    private static final String REFUSED_FILE = "The run manifest file cannot be read or its digest differs";

    private FrbRunManifest() {}

    /** Receipt, delivered outputs and the optional recheck pair of one arm. */
    record Arm(Path receipt, Path delivered, Path recheckReceipt, Path recheckDirectory) {}
    record ReserveArms(Arm baseline, Arm candidate) {}
    record ZeroPair(String exportId, Path exclusionsFile, String expectedExclusionsSha256) {}
    /** The three post-lock store directories of one ledger. */
    record Stores(Path safety, Path disputes, Path reviews) {}
    record ClassAFiles(Path pScores, Path sScores, Path hScores, Path drawLog, Path seedRegistry) {}
    record ClassBFiles(Path scores, Map<String, String> scorers) {}
    /** A sealed primary export: role CLASS_A (a class-A pair) or CLASS_B_PRIMARY. */
    record Primary(String role, Path accessLog, Path anchorNote, Path key, Path seal, Path lock,
            Path findingsDirectory, Path packetDirectory, Path exclusionsFile, String expectedExclusionsSha256,
            ClassAFiles classA, ClassBFiles classB, Stores stores) {}
    /** A sealed reserve export of a DRAWN reserve: two locks, so two ledgers. */
    record Reserve(String workflow, Path accessLog, Path anchorNote, Path key, Path seal,
            Path lockForPrimaryOpening, Path lockForReserveOpening, Path findingsDirectory, Path packetDirectory,
            Path scores, Map<String, String> scorers, Path exclusionsFile, String expectedExclusionsSha256,
            Stores storesForPrimaryOpening, Stores storesForReserveOpening) {}
    record Verification(Path packetDirectory, Path seal, Path scores, Map<String, String> scorers,
            List<String> workflowNames, Path primaryLock) {}
    /** The owner facts: the four decimals as canonical plain strings, and the arm sets (sorted). */
    record Facts(String minutesPerCaseReview, String otherPlannedHours, String hMaxHours,
            String productiveHoursPerDay, List<String> candidateArms, List<String> baselineArms) {}
    record CostLedger(Path ledger, Path approvedCaps) {}
    record Assumptions(String exchangeRateSource, String usdToPhp, String usageSource,
            Map<String, String> monthlyCasesByWorkflow) {}

    /**
     * Everything the driver needs. {@code notedHeadsSha256} and {@code costReportSha256} are null only in a manifest
     * used by the modes that PRODUCE those files (heads, cost-report); check and run refuse a null.
     */
    record Manifest(int schema, Path freeze, Path parameters, Path mapping, Path inventory,
            String inventorySha256, Map<String, Path> manifests, Arm baselineMini, Arm baseline41, Arm candidate,
            Map<String, ReserveArms> reserves, Path compatibilityReports, Path classAInstrumentsDir,
            String headCommitTime,
            Path ownerDispositions, Path report, Path auditDirectory, Path notedHeads, String notedHeadsSha256,
            Path costReport, String costReportSha256, Assumptions costAssumptions, Path budgetManifest,
            String budgetManifestSha256, List<CostLedger> costLedgers, Facts owner, List<ZeroPair> zeroPairs,
            Path reserveRecord, Verification verification, List<Primary> primaries, List<Reserve> reserveExports) {}

    /** Components that may be null; every other component of every record must be present and non-null. */
    private static final Set<String> NULLABLE = Set.of("Arm.recheckReceipt", "Arm.recheckDirectory",
            "Primary.exclusionsFile", "Primary.expectedExclusionsSha256", "Primary.classA", "Primary.classB",
            "Reserve.exclusionsFile", "Reserve.expectedExclusionsSha256", "Manifest.notedHeadsSha256",
            "Manifest.costReportSha256", "Manifest.costAssumptions", "Manifest.reserveRecord", "Manifest.ownerDispositions",
            "Manifest.verification");

    /**
     * Where every component of every record the driver composes comes from. A test enumerates the components of
     * these records and fails on a component this table does not name, so a field added to a composed record cannot
     * be left without a source. "derived" means computed by the driver from the named fields, never supplied.
     */
    static final String SOURCE_TABLE = String.join("\n",
            "FrbOperator.Sources.bundleSources=derived: manifest zeroPairs, primaries, reserveExports, run fields",
            "FrbOperator.Sources.run=derived: the manifest run fields",
            "FrbOperator.Sources.frb=derived: reserveRecord, verification, primaries, reserveExports, zeroPairs",
            "FrbOperator.Sources.notedAnchorTextByAccessLog=primaries.anchorNote, reserveExports.anchorNote",
            "FrbOperator.Sources.ledgers=derived: per lock the stores of primaries and reserveExports",
            "FrbOperator.Sources.freshNotedHeadsByLockSha256=derived: ledger heads equal to notedHeads",
            "FrbOperator.Sources.owner=owner",
            "FrbOperator.Sources.costLedgers=costLedgers",
            "FrbOperator.Sources.costApproval=costReport, costReportSha256",
            "FrbBundleAssembler.Sources.classAExports=derived: CLASS_A primaries",
            "FrbBundleAssembler.Sources.classB=derived: CLASS_B_PRIMARY primary, sealed reserveExports, CLASS_B_PRIMARY zeroPair",
            "FrbBundleAssembler.Sources.zeroPairs=zeroPairs (class-A and CLASS_B_RESERVE ids)",
            "ResultsPipeline.FrbRunInput.repoRoot=working directory",
            "ResultsPipeline.FrbRunInput.freeze=freeze",
            "ResultsPipeline.FrbRunInput.parameters=parameters",
            "ResultsPipeline.FrbRunInput.mapping=mapping",
            "ResultsPipeline.FrbRunInput.manifests=manifests",
            "ResultsPipeline.FrbRunInput.baselineMini=baselineMini",
            "ResultsPipeline.FrbRunInput.baseline41=baseline41",
            "ResultsPipeline.FrbRunInput.candidate=candidate",
            "ResultsPipeline.FrbRunInput.reserves=reserves",
            "ResultsPipeline.FrbRunInput.compatibilityReports=compatibilityReports",
            "FrbRunManifest.Manifest.classAInstrumentsDir=owner-supplied external class-A instrument directory",
            "ResultsPipeline.FrbRunInput.headCommitTime=headCommitTime",
            "ResultsPipeline.FrbRunInput.ownerDispositions=ownerDispositions",
            "ResultsPipeline.FrbRunInput.report=report",
            "ResultsPipeline.FrbRunInput.synthetic=fixed by the caller, never a manifest field",
            "ResultsPipeline.FrbInput.bundle=derived: assembled by the driver",
            "ResultsPipeline.FrbInput.reserveRecordFile=reserveRecord",
            "ResultsPipeline.FrbInput.verification=verification",
            "ResultsPipeline.FrbInput.provenance=derived: primaries, reserveExports, zeroPairs",
            "ResultsPipeline.FrbInput.routeClassifications=derived: built by FrbOperator",
            "ResultsPipeline.FrbInput.operationalCostReview=derived: set by FrbOperator",
            "ResultsPipeline.ProvenanceLogs.primaries=primaries",
            "ResultsPipeline.ProvenanceLogs.reserves=reserveExports",
            "ResultsPipeline.ProvenanceLogs.zeroPairs=zeroPairs",
            "ResultsPipeline.PrimaryExport.accessLog=primaries.accessLog",
            "ResultsPipeline.PrimaryExport.sealFile=primaries.seal",
            "ResultsPipeline.PrimaryExport.lockFile=primaries.lock",
            "ResultsPipeline.PrimaryExport.findingsDirectory=primaries.findingsDirectory",
            "ResultsPipeline.PrimaryExport.exclusionsFileOrNull=primaries.exclusionsFile",
            "ResultsPipeline.PrimaryExport.expectedExclusionsSha256OrNull=primaries.expectedExclusionsSha256",
            "ResultsPipeline.ReserveExport.workflow=reserveExports.workflow",
            "ResultsPipeline.ReserveExport.reserveKeyAccessLog=reserveExports.accessLog",
            "ResultsPipeline.ReserveExport.sealFile=reserveExports.seal",
            "ResultsPipeline.ReserveExport.lockForPrimaryOpening=reserveExports.lockForPrimaryOpening",
            "ResultsPipeline.ReserveExport.lockForReserveOpening=reserveExports.lockForReserveOpening",
            "ResultsPipeline.ReserveExport.findingsDirectory=reserveExports.findingsDirectory",
            "ResultsPipeline.ReserveExport.reservePacketDirectory=reserveExports.packetDirectory",
            "ResultsPipeline.ReserveExport.scoresFile=reserveExports.scores",
            "ResultsPipeline.ReserveExport.scorers=reserveExports.scorers",
            "ResultsPipeline.ReserveExport.exclusionsFileOrNull=reserveExports.exclusionsFile",
            "ResultsPipeline.ReserveExport.expectedExclusionsSha256OrNull=reserveExports.expectedExclusionsSha256",
            "ResultsPipeline.ReserveVerification.packetDirectory=verification.packetDirectory",
            "ResultsPipeline.ReserveVerification.sealFile=verification.seal",
            "ResultsPipeline.ReserveVerification.scoresFile=verification.scores",
            "ResultsPipeline.ReserveVerification.scorers=verification.scorers",
            "ResultsPipeline.ReserveVerification.workflowNames=verification.workflowNames",
            "ResultsPipeline.ReserveVerification.primaryLockFile=verification.primaryLock",
            "ResultsPipeline.ArmFiles.receipt=arm receipt",
            "ResultsPipeline.ArmFiles.delivered=arm delivered",
            "ResultsPipeline.ArmFiles.recheckReceipt=arm recheckReceipt",
            "ResultsPipeline.ArmFiles.recheckDirectory=arm recheckDirectory",
            "ResultsPipeline.ReserveArms.baseline=reserves.baseline",
            "ResultsPipeline.ReserveArms.candidate=reserves.candidate",
            "ClassASources.freezeFile=freeze",
            "ClassASources.parametersFile=parameters",
            "ClassASources.mappingFile=mapping",
            "ClassASources.manifests=manifests",
            "ClassASources.export=derived: primaries (class A) paths plus the opened key",
            "ClassASources.drawLogFile=primaries.classA.drawLog",
            "ClassASources.seedRegistryFile=primaries.classA.seedRegistry",
            "ClassAExport.packetDirectory=primaries.packetDirectory",
            "ClassAExport.pScores=primaries.classA.pScores",
            "ClassAExport.sScores=primaries.classA.sScores",
            "ClassAExport.hScores=primaries.classA.hScores",
            "ClassAExport.key=derived: the key opened by the keyed driver from primaries.key",
            "ClassAExport.sealFile=primaries.seal",
            "ClassAExport.lockFile=primaries.lock",
            "ClassAExport.exclusionsFileOrNull=primaries.exclusionsFile",
            "ClassAExport.expectedExclusionsSha256OrNull=primaries.expectedExclusionsSha256",
            "ZeroPairSources.freezeFile=freeze",
            "ZeroPairSources.parametersFile=parameters",
            "ZeroPairSources.mappingFile=mapping",
            "ZeroPairSources.manifests=manifests",
            "ZeroPairSources.declaration=zeroPairs",
            "ZeroPairExports.Declaration.exportId=zeroPairs.exportId",
            "ZeroPairExports.Declaration.exclusionsFile=zeroPairs.exclusionsFile",
            "ZeroPairExports.Declaration.expectedExclusionsSha256=zeroPairs.expectedExclusionsSha256",
            "ClassBSources.freezeFile=freeze",
            "ClassBSources.parametersFile=parameters",
            "ClassBSources.mappingFile=mapping",
            "ClassBSources.candidateReceiptFile=candidate.receipt",
            "ClassBSources.manifests=manifests",
            "ClassBSources.primary=derived: the CLASS_B_PRIMARY primary paths plus the opened key",
            "ClassBSources.reservesByWorkflow=derived: reserveExports paths plus the opened keys",
            "ClassBSources.reserveRecordFile=reserveRecord",
            "ClassBSources.primarySealFile=primaries.seal (CLASS_B_PRIMARY)",
            "ClassBSources.primaryLockFile=primaries.lock (CLASS_B_PRIMARY)",
            "ClassBSources.zeroPairOrNull=zeroPairs (CLASS_B_PRIMARY only; reserve zeroPairs use Sources.zeroPairs)",
            "ClassBExport.packetDirectory=primaries.packetDirectory or reserveExports.packetDirectory",
            "ClassBExport.scoresFile=primaries.classB.scores or reserveExports.scores",
            "ClassBExport.scorers=primaries.classB.scorers or reserveExports.scorers",
            "ClassBExport.key=derived: the key opened by the keyed driver",
            "ClassBExport.exclusionsFileOrNull=primaries.exclusionsFile or reserveExports.exclusionsFile",
            "ClassBExport.expectedExclusionsSha256OrNull=the matching expectedExclusionsSha256",
            "PostLockContext.lockFile=primaries.lock, reserveExports.lockForPrimaryOpening or lockForReserveOpening",
            "PostLockContext.findingsDirectory=the entry findingsDirectory",
            "PostLockContext.packetDirectory=the entry packetDirectory",
            "PostLockContext.sealFile=the entry seal",
            "PostLockContext.parametersFile=parameters",
            "RouteClassificationInputs.RouteLedgers.ledgersByLockSha256=derived from the stores",
            "RouteClassificationInputs.RouteLedgers.notedHeadsByLockSha256=notedHeads",
            "RouteClassificationInputs.OwnerFacts.workloadParameters=owner (four decimals)",
            "RouteClassificationInputs.OwnerFacts.candidateArms=owner.candidateArms",
            "RouteClassificationInputs.OwnerFacts.baselineArms=owner.baselineArms",
            "RouteClassificationInputs.OwnerFacts.solRecommended=fixed false, never a manifest field",
            "ProductionSwitchEligibility.CostLedgerInput.ledgerFile=costLedgers.ledger",
            "ProductionSwitchEligibility.CostLedgerInput.approved=costLedgers.approvedCaps",
            "ProductionSwitchEligibility.CostApprovalInput.reportFile=costReport",
            "ProductionSwitchEligibility.CostApprovalInput.reportSha256=costReportSha256",
            "KeyDefectWorkload.Parameters.minutesPerCaseReview=owner.minutesPerCaseReview",
            "KeyDefectWorkload.Parameters.otherPlannedHours=owner.otherPlannedHours",
            "KeyDefectWorkload.Parameters.hMaxHours=owner.hMaxHours",
            "KeyDefectWorkload.Parameters.productiveHoursPerDay=owner.productiveHoursPerDay");

    // ------------------------------------------------------------------ render

    static String render(Manifest manifest) {
        if (manifest == null) throw refuse(REFUSED_SHAPE);
        try {
            return IntegritySupport.JSON.writeValueAsString(encode(manifest));
        } catch (IOException exception) {
            throw refuse(REFUSED_SHAPE);
        }
    }

    private static JsonNode encode(Object value) {
        var factory = IntegritySupport.JSON.getNodeFactory();
        if (value == null) return factory.nullNode();
        if (value instanceof String text) return factory.textNode(text);
        if (value instanceof Integer number) return factory.numberNode(number);
        if (value instanceof Path path) return factory.textNode(path.toString());
        if (value instanceof Map<?, ?> map) {
            TreeMap<String, Object> sorted = new TreeMap<>();
            map.forEach((name, item) -> sorted.put((String) name, item));
            ObjectNode node = factory.objectNode();
            sorted.forEach((name, item) -> node.set(name, encode(item)));
            return node;
        }
        if (value instanceof Collection<?> collection) {
            ArrayNode node = factory.arrayNode();
            for (Object item : collection) node.add(encode(item));
            return node;
        }
        if (!value.getClass().isRecord()) throw refuse(REFUSED_SHAPE);
        ObjectNode node = factory.objectNode();
        try {
            for (RecordComponent component : value.getClass().getRecordComponents())
                node.set(component.getName(), encode(component.getAccessor().invoke(value)));
        } catch (ReflectiveOperationException exception) {
            throw refuse(REFUSED_SHAPE);
        }
        return node;
    }

    // ------------------------------------------------------------------ parse

    /** Strict parse, rebuild, re-render, byte compare. Structure only: paths are checked by {@link #validate}. */
    static Manifest parse(byte[] bytes) {
        if (bytes == null) throw refuse(REFUSED_SHAPE);
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            Manifest manifest = (Manifest) decode(IntegritySupport.JSON.readTree(text), Manifest.class);
            if (manifest == null || !render(manifest).equals(text)) throw refuse(REFUSED_SHAPE);
            return manifest;
        } catch (RuntimeException | IOException exception) {
            if (exception instanceof InvalidFrbRunManifest invalid) throw invalid;
            throw refuse(REFUSED_SHAPE);
        }
    }

    private static Object decode(JsonNode node, Type type) throws IOException {
        if (node == null) throw refuse(REFUSED_SHAPE);
        if (node.isNull()) return null;
        Class<?> raw = type instanceof ParameterizedType generic ? (Class<?>) generic.getRawType() : (Class<?>) type;
        if (raw == String.class) return textual(node);
        if (raw == int.class || raw == Integer.class) {
            if (!node.isInt()) throw refuse(REFUSED_SHAPE);
            return node.intValue();
        }
        if (raw == Path.class) return Path.of(textual(node));
        if (raw == Map.class) {
            if (!node.isObject()) throw refuse(REFUSED_SHAPE);
            Type item = ((ParameterizedType) type).getActualTypeArguments()[1];
            TreeMap<String, Object> result = new TreeMap<>();
            var names = node.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                Object value = decode(node.get(name), item);
                if (value == null) throw refuse(REFUSED_SHAPE);
                result.put(name, value);
            }
            return result;
        }
        if (raw == List.class) {
            if (!node.isArray()) throw refuse(REFUSED_SHAPE);
            Type item = ((ParameterizedType) type).getActualTypeArguments()[0];
            List<Object> result = new ArrayList<>();
            for (JsonNode element : node) {
                Object value = decode(element, item);
                if (value == null) throw refuse(REFUSED_SHAPE);
                result.add(value);
            }
            return List.copyOf(result);
        }
        if (!raw.isRecord() || !node.isObject()) throw refuse(REFUSED_SHAPE);
        RecordComponent[] components = raw.getRecordComponents();
        Set<String> expected = new HashSet<>();
        for (RecordComponent component : components) expected.add(component.getName());
        IntegritySupport.fields(node, expected);
        Object[] arguments = new Object[components.length];
        Class<?>[] types = new Class<?>[components.length];
        for (int index = 0; index < components.length; index++) {
            arguments[index] = decode(node.get(components[index].getName()), components[index].getGenericType());
            types[index] = components[index].getType();
            if (arguments[index] == null && !NULLABLE.contains(raw.getSimpleName() + "." + components[index].getName()))
                throw refuse(REFUSED_SHAPE);
        }
        try {
            return raw.getDeclaredConstructor(types).newInstance(arguments);
        } catch (ReflectiveOperationException exception) {
            throw refuse(REFUSED_SHAPE);
        }
    }

    private static String textual(JsonNode node) {
        if (!node.isTextual()) throw refuse(REFUSED_SHAPE);
        return node.textValue();
    }

    // ------------------------------------------------------------------ load and validate

    /**
     * Reads the manifest file (any location, but a regular file), requires its SHA-256 to equal the one the owner
     * recorded, parses it and validates it against the working tree.
     */
    static Manifest load(Path manifestFile, String expectedSha256, Path repoRoot) {
        if (manifestFile == null || repoRoot == null || !IntegritySupport.digest(expectedSha256))
            throw refuse(REFUSED_FILE);
        try {
            if (!Files.isRegularFile(manifestFile)) throw refuse(REFUSED_FILE);
            byte[] bytes = Files.readAllBytes(manifestFile);
            if (!FreezeRecord.sha256(bytes).equals(expectedSha256)) throw refuse(REFUSED_FILE);
            Manifest manifest = parse(bytes);
            validate(manifest, repoRoot);
            return manifest;
        } catch (IOException exception) {
            throw refuse(REFUSED_FILE);
        }
    }

    /** Every path outside the tree and canonical; structure, sorting and role rules; digests lowercase hex. */
    static void validate(Manifest manifest, Path repoRoot) {
        if (manifest == null || repoRoot == null || manifest.schema() != SCHEMA) throw refuse(REFUSED_CONTENT);
        Path root = realRoot(repoRoot);
        Path surefire = canonical(root.resolve(SURE_FIRE));
        List<Path> paths = new ArrayList<>();
        collect(manifest, paths);
        for (Path path : paths) {
            boolean exempt = path.equals(manifest.compatibilityReports()) && path.equals(surefire);
            requireCanonical(path, root, exempt);
        }
        if (manifest.classAInstrumentsDir() == null || !Files.isDirectory(manifest.classAInstrumentsDir()))
            throw refuse(REFUSED_PATH);
        List<String> digests = new ArrayList<>(List.of(manifest.inventorySha256()));
        if (manifest.notedHeadsSha256() != null) digests.add(manifest.notedHeadsSha256());
        if (manifest.costReportSha256() != null) digests.add(manifest.costReportSha256());
        digests.add(manifest.budgetManifestSha256());
        manifest.zeroPairs().forEach(item -> digests.add(item.expectedExclusionsSha256()));
        manifest.primaries().forEach(item -> addIfPresent(digests, item.expectedExclusionsSha256()));
        manifest.reserveExports().forEach(item -> addIfPresent(digests, item.expectedExclusionsSha256()));
        for (String digest : digests) if (!IntegritySupport.digest(digest)) throw refuse(REFUSED_CONTENT);
        try {
            IntegritySupport.utc(manifest.headCommitTime());
        } catch (IllegalArgumentException exception) {
            throw refuse(REFUSED_CONTENT);
        }
        if (!manifest.manifests().keySet().equals(Set.copyOf(ROLES))) throw refuse(REFUSED_CONTENT);
        requireSorted(manifest.zeroPairs().stream().map(ZeroPair::exportId).toList());
        requireSorted(manifest.primaries().stream().map(item -> item.accessLog().toString()).toList());
        requireSorted(manifest.reserveExports().stream().map(Reserve::workflow).toList());
        requireSorted(manifest.costLedgers().stream().map(item -> item.ledger().toString()).toList());
        requireSorted(manifest.owner().candidateArms());
        requireSorted(manifest.owner().baselineArms());
        if (manifest.verification() != null) requireSorted(manifest.verification().workflowNames());
        for (Primary primary : manifest.primaries()) requirePrimary(primary);
        for (Reserve reserve : manifest.reserveExports()) {
            if ((reserve.exclusionsFile() == null) != (reserve.expectedExclusionsSha256() == null))
                throw refuse(REFUSED_CONTENT);
        }
        Set<String> logs = new HashSet<>();
        Set<Path> keys = new HashSet<>();
        for (Primary primary : manifest.primaries())
            if (!logs.add(primary.accessLog().toString()) || !keys.add(primary.key())) throw refuse(REFUSED_CONTENT);
        for (Reserve reserve : manifest.reserveExports())
            if (!logs.add(reserve.accessLog().toString()) || !keys.add(reserve.key())) throw refuse(REFUSED_CONTENT);
        Set<String> reserveWorkflows = new HashSet<>(
                manifest.reserveExports().stream().map(Reserve::workflow).toList());
        for (ZeroPair zero : manifest.zeroPairs())
            if (zero.exportId().startsWith(FreezeInventory.CLASS_B_RESERVE_PREFIX)
                    && !reserveWorkflows.add(zero.exportId().substring(
                            FreezeInventory.CLASS_B_RESERVE_PREFIX.length())))
                throw refuse(REFUSED_CONTENT);
        if (!manifest.reserves().keySet().equals(reserveWorkflows))
            throw refuse(REFUSED_CONTENT);
        Set<String> zeroIds = new HashSet<>();
        for (ZeroPair item : manifest.zeroPairs()) if (!zeroIds.add(item.exportId())) throw refuse(REFUSED_CONTENT);
    }

    private static void addIfPresent(List<String> digests, String digest) {
        if (digest != null) digests.add(digest);
    }

    private static void requireSorted(List<String> values) {
        for (int index = 1; index < values.size(); index++)
            if (values.get(index - 1).compareTo(values.get(index)) >= 0) throw refuse(REFUSED_CONTENT);
    }

    private static void requirePrimary(Primary primary) {
        boolean classA = CLASS_A.equals(primary.role());
        if (!classA && !CLASS_B_PRIMARY.equals(primary.role())) throw refuse(REFUSED_CONTENT);
        if (classA != (primary.classA() != null) || classA == (primary.classB() != null))
            throw refuse(REFUSED_CONTENT);
        if ((primary.exclusionsFile() == null) != (primary.expectedExclusionsSha256() == null))
            throw refuse(REFUSED_CONTENT);
        if (classA && primary.exclusionsFile() == null) throw refuse(REFUSED_CONTENT);
    }

    private static void collect(Object value, List<Path> paths) {
        if (value == null || value instanceof String || value instanceof Integer) return;
        if (value instanceof Path path) {
            paths.add(path);
        } else if (value instanceof Map<?, ?> map) {
            for (Object item : map.values()) collect(item, paths);
        } else if (value instanceof Collection<?> collection) {
            for (Object item : collection) collect(item, paths);
        } else if (value.getClass().isRecord()) {
            try {
                for (RecordComponent component : value.getClass().getRecordComponents())
                    collect(component.getAccessor().invoke(value), paths);
            } catch (ReflectiveOperationException exception) {
                throw refuse(REFUSED_SHAPE);
            }
        }
    }

    private static Path realRoot(Path repoRoot) {
        try {
            return repoRoot.toRealPath();
        } catch (IOException exception) {
            throw refuse(REFUSED_PATH);
        }
    }

    private static void requireCanonical(Path path, Path root, boolean insideTreeAllowed) {
        if (!path.isAbsolute()) throw refuse(REFUSED_PATH);
        for (Path segment : path) if ("..".equals(segment.toString()) || ".".equals(segment.toString()))
            throw refuse(REFUSED_PATH);
        Path real = canonical(path);
        if (!real.equals(path) || !path.equals(path.normalize())) throw refuse(REFUSED_PATH);
        if (!insideTreeAllowed && real.startsWith(root)) throw refuse(REFUSED_PATH);
    }

    /** The real path of the deepest existing ancestor plus the remaining names. */
    private static Path canonical(Path path) {
        try {
            Path ancestor = path;
            while (!Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) {
                ancestor = ancestor.getParent();
                if (ancestor == null) throw refuse(REFUSED_PATH);
            }
            return ancestor.toRealPath().resolve(ancestor.relativize(path)).normalize();
        } catch (IOException exception) {
            throw refuse(REFUSED_PATH);
        }
    }

    /** The manifests map of the five roles, as the composed classes take it. */
    static Map<String, Path> manifestsOf(Manifest manifest) {
        return Map.copyOf(manifest.manifests());
    }

    private static InvalidFrbRunManifest refuse(String message) { return new InvalidFrbRunManifest(message); }
}
