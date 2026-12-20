package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Shared generation and freeze-time count and role-shape rules. */
final class ManifestShape {
    static final String A_PRIMARY = "classA.primary";
    static final String A_RESERVE = "classA.reserve";
    static final String B_PRIMARY = "classB.primary";
    static final String B_RESERVE = "classB.reserve";
    static final List<String> ROLES = List.of(A_PRIMARY, B_PRIMARY, A_RESERVE, B_RESERVE);

    record Row(String id, String workflow, String subgroup) {}
    private ManifestShape() {}

    static boolean roleReserve(String role) { return role.endsWith("reserve"); }

    static boolean validFlag(JsonNode json, String role) {
        return json.has("reserve") && json.path("reserve").isBoolean()
                && json.path("reserve").asBoolean() == roleReserve(role);
    }

    static Map<String, List<Row>> read(Map<String, Path> files,
                                       Function<String, ? extends RuntimeException> invalid) throws IOException {
        java.util.Map<String, List<Row>> result = new java.util.LinkedHashMap<>();
        for (String role : ROLES) {
            List<Row> rows = new ArrayList<>();
            for (String line : Files.readAllLines(files.get(role), StandardCharsets.UTF_8)) {
                JsonNode json;
                try { json = IntegritySupport.JSON.readTree(line); }
                catch (IOException exception) { throw invalid.apply("A frozen manifest row cannot be parsed"); }
                if (json == null || !json.isObject() || !validFlag(json, role))
                    throw invalid.apply("Invalid reserve flag in " + role);
                String id = json.path(role.startsWith("classA") ? "caseId" : "fixtureId").asText();
                String workflow = Stage1RunPlan.workflowName(json.path("workflow").asText());
                String subgroup = json.path("subgroup").isTextual() ? json.path("subgroup").asText() : null;
                rows.add(new Row(id, workflow, subgroup));
            }
            result.put(role, List.copyOf(rows));
        }
        return Map.copyOf(result);
    }

    static void counts(FrozenGateParameters parameters, Map<String, List<Row>> byRole,
                       Function<String, ? extends RuntimeException> invalid, boolean contentFree) {
        unique(byRole, invalid, contentFree);
        for (var entry : parameters.workflows.entrySet()) {
            String workflow = entry.getKey();
            int primary = count(byRole.get(A_PRIMARY), workflow, null) + count(byRole.get(B_PRIMARY), workflow, null);
            int reserve = count(byRole.get(A_RESERVE), workflow, null) + count(byRole.get(B_RESERVE), workflow, null);
            boolean classAUnderFrb = parameters.frbEnabled && !parameters.frbClassBWorkflows.contains(workflow);
            int expectedReserve = classAUnderFrb ? 0 : parameters.reserveSize;
            if (primary != entry.getValue().primarySize() || reserve != expectedReserve)
                throw invalid.apply("Manifest counts differ from frozen parameters: " + workflow
                        + (contentFree ? " primary=" + primary + " reserve=" + reserve : ""));
            for (var subgroup : entry.getValue().subgroups().entrySet()) {
                int primarySubgroup = count(byRole.get(A_PRIMARY), workflow, subgroup.getKey());
                int reserveSubgroup = count(byRole.get(A_RESERVE), workflow, subgroup.getKey());
                if (primarySubgroup != subgroup.getValue()
                        || reserveSubgroup != (classAUnderFrb ? 0 : subgroup.getValue()))
                    throw invalid.apply("Subgroup allocation differs from freeze: " + workflow + "/"
                            + subgroup.getKey() + (contentFree ? " primary=" + primarySubgroup
                            + " reserve=" + reserveSubgroup : ""));
            }
        }
    }

    static void unique(Map<String, List<Row>> byRole,
                       Function<String, ? extends RuntimeException> invalid, boolean contentFree) {
        Set<String> ids = new HashSet<>();
        for (String role : ROLES) for (Row row : byRole.get(role))
            if (!ids.add(row.id())) throw invalid.apply(contentFree
                    ? "Duplicate case across manifest roles: " + role
                    : "Duplicate case across manifests: " + row.id());
    }

    private static int count(List<Row> rows, String workflow, String subgroup) {
        return (int) rows.stream().filter(row -> workflow.equals(row.workflow())
                && (subgroup == null || subgroup.equals(row.subgroup()))).count();
    }
}
