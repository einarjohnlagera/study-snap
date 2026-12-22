package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Blinded item ids the scoring driver declared as having no verdict from one scorer. Preregistered: a missing
 * scorer verdict is its own case (the pair goes to the human set) and a failed call is never re-asked.
 * Coverage stays strict: every id is either scored or declared, never both.
 */
record RealRunDeclaredMissing(Set<String> p, Set<String> s) {
    static final RealRunDeclaredMissing NONE = new RealRunDeclaredMissing(Set.of(), Set.of());

    /** No file means nothing is declared, which keeps every check as strict as before. */
    static RealRunDeclaredMissing load(String file) {
        if (file == null || file.isBlank()) return NONE;
        try {
            JsonNode root = IntegritySupport.JSON.readTree(Files.readString(Path.of(file)));
            if (root == null || !root.isObject() || root.size() != 2) throw invalid();
            return new RealRunDeclaredMissing(ids(root.get("P")), ids(root.get("S")));
        } catch (IOException exception) {
            throw invalid();
        }
    }

    static boolean covers(Set<String> all, Set<String> scored, Set<String> declared) {
        if (!all.containsAll(declared) || scored.stream().anyMatch(declared::contains)) return false;
        Set<String> union = new HashSet<>(scored);
        union.addAll(declared);
        return union.equals(all);
    }

    /** Class A: a declared item has no row at all; every other item has one valid row. */
    boolean coversClassA(Map<String, ClassAScoreFilesV2.ItemScores> scores) {
        if (!scores.keySet().containsAll(p) || !scores.keySet().containsAll(s)) return false;
        return scores.values().stream().allMatch(item ->
                item.p().status() == expected(p, item.id()) && item.s().status() == expected(s, item.id()));
    }

    private static ClassAScoreFilesV2.Status expected(Set<String> declared, String id) {
        return declared.contains(id) ? ClassAScoreFilesV2.Status.MISSING : ClassAScoreFilesV2.Status.OK;
    }

    private static Set<String> ids(JsonNode array) {
        if (array == null || !array.isArray()) throw invalid();
        Set<String> result = new HashSet<>();
        for (JsonNode id : array) {
            if (!id.isTextual() || !id.asText().matches("blind-[0-9]+") || !result.add(id.asText())) throw invalid();
        }
        return Set.copyOf(result);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Declared missing list is invalid");
    }
}
