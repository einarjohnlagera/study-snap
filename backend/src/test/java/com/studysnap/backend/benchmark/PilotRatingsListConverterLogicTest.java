package com.studysnap.backend.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ENG-49c: the owner's filled ratings list becomes the strict ratings sheet with no hand editing. Synthetic ids
 * only. The converter reads nothing but the list and the unfilled template, so no pilot run is involved here.
 */
class PilotRatingsListConverterLogicTest {
    @TempDir Path temp;

    /** What the review renderer writes: two full reviews, one flagged-only review, four rationale ratings. */
    private static final String TEMPLATE = """
            {"usageMeter":{"before":null,"after":null,"unit":""},
             "fullReviews":[{"packetId":"pilot-01","questions":7,"minutes":null},{"packetId":"pilot-04","questions":24,"minutes":null}],
             "flaggedOnlyReviews":[{"packetId":"pilot-06","flaggedQuestions":5,"minutes":null}],
             "rationaleRatings":[{"itemId":"pilot-00001","scorerRole":"P","adequate":null},
                                 {"itemId":"pilot-00002","scorerRole":"S","adequate":null},
                                 {"itemId":"pilot-00001","scorerRole":"S","adequate":null},
                                 {"itemId":"pilot-00003","scorerRole":"P","adequate":null}]}
            """;
    private static final List<String> LABELS = List.of("usage-meter-unit", "usage-before", "usage-after",
            "full-review pilot-01 minutes (two decimal places)", "full-review pilot-04 minutes (two decimal places)",
            "flagged-review pilot-06 minutes (two decimal places)", "rating pilot-00001 P adequate (yes/no)",
            "rating pilot-00002 S adequate (yes/no)", "rating pilot-00001 S adequate (yes/no)",
            "rating pilot-00003 P adequate (yes/no)");
    private static final List<String> GOOD = List.of("USD", "10.5", "12.25", "2.50", "4.25", "6.75", "yes", "no", "no", "yes");
    private static final String SENTINEL = "SENTINEL-9";

    private Path write(String name, String text) throws Exception {
        Path file = temp.resolve(name);
        Files.writeString(file, text);
        return file;
    }
    private static String list(List<String> labels, List<String> values) {
        StringBuilder text = new StringBuilder();
        for (int n = 0; n < labels.size(); n++) text.append(labels.get(n)).append(": ").append(values.get(n)).append('\n');
        return text.toString();
    }
    private Map<String, String> props(Path list, Path template, Path out) {
        return Map.of("list", list.toString(), "template", template.toString(), "out", out.toString());
    }
    private Map<String, String> good(String listText, String name) throws Exception {
        Path template = temp.resolve("template.json");
        if (!Files.exists(template)) Files.writeString(template, TEMPLATE);
        return props(write("list-" + name + ".txt", listText), template, temp.resolve("out-" + name + ".json"));
    }
    private static String convert(Map<String, String> properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PilotRatingsListConverter.run(properties, new PrintStream(bytes, true, StandardCharsets.UTF_8));
        return bytes.toString(StandardCharsets.UTF_8);
    }
    private record Refused(String message, String stdout, String trace, Throwable cause) {}
    private static Refused refuse(Map<String, String> properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Throwable thrown = catchThrowable(() -> PilotRatingsListConverter.run(properties,
                new PrintStream(bytes, true, StandardCharsets.UTF_8)));
        assertThat(thrown).isInstanceOf(PilotRatingsListConverter.InvalidRatingsList.class);
        StringWriter trace = new StringWriter();
        thrown.printStackTrace(new PrintWriter(trace));
        return new Refused(thrown.getMessage(), bytes.toString(StandardCharsets.UTF_8), trace.toString(), thrown.getCause());
    }
    private static List<String> with(int index, String value) {
        List<String> values = new ArrayList<>(GOOD);
        values.set(index, value);
        return values;
    }

    // ---------------------------------------------------------------- acceptance

    @Test void everyValueLandsOnItsOwnRowAndTheSheetLoads() throws Exception {
        Map<String, String> properties = good(list(LABELS, GOOD), "ok");
        String stdout = convert(properties);
        Path out = Path.of(properties.get("out"));
        byte[] written = Files.readAllBytes(out);
        assertThat(stdout).isEqualTo("pilot ratings convert PASS: full 2 flagged 1 ratings 4 sha256 "
                + FreezeRecord.sha256(written) + "\n");
        JsonNode sheet = IntegritySupport.JSON.readTree(written);
        assertThat(sheet.path("usageMeter").path("unit").asText()).isEqualTo("USD");
        assertThat(sheet.path("usageMeter").path("before").decimalValue()).isEqualByComparingTo("10.5");
        assertThat(sheet.path("usageMeter").path("after").decimalValue()).isEqualByComparingTo("12.25");
        assertThat(sheet.path("fullReviews").get(0).path("packetId").asText()).isEqualTo("pilot-01");
        assertThat(sheet.path("fullReviews").get(0).path("minutes").decimalValue()).isEqualByComparingTo("2.50");
        assertThat(sheet.path("fullReviews").get(1).path("minutes").decimalValue()).isEqualByComparingTo("4.25");
        assertThat(sheet.path("fullReviews").get(1).path("questions").asInt()).isEqualTo(24);
        assertThat(sheet.path("flaggedOnlyReviews").get(0).path("minutes").decimalValue()).isEqualByComparingTo("6.75");
        assertThat(sheet.path("flaggedOnlyReviews").get(0).path("flaggedQuestions").asInt()).isEqualTo(5);
        List<String> rows = new ArrayList<>();
        for (JsonNode row : sheet.path("rationaleRatings"))
            rows.add(row.path("itemId").asText() + " " + row.path("scorerRole").asText() + " " + row.path("adequate").asBoolean());
        assertThat(rows).containsExactly("pilot-00001 P true", "pilot-00002 S false", "pilot-00001 S false", "pilot-00003 P true");
        OwnerTimingSheet loaded = OwnerTimingSheet.load(out);
        assertThat(loaded.usageMeter().unit()).isEqualTo("USD");
        assertThat(loaded.rationaleRatings()).extracting(OwnerTimingSheet.RationaleRating::adequate)
                .containsExactly(true, false, false, true);
        assertThat(Files.getPosixFilePermissions(out)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
    }

    /** Two decimals are typed in the list; the file holds the same number (2.50 is written 2.5), never rounded. */
    @Test void theThreeExamplesInTheInstructionsAreWrittenWithoutRounding() throws Exception {
        Map<String, String> properties = good(list(LABELS, with(5, "6.75")), "examples");
        convert(properties);
        String text = Files.readString(Path.of(properties.get("out")));
        assertThat(text).contains("\"minutes\" : 2.5", "\"minutes\" : 4.25", "\"minutes\" : 6.75");
        Map<String, String> odd = good(list(LABELS, with(3, "2.125")), "odd");
        convert(odd);
        assertThat(Files.readString(Path.of(odd.get("out")))).contains("\"minutes\" : 2.125");
        Map<String, String> whole = good(list(LABELS, with(3, "5")), "whole");
        convert(whole);
        assertThat(Files.readString(Path.of(whole.get("out")))).contains("\"minutes\" : 5");
    }

    @Test void theBareLabelsTheCarriageReturnsAndSurroundingSpacesAreAccepted() throws Exception {
        List<String> bare = new ArrayList<>();
        for (String label : LABELS) bare.add(label.replaceAll(" \\([^)]*\\)$", ""));
        String text = list(bare, GOOD).replace(": USD", ":   USD  ").replace(": 2.50", ":2.50 ").replace("\n", "\r\n");
        Map<String, String> properties = good(text, "bare");
        assertThat(convert(properties)).startsWith("pilot ratings convert PASS: full 2 flagged 1 ratings 4 ");
        assertThat(OwnerTimingSheet.load(Path.of(properties.get("out"))).usageMeter().unit()).isEqualTo("USD");
    }

    @Test void blankUsageReadingsAreNullAndNumbersMayBeNegativeOrDecimalsButNotText() throws Exception {
        Map<String, String> blank = good(list(LABELS, with(1, "")).replaceFirst("usage-after: 12.25", "usage-after:"), "blank");
        convert(blank);
        JsonNode sheet = IntegritySupport.JSON.readTree(Files.readAllBytes(Path.of(blank.get("out"))));
        assertThat(sheet.path("usageMeter").path("before").isNull()).isTrue();
        assertThat(sheet.path("usageMeter").path("after").isNull()).isTrue();
        assertThat(OwnerTimingSheet.load(Path.of(blank.get("out"))).usageMeter().before()).isNull();
        int n = 0;
        for (String bad : List.of("ten", "1,5", "NaN", "Infinity", "1e3", "$5", "5 USD", "--1"))
            for (int line : List.of(1, 2)) {
                Map<String, String> properties = good(list(LABELS, with(line, bad)), "usage-" + n++);
                Refused refused = refuse(properties);
                assertThat(refused.message()).as(bad).startsWith("Ratings list usage reading must be blank or a number: line ")
                        .endsWith(String.valueOf(line + 1));
                assertThat(Path.of(properties.get("out"))).doesNotExist();
            }
    }

    // ---------------------------------------------------------------- refusals of the list's content

    @Test void minutesAreRefusedUnlessPlainPositiveNumbersWithADot() throws Exception {
        int n = 0;
        List<String> bad = List.of("", "0", "0.00", "-1", "-2.5", "2,50", "2:30", "4:15", "NaN", "Infinity", "1e2", "5 min",
                "five", "2.", ".5", "+3", "2..5", SENTINEL);
        for (String value : bad)
            for (int line : List.of(3, 4, 5)) {
                Map<String, String> properties = good(list(LABELS, with(line, value)), "minutes-" + n++);
                Refused refused = refuse(properties);
                assertThat(refused.message()).as("[" + value + "] on line " + (line + 1))
                        .matches("Ratings list (value is blank|minutes must be a number greater than 0 written with digits and a dot): line "
                                + (line + 1));
                assertThat(refused.message() + refused.stdout() + refused.trace()).doesNotContain(SENTINEL);
                assertThat(refused.cause()).isNull();
                assertThat(Path.of(properties.get("out"))).doesNotExist();
            }
    }

    @Test void aRatingIsRefusedUnlessExactlyYesOrNoInLowercase() throws Exception {
        int n = 0;
        for (String value : List.of("", "Yes", "NO", "true", "false", "y", "n", "1", "0", "yes.", "maybe", " ", SENTINEL))
            for (int line : List.of(6, 7, 8, 9)) {
                Map<String, String> properties = good(list(LABELS, with(line, value)), "rating-" + n++);
                Refused refused = refuse(properties);
                assertThat(refused.message()).as("[" + value + "]")
                        .matches("Ratings list (value is blank|rating must be exactly yes or no): line " + (line + 1));
                assertThat(refused.message() + refused.stdout() + refused.trace()).doesNotContain(SENTINEL);
                assertThat(Path.of(properties.get("out"))).doesNotExist();
            }
    }

    @Test void aBlankUnitIsRefused() throws Exception {
        for (String value : List.of("", "   ")) {
            Map<String, String> properties = good(list(LABELS, with(0, value)), "unit-" + value.length());
            assertThat(refuse(properties).message()).isEqualTo("Ratings list value is blank: line 1");
            assertThat(Path.of(properties.get("out"))).doesNotExist();
        }
    }

    // ---------------------------------------------------------------- refusals of the list's shape

    @Test void anExtraMissingDuplicatedReorderedOrUnknownLineIsRefused() throws Exception {
        String full = list(LABELS, GOOD);
        List<String> lines = new ArrayList<>(List.of(full.split("\n")));
        Map<String, String> cases = new java.util.LinkedHashMap<>();
        cases.put("extra line", full + "rating pilot-00009 P adequate (yes/no): yes\n");
        cases.put("extra blank line", full + "\n");
        cases.put("empty list", "");
        List<String> missing = new ArrayList<>(lines);
        missing.remove(9);
        cases.put("missing last", String.join("\n", missing) + "\n");
        missing = new ArrayList<>(lines);
        missing.remove(0);
        cases.put("missing first", String.join("\n", missing) + "\n");
        List<String> duplicated = new ArrayList<>(lines);
        duplicated.set(7, lines.get(6));
        cases.put("duplicated row", String.join("\n", duplicated) + "\n");
        for (int swap : new int[] {3, 6, 8}) {
            List<String> reordered = new ArrayList<>(lines);
            reordered.set(swap, lines.get(swap + 1));
            reordered.set(swap + 1, lines.get(swap));
            cases.put("reordered at " + swap, String.join("\n", reordered) + "\n");
        }
        cases.put("unknown packet", full.replace("full-review pilot-04", "full-review pilot-09"));
        cases.put("unknown item", full.replace("pilot-00003", "pilot-00004"));
        cases.put("wrong role", full.replace("rating pilot-00001 P adequate", "rating pilot-00001 X adequate"));
        cases.put("swapped role", full.replace("rating pilot-00003 P", "rating pilot-00003 S"));
        cases.put("label without colon", full.replace("usage-after: 12.25", "usage-after 12.25"));
        cases.put("full vs flagged label", full.replace("flagged-review pilot-06", "full-review pilot-06"));
        cases.put("label prefix only", full.replace("usage-before:", "usage:"));
        cases.put("not a list at all", "hello\n");
        int n = 0;
        for (var entry : cases.entrySet()) {
            Map<String, String> properties = good(entry.getValue(), "shape-" + n++);
            Refused refused = refuse(properties);
            assertThat(refused.message()).as(entry.getKey()).matches(
                    "Ratings list does not have the template's number of lines|"
                            + "Ratings list line does not match the template's row: line [0-9]+");
            assertThat(Path.of(properties.get("out"))).as(entry.getKey()).doesNotExist();
        }
    }

    @Test void aListThatIsNotValidUtf8IsRefused() throws Exception {
        Path template = write("template.json", TEMPLATE);
        byte[] bytes = list(LABELS, GOOD).replace("USD", "US\u0000D").getBytes(StandardCharsets.UTF_8);
        bytes[20] = (byte) 0xC3;
        bytes[21] = (byte) 0x28;
        Path list = temp.resolve("bad-utf8.txt");
        Files.write(list, bytes);
        Path out = temp.resolve("out-utf8.json");
        assertThat(refuse(props(list, template, out)).message()).isEqualTo("Ratings list is not valid UTF-8");
        assertThat(out).doesNotExist();
    }

    // ---------------------------------------------------------------- refusals of the template and paths

    @Test void aTemplateThatIsNotTheUnfilledRendererSheetIsRefused() throws Exception {
        Map<String, String> cases = new java.util.LinkedHashMap<>();
        cases.put("not json", "{");
        cases.put("minutes already filled", TEMPLATE.replace("\"questions\":7,\"minutes\":null", "\"questions\":7,\"minutes\":3.0"));
        cases.put("adequate already filled", TEMPLATE.replaceFirst("\"adequate\":null", "\"adequate\":true"));
        cases.put("unit already filled", TEMPLATE.replace("\"unit\":\"\"", "\"unit\":\"USD\""));
        cases.put("usage already filled", TEMPLATE.replace("\"before\":null", "\"before\":1"));
        cases.put("extra field", TEMPLATE.replace("\"unit\":\"\"}", "\"unit\":\"\",\"x\":1}"));
        cases.put("duplicate packet", TEMPLATE.replace("pilot-04", "pilot-01"));
        cases.put("duplicate rating", TEMPLATE.replace("\"itemId\":\"pilot-00003\"", "\"itemId\":\"pilot-00002\"")
                .replace("\"scorerRole\":\"P\",\"adequate\":null}]}", "\"scorerRole\":\"S\",\"adequate\":null}]}"));
        cases.put("role neither P nor S", TEMPLATE.replaceFirst("\"scorerRole\":\"P\"", "\"scorerRole\":\"Q\""));
        cases.put("item id with a space", TEMPLATE.replace("pilot-00002", "pilot 00002"));
        cases.put("item id with a colon", TEMPLATE.replace("pilot-00002", "pilot:00002"));
        cases.put("zero questions", TEMPLATE.replace("\"questions\":7", "\"questions\":0"));
        int n = 0;
        for (var entry : cases.entrySet()) {
            Path template = write("bad-template-" + n + ".json", entry.getValue());
            Path out = temp.resolve("out-template-" + n++ + ".json");
            assertThat(refuse(props(write("l" + n + ".txt", list(LABELS, GOOD)), template, out)).message())
                    .as(entry.getKey()).isEqualTo("Ratings template invalid");
            assertThat(out).as(entry.getKey()).doesNotExist();
        }
        Path out = temp.resolve("out-no-template.json");
        assertThat(refuse(props(write("l-none.txt", list(LABELS, GOOD)), temp.resolve("nowhere.json"), out)).message())
                .isEqualTo("Cannot read the ratings template");
        assertThat(refuse(props(temp.resolve("nowhere.txt"), write("t-ok.json", TEMPLATE), out)).message())
                .isEqualTo("Cannot read the ratings list");
    }

    @Test void missingRelativeUnnormalizedAndOverlappingPathsAreRefused() throws Exception {
        Path template = write("template.json", TEMPLATE);
        Path list = write("list.txt", list(LABELS, GOOD));
        Path out = temp.resolve("out-paths.json");
        for (String name : List.of("list", "template", "out")) {
            Map<String, String> properties = new HashMap<>(props(list, template, out));
            properties.remove(name);
            assertThat(refuse(properties).message()).isEqualTo("Missing pilot ratings property: " + name);
            properties.put(name, " ");
            assertThat(refuse(properties).message()).isEqualTo("Missing pilot ratings property: " + name);
        }
        for (String name : List.of("list", "template", "out")) {
            Map<String, String> properties = new HashMap<>(props(list, template, out));
            properties.put(name, "relative/path.txt");
            assertThat(refuse(properties).message()).isEqualTo("Pilot ratings path must be absolute and normalized: " + name);
            properties.put(name, temp + "/a/../b.txt");
            assertThat(refuse(properties).message()).isEqualTo("Pilot ratings path must be absolute and normalized: " + name);
        }
        assertThat(refuse(props(list, template, list)).message()).isEqualTo("Output file must not be one of the inputs");
        assertThat(refuse(props(list, template, template)).message()).isEqualTo("Output file must not be one of the inputs");
        assertThat(refuse(props(list, template, temp.resolve("no-such-dir/out.json"))).message())
                .isEqualTo("Output file's parent must be an existing directory");
        assertThat(out).doesNotExist();
    }

    @Test void anExistingOutputIsNeverOverwrittenAndAnOutputInsideTheRepositoryIsRefused() throws Exception {
        Map<String, String> properties = good(list(LABELS, GOOD), "twice");
        Path out = Path.of(properties.get("out"));
        convert(properties);
        byte[] first = Files.readAllBytes(out);
        assertThat(refuse(properties).message()).isEqualTo("Output file must not exist");
        assertThat(Files.readAllBytes(out)).isEqualTo(first);
        Path link = temp.resolve("link.json");
        Files.createSymbolicLink(link, temp.resolve("target-of-link.json"));
        Map<String, String> viaLink = new HashMap<>(properties);
        viaLink.put("out", link.toString());
        assertThat(refuse(viaLink).message()).isEqualTo("Output file must not exist");
        Path inRepository = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()).resolve("ratings-must-not-be-written.json");
        Map<String, String> inside = new HashMap<>(properties);
        inside.put("out", inRepository.toString());
        assertThat(refuse(inside).message()).isEqualTo("Output file must be outside the repository");
        assertThat(inRepository).doesNotExist();
    }

    @Test void aRefusalCarriesNoValueNoCauseAndWritesNothing() throws Exception {
        Map<String, String> properties = good(list(LABELS, with(4, SENTINEL)), "quiet");
        Refused refused = refuse(properties);
        assertThat(refused.stdout()).isEmpty();
        assertThat(refused.cause()).isNull();
        assertThat(refused.message() + refused.trace()).doesNotContain(SENTINEL);
        assertThat(Path.of(properties.get("out"))).doesNotExist();
    }

    // ---------------------------------------------------------------- the output is what the sheet loader accepts

    @Test void aSheetThatTheLoaderWouldRefuseIsNeverLeftOnDisk() throws Exception {
        // A value the converter accepts but the sheet loader does not: minutes so large they are not a finite double.
        String huge = "9".repeat(400);
        Map<String, String> properties = good(list(LABELS, with(3, huge)), "huge");
        Refused refused = refuse(properties);
        assertThat(refused.message()).matches("Ratings list minutes must be a number greater than 0 written with digits and a dot: line 4"
                + "|Converted sheet failed its self-check");
        assertThat(Path.of(properties.get("out"))).doesNotExist();
    }
}
