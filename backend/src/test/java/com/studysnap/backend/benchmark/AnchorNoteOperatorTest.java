package com.studysnap.backend.benchmark;

import java.io.PrintStream;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Explicit owner entry point; skipped unless a mode property is present. */
class AnchorNoteOperatorTest {
    private static final String PREFIX = "frb.anchors.";
    private static final String MODE = "mode";
    private static final String LOG = "log";
    private static final String NOTE = "note";
    private static final String OUT = "out";
    private static final String LOCK = "lock.";
    private static final String SEAL = "seal.";
    private static final String RENDER = "render";
    private static final String BEFORE = "check-before";
    private static final String AFTER = "check-after";
    private static final String INVALID_INPUT = "Invalid anchor operator properties";

    @Test void ownerOperator() {
        String mode = System.getProperty(PREFIX + MODE);
        assumeTrue(mode != null);
        run(systemProperties(), System.out);
    }

    private static Map<String, String> systemProperties() {
        Map<String, String> properties = new TreeMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> properties.put(name.substring(PREFIX.length()), System.getProperty(name)));
        return properties;
    }

    static void run(Map<String, String> properties, PrintStream out) {
        try {
            if (properties == null || out == null) throw new IllegalArgumentException(INVALID_INPUT);
            String mode = properties.get(MODE);
            if (!List.of(RENDER, BEFORE, AFTER).contains(mode))
                throw new IllegalArgumentException("Unknown anchor mode");
            Path logFile = required(properties, LOG);
            List<AnchorNoteOperator.Binding> bindings = bindings(properties);
            Path repoRoot = AnchorNoteOperator.repoRootOfWorkingDirectory();
            if (RENDER.equals(mode)) {
                Path outFile = optional(properties, OUT);
                AnchorNoteOperator.RenderResult rendered = AnchorNoteOperator.render(bindings, logFile);
                if (outFile != null) AnchorNoteOperator.writeNew(outFile, rendered.text(), repoRoot);
                out.println("ANCHOR NOTE:");
                out.println(rendered.text());
                out.println("fingerprint: " + rendered.fingerprint());
                if (rendered.logAbsent()) out.println("log absent: head recorded as zero entries");
                if (outFile != null) out.println("anchor note file written: " + outFile);
            } else {
                Path noteFile = required(properties, NOTE);
                if (BEFORE.equals(mode)) AnchorNoteOperator.checkBefore(noteFile, bindings, logFile, repoRoot);
                else AnchorNoteOperator.checkAfter(noteFile, bindings, logFile, repoRoot);
                out.println("anchor check PASS: " + mode);
            }
        } catch (RuntimeException exception) {
            AnchorNoteOperator.InvalidAnchorOperation failure = exception instanceof AnchorNoteOperator.InvalidAnchorOperation
                    ? (AnchorNoteOperator.InvalidAnchorOperation) exception
                    : new AnchorNoteOperator.InvalidAnchorOperation(INVALID_INPUT, exception);
            out.println("anchor check FAIL: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            throw new AssertionError("anchor operation failed");
        }
    }

    private static List<AnchorNoteOperator.Binding> bindings(Map<String, String> properties) {
        int largest = 0;
        for (String name : properties.keySet()) {
            if (!name.startsWith(LOCK) && !name.startsWith(SEAL)) continue;
            String suffix = name.substring(name.indexOf('.') + 1);
            if (!suffix.matches("[1-9][0-9]*")) throw new IllegalArgumentException(INVALID_INPUT);
            int index = Integer.parseInt(suffix);
            largest = Math.max(largest, index);
        }
        if (largest < 1 || largest > AnchorNoteOperator.MAX_BINDINGS)
            throw new IllegalArgumentException(INVALID_INPUT);
        List<AnchorNoteOperator.Binding> result = new ArrayList<>();
        for (int i = 1; i <= largest; i++)
            result.add(new AnchorNoteOperator.Binding(required(properties, LOCK + i), required(properties, SEAL + i)));
        return List.copyOf(result);
    }

    private static Path required(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(INVALID_INPUT);
        try {
            Path path = Path.of(value);
            if (!path.isAbsolute()) throw new IllegalArgumentException("Absolute anchor path required");
            return path;
        } catch (InvalidPathException exception) {
            throw new IllegalArgumentException(INVALID_INPUT, exception);
        }
    }

    private static Path optional(Map<String, String> properties, String name) {
        return properties.containsKey(name) ? required(properties, name) : null;
    }
}
