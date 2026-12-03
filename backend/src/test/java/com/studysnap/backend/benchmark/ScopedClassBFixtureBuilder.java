package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.studysnap.backend.dto.CompanionContent;
import com.studysnap.backend.dto.QuickReviewIncorrectQuestionRequest;
import com.studysnap.backend.entity.LearnerLevel;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Synthetic split-manifest evidence with real raw-line hashes and per-arm receipts. */
final class ScopedClassBFixtureBuilder {
    static final String MINI = "BASELINE_MINI";
    static final String PAID = "BASELINE_41";
    static final String LUNA = "LUNA";
    private static final String ALT = "NOVA";
    static final String TIP = "STUDY_TIP";
    static final String ASK = "ASK_COMPANION";
    static final String TIP_A = "tip-a";
    static final String TIP_B = "tip-b";
    static final String TIP_C = "tip-c";
    static final String ASK_A = "ask-a";
    static final String FAILURE = "SCHEMA_OR_PARSE";
    private static final String HEAD = "a".repeat(40);
    private static final String CASE_SET = "c".repeat(64);
    private static final String MODEL = "synthetic";
    private static final String STRATUM = MODEL;
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String CLASS_A_NOISE = "class-a-noise";
    private static final String NEWLINE = "\n";
    private static final String RECHECK_OUTPUT = "delivered-outputs.jsonl";
    private static final Set<String> RECHECKABLE = Set.of(FAILURE, "PROVIDER_REJECTION");
    record RepeatSpec(JsonNode content, String failure, String deviation) {
        static RepeatSpec good(JsonNode content) { return new RepeatSpec(content, null, null); }
        static RepeatSpec bad() { return new RepeatSpec(null, FAILURE, null); }
    }
    record Spec(JsonNode content, String failure, List<RepeatSpec> repeats) {
        static Spec good(String text) { return new Spec(IntegritySupport.JSON.getNodeFactory().textNode(text), null, List.of()); }
        static Spec content(JsonNode node) { return new Spec(node, null, List.of()); }
        static Spec failed() { return new Spec(null, FAILURE, List.of()); }
        static Spec retried(RepeatSpec first, RepeatSpec second) {
            return new Spec(null, FAILURE, List.of(first, second));
        }
    }
    record Source(Stage1Receipt receipt, Path delivered, RecheckReceipt rechecks, Path recheckDirectory) {
        ClassABlindPacketExport.ArmSource armSource() {
            return new ClassABlindPacketExport.ArmSource(receipt, delivered, rechecks, recheckDirectory);
        }
    }
    record Fixture(Path manifest, Path freeze, PlacementSecret secret, String candidate,
                   Map<String, Source> sources,
                   Map<String, String> hashes, List<ClassBCaseManifest.Case> cases) {
        List<ClassABlindPacketExport.ArmSource> arms() {
            return List.of(sources.get(MINI).armSource(), sources.get(PAID).armSource(),
                    sources.get(candidate).armSource());
        }
        Map<String, ClassBScoreAggregator.Arm> labels() {
            return Map.of(MINI, ClassBScoreAggregator.Arm.BASELINE,
                    PAID, ClassBScoreAggregator.Arm.BASELINE, candidate, ClassBScoreAggregator.Arm.CANDIDATE);
        }
        ClassBBlindPacketExport.ScopedExport export(Path root) throws Exception {
            return ClassBBlindPacketExport.exportScoped(arms(), labels(), root.resolve("packets"),
                    root.resolve("key.jsonl"), freeze, manifest, secret);
        }
    }
    private ScopedClassBFixtureBuilder() {}

    static Fixture build(Path root, Map<String, Map<String, Spec>> changes) throws Exception {
        return build(root, changes, LUNA, false, false, false, null);
    }
    static Fixture build(Path root, Map<String, Map<String, Spec>> changes, String candidate) throws Exception {
        return build(root, changes, candidate, false, false, false, null);
    }
    static Fixture buildWithExtraCandidate(Path root) throws Exception {
        return build(root, Map.of(), LUNA, true, false, false, null);
    }
    static Fixture buildWithReversedPrimary(Path root, Map<String, Map<String, Spec>> changes) throws Exception {
        return build(root, changes, LUNA, false, true, false, null);
    }
    static Fixture buildSolShaped(Path root) throws Exception {
        return build(root, Map.of(), "SOL_ROUTE", false, false, true, null);
    }
    static Fixture buildWithoutFrozenArm(Path root, String omittedArm) throws Exception {
        return build(root, Map.of(), LUNA, false, false, false, omittedArm);
    }
    /** Release-session audit addition: the primary manifest carries one RESERVE row (the first tip). */
    static Fixture buildWithReserveRow(Path root, Map<String, Map<String, Spec>> changes) throws Exception {
        return build(root, changes, LUNA, false, false, false, null, true);
    }
    private static Fixture build(Path root, Map<String, Map<String, Spec>> changes,
            String candidate, boolean extraCandidate, boolean reversedPrimary, boolean solShaped,
            String omittedFrozenArm) throws Exception {
        return build(root, changes, candidate, extraCandidate, reversedPrimary, solShaped, omittedFrozenArm, false);
    }
    private static Fixture build(Path root, Map<String, Map<String, Spec>> changes,
            String candidate, boolean extraCandidate, boolean reversedPrimary, boolean solShaped,
            String omittedFrozenArm, boolean reserveFirstTip) throws Exception {
        Files.createDirectories(root);
        List<ClassBCaseManifest.Case> cases = reversedPrimary
                ? List.of(tip(TIP_B), tip(TIP_A), tip(TIP_C), ask(ASK_A))
                : List.of(reserveFirstTip ? reserveTip(TIP_A) : tip(TIP_A), tip(TIP_B), tip(TIP_C), ask(ASK_A));
        Path manifest = root.resolve("classB.primary.jsonl");
        List<String> raw = new ArrayList<>();
        Map<String, String> hashes = new LinkedHashMap<>();
        for (ClassBCaseManifest.Case item : cases) {
            String line = IntegritySupport.JSON.writeValueAsString(item);
            raw.add(line);
            hashes.put(item.fixtureId(), FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)));
        }
        Files.writeString(manifest, String.join(NEWLINE, raw) + NEWLINE);
        ClassBCaseManifest.loadRows(manifest);
        PlacementSecret secret = PlacementSecretTest.fixed();
        FreezeRecord base = PlacementFreezeRecordTest.record(Map.of("CLASS_B_PRIMARY", secret.commitment()));
        List<String> workflows = List.of(TIP, ASK, NOTE);
        Map<String, String> suites = new LinkedHashMap<>();
        for (int index = 0; index < 10; index++) suites.put("suite" + index, workflows.get(index % 3));
        Map<String, FreezeRecord.Arm> frozenArms = new LinkedHashMap<>();
        frozenArms.put(MINI, new FreezeRecord.Arm(MODEL, List.of(TIP, NOTE)));
        frozenArms.put(PAID, new FreezeRecord.Arm(MODEL, List.of(ASK)));
        frozenArms.put(candidate, new FreezeRecord.Arm(MODEL, solShaped ? List.of(TIP) : workflows));
        if (extraCandidate) frozenArms.put(ALT, new FreezeRecord.Arm(MODEL, workflows));
        if (omittedFrozenArm != null) frozenArms.remove(omittedFrozenArm);
        FreezeRecord record = new FreezeRecord(base.gitCommit(), base.preregistrationSha256(),
                base.parametersSha256(), Map.of(manifest.toAbsolutePath().toString(), FreezeRecord.sha256(manifest)),
                base.prompts(), frozenArms,
                Map.of("interactive", MODEL), base.ownerApprovalDate(), RECHECKABLE,
                base.evidenceMappingSha256(), suites,
                Map.of(TIP, BigDecimal.ONE, ASK, BigDecimal.ONE, NOTE, BigDecimal.ONE),
                base.placementCommitments());
        Path freeze = PlacementFreezeRecordTest.write(root.resolve("freeze"), record);
        FreezeRecord.load(freeze);
        String freezeHash = FreezeRecord.sha256(freeze);
        Map<String, Source> sources = new LinkedHashMap<>();
        for (String arm : List.of(MINI, PAID, candidate))
            sources.put(arm, source(root, arm, freezeHash, hashes,
                    changes.getOrDefault(arm, Map.of()), solShaped && arm.equals(candidate)));
        if (extraCandidate) sources.put(ALT, source(root, ALT, freezeHash, hashes, Map.of(), false));
        return new Fixture(manifest, freeze, secret, candidate, Map.copyOf(sources), Map.copyOf(hashes), cases);
    }

    private static ClassBCaseManifest.Case tip(String id) {
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP,
                STRATUM, false, LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null);
    }
    private static ClassBCaseManifest.Case reserveTip(String id) {
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.STUDY_TIP,
                STRATUM, true, LearnerLevel.COLLEGE,
                List.of(new QuickReviewIncorrectQuestionRequest("Question?", "Answer", "Explanation.")),
                null, null, null, null, null, null, null, null);
    }
    private static ClassBCaseManifest.Case ask(String id) {
        var companion = new CompanionContent("Overview", "Strategy", "Mistakes", "Resources", List.of(), List.of());
        return new ClassBCaseManifest.Case(id, ClassBCaseManifest.Workflow.ASK_COMPANION,
                STRATUM, false, null, null, null, null, companion, List.of(),
                "Current question?", true, null, null);
    }
    private static Source source(Path root, String arm, String freezeHash,
            Map<String, String> hashes, Map<String, Spec> changes, boolean onlyTip) throws Exception {
        Path dir = Files.createDirectories(root.resolve(arm));
        Path delivered = dir.resolve("delivered.jsonl");
        Path recheckDirectory = Files.createDirectories(dir.resolve("rechecks"));
        List<String> lines = new ArrayList<>();
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        List<RecheckReceipt.Case> retryCases = new ArrayList<>();
        List<String> ids = onlyTip ? List.of(TIP_A, TIP_B, TIP_C)
                : List.of(TIP_A, TIP_B, TIP_C, ASK_A, CLASS_A_NOISE);
        for (String id : ids) {
            String workflow = id.equals(ASK_A) ? ASK : id.equals(CLASS_A_NOISE) ? NOTE : TIP;
            String hash = hashes.getOrDefault(id, "d".repeat(64));
            String shownArm = arm.equals(MINI) ? "left" : arm.equals(PAID) ? "middle" : "right";
            var question = IntegritySupport.JSON.createObjectNode()
                    .put("question", "Which option is sound?")
                    .put("explanation", "Synthetic explanation.")
                    .put("correctIndex", 0);
            question.putArray("choices").add("First").add("Second").add("Third").add("Fourth");
            Spec fallback = id.equals(CLASS_A_NOISE)
                    ? Spec.content(IntegritySupport.JSON.createArrayNode().add(question))
                    : Spec.good(shownArm + " answer for " + id);
            Spec spec = changes.getOrDefault(id, fallback);
            CaseArmOutcome.State state = spec.failure() == null
                    ? CaseArmOutcome.State.COMPLETE : CaseArmOutcome.State.FAILED;
            String line = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(
                    id, workflow, arm, hash, 0, state, spec.failure(), spec.content()));
            lines.add(line);
            rows.add(new Stage1Receipt.CaseRow(id, workflow, hash, state,
                    spec.failure() == null, spec.failure() == null, spec.failure(), BigDecimal.ONE,
                    BigDecimal.ONE, List.of(new Stage1Receipt.Signal(spec.failure() == null ? "SUCCESS" : FAILURE,
                    1, 1, 200)), List.of("e".repeat(64)),
                    FreezeRecord.sha256(line.getBytes(StandardCharsets.UTF_8)), null, null));
            if (!spec.repeats().isEmpty()) {
                List<RecheckReceipt.Repeat> repeats = new ArrayList<>();
                for (int index = 1; index <= 2; index++) {
                    RepeatSpec repeat = spec.repeats().get(index - 1);
                    CaseArmOutcome.State retryState = repeat.failure() == null
                            ? CaseArmOutcome.State.COMPLETE : CaseArmOutcome.State.FAILED;
                    String recheckLine = IntegritySupport.JSON.writeValueAsString(new DeliveredOutputs.Line(
                            id, workflow, arm, hash, index, retryState, repeat.failure(), repeat.content()));
                    Path retryFile = Files.createDirectories(recheckDirectory.resolve(id)
                            .resolve("recheck-" + index)).resolve(RECHECK_OUTPUT);
                    Files.writeString(retryFile, recheckLine + NEWLINE);
                    repeats.add(new RecheckReceipt.Repeat(index, repeat.failure(),
                            repeat.failure() == null ? RouteVerdictCalculator.Evidence.SCORED
                                    : RouteVerdictCalculator.Evidence.UNSCORABLE,
                            repeat.deviation(), FreezeRecord.sha256(recheckLine.getBytes(StandardCharsets.UTF_8)),
                            FreezeRecord.sha256(retryFile), false, null, null));
                }
                retryCases.add(new RecheckReceipt.Case(id, spec.failure(), repeats));
            }
        }
        Files.writeString(delivered, String.join(NEWLINE, lines) + NEWLINE);
        Stage1Receipt receipt = new Stage1Receipt(HEAD, freezeHash, arm, MODEL,
                StageCapLedger.Stage.STAGE_1, Instant.EPOCH, Instant.EPOCH, 1, false, CASE_SET,
                List.copyOf(rows), Map.of(), FreezeRecord.sha256(delivered));
        RecheckReceipt rechecks = retryCases.isEmpty() ? null : new RecheckReceipt(HEAD, freezeHash,
                arm, MODEL, RECHECKABLE, List.copyOf(retryCases), CASE_SET);
        return new Source(receipt, delivered, rechecks, recheckDirectory);
    }
}
