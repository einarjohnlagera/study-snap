package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.PrintStream;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Owner-run, key-free and label-free renderer of the owner's pilot review (ENG-49; preregistration
 * Addendum 5 Revision 4, section 9). From a sealed, ingested scoring run it writes, into a new folder
 * {@code out}: {@code full-pilot-0X.html} (six; every question with both scorers' rows, nothing marked as
 * flagged), {@code flagged-pilot-0X.html} (six; only the questions {@code needsHumanReview} selects),
 * {@code rationales.html} (one entry per rationale-sample row, the rated role's row only),
 * {@code ratings-template.json} (an unfilled owner timing sheet that the sheet loader refuses until the
 * owner fills it), {@code ratings-list-template.txt} (the same sheet as plain {@code key:} lines, row for row;
 * {@code PilotRatingsListConverter} turns a filled copy into the sheet) and {@code index.html} (the order to
 * work in).
 *
 * <p>Presentation (ENG-49b, ENG-49c): each question shows its own text first, then a collapsed copy of the
 * source notes, then a banner with both verdicts and whether they agree, then ONE comparison table (a line per
 * key point, a column per reviewer, and whether the two cells read the same), with every other field in one
 * collapsed table; the pages link only to their own headings ({@code href="#..."}), with no script and no
 * external resource. The help texts follow the FROZEN scorer templates (owner-approved 2026-12-15) and must be
 * re-checked if a template ever changes. The owner's verdict box, the plain verdict definitions, the
 * adequate rule and the stopwatch rules are Product UX's wording of 2026-12-15.
 *
 * <p>It reads only: the seal and its digest, the run record and its digest, {@code scores/P.jsonl},
 * {@code S.jsonl}, {@code H.jsonl}, {@code rationale-sample.jsonl}, the six packets, and the pinned bars
 * and mapping (each with its sidecar). Every one is held to the seal or the run record before it is used,
 * and re-hashed after loading and before anything is written. It writes only {@code out}, created mode 700
 * with files 600, after every page is built in memory, so a refusal leaves nothing behind.
 *
 * <p>Honest limits:
 * <ol>
 * <li>It is not the evaluation's {@code check}: it does not walk the run, validate the invocation log, the
 * prompts or the raw outputs, or re-derive the scores from them. A run whose sealed scores were derived
 * wrongly renders as sealed.</li>
 * <li>The sealed key's path is used only for overlap checks: lexically, and by real path resolved top-down
 * so that, once the run record names it, nothing below the sealed directory is stat-ed. Nothing under it is
 * opened or loaded, so the encrypted volume can stay unmounted. The seal and run record are read before the
 * run record names it; every input, including the run, is then refused if it overlaps it. The fence stop
 * itself is not observable by a test (a mutant removing it survives).</li>
 * <li>Every refusal and the unexpected-failure message are fixed text with at most a file name; no cause is
 * ever attached, so a parser or I/O message (which can quote content or a path) never reaches the console.</li>
 * <li>Scorer free text is rendered as written (escaped). A scorer that wrote a model name into a rationale
 * would show it; the evaluation's keyed leak scan, not this tool, covers that. The bars are loaded, but
 * only {@code ownerFullReviewSizes} is used.</li>
 * <li>A file swapped between the first hash and the load and swapped back before the re-hash would not be
 * detected.</li>
 * <li>Nothing stops a second render into another new folder; the output is deterministic.</li>
 * </ol>
 */
final class PilotReviewSheetOperator {
    static final String PREFIX = "llm.benchmark.pilotreview.";
    /** Refusals: a fixed message plus at most a file name. Never a cause, never parser text. */
    static final class InvalidPilotReview extends RuntimeException {
        InvalidPilotReview(String message) { super(message); }
    }

    private static final List<String> PACKET_IDS = List.of("pilot-01", "pilot-02", "pilot-03", "pilot-04",
            "pilot-05", "pilot-06");
    private static final List<String> ROLES = List.of("P", "S");
    private static final String JSONL = ".jsonl";
    private static final String RUN_RECORD = "scoring-run.json";
    private static final String SEAL = "scoring-seal.json";
    private static final String SCORES = "scores";
    private static final String P_SCORES = "scores/P.jsonl";
    private static final String S_SCORES = "scores/S.jsonl";
    private static final String H_SCORES = "scores/H.jsonl";
    private static final String SAMPLE = "rationale-sample.jsonl";
    private static final String TEMPLATE = "ratings-template.json";
    private static final String LIST = "ratings-list-template.txt";
    private static final String RATIONALES = "rationales.html";
    private static final String INDEX = "index.html";
    private static final String FULL_PREFIX = "full-";
    private static final String FLAGGED_PREFIX = "flagged-";
    private static final String HTML = ".html";
    private static final String PRIVATE_FILE = "rw-------";
    private static final String PRIVATE_DIRECTORY = "rwx------";

    private static final String P_RUN = "run";
    private static final String P_SEAL_SHA256 = "sealSha256";
    private static final String P_OUT = "out";
    private static final String F_SCHEMA = "schema";
    private static final String F_PATH = "path";
    private static final String F_SHA256 = "sha256";
    private static final String F_FILES = "files";
    private static final String F_PACKETS = "packets";
    private static final String F_BARS = "bars";
    private static final String F_MAPPING = "mapping";
    private static final String F_PACKET_SHA256 = "packetSha256";
    private static final String F_ITEM_ID = "itemId";
    private static final String F_SCORER_ROLE = "scorerRole";
    private static final String F_ROW = "row";
    private static final String F_MINUTES = "minutes";
    private static final String F_PACKET_ID = "packetId";
    private static final Set<String> SEAL_FIELDS = Set.of(F_SCHEMA, "runRecordSha256", "logSha256", F_FILES, F_PACKETS);
    private static final Set<String> FILE_FIELDS = Set.of(F_PATH, F_SHA256, "artifactClass");
    private static final Set<String> RUN_FIELDS = Set.of(F_SCHEMA, "report", F_BARS, F_MAPPING, "templates", F_PACKETS,
            "sealedKeyPath", F_PACKET_SHA256, "sealedSha256", "familiesSha256");
    private static final Set<String> PIN_FIELDS = Set.of(F_PATH, F_SHA256);
    private static final Set<String> SAMPLE_FIELDS = Set.of(F_ITEM_ID, F_SCORER_ROLE, F_ROW);
    /** Score-row fields never shown: identities and bookkeeping, not the scorer's judgement. */
    private static final Set<String> HIDDEN_FIELDS = Set.of("reviewerId", "invocationId", "schemaVersion", "id",
            F_SCORER_ROLE);

    /** Question fields with their own heading above; every other field is listed under its own name. */
    private static final Set<String> SHOWN_QUESTION_FIELDS = Set.of("questionFormat", "question", "choices",
            "keyedAnswer", "explanation");

    private static final String UNEXPECTED = "Pilot review render failed unexpectedly";
    private static final String MISSING_PROPERTY = "Missing pilot review property: ";
    private static final String NOT_ABSOLUTE = "Pilot review path must be absolute and normalized: ";
    private static final String BAD_DIGEST = "Pilot review digest must be 64 lowercase hex: " + P_SEAL_SHA256;
    private static final String NOT_SEALED = "Run is not sealed";
    private static final String SEAL_MISMATCH = "Seal does not match its detached digest";
    private static final String SEAL_DIFFERS = "Seal differs from the given seal digest";
    private static final String SEAL_INVALID = "Seal record invalid";
    private static final String RUN_RECORD_CHANGED = "Run record missing or changed";
    private static final String RUN_RECORD_INVALID = "Run record invalid";
    private static final String SEAL_UNBOUND = "Seal does not bind the run record";
    private static final String INPUT_SEALED = "Input must be separate from the sealed directory: ";
    private static final String NO_REPOSITORY = "Cannot locate the repository";
    private static final String OUT_OVERLAP = "Output folder must be separate from the ";
    private static final String OUT_EXISTS = "Output folder must not exist";
    private static final String OUT_PARENT = "Output folder's parent must be an existing directory";
    private static final String NO_INGEST = "Run was sealed before ingest: it holds no scores";
    private static final String NO_SAMPLE = "Run was sealed without a rationale sample";
    private static final String SEALED_CHANGED = "Sealed file missing or changed: ";
    private static final String PACKET_LIST = "Sealed packet list differs from the run record";
    private static final String PACKET_SET = "Packet folder must hold exactly the six pilot packets";
    private static final String PACKET_CHANGED = "Packet differs from the seal: ";
    private static final String PACKET_MALFORMED = "Packet malformed: ";
    private static final String PINNED_CHANGED = "Pinned input changed since start: ";
    private static final String BARS_UNLOADABLE = "Cannot load pilot bars";
    private static final String MAPPING_UNLOADABLE = "Cannot load evidence mapping";
    private static final String PACKETS_REFUSED = "Packets refused by the loader";
    private static final String SCORES_REFUSED = "Scores refused by the loader";
    private static final String SAMPLE_INVALID = "Rationale sample invalid";
    private static final String SAMPLE_DIFFERS = "Rationale sample differs from the scores";
    private static final String NO_FULL_PACKET = "No packet has a full-review size: ";
    private static final String INPUT_CHANGED = "Input changed while rendering: ";
    private static final String WRITE_FAILED = "Cannot write the review folder";

    private static final String NOT_GIVEN = "(not given)";
    private static final String NONE = "none";
    private static final String NOT_USED = "not used for this question";
    static final String HELP_NOTE = "Click ? beside a line to read what it means.";
    private static final String NOT_AVAILABLE = "not available";
    private static final String STYLE = "body{font-family:system-ui,sans-serif;margin:1.5rem auto;max-width:80rem;"
            + "padding:0 1rem;line-height:1.45}.text{white-space:pre-wrap}"
            + "section{border-top:2px solid #555;margin-top:1.5rem;padding-top:.5rem}"
            + ".reviewer{border:1px solid #bbb;padding:.5rem}table{border-collapse:collapse;width:100%}"
            + "th,td{border:1px solid #ddd;padding:.15rem .4rem;text-align:left;vertical-align:top}"
            + ".source{border-left:4px solid #999;padding-left:.5rem;margin:.5rem 0}"
            + ".banner{border-left:8px solid #2a7a4b;background:#f3f3f3;padding:.3rem .6rem;font-weight:bold}"
            + ".banner.differ{border-left-color:#c2410c}"
            + ".box{border:2px solid #555;background:#fafafa;padding:.3rem .8rem;margin:1rem 0}"
            + ".help{font-weight:normal;font-size:.85em;color:#555}.item{font-weight:normal;font-size:.75em;color:#555}"
            + ".jump a{display:inline-block;border:2px solid #bbb;padding:0 .45rem;margin:.1rem;color:inherit;"
            + "text-decoration:none}"
            + "ol[start=\"0\"]{list-style:none;padding-left:0}table.key th{width:45%}"
            + "table.compare th[scope=row]{width:22%}table.compare td.cmp{width:9%}"
            + "table.compare thead th,tr.sub th{background:#f3f3f3}tr.differs td.cmp{background:#fdf1e7}"
            + "caption{text-align:left;font-weight:bold}details{margin:.5rem 0}summary{cursor:pointer}"
            // The explanation of a line opens beside its name on every question; nothing is hidden by position.
            + "details.inline{display:inline-block;margin:0 0 0 .3rem;vertical-align:top}"
            + "details.inline summary{display:inline-block;border:1px solid #999;border-radius:50%;width:1.2em;"
            + "text-align:center;font-weight:normal;list-style:none}";

    private static final String F_BORDERLINE = "borderline";
    private static final String F_CRITICAL = "critical";
    private static final String F_CRITICAL_TYPE = "criticalType";
    private static final String F_DEFENSIBLE_IDS = "defensibleChoiceIds";
    private static final String F_RATIONALE = "rationale";
    private static final String F_RATIONALE_QUOTE = "rationaleQuote";
    private static final String F_ROOT_CAUSE = "rootCause";
    private static final String F_INPUT_SPAN_QUOTE = "inputSpanQuote";
    private static final String F_KEY_DEFENSIBLE = "keyDefensible";
    private static final String F_FACTUAL = "factuallyCorrect";
    private static final String F_GROUNDING = "grounding";
    private static final String F_AMBIGUITY = "ambiguityClass";
    private static final String F_CLARITY = "clarity";
    private static final String F_FAITHFULNESS = "faithfulness";
    private static final String F_GIVEAWAY = "seriousGiveaway";
    /** Null by schema for every format that is not choice-based (ClassAScoreSchemaV2 lines 87 and 206-207). */
    private static final Set<String> CHOICE_ONLY_FIELDS = Set.of(F_DEFENSIBLE_IDS, "distractorPlausibility",
            F_GIVEAWAY, "giveawayPattern");

    static final String SAME = "Same verdict";
    static final String DIFFERENT = "Different verdicts";
    static final String CANNOT_COMPARE = "Cannot compare";
    private static final String DEFINITIONS_TITLE = "What the verdicts mean";
    static final String PLAIN_LABEL = "Product UX wording, 2026-12-15";
    static final String EXACT_RULES_TITLE = "Exact rules the automated reviewers' verdicts follow";
    static final String CHOICES_LINE = "Choices are numbered from 0, the same way the reviewers refer to them.";
    static final String COMPARE_SAME = "same";
    static final String COMPARE_DIFFERS = "differs";
    static final String COMPARE_CANNOT = "cannot compare";
    static final String OTHER_CHECKS = "Other quality checks";

    // PRODUCT UX RULING 2026-12-15 (OD-20), exact text; owner-relayed. One paragraph per entry.
    static final List<String> VERDICT_BOX = List.of(
            "For each question, record your own verdict: CLEAN, QUALITY_FAIL, CRITICAL, or CANNOT-TELL. Judge the "
                    + "question and its supporting source material, not which automated reviewer you agree with. Use "
                    + "CANNOT-TELL when the available information is insufficient to make a defensible judgment.",
            "If a reviewer's answer is missing or invalid, that alone is not a reason to write CANNOT-TELL: judge the "
                    + "question yourself if you can.",
            "The reviewers' verdicts are shown to help you; the word is YOUR verdict. Write it in your own note: "
                    + "nothing reads it. Your time to write it counts as part of the review time.");

    // PRODUCT UX RULING 2026-12-15, exact text; owner-relayed. Verdict, then its plain-language meaning.
    static final Map<String, String> PLAIN_DEFINITIONS = plainDefinitions();
    private static Map<String, String> plainDefinitions() {
        Map<String, String> plain = new LinkedHashMap<>();
        plain.put("CLEAN", "No meaningful correctness, source-grounding, answer-key, or question-quality problem was "
                + "found.");
        plain.put("QUALITY_FAIL", "The question has a quality problem that should be corrected, but it does not meet "
                + "the defined critical-failure criteria. Examples may include unclear wording, poor grounding, "
                + "insufficient faithfulness, or an obvious answer giveaway.");
        plain.put("CRITICAL", "The question has a serious defect that undermines its validity, such as an incorrect "
                + "answer key, an indefensible keyed answer, multiple defensible answers, or a substantive "
                + "contradiction involving the source or explanation.");
        plain.put("CANNOT-TELL", "The available information does not support a reliable human judgment.");
        return Collections.unmodifiableMap(plain);
    }

    // PRODUCT UX RULING 2026-12-15 (OD-19), exact text; owner-relayed
    static final List<String> ADEQUATE_DEFINITION = List.of(
            "A rationale is adequate when it gives a clear, relevant explanation for the reviewer's verdict, "
                    + "accurately represents any question or source material it cites, and makes the connection "
                    + "between that evidence and the stated judgment understandable.",
            "Judge the explanation's quality separately from whether you agree with the final verdict. A rationale "
                    + "may be adequate even when its verdict is ultimately wrong.",
            "Mark it inadequate if the explanation is missing, generic, unsupported, internally contradictory, or "
                    + "misquotes or misrepresents relevant evidence.",
            "For a CLEAN verdict, quoted evidence is not mandatory if the reviewer reasonably explains why no "
                    + "material problem was identified.",
            "For a failure verdict, the explanation must identify a meaningful concern and connect it to the "
                    + "question or available source evidence.");
    /**
     * Not Product UX text. True of a sample the scoring operator's ingest selected (only rows whose verdict is not
     * CLEAN are candidates); this renderer does not re-check it.
     */
    static final String ADEQUATE_SCOPE = "Every entry on this page has a QUALITY_FAIL or CRITICAL verdict, so the rule "
            + "for failure verdicts applies.";

    // Stopwatch rules: Product UX ruling 2026-12-15, owner-relayed.
    static final String STOPWATCH_TITLE = "What the stopwatch covers";
    static final String STOPWATCH = "Start the stopwatch when the page is ready and you begin the first question. Stop "
            + "it after you record your verdict on the last question. The time includes reading, judging, scrolling, "
            + "checking the reviewers' explanations and writing your word. Pause the stopwatch for an interruption or "
            + "a break, and resume afterwards. The rationale entries are NOT timed.";
    static final String MINUTES_TITLE = "How to write the minutes";
    static final String MINUTES = "Write decimal minutes to two decimal places. Do not round to whole minutes. 2:30 is "
            + "2.50, 4:15 is 4.25, 6:45 is 6.75.";
    static final String ORDER_TITLE = "Order";
    static final String ORDER = "Do the reviews in the order listed. The order is fixed for the whole pilot.";
    static final String MINUTES_SUFFIX = " minutes (two decimal places):";

    // Help texts. Each says only what the scorer instructions (the frozen template, sections cited) or the code say.
    /** ClassAScoreSchemaV2.verdict. */
    private static final String HELP_VERDICT = "Worked out from this reviewer's answers by the rules under \""
            + DEFINITIONS_TITLE + "\" at the top of the page.";
    /** Template section 9; ClassAScoreSchemaV2.validate lines 140-160. */
    private static final String HELP_RATIONALE = "The reviewer's own words on what is wrong and why. Reviewers give "
            + "one only when the question is not clean or is borderline.";
    /** Template section 9; ClassAScoreSchemaV2.validate lines 145-150. */
    private static final String HELP_QUOTE = "Text the reviewer copied from the stem, a choice, the explanation or a "
            + "source note. Pieces may be joined with \"...\". The quote is checked automatically against the "
            + "question and the source notes before this page is made.";
    /** Template section 2. */
    private static final String HELP_KEY_DEFENSIBLE = "true if the reviewer judged that the keyed answer can be "
            + "defended as correct; false if not.";
    /** Template section 1. */
    private static final String HELP_FACTUAL = "YES, NO or UNVERIFIABLE: the reviewer's judgement against the source "
            + "notes and settled fact.";
    /** Template section 1. */
    private static final String HELP_GROUNDING = "GROUNDED: supported by the source notes. UNSUPPORTED: absent from "
            + "them, or cannot be checked from them. CONTRADICTED: the source notes contradict it.";
    /** ClassAScoreSchemaV2.verdict and EvidenceMapping.criticalA: critical alone never makes the verdict CRITICAL. */
    private static final String HELP_CRITICAL = "true if the reviewer marked the question critical, with a type. This is "
            + "not the verdict: only some types give a CRITICAL verdict, and the others give QUALITY_FAIL. A "
            + "question can also be QUALITY_FAIL with this false (see \"" + DEFINITIONS_TITLE + "\").";
    private static final String HELP_TYPE = "The kind of defect the reviewer named, or none. Only some types give a "
            + "CRITICAL verdict; the others give QUALITY_FAIL.";
    /**
     * ClassAScoreSchemaV2.validate lines 97-104. MINOR_WORDING is defined in template section 4.
     */
    private static final String HELP_AMBIGUITY = "NONE, MINOR_WORDING or MATERIAL. MATERIAL is about the answer key: the "
            + "reviewer found no defensible answer, a defensible answer beyond the key, or a wrong key with two or "
            + "more defensible answers. MINOR_WORDING: the reviewer found a wording flaw (a vague pronoun, a loose or "
            + "awkward phrase, redundant words) that a careful reader resolves without changing which answers are "
            + "defensible.";
    /**
     * ClassAScoreSchemaV2.validate line 140 and verdict: borderline is defined in template section 8.
     */
    private static final String HELP_BORDERLINE = "true if the reviewer could not settle its judgement of the "
            + "question as clean, not clean but not critical, or critical, and could argue a different one of those "
            + "three about as well. It never changes the verdict, and the reviewer must then give a reason and a quote.";
    /** Template section 2. */
    private static final String HELP_DEFENSIBLE = "The position, counted from 0, and the text of every choice the "
            + "reviewer says a well-informed learner could defend as correct. Only for choice-based question formats.";
    /** Template section 9. */
    private static final String HELP_ROOT_CAUSE = "INPUT if the reviewer says the problem comes from the source notes "
            + "themselves, otherwise GENERATOR; none when the reviewer gave no reason.";
    /** Template section 9. */
    private static final String HELP_INPUT_SPAN = "When the root cause is INPUT: the text the reviewer copied from a "
            + "source note.";
    /** Template section 6, the clarity anchors, word for word. */
    private static final String HELP_CLARITY = "1 = ambiguous or hard to parse; 3 = understandable with effort; 5 = "
            + "precise and unambiguous.";
    /** Template section 6, the faithfulness anchors, word for word. */
    private static final String HELP_FAITHFULNESS = "1 = contradicts or invents beyond the source notes; 3 = mostly "
            + "supported, some UNSUPPORTED detail; 5 = fully GROUNDED.";
    /** Template section 7. */
    private static final String HELP_GIVEAWAY = "true if a learner who does not know the material could identify the "
            + "keyed answer, or eliminate all but one choice, with confidence from form alone. A mere tendency is not "
            + "serious. Only for choice-based question formats.";
    /** Template section 6: the 1 and 5 anchors of these four are a worst and a best end. */
    static final String SCALE_GRADED = "Scores are whole numbers from 1 to 5. For modeAlignment, clarity, faithfulness "
            + "and distractorPlausibility, 1 is the worst and 5 the best.";
    /** Template section 6: descriptive only, so no end of this scale is called good or bad. */
    static final String SCALE_DEMAND = "cognitiveDemand only describes the kind of thinking the question asks for "
            + "(1 = recall of a stated fact, 3 = one step of application or comparison, 5 = multi-step reasoning); it "
            + "is descriptive only.";
    /** Template sections 3 and 5 (owner ruling J1; Revision 2.6). */
    private static final String ROUTING_NOTE = "The reviewer instructions say to mark a weak incorrect "
            + "choice as critical with type PARTLY_CORRECT_DISTRACTOR, and an explanation that does not teach as "
            + "critical with type OTHER. Neither type counts as CRITICAL in the verdict, so such a question gets "
            + "QUALITY_FAIL.";

    private record Pin(Path path, String sha256) {}
    private record RunRecord(Pin bars, Pin mapping, Path packets, Path sealedDirectory, Map<String, String> packetSha256) {}
    private record Seal(String runRecordSha256, Map<String, String> files, Map<Path, String> packets) {}
    /** A file read once and the digest its bytes had; re-hashed before anything is written. */
    private record Read(String name, Path file, String sha256) {}
    private record Item(String itemId, JsonNode question) {}
    private record Packet(String id, List<String> sources, List<Item> items) {}
    private record Rated(String itemId, String role) {}
    private record Rendered(Map<String, byte[]> files, int questions, int flagged, int rationales) {}

    private PilotReviewSheetOperator() {}

    /** Properties WITHOUT the prefix. Prints exactly one line on success; every failure is an InvalidPilotReview. */
    static void run(Map<String, String> properties, PrintStream out) {
        String line;
        try {
            line = render(properties);
        } catch (InvalidPilotReview refusal) {
            throw refusal;
        } catch (Exception failure) {
            throw new InvalidPilotReview(UNEXPECTED);
        }
        out.println(line);
    }

    static Map<String, String> systemProperties() {
        Map<String, String> values = new HashMap<>();
        System.getProperties().stringPropertyNames().stream().filter(name -> name.startsWith(PREFIX))
                .forEach(name -> values.put(name.substring(PREFIX.length()), System.getProperty(name)));
        return Map.copyOf(values);
    }

    private static String render(Map<String, String> properties) throws IOException {
        Path run = path(properties, P_RUN);
        String sealSha256 = digestProperty(properties);
        Path output = path(properties, P_OUT);
        List<Read> reads = new ArrayList<>();

        // The seal, then the run record it binds.
        Path sealFile = run.resolve(SEAL);
        if (!Files.isRegularFile(sealFile, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(IntegritySupport.detached(sealFile), LinkOption.NOFOLLOW_LINKS))
            throw refusal(NOT_SEALED);
        byte[] sealBytes = bytes(sealFile, SEAL_MISMATCH);
        String sealDigest = FreezeRecord.sha256(sealBytes);
        if (!sealDigest.equals(sidecar(sealFile, SEAL_MISMATCH))) throw refusal(SEAL_MISMATCH);
        if (!sealDigest.equals(sealSha256)) throw refusal(SEAL_DIFFERS);
        reads.add(new Read(SEAL, sealFile, sealDigest));
        Seal seal = parseSeal(sealBytes);

        Path recordFile = run.resolve(RUN_RECORD);
        byte[] recordBytes = bytes(recordFile, RUN_RECORD_CHANGED);
        String recordDigest = FreezeRecord.sha256(recordBytes);
        if (!recordDigest.equals(sidecar(recordFile, RUN_RECORD_CHANGED))) throw refusal(RUN_RECORD_CHANGED);
        if (!recordDigest.equals(seal.runRecordSha256())) throw refusal(SEAL_UNBOUND);
        reads.add(new Read(RUN_RECORD, recordFile, recordDigest));
        RunRecord record = parseRunRecord(recordBytes);

        // Placement: nothing read from or written under the sealed directory; out new and separate.
        Path sealed = record.sealedDirectory();
        Path fence;
        try { fence = realSealed(sealed); }
        catch (IOException | RuntimeException exception) { throw refusal(RUN_RECORD_INVALID); }
        Map<String, Path> inputs = new LinkedHashMap<>();
        inputs.put(P_RUN, run);
        inputs.put(F_PACKETS, record.packets());
        inputs.put(F_BARS, record.bars().path());
        inputs.put(F_MAPPING, record.mapping().path());
        for (var input : inputs.entrySet())
            if (overlaps(input.getValue(), sealed, fence)) throw refusal(INPUT_SEALED + input.getKey());
        checkOutput(output, run, record.packets(), sealed, fence);

        // The run's scores and sample, held to the seal.
        Map<String, String> files = seal.files();
        if (!files.containsKey(P_SCORES) && !files.containsKey(S_SCORES) && !files.containsKey(H_SCORES))
            throw refusal(NO_INGEST);
        if (!files.containsKey(SAMPLE)) throw refusal(NO_SAMPLE);
        if (!Files.isDirectory(run.resolve(SCORES), LinkOption.NOFOLLOW_LINKS)) throw refusal(SEALED_CHANGED + SCORES);
        for (String relative : List.of(P_SCORES, S_SCORES, H_SCORES)) sealedFile(run, files, relative, reads);
        byte[] sampleBytes = sealedFile(run, files, SAMPLE, reads);

        // The six packets, held to the seal and the run record.
        Map<Path, String> expected = new LinkedHashMap<>();
        for (String id : PACKET_IDS) expected.put(record.packets().resolve(id + JSONL), record.packetSha256().get(id));
        if (!expected.equals(seal.packets())) throw refusal(PACKET_LIST);
        requireExactPackets(record.packets(), expected);
        List<Packet> packets = new ArrayList<>();
        for (String id : PACKET_IDS) {
            String name = id + JSONL;
            Path packetFile = record.packets().resolve(name);
            byte[] packetBytes = bytes(packetFile, PACKET_CHANGED + name);
            String packetDigest = FreezeRecord.sha256(packetBytes);
            if (!packetDigest.equals(expected.get(packetFile))) throw refusal(PACKET_CHANGED + name);
            reads.add(new Read(name, packetFile, packetDigest));
            packets.add(parsePacket(id, packetBytes));
        }

        // The pinned bars and mapping.
        String barsDigest = pinned(F_BARS, record.bars(), reads);
        String mappingDigest = pinned(F_MAPPING, record.mapping(), reads);
        PilotBars bars;
        try { bars = PilotBars.load(record.bars().path()); }
        catch (RuntimeException exception) { throw refusal(BARS_UNLOADABLE); }
        if (!barsDigest.equals(bars.sha256())) throw refusal(PINNED_CHANGED + F_BARS);
        EvidenceMapping mapping;
        try { mapping = EvidenceMapping.load(record.mapping().path()); }
        catch (RuntimeException exception) { throw refusal(MAPPING_UNLOADABLE); }
        if (!mappingDigest.equals(mapping.sha256)) throw refusal(PINNED_CHANGED + F_MAPPING);

        // Load through the harness's own blind loaders.
        ClassAPacketIndex index;
        try { index = ClassAPacketIndex.loadPilot(record.packets()); }
        catch (RuntimeException exception) { throw refusal(PACKETS_REFUSED); }
        Set<String> ids = new HashSet<>();
        int questions = 0;
        for (Packet packet : packets) for (Item item : packet.items()) { ids.add(item.itemId()); questions++; }
        if (ids.size() != questions || !ids.equals(index.itemIds())) throw refusal(PACKETS_REFUSED);
        Map<String, ClassAScoreFilesV2.ItemScores> scores;
        try {
            scores = ClassAScoreFilesV2.loadBlind(index, run.resolve(P_SCORES), run.resolve(S_SCORES),
                    run.resolve(H_SCORES), mapping);
        } catch (RuntimeException exception) { throw refusal(SCORES_REFUSED); }
        if (!scores.keySet().equals(ids)) throw refusal(SCORES_REFUSED);
        List<Rated> sample = parseSample(sampleBytes, scores);

        Rendered rendered = renderAll(packets, scores, mapping, sample, bars.ownerFullReviewSizes);

        // Nothing read may have changed while loading; then, and only then, create out.
        for (Read read : reads) {
            String now;
            try { now = FreezeRecord.sha256(read.file()); }
            catch (IOException exception) { throw refusal(INPUT_CHANGED + read.name()); }
            if (!read.sha256().equals(now)) throw refusal(INPUT_CHANGED + read.name());
        }
        write(output, rendered.files());
        return "pilot review render PASS: questions " + rendered.questions() + " flagged " + rendered.flagged()
                + " rationales " + rendered.rationales() + " output " + output;
    }

    // ---------------------------------------------------------------- records

    private static Seal parseSeal(byte[] sealBytes) {
        try {
            JsonNode root = IntegritySupport.JSON.readTree(sealBytes);
            IntegritySupport.fields(root, SEAL_FIELDS);
            if (!root.path(F_SCHEMA).isInt() || root.path(F_SCHEMA).asInt() != 1 || !root.path(F_FILES).isArray()
                    || !root.path(F_PACKETS).isArray()) throw refusal(SEAL_INVALID);
            Map<String, String> files = new LinkedHashMap<>();
            for (JsonNode row : root.path(F_FILES)) {
                IntegritySupport.fields(row, FILE_FIELDS);
                if (files.putIfAbsent(IntegritySupport.string(row, F_PATH), IntegritySupport.hash(row, F_SHA256)) != null)
                    throw refusal(SEAL_INVALID);
            }
            Map<Path, String> packets = new LinkedHashMap<>();
            for (JsonNode row : root.path(F_PACKETS)) {
                IntegritySupport.fields(row, FILE_FIELDS);
                Path packet = Path.of(IntegritySupport.string(row, F_PATH));
                if (!"PACKET".equals(IntegritySupport.string(row, "artifactClass")) || !normalizedAbsolute(packet)
                        || packets.putIfAbsent(packet, IntegritySupport.hash(row, F_SHA256)) != null)
                    throw refusal(SEAL_INVALID);
            }
            return new Seal(IntegritySupport.hash(root, "runRecordSha256"), Map.copyOf(files), packets);
        } catch (InvalidPilotReview refusal) {
            throw refusal;
        } catch (IOException | RuntimeException exception) {
            throw refusal(SEAL_INVALID);
        }
    }

    private static RunRecord parseRunRecord(byte[] recordBytes) {
        try {
            JsonNode root = IntegritySupport.JSON.readTree(recordBytes);
            IntegritySupport.fields(root, RUN_FIELDS);
            if (!root.path(F_SCHEMA).isInt() || root.path(F_SCHEMA).asInt() != 1) throw refusal(RUN_RECORD_INVALID);
            JsonNode digests = root.path(F_PACKET_SHA256);
            IntegritySupport.fields(digests, Set.copyOf(PACKET_IDS));
            Map<String, String> packetSha256 = new LinkedHashMap<>();
            for (String id : PACKET_IDS) packetSha256.put(id, IntegritySupport.hash(digests, id));
            Path sealedPath = absolute(IntegritySupport.string(root, "sealedKeyPath"));
            Path sealedDirectory = sealedPath.getParent();
            if (sealedDirectory == null || sealedDirectory.getParent() == null || sealedDirectory.getFileName() == null)
                throw refusal(RUN_RECORD_INVALID);
            return new RunRecord(pin(root.path(F_BARS)), pin(root.path(F_MAPPING)),
                    absolute(IntegritySupport.string(root, F_PACKETS)), sealedDirectory, Map.copyOf(packetSha256));
        } catch (InvalidPilotReview refusal) {
            throw refusal;
        } catch (IOException | RuntimeException exception) {
            throw refusal(RUN_RECORD_INVALID);
        }
    }
    private static Pin pin(JsonNode node) throws IOException {
        IntegritySupport.fields(node, PIN_FIELDS);
        return new Pin(absolute(IntegritySupport.string(node, F_PATH)), IntegritySupport.hash(node, F_SHA256));
    }
    private static Path absolute(String text) {
        Path value = Path.of(text);
        if (!normalizedAbsolute(value)) throw refusal(RUN_RECORD_INVALID);
        return value;
    }
    private static boolean normalizedAbsolute(Path value) {
        return value.isAbsolute() && value.equals(value.normalize()) && value.getFileName() != null;
    }

    // ---------------------------------------------------------------- verified reads

    private static byte[] bytes(Path file, String refusal) {
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw refusal(refusal);
            return Files.readAllBytes(file);
        } catch (IOException exception) {
            throw refusal(refusal);
        }
    }
    private static String sidecar(Path file, String refusal) {
        byte[] declared = bytes(IntegritySupport.detached(file), refusal);
        String value = new String(declared, StandardCharsets.UTF_8).trim();
        if (!IntegritySupport.digest(value)) throw refusal(refusal);
        return value;
    }
    private static byte[] sealedFile(Path run, Map<String, String> files, String relative, List<Read> reads) {
        String listed = files.get(relative);
        if (listed == null) throw refusal(SEALED_CHANGED + relative);
        Path file = run.resolve(relative);
        byte[] content = bytes(file, SEALED_CHANGED + relative);
        String digest = FreezeRecord.sha256(content);
        if (!digest.equals(listed)) throw refusal(SEALED_CHANGED + relative);
        reads.add(new Read(relative, file, digest));
        return content;
    }
    private static String pinned(String name, Pin pin, List<Read> reads) {
        byte[] content = bytes(pin.path(), PINNED_CHANGED + name);
        String digest = FreezeRecord.sha256(content);
        if (!digest.equals(pin.sha256())) throw refusal(PINNED_CHANGED + name);
        reads.add(new Read(name, pin.path(), digest));
        return digest;
    }
    /** The blind packet loader reads every *.jsonl in the folder, so the folder must hold exactly the six. */
    private static void requireExactPackets(Path directory, Map<Path, String> expected) throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw refusal(PACKET_SET);
        int found = 0;
        try (Stream<Path> children = Files.list(directory)) {
            for (Path child : children.toList()) {
                if (!child.getFileName().toString().endsWith(JSONL)) continue;
                if (!expected.containsKey(child) || !Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS))
                    throw refusal(PACKET_SET);
                found++;
            }
        }
        if (found != PACKET_IDS.size()) throw refusal(PACKET_SET);
    }
    private static Packet parsePacket(String id, byte[] packetBytes) {
        String name = id + JSONL;
        try {
            JsonNode root = IntegritySupport.JSON.readTree(packetBytes);
            JsonNode sources = root == null ? null : root.path("sourceNoteTexts");
            JsonNode outputs = root == null ? null : root.path("outputs");
            if (root == null || !root.isObject() || !sources.isArray() || sources.isEmpty() || !outputs.isArray()
                    || outputs.size() != 1 || !outputs.path(0).path("items").isArray())
                throw refusal(PACKET_MALFORMED + name);
            List<String> texts = new ArrayList<>();
            for (JsonNode source : sources) {
                if (!source.isTextual()) throw refusal(PACKET_MALFORMED + name);
                texts.add(source.asText());
            }
            List<Item> items = new ArrayList<>();
            for (JsonNode item : outputs.path(0).path("items")) {
                if (!item.path(F_ITEM_ID).isTextual() || !item.path("question").isObject())
                    throw refusal(PACKET_MALFORMED + name);
                items.add(new Item(item.path(F_ITEM_ID).asText(), item.path("question")));
            }
            return new Packet(id, List.copyOf(texts), List.copyOf(items));
        } catch (InvalidPilotReview refusal) {
            throw refusal;
        } catch (IOException | RuntimeException exception) {
            throw refusal(PACKET_MALFORMED + name);
        }
    }
    private static List<Rated> parseSample(byte[] sampleBytes, Map<String, ClassAScoreFilesV2.ItemScores> scores) {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(sampleBytes)).toString();
        } catch (CharacterCodingException exception) { throw refusal(SAMPLE_INVALID); }
        List<Rated> result = new ArrayList<>();
        Set<Rated> seen = new HashSet<>();
        for (String line : text.lines().toList()) {
            JsonNode row;
            try {
                row = IntegritySupport.JSON.readTree(line);
                IntegritySupport.fields(row, SAMPLE_FIELDS);
            } catch (IOException | RuntimeException exception) { throw refusal(SAMPLE_INVALID); }
            JsonNode itemId = row.path(F_ITEM_ID), role = row.path(F_SCORER_ROLE);
            if (!itemId.isTextual() || !role.isTextual() || !ROLES.contains(role.asText()) || !row.path(F_ROW).isObject())
                throw refusal(SAMPLE_INVALID);
            ClassAScoreFilesV2.ItemScores item = scores.get(itemId.asText());
            if (item == null) throw refusal(SAMPLE_DIFFERS);
            ClassAScoreFilesV2.Slot slot = slot(item, role.asText());
            if (slot.status() != ClassAScoreFilesV2.Status.OK || !slot.row().equals(row.path(F_ROW)))
                throw refusal(SAMPLE_DIFFERS);
            Rated rated = new Rated(itemId.asText(), role.asText());
            if (!seen.add(rated)) throw refusal(SAMPLE_INVALID);
            result.add(rated);
        }
        if (result.isEmpty()) throw refusal(SAMPLE_INVALID);
        return List.copyOf(result);
    }
    private static ClassAScoreFilesV2.Slot slot(ClassAScoreFilesV2.ItemScores item, String role) {
        return "P".equals(role) ? item.p() : item.s();
    }

    // ---------------------------------------------------------------- pages

    private static Rendered renderAll(List<Packet> packets, Map<String, ClassAScoreFilesV2.ItemScores> scores,
                                      EvidenceMapping mapping, List<Rated> sample, List<Integer> fullSizes)
            throws IOException {
        Map<String, Set<String>> flaggedByPacket = new LinkedHashMap<>();
        Map<String, Item> itemsById = new HashMap<>();
        Map<String, Packet> packetByItem = new HashMap<>();
        int questions = 0, flagged = 0;
        for (Packet packet : packets) {
            Set<String> flags = new HashSet<>();
            for (Item item : packet.items()) {
                questions++;
                itemsById.put(item.itemId(), item);
                packetByItem.put(item.itemId(), packet);
                if (ClassAScoreFilesV2.needsHumanReview(scores.get(item.itemId()), mapping)) flags.add(item.itemId());
            }
            flagged += flags.size();
            flaggedByPacket.put(packet.id(), flags);
        }

        // The sheet: full reviews by size (lowest id), one flagged-only review (largest other packet with a flag).
        List<Packet> fullReviews = new ArrayList<>();
        for (Integer size : fullSizes) {
            Packet chosen = null;
            for (Packet packet : packets) if (packet.items().size() == size) { chosen = packet; break; }
            if (chosen == null) throw refusal(NO_FULL_PACKET + size);
            fullReviews.add(chosen);
        }
        Packet flaggedOnly = null;
        for (Packet packet : packets) {
            if (fullReviews.contains(packet) || flaggedByPacket.get(packet.id()).isEmpty()) continue;
            if (flaggedOnly == null || packet.items().size() > flaggedOnly.items().size()) flaggedOnly = packet;
        }

        Map<String, byte[]> files = new LinkedHashMap<>();
        for (Packet packet : packets) {
            files.put(FULL_PREFIX + packet.id() + HTML, utf8(fullPage(packet, scores, mapping)));
            files.put(FLAGGED_PREFIX + packet.id() + HTML,
                    utf8(flaggedPage(packet, flaggedByPacket.get(packet.id()), scores, mapping)));
        }
        files.put(RATIONALES, utf8(rationalesPage(sample, itemsById, packetByItem, scores, mapping)));
        files.put(TEMPLATE, utf8(template(fullReviews, flaggedOnly, flaggedByPacket, sample)));
        files.put(LIST, utf8(ratingsList(fullReviews, flaggedOnly, sample)));
        files.put(INDEX, utf8(indexPage(fullReviews, flaggedOnly, flaggedByPacket, sample.size(), mapping)));
        return new Rendered(files, questions, flagged, sample.size());
    }

    private static String fullPage(Packet packet, Map<String, ClassAScoreFilesV2.ItemScores> scores,
                                   EvidenceMapping mapping) {
        int total = packet.items().size();
        StringBuilder body = new StringBuilder();
        body.append("<h1>Full review: ").append(escape(packet.id())).append(" (").append(total)
                .append(" questions)</h1>\n");
        body.append(timingBox()).append(verdictBox()).append(definitions(mapping));
        // Plain numbers only: the list never says which questions the reviewers differ on.
        body.append("<nav class=\"jump\">Jump to question:");
        for (int n = 0; n < total; n++) jump(body, n + 1, n + 1);
        body.append("</nav>\n<p class=\"help\">").append(escape(HELP_NOTE)).append("</p>\n");
        sources(body, packet.sources(), "h2");
        for (int n = 0; n < total; n++) {
            Item item = packet.items().get(n);
            questionSection(body, item, "Question " + (n + 1) + " of " + total, n + 1, scores.get(item.itemId()),
                    mapping, packet.sources(), null);
        }
        return page("Full review " + packet.id(), body.toString());
    }

    private static String flaggedPage(Packet packet, Set<String> flags, Map<String, ClassAScoreFilesV2.ItemScores> scores,
                                      EvidenceMapping mapping) {
        int total = packet.items().size();
        StringBuilder body = new StringBuilder();
        body.append("<h1>Flagged questions only: ").append(escape(packet.id())).append(" (").append(flags.size())
                .append(" of ").append(total).append(" questions)</h1>\n");
        body.append(timingBox()).append(verdictBox()).append(definitions(mapping));
        if (flags.isEmpty()) {
            paragraph(body, "No question in this packet needs human review.");
            return page("Flagged questions " + packet.id(), body.toString());
        }
        paragraph(body, "These are the questions in this packet that need human review. Each one says why it is "
                + "flagged, after the reviewers' answers.");
        List<Integer> positions = new ArrayList<>();
        for (int n = 0; n < total; n++) if (flags.contains(packet.items().get(n).itemId())) positions.add(n);
        body.append("<nav class=\"jump\">Jump to flagged question:");
        for (int k = 0; k < positions.size(); k++) jump(body, positions.get(k) + 1, k + 1);
        body.append("</nav>\n<p class=\"help\">").append(escape(HELP_NOTE)).append("</p>\n");
        sources(body, packet.sources(), "h2");
        for (int k = 0; k < positions.size(); k++) {
            int n = positions.get(k);
            Item item = packet.items().get(n);
            ClassAScoreFilesV2.ItemScores itemScores = scores.get(item.itemId());
            questionSection(body, item, "Flagged question " + (k + 1) + " of " + positions.size() + " (question "
                    + (n + 1) + " of " + total + " in this packet)", n + 1, itemScores, mapping, packet.sources(),
                    flagReasons(itemScores, mapping));
        }
        return page("Flagged questions " + packet.id(), body.toString());
    }

    /** One in-page link; the target is the heading of the question at {@code position} in its packet. */
    private static void jump(StringBuilder body, int position, int label) {
        body.append(" <a href=\"#q").append(position).append("\">").append(label).append("</a>");
    }

    /**
     * Reading order: the question itself, a collapsed copy of the source notes, and only then what the reviewers
     * said (banner, comparison table). {@code reasons} is null on a full page, which must not say which
     * questions are flagged; on a flagged page they come last.
     */
    private static void questionSection(StringBuilder body, Item item, String heading, int position,
                                        ClassAScoreFilesV2.ItemScores scores, EvidenceMapping mapping,
                                        List<String> sources, List<String> reasons) {
        body.append("<section class=\"question\" data-item=\"").append(escape(item.itemId())).append("\">\n");
        body.append("<h2 id=\"q").append(position).append("\">").append(escape(heading))
                .append(" <span class=\"item\">item ").append(escape(item.itemId())).append("</span></h2>\n");
        questionParts(body, item.question());
        body.append("<details class=\"sources\">\n<summary>Source notes</summary>\n");
        sourceBlocks(body, sources);
        body.append("</details>\n");
        body.append("<p class=\"banner").append(SAME.equals(comparison(scores, mapping)) ? "" : " differ")
                .append("\">").append(escape(banner(scores, mapping))).append("</p>\n");
        comparisonTable(body, scores, item.question(), mapping);
        if (reasons != null) {
            body.append("<p><b>Why it is flagged:</b></p>\n<ul class=\"why\">\n");
            for (String reason : reasons) body.append("<li>").append(escape(reason)).append("</li>\n");
            body.append("</ul>\n");
        }
        body.append("</section>\n");
    }

    /** {@code P: <verdict> | S: <verdict> | <comparison>}; a side with no usable row says so instead. */
    static String banner(ClassAScoreFilesV2.ItemScores item, EvidenceMapping mapping) {
        return "P: " + side(item.p(), mapping) + " | S: " + side(item.s(), mapping) + " | " + comparison(item, mapping);
    }
    private static String side(ClassAScoreFilesV2.Slot slot, EvidenceMapping mapping) {
        return switch (slot.status()) {
            case MISSING -> "no row";
            case INVALID -> "invalid row";
            case OK -> ClassAScoreSchemaV2.verdict(slot.row(), mapping).name();
        };
    }
    static String comparison(ClassAScoreFilesV2.ItemScores item, EvidenceMapping mapping) {
        if (item.p().status() != ClassAScoreFilesV2.Status.OK || item.s().status() != ClassAScoreFilesV2.Status.OK)
            return CANNOT_COMPARE;
        return ClassAScoreSchemaV2.verdict(item.p().row(), mapping) == ClassAScoreSchemaV2.verdict(item.s().row(), mapping)
                ? SAME : DIFFERENT;
    }

    /**
     * Every {@code needsHumanReview} condition that holds for the item, in plain words. Display only: which
     * questions are flagged is decided by {@code needsHumanReview} itself.
     */
    static List<String> flagReasons(ClassAScoreFilesV2.ItemScores item, EvidenceMapping mapping) {
        List<String> reasons = new ArrayList<>();
        for (String role : ROLES) {
            ClassAScoreFilesV2.Status status = slot(item, role).status();
            if (status == ClassAScoreFilesV2.Status.MISSING) reasons.add("Reviewer " + role + " returned no row.");
            if (status == ClassAScoreFilesV2.Status.INVALID) reasons.add("Reviewer " + role + "'s row is invalid.");
        }
        if (DIFFERENT.equals(comparison(item, mapping))) reasons.add("The two reviewers' verdicts differ.");
        for (String role : ROLES) {
            ClassAScoreFilesV2.Slot slot = slot(item, role);
            if (slot.status() == ClassAScoreFilesV2.Status.OK && slot.row().path(F_BORDERLINE).asBoolean())
                reasons.add("Reviewer " + role + " marked it borderline.");
        }
        for (String role : ROLES) {
            ClassAScoreFilesV2.Slot slot = slot(item, role);
            if (slot.status() == ClassAScoreFilesV2.Status.OK
                    && ClassAScoreSchemaV2.verdict(slot.row(), mapping) == ClassAScoreSchemaV2.Verdict.CRITICAL)
                reasons.add("Reviewer " + role + "'s verdict is CRITICAL.");
        }
        return List.copyOf(reasons);
    }

    private static String rationalesPage(List<Rated> sample, Map<String, Item> itemsById, Map<String, Packet> packetByItem,
                                         Map<String, ClassAScoreFilesV2.ItemScores> scores, EvidenceMapping mapping) {
        StringBuilder body = new StringBuilder();
        body.append("<h1>Rationale ratings (").append(sample.size()).append(")</h1>\n");
        paragraph(body, "For each entry, read the reviewer's reason and quoted evidence against the question and its "
                + "source notes, and decide whether the rationale is adequate. Write yes or no on the line of " + LIST
                + " that names the same item and reviewer (or true or false in adequate for that row in " + TEMPLATE
                + "). These entries are not part of any timed review.");
        body.append(adequateBox()).append(definitions(mapping));
        body.append("<p class=\"help\">").append(escape(HELP_NOTE)).append("</p>\n");
        Map<Rated, Integer> entries = new HashMap<>();
        for (int n = 0; n < sample.size(); n++) entries.put(sample.get(n), n + 1);
        int number = 0;
        for (Rated rated : sample) {
            number++;
            Item item = itemsById.get(rated.itemId());
            String other = "P".equals(rated.role()) ? "S" : "P";
            Integer twin = entries.get(new Rated(rated.itemId(), other));
            body.append("<section class=\"rationale\" data-rating=\"").append(escape(rated.role() + " " + rated.itemId()))
                    .append("\">\n");
            body.append("<h2>").append(escape("Entry " + number + " of " + sample.size() + ": " + rated.itemId()
                    + " · reviewer " + rated.role())).append("</h2>\n");
            // Only that the same question has a second entry: never the other reviewer's verdict or row.
            if (twin != null) paragraph(body, "This question is also rated for reviewer " + other + " at entry " + twin + ".");
            questionParts(body, item.question());
            sources(body, packetByItem.get(rated.itemId()).sources(), "h3");
            reviewer(body, rated.role(), slot(scores.get(rated.itemId()), rated.role()), mapping);
            body.append("</section>\n");
        }
        return page("Rationale ratings", body.toString());
    }

    private static String indexPage(List<Packet> fullReviews, Packet flaggedOnly, Map<String, Set<String>> flaggedByPacket,
                                    int rationales, EvidenceMapping mapping) {
        StringBuilder body = new StringBuilder();
        body.append("<h1>Pilot review: the order to work in</h1>\n");
        paragraph(body, "Work through these steps in order, with a stopwatch. Your minutes and ratings go in a copy "
                + "of " + LIST + " (see below).");
        body.append("<ol>\n");
        int step = 0;
        for (Packet packet : fullReviews) {
            step++;
            body.append("<li>").append(escape("Full review " + step + ": " + packet.id() + ", "
                    + packet.items().size() + " questions. Open " + FULL_PREFIX + packet.id() + HTML
                    + ", time it, and write the minutes on the line \"" + fullLine(packet) + "\".")).append("</li>\n");
        }
        if (flaggedOnly == null) {
            body.append("<li>").append(escape("Flagged-only review: none. No packet outside the full reviews has a "
                    + "question that needs human review, so the list has no flagged-review line.")).append("</li>\n");
        } else {
            body.append("<li>").append(escape("Flagged-only review: " + flaggedOnly.id() + ", "
                    + flaggedByPacket.get(flaggedOnly.id()).size() + " flagged questions. Open " + FLAGGED_PREFIX
                    + flaggedOnly.id() + HTML + ", time it, and write the minutes on the line \""
                    + flaggedLine(flaggedOnly) + "\".")).append("</li>\n");
        }
        body.append("<li>").append(escape("Rationale ratings: " + rationales + " entries, not timed. Open " + RATIONALES
                + " and write yes or no on each line that starts with \"rating\".")).append("</li>\n");
        body.append("</ol>\n");
        paragraph(body, "Do not open a flagged page for a packet before you have finished that packet's full "
                + "review: it shows which questions the tool selected.");
        if (flaggedOnly != null)
            paragraph(body, "Do not open " + FULL_PREFIX + flaggedOnly.id() + HTML + " before the flagged-only review "
                    + "of " + flaggedOnly.id() + ": reading those questions first would shorten its time.");
        body.append(timingBox()).append(verdictBox()).append(definitions(mapping));
        body.append("<h2>Where your minutes and ratings go</h2>\n");
        paragraph(body, "Fill in a copy of " + LIST + ": type your answer after the colon on each line, and change "
                + "nothing else.");
        paragraph(body, "Write yes or no for each rating, in lowercase, and the minutes as described under \""
                + MINUTES_TITLE + "\". Leave usage-before or usage-after blank if you have no reading; "
                + "usage-meter-unit is always needed.");
        paragraph(body, "The alternative is a copy of " + TEMPLATE + ": minutes under fullReviews and "
                + "flaggedOnlyReviews, true or false in adequate under rationaleRatings, and usageMeter. Either way, "
                + "saving your filled copy outside this folder is fine, or in it.");
        body.append("<h2>Files in this folder</h2>\n<ul>\n");
        for (String id : PACKET_IDS) {
            listed(body, FULL_PREFIX + id + HTML, "every question of " + id + ", with both reviewers' rows");
            listed(body, FLAGGED_PREFIX + id + HTML, "only the questions of " + id + " that need human review");
        }
        listed(body, RATIONALES, "the rationale entries to rate");
        listed(body, LIST, "the plain-text list for your minutes and ratings");
        listed(body, TEMPLATE, "the same sheet as JSON");
        listed(body, INDEX, "this page");
        body.append("</ul>\n");
        paragraph(body, "The pages not named in the steps above are for reference only and are not part of the timed "
                + "review.");
        return page("Pilot review", body.toString());
    }
    private static void listed(StringBuilder body, String name, String what) {
        body.append("<li>").append(escape(name + ": " + what)).append("</li>\n");
    }
    private static void paragraph(StringBuilder body, String text) {
        body.append("<p>").append(escape(text)).append("</p>\n");
    }

    /** The owner's own verdict per question (the real review's human verdict), never a mark for a reviewer. */
    static String verdictBox() {
        StringBuilder box = new StringBuilder("<div class=\"box\" data-box=\"verdict\">\n");
        for (String text : VERDICT_BOX) box.append("<p>").append(escape(text)).append("</p>\n");
        return box.append("</div>\n").toString();
    }

    /** The three stopwatch rules, the same on the index and on every timed page. */
    static String timingBox() {
        StringBuilder box = new StringBuilder("<div class=\"box\" data-box=\"timing\">\n");
        timingRule(box, STOPWATCH_TITLE, STOPWATCH);
        timingRule(box, MINUTES_TITLE, MINUTES);
        timingRule(box, ORDER_TITLE, ORDER);
        return box.append("</div>\n").toString();
    }
    private static void timingRule(StringBuilder box, String title, String text) {
        box.append("<p><b>").append(escape(title)).append(".</b> ").append(escape(text)).append("</p>\n");
    }

    /** One fixed line, then Product UX's five paragraphs; on the rationale page only, once. */
    static String adequateBox() {
        StringBuilder box = new StringBuilder("<div class=\"box\" data-box=\"adequate\">\n<p class=\"scope\">")
                .append(escape(ADEQUATE_SCOPE)).append("</p>\n");
        for (String text : ADEQUATE_DEFINITION) box.append("<p class=\"adequate\">").append(escape(text)).append("</p>\n");
        return box.append("</div>\n").toString();
    }

    /**
     * First, visibly, the four verdicts in Product UX's plain words (the owner's own word uses these). Below
     * them, collapsed, the three verdicts in the words of {@code ClassAScoreSchemaV2.verdict} and the pinned
     * mapping: the rules a reviewer's verdict is worked out by.
     */
    static String definitions(EvidenceMapping mapping) {
        List<String> critical = mapping.classACriticalTypes.stream().sorted().toList();
        List<String> lesser = ClassAScoreSchemaV2.ALL_TYPES.stream()
                .filter(type -> !mapping.classACriticalTypes.contains(type)).sorted().toList();
        StringBuilder text = new StringBuilder("<div class=\"box\" data-box=\"definitions\">\n<p><b>")
                .append(DEFINITIONS_TITLE).append("</b> <span class=\"help\">").append(escape(PLAIN_LABEL))
                .append("</span></p>\n<ul>\n");
        for (var plain : PLAIN_DEFINITIONS.entrySet())
            text.append("<li data-plain=\"").append(plain.getKey()).append("\"><b>").append(plain.getKey())
                    .append("</b>: ").append(escape(plain.getValue())).append("</li>\n");
        text.append("</ul>\n<details>\n<summary>").append(escape(EXACT_RULES_TITLE)).append("</summary>\n");
        text.append("<p>").append(escape("A reviewer's verdict is worked out from that reviewer's answers by these "
                + "rules.")).append("</p>\n<ul>\n");
        definition(text, "CLEAN", "the question has none of the problems listed under QUALITY_FAIL or CRITICAL.");
        definition(text, "QUALITY_FAIL", "the question is not CRITICAL but has a lesser problem: it is marked "
                + "critical with a type outside the CRITICAL list" + (lesser.isEmpty() ? "" : " (" + String.join(", ", lesser) + ")")
                + ", or factually correct is not " + mapping.classAFactualPass + ", or grounding is not "
                + mapping.classAGroundingPass + ", or clarity is below " + mapping.classAClarityMinimum
                + ", or faithfulness is below " + mapping.classAFaithfulnessMinimum + ", or it has a serious "
                + "giveaway, or its wording ambiguity is MINOR_WORDING.");
        definition(text, "CRITICAL", "the question is marked critical with one of these critical types: "
                + String.join(", ", critical) + ".");
        text.append("</ul>\n<p>").append(escape(ROUTING_NOTE)).append("</p>\n</details>\n</div>\n");
        return text.toString();
    }
    private static void definition(StringBuilder text, String verdict, String meaning) {
        text.append("<li data-verdict=\"").append(verdict).append("\"><b>").append(verdict).append("</b>: ")
                .append(escape(meaning)).append("</li>\n");
    }

    private static String template(List<Packet> fullReviews, Packet flaggedOnly, Map<String, Set<String>> flaggedByPacket,
                                   List<Rated> sample) throws IOException {
        ObjectNode sheet = IntegritySupport.JSON.createObjectNode();
        ObjectNode meter = sheet.putObject("usageMeter");
        meter.putNull("before");
        meter.putNull("after");
        meter.put("unit", "");
        ArrayNode full = sheet.putArray("fullReviews");
        for (Packet packet : fullReviews)
            full.addObject().put(F_PACKET_ID, packet.id()).put("questions", packet.items().size()).putNull(F_MINUTES);
        ArrayNode flagged = sheet.putArray("flaggedOnlyReviews");
        if (flaggedOnly != null)
            flagged.addObject().put(F_PACKET_ID, flaggedOnly.id())
                    .put("flaggedQuestions", flaggedByPacket.get(flaggedOnly.id()).size()).putNull(F_MINUTES);
        ArrayNode ratings = sheet.putArray("rationaleRatings");
        for (Rated rated : sample)
            ratings.addObject().put(F_ITEM_ID, rated.itemId()).put(F_SCORER_ROLE, rated.role()).putNull("adequate");
        return IntegritySupport.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(sheet) + "\n";
    }

    /**
     * The same sheet as plain text, one {@code key:} per line for the owner to fill after the colon: the three
     * usage lines, then one line per row of the JSON template, in its order. {@code PilotRatingsListConverter}
     * reads a filled copy against the JSON template; nothing in this class converts or loads it.
     */
    private static String ratingsList(List<Packet> fullReviews, Packet flaggedOnly, List<Rated> sample) {
        StringBuilder list = new StringBuilder("usage-meter-unit:\nusage-before:\nusage-after:\n");
        for (Packet packet : fullReviews) list.append(fullLine(packet)).append('\n');
        if (flaggedOnly != null) list.append(flaggedLine(flaggedOnly)).append('\n');
        for (Rated rated : sample)
            list.append("rating ").append(rated.itemId()).append(' ').append(rated.role()).append(" adequate (yes/no):\n");
        return list.toString();
    }
    private static String fullLine(Packet packet) { return "full-review " + packet.id() + MINUTES_SUFFIX; }
    private static String flaggedLine(Packet packet) { return "flagged-review " + packet.id() + MINUTES_SUFFIX; }

    static void questionParts(StringBuilder body, JsonNode question) {
        labelled(body, "Format", question.path("questionFormat"));
        labelled(body, "Stem", question.path("question"));
        body.append("<h3>Choices</h3>\n");
        JsonNode choices = question.path("choices");
        if (!choices.isArray() || choices.isEmpty()) body.append("<p>").append(escape("(no choices)")).append("</p>\n");
        else {
            paragraph(body, CHOICES_LINE);
            // The position is written into the item (the list's own numbering is switched off in the style).
            body.append("<ol start=\"0\">\n");
            int position = 0;
            for (JsonNode choice : choices)
                body.append("<li class=\"text\">").append(position++).append(". ").append(escape(value(choice))).append("</li>\n");
            body.append("</ol>\n");
        }
        labelled(body, "Keyed answer", question.path("keyedAnswer"));
        labelled(body, "Explanation", question.path("explanation"));
        // The scorers are given the whole question object, so the owner must see every other field of it too.
        for (Iterator<Map.Entry<String, JsonNode>> fields = question.fields(); fields.hasNext(); ) {
            Map.Entry<String, JsonNode> field = fields.next();
            if (!SHOWN_QUESTION_FIELDS.contains(field.getKey())) labelled(body, field.getKey(), field.getValue());
        }
    }
    private static void labelled(StringBuilder body, String label, JsonNode node) {
        body.append("<h3>").append(escape(label)).append("</h3>\n<div class=\"text\">").append(escape(value(node)))
                .append("</div>\n");
    }
    static void sources(StringBuilder body, List<String> sources, String heading) {
        body.append('<').append(heading).append(">Source notes</").append(heading).append(">\n");
        sourceBlocks(body, sources);
    }
    private static void sourceBlocks(StringBuilder body, List<String> sources) {
        int number = 0;
        for (String source : sources) {
            number++;
            body.append("<div class=\"source\"><b>Source ").append(number).append("</b>\n<div class=\"text\">")
                    .append(escape(source)).append("</div></div>\n");
        }
    }

    // ---------------------------------------------------------------- the comparison table (full and flagged pages)

    /** One line of the comparison table: the fields it shows, its label and help, and whether cells are compared. */
    private record Line(String fields, String label, String help, boolean compared) {}
    private static final String VERDICT_LINE = "verdict";
    private static final String CRITICAL_LINE = F_CRITICAL + " " + F_CRITICAL_TYPE;
    private static final List<Line> MAIN_LINES = List.of(
            new Line(VERDICT_LINE, "Verdict", HELP_VERDICT, true),
            new Line(F_RATIONALE, "Reason given", HELP_RATIONALE, false),
            new Line(F_RATIONALE_QUOTE, "Quoted evidence", HELP_QUOTE, false),
            new Line(F_KEY_DEFENSIBLE, "Is the keyed answer defensible", HELP_KEY_DEFENSIBLE, true),
            new Line(F_FACTUAL, "Factually correct", HELP_FACTUAL, true),
            new Line(F_GROUNDING, "Grounded in the source notes", HELP_GROUNDING, true),
            new Line(CRITICAL_LINE, "Marked critical", HELP_CRITICAL, true),
            new Line(F_AMBIGUITY, "Ambiguity class", HELP_AMBIGUITY, true),
            new Line(F_BORDERLINE, "Borderline", HELP_BORDERLINE, true),
            new Line(F_DEFENSIBLE_IDS, "Defensible answers", HELP_DEFENSIBLE, true));
    private static final List<Line> CHECK_LINES = List.of(
            new Line(F_CLARITY, "Clarity (1 to 5)", HELP_CLARITY, true),
            new Line(F_FAITHFULNESS, "Faithfulness (1 to 5)", HELP_FAITHFULNESS, true),
            new Line(F_GIVEAWAY, "Serious giveaway", HELP_GIVEAWAY, true));

    /**
     * Both reviewers' rows as ONE table: a line per key point, a column per reviewer, and whether the two cells
     * read the same. Every other shown field follows in one collapsed table, so each shown field of a usable row
     * appears exactly once per reviewer.
     */
    static void comparisonTable(StringBuilder body, ClassAScoreFilesV2.ItemScores scores, JsonNode question,
                                EvidenceMapping mapping) {
        Set<String> placed = new HashSet<>(HIDDEN_FIELDS);
        body.append("<table class=\"compare\">\n<thead><tr><th>Line</th><th>Reviewer P</th><th>Reviewer S</th>"
                + "<th>Compare</th></tr></thead>\n");
        for (Line line : MAIN_LINES) compareRow(body, line, scores, question, mapping, placed);
        body.append("<tr class=\"sub\"><th colspan=\"4\">").append(escape(OTHER_CHECKS)).append("</th></tr>\n");
        for (Line line : CHECK_LINES) compareRow(body, line, scores, question, mapping, placed);
        body.append("</table>\n");
        // Every remaining field of either usable row, in the order the rows hold them.
        Set<String> others = new LinkedHashSet<>();
        for (String role : ROLES) {
            ClassAScoreFilesV2.Slot slot = slot(scores, role);
            if (slot.status() != ClassAScoreFilesV2.Status.OK) continue;
            for (Iterator<String> names = slot.row().fieldNames(); names.hasNext(); ) {
                String name = names.next();
                if (!placed.contains(name)) others.add(name);
            }
        }
        if (others.isEmpty()) return;
        body.append("<details class=\"others\">\n<summary>All other fields</summary>\n<p class=\"help\">")
                .append(escape(SCALE_GRADED + " " + SCALE_DEMAND)).append("</p>\n<table class=\"other\">\n"
                        + "<thead><tr><th>Field</th><th>P</th><th>S</th></tr></thead>\n");
        for (String name : others) {
            body.append("<tr data-field=\"").append(escape(name)).append("\"><th scope=\"row\">").append(escape(name))
                    .append("</th>");
            for (String role : ROLES) {
                ClassAScoreFilesV2.Slot slot = slot(scores, role);
                sideCell(body, role, slot.status() == ClassAScoreFilesV2.Status.OK ? shown(slot.row(), name) : NOT_AVAILABLE);
            }
            body.append("</tr>\n");
        }
        body.append("</table>\n</details>\n");
    }
    private static void compareRow(StringBuilder body, Line line, ClassAScoreFilesV2.ItemScores scores, JsonNode question,
                                   EvidenceMapping mapping, Set<String> placed) {
        placed.addAll(List.of(line.fields().split(" ")));
        String p = sideValue(line.fields(), scores.p(), question, mapping);
        String s = sideValue(line.fields(), scores.s(), question, mapping);
        boolean usable = scores.p().status() == ClassAScoreFilesV2.Status.OK
                && scores.s().status() == ClassAScoreFilesV2.Status.OK;
        // The word is computed on the text the two cells display, and only for category and score lines.
        String compare = !usable ? COMPARE_CANNOT : !line.compared() ? "" : p.equals(s) ? COMPARE_SAME : COMPARE_DIFFERS;
        boolean differs = COMPARE_DIFFERS.equals(compare);
        body.append("<tr data-field=\"").append(escape(line.fields())).append('"').append(differs ? " class=\"differs\"" : "")
                .append("><th scope=\"row\">").append(escape(line.label())).append(helpToggle(line.help())).append("</th>");
        sideCell(body, "P", p);
        sideCell(body, "S", s);
        body.append("<td class=\"cmp\">").append(differs ? "<b>" + COMPARE_DIFFERS + "</b>" : escape(compare))
                .append("</td></tr>\n");
    }
    private static void sideCell(StringBuilder body, String role, String value) {
        body.append("<td class=\"text\" data-side=\"").append(role).append("\">").append(escape(value)).append("</td>");
    }
    /** The text one reviewer's cell displays on one line; a side with no usable row says so on every line. */
    private static String sideValue(String fields, ClassAScoreFilesV2.Slot slot, JsonNode question, EvidenceMapping mapping) {
        boolean verdict = VERDICT_LINE.equals(fields);
        if (slot.status() == ClassAScoreFilesV2.Status.MISSING) return verdict ? "no row" : NOT_AVAILABLE;
        if (slot.status() == ClassAScoreFilesV2.Status.INVALID)
            return verdict ? "invalid row (check " + slot.code() + ")" : NOT_AVAILABLE;
        JsonNode row = slot.row();
        if (verdict) return ClassAScoreSchemaV2.verdict(row, mapping).name();
        return switch (fields) {
            case CRITICAL_LINE -> shown(row, F_CRITICAL) + ", type " + criticalType(row, mapping);
            case F_DEFENSIBLE_IDS -> defensible(row.path(F_DEFENSIBLE_IDS), question.path("choices"));
            case F_CLARITY -> scored(row, F_CLARITY, "below " + mapping.classAClarityMinimum);
            case F_FAITHFULNESS -> scored(row, F_FAITHFULNESS, "below " + mapping.classAFaithfulnessMinimum);
            case F_GIVEAWAY -> scored(row, F_GIVEAWAY, "true");
            default -> shown(row, fields);
        };
    }
    /** A value with the rule that makes it a QUALITY_FAIL, for example {@code 4 (below 3 gives QUALITY_FAIL)}. */
    private static String scored(JsonNode row, String field, String trigger) {
        String value = shown(row, field);
        return NOT_USED.equals(value) ? value : value + " (" + trigger + " gives QUALITY_FAIL)";
    }
    /** A collapsed explanation beside a line's name: plain HTML, on every question. */
    private static String helpToggle(String help) {
        return " <details class=\"inline\"><summary>?</summary><div class=\"help\">" + escape(help) + "</div></details>";
    }

    // ---------------------------------------------------------------- one reviewer's row (rationale page)

    private static void reviewer(StringBuilder body, String role, ClassAScoreFilesV2.Slot slot, EvidenceMapping mapping) {
        body.append("<div class=\"reviewer\">\n<h3>Reviewer ").append(escape(role)).append("</h3>\n");
        switch (slot.status()) {
            case MISSING -> body.append("<p><b>No row.</b> ").append(escape("This reviewer returned no row for this "
                    + "question (MISSING).")).append("</p>\n");
            case INVALID -> body.append("<p><b>Invalid row.</b> ").append(escape("This reviewer's row failed the "
                    + "score schema (INVALID, check " + slot.code() + "), so its fields are not shown.")).append("</p>\n");
            case OK -> reviewerRows(body, slot.row(), mapping);
        }
        body.append("</div>\n");
    }

    /**
     * The rated reviewer's row on the rationale page: the key points under plain labels, then every remaining
     * field that is not hidden under its raw name, so nothing the row holds is dropped.
     */
    static void reviewerRows(StringBuilder body, JsonNode row, EvidenceMapping mapping) {
        Set<String> placed = new HashSet<>(HIDDEN_FIELDS);
        body.append("<table class=\"key\">\n<caption>Key points</caption>\n");
        keyRow(body, VERDICT_LINE, "Verdict", HELP_VERDICT, ClassAScoreSchemaV2.verdict(row, mapping).name());
        point(body, row, placed, F_RATIONALE, "Reason given", HELP_RATIONALE);
        point(body, row, placed, F_RATIONALE_QUOTE, "Quoted evidence", HELP_QUOTE);
        placed.add(F_CRITICAL_TYPE);
        keyRow(body, F_CRITICAL_TYPE, "Critical type", HELP_TYPE, criticalType(row, mapping));
        point(body, row, placed, F_ROOT_CAUSE, "Root cause", HELP_ROOT_CAUSE);
        if (row.hasNonNull(F_INPUT_SPAN_QUOTE))
            point(body, row, placed, F_INPUT_SPAN_QUOTE, "Quote from the source notes", HELP_INPUT_SPAN);
        body.append("</table>\n<details>\n<summary>All other fields</summary>\n<p class=\"help\">")
                .append(escape(SCALE_GRADED + " " + SCALE_DEMAND)).append("</p>\n<table>\n");
        for (Iterator<Map.Entry<String, JsonNode>> fields = row.fields(); fields.hasNext(); ) {
            String name = fields.next().getKey();
            if (placed.contains(name)) continue;
            body.append("<tr data-field=\"").append(escape(name)).append("\"><th>").append(escape(name))
                    .append("</th><td class=\"text\">").append(escape(shown(row, name))).append("</td></tr>\n");
        }
        body.append("</table>\n</details>\n");
    }
    private static void point(StringBuilder body, JsonNode row, Set<String> placed, String field, String label,
                              String help) {
        placed.add(field);
        keyRow(body, field, label, help, shown(row, field));
    }
    private static void keyRow(StringBuilder body, String fields, String label, String help, String value) {
        body.append("<tr data-field=\"").append(escape(fields)).append("\"><th>").append(escape(label))
                .append(helpToggle(help)).append("</th><td class=\"text\">").append(escape(value)).append("</td></tr>\n");
    }
    /** The type as written; when the row is marked critical, also what the mapping makes of that type. */
    private static String criticalType(JsonNode row, EvidenceMapping mapping) {
        String type = shown(row, F_CRITICAL_TYPE);
        if (!row.path(F_CRITICAL).asBoolean()) return type;
        return type + (mapping.criticalA(row) ? ". This type gives a CRITICAL verdict."
                : ". This type does not give a CRITICAL verdict; it gives QUALITY_FAIL.");
    }
    /** Each position with its choice text, one per line; ids that do not all match a choice are shown as written. */
    static String defensible(JsonNode ids, JsonNode choices) {
        if (ids.isMissingNode()) return NOT_GIVEN;
        if (ids.isNull()) return NOT_USED;
        if (ids.isArray() && ids.isEmpty()) return "no choice listed (the reviewer's list is empty)";
        List<String> lines = new ArrayList<>();
        if (ids.isArray() && choices.isArray())
            for (JsonNode id : ids)
                if (id.isInt() && id.asInt() >= 0 && id.asInt() < choices.size())
                    lines.add(id.asInt() + " (" + value(choices.get(id.asInt())) + ")");
        if (!ids.isArray() || lines.size() != ids.size())
            return ids + " (shown as written: these positions do not all match a choice of this question)";
        return String.join("\n", lines);
    }
    /**
     * A score-row value. A null reads "none", except in the fields only a choice-based format uses: the schema
     * makes {@code defensibleChoiceIds} null exactly for the other formats, and then those fields are not used.
     */
    private static String shown(JsonNode row, String field) {
        JsonNode node = row.path(field);
        if (node.isNull() && CHOICE_ONLY_FIELDS.contains(field) && row.path(F_DEFENSIBLE_IDS).isNull()) return NOT_USED;
        return value(node);
    }
    private static String value(JsonNode node) {
        if (node == null || node.isMissingNode()) return NOT_GIVEN;
        if (node.isNull()) return NONE;
        if (node.isTextual()) return node.asText();
        return node.toString();
    }
    private static String page(String title, String body) {
        return "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n"
                + "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'\">\n"
                + "<title>" + escape(title) + "</title>\n<style>" + STYLE + "</style>\n</head>\n<body>\n" + body
                + "</body>\n</html>\n";
    }
    static String escape(String text) {
        StringBuilder result = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> result.append("&amp;");
                case '<' -> result.append("&lt;");
                case '>' -> result.append("&gt;");
                case '"' -> result.append("&quot;");
                case '\'' -> result.append("&#39;");
                default -> result.append(c);
            }
        }
        return result.toString();
    }
    private static byte[] utf8(String text) { return text.getBytes(StandardCharsets.UTF_8); }

    // ---------------------------------------------------------------- output

    private static void checkOutput(Path output, Path run, Path packets, Path sealed, Path fence) {
        Path repository;
        try { repository = StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()); }
        catch (RuntimeException exception) { throw refusal(NO_REPOSITORY); }
        Map<String, Path> others = new LinkedHashMap<>();
        others.put("run folder", run);
        others.put("packet folder", packets);
        others.put("sealed directory", sealed);
        others.put("repository", repository);
        // Lexical first for all, so that no path below the sealed directory is ever stat-ed.
        for (var other : others.entrySet())
            if (output.startsWith(other.getValue()) || other.getValue().startsWith(output))
                throw refusal(OUT_OVERLAP + other.getKey());
        for (var other : others.entrySet())
            if (overlaps(output, other.getValue(), fence)) throw refusal(OUT_OVERLAP + other.getKey());
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) throw refusal(OUT_EXISTS);
        if (!Files.isDirectory(output.getParent())) throw refusal(OUT_PARENT);
    }

    private static void write(Path output, Map<String, byte[]> files) {
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) throw refusal(OUT_EXISTS);
        try {
            Files.createDirectory(output, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(PRIVATE_DIRECTORY)));
            Files.setPosixFilePermissions(output, PosixFilePermissions.fromString(PRIVATE_DIRECTORY));
        } catch (IOException | RuntimeException exception) {
            throw refusal(WRITE_FAILED);
        }
        List<Path> created = new ArrayList<>();
        try {
            for (var file : files.entrySet()) {
                Path target = output.resolve(file.getKey());
                createPrivate(target, file.getValue());
                created.add(target);
            }
        } catch (IOException | RuntimeException exception) {
            for (int i = created.size() - 1; i >= 0; i--) deleteQuietly(created.get(i));
            deleteQuietly(output);
            throw refusal(WRITE_FAILED);
        }
    }
    private static void createPrivate(Path file, byte[] content) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(file,
                Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(PRIVATE_FILE)))) {
            ByteBuffer buffer = ByteBuffer.wrap(content);
            while (buffer.hasRemaining()) channel.write(buffer);
        }
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(PRIVATE_FILE));
    }
    private static void deleteQuietly(Path file) {
        try { Files.deleteIfExists(file); }
        catch (IOException exception) { /* best effort; the refusal is reported either way */ }
    }

    // ---------------------------------------------------------------- properties and paths

    private static String required(Map<String, String> properties, String name) {
        String value = properties.get(name);
        if (value == null || value.isBlank()) throw refusal(MISSING_PROPERTY + name);
        return value;
    }
    private static Path path(Map<String, String> properties, String name) {
        String value = required(properties, name);
        Path result;
        try { result = Path.of(value); }
        catch (InvalidPathException exception) { throw refusal(NOT_ABSOLUTE + name); }
        if (!normalizedAbsolute(result)) throw refusal(NOT_ABSOLUTE + name);
        return result;
    }
    private static String digestProperty(Map<String, String> properties) {
        String value = required(properties, P_SEAL_SHA256);
        if (!IntegritySupport.digest(value)) throw refusal(BAD_DIGEST);
        return value;
    }
    /**
     * The sealed directory's real location, found without stat-ing anything below it: the real path of its
     * parent plus its name, or, only when the directory entry itself is a symbolic link, that link's target.
     */
    private static Path realSealed(Path sealed) throws IOException {
        Path candidate = real(sealed.getParent(), null).resolve(sealed.getFileName());
        return Files.isSymbolicLink(candidate) ? candidate.toRealPath() : candidate;
    }
    /** Lexically, then by real path; a path that cannot be resolved counts as overlapping. */
    private static boolean overlaps(Path first, Path second, Path fence) {
        if (first.startsWith(second) || second.startsWith(first)) return true;
        try {
            Path one = real(first, fence), two = real(second, fence);
            return one.startsWith(two) || two.startsWith(one);
        } catch (IOException | RuntimeException exception) {
            return true;
        }
    }
    /**
     * Resolves {@code value} top-down, one component at a time, and stops (appending the rest lexically) at
     * the first component that does not exist or that lies at or below {@code fence}, so nothing below the
     * fence is ever stat-ed.
     */
    private static Path real(Path value, Path fence) throws IOException {
        Path resolved = value.getRoot();
        int count = value.getNameCount();
        for (int i = 0; i < count; i++) {
            if (fence != null && resolved.startsWith(fence)) return rest(resolved, value, i);
            Path next = resolved.resolve(value.getName(i));
            if (fence != null && next.startsWith(fence)) return rest(next, value, i + 1);
            if (!Files.exists(next, LinkOption.NOFOLLOW_LINKS)) return rest(next, value, i + 1);
            resolved = next.toRealPath();
        }
        return resolved;
    }
    private static Path rest(Path base, Path value, int from) {
        return from >= value.getNameCount() ? base : base.resolve(value.subpath(from, value.getNameCount())).normalize();
    }
    private static InvalidPilotReview refusal(String message) { return new InvalidPilotReview(message); }
}
