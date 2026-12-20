package com.studysnap.backend.benchmark;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;

class FreezeInstrumentsOperatorLogicTest {
    @TempDir Path temp;

    private record Output(int code, String text) {}
    private static Output run(Map<String, String> properties, Map<String, String> pins) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int code = FreezeInstrumentsOperator.run(properties,
                new PrintStream(bytes, true, StandardCharsets.UTF_8), pins);
        return new Output(code, bytes.toString(StandardCharsets.UTF_8));
    }
    private static Map<String, String> properties(FreezeInstrumentsFixtures rig) {
        return Map.of("freeze", rig.freezePath.toString(), "repo", rig.repo.toString(),
                "classaDir", rig.classADir.toString());
    }

    @Test void passPrintsFiveLinesAndCount() throws Exception {
        var rig = new FreezeInstrumentsFixtures(temp);
        rig.write(rig.allListed());
        Output output = run(properties(rig), rig.pins);
        assertThat(output.code()).isZero();
        assertThat(output.text().lines().toList()).hasSize(6);
        assertThat(output.text().lines().filter(line -> line.startsWith("FREEZE-INSTRUMENTS|PASS|"))).hasSize(5);
        assertThat(output.text()).endsWith("FREEZE-INSTRUMENTS|required=5|passed=5\n");
    }

    @Test void omittedRoleFailsAndCountsFour() throws Exception {
        var rig = new FreezeInstrumentsFixtures(temp);
        var listed = rig.allListed();
        listed.remove(rig.files.get("classB:classb-scorer-template-P.txt").toString());
        rig.write(listed);
        Output output = run(properties(rig), rig.pins);
        assertThat(output.code()).isEqualTo(1);
        assertThat(output.text()).contains("FREEZE-INSTRUMENTS|FAIL|classB:classb-scorer-template-P.txt|NOT LISTED in the freeze manifests")
                .endsWith("FREEZE-INSTRUMENTS|required=5|passed=4\n");
    }

    @Test void malformedMissingNonAbsoluteAndMissingPropertyPrintOnlyExceptionClass() throws Exception {
        var rig = new FreezeInstrumentsFixtures(temp);
        rig.write(rig.allListed());
        Map<String, String> props = properties(rig);
        Map<String, String> missingFile = new HashMap<>(props);
        missingFile.put("freeze", temp.resolve("absent.json").toString());
        assertThat(run(missingFile, rig.pins)).isEqualTo(new Output(1, "FREEZE-INSTRUMENTS|ERROR|InvalidFreeze\n"));
        Files.writeString(rig.freezePath, "private-sentinel malformed freeze");
        assertThat(run(props, rig.pins)).isEqualTo(new Output(1, "FREEZE-INSTRUMENTS|ERROR|InvalidFreeze\n"));
        Map<String, String> relative = new HashMap<>(props);
        relative.put("repo", "relative-repo-private-sentinel");
        assertThat(run(relative, rig.pins)).isEqualTo(new Output(1, "FREEZE-INSTRUMENTS|ERROR|IllegalArgumentException\n"));
        Map<String, String> missingProperty = new HashMap<>(props);
        missingProperty.remove("classaDir");
        assertThat(run(missingProperty, rig.pins)).isEqualTo(new Output(1, "FREEZE-INSTRUMENTS|ERROR|IllegalArgumentException\n"));
    }

    @Test void sentinelsInFileNameFreezeTextAndInstrumentBytesStayOutOfOutput() throws Exception {
        var rig = new FreezeInstrumentsFixtures(temp);
        Path instrument = rig.files.get("classB:classb-scorer-template-P.txt");
        Files.writeString(instrument, "PRIVATE_INSTRUMENT_SENTINEL");
        Files.writeString(instrument.resolveSibling(instrument.getFileName() + ".sha256"),
                FreezeRecord.sha256(instrument));
        var listed = rig.allListed();
        listed.put(temp.resolve("PRIVATE_FREEZE_TEXT_SENTINEL").toString(), "f".repeat(64));
        rig.write(listed);
        Path named = temp.resolve("PRIVATE_FILENAME_SENTINEL.json");
        Files.move(rig.freezePath, named);
        Files.move(temp.resolve("freeze.json.sha256"), temp.resolve("PRIVATE_FILENAME_SENTINEL.json.sha256"));
        var props = new HashMap<>(properties(rig));
        props.put("freeze", named.toString());
        ByteArrayOutputStream stderrBytes = new ByteArrayOutputStream();
        PrintStream oldStderr = System.err;
        Output output;
        try {
            System.setErr(new PrintStream(stderrBytes, true, StandardCharsets.UTF_8));
            output = run(props, rig.pins);
        } finally {
            System.setErr(oldStderr);
        }
        assertThat(output.code()).isEqualTo(1);
        assertThat(output.text()).doesNotContain("PRIVATE_INSTRUMENT_SENTINEL", "PRIVATE_FREEZE_TEXT_SENTINEL",
                "PRIVATE_FILENAME_SENTINEL");
        assertThat(stderrBytes.toString(StandardCharsets.UTF_8)).isEmpty();
    }
}
