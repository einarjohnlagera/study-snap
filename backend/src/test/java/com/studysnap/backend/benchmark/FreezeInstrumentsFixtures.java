package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Synthetic files and the same full FreezeRecord constructor/sidecar shape as FreezeInventoryTest. */
final class FreezeInstrumentsFixtures {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    final Path repo;
    final Path classADir;
    final Path freezePath;
    final Map<String, Path> files = new LinkedHashMap<>();
    final Map<String, String> pins = new LinkedHashMap<>();

    FreezeInstrumentsFixtures(Path temp) throws IOException {
        Path root = temp.toRealPath();
        repo = Files.createDirectories(root.resolve("repo"));
        classADir = Files.createDirectories(root.resolve("class-a"));
        freezePath = root.resolve("freeze.json");
        Path resources = Files.createDirectories(repo.resolve("backend/src/test/resources/benchmark"));
        for (String name : FreezeInstruments.CLASS_B) {
            Path file = resources.resolve(name);
            Files.writeString(file, "synthetic instrument " + name + "\n", StandardCharsets.UTF_8);
            Files.writeString(file.resolveSibling(name + ".sha256"), FreezeRecord.sha256(file) + "\n");
            files.put("classB:" + name, file);
            pins.put(name, FreezeRecord.sha256(file));
        }
        for (String name : List.of(FreezeInstruments.P, FreezeInstruments.S)) {
            Path file = classADir.resolve(name);
            Files.writeString(file, "synthetic pilot " + name + "\n", StandardCharsets.UTF_8);
            files.put("classA:" + name, file);
            pins.put(name, FreezeRecord.sha256(file));
        }
    }

    Map<String, String> allListed() throws IOException {
        Map<String, String> listed = new LinkedHashMap<>();
        for (Path file : files.values()) listed.put(file.toAbsolutePath().normalize().toString(), FreezeRecord.sha256(file));
        return listed;
    }

    FreezeRecord record(Map<String, String> listed) {
        Map<String, String> suites = new LinkedHashMap<>();
        for (int index = 0; index < 10; index++) suites.put("suite" + index, "SYNTHETIC");
        return new FreezeRecord("a".repeat(40), "b".repeat(64), "c".repeat(64), listed,
                Map.of("synthetic-prompt", "d".repeat(64)),
                Map.of("BASELINE_MINI", new FreezeRecord.Arm("synthetic", List.of("SYNTHETIC"))),
                Map.of("SYNTHETIC_ROUTE", "synthetic"), LocalDate.of(2026, 12, 20), Set.of(),
                "e".repeat(64), suites, Map.of("SYNTHETIC", BigDecimal.ONE), Map.of());
    }

    Path write(Map<String, String> listed) throws IOException {
        byte[] bytes = JSON.writeValueAsBytes(record(listed));
        Files.write(freezePath, bytes);
        Files.writeString(freezePath.resolveSibling("freeze.json.sha256"), FreezeRecord.sha256(bytes));
        return freezePath;
    }
}
