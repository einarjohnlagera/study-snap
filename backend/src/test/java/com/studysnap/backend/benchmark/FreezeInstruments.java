package com.studysnap.backend.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Read-only inventory of the five scorer instruments that a freeze must pin. */
final class FreezeInstruments {
    static final String CLASS_A_P = "6c09d068744c1e77a6d097d80cc8c249f463850b9285c0e418b5f0068d7cea97";
    static final String CLASS_A_S = "53fa7ad989e422d736a4e93031d4711c6cb9876728576079cbbe4328ade6c6da";
    static final String P = "pilot-scorer-template-P.txt";
    static final String S = "pilot-scorer-template-S.txt";
    static final List<String> CLASS_B = List.of("classb-scorer-template-P.txt",
            "classb-scorer-template-S.txt", "classb-human-instruction-v2.md");
    static final Map<String, String> FROZEN_CLASS_A = Map.of(P, CLASS_A_P, S, CLASS_A_S);
    static final Map<String, String> FROZEN_PINS = Map.of(
            P, CLASS_A_P, S, CLASS_A_S,
            "classb-scorer-template-P.txt", "9bf31b5debcab856fe44fa7a46391dc6f39e97fa062429f231c376ba72083d86",
            "classb-scorer-template-S.txt", "8374a462f5881d3dc572d50d246abb53b83ad413ab4852a19699a33f6b343d12",
            "classb-human-instruction-v2.md", "2f57bf0a56f593ce5c26e3d8ef90a607958a95ebb890a1fbf4030b520a9b543f");
    private static final String RESOURCE_DIR = "backend/src/test/resources/benchmark";
    private static final String PASS = "listed, digest matches";
    private static final String NOT_LISTED = "NOT LISTED in the freeze manifests";
    private static final String LISTED_DIFFERS = "LISTED DIGEST differs from the file";
    private static final String FILE_MISSING = "file missing, symlink or not absolute";
    private static final String SIDECAR_MISSING = "sidecar missing";
    private static final String SIDECAR_DIFFERS = "sidecar differs from the file";
    private static final String OWNER_DIFFERS = "differs from the digest the owner froze for this instrument";

    record Result(String role, boolean passed, String reason) {}
    static final class InvalidInstrumentInventory extends RuntimeException {
        InvalidInstrumentInventory(String message) { super(message); }
    }

    private FreezeInstruments() {}

    static List<Result> check(FreezeRecord freeze, Path repoRoot, Path classADir) {
        return check(freeze, repoRoot, classADir, FROZEN_PINS);
    }

    static List<Result> check(FreezeRecord freeze, Path repoRoot, Path classADir,
                              Map<String, String> pins) {
        if (freeze == null || freeze.manifests() == null || repoRoot == null || classADir == null
                || pins == null || !pins.keySet().equals(FROZEN_PINS.keySet()))
            throw new InvalidInstrumentInventory("Instrument inputs incomplete");
        List<Result> results = new ArrayList<>();
        for (String name : CLASS_B)
            results.add(inspect("classB:" + name, repoRoot.resolve(RESOURCE_DIR).resolve(name),
                    freeze.manifests(), true, pins.get(name), repoRoot.isAbsolute()));
        for (String name : List.of(P, S))
            results.add(inspect("classA:" + name, classADir.resolve(name),
                    freeze.manifests(), false, pins.get(name), classADir.isAbsolute()));
        return List.copyOf(results);
    }

    static void require(FreezeRecord freeze, Path repoRoot, Path classADir) {
        require(freeze, repoRoot, classADir, FROZEN_PINS);
    }

    static void require(FreezeRecord freeze, Path repoRoot, Path classADir, Map<String, String> classAPins) {
        List<String> failed = check(freeze, repoRoot, classADir, classAPins).stream()
                .filter(result -> !result.passed()).map(result -> result.role() + ": " + result.reason()).toList();
        if (!failed.isEmpty()) throw new InvalidInstrumentInventory(String.join("; ", failed));
    }

    private static Result inspect(String role, Path file, Map<String, String> manifests,
                                  boolean sidecar, String pinned, boolean rootAbsolute) {
        List<String> reasons = new ArrayList<>();
        if (!rootAbsolute || !regularWithoutLinks(file)) {
            reasons.add(FILE_MISSING);
            return new Result(role, false, String.join("; ", reasons));
        }
        try {
            String actual = digestWithoutLinks(file);
            String entry = manifests.get(file.toAbsolutePath().normalize().toString());
            if (entry == null) reasons.add(NOT_LISTED);
            else if (!entry.equals(actual)) reasons.add(LISTED_DIFFERS);
            if (sidecar) {
                Path sidecarFile = file.resolveSibling(file.getFileName() + ".sha256");
                if (!regularWithoutLinks(sidecarFile)) reasons.add(SIDECAR_MISSING);
                else {
                    try {
                        String declared = new String(bytesWithoutLinks(sidecarFile), java.nio.charset.StandardCharsets.UTF_8).trim();
                        if (!declared.equals(actual)) reasons.add(SIDECAR_DIFFERS);
                    } catch (IOException exception) { reasons.add(SIDECAR_MISSING); }
                }
            }
            if (pinned != null && !actual.equals(pinned)) reasons.add(OWNER_DIFFERS);
        } catch (IOException exception) {
            reasons.add(FILE_MISSING);
        }
        return new Result(role, reasons.isEmpty(), reasons.isEmpty() ? PASS : String.join("; ", reasons));
    }

    private static boolean regularWithoutLinks(Path file) {
        if (!file.isAbsolute()) return false;
        for (Path part = file; part != null; part = part.getParent())
            if (Files.isSymbolicLink(part)) return false;
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS);
    }

    private static String digestWithoutLinks(Path file) throws IOException {
        return FreezeRecord.sha256(bytesWithoutLinks(file));
    }

    private static byte[] bytesWithoutLinks(Path file) throws IOException {
        try (var channel = Files.newByteChannel(file, Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS));
             var stream = java.nio.channels.Channels.newInputStream(channel)) {
            return stream.readAllBytes();
        }
    }
}
