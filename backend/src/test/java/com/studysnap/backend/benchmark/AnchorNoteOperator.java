package com.studysnap.backend.benchmark;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Key-free owner tooling for the canonical anchor note. For a PRIMARY access log supply its
 * primary lock and seal plus every drawn reserve's primary-opening lock with that reserve's seal;
 * for a RESERVE log supply only its reserve-opening lock and seal. The full anchor set must match.
 * The owner records the rendered text outside the repository before the first open. Code cannot
 * prove when or where that recording happened; it enforces only the note file's location and
 * creates only a new file. An editor-added newline makes the note noncanonical: copy the written
 * file or its fingerprint, never retype the printed text.
 *
 * The checks verify log history through the noted head and that every entry names an anchored
 * lock. They cannot detect a direct read outside the logged gate. With documented lock, seal,
 * log and note paths, this class touches no key: it reads locks, seals, their hash sidecars,
 * the access log and the note. A mistakenly supplied path may be read into memory. The nearest
 * git ancestor may be a nested worktree, in which case a note in its enclosing checkout may
 * pass the location check; the owner's private iCloud folder is outside both.
 */
final class AnchorNoteOperator {
    static final class InvalidAnchorOperation extends RuntimeException {
        InvalidAnchorOperation(String message) { super(message); }
        InvalidAnchorOperation(String message, Throwable cause) { super(message, cause); }
    }

    record Binding(Path lockFile, Path sealFile) {}
    record RenderResult(String text, String fingerprint, boolean logAbsent) {}
    static final int MAX_BINDINGS = 5;
    private static final String INVALID_BINDINGS = "One to five distinct lock bindings required";
    private static final String INVALID_LOCATION = "Anchor note must be a file outside the repository";
    private static final String INVALID_RENDER = "Cannot render anchor note";
    private static final String INVALID_WRITE = "Cannot create anchor note";
    private static final String INVALID_BEFORE = "Anchor check before open failed";
    private static final String INVALID_AFTER = "Anchor check after open failed";
    private static final String INVALID_ROOT = "Cannot locate repository working tree";

    private AnchorNoteOperator() {}

    static Path repoRootOfWorkingDirectory() {
        try {
            return StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).toRealPath();
        } catch (RuntimeException | IOException exception) {
            throw new InvalidAnchorOperation(INVALID_ROOT, exception);
        }
    }

    static RenderResult render(List<Binding> bindings, Path logFile) {
        try {
            checkCount(bindings);
            List<LockAnchors.Anchor> anchors = anchors(bindings);
            LockAnchors.Noted noted = new LockAnchors.Noted(anchors, LockAnchors.headOf(logFile));
            return new RenderResult(LockAnchors.render(noted), LockAnchors.fingerprint(noted),
                    !Files.exists(logFile));
        } catch (RuntimeException exception) {
            throw new InvalidAnchorOperation(INVALID_RENDER, exception);
        } catch (IOException exception) {
            throw new InvalidAnchorOperation(INVALID_RENDER, exception);
        }
    }

    static void writeNew(Path noteFile, String text, Path repoRoot) {
        try {
            if (text == null) throw new IllegalArgumentException("Text required");
            LockAnchors.parse(text);
            outside(noteFile, repoRoot, false);
            if (Files.exists(noteFile, LinkOption.NOFOLLOW_LINKS))
                throw new java.nio.file.FileAlreadyExistsException("Anchor note already exists");
            Files.writeString(noteFile, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (RuntimeException | IOException exception) {
            throw new InvalidAnchorOperation(INVALID_WRITE, exception);
        }
    }

    static void checkBefore(Path noteFile, List<Binding> bindings, Path logFile, Path repoRoot) {
        try {
            checkCount(bindings);
            LockAnchors.Noted noted = loadNote(noteFile, repoRoot);
            List<LockAnchors.Anchor> expected = anchors(bindings);
            requireEqual(noted, expected);
            LockAnchors.requireBeforeOpen(noted, lockBindings(bindings), logFile);
        } catch (RuntimeException | IOException exception) {
            throw new InvalidAnchorOperation(INVALID_BEFORE, exception);
        }
    }

    static void checkAfter(Path noteFile, List<Binding> bindings, Path logFile, Path repoRoot) {
        try {
            checkCount(bindings);
            LockAnchors.Noted noted = loadNote(noteFile, repoRoot);
            List<LockAnchors.Anchor> expected = anchors(bindings);
            requireEqual(noted, expected);
            LockAnchors.verifyAfterOpen(noted, logFile);
            Map<Path, Path> lockToSeal = new HashMap<>();
            for (Binding binding : bindings) lockToSeal.put(binding.lockFile(), binding.sealFile());
            LockAnchors.verifyLocksOnDisk(noted, lockToSeal);
        } catch (RuntimeException | IOException exception) {
            throw new InvalidAnchorOperation(INVALID_AFTER, exception);
        }
    }

    private static void checkCount(List<Binding> bindings) {
        if (bindings == null || bindings.isEmpty() || bindings.size() > MAX_BINDINGS)
            throw new IllegalArgumentException(INVALID_BINDINGS);
    }

    private static List<LockAnchors.Anchor> anchors(List<Binding> bindings) throws IOException {
        Set<Path> seen = new HashSet<>();
        for (Binding binding : bindings) {
            if (binding == null || binding.lockFile() == null || binding.sealFile() == null)
                throw new IllegalArgumentException(INVALID_BINDINGS);
            if (!seen.add(binding.lockFile().toRealPath()))
                throw new IllegalArgumentException(INVALID_BINDINGS);
        }
        List<LockAnchors.Anchor> result = new ArrayList<>();
        for (Binding binding : bindings)
            result.add(LockAnchors.anchorOf(binding.lockFile(), binding.sealFile()));
        return result;
    }

    private static List<ArmKeyAccess.LockBinding> lockBindings(List<Binding> bindings) {
        return bindings.stream().map(b -> new ArmKeyAccess.LockBinding(b.lockFile(), b.sealFile(), null)).toList();
    }

    private static void requireEqual(LockAnchors.Noted noted, List<LockAnchors.Anchor> expected) {
        if (!Set.copyOf(noted.anchors()).equals(Set.copyOf(expected)))
            throw new IllegalArgumentException("Noted anchor set differs from supplied bindings");
    }

    private static LockAnchors.Noted loadNote(Path noteFile, Path repoRoot) throws IOException {
        outside(noteFile, repoRoot, true);
        if (!Files.isRegularFile(noteFile)) throw new IllegalArgumentException(INVALID_LOCATION);
        return LockAnchors.parse(Files.readString(noteFile, StandardCharsets.UTF_8));
    }

    private static void outside(Path noteFile, Path repoRoot, boolean existing) throws IOException {
        if (noteFile == null || repoRoot == null || noteFile.getFileName() == null)
            throw new IllegalArgumentException(INVALID_LOCATION);
        Path root = repoRoot.toRealPath();
        Path candidate = existing ? noteFile.toRealPath()
                : noteFile.toAbsolutePath().getParent().toRealPath().resolve(noteFile.getFileName());
        if (candidate.startsWith(root)) throw new IllegalArgumentException(INVALID_LOCATION);
    }
}
