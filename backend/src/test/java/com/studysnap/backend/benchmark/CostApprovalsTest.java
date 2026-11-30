package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** File-backed lock and ledger helpers copied into private types from OperationalCausesTest. */
class CostApprovalsTest {
    private static final String ROUTE = "INTERACTIVE_QUIZ";
    private static final String NOTE = "NOTE_ADAPTIVE";
    private static final String TIP = "STUDY_TIP";
    private static final String BILLED = "billedUsd";
    private static final String CONSERVATIVE = "conservativeUsd";
    private static final String CREATED = "2026-11-16T00:07:00Z";
    private static final String LATER = "2026-11-16T00:08:00Z";
    private static final String GENESIS = "2026-11-16T00:05:00Z";
    private static final String BEFORE_LOCK = "2020-01-01T00:00:00Z";
    private static final String EVIDENCE = "a".repeat(64);
    private static final String RESOLUTION = "b".repeat(64);
    private static final String OTHER_DIGEST = "c".repeat(64);
    private static final String OWNER = "owner";
    private static final String APPROVAL = "approval";
    private static final String FOREIGN_PARAMETERS =
            "src/test/java/com/studysnap/backend/benchmark/frozen-route-gates-frb.json";
    private static final OperationalCostReview.Status TRIGGERED = OperationalCostReview.Status.TRIGGERED;
    @TempDir Path temp;
    private int harnessNumber;

    private record Ledger(PostLockContext context, ReviewRecordStore reviews, FindingsLedger ledger,
                          SafetyFindingStore safety, EvidenceDisputeStore disputes, Path reviewsPath) {
        String hash() { return context.verify().lockSha256(); }
        ReviewRecord record(String id, String workflow, String subject, ReviewRecord.Outcome outcome) {
            return new ReviewRecord(id, CREATED, hash(), ReviewRecord.Kind.COST_APPROVAL, workflow,
                    subject, outcome, OWNER, ReviewRecord.SignerRole.OWNER, EVIDENCE);
        }
        void complete(String id, String workflow, String subject) {
            reviews.create(record(id, workflow, subject, ReviewRecord.Outcome.COMPLETE));
        }
        void concern(String id, String workflow, String subject) {
            reviews.create(record(id, workflow, subject, ReviewRecord.Outcome.BLOCKING_CONCERN));
        }
        void resolve(String id, String prior, String workflow, String subject,
                ReviewRecord.ResolutionCode code) {
            reviews.create(new ReviewRecord(id, LATER, hash(), ReviewRecord.Kind.COST_APPROVAL,
                    workflow, subject, ReviewRecord.Outcome.COMPLETE, OWNER,
                    ReviewRecord.SignerRole.OWNER, RESOLUTION, prior, code));
        }
        FindingsLedger.ExternalHeads heads() {
            return new FindingsLedger.ExternalHeads(external(safety.headSha256()),
                    external(disputes.headSha256()), external(reviews.headSha256()));
        }
    }
    private record Harness(ResultsPipeline.FrbRunInput run, ResultsPipeline.FrbInput frb,
                           Set<FindingsLedger.ReviewSubject> derived,
                           FrozenGateParameters parameters,
                           EvidenceMapping mapping, FreezeRecord freeze, String freezeSha,
                           List<Ledger> ledgers, Path reportFile, String reportSha,
                           Map<String, OperationalCostReview.Result> review) {
        List<FindingsLedger> routeLedgers() { return ledgers.stream().map(Ledger::ledger).toList(); }
        String subject(String workflow) {
            return CostApprovals.subjectId(workflow, review.get(workflow), mapping.costFigure,
                    OperationalCostReview.usesPaidBaseline(freeze, workflow), reportSha);
        }
        CostApprovals.Result derive() {
            return derive(routeLedgers(), ROUTE, review, parameters, freezeSha, reportFile, reportSha);
        }
        CostApprovals.Result derive(List<FindingsLedger> selected, String selectedRoute,
                Map<String, OperationalCostReview.Result> figures, FrozenGateParameters gates,
                String freezeDigest, Path file, String reportDigest) {
            return CostApprovals.derive(selected, selectedRoute, figures, gates, mapping,
                    freeze, freezeDigest, file, reportDigest);
        }
        ReviewComposition.ComposedReviewCheck compose() {
            List<FindingsLedger.ReviewCheck> tokens = ledgers.stream()
                    .map(item -> item.ledger().checkLedger(ROUTE, derived, item.heads()))
                    .toList();
            return ReviewComposition.compose(ROUTE, run, frb, routeReport(parameters.sha256),
                    tokens, new KeyDefectWorkload.Parameters(BigDecimal.valueOf(30),
                            BigDecimal.ONE, BigDecimal.TEN, BigDecimal.valueOf(4)),
                    Set.of(Stage1Receipt.read(run.candidate().receipt()).arm()),
                    Set.of("BASELINE_MINI", "BASELINE_41"), false);
        }
    }
    private static FindingsLedger.ExternalHead external(PostLockStoreIndex.Head head) {
        return new FindingsLedger.ExternalHead(head.seq(), head.sha256());
    }
    private static RouteVerdictCalculator.WorkflowReport workflowReport(String sha) {
        return new RouteVerdictCalculator.WorkflowReport(RouteVerdictCalculator.Verdict.PASS,
                Set.of(), Set.of(), 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, false,
                Map.of(), Map.of(), Map.of(), sha, 0, Set.of(), null,
                null, null, null, null, null, null, null);
    }
    private static RouteVerdictCalculator.RouteReport routeReport(String sha) {
        return new RouteVerdictCalculator.RouteReport(RouteVerdictCalculator.Verdict.PASS,
                Set.of(), Set.of(), 0, false, sha,
                Map.of(NOTE, workflowReport(sha), TIP, workflowReport(sha)));
    }
    private static OperationalCostReview.Result row(String candidate, String baseline,
            int candidateDelivered, int baselineDelivered, String ratio, String multiplier,
            OperationalCostReview.Status status) {
        return new OperationalCostReview.Result(new BigDecimal(candidate), new BigDecimal(baseline),
                candidateDelivered, baselineDelivered, new BigDecimal(ratio), status,
                new BigDecimal(multiplier));
    }
    private static OperationalCostReview.Result triggered() {
        return row("2.00", "1.00", 1, 1, "2.00", "1.25", TRIGGERED);
    }
    private static ObjectNode workflow(ArrayNode workflows, String name) {
        for (JsonNode node : workflows)
            if (name.equals(node.path("name").asText())) return (ObjectNode) node;
        throw new IllegalStateException("Missing workflow");
    }
    private static void setReview(ObjectNode report, String workflow,
            OperationalCostReview.Result result) {
        ObjectNode item = workflow((ArrayNode) report.path("workflows"), workflow);
        ObjectNode figures = (ObjectNode) item.path("review");
        figures.put("candidateMeanUsd", result.candidateMeanUsd().toPlainString());
        figures.put("baselineMeanUsd", result.baselineMeanUsd().toPlainString());
        figures.put("candidateDelivered", result.candidateDelivered());
        figures.put("baselineDelivered", result.baselineDelivered());
        if (result.ratio() == null) figures.putNull("ratio");
        else figures.put("ratio", result.ratio().toPlainString());
        figures.put("status", result.status().name());
        figures.put("triggerMultiplier", result.triggerMultiplier().toPlainString());
        item.put("status", result.status().name());
    }
    private Ledger ledger(Path rootDir, Path lock, Path seal, Path findings, Path parameters,
            int index) throws Exception {
        PostLockContext context = new PostLockContext(lock, findings,
                seal.getParent().resolve("packets"), seal, parameters);
        Path root = Files.createDirectories(rootDir.resolve("ledger-" + index));
        Path safety = root.resolve("safety"), disputes = root.resolve("disputes");
        Path reviews = root.resolve("reviews");
        SafetyFindingStore safetyStore = SafetyFindingStore.init(safety, context, GENESIS);
        EvidenceDisputeStore disputeStore = EvidenceDisputeStore.init(disputes, context, GENESIS);
        ReviewRecordStore store = ReviewRecordStore.init(reviews, context, GENESIS);
        return new Ledger(context, store, new FindingsLedger(safety, disputes, reviews, context),
                safetyStore, disputeStore, reviews);
    }
    private Harness harness(OperationalCostReview.Result note, OperationalCostReview.Result tip)
            throws Exception {
        FrbPipelineTest builder = new FrbPipelineTest();
        Path root = Files.createDirectories(temp.resolve("harness-" + ++harnessNumber));
        builder.temp = Files.createDirectories(root.resolve("fixture"));
        FrbPipelineTest.Fixture fixture = builder.fixture(true, 0, 1, true);
        ResultsPipeline.FrbRunInput run = fixture.run();
        FrozenGateParameters parameters = FrozenGateParameters.load(run.parameters());
        EvidenceMapping mapping = EvidenceMapping.load(run.mapping());
        FreezeRecord freeze = FreezeRecord.load(run.freeze());
        String freezeSha = FreezeRecord.sha256(run.freeze());
        CostReport.Rendered rendered = CostReport.render(run, null, null);
        ObjectNode report = (ObjectNode) IntegritySupport.JSON.readTree(rendered.bytes());
        setReview(report, NOTE, note);
        setReview(report, TIP, tip);
        Path file = root.resolve("financial-report.json");
        byte[] bytes = IntegritySupport.JSON.writeValueAsBytes(report);
        Files.write(file, bytes);
        String sha = FreezeRecord.sha256(bytes);
        CostReport.Verified verified = CostReport.verify(file, sha);
        Map<String, OperationalCostReview.Result> review = new TreeMap<>(verified.reviewFigures());
        // Exact hand-built values are retained; all other fixture workflows come from the report.
        review.put(NOTE, note);
        review.put(TIP, tip);
        List<Ledger> ledgers = new ArrayList<>();
        int index = 0;
        for (ResultsPipeline.PrimaryExport export : fixture.frb().provenance().primaries())
            ledgers.add(ledger(root, export.lockFile(), export.sealFile(), export.findingsDirectory(),
                    run.parameters(), index++));
        for (ResultsPipeline.ReserveExport export : fixture.frb().provenance().reserves().values()) {
            ledgers.add(ledger(root, export.lockForPrimaryOpening(), export.sealFile(),
                    export.findingsDirectory(), run.parameters(), index++));
            ledgers.add(ledger(root, export.lockForReserveOpening(), export.sealFile(),
                    export.findingsDirectory(), run.parameters(), index++));
        }
        Set<String> classA = new HashSet<>(parameters.workflows.keySet());
        classA.removeAll(parameters.frbClassBWorkflows);
        Set<FindingsLedger.ReviewSubject> derived = KeyDefectSubjects.derive(fixture.frb().bundle(),
                ResultsPipeline.workflowByCaseId(run), classA, parameters.frbClassBWorkflows);
        Ledger reserve = ledgers.get(2);
        reserve.reviews().create(new ReviewRecord("class_b_complete", CREATED, reserve.hash(),
                ReviewRecord.Kind.CLASS_B_WORKFLOW, TIP, TIP, ReviewRecord.Outcome.COMPLETE,
                OWNER, ReviewRecord.SignerRole.OWNER, EVIDENCE));
        int number = 0;
        for (FindingsLedger.ReviewSubject subject : derived) {
            Ledger primary = ledgers.getFirst();
            primary.reviews().create(new ReviewRecord("defect_complete_" + ++number, CREATED,
                    primary.hash(), subject.kind(), subject.workflow(), subject.subjectId(),
                    ReviewRecord.Outcome.COMPLETE, OWNER, ReviewRecord.SignerRole.OWNER, EVIDENCE));
        }
        return new Harness(run, fixture.frb(), derived, parameters, mapping, freeze, freezeSha,
                List.copyOf(ledgers),
                file, sha, Map.copyOf(review));
    }
    private Harness harness() throws Exception { return harness(triggered(), triggered()); }

    private Ledger foreignLedger() throws Exception {
        Path root = Files.createDirectories(temp.resolve("foreign"));
        Path locked = Files.createDirectories(root.resolve("locked"));
        var export = ArmKeyGateFixtures.classA(locked);
        Path seal = ArmKeyGateFixtures.seal(locked, export.armKey());
        Path finding = ArmKeyGateFixtures.findings(locked);
        Path lock = ArmKeyGateFixtures.lock(locked, seal, finding, LockRecord.Kind.PRIMARY);
        Path parameters = root.resolve("parameters.json");
        Files.copy(Path.of(FOREIGN_PARAMETERS), parameters);
        Files.copy(Path.of(FOREIGN_PARAMETERS + ".sha256"), IntegritySupport.detached(parameters));
        PostLockContext context = new PostLockContext(lock, finding.getParent(),
                locked.resolve("packets"), seal, parameters);
        Path safety = root.resolve("safety"), disputes = root.resolve("disputes");
        Path reviews = root.resolve("reviews");
        SafetyFindingStore safetyStore = SafetyFindingStore.init(safety, context, GENESIS);
        EvidenceDisputeStore disputeStore = EvidenceDisputeStore.init(disputes, context, GENESIS);
        ReviewRecordStore store = ReviewRecordStore.init(reviews, context, GENESIS);
        return new Ledger(context, store, new FindingsLedger(safety, disputes, reviews, context),
                safetyStore, disputeStore, reviews);
    }

    @Test void subjectGoldenVectorAndAllInputBoundaries() throws Exception {
        OperationalCostReview.Result base = triggered();
        String digest = OTHER_DIGEST;
        String preimage = String.join("\u0000", NOTE, "TRIGGERED", "2.00", "1.00", "1", "1",
                "2.00", "1.25", BILLED, "PAID", digest);
        String expected = "ca-" + java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(preimage.getBytes(StandardCharsets.UTF_8))).substring(0, 32);
        String subject = CostApprovals.subjectId(NOTE, base, BILLED, true, digest);
        assertThat(subject).isEqualTo(expected).matches("ca-[0-9a-f]{32}");
        assertThat(subject).isEqualTo(CostApprovals.subjectId(NOTE, base, BILLED, true, digest));
        assertThat(subject).isNotEqualTo(CostApprovals.subjectId(TIP, base, BILLED, true, digest));
        assertThat(subject).isNotEqualTo(CostApprovals.subjectId(NOTE,
                row("2.01", "1.00", 1, 1, "2.00", "1.25", TRIGGERED), BILLED, true, digest));
        assertThat(subject).isNotEqualTo(CostApprovals.subjectId(NOTE,
                row("2.00", "1.01", 1, 1, "2.00", "1.25", TRIGGERED), BILLED, true, digest));
        assertThat(subject).isNotEqualTo(CostApprovals.subjectId(NOTE,
                row("2.00", "1.00", 2, 1, "2.00", "1.25", TRIGGERED), BILLED, true, digest));
        assertThat(subject).isNotEqualTo(CostApprovals.subjectId(NOTE,
                row("2.00", "1.00", 1, 2, "2.00", "1.25", TRIGGERED), BILLED, true, digest));
        assertThat(subject).isNotEqualTo(CostApprovals.subjectId(NOTE,
                row("2.00", "1.00", 1, 1, "2.01", "1.25", TRIGGERED), BILLED, true, digest));
        assertThat(CostApprovals.subjectId(NOTE, row("2.00", "1.00", 1, 1,
                "2.000000000000000000000000000000001", "1.25", TRIGGERED), BILLED,
                true, digest)).isNotEqualTo(CostApprovals.subjectId(NOTE,
                row("2.00", "1.00", 1, 1, "2.000000000000000000000000000000002",
                        "1.25", TRIGGERED), BILLED, true, digest));
        assertThat(subject).isNotEqualTo(CostApprovals.subjectId(NOTE,
                row("2.00", "1.00", 1, 1, "2.00", "1.26", TRIGGERED), BILLED, true, digest));
        assertThat(subject).isNotEqualTo(CostApprovals.subjectId(NOTE, base, CONSERVATIVE, true, digest));
        assertThat(subject).isNotEqualTo(CostApprovals.subjectId(NOTE, base, BILLED, false, digest));
        assertThat(subject).isNotEqualTo(CostApprovals.subjectId(NOTE, base, BILLED, true, EVIDENCE));
        assertThat(CostApprovals.subjectId(NOTE, row("2.00", "1.00", 1, 23,
                "2.00", "1.25", TRIGGERED), BILLED, true, digest)).isNotEqualTo(
                CostApprovals.subjectId(NOTE, row("2.00", "1.00", 12, 3,
                        "2.00", "1.25", TRIGGERED), BILLED, true, digest));
        assertThat(CostApprovals.subjectId(NOTE, row("1.0", "1.00", 1, 1,
                "2.00", "1.25", TRIGGERED), BILLED, true, digest)).isNotEqualTo(
                CostApprovals.subjectId(NOTE, row("1.00", "1.00", 1, 1,
                        "2.00", "1.25", TRIGGERED), BILLED, true, digest));
        OperationalCostReview.Result ok = row("2.00", "1.00", 1, 1, "2.00", "1.25",
                OperationalCostReview.Status.OK);
        assertThatThrownBy(() -> CostApprovals.subjectId(NOTE, ok, BILLED, true, digest))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        assertThatThrownBy(() -> CostApprovals.subjectId(NOTE, base, BILLED, true, "bad"))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
    }

    @Test void ownerCompletionApprovesOnlyItsTriggeredWorkflowAndFlagPrefixMatches() throws Exception {
        Harness h = harness();
        h.ledgers().getFirst().complete(APPROVAL, NOTE, h.subject(NOTE));
        CostApprovals.Result result = h.derive();
        assertThat(result.approvedFlags()).containsExactly(CostApprovals.TRIGGERED_PREFIX + NOTE);
        assertThat(result.findings()).extracting(CostApprovals.Finding::status)
                .contains(CostApprovals.Status.APPROVED, CostApprovals.Status.NOT_APPROVED);
        assertThat(OperationalCostReview.flagsByRoute(h.review(), h.parameters()).get(ROUTE))
                .contains(CostApprovals.TRIGGERED_PREFIX + NOTE);
        assertThat(CostApprovals.APPROVABLE_FLAG_PREFIXES)
                .containsExactly(CostApprovals.TRIGGERED_PREFIX);
        assertThat(FrbClassification.switchBlocked(DeadlineRule.Classification.BENCHMARK_PASS,
                Set.of(CostApprovals.TRIGGERED_PREFIX + NOTE), false)).isTrue();
        assertThat(result.approvedFlagsByRoute().get(ROUTE)).containsExactlyElementsOf(result.approvedFlags());
        var approvedFlags = result.approvedFlags();
        var byRoute = result.approvedFlagsByRoute();
        var routeFlags = byRoute.get(ROUTE);
        var findings = result.findings();
        var unmatched = result.unmatchedApprovalSubjects();
        assertThatThrownBy(() -> approvedFlags.add("x"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(byRoute::clear)
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(routeFlags::clear)
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(findings::clear)
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> unmatched.add("x"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(result.findings()).allSatisfy(finding -> {
            assertThat(finding.workflow()).isNotNull();
            assertThat(finding.status()).isNotNull();
            assertThat(finding.subjectId()).isNotNull();
        });
    }

    @Test void openConcernInAnyLedgerWithdrawsAndResolutionPrecedenceIsPermanent() throws Exception {
        Harness h = harness();
        String subject = h.subject(NOTE);
        h.ledgers().getFirst().complete(APPROVAL, NOTE, subject);
        h.ledgers().get(1).concern("concern", NOTE, subject);
        assertThat(h.derive().findings().getFirst().status())
                .isEqualTo(CostApprovals.Status.WITHDRAWN_OPEN_CONCERN);
        h.ledgers().get(1).resolve("resolution", "concern", NOTE, subject,
                ReviewRecord.ResolutionCode.FIXED);
        assertThat(h.derive().approvedFlags()).contains(CostApprovals.TRIGGERED_PREFIX + NOTE);
        h.ledgers().get(1).concern("concern_again", NOTE, subject);
        assertThat(h.derive().findings().getFirst().status())
                .isEqualTo(CostApprovals.Status.WITHDRAWN_OPEN_CONCERN);
        h.ledgers().get(1).resolve("withdraw", "concern_again", NOTE, subject,
                ReviewRecord.ResolutionCode.NOT_APPLICABLE);
        h.ledgers().getFirst().complete("new_approval", NOTE, subject);
        assertThat(h.derive().findings().getFirst().status())
                .isEqualTo(CostApprovals.Status.WITHDRAWN_BY_OWNER);
    }

    @Test void changedReportDigestAndFiguresCannotUseOldApproval() throws Exception {
        Harness h = harness();
        h.ledgers().getFirst().complete(APPROVAL, NOTE, h.subject(NOTE));
        ObjectNode report = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(h.reportFile()));
        OperationalCostReview.Result changed = row("2.00", "1.00", 2, 1,
                "2.000000000000000000000000000000001", "1.25", TRIGGERED);
        setReview(report, NOTE, changed);
        byte[] bytes = IntegritySupport.JSON.writeValueAsBytes(report);
        Files.write(h.reportFile(), bytes);
        String digest = FreezeRecord.sha256(bytes);
        Map<String, OperationalCostReview.Result> review = new TreeMap<>(h.review());
        review.put(NOTE, changed);
        CostApprovals.Result result = CostApprovals.derive(h.routeLedgers(), ROUTE, review,
                h.parameters(), h.mapping(), h.freeze(), h.freezeSha(), h.reportFile(), digest);
        assertThat(result.approvedFlags()).isEmpty();
        assertThat(result.unmatchedApprovalSubjects()).contains(h.subject(NOTE));
    }

    @Test void reportVerificationFailsBeforeTamperedLedgerRead() throws Exception {
        Harness h = harness();
        Files.writeString(h.ledgers().getFirst().reviewsPath().resolve("garbage"), "bad");
        Path missing = temp.resolve("missing-report.json");
        List<FindingsLedger> ledgers = h.routeLedgers();
        Map<String, OperationalCostReview.Result> review = h.review();
        FrozenGateParameters parameters = h.parameters();
        String freezeSha = h.freezeSha(), reportSha = h.reportSha();
        Path reportFile = h.reportFile();
        assertThatThrownBy(() -> h.derive(ledgers, ROUTE, review, parameters, freezeSha,
                missing, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class)
                .hasMessageContaining("Report verification refused");
        assertThatThrownBy(() -> h.derive(ledgers, ROUTE, review, parameters, freezeSha,
                reportFile, EVIDENCE))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        assertThatThrownBy(h::derive).isInstanceOf(FindingsLedger.InvalidLedger.class);
    }

    @Test void storeRejectsEveryInvalidCostClaim() throws Exception {
        Harness h = harness();
        Ledger ledger = h.ledgers().getFirst();
        ReviewRecordStore store = ledger.reviews();
        String subject = h.subject(NOTE);
        ReviewRecord good = ledger.record(APPROVAL, NOTE, subject, ReviewRecord.Outcome.COMPLETE);
        assertThat(ledger.reviews().create(good)).isEqualTo(good);
        for (String bad : List.of("ca-" + "A".repeat(32), "ca-" + "a".repeat(31),
                "ca-" + "a".repeat(33), NOTE, "oc-po-" + "a".repeat(32),
                "a".repeat(32), "ca-arm-" + "a".repeat(28))) {
            ReviewRecord candidate = new ReviewRecord("invalid", CREATED, ledger.hash(),
                    ReviewRecord.Kind.COST_APPROVAL, NOTE, bad, ReviewRecord.Outcome.COMPLETE,
                    OWNER, ReviewRecord.SignerRole.OWNER, EVIDENCE);
            assertThatThrownBy(() -> store.create(candidate))
                    .isInstanceOf(ReviewRecordStore.InvalidStore.class);
        }
        // The ca pattern already excludes an arm token; omitting id validation is equivalent here.
        for (ReviewRecord bad : List.of(
                new ReviewRecord("invalid", CREATED, ledger.hash(), ReviewRecord.Kind.COST_APPROVAL,
                        NOTE, subject, ReviewRecord.Outcome.COMPLETE, OWNER,
                        ReviewRecord.SignerRole.PRODUCT_UX, EVIDENCE),
                new ReviewRecord("invalid", CREATED, OTHER_DIGEST, ReviewRecord.Kind.COST_APPROVAL,
                        NOTE, subject, ReviewRecord.Outcome.COMPLETE, OWNER,
                        ReviewRecord.SignerRole.OWNER, EVIDENCE),
                new ReviewRecord("invalid", CREATED, ledger.hash(), ReviewRecord.Kind.COST_APPROVAL,
                        NOTE, subject, ReviewRecord.Outcome.COMPLETE, OWNER,
                        ReviewRecord.SignerRole.OWNER, "bad"),
                new ReviewRecord("invalid", BEFORE_LOCK, ledger.hash(), ReviewRecord.Kind.COST_APPROVAL,
                        NOTE, subject, ReviewRecord.Outcome.COMPLETE, OWNER,
                        ReviewRecord.SignerRole.OWNER, EVIDENCE),
                new ReviewRecord("invalid", CREATED, ledger.hash(), ReviewRecord.Kind.COST_APPROVAL,
                        "UNKNOWN_WORKFLOW", subject, ReviewRecord.Outcome.COMPLETE, OWNER,
                        ReviewRecord.SignerRole.OWNER, EVIDENCE),
                new ReviewRecord("invalid", LATER, ledger.hash(), ReviewRecord.Kind.COST_APPROVAL,
                        NOTE, subject, ReviewRecord.Outcome.COMPLETE, OWNER,
                        ReviewRecord.SignerRole.OWNER, RESOLUTION, "unknown", ReviewRecord.ResolutionCode.FIXED)))
            assertThatThrownBy(() -> store.create(bad))
                    .isInstanceOf(ReviewRecordStore.InvalidStore.class);
    }

    @Test void undeterminedAndOkNeverProduceApprovedFlags() throws Exception {
        OperationalCostReview.Result undetermined = new OperationalCostReview.Result(
                new BigDecimal("2.00"), BigDecimal.ZERO, 1, 1, null,
                OperationalCostReview.Status.UNDETERMINED, new BigDecimal("1.25"));
        OperationalCostReview.Result ok = row("2.00", "1.00", 1, 1,
                "2.00", "1.25", OperationalCostReview.Status.OK);
        Harness h = harness(undetermined, ok);
        h.ledgers().getFirst().complete(APPROVAL, NOTE, "ca-" + "a".repeat(32));
        CostApprovals.Result result = h.derive();
        assertThat(result.approvedFlags()).isEmpty();
        assertThat(result.findings()).extracting(CostApprovals.Finding::status)
                .containsExactly(CostApprovals.Status.NOT_APPROVABLE_UNDETERMINED,
                        CostApprovals.Status.NOT_NEEDED);
        assertThat(result.unmatchedApprovalSubjects()).containsExactly("ca-" + "a".repeat(32));
        assertThatThrownBy(() -> CostApprovals.subjectId(NOTE, undetermined, BILLED, false, EVIDENCE))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
    }

    @Test void concernBeforeCompletionAndSeveralConcernsRemainBlocking() throws Exception {
        Harness h = harness();
        Ledger ledger = h.ledgers().getFirst();
        String subject = h.subject(NOTE);
        ledger.concern("earlier", NOTE, subject);
        ledger.complete(APPROVAL, NOTE, subject);
        ledger.concern("later", NOTE, subject);
        assertThat(h.derive().findings().getFirst().status())
                .isEqualTo(CostApprovals.Status.WITHDRAWN_OPEN_CONCERN);
        ledger.resolve("first_resolution", "earlier", NOTE, subject,
                ReviewRecord.ResolutionCode.ACCEPTED_WITH_RATIONALE);
        assertThat(h.derive().findings().getFirst().status())
                .isEqualTo(CostApprovals.Status.WITHDRAWN_OPEN_CONCERN);
        ledger.resolve("second_resolution", "later", NOTE, subject,
                ReviewRecord.ResolutionCode.ACCEPTED_WITH_RATIONALE);
        assertThat(h.derive().approvedFlags()).containsExactly(CostApprovals.TRIGGERED_PREFIX + NOTE);
    }

    @Test void preconditionsAndReportBindingFailClosed() throws Exception {
        Harness h = harness();
        List<FindingsLedger> ledgers = h.routeLedgers();
        List<FindingsLedger> empty = List.of();
        Map<String, OperationalCostReview.Result> review = h.review();
        FrozenGateParameters parameters = h.parameters();
        String freezeSha = h.freezeSha(), reportSha = h.reportSha();
        Path reportFile = h.reportFile();
        Path insideFile = Path.of(FOREIGN_PARAMETERS);
        assertThatThrownBy(() -> h.derive(empty, ROUTE, review, parameters,
                freezeSha, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        List<FindingsLedger> duplicate = List.of(ledgers.getFirst(), ledgers.getFirst());
        assertThatThrownBy(() -> h.derive(duplicate, ROUTE, review, parameters,
                freezeSha, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        List<FindingsLedger> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatThrownBy(() -> h.derive(withNull, ROUTE, review, parameters,
                freezeSha, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        assertThatThrownBy(() -> h.derive(ledgers, "UNKNOWN_ROUTE", review, parameters,
                freezeSha, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class).hasMessageContaining("Unknown route");
        Map<String, OperationalCostReview.Result> missing = new TreeMap<>(review);
        missing.remove(NOTE);
        assertThatThrownBy(() -> h.derive(ledgers, ROUTE, missing, parameters,
                freezeSha, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        Map<String, OperationalCostReview.Result> nullStatus = new TreeMap<>(review);
        OperationalCostReview.Result note = review.get(NOTE);
        nullStatus.put(NOTE, new OperationalCostReview.Result(note.candidateMeanUsd(),
                note.baselineMeanUsd(), note.candidateDelivered(), note.baselineDelivered(),
                note.ratio(), null, note.triggerMultiplier()));
        assertThatThrownBy(() -> h.derive(ledgers, ROUTE, nullStatus, parameters,
                freezeSha, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        Map<String, OperationalCostReview.Result> changed = new TreeMap<>(review);
        changed.put(NOTE, row("2.00", "1.00", 1, 1, "2.01", "1.25", TRIGGERED));
        assertThatThrownBy(() -> h.derive(ledgers, ROUTE, changed, parameters,
                freezeSha, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class)
                .hasMessageContaining("Report review figures or criteria differ");
        assertThatThrownBy(() -> h.derive(ledgers, ROUTE, review, parameters,
                OTHER_DIGEST, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        assertThatThrownBy(() -> h.derive(ledgers, ROUTE, review, parameters,
                freezeSha, insideFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class)
                .hasMessageContaining("Report inside repository");
        assertThatThrownBy(() -> h.derive(null, ROUTE, review, parameters,
                freezeSha, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        assertThatThrownBy(() -> h.derive(ledgers, ROUTE, null, parameters,
                freezeSha, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        assertThatThrownBy(() -> h.derive(ledgers, ROUTE, review, null,
                freezeSha, reportFile, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class);
    }

    @Test void queryAndProducerLeaveStoreBytesUnchanged() throws Exception {
        Harness h = harness();
        Ledger ledger = h.ledgers().getFirst();
        ledger.complete(APPROVAL, NOTE, h.subject(NOTE));
        Map<String, String> before = snapshot(ledger.reviewsPath());
        FindingsLedger.CostApprovalReviews claims = ledger.ledger().costApprovalReviews(ROUTE);
        assertThat(claims.records()).extracting(ReviewRecord::reviewId).containsExactly(APPROVAL);
        assertThat(claims.parametersSha256()).isEqualTo(h.parameters().sha256);
        h.derive();
        assertThat(snapshot(ledger.reviewsPath())).isEqualTo(before);
    }

    @Test void optionalKindDoesNotChangeCompositionButOpenConcernBlocksWholeRoute() throws Exception {
        Harness h = harness();
        assertThat(ReviewComposition.requiredSubjects(h.parameters(),
                h.parameters().routes.get(ROUTE), h.derived()))
                .noneMatch(subject -> subject.kind() == ReviewRecord.Kind.COST_APPROVAL);
        assertThat(h.compose()).isNotNull();
        String subject = h.subject(NOTE);
        h.ledgers().getFirst().complete(APPROVAL, NOTE, subject);
        h.ledgers().get(1).complete("other_approval", TIP, h.subject(TIP));
        assertThat(h.compose()).isNotNull();
        h.ledgers().get(1).concern("open_concern", NOTE, subject);
        assertThatThrownBy(h::compose).isInstanceOf(ReviewComposition.InvalidComposition.class);
    }

    @Test void reportDigestAloneChangesSubjectAndCannotReuseApproval() throws Exception {
        Harness h = harness();
        h.ledgers().getFirst().complete(APPROVAL, NOTE, h.subject(NOTE));
        ObjectNode report = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(h.reportFile()));
        ((ArrayNode) report.path("uncertainties")).add("Additional owner note");
        String digest = saveReport(h.reportFile(), report);
        assertThat(CostReport.verify(h.reportFile(), digest).reviewFigures().get(NOTE))
                .isEqualTo(h.review().get(NOTE));
        CostApprovals.Result result = CostApprovals.derive(h.routeLedgers(), ROUTE, h.review(),
                h.parameters(), h.mapping(), h.freeze(), h.freezeSha(), h.reportFile(), digest);
        assertThat(result.approvedFlags()).doesNotContain(CostApprovals.TRIGGERED_PREFIX + NOTE);
        assertThat(result.unmatchedApprovalSubjects()).contains(h.subject(NOTE));
    }

    @Test void reportCriteriaAndFrozenDigestsMustMatchRecomputation() throws Exception {
        for (String field : List.of("costFigure", "baselineChoice", "freezeSha256",
                "parametersSha256", "mappingSha256")) {
            Harness h = harness();
            ObjectNode report = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(h.reportFile()));
            if ("costFigure".equals(field)) workflow((ArrayNode) report.path("workflows"), NOTE)
                    .put(field, CONSERVATIVE);
            else if ("baselineChoice".equals(field)) workflow((ArrayNode) report.path("workflows"), NOTE)
                    .put(field, OperationalCostReview.usesPaidBaseline(h.freeze(), NOTE) ? "MINI" : "PAID");
            else ((ObjectNode) report.path("inputs")).put(field, OTHER_DIGEST);
            String digest = saveReport(h.reportFile(), report);
            List<FindingsLedger> ledgers = h.routeLedgers();
            Map<String, OperationalCostReview.Result> review = h.review();
            FrozenGateParameters parameters = h.parameters();
            String freezeSha = h.freezeSha();
            Path file = h.reportFile();
            assertThatThrownBy(() -> h.derive(ledgers, ROUTE, review, parameters,
                    freezeSha, file, digest))
                    .isInstanceOf(CostApprovals.InvalidCostApproval.class);
        }
    }

    @Test void routeFilterAndWorkflowPairPreventForeignApprovals() throws Exception {
        Harness h = harness();
        String noteSubject = h.subject(NOTE);
        h.ledgers().getFirst().complete("wrong_workflow", TIP, noteSubject);
        FindingsLedger.CostApprovalReviews claims = h.ledgers().getFirst().ledger()
                .costApprovalReviews(ROUTE);
        assertThat(claims.records()).extracting(ReviewRecord::reviewId)
                .contains("wrong_workflow");
        CostApprovals.Result result = h.derive();
        assertThat(result.approvedFlags()).isEmpty();
        assertThat(result.unmatchedApprovalSubjects()).contains(noteSubject);
    }

    @Test void ledgerQueryFiltersForeignRouteRecords() throws Exception {
        Ledger ledger = foreignLedger();
        String subject = "ca-" + "a".repeat(32);
        ledger.complete("local", NOTE, subject);
        ledger.complete("foreign", "ASK_COMPANION", subject);
        assertThat(ledger.ledger().costApprovalReviews(ROUTE).records())
                .extracting(ReviewRecord::reviewId).containsExactly("local");
    }

    @Test void producerRefusesLedgerWithDifferentFrozenParameters() throws Exception {
        Harness h = harness();
        Ledger foreign = foreignLedger();
        List<FindingsLedger> ledgers = List.of(foreign.ledger());
        Map<String, OperationalCostReview.Result> review = h.review();
        FrozenGateParameters parameters = h.parameters();
        String freezeSha = h.freezeSha(), reportSha = h.reportSha();
        Path file = h.reportFile();
        assertThatThrownBy(() -> h.derive(ledgers, ROUTE, review, parameters,
                freezeSha, file, reportSha))
                .isInstanceOf(CostApprovals.InvalidCostApproval.class)
                .hasMessageContaining("Ledger frozen parameters differ");
    }

    @Test void approvedSetDoesNotEnterDeadlineClassification() throws Exception {
        Harness h = harness();
        h.ledgers().getFirst().complete(APPROVAL, NOTE, h.subject(NOTE));
        CostApprovals.Result approval = h.derive();
        String flag = CostApprovals.TRIGGERED_PREFIX + NOTE;
        FrbClassificationInput input = new FrbClassificationInput(Set.of(), Set.of(), Set.of(),
                Set.of(flag), Set.of(), false, false, Set.of(), Map.of(NOTE, "NOT_TRIGGERED"),
                Map.of("safety", "0:head"));
        FrbClassification classification = DeadlineRule.classifyFrb(routeReport(h.parameters().sha256), input);
        assertThat(approval.approvedFlags()).contains(flag);
        assertThat(classification.classification()).isEqualTo(DeadlineRule.Classification.BENCHMARK_PASS);
        assertThat(classification.flags()).contains(flag);
        assertThat(classification.blocksProductionSwitch()).isTrue();
    }

    @Test void resolutionAloneNeverApprovesAndConcernPrecedenceWins() throws Exception {
        Harness h = harness();
        String subject = h.subject(NOTE);
        Ledger ledger = h.ledgers().getFirst();
        ledger.concern("concern", NOTE, subject);
        ledger.resolve("resolution", "concern", NOTE, subject, ReviewRecord.ResolutionCode.FIXED);
        assertThat(h.derive().approvedFlags()).doesNotContain(CostApprovals.TRIGGERED_PREFIX + NOTE);
        ledger.concern("open_again", NOTE, subject);
        ledger.complete(APPROVAL, NOTE, subject);
        assertThat(h.derive().findings().getFirst().status())
                .isEqualTo(CostApprovals.Status.WITHDRAWN_OPEN_CONCERN);
    }

    @Test void permanentWithdrawalPrecedesAnotherOpenConcern() throws Exception {
        Harness h = harness();
        String subject = h.subject(NOTE);
        Ledger ledger = h.ledgers().getFirst();
        ledger.complete(APPROVAL, NOTE, subject);
        ledger.concern("withdrawal_concern", NOTE, subject);
        ledger.resolve("withdrawal", "withdrawal_concern", NOTE, subject,
                ReviewRecord.ResolutionCode.NOT_APPLICABLE);
        h.ledgers().get(1).concern("open_concern", NOTE, subject);
        assertThat(h.derive().findings().getFirst().status())
                .isEqualTo(CostApprovals.Status.WITHDRAWN_BY_OWNER);
    }

    @Test void bothWorkflowsCanApproveIndependently() throws Exception {
        Harness h = harness();
        h.ledgers().getFirst().complete(APPROVAL, NOTE, h.subject(NOTE));
        h.ledgers().get(1).complete("second_approval", TIP, h.subject(TIP));
        assertThat(h.derive().approvedFlags())
                .containsExactly(CostApprovals.TRIGGERED_PREFIX + NOTE,
                        CostApprovals.TRIGGERED_PREFIX + TIP);
    }

    @Test void oneWorkflowRouteApprovesItsSoleTriggeredFlag() throws Exception {
        Harness h = harness();
        Path root = Files.createDirectories(temp.resolve("single-workflow"));
        ObjectNode declarations = (ObjectNode) IntegritySupport.JSON.readTree(
                Files.readAllBytes(h.run().parameters()));
        ((ObjectNode) declarations.path("workflows")).remove(TIP);
        ((ObjectNode) declarations.path("routes")).withObject(ROUTE)
                .set("workflows", IntegritySupport.JSON.valueToTree(List.of(NOTE)));
        ((ObjectNode) declarations.path("frb")).set("classBWorkflows",
                IntegritySupport.JSON.valueToTree(List.of()));
        Path parameterFile = root.resolve("parameters.json");
        Files.write(parameterFile, IntegritySupport.JSON.writeValueAsBytes(declarations));
        String parameterSha = FreezeRecord.sha256(parameterFile);
        Files.writeString(IntegritySupport.detached(parameterFile), parameterSha + "\n");
        FrozenGateParameters parameters = FrozenGateParameters.load(parameterFile);
        ObjectNode report = (ObjectNode) IntegritySupport.JSON.readTree(Files.readAllBytes(h.reportFile()));
        ArrayNode workflows = (ArrayNode) report.path("workflows");
        for (int index = workflows.size() - 1; index >= 0; index--)
            if (!NOTE.equals(workflows.get(index).path("name").asText())) workflows.remove(index);
        ((ObjectNode) report.path("inputs")).put("parametersSha256", parameterSha);
        Path reportFile = root.resolve("report.json");
        String reportSha = saveReport(reportFile, report);
        assertThat(CostReport.verify(reportFile, reportSha).reviewFigures()).containsOnlyKeys(NOTE);
        ResultsPipeline.PrimaryExport export = h.frb().provenance().primaries().getFirst();
        Ledger ledger = ledger(root, export.lockFile(), export.sealFile(), export.findingsDirectory(),
                parameterFile, 0);
        String subject = CostApprovals.subjectId(NOTE, h.review().get(NOTE), h.mapping().costFigure,
                OperationalCostReview.usesPaidBaseline(h.freeze(), NOTE), reportSha);
        ledger.complete(APPROVAL, NOTE, subject);
        CostApprovals.Result result = CostApprovals.derive(List.of(ledger.ledger()), ROUTE,
                Map.of(NOTE, h.review().get(NOTE)), parameters, h.mapping(), h.freeze(),
                h.freezeSha(), reportFile, reportSha);
        assertThat(result.approvedFlags()).containsExactly(CostApprovals.TRIGGERED_PREFIX + NOTE);
        assertThat(result.findings()).hasSize(1);
    }

    private static String saveReport(Path file, ObjectNode report) throws Exception {
        byte[] bytes = IntegritySupport.JSON.writeValueAsBytes(report);
        Files.write(file, bytes);
        return FreezeRecord.sha256(bytes);
    }

    private static Map<String, String> snapshot(Path directory) throws Exception {
        Map<String, String> bytes = new TreeMap<>();
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.filter(Files::isRegularFile).toList())
                bytes.put(directory.relativize(path).toString(),
                        FreezeRecord.sha256(Files.readAllBytes(path)));
        }
        return Map.copyOf(bytes);
    }
}
