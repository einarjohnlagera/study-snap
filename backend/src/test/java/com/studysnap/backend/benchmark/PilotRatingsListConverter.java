package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns the owner's filled copy of {@code ratings-list-template.txt} into the strict owner timing sheet
 * ({@code ratings.json}), with no hand editing (ENG-49c). Label-free and volume-free: it reads ONLY the filled
 * list and {@code ratings-template.json}, and writes ONLY {@code out}.
 *
 * <p>The list must hold exactly the template's rows in the template's order: the three usage lines, one line per
 * full review, one per flagged-only review, one per rationale rating. A line is the template's own label, a
 * colon, and the value; the bracketed hint of a label ({@code (two decimal places)}, {@code (yes/no)}) may be
 * left out. Values are trimmed of surrounding spaces only. Minutes are plain digits with an optional dot
 * decimal, greater than 0; a rating is exactly {@code yes} or {@code no}; the unit is never blank; the two usage
 * readings are blank (written as null) or a plain number.
 *
 * <p>Honest limits: every refusal is fixed text naming at most a line number, never a value, and carries no
 * cause. Two decimal places are asked for but not enforced ({@code 5} and {@code 5.125} are accepted). The
 * written file is re-read, compared with what was meant, and loaded by the sheet loader before the success
 * line; if any of that fails the file is deleted. It does not know the packet sizes or item ids of the pilot:
 * the evaluation's own summary checks the sheet against those.
 */
final class PilotRatingsListConverter {
    static final String PREFIX = "llm.benchmark.pilotratings.";
    /** Refusals: a fixed message plus at most a line number. Never a cause, never a value. */
    static final class InvalidRatingsList extends RuntimeException {
        InvalidRatingsList(String message) { super(message); }
    }

    private static final String P_LIST = "list";
    private static final String P_TEMPLATE = "template";
    private static final String P_OUT = "out";
    private static final String F_USAGE = "usageMeter";
    private static final String F_FULL = "fullReviews";
    private static final String F_FLAGGED = "flaggedOnlyReviews";
    private static final String F_RATINGS = "rationaleRatings";
    private static final String F_BEFORE = "before";
    private static final String F_AFTER = "after";
    private static final String F_UNIT = "unit";
    private static final String F_PACKET_ID = "packetId";
    private static final String F_QUESTIONS = "questions";
    private static final String F_FLAGGED_QUESTIONS = "flaggedQuestions";
    private static final String F_MINUTES = "minutes";
    private static final String F_ITEM_ID = "itemId";
    private static final String F_SCORER_ROLE = "scorerRole";
    private static final String F_ADEQUATE = "adequate";
    private static final String MINUTES_HINT = " (two decimal places)";
    private static final String RATING_HINT = " (yes/no)";
    private static final String PRIVATE_FILE = "rw-------";
    private static final Pattern PLAIN_POSITIVE = Pattern.compile("[0-9]+(\\.[0-9]+)?");
    private static final Pattern PLAIN_NUMBER = Pattern.compile("-?[0-9]+(\\.[0-9]+)?");
    private static final Pattern PLAIN_ID = Pattern.compile("[^\\s:]+");

    private static final String UNEXPECTED = "Pilot ratings convert failed unexpectedly";
    private static final String MISSING_PROPERTY = "Missing pilot ratings property: ";
    private static final String NOT_ABSOLUTE = "Pilot ratings path must be absolute and normalized: ";
    private static final String NO_REPOSITORY = "Cannot locate the repository";
    private static final String OUT_REPOSITORY = "Output file must be outside the repository";
    private static final String OUT_EXISTS = "Output file must not exist";
    private static final String OUT_PARENT = "Output file's parent must be an existing directory";
    private static final String OUT_INPUT = "Output file must not be one of the inputs";
    private static final String TEMPLATE_UNREADABLE = "Cannot read the ratings template";
    private static final String TEMPLATE_INVALID = "Ratings template invalid";
    private static final String LIST_UNREADABLE = "Cannot read the ratings list";
    private static final String LIST_ENCODING = "Ratings list is not valid UTF-8";
    private static final String LIST_LENGTH = "Ratings list does not have the template's number of lines";
    private static final String LINE_LABEL = "Ratings list line does not match the template's row: line ";
    private static final String LINE_BLANK = "Ratings list value is blank: line ";
    private static final String LINE_MINUTES = "Ratings list minutes must be a number greater than 0 written with digits "
            + "and a dot: line ";
    private static final String LINE_RATING = "Ratings list rating must be exactly yes or no: line ";
    private static final String LINE_USAGE = "Ratings list usage reading must be blank or a number: line ";
    private static final String WRITE_FAILED = "Cannot write the ratings sheet";
    private static final String SELF_CHECK = "Converted sheet failed its self-check";

    private enum Kind { UNIT, USAGE_BEFORE, USAGE_AFTER, MINUTES, RATING }
    /** One expected line: its label with and without the bracketed hint, and the template node its value fills. */
    private record Expected(Kind kind, String label, String bare, ObjectNode target) {}
    private record Converted(byte[] content, ObjectNode sheet, int full, int flagged, int ratings) {}

    private PilotRatingsListConverter() {}

    /** Properties WITHOUT the prefix. Prints exactly one line on success; every failure is an InvalidRatingsList. */
    static void run(Map<String, String> properties, PrintStream out) {
        String line;
        try {
            line = convert(properties);
        } catch (InvalidRatingsList refusal) {
            throw refusal;
        } catch (Exception failure) {
            throw new InvalidRatingsList(UNEXPECTED);
        }
        out.println(line);
    }

    static Map<String, String> systemProperties() {
        Map<String, String> values = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> values.put(name.substring(PREFIX.length()), System.getProperty(name)));
        return Map.copyOf(values);
    }

    private static String convert(Map<String, String> properties) throws IOException {
        Path list = path(properties, P_LIST);
        Path template = path(properties, P_TEMPLATE);
        Path output = path(properties, P_OUT);
        checkOutput(output, list, template);

        ObjectNode sheet = template(read(template, TEMPLATE_UNREADABLE));
        List<Expected> expected = expected(sheet);
        fill(expected, lines(read(list, LIST_UNREADABLE)));
        byte[] content = (IntegritySupport.JSON.writer().with(JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN)
                .withDefaultPrettyPrinter().writeValueAsString(sheet) + "\n").getBytes(StandardCharsets.UTF_8);
        Converted converted = new Converted(content, sheet, sheet.path(F_FULL).size(), sheet.path(F_FLAGGED).size(),
                sheet.path(F_RATINGS).size());

        write(output, converted.content());
        String digest;
        try {
            digest = selfCheck(output, converted);
        } catch (RuntimeException | IOException exception) {
            deleteQuietly(output);
            throw refusal(SELF_CHECK);
        }
        return "pilot ratings convert PASS: full " + converted.full() + " flagged " + converted.flagged() + " ratings "
                + converted.ratings() + " sha256 " + digest;
    }

    // ---------------------------------------------------------------- the template

    /** The unfilled sheet exactly as the review renderer writes it; anything else is refused. */
    private static ObjectNode template(byte[] content) {
        try {
            JsonNode root = IntegritySupport.JSON.readTree(content);
            IntegritySupport.fields(root, Set.of(F_USAGE, F_FULL, F_FLAGGED, F_RATINGS));
            JsonNode meter = root.path(F_USAGE);
            IntegritySupport.fields(meter, Set.of(F_BEFORE, F_AFTER, F_UNIT));
            if (!meter.path(F_BEFORE).isNull() || !meter.path(F_AFTER).isNull() || !meter.path(F_UNIT).isTextual()
                    || !meter.path(F_UNIT).asText().isEmpty() || !root.path(F_FULL).isArray()
                    || !root.path(F_FLAGGED).isArray() || !root.path(F_RATINGS).isArray())
                throw refusal(TEMPLATE_INVALID);
            Set<String> seen = new HashSet<>();
            for (JsonNode row : root.path(F_FULL)) review(row, F_QUESTIONS, seen, "full ");
            for (JsonNode row : root.path(F_FLAGGED)) review(row, F_FLAGGED_QUESTIONS, seen, "flagged ");
            for (JsonNode row : root.path(F_RATINGS)) {
                IntegritySupport.fields(row, Set.of(F_ITEM_ID, F_SCORER_ROLE, F_ADEQUATE));
                String role = row.path(F_SCORER_ROLE).asText();
                if (!id(row.path(F_ITEM_ID)) || !row.path(F_SCORER_ROLE).isTextual() || !Set.of("P", "S").contains(role)
                        || !row.path(F_ADEQUATE).isNull() || !seen.add("rating " + role + " " + row.path(F_ITEM_ID).asText()))
                    throw refusal(TEMPLATE_INVALID);
            }
            return (ObjectNode) root;
        } catch (InvalidRatingsList refusal) {
            throw refusal;
        } catch (IOException | RuntimeException exception) {
            throw refusal(TEMPLATE_INVALID);
        }
    }
    private static void review(JsonNode row, String count, Set<String> seen, String group) throws IOException {
        IntegritySupport.fields(row, Set.of(F_PACKET_ID, count, F_MINUTES));
        if (!id(row.path(F_PACKET_ID)) || !row.path(count).isInt() || row.path(count).asInt() <= 0
                || !row.path(F_MINUTES).isNull() || !seen.add(group + row.path(F_PACKET_ID).asText()))
            throw refusal(TEMPLATE_INVALID);
    }
    /** An id that cannot break the one-line-per-row form: text with no space and no colon. */
    private static boolean id(JsonNode node) {
        return node.isTextual() && PLAIN_ID.matcher(node.asText()).matches();
    }

    /** The lines the list must hold, in order: exactly the lines of the renderer's own list for this template. */
    private static List<Expected> expected(ObjectNode sheet) {
        List<Expected> rows = new ArrayList<>();
        ObjectNode meter = (ObjectNode) sheet.path(F_USAGE);
        rows.add(new Expected(Kind.UNIT, "usage-meter-unit", "usage-meter-unit", meter));
        rows.add(new Expected(Kind.USAGE_BEFORE, "usage-before", "usage-before", meter));
        rows.add(new Expected(Kind.USAGE_AFTER, "usage-after", "usage-after", meter));
        for (JsonNode row : sheet.path(F_FULL)) rows.add(minutes("full-review ", row));
        for (JsonNode row : sheet.path(F_FLAGGED)) rows.add(minutes("flagged-review ", row));
        for (JsonNode row : sheet.path(F_RATINGS)) {
            String bare = "rating " + row.path(F_ITEM_ID).asText() + " " + row.path(F_SCORER_ROLE).asText() + " adequate";
            rows.add(new Expected(Kind.RATING, bare + RATING_HINT, bare, (ObjectNode) row));
        }
        return rows;
    }
    private static Expected minutes(String prefix, JsonNode row) {
        String bare = prefix + row.path(F_PACKET_ID).asText() + " minutes";
        return new Expected(Kind.MINUTES, bare + MINUTES_HINT, bare, (ObjectNode) row);
    }

    // ---------------------------------------------------------------- the filled list

    private static List<String> lines(byte[] content) {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException exception) { throw refusal(LIST_ENCODING); }
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        // One final line break ends the last line; anything more is an extra (blank) line and is refused below.
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);
        lines.replaceAll(line -> line.endsWith("\r") ? line.substring(0, line.length() - 1) : line);
        return lines;
    }

    private static void fill(List<Expected> expected, List<String> lines) {
        if (lines.size() != expected.size()) throw refusal(LIST_LENGTH);
        for (int n = 0; n < expected.size(); n++) {
            Expected row = expected.get(n);
            String line = lines.get(n);
            int number = n + 1;
            String value;
            if (line.startsWith(row.label() + ":")) value = line.substring(row.label().length() + 1);
            else if (line.startsWith(row.bare() + ":")) value = line.substring(row.bare().length() + 1);
            else throw refusal(LINE_LABEL + number);
            value = trimSpaces(value);
            switch (row.kind()) {
                case UNIT -> {
                    if (value.isBlank()) throw refusal(LINE_BLANK + number);
                    row.target().put(F_UNIT, value);
                }
                case USAGE_BEFORE -> usage(row.target(), F_BEFORE, value, number);
                case USAGE_AFTER -> usage(row.target(), F_AFTER, value, number);
                case MINUTES -> {
                    if (value.isEmpty()) throw refusal(LINE_BLANK + number);
                    if (!PLAIN_POSITIVE.matcher(value).matches()) throw refusal(LINE_MINUTES + number);
                    BigDecimal minutes = new BigDecimal(value);
                    if (minutes.signum() <= 0 || !Double.isFinite(minutes.doubleValue()) || minutes.doubleValue() <= 0)
                        throw refusal(LINE_MINUTES + number);
                    row.target().put(F_MINUTES, minutes);
                }
                case RATING -> {
                    if (value.isEmpty()) throw refusal(LINE_BLANK + number);
                    if (!value.equals("yes") && !value.equals("no")) throw refusal(LINE_RATING + number);
                    row.target().put(F_ADEQUATE, value.equals("yes"));
                }
            }
        }
    }
    private static void usage(ObjectNode meter, String field, String value, int number) {
        if (value.isEmpty()) { meter.putNull(field); return; }
        if (!PLAIN_NUMBER.matcher(value).matches()) throw refusal(LINE_USAGE + number);
        BigDecimal reading = new BigDecimal(value);
        if (!Double.isFinite(reading.doubleValue())) throw refusal(LINE_USAGE + number);
        meter.put(field, reading);
    }
    /** Surrounding spaces only: a tab or any other character stays and is judged as part of the value. */
    private static String trimSpaces(String value) {
        int from = 0, to = value.length();
        while (from < to && value.charAt(from) == ' ') from++;
        while (to > from && value.charAt(to - 1) == ' ') to--;
        return value.substring(from, to);
    }

    // ---------------------------------------------------------------- output and self-check

    /**
     * The written file must be the bytes meant, hold the values meant, and be accepted by the sheet loader with
     * the same ratings in the same order. Returns the digest of the file as it is on disk.
     */
    private static String selfCheck(Path output, Converted converted) throws IOException {
        byte[] written = Files.readAllBytes(output);
        if (!java.util.Arrays.equals(written, converted.content())) throw refusal(SELF_CHECK);
        JsonNode reread = IntegritySupport.JSON.readTree(written);
        ObjectNode meant = converted.sheet();
        if (!sameNumbers(reread, meant)) throw refusal(SELF_CHECK);
        OwnerTimingSheet loaded = OwnerTimingSheet.load(output);
        List<OwnerTimingSheet.RationaleRating> ratings = new ArrayList<>();
        for (JsonNode row : meant.path(F_RATINGS))
            ratings.add(new OwnerTimingSheet.RationaleRating(row.path(F_ITEM_ID).asText(), row.path(F_SCORER_ROLE).asText(),
                    row.path(F_ADEQUATE).booleanValue()));
        if (!loaded.rationaleRatings().equals(ratings)
                || !loaded.usageMeter().unit().equals(meant.path(F_USAGE).path(F_UNIT).asText())
                || !sameReading(loaded.usageMeter().before(), meant.path(F_USAGE).path(F_BEFORE))
                || !sameReading(loaded.usageMeter().after(), meant.path(F_USAGE).path(F_AFTER)))
            throw refusal(SELF_CHECK);
        return FreezeRecord.sha256(written);
    }
    private static boolean sameReading(Double loaded, JsonNode meant) {
        return meant.isNull() ? loaded == null : loaded != null && loaded == meant.decimalValue().doubleValue();
    }
    /** Structural equality, with numbers compared by value (a re-read decimal is not the node that was written). */
    private static boolean sameNumbers(JsonNode one, JsonNode two) {
        if (one.isNumber() || two.isNumber())
            return one.isNumber() && two.isNumber() && one.decimalValue().compareTo(two.decimalValue()) == 0;
        if (one.isObject() && two.isObject()) {
            List<String> names = new ArrayList<>(), others = new ArrayList<>();
            one.fieldNames().forEachRemaining(names::add);
            two.fieldNames().forEachRemaining(others::add);
            if (!names.equals(others)) return false;
            for (String name : names) if (!sameNumbers(one.get(name), two.get(name))) return false;
            return true;
        }
        if (one.isArray() && two.isArray()) {
            if (one.size() != two.size()) return false;
            for (int n = 0; n < one.size(); n++) if (!sameNumbers(one.get(n), two.get(n))) return false;
            return true;
        }
        return one.equals(two);
    }

    private static void checkOutput(Path output, Path list, Path template) {
        if (output.equals(list) || output.equals(template)) throw refusal(OUT_INPUT);
        Path repository;
        try { repository = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()); }
        catch (RuntimeException exception) { throw refusal(NO_REPOSITORY); }
        if (output.startsWith(repository)) throw refusal(OUT_REPOSITORY);
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) throw refusal(OUT_EXISTS);
        Path parent = output.getParent();
        if (parent == null || !Files.isDirectory(parent)) throw refusal(OUT_PARENT);
        try {
            if (parent.toRealPath().resolve(output.getFileName()).startsWith(repository.toRealPath()))
                throw refusal(OUT_REPOSITORY);
        } catch (IOException exception) { throw refusal(OUT_PARENT); }
    }
    private static void write(Path output, byte[] content) {
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) throw refusal(OUT_EXISTS);
        boolean created = false;
        try (SeekableByteChannel channel = Files.newByteChannel(output,
                Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(PRIVATE_FILE)))) {
            created = true;
            ByteBuffer buffer = ByteBuffer.wrap(content);
            while (buffer.hasRemaining()) channel.write(buffer);
            Files.setPosixFilePermissions(output, PosixFilePermissions.fromString(PRIVATE_FILE));
        } catch (IOException | RuntimeException exception) {
            if (created) deleteQuietly(output);
            throw refusal(WRITE_FAILED);
        }
    }
    private static void deleteQuietly(Path file) {
        try { Files.deleteIfExists(file); }
        catch (IOException exception) { /* best effort; the refusal is reported either way */ }
    }

    // ---------------------------------------------------------------- properties and paths

    private static byte[] read(Path file, String refusal) {
        try {
            if (!Files.isRegularFile(file)) throw refusal(refusal);
            return Files.readAllBytes(file);
        } catch (IOException exception) {
            throw refusal(refusal);
        }
    }
    private static Path path(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null || value.isBlank()) throw refusal(MISSING_PROPERTY + name);
        Path result;
        try { result = Path.of(value); }
        catch (InvalidPathException exception) { throw refusal(NOT_ABSOLUTE + name); }
        if (!result.isAbsolute() || !result.equals(result.normalize()) || result.getFileName() == null)
            throw refusal(NOT_ABSOLUTE + name);
        return result;
    }
    private static InvalidRatingsList refusal(String message) { return new InvalidRatingsList(message); }
}
