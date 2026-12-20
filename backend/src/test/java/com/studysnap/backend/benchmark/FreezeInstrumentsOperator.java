package com.studysnap.backend.benchmark;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Map;

/** Key-free, content-free owner entry point for the detached instrument inventory. */
final class FreezeInstrumentsOperator {
    private static final String PREFIX = "FREEZE-INSTRUMENTS|";
    private FreezeInstrumentsOperator() {}

    static int run(Map<String, String> properties, PrintStream out) {
        return run(properties, out, FreezeInstruments.FROZEN_CLASS_A);
    }

    static int run(Map<String, String> properties, PrintStream out, Map<String, String> classAPins) {
        try {
            Path freezePath = absolute(properties.get("freeze"));
            Path repoRoot = absolute(properties.get("repo"));
            Path classADir = absolute(properties.get("classaDir"));
            FreezeRecord record = FreezeRecord.load(freezePath);
            var results = FreezeInstruments.check(record, repoRoot, classADir, classAPins);
            int passed = 0;
            for (var result : results) {
                if (result.passed()) passed++;
                out.println(PREFIX + (result.passed() ? "PASS" : "FAIL") + "|"
                        + result.role() + "|" + result.reason());
            }
            out.println(PREFIX + "required=" + results.size() + "|passed=" + passed);
            return passed == results.size() ? 0 : 1;
        } catch (Throwable failure) {
            if (out != null) out.println(PREFIX + "ERROR|" + failure.getClass().getSimpleName());
            return 1;
        }
    }

    private static Path absolute(String value) {
        if (value == null) throw new IllegalArgumentException();
        Path path = Path.of(value);
        if (!path.isAbsolute()) throw new IllegalArgumentException();
        return path;
    }
}
