package com.studysnap.backend.benchmark;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FreezeInstrumentsLogicTest {
    @TempDir Path temp;
    private static final List<String> ROLES = List.of(
            "classB:classb-scorer-template-P.txt", "classB:classb-scorer-template-S.txt",
            "classB:classb-human-instruction-v2.md", "classA:pilot-scorer-template-P.txt",
            "classA:pilot-scorer-template-S.txt");

    private FreezeInstrumentsFixtures rig() throws IOException { return new FreezeInstrumentsFixtures(temp); }
    private static List<FreezeInstruments.Result> check(FreezeInstrumentsFixtures rig, Map<String, String> listed) {
        return FreezeInstruments.check(rig.record(listed), rig.repo, rig.classADir, rig.pins);
    }
    private static void oneFailure(List<FreezeInstruments.Result> results, String role, String reason) {
        assertThat(results).hasSize(5);
        assertThat(results.stream().filter(result -> !result.passed()).toList())
                .containsExactly(new FreezeInstruments.Result(role, false, reason));
        assertThat(results.stream().filter(FreezeInstruments.Result::passed).count()).isEqualTo(4);
    }

    @Test void completeInventoryPassesWithAnUnrelatedManifest() throws Exception {
        var rig = rig();
        var listed = rig.allListed();
        listed.put(temp.resolve("unrelated.txt").toString(), "f".repeat(64));
        assertThat(check(rig, listed)).extracting(FreezeInstruments.Result::role).containsExactlyElementsOf(ROLES);
        assertThat(check(rig, listed)).allSatisfy(result -> {
            assertThat(result.passed()).isTrue();
            assertThat(result.reason()).isEqualTo("listed, digest matches");
        });
        FreezeInstruments.require(rig.record(listed), rig.repo, rig.classADir, rig.pins);
    }

    @ParameterizedTest @ValueSource(ints = {0, 1, 2, 3, 4})
    void omittingEachRequiredRoleFailsOnlyThatRole(int index) throws Exception {
        var rig = rig();
        var listed = rig.allListed();
        listed.remove(rig.files.get(ROLES.get(index)).toString());
        oneFailure(check(rig, listed), ROLES.get(index), "NOT LISTED in the freeze manifests");
        assertThatThrownBy(() -> FreezeInstruments.require(rig.record(listed), rig.repo, rig.classADir, rig.pins))
                .isInstanceOf(FreezeInstruments.InvalidInstrumentInventory.class)
                .hasMessage(ROLES.get(index) + ": NOT LISTED in the freeze manifests");
    }

    @ParameterizedTest @ValueSource(ints = {0, 1, 2, 3, 4})
    void wrongListedDigestFailsOnlyThatRole(int index) throws Exception {
        var rig = rig();
        var listed = rig.allListed();
        listed.put(rig.files.get(ROLES.get(index)).toString(), "0".repeat(64));
        oneFailure(check(rig, listed), ROLES.get(index), "LISTED DIGEST differs from the file");
    }

    @ParameterizedTest @ValueSource(strings = {"relative", "case", "parent-segment", "wrong-directory"})
    void nearMatchPathDoesNotSatisfyAbsoluteExactPath(String mutation) throws Exception {
        var rig = rig();
        var listed = rig.allListed();
        Path file = rig.files.get(ROLES.get(0));
        String digest = listed.remove(file.toString());
        String near = switch (mutation) {
            case "relative" -> rig.repo.relativize(file).toString();
            case "case" -> file.toString().replace("classb-scorer", "Classb-scorer");
            case "parent-segment" -> file.getParent() + "/../benchmark/" + file.getFileName();
            default -> rig.repo.resolve("wrong").resolve(file.getFileName()).toString();
        };
        listed.put(near, digest);
        oneFailure(check(rig, listed), ROLES.get(0), "NOT LISTED in the freeze manifests");
    }

    @ParameterizedTest @ValueSource(strings = {"missing", "symlink", "directory"})
    void invalidInstrumentFileFailsWithoutFilesystemText(String mutation) throws Exception {
        var rig = rig();
        var listed = rig.allListed();
        Path file = rig.files.get(ROLES.get(0));
        Files.delete(file);
        if (mutation.equals("symlink")) {
            Path target = temp.resolve("sentinel-private-instrument");
            Files.writeString(target, "private sentinel");
            try { Files.createSymbolicLink(file, target); }
            catch (UnsupportedOperationException | IOException exception) {
                Assumptions.assumeTrue(false, "symbolic links unavailable in this filesystem");
            }
        }
        if (mutation.equals("directory")) Files.createDirectory(file);
        oneFailure(check(rig, listed), ROLES.get(0), "file missing, symlink or not absolute");
    }

    @Test void anInstrumentBehindASymlinkedParentDirectoryFailsEvenWhenTheFileItselfIsRegular() throws Exception {
        var rig = rig();
        var listed = rig.allListed();
        Path real = temp.resolve("real-class-a");
        Files.move(rig.classADir, real);
        try { Files.createSymbolicLink(rig.classADir, real); }
        catch (UnsupportedOperationException | IOException exception) {
            Assumptions.assumeTrue(false, "symbolic links unavailable in this filesystem");
        }
        var results = check(rig, listed);
        assertThat(results.stream().filter(result -> !result.passed()).map(FreezeInstruments.Result::role).toList())
                .containsExactly(ROLES.get(3), ROLES.get(4));
        assertThat(results.stream().filter(result -> !result.passed()).map(FreezeInstruments.Result::reason).distinct().toList())
                .containsExactly("file missing, symlink or not absolute");
    }

    @Test void anUnnormalizedRepoRootStillMatchesTheNormalizedListedPath() throws Exception {
        var rig = rig();
        var listed = rig.allListed();
        Path detour = rig.repo.getParent().resolve("detour").resolve("..").resolve("repo");
        Files.createDirectories(rig.repo.getParent().resolve("detour"));
        var results = FreezeInstruments.check(rig.record(listed), detour, rig.classADir, rig.pins);
        assertThat(results).allSatisfy(result -> assertThat(result.passed()).isTrue());
    }

    @Test void relativeRootsAreRefusedAsFilesNotProbed() throws Exception {
        var rig = rig();
        var listed = rig.allListed();
        var results = FreezeInstruments.check(rig.record(listed), Path.of("relative"), Path.of("relative"), rig.pins);
        assertThat(results).allSatisfy(result -> assertThat(result.reason())
                .isEqualTo("file missing, symlink or not absolute"));
    }

    @Test void missingAndWrongClassBSidecarFail() throws Exception {
        var rig = rig();
        var listed = rig.allListed();
        Path file = rig.files.get(ROLES.get(1));
        Path sidecar = file.resolveSibling(file.getFileName() + ".sha256");
        Files.delete(sidecar);
        oneFailure(check(rig, listed), ROLES.get(1), "sidecar missing");
        Files.writeString(sidecar, "0".repeat(64));
        oneFailure(check(rig, listed), ROLES.get(1), "sidecar differs from the file");
    }

    @Test void classAPinAndCombinedReasonsAreOrdered() throws Exception {
        var rig = rig();
        var listed = rig.allListed();
        var badPins = new LinkedHashMap<>(rig.pins);
        badPins.put(FreezeInstruments.P, "0".repeat(64));
        oneFailure(FreezeInstruments.check(rig.record(listed), rig.repo, rig.classADir, badPins), ROLES.get(3),
                "differs from the digest the owner froze for this instrument");
        listed.remove(rig.files.get(ROLES.get(3)).toString());
        oneFailure(FreezeInstruments.check(rig.record(listed), rig.repo, rig.classADir, badPins), ROLES.get(3),
                "NOT LISTED in the freeze manifests; differs from the digest the owner froze for this instrument");
        assertThat(FreezeInstruments.CLASS_A_P).isEqualTo("6c09d068744c1e77a6d097d80cc8c249f463850b9285c0e418b5f0068d7cea97");
        assertThat(FreezeInstruments.CLASS_A_S).isEqualTo("53fa7ad989e422d736a4e93031d4711c6cb9876728576079cbbe4328ade6c6da");
    }

    @Test void committedClassBFilesMustMatchTheirSidecars() throws Exception {
        var rig = rig();
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
        Map<String, String> listed = rig.allListed();
        for (String name : FreezeInstruments.CLASS_B) {
            listed.remove(rig.files.get("classB:" + name).toString());
            Path committed = repo.resolve("backend/src/test/resources/benchmark").resolve(name);
            listed.put(committed.toString(), FreezeRecord.sha256(committed));
        }
        Map<String, String> pins = new LinkedHashMap<>(rig.pins);
        FreezeInstruments.CLASS_B.forEach(name -> pins.put(name, FreezeInstruments.FROZEN_PINS.get(name)));
        assertThat(FreezeInstruments.check(rig.record(listed), repo, rig.classADir, pins))
                .allSatisfy(result -> assertThat(result.passed()).as(result.role()).isTrue());
        for (String name : FreezeInstruments.CLASS_B)
            assertThat(FreezeRecord.sha256(repo.resolve("backend/src/test/resources/benchmark").resolve(name)))
                    .isEqualTo(FreezeInstruments.FROZEN_PINS.get(name));
    }

    @ParameterizedTest @ValueSource(ints = {0, 1, 2})
    void changedClassBBytesWithUpdatedSidecarAndFreezeStillFailOwnerPin(int index) throws Exception {
        var rig = rig();
        String name = FreezeInstruments.CLASS_B.get(index);
        Path file = rig.files.get("classB:" + name);
        Files.writeString(file, "SENTINEL_CHANGED_INSTRUMENT");
        Files.writeString(file.resolveSibling(name + ".sha256"), FreezeRecord.sha256(file));
        oneFailure(check(rig, rig.allListed()), "classB:" + name,
                "differs from the digest the owner froze for this instrument");
    }

    @Test void pythonAndJavaAgreeOnClassBRolesAcrossCompleteAndFiveOmissions() throws Exception {
        Assumptions.assumeTrue(pythonAvailable(), "python3 is not on PATH");
        var rig = rig();
        Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
        Path script = repo.resolve("docs/claude-plans/2026-12-19-eng-50b/prefreeze_instrument_check.py");
        for (int omitted = -1; omitted < 5; omitted++) {
            Map<String, String> listed = rig.allListed();
            if (omitted >= 0) listed.remove(rig.files.get(ROLES.get(omitted)).toString());
            rig.write(listed);
            var javaResults = check(rig, listed);
            Process process = new ProcessBuilder("python3", "-I", script.toString(), "--freeze",
                    rig.freezePath.toString(), "--repo-root", rig.repo.toString(), "--classa-dir",
                    rig.classADir.toString()).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(process.waitFor()).isIn(0, 1);
            Set<String> pythonClassBFailures = output.lines().filter(line -> line.startsWith("FAIL classB:"))
                    .map(line -> line.substring(5, line.indexOf(": ", 5)))
                    .collect(java.util.stream.Collectors.toSet());
            Set<String> javaClassBFailures = javaResults.stream().filter(result -> !result.passed())
                    .map(FreezeInstruments.Result::role).filter(role -> role.startsWith("classB:"))
                    .collect(java.util.stream.Collectors.toSet());
            assertThat(pythonClassBFailures).as("omitted index " + omitted).isEqualTo(javaClassBFailures);
            Set<String> pythonMissing = output.lines().filter(line -> line.contains("NOT LISTED in the freeze manifests"))
                    .map(line -> line.substring(5, line.indexOf(": ", 5)))
                    .collect(java.util.stream.Collectors.toSet());
            Set<String> javaMissing = javaResults.stream()
                    .filter(result -> result.reason().contains("NOT LISTED in the freeze manifests"))
                    .map(FreezeInstruments.Result::role).collect(java.util.stream.Collectors.toSet());
            assertThat(pythonMissing).as("missing roles at index " + omitted).isEqualTo(javaMissing);
        }
    }

    private static boolean pythonAvailable() {
        try {
            Process process = new ProcessBuilder("python3", "--version").start();
            return process.waitFor() == 0;
        } catch (IOException | InterruptedException exception) {
            return false;
        }
    }
}
