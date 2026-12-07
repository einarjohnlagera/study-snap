package com.studysnap.backend.benchmark;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Owner-only key-free decision entry point. The decision is derived from locked primary scores
 * and the pinned mapping; no caller property sets a drawn flag. All paths are absolute, free of
 * parent traversal, spelled as their real path through the deepest existing ancestor, and outside
 * the real git working tree. A two-write failure may leave a record without its detached digest;
 * verify it or abandon that path. Sol has no decision contract (SOL_CONTRACT_NOT_DEFINED).
 *
 * Properties under decision.operator.: repo, mode=decision-record, freeze, freezeSha256,
 * parameters, mapping, primaryPackets, scores, scorer.&lt;id&gt;=HUMAN|MODEL, primaryLock, seal,
 * record, confirm=decision-&lt;primaryLockFileStem&gt;. The primary key is never an input.
 */
final class DecisionOperator {
    static final class InvalidDecisionOperation extends RuntimeException {
        InvalidDecisionOperation(String message) { super(message); }
    }
    /** Test seam for the single record write; the production path is ReserveDecisionRecord.create. */
    @FunctionalInterface interface RecordCreator {
        ReserveDecisionRecord create(Path recordFile, List<ReserveDecisionRecord.WorkflowDecision> decisions,
                LockRecord lock, Path lockFile, Path scoresFile, Path packets, Path seal, String createdAtUtc);
    }
    private static final String PREFIX = "decision.operator.";
    private static final String MODE = "decision-record";
    private static final String PRIMARY = "CLASS_B_PRIMARY";
    private static final String REFUSED = "decision refused";
    private static final String PARTIAL = "a record may exist; verify it or abandon the path";
    private DecisionOperator() {}

    static void run(Map<String, String> properties, PrintStream out, Clock clock) {
        run(properties, out, clock, ReserveDecisionRecord::create);
    }

    static void run(Map<String, String> properties, PrintStream out, Clock clock, RecordCreator creator) {
        Path recordFile = null;
        boolean createCalled = false;
        try {
            if (!MODE.equals(properties.get("mode"))) throw new InvalidDecisionOperation(REFUSED);
            Path repo = path(properties, "repo", null);
            Path freezeFile = path(properties, "freeze", repo);
            Path parametersFile = path(properties, "parameters", repo);
            Path mappingFile = path(properties, "mapping", repo);
            Path packets = path(properties, "primaryPackets", repo);
            Path scoresFile = path(properties, "scores", repo);
            Path lockFile = path(properties, "primaryLock", repo);
            Path sealFile = path(properties, "seal", repo);
            recordFile = path(properties, "record", repo);
            String expectedHash = required(properties, "freezeSha256");
            if (!IntegritySupport.digest(expectedHash)
                    || !expectedHash.equals(FreezeRecord.sha256(freezeFile)))
                throw new InvalidDecisionOperation(REFUSED);
            String stem = lockFile.getFileName().toString().replaceFirst("\\.[^.]*$", "");
            if (!("decision-" + stem).equals(required(properties, "confirm")))
                throw new InvalidDecisionOperation(REFUSED);
            FreezeRecord freeze = FreezeRecord.load(freezeFile);
            FrozenGateParameters parameters = FrozenGateParameters.load(parametersFile);
            EvidenceMapping mapping = EvidenceMapping.load(mappingFile);
            if (!parameters.frbEnabled || !parameters.sha256.equals(freeze.parametersSha256())
                    || !mapping.sha256.equals(freeze.evidenceMappingSha256()))
                throw new InvalidDecisionOperation(REFUSED);
            ArmKeySeal.Seal seal = ArmKeySeal.load(sealFile);
            if (!PRIMARY.equals(seal.placementExportId())
                    || seal.placementCommitmentSha256() == null
                    || freeze.placementCommitments() == null
                    || !seal.placementCommitmentSha256().equals(freeze.placementCommitments().get(PRIMARY)))
                throw new InvalidDecisionOperation(REFUSED);
            LockRecord lock = LockRecord.load(lockFile);
            Set<String> lockWorkflows = Set.copyOf(lock.workflows());
            if (lock.kind() != LockRecord.Kind.PRIMARY || lockWorkflows.isEmpty()
                    || !parameters.frbClassBWorkflows.containsAll(lockWorkflows))
                throw new InvalidDecisionOperation(REFUSED);
            if (Files.exists(recordFile, LinkOption.NOFOLLOW_LINKS)
                    || Files.exists(IntegritySupport.detached(recordFile), LinkOption.NOFOLLOW_LINKS))
                throw new InvalidDecisionOperation(REFUSED);
            Instant now = clock.instant();
            if (!now.isAfter(IntegritySupport.utc(lock.lockedAtUtc())))
                throw new InvalidDecisionOperation(REFUSED);
            Map<String, ClassBScoreFiles.ScorerKind> scorers = scorers(properties);
            ClassBScoreFiles.Validated validated = ClassBScoreFiles.validate(scoresFile,
                    ReserveDecisionRecord.manifestFromPackets(packets), scorers);
            Set<String> allWorkflows = Set.copyOf(parameters.frbClassBWorkflows);
            var decisions = ReserveDecisionRecord.compute(packets, validated, mapping, allWorkflows);
            Set<String> positive = decisions.stream().filter(item -> item.primaryPairs() > 0)
                    .map(ReserveDecisionRecord.WorkflowDecision::workflow).collect(Collectors.toSet());
            if (!positive.equals(lockWorkflows)) throw new InvalidDecisionOperation(REFUSED);
            createCalled = true;
            creator.create(recordFile, decisions, lock, lockFile, scoresFile,
                    packets, sealFile, now.toString());
            ReserveDecisionRecord loaded = ReserveDecisionRecord.load(recordFile);
            ReserveDecisionRecord.verify(loaded, packets, sealFile, validated, mapping,
                    allWorkflows, scoresFile, lock, lockFile);
            if (!loaded.decisions().equals(decisions)) throw new InvalidDecisionOperation(REFUSED);
            String flags = loaded.decisions().stream().map(item -> item.workflow() + "="
                    + item.reserveDrawn() + ",primaryPairs=" + item.primaryPairs()
                    + ",primaryUnresolved=" + item.primaryUnresolved()).collect(Collectors.joining(" "));
            out.println(MODE + " PASS " + flags + " " + IntegritySupport.detachedHash(recordFile));
        } catch (Exception failure) {
            out.println(MODE + " FAIL " + failure.getClass().getSimpleName()
                    + (failure.getCause() == null ? "" : " " + failure.getCause().getClass().getSimpleName())
                    + " " + REFUSED + (createCalled ? " " + PARTIAL : ""));
            throw new AssertionError(REFUSED);
        }
    }

    private static Map<String, ClassBScoreFiles.ScorerKind> scorers(Map<String, String> properties) {
        Map<String, ClassBScoreFiles.ScorerKind> result = new HashMap<>();
        for (var entry : properties.entrySet()) {
            if (!entry.getKey().startsWith("scorer.")) continue;
            String id = entry.getKey().substring("scorer.".length());
            if (!id.matches("(?:HUMAN|MODEL)_[A-Z0-9_]+"))
                throw new InvalidDecisionOperation(REFUSED);
            try {
                var kind = ClassBScoreFiles.ScorerKind.valueOf(entry.getValue());
                if (!id.startsWith(kind.name() + "_")) throw new InvalidDecisionOperation(REFUSED);
                result.put(id, kind);
            } catch (IllegalArgumentException exception) { throw new InvalidDecisionOperation(REFUSED); }
        }
        if (result.isEmpty()) throw new InvalidDecisionOperation(REFUSED);
        return Map.copyOf(result);
    }
    private static String required(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null || value.isBlank()) throw new InvalidDecisionOperation(REFUSED);
        return value;
    }
    private static Path path(Map<String, String> properties, String name, Path repo) {
        try {
            Path value = Path.of(required(properties, name));
            if (!value.isAbsolute() || !value.equals(value.normalize())
                    || !value.equals(real(value)) || repo != null && real(value).startsWith(real(repo)))
                throw new InvalidDecisionOperation(REFUSED);
            return value;
        } catch (InvalidDecisionOperation exception) { throw exception; }
        catch (Exception exception) { throw new InvalidDecisionOperation(REFUSED); }
    }
    private static Path real(Path value) throws java.io.IOException {
        Path ancestor = value;
        while (!Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) ancestor = ancestor.getParent();
        return ancestor.toRealPath().resolve(ancestor.relativize(value)).normalize();
    }
    static Map<String, String> systemProperties() {
        Map<String, String> values = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> values.put(name.substring(PREFIX.length()), System.getProperty(name)));
        return Map.copyOf(values);
    }
}
