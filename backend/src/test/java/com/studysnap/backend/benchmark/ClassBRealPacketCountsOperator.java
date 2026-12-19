package com.studysnap.backend.benchmark;

import java.io.PrintStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Counts-only, key-free owner entry point. No exception or fixture-derived text escapes. */
final class ClassBRealPacketCountsOperator {
    @FunctionalInterface interface Scanner {
        void scan(Path directory, Set<String> forbiddenTokens);
    }
    @FunctionalInterface interface TemplateSource {
        byte[] read(Path template) throws IOException;
    }
    static final class InvalidOperation extends RuntimeException {
        InvalidOperation() { super(); }
    }
    static final class DigestMismatch extends RuntimeException {
        DigestMismatch() { super(); }
    }
    private static final String PREFIX = "ENG50C|";
    private static final String JSONL = ".jsonl";
    private static final String RESOURCE_DIR = "backend/src/test/resources/benchmark";
    private static final String TEMPLATE = "classb-scorer-template-";
    private static final String TXT = ".txt";
    private static final String P = "P";
    private static final String S = "S";
    private static final String MARKER_A = "{{";
    private static final String MARKER_B = "@@";
    private static final String SCAN_OK = "OK";
    private static final String CODE_HASH = "HASH";
    private static final String CODE_WORK = "WORK";
    private static final String CODE_LOAD = "LOAD";
    private static final String CODE_EXPORT = "EXPORT";
    private static final String CODE_SCAN = "SCAN";
    private static final String CODE_RENDER = "RENDER";
    private static final String CODE_PARAMETERS = "PARAMETERS";
    private static final String CODE_DELETE = "DELETE";
    private static final String CODE_CONFIG = "CONFIG";
    private static final String OUTPUT_A = "Synthetic answer alpha.";
    private static final String OUTPUT_B = "Synthetic answer beta.";
    private static final Set<String> FORBIDDEN_TOKENS = Set.of("LUNA", "BASELINE_MINI");
    private static final Pattern HIDDEN_KEY = Pattern.compile(
            "\"(?:stratum|sourceLevel|answerableFromCompanion|fixtureId|createdAt)\"\\s*:");

    private ClassBRealPacketCountsOperator() {}

    static void runConfigured(String fixture, String digest, String work, String parameters, PrintStream out) {
        try {
            run(fixture == null ? null : Path.of(fixture), digest,
                    work == null ? null : Path.of(work),
                    parameters == null ? null : Path.of(parameters), out);
        } catch (Throwable failure) {
            if (out != null) {
                error(out, CODE_CONFIG, failure);
                line(out, "tempDeleted=true");
            }
        }
    }

    static void run(Path fixture, String expectedSha256, Path work, PrintStream out) {
        run(fixture, expectedSha256, work, null, out);
    }

    static void run(Path fixture, String expectedSha256, Path work, Path parameters, PrintStream out) {
        run(fixture, expectedSha256, work, parameters, out, PacketMetadataScan::scan);
    }

    static void run(Path fixture, String expectedSha256, Path work, Path parameters,
            PrintStream out, Scanner scanner) {
        run(fixture, expectedSha256, work, parameters, out, scanner, Files::readAllBytes);
    }

    static void run(Path fixture, String expectedSha256, Path work, Path parameters,
            PrintStream out, Scanner scanner, TemplateSource templatesSource) {
        boolean created = false;
        String code = CODE_HASH;
        try {
            if (fixture == null || expectedSha256 == null || work == null || out == null)
                throw new InvalidOperation();
            Path repo = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize());
            code = CODE_WORK;
            if (!work.isAbsolute() || Files.exists(work, LinkOption.NOFOLLOW_LINKS))
                throw new InvalidOperation();
            if (work.getParent().toRealPath().startsWith(repo.toRealPath()))
                throw new InvalidOperation();
            code = CODE_HASH;
            if (fixture.toRealPath().startsWith(repo.toRealPath()))
                throw new InvalidOperation();
            String actual = FreezeRecord.sha256(fixture);
            boolean match = expectedSha256.matches("[0-9a-f]{64}") && expectedSha256.equals(actual);
            line(out, "sha256Match=" + match);
            if (!match) throw new DigestMismatch();
            code = CODE_LOAD;
            List<ClassBCaseManifest.Case> fixtures = ClassBCaseManifest.loadRows(fixture);
            line(out, "rows=" + fixtures.size());
            EnumMap<ClassBCaseManifest.Workflow, int[]> counts = new EnumMap<>(ClassBCaseManifest.Workflow.class);
            for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values())
                counts.put(workflow, new int[2]);
            for (ClassBCaseManifest.Case item : fixtures)
                counts.get(item.workflow())[item.reserve() ? 1 : 0]++;
            for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values()) {
                int[] split = counts.get(workflow);
                line(out, workflow + "|primary=" + split[0] + "|reserve=" + split[1]);
            }
            if (parameters != null) {
                code = CODE_PARAMETERS;
                try {
                    ClassBCaseManifest.load(fixture, FrozenGateParameters.load(parameters));
                    line(out, "countsMatchFrozenParameters=true");
                } catch (Throwable failure) {
                    line(out, "countsMatchFrozenParameters=false");
                    error(out, code, failure);
                }
            }
            code = CODE_WORK;
            Files.createDirectory(work, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------")));
            created = true;
            code = CODE_EXPORT;
            List<ClassBBlindPacketExport.Output> outputs = new ArrayList<>();
            for (ClassBCaseManifest.Case item : fixtures) {
                outputs.add(new ClassBBlindPacketExport.Output(item.fixtureId(),
                        ClassBScoreAggregator.Arm.BASELINE, OUTPUT_A));
                outputs.add(new ClassBBlindPacketExport.Output(item.fixtureId(),
                        ClassBScoreAggregator.Arm.CANDIDATE, OUTPUT_B));
            }
            Path packetDirectory = work.resolve("packets");
            Path placement = work.resolve("placement" + JSONL);
            ClassBBlindPacketExport.Export exported = ClassBBlindPacketExport.export(
                    fixtures, outputs, packetDirectory, placement, 50L);
            Map<String, String> strata = new HashMap<>();
            for (ClassBCaseManifest.Case item : fixtures) strata.put(item.fixtureId(), item.stratum());
            EnumMap<ClassBCaseManifest.Workflow, List<String>> orderedStrata =
                    new EnumMap<>(ClassBCaseManifest.Workflow.class);
            for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values())
                orderedStrata.put(workflow, new ArrayList<>());
            List<ClassBScoreAggregator.Key> placementRows = exported.armKey();
            for (int i = 0; i < placementRows.size(); i += 2) {
                ClassBScoreAggregator.Key first = placementRows.get(i);
                orderedStrata.get(first.workflow()).add(strata.get(first.caseId()));
            }
            Path templates = repo.resolve(RESOURCE_DIR);
            for (ClassBCaseManifest.Workflow workflow : ClassBCaseManifest.Workflow.values()) {
                Path packet = packetDirectory.resolve(workflow + JSONL);
                code = CODE_SCAN;
                Path scanDirectory = Files.createDirectory(work.resolve("scan-" + workflow));
                Files.copy(packet, scanDirectory.resolve(workflow + JSONL));
                String scan = SCAN_OK;
                try {
                    scanner.scan(scanDirectory, FORBIDDEN_TOKENS);
                } catch (PacketMetadataScan.MetadataLeak failure) {
                    scan = Integer.toString(failure.problems().size());
                    error(out, CODE_SCAN, failure);
                }
                code = CODE_RENDER;
                List<String> lines = Files.readAllLines(packet);
                byte[] packetBytes = Files.readAllBytes(packet);
                int largest = lines.stream().mapToInt(s -> s.getBytes(StandardCharsets.UTF_8).length)
                        .max().orElse(0);
                int stratumInOwnLine = 0;
                for (int i = 0; i < lines.size(); i++)
                    if (lines.get(i).contains(orderedStrata.get(workflow).get(i))) stratumInOwnLine++;
                byte[] p = ScorerPromptRender.renderBytes(templatesSource.read(
                        templates.resolve(TEMPLATE + P + TXT)), packetBytes);
                byte[] s = ScorerPromptRender.renderBytes(templatesSource.read(
                        templates.resolve(TEMPLATE + S + TXT)), packetBytes);
                int unresolved = indicator(p, MARKER_A, MARKER_B) + indicator(s, MARKER_A, MARKER_B);
                int hidden = hidden(p) + hidden(s);
                line(out, workflow + "|packetLines=" + lines.size() + "|items=" + lines.size() * 2
                        + "|scan=" + scan + "|unresolvedPrompts=" + unresolved
                        + "|hiddenFieldPrompts=" + hidden + "|stratumInOwnLine=" + stratumInOwnLine
                        + "|promptPBytes=" + p.length + "|promptSBytes=" + s.length
                        + "|largestLineBytes=" + largest);
            }
        } catch (Throwable failure) {
            if (out != null) error(out, code, failure);
        } finally {
            boolean deleted = false;
            if (!created) {
                try { deleted = work == null || !Files.exists(work, LinkOption.NOFOLLOW_LINKS); }
                catch (Throwable failure) { if (out != null) error(out, CODE_DELETE, failure); }
            }
            if (created) {
                try {
                    try (Stream<Path> paths = Files.walk(work)) {
                        for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
                    }
                    deleted = !Files.exists(work, LinkOption.NOFOLLOW_LINKS);
                } catch (Throwable failure) {
                    if (out != null) error(out, CODE_DELETE, failure);
                }
            }
            if (out != null) line(out, "tempDeleted=" + deleted);
        }
    }

    static int hidden(byte[] prompt) {
        return HIDDEN_KEY.matcher(new String(prompt, StandardCharsets.UTF_8)).find() ? 1 : 0;
    }

    private static int indicator(byte[] prompt, String first, String second) {
        String text = new String(prompt, StandardCharsets.UTF_8);
        return text.contains(first) || text.contains(second) ? 1 : 0;
    }

    private static void line(PrintStream out, String values) { out.println(PREFIX + values); }
    private static void error(PrintStream out, String code, Throwable failure) {
        line(out, "ERROR|" + code + "|" + failure.getClass().getSimpleName());
    }
}
