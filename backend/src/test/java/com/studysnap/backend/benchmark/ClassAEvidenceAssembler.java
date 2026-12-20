package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** File-backed, single-export class-A evidence assembly. */
final class ClassAEvidenceAssembler {
    private static final String PRIMARY = "classA.primary";
    private static final String PLAN = "classA.spotCheckPlan";
    private static final String PAID = "BASELINE_41";
    private static final String MINI = "BASELINE_MINI";
    private static final String HUMAN_FILE = "human.jsonl";
    private static final String SPOT = SeedStreamRegistry.SPOT_CHECK;
    private static final String PACKET_SUFFIX = ".jsonl";
    private static final String MANIFEST_ROLE_PREFIX = "manifest.";
    private static final String LONG_EXAM_PREFIX = "LONG_EXAM_";
    private static final String ROLE_FREEZE = "freeze";
    private static final String ROLE_PARAMETERS = "parameters";
    private static final String ROLE_MAPPING = "mapping";
    private static final String ROLE_PACKETS = "classA.packets";
    private static final String ROLE_SEAL = "classA.seal";
    private static final String ROLE_LOCK = "classA.lock";
    private static final String ROLE_P = "classA.scores.p";
    private static final String ROLE_S = "classA.scores.s";
    private static final String ROLE_H = "classA.scores.h";
    private static final String ROLE_DRAW = "classA.drawlog";
    private static final String ROLE_REGISTRY = "classA.registry";
    private static final String ROLE_EXCLUSIONS = "classA.exclusions";
    private static final String ROLE_EXPANSION_DECISION = "classA.expansionDecision";
    private static final String ROLE_FINDING_PREFIX = "classA.lock.finding.";
    private static final String F_STEMS = "stems";
    private static final String F_EXPANSION = "expansion";
    private static final String F_STEM = "stem";
    private static final String F_COUNT = "count";
    private static final String F_WORKFLOW = "workflow";
    private static final String F_PRIORITY = "stemPriority";
    private static final String F_INITIAL = "initialAllocation";
    private static final String F_CASE_ID = "caseId";
    private static final String F_SUBGROUP = "subgroup";
    private static final String F_QUESTION_COUNT = "requestedQuestionCount";
    private static final String ZERO_PAIR_ROLE_PREFIX = "zeroPair[";
    private static final String ZERO_PAIR_EXCLUSIONS_SUFFIX = "].exclusions";
    private static final String ZERO_PAIR_CLASS_B_PRIMARY = "CLASS_B_PRIMARY";
    private static final String ZERO_PAIR_CLASS_B_RESERVE_PREFIX = "CLASS_B_RESERVE:";
    private static final java.util.regex.Pattern ZERO_PAIR_ID =
            java.util.regex.Pattern.compile("CLASS_A:([A-Z0-9_]+)-([A-Z0-9_]+)");
    static final String ZERO_PAIR_FINDING_REASON =
            "Zero-pair class-A export: no pair was scored, so no expansion outcome exists";
    private static final String ZERO_PAIR_PLANNING_NOTE = "no pair scored; planning figure not applicable";
    private static final ObjectMapper PLAN_JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private ClassAEvidenceAssembler() {}

    static ClassAAssembly assemble(ClassASources sources) {
        require(sources);
        ClassAExport export = sources.export();
        SourceDigests.Builder digests = new SourceDigests.Builder(ClassAEvidenceAssembler::packetName,
                InvalidClassAAssembly::new);
        try {
            FreezeRecord freeze = digests.file(ROLE_FREEZE, sources.freezeFile(),
                    () -> FreezeRecord.load(sources.freezeFile()));
            FrozenGateParameters parameters = digests.file(ROLE_PARAMETERS, sources.parametersFile(),
                    () -> FrozenGateParameters.load(sources.parametersFile()));
            EvidenceMapping mapping = digests.file(ROLE_MAPPING, sources.mappingFile(),
                    () -> EvidenceMapping.load(sources.mappingFile()));
            if (!parameters.frbEnabled || !parameters.sha256.equals(freeze.parametersSha256())
                    || !mapping.sha256.equals(freeze.evidenceMappingSha256()))
                throw new InvalidClassAAssembly("Frozen parameters or mapping differ");
            Path manifestFile = pinned(sources, freeze, PRIMARY);
            Map<String, FrozenRow> all = digests.file(MANIFEST_ROLE_PREFIX + PRIMARY, manifestFile,
                    () -> manifest(manifestFile));
            Path planFile = pinned(sources, freeze, PLAN);
            SpotPlan plan = digests.file(MANIFEST_ROLE_PREFIX + PLAN, planFile,
                    () -> spotPlan(planFile));
            ArmKeySeal.Seal seal = digests.file(ROLE_SEAL, export.sealFile(),
                    () -> ArmKeySeal.load(export.sealFile()));
            LockRecord lock = digests.file(ROLE_LOCK, export.lockFile(),
                    () -> LockRecord.load(export.lockFile()));
            verifySealAndLock(export, sources, seal, lock);
            for (int i = 0; i < lock.findings().size(); i++) {
                LockRecord.Finding finding = lock.findings().get(i);
                digests.file(ROLE_FINDING_PREFIX + i,
                        export.pScores().getParent().resolve(finding.name()), () -> null);
            }
            ClassAPacketIndex index = digests.directory(ROLE_PACKETS, export.packetDirectory(),
                    () -> ClassAPacketIndex.load(export.packetDirectory()));
            PairMap pairs = digests.directory(ROLE_PACKETS, export.packetDirectory(),
                    () -> PairMap.fromPackets(export.packetDirectory()));
            Map<String, ClassAScoreFilesV2.ItemScores> scores = digests.file(ROLE_P, export.pScores(),
                    () -> ClassAScoreFilesV2.loadBlind(index, export.pScores(), export.sScores(),
                            export.hScores(), mapping));
            digests.file(ROLE_S, export.sScores(), () -> null);
            digests.file(ROLE_H, export.hScores(), () -> null);
            ReviewSets sets = ReviewSets.compute(pairs, scores, mapping);
            SeedStreamRegistry registry = digests.file(ROLE_REGISTRY, sources.seedRegistryFile(),
                    () -> SeedStreamRegistry.load(sources.seedRegistryFile()));
            List<DrawLog.Entry> entries = digests.file(ROLE_DRAW, sources.drawLogFile(),
                    () -> new DrawLog(sources.drawLogFile()).entries());
            Set<String> stems = seal.workflowStems();
            if (!workflowStems(all, plan.stems().keySet()).values().stream()
                    .flatMap(Set::stream).collect(java.util.stream.Collectors.toSet())
                    .equals(plan.stems().keySet()))
                throw new InvalidClassAAssembly("Spot-check plan includes a stem outside frozen manifest");
            if (stems.isEmpty() || !plan.stems().keySet().containsAll(stems)
                    || !sets.frameByStem().keySet().equals(stems))
                throw new InvalidClassAAssembly("Spot-check plan or packet stems differ from sealed export");
            for (ArmKeyAccess.KeyRow row : export.key().rows())
                if (!stems.contains(row.workflow()))
                    throw new InvalidClassAAssembly("Key row outside sealed export: " + row.caseId());
            Map<String, Integer> presentPlan = new LinkedHashMap<>();
            plan.stems().forEach((stem, count) -> {
                if (stems.contains(stem)) presentPlan.put(stem, count);
            });
            verifyDraws(entries, presentPlan, sets, pairs, registry, stems);
            Set<String> selected = new LinkedHashSet<>();
            entries.forEach(entry -> selected.addAll(entry.selectedPairIds()));
            Set<String> required = ReviewSets.reviewRequiredPairs(sets, selected);
            Map<String, QuestionStatus> statuses = new LinkedHashMap<>();
            for (var item : scores.values())
                statuses.put(item.id(), FinalStatus.of(item, mapping, required.contains(pairs.pairOf(item.id()))));
            Set<String> absentStems = new HashSet<>(plan.stems().keySet());
            absentStems.removeAll(stems);
            Map<String, Set<String>> frozenWorkflowStems = workflowStems(all, plan.stems().keySet());
            Map<String, Set<String>> presentWorkflowStems = workflowStems(all, stems);
            Map<String, ExpansionObligation.Disclosure> obligations = ExpansionObligation.verify(plan,
                    frozenWorkflowStems, pairs, sets, statuses, entries, registry, absentStems);
            Path decisionFile = export.pScores().getParent().resolve(ExpansionDecision.FILE_NAME);
            ExpansionDecision.Declared declared = ExpansionDecision.Declared.NONE;
            if (Files.exists(decisionFile)) {
                LockRecord.Finding decisionFinding = lock.findings().stream()
                        .filter(finding -> finding.name().equals(ExpansionDecision.FILE_NAME))
                        .findFirst().orElseThrow(() -> new InvalidExpansionDecision(
                                "Decision file is not a lock finding"));
                if (!decisionFinding.sha256().equals(FreezeRecord.sha256(decisionFile)))
                    throw new InvalidExpansionDecision("Decision finding hash differs");
                ExpansionDecision.Context decisionContext = new ExpansionDecision.Context(decisionFile,
                        sources.freezeFile(), sources.parametersFile(), export.sealFile(),
                        sources.drawLogFile(), sources.seedRegistryFile());
                declared = ExpansionDecision.verify(decisionContext, statuses, pairs, sets, entries,
                        presentWorkflowStems, Set.of(decisionFile));
                digests.file(ROLE_EXPANSION_DECISION, decisionFile, () -> null);
            }
            Set<String> excludedScopeIds = export.key().placement() != null
                    ? export.key().placement().excluded().stream().map(PlacementSidecar.Excluded::caseId)
                            .collect(java.util.stream.Collectors.toSet())
                    : AdjudicatedConverter.exclusions(export.exclusionsFileOrNull(),
                            export.expectedExclusionsSha256OrNull()).keySet();
            Scope scope = scope(all, freeze, export.key(), stems, excludedScopeIds);
            if (export.exclusionsFileOrNull() != null)
                digests.file(ROLE_EXCLUSIONS, export.exclusionsFileOrNull(), () -> null);
            AdjudicatedLoaded facts = AdjudicatedConverter.classAWithDeclaredPending(export.key(), Map.copyOf(statuses), pairs,
                    stems, scope.ids(), new AdjudicatedConverter.Exclusions(export.exclusionsFileOrNull(),
                            export.expectedExclusionsSha256OrNull()), scope.widths(), declared);
            PlacementSidecar.Reveal placement = export.key().placement();
            if (placement != null) {
                Map<String, String> sealedExclusions = new LinkedHashMap<>();
                for (PlacementSidecar.Excluded row : placement.excluded())
                    sealedExclusions.put(row.caseId(), row.reason());
                Set<String> sealedGroups = new HashSet<>();
                for (PlacementSidecar.Group group : placement.groups()) sealedGroups.add(group.groupKey());
                if (!facts.excludedReasons().equals(sealedExclusions) || !sealedGroups.equals(stems))
                    throw new InvalidClassAAssembly("Exclusions or groups differ from sealed placement");
            }
            digests.file(ROLE_FREEZE, sources.freezeFile(), () -> null);
            digests.file(ROLE_PARAMETERS, sources.parametersFile(), () -> null);
            digests.file(ROLE_MAPPING, sources.mappingFile(), () -> null);
            digests.file(MANIFEST_ROLE_PREFIX + PRIMARY, manifestFile, () -> null);
            digests.file(MANIFEST_ROLE_PREFIX + PLAN, planFile, () -> null);
            digests.directory(ROLE_PACKETS, export.packetDirectory(), () -> null);
            digests.file(ROLE_SEAL, export.sealFile(), () -> null);
            digests.file(ROLE_LOCK, export.lockFile(), () -> null);
            digests.file(ROLE_P, export.pScores(), () -> null);
            digests.file(ROLE_S, export.sScores(), () -> null);
            digests.file(ROLE_H, export.hScores(), () -> null);
            digests.file(ROLE_DRAW, sources.drawLogFile(), () -> null);
            digests.file(ROLE_REGISTRY, sources.seedRegistryFile(), () -> null);
            if (export.exclusionsFileOrNull() != null)
                digests.file(ROLE_EXCLUSIONS, export.exclusionsFileOrNull(), () -> null);
            if (Files.exists(decisionFile))
                digests.file(ROLE_EXPANSION_DECISION, decisionFile, () -> null);
            for (int i = 0; i < lock.findings().size(); i++) {
                LockRecord.Finding finding = lock.findings().get(i);
                digests.file(ROLE_FINDING_PREFIX + i,
                        export.pScores().getParent().resolve(finding.name()), () -> null);
            }
            pinned(sources, freeze, PRIMARY);
            pinned(sources, freeze, PLAN);
            verifySealAndLock(export, sources, seal, lock);
            return new ClassAAssembly(facts, Map.copyOf(statuses), pairs, sets, required,
                    List.copyOf(entries), digests.build(), obligations, declared);
        } catch (IOException exception) {
            throw new InvalidClassAAssembly("Cannot read class-A assembly source", exception);
        }
    }

    /**
     * Key-free assembly of a declared zero-pair class-A export (ENG-25c-1b). No arm key, seal, lock or score
     * file exists for it: the facts are empty, every frozen scope case is excluded with the file's reason, and
     * each scope workflow gets an UNSUPPLIED expansion finding. The scope is derived from the pinned manifest
     * and the freeze's reference-arm mapping, never from the exclusions file; the file must equal it.
     */
    static ZeroPairAssembly assembleZeroPair(ZeroPairSources sources) {
        if (sources == null || sources.freezeFile() == null || sources.parametersFile() == null
                || sources.mappingFile() == null || sources.manifests() == null || sources.declaration() == null
                || sources.declaration().exportId() == null || sources.declaration().exclusionsFile() == null
                || sources.declaration().expectedExclusionsSha256() == null)
            throw new InvalidClassAAssembly("Complete zero-pair sources required");
        ZeroPairExports.Declaration declaration = sources.declaration();
        String id = declaration.exportId();
        String reference = zeroPairReference(id);
        SourceDigests.Builder digests = new SourceDigests.Builder(ClassAEvidenceAssembler::packetName,
                InvalidClassAAssembly::new);
        try {
            FreezeRecord freeze = digests.file(ROLE_FREEZE, sources.freezeFile(),
                    () -> FreezeRecord.load(sources.freezeFile()));
            FrozenGateParameters parameters = digests.file(ROLE_PARAMETERS, sources.parametersFile(),
                    () -> FrozenGateParameters.load(sources.parametersFile()));
            EvidenceMapping mapping = digests.file(ROLE_MAPPING, sources.mappingFile(),
                    () -> EvidenceMapping.load(sources.mappingFile()));
            if (!parameters.frbEnabled || !parameters.sha256.equals(freeze.parametersSha256())
                    || !mapping.sha256.equals(freeze.evidenceMappingSha256()))
                throw new InvalidClassAAssembly("Frozen parameters or mapping differ");
            if (freeze.placementCommitments() == null || !freeze.placementCommitments().containsKey(id))
                throw new InvalidClassAAssembly("Zero-pair export id is not committed in the freeze");
            if (freeze.arms().get(PAID) == null || freeze.arms().get(MINI) == null)
                throw new InvalidClassAAssembly("Freeze lacks a reference arm");
            Path manifestFile = pinned(sources.manifests(), freeze, PRIMARY);
            Map<String, FrozenRow> all = digests.file(MANIFEST_ROLE_PREFIX + PRIMARY, manifestFile,
                    () -> manifest(manifestFile));
            Path planFile = pinned(sources.manifests(), freeze, PLAN);
            digests.file(MANIFEST_ROLE_PREFIX + PLAN, planFile, () -> spotPlan(planFile));
            Map<String, Integer> widths = new LinkedHashMap<>();
            Set<String> workflows = new java.util.TreeSet<>();
            all.forEach((caseId, row) -> {
                String mapped = freeze.arms().get(PAID).workflows().contains(row.workflow()) ? PAID : MINI;
                if (mapped.equals(reference)) {
                    widths.put(caseId, row.width());
                    workflows.add(row.workflow());
                }
            });
            if (widths.isEmpty()) throw new InvalidClassAAssembly("Zero-pair export has no frozen scope");
            String role = zeroPairExclusionsRole(id);
            Map<String, String> reasons = digests.file(role, declaration.exclusionsFile(),
                    () -> AdjudicatedConverter.exclusions(declaration.exclusionsFile(),
                            declaration.expectedExclusionsSha256()));
            if (!reasons.keySet().equals(widths.keySet()))
                throw new InvalidClassAAssembly("Zero-pair exclusions differ from the frozen reference-arm scope");
            digests.file(ROLE_FREEZE, sources.freezeFile(), () -> null);
            digests.file(ROLE_PARAMETERS, sources.parametersFile(), () -> null);
            digests.file(ROLE_MAPPING, sources.mappingFile(), () -> null);
            digests.file(MANIFEST_ROLE_PREFIX + PRIMARY, manifestFile, () -> null);
            digests.file(MANIFEST_ROLE_PREFIX + PLAN, planFile, () -> null);
            digests.file(role, declaration.exclusionsFile(), () -> null);
            pinned(sources.manifests(), freeze, PRIMARY);
            pinned(sources.manifests(), freeze, PLAN);
            AdjudicatedLoaded facts = new AdjudicatedLoaded(Map.of(), widths.keySet(), widths, reasons);
            Map<String, ExpansionOutcomes.Finding> findings = new LinkedHashMap<>();
            for (String workflow : workflows) findings.put(workflow, unsuppliedFinding(workflow));
            return new ZeroPairAssembly(facts, digests.build(), findings, declaration, Set.copyOf(workflows));
        } catch (IOException exception) {
            throw new InvalidClassAAssembly("Cannot read zero-pair assembly source", exception);
        }
    }

    static String zeroPairExclusionsRole(String exportId) {
        return ZERO_PAIR_ROLE_PREFIX + exportId + ZERO_PAIR_EXCLUSIONS_SUFFIX;
    }

    private static ExpansionOutcomes.Finding unsuppliedFinding(String workflow) {
        return new ExpansionOutcomes.Finding(workflow, null, false, ZERO_PAIR_FINDING_REASON, null, false,
                Set.of(), List.of(), List.of(), List.of(), 0, 0, ExpansionDecision.PREREGISTERED_EXPANSION_CAP_MINUTES,
                false, false, false, null, ZERO_PAIR_PLANNING_NOTE);
    }

    private static String zeroPairReference(String id) {
        if (ZERO_PAIR_CLASS_B_PRIMARY.equals(id) || id != null && id.startsWith(ZERO_PAIR_CLASS_B_RESERVE_PREFIX))
            throw new InvalidClassAAssembly(ZeroPairExports.NOT_SUPPORTED);
        java.util.regex.Matcher matcher = id == null ? null : ZERO_PAIR_ID.matcher(id);
        if (matcher == null || !matcher.matches())
            throw new InvalidClassAAssembly("Zero-pair export id is not a class-A export id");
        boolean leftReference = PAID.equals(matcher.group(1)) || MINI.equals(matcher.group(1));
        boolean rightReference = PAID.equals(matcher.group(2)) || MINI.equals(matcher.group(2));
        if (leftReference == rightReference)
            throw new InvalidClassAAssembly("Zero-pair export id must name exactly one frozen reference arm");
        return leftReference ? matcher.group(1) : matcher.group(2);
    }

    private static void require(ClassASources sources) {
        if (sources == null || sources.freezeFile() == null || sources.parametersFile() == null
                || sources.mappingFile() == null || sources.manifests() == null || sources.export() == null
                || sources.drawLogFile() == null || sources.seedRegistryFile() == null)
            throw new InvalidClassAAssembly("Complete class-A sources required");
        ClassAExport export = sources.export();
        if (export.packetDirectory() == null || export.pScores() == null || export.sScores() == null
                || export.hScores() == null || export.key() == null || export.sealFile() == null
                || export.lockFile() == null || export.pScores().getParent() == null
                || (export.exclusionsFileOrNull() == null) != (export.expectedExclusionsSha256OrNull() == null))
            throw new InvalidClassAAssembly("Complete class-A export required");
        Path directory = export.pScores().toAbsolutePath().normalize().getParent();
        Set<String> names = new HashSet<>();
        for (Path path : List.of(export.pScores(), export.sScores(), export.hScores(),
                sources.drawLogFile(), sources.seedRegistryFile())) {
            if (!directory.equals(path.toAbsolutePath().normalize().getParent())
                    || !names.add(path.getFileName().toString()))
                throw new InvalidClassAAssembly("Findings must have distinct names in one directory");
        }
        if (!HUMAN_FILE.equals(export.hScores().getFileName().toString()))
            throw new InvalidClassAAssembly("Human finding filename differs from required convention");
    }

    private static boolean packetName(String name) {
        if (!name.endsWith(PACKET_SUFFIX)) return false;
        String stem = name.substring(0, name.length() - PACKET_SUFFIX.length());
        if (stem.startsWith(LONG_EXAM_PREFIX))
            return java.util.Arrays.stream(ClassACaseManifest.Subgroup.values())
                    .anyMatch(group -> stem.equals(LONG_EXAM_PREFIX + group.name()));
        return java.util.Arrays.stream(ClassACaseManifest.Workflow.values())
                .anyMatch(workflow -> stem.equals(workflow.name())
                        || stem.equals(Stage1RunPlan.workflowName(workflow.name())));
    }

    private static Path pinned(ClassASources sources, FreezeRecord freeze, String role) throws IOException {
        return pinned(sources.manifests(), freeze, role);
    }

    private static Path pinned(Map<String, Path> manifests, FreezeRecord freeze, String role) throws IOException {
        Path path = manifests.get(role);
        if (path == null || !FreezeRecord.sha256(path).equals(freeze.manifests().get(path.toAbsolutePath().toString())))
            throw new InvalidClassAAssembly("Unpinned class-A manifest: " + role);
        return path;
    }

    private record FrozenRow(String workflow, String stem, int width) {}
    private record Scope(Set<String> ids, Map<String, Integer> widths) {}
    record ExpansionPlan(List<String> stemPriority, Map<String, Integer> initialAllocation) {}
    record SpotPlan(Map<String, Integer> stems, Map<String, ExpansionPlan> expansion) {}

    private static Map<String, Set<String>> workflowStems(Map<String, FrozenRow> all, Set<String> stems) {
        Map<String, Set<String>> result = new LinkedHashMap<>();
        for (FrozenRow row : all.values()) if (stems.contains(row.stem()))
            result.computeIfAbsent(row.workflow(), ignored -> new LinkedHashSet<>()).add(row.stem());
        return result;
    }

    /** Narrow, key-free baseline scope check; the production call also accounts for sealed exclusions. */
    static void requireBaselineStemScope(Path manifestFile, FreezeRecord freeze,
                                         String baseline, Set<String> stems) throws IOException {
        requireBaselineStemScope(manifest(manifestFile), freeze, baseline, stems, Set.of());
    }

    private static void requireBaselineStemScope(Map<String, FrozenRow> all, FreezeRecord freeze,
                                                  String baseline, Set<String> stems, Set<String> excludedIds) {
        Set<String> expected = new HashSet<>();
        Set<String> accounted = new HashSet<>(stems);
        for (String id : excludedIds) {
            FrozenRow row = all.get(id);
            if (row != null) accounted.add(row.stem());
        }
        all.values().forEach(row -> {
            String mapped = freeze.arms().get(PAID).workflows().contains(row.workflow()) ? PAID : MINI;
            if (mapped.equals(baseline)) expected.add(row.stem());
        });
        if (expected.isEmpty() || !expected.equals(accounted))
            throw new InvalidClassAAssembly("Export stems differ from frozen baseline scope");
    }

    static Map<String, Set<String>> workflowStems(Path manifestFile, Set<String> stems) throws IOException {
        return workflowStems(manifest(manifestFile), stems);
    }

    private static Map<String, FrozenRow> manifest(Path path) throws IOException {
        Map<String, FrozenRow> result = new LinkedHashMap<>();
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            JsonNode row = IntegritySupport.JSON.readTree(line);
            if (row == null || !row.isObject() || !row.path(F_CASE_ID).isTextual()
                    || !row.path(F_WORKFLOW).isTextual() || !row.path(F_QUESTION_COUNT).isInt())
                throw new InvalidClassAAssembly("Malformed class-A manifest row");
            String id = row.path(F_CASE_ID).asText();
            String workflow = Stage1RunPlan.workflowName(row.path(F_WORKFLOW).asText());
            String subgroup = row.path(F_SUBGROUP).isTextual() ? row.path(F_SUBGROUP).asText() : null;
            String stem = workflow + (subgroup == null ? "" : "_" + subgroup);
            int width = row.path(F_QUESTION_COUNT).asInt();
            if (id.isBlank() || width < 1 || !packetName(stem + PACKET_SUFFIX)
                    || result.putIfAbsent(id, new FrozenRow(workflow, stem, width)) != null)
                throw new InvalidClassAAssembly("Invalid or duplicate class-A frozen case");
        }
        if (result.isEmpty()) throw new InvalidClassAAssembly("Empty class-A manifest");
        return Map.copyOf(result);
    }

    static SpotPlan spotPlan(Path path) throws IOException {
        JsonNode root = PLAN_JSON.readTree(Files.readAllBytes(path));
        if (root == null || !root.isObject() || root.size() != 2 || !root.path(F_STEMS).isArray()
                || !root.path(F_EXPANSION).isArray())
            throw new InvalidClassAAssembly("Malformed spot-check plan");
        Map<String, Integer> result = new LinkedHashMap<>();
        for (JsonNode row : root.path(F_STEMS)) {
            if (!row.isObject() || row.size() != 2 || !row.path(F_STEM).isTextual()
                    || !row.path(F_COUNT).isInt() || row.path(F_COUNT).asInt() < 1
                    || result.putIfAbsent(row.path(F_STEM).asText(), row.path(F_COUNT).asInt()) != null)
                throw new InvalidClassAAssembly("Invalid spot-check plan stem");
        }
        if (result.isEmpty()) throw new InvalidClassAAssembly("Empty spot-check plan");
        Map<String, ExpansionPlan> expansion = new LinkedHashMap<>();
        for (JsonNode row : root.path(F_EXPANSION)) {
            if (!row.isObject() || row.size() != 3 || !row.path(F_WORKFLOW).isTextual()
                    || !row.path(F_PRIORITY).isArray() || !row.path(F_INITIAL).isObject())
                throw new InvalidClassAAssembly("Malformed expansion plan workflow");
            List<String> priority = new ArrayList<>();
            for (JsonNode stem : row.path(F_PRIORITY)) {
                if (!stem.isTextual() || stem.asText().isBlank())
                    throw new InvalidClassAAssembly("Invalid expansion priority");
                priority.add(stem.asText());
            }
            Map<String, Integer> initial = new LinkedHashMap<>();
            var fields = row.path(F_INITIAL).fields();
            while (fields.hasNext()) {
                var field = fields.next();
                if (!field.getValue().isInt() || field.getValue().asInt() < 0)
                    throw new InvalidClassAAssembly("Invalid expansion allocation value");
                initial.put(field.getKey(), field.getValue().asInt());
            }
            if (priority.isEmpty() || new HashSet<>(priority).size() != priority.size()
                    || !initial.keySet().equals(new HashSet<>(priority))
                    || initial.values().stream().mapToLong(Integer::longValue).sum() != ExpansionObligation.K_REQ
                    || expansion.putIfAbsent(row.path(F_WORKFLOW).asText(),
                            new ExpansionPlan(List.copyOf(priority), Map.copyOf(initial))) != null)
                throw new InvalidClassAAssembly("Invalid expansion plan workflow");
        }
        if (expansion.isEmpty()) throw new InvalidClassAAssembly("Empty expansion plan");
        return new SpotPlan(Map.copyOf(result), Map.copyOf(expansion));
    }

    private static Scope scope(Map<String, FrozenRow> all, FreezeRecord freeze,
            ArmKeyAccess.OpenedKey opened, Set<String> stems, Set<String> excluded) {
        Set<String> labels = new HashSet<>();
        opened.rows().forEach(row -> labels.add(row.arm()));
        String baseline = labels.contains(PAID) ? PAID : MINI;
        if (!labels.contains(baseline) || labels.size() != 2 || labels.contains(PAID) && labels.contains(MINI)
                || freeze.arms().get(PAID) == null || freeze.arms().get(MINI) == null)
            throw new InvalidClassAAssembly("Export must contain one frozen baseline and one candidate arm");
        if (labels.stream().anyMatch(label -> !freeze.arms().containsKey(label)))
            throw new InvalidClassAAssembly("Export arm is absent from freeze");
        Set<String> ids = new LinkedHashSet<>();
        Map<String, Integer> widths = new LinkedHashMap<>();
        all.forEach((id, row) -> {
            String mapped = freeze.arms().get(PAID).workflows().contains(row.workflow()) ? PAID : MINI;
            if (mapped.equals(baseline)) {
                ids.add(id);
                widths.put(id, row.width());
            }
        });
        requireBaselineStemScope(all, freeze, baseline, stems, excluded);
        return new Scope(Set.copyOf(ids), Map.copyOf(widths));
    }

    private static void verifySealAndLock(ClassAExport export, ClassASources sources,
            ArmKeySeal.Seal seal, LockRecord lock) throws IOException {
        ArmKeySeal.verifyPackets(export.packetDirectory(), seal);
        if (lock.kind() != LockRecord.Kind.PRIMARY
                || !lock.sealSha256().equals(FreezeRecord.sha256(export.sealFile()))
                || !lock.armKeySha256().equals(seal.armKeySha256())
                || !lock.packetFiles().equals(seal.packetFiles().stream()
                    .map(packet -> new LockRecord.PacketDigest(packet.name(), packet.sha256())).toList())
                || !Set.copyOf(lock.workflows()).equals(seal.workflowStems()))
            throw new InvalidClassAAssembly("Class-A lock differs from sealed export");
        Path directory = export.pScores().getParent();
        LockRecord.verifyFindingsUnchanged(lock, directory);
        for (Path path : List.of(export.pScores(), export.sScores(), export.hScores(),
                sources.drawLogFile(), sources.seedRegistryFile())) {
            LockRecord.Finding finding = lock.findings().stream()
                    .filter(item -> item.name().equals(path.getFileName().toString())).findFirst().orElse(null);
            if (finding == null || !finding.sha256().equals(FreezeRecord.sha256(path)))
                throw new InvalidClassAAssembly("Class-A finding differs from lock");
        }
    }

    static void verifyDraws(List<DrawLog.Entry> entries, Map<String, Integer> plan,
            ReviewSets sets, PairMap pairs, SeedStreamRegistry registry, Set<String> stems) throws IOException {
        if (!plan.keySet().equals(stems))
            throw new InvalidClassAAssembly("Spot-check plan stems differ from export");
        Map<String, Integer> spotCount = new HashMap<>();
        Set<String> spotSelections = new HashSet<>();
        for (DrawLog.Entry entry : entries) {
            if (!entry.registrySha256().equals(registry.sha256()))
                throw new InvalidClassAAssembly("Draw registry SHA-256 differs");
            if (entry.purpose().equals(SPOT)) spotSelections.addAll(entry.selectedPairIds());
        }
        for (DrawLog.Entry entry : entries) {
            if (!stems.contains(entry.workflow()))
                throw new InvalidClassAAssembly("Extra draw entry outside export");
            Set<String> frame = sets.frameByStem().get(entry.workflow());
            if (!registry.isDeclared(entry.workflow(), entry.purpose(), entry.round()))
                throw new InvalidClassAAssembly("Draw stream not declared in registry");
            if (entry.purpose().equals(SPOT)) {
                if (entry.round() != 1 || entry.count() != plan.get(entry.workflow())
                        || spotCount.putIfAbsent(entry.workflow(), 1) != null)
                    throw new InvalidClassAAssembly("Spot-check draw differs from frozen plan");
                Path replayFile = Files.createTempFile("class-a-draw-replay-", PACKET_SUFFIX);
                try {
                    Files.delete(replayFile);
                    DrawLog.Entry replay = PairSampler.draw(registry, new DrawLog(replayFile), pairs,
                            entry.workflow(), SPOT, entry.round(), new ArrayList<>(frame),
                            entry.count(), entry.clockUtc());
                    if (!entry.frameSha256().equals(replay.frameSha256())
                            || entry.frameSize() != replay.frameSize()
                            || !entry.selectedPairIds().equals(replay.selectedPairIds())
                            || entry.exhausted() != replay.exhausted())
                        throw new InvalidClassAAssembly("Spot-check draw replay differs");
                } finally { Files.deleteIfExists(replayFile); }
            } else if (!frame.containsAll(entry.selectedPairIds())
                    || !java.util.Collections.disjoint(spotSelections, entry.selectedPairIds()))
                throw new InvalidClassAAssembly("Expansion draw outside provable frame");
        }
        if (!spotCount.keySet().equals(stems))
            throw new InvalidClassAAssembly("Missing frozen spot-check draw");
    }
}

record ClassASources(Path freezeFile, Path parametersFile, Path mappingFile,
        Map<String, Path> manifests, ClassAExport export, Path drawLogFile, Path seedRegistryFile) {}
record ClassAExport(Path packetDirectory, Path pScores, Path sScores, Path hScores,
        ArmKeyAccess.OpenedKey key, Path sealFile, Path lockFile,
        Path exclusionsFileOrNull, String expectedExclusionsSha256OrNull) {}
/** The key-free sources of one declared zero-pair class-A export (ENG-25c-1b). */
record ZeroPairSources(Path freezeFile, Path parametersFile, Path mappingFile, Map<String, Path> manifests,
        ZeroPairExports.Declaration declaration) {}
/** The assembled zero-pair part: empty facts, the scope as exclusions, and unsupplied expansion findings. */
record ZeroPairAssembly(AdjudicatedLoaded facts, SourceDigests digests,
        Map<String, ExpansionOutcomes.Finding> findings, ZeroPairExports.Declaration declaration,
        Set<String> workflows) {
    ZeroPairAssembly {
        if (facts == null || digests == null || findings == null || declaration == null || workflows == null)
            throw new InvalidClassAAssembly("Incomplete zero-pair assembly");
        findings = Map.copyOf(findings);
        workflows = Set.copyOf(workflows);
    }
}
record ClassAAssembly(AdjudicatedLoaded facts, Map<String, QuestionStatus> statuses, PairMap pairs,
        ReviewSets sets, Set<String> reviewRequiredPairs, List<DrawLog.Entry> drawEntries, SourceDigests digests,
        Map<String, ExpansionObligation.Disclosure> expansionObligations, ExpansionDecision.Declared declared) {
    ClassAAssembly(AdjudicatedLoaded facts, Map<String, QuestionStatus> statuses, PairMap pairs,
            ReviewSets sets, Set<String> reviewRequiredPairs, List<DrawLog.Entry> drawEntries, SourceDigests digests) {
        this(facts, statuses, pairs, sets, reviewRequiredPairs, drawEntries, digests, Map.of(),
                ExpansionDecision.Declared.NONE);
    }
    ClassAAssembly(AdjudicatedLoaded facts, Map<String, QuestionStatus> statuses, PairMap pairs,
            ReviewSets sets, Set<String> reviewRequiredPairs, List<DrawLog.Entry> drawEntries, SourceDigests digests,
            Map<String, ExpansionObligation.Disclosure> expansionObligations) {
        this(facts, statuses, pairs, sets, reviewRequiredPairs, drawEntries, digests,
                expansionObligations, ExpansionDecision.Declared.NONE);
    }
    ClassAAssembly {
        statuses = Map.copyOf(statuses);
        reviewRequiredPairs = Set.copyOf(reviewRequiredPairs);
        drawEntries = List.copyOf(drawEntries);
        expansionObligations = Map.copyOf(expansionObligations);
        if (declared == null) throw new InvalidExpansionDecision("Verified declaration required");
    }
}
final class InvalidClassAAssembly extends RuntimeException {
    InvalidClassAAssembly(String message) { super(message); }
    InvalidClassAAssembly(String message, Throwable cause) { super(message, cause); }
}
