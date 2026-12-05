package com.studysnap.backend.benchmark;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Owner-attended seal logic. The seal and lock operators compose the existing validators.
 * A seal reads key bytes once to hash them; an incorrect key is refused only by existing checks.
 * A lock is a new hash-bound record, not a point of no return: another path can lock changed
 * findings. Later opening and assembly verify the chosen lock. A lock attests to file bytes,
 * not to honesty or completeness beyond its validators. Sol remains unsupported.
 *
 * Properties: repo, mode, key, packets, seal, freeze, freezeSha256, exportId, confirm.
 * Paths must be absolute, normalized, without dot-dot components, and outside the real git
 * working tree. Resolve the real path of the deepest existing ancestor, then append remaining
 * names. Keep seal and lock files in leaf directories, never ancestors of future stores.
 * IntegritySupport writes a record and digest separately; an interrupted write leaves an
 * orphan. The operator never deletes it: use a new path.
 */
final class ArmSealOperator {
    static final class InvalidSealOperation extends RuntimeException {
        InvalidSealOperation(String message) { super(message); }
    }
    @FunctionalInterface interface Sealer {
        ArmKeySeal.Seal seal(Path key, Path packets, Path seal, String utc, Path sidecar);
    }
    private static final String PREFIX = "llm.benchmark.armseal.";
    private static final String SEAL = "seal";
    private static final String MODE = "mode";
    private static final String REPO = "repo";
    private static final String KEY = "key";
    private static final String PACKETS = "packets";
    private static final String FREEZE = "freeze";
    private static final String FREEZE_HASH = "freezeSha256";
    private static final String EXPORT_ID = "exportId";
    private static final String CONFIRM = "confirm";
    private static final String REFUSED = "seal refused";
    private static final String ORPHAN = "a partial record exists at the chosen path; use a new path";
    private static final String CREATED_BAD = "seal file exists and must not be used";
    private ArmSealOperator() {}

    static void run(Map<String, String> properties, PrintStream out, Sealer sealer, Clock clock) {
        Path seal = null;
        boolean called = false;
        try {
            if (!SEAL.equals(required(properties, MODE))) throw new InvalidSealOperation(REFUSED);
            Path repo = path(properties, REPO, null);
            Path key = path(properties, KEY, repo);
            Path packets = path(properties, PACKETS, repo);
            seal = path(properties, SEAL, repo);
            Path freezeFile = path(properties, FREEZE, repo);
            String exportId = required(properties, EXPORT_ID);
            String expectedHash = required(properties, FREEZE_HASH);
            if (!exportId.replace(':', '-').equals(required(properties, CONFIRM))
                    || !IntegritySupport.digest(expectedHash)
                    || !FreezeRecord.sha256(freezeFile).equals(expectedHash))
                throw new InvalidSealOperation(REFUSED);
            FreezeRecord freeze = FreezeRecord.load(freezeFile);
            if (!FreezeRecord.sha256(freezeFile).equals(expectedHash))
                throw new InvalidSealOperation(REFUSED);
            if (freeze.placementCommitments() == null
                    || !freeze.placementCommitments().containsKey(exportId))
                throw new InvalidSealOperation(REFUSED);
            Path sidecar = PlacementSidecar.beside(key);
            if (!Files.isRegularFile(key) || !Files.isRegularFile(sidecar)
                    || !Files.isDirectory(packets) || real(key).startsWith(real(packets))
                    || Files.exists(seal, LinkOption.NOFOLLOW_LINKS)
                    || Files.exists(IntegritySupport.detached(seal), LinkOption.NOFOLLOW_LINKS))
                throw new InvalidSealOperation(REFUSED);
            try (Stream<Path> paths = Files.list(packets)) {
                if (paths.filter(p -> p.getFileName().toString().endsWith(".jsonl"))
                        .filter(Files::isRegularFile).noneMatch(p -> {
                            try { return IntegritySupport.nonBlankLines(Files.readAllBytes(p)) > 0; }
                            catch (Exception exception) { throw new InvalidSealOperation(REFUSED); }
                        })) throw new InvalidSealOperation(REFUSED);
            }
            called = true;
            ArmKeySeal.Seal made = sealer.seal(key, packets, seal, clock.instant().toString(), sidecar);
            ArmKeySeal.Seal loaded = ArmKeySeal.load(seal);
            ArmKeySeal.verifyPackets(packets, loaded);
            if (!FreezeRecord.sha256(freezeFile).equals(expectedHash))
                throw new InvalidSealOperation(CREATED_BAD);
            if (!loaded.equals(made) || !exportId.equals(loaded.placementExportId())
                    || !FreezeRecord.sha256(sidecar).equals(loaded.placementSidecarSha256())
                    || !freeze.placementCommitments().get(exportId)
                            .equals(loaded.placementCommitmentSha256()))
                throw new InvalidSealOperation(CREATED_BAD);
            out.println("seal PASS " + IntegritySupport.detachedHash(seal) + " "
                    + loaded.placementCommitmentSha256());
        } catch (Exception failure) {
            String message = called && seal != null && Files.exists(seal)
                    ? (failure instanceof InvalidSealOperation ? CREATED_BAD : ORPHAN) : REFUSED;
            out.println("seal FAIL " + failure.getClass().getSimpleName()
                    + (failure.getCause() == null ? "" : " " + failure.getCause().getClass().getSimpleName())
                    + " " + message);
            throw new AssertionError(REFUSED);
        }
    }

    static String required(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null || value.isBlank()) throw new InvalidSealOperation(REFUSED);
        return value;
    }

    static Path path(Map<String, String> properties, String name, Path repo) {
        try {
            Path value = Path.of(required(properties, name));
            if (!value.isAbsolute() || !value.equals(value.normalize())
                    || Stream.of(value.toString().split("/")).anyMatch(".."::equals))
                throw new InvalidSealOperation(REFUSED);
            if (repo != null && real(value).startsWith(real(repo)))
                throw new InvalidSealOperation(REFUSED);
            return value;
        } catch (InvalidSealOperation exception) { throw exception; }
        catch (Exception exception) { throw new InvalidSealOperation(REFUSED); }
    }

    static Path real(Path value) throws java.io.IOException {
        Path ancestor = value;
        while (!Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) ancestor = ancestor.getParent();
        return ancestor.toRealPath().resolve(ancestor.relativize(value)).normalize();
    }

    static Map<String, String> systemProperties() {
        return Stream.of(REPO, MODE, KEY, PACKETS, SEAL, FREEZE, FREEZE_HASH,
                EXPORT_ID, CONFIRM).collect(java.util.stream.Collectors.toUnmodifiableMap(
                    name -> name, name -> System.getProperty(PREFIX + name, "")));
    }
}
