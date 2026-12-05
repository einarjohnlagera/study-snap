package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnchorNoteOperatorLogicTest {
    private static final String ACCESS = "access.jsonl";
    private static final String PURPOSE = "anchor fixture";
    private static final String OTHER_HASH = "0".repeat(64);
    @TempDir Path temp;
    private int noteNumber;

    // Copied from LockAnchorsTest: Setup, setup, open, secondLock, rewriteLock and rewriteLog.
    private record Setup(Path root, Path file, Path seal, Path finding, Path lock, Path log) {
        AnchorNoteOperator.Binding binding() { return new AnchorNoteOperator.Binding(lock, seal); }
        LockAnchors.Anchor anchor() { return LockAnchors.anchorOf(lock, seal); }
    }
    private Setup setup(String name) throws Exception {
        Path root = Files.createDirectory(temp.resolve(name));
        var export = ArmKeyGateFixtures.classA(root);
        Path seal = ArmKeyGateFixtures.seal(root, export.armKey());
        Path finding = ArmKeyGateFixtures.findings(root);
        Path lock = ArmKeyGateFixtures.lock(root, seal, finding, LockRecord.Kind.PRIMARY);
        return new Setup(root, export.armKey(), seal, finding, lock, root.resolve(ACCESS));
    }
    private static void open(Setup setup) {
        ArmKeyAccess.open(setup.file(), setup.seal(),
                List.of(ArmKeyGateFixtures.binding(setup.lock(), setup.seal(), setup.finding())),
                Set.of(LockRecord.Kind.PRIMARY), setup.log(), ArmKeyGateFixtures.OPENED, PURPOSE);
    }
    private Path secondLock(Setup setup, String name, LockRecord.Kind kind) throws Exception {
        Path directory = Files.createDirectory(setup.root().resolve(name + "-findings"));
        Path finding = directory.resolve("human.jsonl");
        Files.writeString(finding, "review complete\n");
        Path lock = setup.root().resolve(name + ".json");
        ArmKeySeal.Seal seal = ArmKeySeal.load(setup.seal());
        LockRecord.create(lock, kind, seal.workflowStems(), List.of(finding), seal, setup.seal(),
                files -> {}, ArmKeyGateFixtures.LOCKED);
        return lock;
    }
    private static void rewriteLock(Path lock) throws Exception {
        ObjectNode row = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(lock));
        row.put("lockedAtUtc", "2026-11-16T00:01:01Z");
        Files.write(lock, IntegritySupport.JSON.writeValueAsBytes(row));
        Files.writeString(IntegritySupport.detached(lock), FreezeRecord.sha256(lock));
    }
    private static void rewriteLog(Path log, String oldHash, String newHash) throws Exception {
        Files.writeString(log, Files.readString(log).replace(oldHash, newHash));
    }
    private Path note(Setup setup, List<AnchorNoteOperator.Binding> bindings) throws Exception {
        Path file = temp.resolve(setup.root().getFileName() + "-note-" + noteNumber++ + ".json");
        AnchorNoteOperator.writeNew(file, AnchorNoteOperator.render(bindings, setup.log()).text(), temp.resolve("repo"));
        return file;
    }
    private Path repo() throws Exception { return Files.createDirectories(temp.resolve("repo")); }
    private static Throwable cause(Throwable failure) { return failure.getCause(); }
    private static List<AnchorNoteOperator.Binding> one(Setup setup) { return List.of(setup.binding()); }

    // New fixture helper: vary packet bytes to give four valid, distinct reserve seals.
    private List<AnchorNoteOperator.Binding> fiveBindings(Setup primary) throws Exception {
        List<AnchorNoteOperator.Binding> result = new ArrayList<>();
        result.add(primary.binding());
        for (int index = 1; index <= 4; index++) {
            Path root = Files.createDirectory(temp.resolve("distinct-" + index));
            var export = ArmKeyGateFixtures.classA(root);
            Path packet;
            try (var paths = Files.list(root.resolve("packets"))) { packet = paths.findFirst().orElseThrow(); }
            Files.writeString(packet, "\n".repeat(index), java.nio.file.StandardOpenOption.APPEND);
            Path seal = ArmKeyGateFixtures.seal(root, export.armKey());
            Path finding = ArmKeyGateFixtures.findings(root);
            Path lock = ArmKeyGateFixtures.lock(root, seal, finding, LockRecord.Kind.RESERVE);
            result.add(new AnchorNoteOperator.Binding(lock, seal));
        }
        return List.copyOf(result);
    }

    @Test void oneAndExactlyFiveBindingsAreBuildable() throws Exception {
        Setup setup = setup("five");
        assertThat(LockAnchors.parse(AnchorNoteOperator.render(one(setup), setup.log()).text()).anchors()).hasSize(1);
        List<AnchorNoteOperator.Binding> bindings = fiveBindings(setup);
        var rendered = AnchorNoteOperator.render(bindings, setup.log());
        assertThat(LockAnchors.parse(rendered.text()).anchors()).hasSize(AnchorNoteOperator.MAX_BINDINGS);
        Path root = repo();
        Path file = note(setup, bindings);
        AnchorNoteOperator.checkBefore(file, bindings, setup.log(), root);
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(file, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
    }

    @Test void renderCanonicalSortedAndMissingOrPresentHeadWithoutWriting() throws Exception {
        Setup setup = setup("render");
        Path second = secondLock(setup, "reserve", LockRecord.Kind.RESERVE);
        List<AnchorNoteOperator.Binding> bindings = List.of(new AnchorNoteOperator.Binding(second, setup.seal()),
                setup.binding());
        List<Path> before;
        try (var files = Files.list(setup.root())) { before = files.toList(); }
        var zero = AnchorNoteOperator.render(bindings, setup.log());
        var expected = new LockAnchors.Noted(List.of(setup.anchor(), LockAnchors.anchorOf(second, setup.seal())),
                new LockAnchors.LogHead(0, null));
        assertThat(zero.text()).isEqualTo(LockAnchors.render(expected));
        assertThat(LockAnchors.parse(zero.text())).isEqualTo(expected);
        assertThat(zero.fingerprint()).isEqualTo(LockAnchors.fingerprint(expected));
        assertThat(zero.logAbsent()).isTrue();
        assertThat(LockAnchors.parse(zero.text()).head()).isEqualTo(new LockAnchors.LogHead(0, null));
        open(setup);
        var present = AnchorNoteOperator.render(one(setup), setup.log());
        assertThat(present.logAbsent()).isFalse();
        assertThat(LockAnchors.parse(present.text()).head()).isEqualTo(LockAnchors.headOf(setup.log()));
        assertThat(LockAnchors.parse(present.text()).head().entries()).isEqualTo(1);
        try (var files = Files.list(setup.root())) {
            assertThat(files.toList()).containsAll(before).hasSize(before.size() + 1);
        }
    }

    @Test void renderRejectsBadInputsBeforeReadingForCount() throws Exception {
        Setup setup = setup("bad-render");
        Path other = secondLock(setup, "different", LockRecord.Kind.RESERVE);
        assertThatThrownBy(() -> AnchorNoteOperator.render(null, setup.log()))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        assertThatThrownBy(() -> AnchorNoteOperator.render(List.of(), setup.log()))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        List<AnchorNoteOperator.Binding> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatThrownBy(() -> AnchorNoteOperator.render(withNull, setup.log()))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        List<AnchorNoteOperator.Binding> six = new ArrayList<>();
        for (int i = 0; i <= AnchorNoteOperator.MAX_BINDINGS; i++)
            six.add(new AnchorNoteOperator.Binding(temp.resolve("missing-" + i), temp.resolve("seal-" + i)));
        assertThatThrownBy(() -> AnchorNoteOperator.render(six, setup.log()))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class)
                .satisfies(failure -> assertThat(cause(failure)).isInstanceOf(IllegalArgumentException.class));
        assertThatThrownBy(() -> AnchorNoteOperator.render(List.of(setup.binding(), setup.binding()), setup.log()))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        assertThatThrownBy(() -> AnchorNoteOperator.render(List.of(setup.binding(),
                new AnchorNoteOperator.Binding(setup.root().resolve("./" + setup.lock().getFileName()),
                        setup.seal())), setup.log()))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        Path distinctRoot = Files.createDirectory(temp.resolve("different-seal"));
        var distinctExport = ArmKeyGateFixtures.classA(distinctRoot);
        Path packet;
        try (var paths = Files.list(distinctRoot.resolve("packets"))) { packet = paths.findFirst().orElseThrow(); }
        Files.writeString(packet, "\n", java.nio.file.StandardOpenOption.APPEND);
        Path distinctSeal = ArmKeyGateFixtures.seal(distinctRoot, distinctExport.armKey());
        assertThatThrownBy(() -> AnchorNoteOperator.render(List.of(new AnchorNoteOperator.Binding(
                setup.lock(), distinctSeal)), setup.log()))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class)
                .satisfies(failure -> assertThat(cause(failure)).isInstanceOf(LockAnchors.InvalidLockAnchor.class));
        assertThat(other).exists();
    }

    @Test void writeNewRequiresARealOutsideParentAndAnUnusedPath() throws Exception {
        Setup setup = setup("write");
        Path root = repo();
        String text = AnchorNoteOperator.render(one(setup), setup.log()).text();
        Path file = temp.resolve("new-note.json");
        AnchorNoteOperator.writeNew(file, text, root);
        assertThat(Files.readString(file)).isEqualTo(text).doesNotEndWith("\n");
        assertThat(LockAnchors.parse(Files.readString(file)).anchors()).containsExactly(setup.anchor());
        Path badText = temp.resolve("bad-text");
        assertThatThrownBy(() -> AnchorNoteOperator.writeNew(badText, text + "\n", root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        assertThat(badText).doesNotExist();
        byte[] original = Files.readAllBytes(file);
        assertThatThrownBy(() -> AnchorNoteOperator.writeNew(file, text, root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class)
                .satisfies(f -> assertThat(cause(f)).isInstanceOf(java.nio.file.FileAlreadyExistsException.class));
        assertThat(Files.readAllBytes(file)).isEqualTo(original);
        Path nested = Files.createDirectories(root.resolve("backend/target"));
        assertThatThrownBy(() -> AnchorNoteOperator.writeNew(nested.resolve("note"), text, root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        Path traversal = root.resolve("../repo/inside");
        assertThatThrownBy(() -> AnchorNoteOperator.writeNew(traversal, text, root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        Path link = temp.resolve("link-inside");
        Files.createSymbolicLink(link, root);
        assertThatThrownBy(() -> AnchorNoteOperator.writeNew(link.resolve("note"), text, root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        Path dangling = temp.resolve("dangling");
        Files.createSymbolicLink(dangling, temp.resolve("missing-target"));
        assertThatThrownBy(() -> AnchorNoteOperator.writeNew(dangling, text, root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class)
                .satisfies(f -> assertThat(cause(f)).isInstanceOf(java.nio.file.FileAlreadyExistsException.class)
                        .hasMessage("Anchor note already exists"));
        assertThatThrownBy(() -> AnchorNoteOperator.writeNew(temp.resolve("missing-parent/note"), text, root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        Path real = temp.toRealPath();
        assertThatThrownBy(() -> AnchorNoteOperator.writeNew(real.resolve("repo/inside"), text, temp))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
    }

    @Test void beforeChecksSetEqualityHistoryAndCanonicalNote() throws Exception {
        Setup setup = setup("before");
        Path root = repo();
        Path file = note(setup, one(setup));
        AnchorNoteOperator.checkBefore(file, one(setup), setup.log(), root);
        open(setup);
        AnchorNoteOperator.checkBefore(file, one(setup), setup.log(), root);
        Path second = secondLock(setup, "reserve", LockRecord.Kind.RESERVE);
        var extra = new AnchorNoteOperator.Binding(second, setup.seal());
        Path extraNote = note(setup, List.of(setup.binding(), extra));
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(extraNote, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(file, List.of(setup.binding(), extra), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(file,
                List.of(setup.binding(), new AnchorNoteOperator.Binding(setup.root().resolve("./" +
                        setup.lock().getFileName()), setup.seal())), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        Path headNote = note(setup, one(setup));
        Files.delete(setup.log());
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(headNote, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        Files.writeString(file, Files.readString(file) + "\n");
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(file, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        Files.writeString(file, " {} ");
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(file, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        Files.write(file, new byte[] {(byte) 0xc3, (byte) 0x28});
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(file, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class)
                .satisfies(f -> assertThat(cause(f)).isInstanceOf(java.nio.charset.MalformedInputException.class));
        Path directory = Files.createDirectory(temp.resolve("outside-note-directory"));
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(directory, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(temp.resolve("absent"), one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        Path insideNote = root.resolve("inside");
        Files.writeString(insideNote, AnchorNoteOperator.render(one(setup), setup.log()).text());
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(insideNote, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
    }

    @Test void beforeRefusesShortChangedAndUnanchoredLogs() throws Exception {
        Setup setup = setup("log");
        Path root = repo();
        Path zeroHead = note(setup, one(setup));
        open(setup);
        Path oneHead = note(setup, one(setup));
        AnchorNoteOperator.checkBefore(oneHead, one(setup), setup.log(), root);
        open(setup);
        AnchorNoteOperator.checkBefore(oneHead, one(setup), setup.log(), root);
        Path twoHead = note(setup, one(setup));
        String full = Files.readString(setup.log());
        Files.writeString(setup.log(), full.substring(0, full.indexOf('\n') + 1));
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(twoHead, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class)
                .satisfies(f -> assertThat(cause(f)).hasMessageContaining("shorter"));
        Files.writeString(setup.log(), Files.readString(setup.log()).replace(PURPOSE, "changed purpose"));
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(oneHead, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class)
                .satisfies(f -> assertThat(cause(f)).hasMessageContaining("history changed"));
        Files.writeString(setup.log(), full.replaceFirst("\"prevSha256\":\"[0-9a-f]{64}\"",
                "\"prevSha256\":\"" + OTHER_HASH + "\""));
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(oneHead, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class)
                .satisfies(f -> assertThat(cause(f)).isInstanceOf(ArmKeyAccess.InvalidAccessLog.class));
        Files.writeString(setup.log(), full.substring(0, full.indexOf('\n') + 1));
        rewriteLog(setup.log(), IntegritySupport.detachedHash(setup.lock()), OTHER_HASH);
        assertThatThrownBy(() -> AnchorNoteOperator.checkBefore(zeroHead, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class)
                .satisfies(f -> assertThat(cause(f)).hasMessageContaining("Unanchored lock"));
    }

    @Test void afterChecksOpenLogSetAndDisk() throws Exception {
        Setup setup = setup("after");
        Path root = repo();
        Path file = note(setup, one(setup));
        assertThatThrownBy(() -> AnchorNoteOperator.checkAfter(file, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        open(setup);
        AnchorNoteOperator.checkAfter(file, one(setup), setup.log(), root);
        Path second = secondLock(setup, "reserve", LockRecord.Kind.RESERVE);
        var extra = new AnchorNoteOperator.Binding(second, setup.seal());
        Path extraNote = note(setup, List.of(setup.binding(), extra));
        assertThatThrownBy(() -> AnchorNoteOperator.checkAfter(extraNote, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        assertThatThrownBy(() -> AnchorNoteOperator.checkAfter(file, List.of(setup.binding(), extra), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        rewriteLog(setup.log(), IntegritySupport.detachedHash(setup.lock()), OTHER_HASH);
        assertThatThrownBy(() -> AnchorNoteOperator.checkAfter(file, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
        rewriteLog(setup.log(), OTHER_HASH, IntegritySupport.detachedHash(setup.lock()));
        rewriteLock(setup.lock());
        assertThatThrownBy(() -> AnchorNoteOperator.checkAfter(file, one(setup), setup.log(), root))
                .isInstanceOf(AnchorNoteOperator.InvalidAnchorOperation.class);
    }

    @Test void driverModesAndRefusalsPrintOnlySafeFixedMessages() throws Exception {
        Setup setup = setup("driver");
        Path root = repo();
        Map<String, String> base = new HashMap<>(Map.of("mode", "render", "log", setup.log().toString(),
                "lock.1", setup.lock().toString(), "seal.1", setup.seal().toString()));
        Path file = temp.resolve("driver-note");
        byte[] lockBefore = Files.readAllBytes(setup.lock());
        byte[] sealBefore = Files.readAllBytes(setup.seal());
        String expectedText = AnchorNoteOperator.render(one(setup), setup.log()).text();
        String expectedFingerprint = AnchorNoteOperator.render(one(setup), setup.log()).fingerprint();
        Map<String, String> noOut = new HashMap<>(base);
        assertThat(capture(noOut)).isEqualTo("ANCHOR NOTE:\n" + expectedText + "\nfingerprint: "
                + expectedFingerprint + "\nlog absent: head recorded as zero entries\n");
        base.put("out", file.toString());
        String rendered = capture(base);
        assertThat(rendered).isEqualTo("ANCHOR NOTE:\n" + expectedText + "\nfingerprint: "
                + expectedFingerprint + "\nlog absent: head recorded as zero entries\n"
                + "anchor note file written: " + file + "\n");
        assertThat(Files.readString(file)).isEqualTo(AnchorNoteOperator.render(one(setup), setup.log()).text());
        assertThat(Files.readAllBytes(setup.lock())).isEqualTo(lockBefore);
        assertThat(Files.readAllBytes(setup.seal())).isEqualTo(sealBefore);
        byte[] noteBefore = Files.readAllBytes(file);
        Map<String, String> before = new HashMap<>(base);
        before.remove("out"); before.put("note", file.toString()); before.put("mode", "check-before");
        assertThat(capture(before)).isEqualTo("anchor check PASS: check-before\n");
        assertThat(Files.readAllBytes(file)).isEqualTo(noteBefore);
        open(setup);
        byte[] logBefore = Files.readAllBytes(setup.log());
        Map<String, String> after = new HashMap<>(before);
        after.put("mode", "check-after");
        assertThat(capture(after)).isEqualTo("anchor check PASS: check-after\n");
        assertThat(Files.readAllBytes(setup.log())).isEqualTo(logBefore);
        assertThat(Files.readAllBytes(file)).isEqualTo(noteBefore);
        assertThat(Files.readAllBytes(setup.lock())).isEqualTo(lockBefore);
        assertThat(Files.readAllBytes(setup.seal())).isEqualTo(sealBefore);
        Map<String, String> invalid = new HashMap<>(noOut);
        invalid.put("mode", "typo");
        assertFailure(invalid);
        invalid = new HashMap<>(base); invalid.put("log", "relative"); assertFailure(invalid);
        invalid = new HashMap<>(base); invalid.remove("lock.1"); invalid.remove("seal.1");
        invalid.put("lock.2", setup.lock().toString()); invalid.put("seal.2", setup.seal().toString());
        assertFailure(invalid);
        invalid = new HashMap<>(base); invalid.remove("seal.1"); assertFailure(invalid);
        invalid = new HashMap<>(before); invalid.remove("note"); assertFailure(invalid);
        invalid = new HashMap<>(base); invalid.remove("log"); assertFailure(invalid);
        invalid = new HashMap<>(base);
        invalid.put("out", AnchorNoteOperator.repoRootOfWorkingDirectory().resolve("inside").toString());
        assertFailure(invalid);
        invalid = new HashMap<>(base); assertFailure(invalid);
        invalid = new HashMap<>(base);
        for (int i = 2; i <= AnchorNoteOperator.MAX_BINDINGS + 1; i++) {
            invalid.put("lock." + i, temp.resolve("missing-lock-" + i).toString());
            invalid.put("seal." + i, temp.resolve("missing-seal-" + i).toString());
        }
        assertFailure(invalid);
        invalid = new HashMap<>(noOut);
        invalid.put("lock.1", temp.resolve("CANARY_PRIVATE-missing-lock").toString());
        assertThat(failureOutput(invalid)).doesNotContain("CANARY_PRIVATE");
    }

    private static String capture(Map<String, String> properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream output = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            AnchorNoteOperatorTest.run(properties, output);
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }
    private static void assertFailure(Map<String, String> properties) {
        assertThat(failureOutput(properties)).startsWith("anchor check FAIL: InvalidAnchorOperation:")
                .doesNotContain("ANCHOR NOTE:");
    }
    private static String failureOutput(Map<String, String> properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream output = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            assertThatThrownBy(() -> AnchorNoteOperatorTest.run(properties, output)).isInstanceOf(AssertionError.class);
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }

    @Test void renderAndChecksLeaveAllInputsByteIdentical() throws Exception {
        Setup setup = setup("readonly");
        Path root = repo();
        open(setup);
        Path file = note(setup, one(setup));
        List<Path> inputs = List.of(setup.lock(), setup.seal(), IntegritySupport.detached(setup.lock()),
                IntegritySupport.detached(setup.seal()), setup.log(), file);
        Map<Path, byte[]> before = new HashMap<>();
        for (Path input : inputs) before.put(input, Files.readAllBytes(input));
        AnchorNoteOperator.render(one(setup), setup.log());
        AnchorNoteOperator.checkBefore(file, one(setup), setup.log(), root);
        AnchorNoteOperator.checkAfter(file, one(setup), setup.log(), root);
        for (Path input : inputs) assertThat(Files.readAllBytes(input)).isEqualTo(before.get(input));
    }

    @Test void driverSourceDoesNotTriggerOperatorEntryScan() throws Exception {
        Path source = AnchorNoteOperator.repoRootOfWorkingDirectory().resolve(
                "backend/src/test/java/com/studysnap/backend/benchmark/AnchorNoteOperatorTest.java");
        String body = Files.readString(source);
        assertThat(body).doesNotContain("llm" + ".benchmark").contains("assumeTrue(mode != null)");
    }
}
