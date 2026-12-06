package com.studysnap.backend.benchmark;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Owner-attended, key-free locks. The seal and lock operators compose the existing validators.
 * A lock hashes findings at the owner's chosen instant; it cannot attest to honest or complete
 * human review beyond those validators. A second path can lock changed findings. Later key opening
 * and assembly verify the selected lock; noting anchors and opening the key are the irreversible steps.
 * Sol is unsupported. A partial record from IntegritySupport's two writes blocks retry at that path:
 * use a new path. Keep each seal and lock in a leaf directory that is no future store's ancestor.
 *
 * Common properties: repo, mode, freeze, freezeSha256, seal, packets, findingsDir, confirm.
 * Primary modes add lock. Class A adds manifest, plan, registry, drawLog, pScores, sScores,
 * hScores, mapping, parameters. Class B adds scores, scorers, parameters. Reserve adds
 * lockForPrimaryOpening, lockForReserveOpening, reserveDecisionRecord, workflow,
 * reservePackets, reserveScores, scorers, parameters, mapping, primaryPackets, primarySeal,
 * primaryScores, primaryLock. In reserve mode lock equals lockForPrimaryOpening.
 * Every path is absolute, normalized and has no dot-dot. Its real path, computed from the
 * deepest existing ancestor and remaining names, must be outside the real git working tree.
 * Keep the original spelling for freeze keys and validator inputs.
 */
final class LockOperator {
    static final class InvalidLockOperation extends RuntimeException {
        InvalidLockOperation(String message) { super(message); }
    }
    @FunctionalInterface interface LockCreator {
        LockRecord create(Path file, LockRecord.Kind kind, Set<String> workflows,
                List<Path> findings, ArmKeySeal.Seal seal, Path sealFile,
                LockRecord.FindingsValidator validator, String utc);
    }
    private static final String PREFIX = "lock.operator.";
    private static final String MODE_A = "lock-class-a";
    private static final String MODE_B_PRIMARY = "lock-class-b-primary";
    private static final String MODE_RESERVE = "lock-reserve";
    private static final String P_REPO = "repo";
    private static final String P_MODE = "mode";
    private static final String P_FREEZE = "freeze";
    private static final String P_FREEZE_SHA256 = "freezeSha256";
    private static final String P_SEAL = "seal";
    private static final String P_PACKETS = "packets";
    private static final String P_FINDINGS_DIR = "findingsDir";
    private static final String P_LOCK = "lock";
    private static final String P_LOCK_FOR_PRIMARY_OPENING = "lockForPrimaryOpening";
    private static final String P_LOCK_FOR_RESERVE_OPENING = "lockForReserveOpening";
    private static final String P_CONFIRM = "confirm";
    private static final String P_MANIFEST = "manifest";
    private static final String P_PLAN = "plan";
    private static final String P_REGISTRY = "registry";
    private static final String P_DRAW_LOG = "drawLog";
    private static final String P_P_SCORES = "pScores";
    private static final String P_S_SCORES = "sScores";
    private static final String P_H_SCORES = "hScores";
    private static final String P_MAPPING = "mapping";
    private static final String P_PARAMETERS = "parameters";
    private static final String P_SCORES = "scores";
    private static final String P_SCORERS = "scorers";
    private static final String P_RESERVE_DECISION_RECORD = "reserveDecisionRecord";
    private static final String P_WORKFLOW = "workflow";
    private static final String P_RESERVE_PACKETS = "reservePackets";
    private static final String P_RESERVE_SCORES = "reserveScores";
    private static final String P_PRIMARY_PACKETS = "primaryPackets";
    private static final String P_PRIMARY_SEAL = "primarySeal";
    private static final String P_PRIMARY_SCORES = "primaryScores";
    private static final String P_PRIMARY_LOCK = "primaryLock";
    private static final String REFUSED = "lock refused";
    private static final String ORPHAN = "a partial record exists at the chosen path; use a new path";
    private static final String ONE_RESERVE = "exactly one lock exists: RESERVE";
    private static final String JSONL = ".jsonl";
    private LockOperator() {}

    static void run(Map<String, String> properties, PrintStream out, LockCreator creator, Clock clock) {
        String mode = properties.getOrDefault(P_MODE, "");
        String step = Set.of(MODE_A, MODE_B_PRIMARY, MODE_RESERVE).contains(mode)
                ? mode : P_LOCK;
        int created = 0;
        Path current = null;
        Path second = null;
        try {
            if (!Set.of(MODE_A, MODE_B_PRIMARY, MODE_RESERVE).contains(mode))
                throw new InvalidLockOperation(REFUSED);
            Path repo = path(properties, P_REPO, null);
            Path freezeFile = path(properties, P_FREEZE, repo);
            Path sealFile = path(properties, P_SEAL, repo);
            Path packets = path(properties, P_PACKETS, repo);
            Path findingsDir = path(properties, P_FINDINGS_DIR, repo);
            String freezeHash = required(properties, P_FREEZE_SHA256);
            if (!IntegritySupport.digest(freezeHash) || !freezeHash.equals(FreezeRecord.sha256(freezeFile)))
                throw new InvalidLockOperation(REFUSED);
            FreezeRecord freeze = FreezeRecord.load(freezeFile);
            unchangedFreeze(freezeFile, freezeHash);
            ArmKeySeal.Seal seal = ArmKeySeal.load(sealFile);
            String workflow = mode.equals(MODE_RESERVE) ? required(properties, P_WORKFLOW) : null;
            String exportId = mode.equals(MODE_A) ? seal.placementExportId()
                    : mode.equals(MODE_B_PRIMARY) ? "CLASS_B_PRIMARY"
                    : "CLASS_B_RESERVE:" + workflow;
            if (exportId == null || seal.placementCommitmentSha256() == null
                    || freeze.placementCommitments() == null
                    || !seal.placementCommitmentSha256().equals(freeze.placementCommitments().get(exportId))
                    || !exportId.equals(seal.placementExportId()))
                throw new InvalidLockOperation(REFUSED);
            ArmKeySeal.verifyPackets(packets, seal);
            if (!Files.isDirectory(findingsDir) || real(findingsDir).startsWith(real(packets))
                    || real(packets).startsWith(real(findingsDir)))
                throw new InvalidLockOperation(REFUSED);
            Path first = mode.equals(MODE_RESERVE) ? path(properties, P_LOCK_FOR_PRIMARY_OPENING, repo)
                    : path(properties, P_LOCK, repo);
            second = mode.equals(MODE_RESERVE) ? path(properties, P_LOCK_FOR_RESERVE_OPENING, repo) : null;
            if (second != null && !path(properties, P_LOCK, repo).equals(first))
                throw new InvalidLockOperation(REFUSED);
            if (second != null && second.equals(first)) throw new InvalidLockOperation(REFUSED);
            String stem = stem(first);
            String confirmationId = workflow == null ? exportId : workflow;
            if (!(confirmationId + "-" + stem).equals(required(properties, P_CONFIRM)))
                throw new InvalidLockOperation(REFUSED);
            absent(first);
            if (second != null) absent(second);
            Instant now = clock.instant();
            if (!now.isAfter(IntegritySupport.utc(seal.sealedAtUtc())))
                throw new InvalidLockOperation(REFUSED);
            Set<String> workflows = seal.workflowStems();
            LockRecord.FindingsValidator validator;
            List<Path> findings;
            if (mode.equals(MODE_A)) {
                Path manifest = path(properties, P_MANIFEST, repo);
                Path plan = path(properties, P_PLAN, repo);
                Path registry = path(properties, P_REGISTRY, repo);
                Path drawLog = path(properties, P_DRAW_LOG, repo);
                Path p = path(properties, P_P_SCORES, repo);
                Path s = path(properties, P_S_SCORES, repo);
                Path h = path(properties, P_H_SCORES, repo);
                Path mappingFile = path(properties, P_MAPPING, repo);
                Path parameters = path(properties, P_PARAMETERS, repo);
                if (!Files.isRegularFile(manifest) || !Files.isRegularFile(plan))
                    throw new InvalidLockOperation(REFUSED);
                if (!FreezeRecord.sha256(parameters).equals(freeze.parametersSha256()))
                    throw new InvalidLockOperation(REFUSED);
                Path decision = p.getParent().resolve(ExpansionDecision.FILE_NAME);
                findings = new ArrayList<>(List.of(p, s, h, drawLog, registry));
                if (Files.exists(decision)) findings.add(decision);
                EvidenceMapping mapping = EvidenceMapping.load(mappingFile);
                if (!mapping.sha256.equals(freeze.evidenceMappingSha256()))
                    throw new InvalidLockOperation(REFUSED);
                var obligation = new LockReadiness.ExpansionObligationContext(packets, freezeFile,
                        manifest, plan, registry, drawLog, p, s, h, mapping, workflows, parameters, sealFile);
                var context = new ExpansionDecision.Context(decision, freezeFile, parameters,
                        sealFile, drawLog, registry);
                validator = LockReadiness.asValidator(Map::of, Set::of, obligation, context);
            } else if (mode.equals(MODE_B_PRIMARY)) {
                Path parametersFile = path(properties, P_PARAMETERS, repo);
                FrozenGateParameters parameters = FrozenGateParameters.load(parametersFile);
                if (!parameters.frbEnabled || workflows.isEmpty()
                        || !parameters.frbClassBWorkflows.containsAll(workflows)
                        || !FreezeRecord.sha256(parametersFile).equals(freeze.parametersSha256()))
                    throw new InvalidLockOperation(REFUSED);
                Path scores = path(properties, P_SCORES, repo);
                findings = List.of(scores);
                validator = PrimaryLockReadiness.asValidator(packets, scores, scorers(required(properties, P_SCORERS)));
            } else {
                if (!workflows.equals(Set.of(workflow))) throw new InvalidLockOperation(REFUSED);
                Path parametersFile = path(properties, P_PARAMETERS, repo);
                FrozenGateParameters parameters = FrozenGateParameters.load(parametersFile);
                if (!parameters.frbEnabled || !FreezeRecord.sha256(parametersFile).equals(freeze.parametersSha256()))
                    throw new InvalidLockOperation(REFUSED);
                Path reservePackets = path(properties, P_RESERVE_PACKETS, repo);
                if (!reservePackets.equals(packets)) throw new InvalidLockOperation(REFUSED);
                Path reserveScores = path(properties, P_RESERVE_SCORES, repo);
                Map<String, ClassBScoreFiles.ScorerKind> scorerKinds = scorers(required(properties, P_SCORERS));
                Path decision = path(properties, P_RESERVE_DECISION_RECORD, repo);
                Path primaryPackets = path(properties, P_PRIMARY_PACKETS, repo);
                Path primarySeal = path(properties, P_PRIMARY_SEAL, repo);
                Path primaryScores = path(properties, P_PRIMARY_SCORES, repo);
                Path primaryLock = path(properties, P_PRIMARY_LOCK, repo);
                Path mapping = path(properties, P_MAPPING, repo);
                ReserveDecisionRecord record = Stage1RunPlan.verifyFrbReserveTrigger(
                        new Stage1RunPlan.ReserveTrigger(decision, primaryPackets, primarySeal,
                                primaryScores, scorerKinds, primaryLock, mapping), freeze, parameters, workflow);
                if (!Boolean.TRUE.equals(record.reserveDrawnByWorkflow().get(workflow))
                        || !now.isAfter(IntegritySupport.utc(record.createdAtUtc())))
                    throw new InvalidLockOperation(REFUSED);
                findings = List.of(reserveScores);
                validator = ReserveLockReadiness.asValidator(reservePackets, scorerKinds,
                        reserveScores.getFileName().toString());
            }
            hygiene(findingsDir, findings, seal, packets, sealFile, first, second);
            current = first;
            LockRecord.Kind firstKind = mode.equals(MODE_RESERVE)
                    ? LockRecord.Kind.RESERVE : LockRecord.Kind.PRIMARY;
            LockRecord made = creator.create(first, firstKind, workflows, findings, seal,
                    sealFile, validator, now.toString());
            created++;
            verify(first, made, firstKind, workflows, findings, findingsDir, sealFile);
            unchangedFreeze(freezeFile, freezeHash);
            if (second != null) {
                current = second;
                Instant later = clock.instant();
                if (!later.isAfter(now)) throw new InvalidLockOperation(REFUSED);
                ArmKeySeal.verifyPackets(packets, seal);
                hygiene(findingsDir, findings, seal, packets, sealFile, first, second);
                absent(second);
                unchangedFreeze(freezeFile, freezeHash);
                LockRecord next = creator.create(second, LockRecord.Kind.PRIMARY, workflows,
                        findings, seal, sealFile, validator, later.toString());
                created++;
                verify(second, next, LockRecord.Kind.PRIMARY, workflows, findings, findingsDir, sealFile);
                unchangedFreeze(freezeFile, freezeHash);
                out.println("lock-reserve PASS " + IntegritySupport.detachedHash(first) + " "
                        + IntegritySupport.detachedHash(second));
            } else out.println(mode + " PASS " + IntegritySupport.detachedHash(first));
        } catch (Exception failure) {
            String state = current != null && Files.exists(current)
                    && (created == 0 || current.equals(second)) ? ORPHAN
                    : created == 1 && mode.equals(MODE_RESERVE) ? ONE_RESERVE : REFUSED;
            out.println(step + " FAIL " + failure.getClass().getSimpleName()
                    + (failure.getCause() == null ? "" : " " + failure.getCause().getClass().getSimpleName())
                    + " " + state);
            throw new AssertionError(REFUSED);
        }
    }

    private static void verify(Path file, LockRecord made, LockRecord.Kind kind, Set<String> workflows,
            List<Path> findings, Path findingsDir, Path sealFile) throws java.io.IOException {
        LockRecord loaded = LockRecord.load(file);
        LockRecord.verifyFindingsUnchanged(loaded, findingsDir);
        Set<String> expected = new HashSet<>(workflows);
        if (!loaded.equals(made) || loaded.kind() != kind
                || !Set.copyOf(loaded.workflows()).equals(expected)
                || !loaded.findings().stream().map(LockRecord.Finding::name)
                    .collect(java.util.stream.Collectors.toSet()).equals(findings.stream()
                        .map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toSet()))
                || !loaded.sealSha256().equals(IntegritySupport.detachedHash(sealFile)))
            throw new InvalidLockOperation(REFUSED);
    }

    private static void hygiene(Path dir, List<Path> findings, ArmKeySeal.Seal seal,
            Path packets, Path sealFile, Path first, Path second) throws java.io.IOException {
        if (findings.isEmpty() || findings.stream().anyMatch(p -> !p.getParent().equals(dir)
                || !Files.isRegularFile(p)) || new HashSet<>(findings).size() != findings.size()
                || Files.exists(dir.resolve(seal.armKeyFileName())))
            throw new InvalidLockOperation(REFUSED);
        Set<String> listed = new HashSet<>();
        findings.stream().filter(p -> p.getFileName().toString().endsWith(JSONL))
                .forEach(p -> listed.add(p.getFileName().toString()));
        try (Stream<Path> paths = Files.list(dir)) {
            List<Path> children = paths.toList();
            if (children.stream().anyMatch(Files::isDirectory)) throw new InvalidLockOperation(REFUSED);
            Set<String> actual = children.stream().filter(p -> p.getFileName().toString().endsWith(JSONL))
                    .map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toSet());
            if (!actual.equals(listed)) throw new InvalidLockOperation(REFUSED);
        }
        if (real(sealFile.getParent()).startsWith(real(dir))
                || real(dir).startsWith(real(sealFile.getParent()))
                || real(sealFile.getParent()).startsWith(real(packets)))
            throw new InvalidLockOperation(REFUSED);
        for (Path lock : second == null ? List.of(first) : List.of(first, second))
            if (real(lock.getParent()).startsWith(real(dir)) || real(dir).startsWith(real(lock.getParent()))
                    || real(lock.getParent()).startsWith(real(packets)))
                throw new InvalidLockOperation(REFUSED);
    }
    private static void absent(Path file) {
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(IntegritySupport.detached(file), LinkOption.NOFOLLOW_LINKS))
            throw new InvalidLockOperation(REFUSED);
    }
    private static void unchangedFreeze(Path file, String expected) throws java.io.IOException {
        if (!FreezeRecord.sha256(file).equals(expected)) throw new InvalidLockOperation(REFUSED);
    }
    private static String stem(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }
    private static String required(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null || value.isBlank()) throw new InvalidLockOperation(REFUSED);
        return value;
    }
    private static Path path(Map<String, String> properties, String name, Path repo) {
        try {
            Path value = Path.of(required(properties, name));
            if (!value.isAbsolute() || !value.equals(value.normalize())
                    || Stream.of(value.toString().split("/")).anyMatch(".."::equals)
                    || repo != null && real(value).startsWith(real(repo)))
                throw new InvalidLockOperation(REFUSED);
            return value;
        } catch (InvalidLockOperation exception) { throw exception; }
        catch (Exception exception) { throw new InvalidLockOperation(REFUSED); }
    }
    private static Path real(Path value) throws java.io.IOException {
        Path ancestor = value;
        while (!Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) ancestor = ancestor.getParent();
        return ancestor.toRealPath().resolve(ancestor.relativize(value)).normalize();
    }
    private static Map<String, ClassBScoreFiles.ScorerKind> scorers(String text) {
        try {
            Map<String, ClassBScoreFiles.ScorerKind> result = new HashMap<>();
            for (String part : text.split(",", -1)) {
                String[] fields = part.split("=", -1);
                if (fields.length != 2 || result.putIfAbsent(fields[0],
                        ClassBScoreFiles.ScorerKind.valueOf(fields[1])) != null)
                    throw new InvalidLockOperation(REFUSED);
            }
            return Map.copyOf(result);
        } catch (IllegalArgumentException exception) {
            throw new InvalidLockOperation(REFUSED);
        }
    }
    static Map<String, String> systemProperties() {
        return Stream.of(P_REPO, P_MODE, P_FREEZE, P_FREEZE_SHA256, P_SEAL, P_PACKETS,
                P_FINDINGS_DIR, P_LOCK, P_LOCK_FOR_PRIMARY_OPENING, P_LOCK_FOR_RESERVE_OPENING, P_CONFIRM,
                P_MANIFEST, P_PLAN, P_REGISTRY, P_DRAW_LOG, P_P_SCORES, P_S_SCORES, P_H_SCORES,
                P_MAPPING, P_PARAMETERS, P_SCORES, P_SCORERS, P_RESERVE_DECISION_RECORD, P_WORKFLOW,
                P_RESERVE_PACKETS, P_RESERVE_SCORES, P_PRIMARY_PACKETS, P_PRIMARY_SEAL, P_PRIMARY_SCORES,
                P_PRIMARY_LOCK).collect(java.util.stream.Collectors.toUnmodifiableMap(
                    name -> name, name -> System.getProperty(PREFIX + name, "")));
    }
}
