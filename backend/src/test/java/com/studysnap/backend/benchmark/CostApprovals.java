package com.studysnap.backend.benchmark;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Derives owner claims for the closed approvable set, {@link #TRIGGERED_PREFIX} only. This is a
 * producer: nothing consumes its result yet, so a triggered flag still blocks until
 * COST-APPROVAL-2. An approval cannot change a quality result, classification or tier; it can
 * affect only the exact TRIGGERED cost flag. A stored OWNER role is a claim, not authentication.
 * The record evidence digest has syntax validation only; the subject binds the exact verified
 * financial report digest. The caller must supply the review results of the same run, recomputed
 * from its operational cost review. The report's exact figure strings must equal those results,
 * including decimal scale. This class does not verify the review against receipts.
 *
 * The caller must supply every provenance ledger of the composition; completeness is unknowable
 * here. The pseudonym omits run, arm, route and parameter ids: the verified lock and exact figures
 * bind a claim, so identical figures could carry to another evidence set. NOT_APPLICABLE means
 * the approval is withdrawn permanently for these exact figures, rather than that the concern
 * was dismissed. A later run with changed figures has a different subject.
 */
final class CostApprovals {
    static final String TRIGGERED_PREFIX = "COST_REVIEW_TRIGGERED:";
    static final Set<String> APPROVABLE_FLAG_PREFIXES = Set.of(TRIGGERED_PREFIX);
    private static final String SUBJECT_PREFIX = "ca-";
    private static final String SEPARATOR = "\u0000";
    private static final String NULL_FIGURE = "null";
    private static final String PAID = "PAID";
    private static final String MINI = "MINI";
    private CostApprovals() {}

    static final class InvalidCostApproval extends RuntimeException {
        InvalidCostApproval(String message) { super(message); }
        InvalidCostApproval(String message, Throwable cause) { super(message, cause); }
    }
    enum Status { APPROVED, NOT_APPROVED, WITHDRAWN_OPEN_CONCERN, WITHDRAWN_BY_OWNER,
        NOT_APPROVABLE_UNDETERMINED, NOT_NEEDED }
    record Finding(String workflow, Status status, String subjectId, String reviewIdOrNull) {}
    record Result(SortedSet<String> approvedFlags, Map<String, SortedSet<String>> approvedFlagsByRoute,
                  List<Finding> findings, SortedSet<String> unmatchedApprovalSubjects) {
        Result {
            if (approvedFlags == null || approvedFlagsByRoute == null || findings == null
                    || unmatchedApprovalSubjects == null
                    || findings.stream().anyMatch(finding -> finding == null || finding.workflow() == null
                            || finding.status() == null || finding.subjectId() == null)
                    || approvedFlags.stream().anyMatch(value -> value == null)
                    || unmatchedApprovalSubjects.stream().anyMatch(value -> value == null))
                throw new InvalidCostApproval("Null approval result");
            approvedFlags = Collections.unmodifiableSortedSet(new TreeSet<>(approvedFlags));
            Map<String, SortedSet<String>> copy = new TreeMap<>();
            approvedFlagsByRoute.forEach((route, flags) -> {
                if (route == null || flags == null || flags.stream().anyMatch(value -> value == null))
                    throw new InvalidCostApproval("Null route flag");
                copy.put(route, Collections.unmodifiableSortedSet(new TreeSet<>(flags)));
            });
            approvedFlagsByRoute = Collections.unmodifiableMap(copy);
            findings = List.copyOf(findings);
            unmatchedApprovalSubjects = Collections.unmodifiableSortedSet(
                    new TreeSet<>(unmatchedApprovalSubjects));
        }
    }

    static String subjectId(String workflow, OperationalCostReview.Result result,
            String costFigure, boolean paidBaseline, String reportSha256) {
        if (workflow == null || workflow.isBlank() || result == null
                || result.status() != OperationalCostReview.Status.TRIGGERED
                || costFigure == null || costFigure.isBlank() || !IntegritySupport.digest(reportSha256))
            throw new InvalidCostApproval("Triggered result, criteria and report digest required");
        String preimage = String.join(SEPARATOR, workflow, result.status().name(),
                decimal(result.candidateMeanUsd()), decimal(result.baselineMeanUsd()),
                Integer.toString(result.candidateDelivered()), Integer.toString(result.baselineDelivered()),
                decimal(result.ratio()), decimal(result.triggerMultiplier()), costFigure,
                paidBaseline ? PAID : MINI, reportSha256);
        try {
            String subject = SUBJECT_PREFIX + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(preimage.getBytes(StandardCharsets.UTF_8))).substring(0, 32);
            PostLockContext.id(subject);
            return subject;
        } catch (NoSuchAlgorithmException exception) {
            throw new InvalidCostApproval("SHA-256 unavailable", exception);
        }
    }
    private static String decimal(BigDecimal value) {
        return value == null ? NULL_FIGURE : value.toPlainString();
    }

    static Result derive(List<FindingsLedger> routeLedgers, String route,
            Map<String, OperationalCostReview.Result> review, FrozenGateParameters parameters,
            EvidenceMapping mapping, FreezeRecord freeze, String freezeSha256,
            Path reportFile, String reportSha256) {
        if (routeLedgers == null || routeLedgers.isEmpty()
                || routeLedgers.stream().anyMatch(ledger -> ledger == null)
                || new HashSet<>(routeLedgers).size() != routeLedgers.size()
                || review == null || parameters == null || mapping == null || freeze == null
                || !IntegritySupport.digest(freezeSha256))
            throw new InvalidCostApproval("Distinct ledgers, review and frozen criteria required");
        if (route == null) throw new InvalidCostApproval("Unknown route");
        FrozenGateParameters.Route declaration = parameters.routes.get(route);
        if (declaration == null) throw new InvalidCostApproval("Unknown route");
        for (String workflow : declaration.workflows()) {
            OperationalCostReview.Result result = review.get(workflow);
            if (result == null || result.status() == null)
                throw new InvalidCostApproval("Missing review result for route workflow");
        }
        CostReport.Verified verified;
        try { verified = CostReport.verify(reportFile, reportSha256); }
        catch (CostReport.InvalidCostReportInput exception) {
            throw new InvalidCostApproval("Report verification refused: " + exception.getMessage(), exception);
        }
        if (!freezeSha256.equals(verified.freezeSha256())
                || !parameters.sha256.equals(verified.parametersSha256())
                || !mapping.sha256.equals(verified.mappingSha256()))
            throw new InvalidCostApproval("Report frozen input digests differ");
        for (String workflow : declaration.workflows()) {
            String baseline = OperationalCostReview.usesPaidBaseline(freeze, workflow) ? PAID : MINI;
            if (!review.get(workflow).equals(verified.reviewFigures().get(workflow))
                    || !mapping.costFigure.equals(verified.costFigureByWorkflow().get(workflow))
                    || !baseline.equals(verified.baselineChoiceByWorkflow().get(workflow)))
                throw new InvalidCostApproval("Report review figures or criteria differ");
        }
        Map<String, String> subjects = new HashMap<>();
        for (String workflow : declaration.workflows()) {
            OperationalCostReview.Result result = review.get(workflow);
            if (result.status() == OperationalCostReview.Status.TRIGGERED)
                subjects.put(workflow, subjectId(workflow, result, mapping.costFigure,
                        OperationalCostReview.usesPaidBaseline(freeze, workflow), reportSha256));
        }
        Map<String, ReviewRecord> completions = new HashMap<>();
        Set<String> open = new HashSet<>();
        Set<String> withdrawn = new HashSet<>();
        SortedSet<String> unmatched = new TreeSet<>();
        for (FindingsLedger ledger : routeLedgers) {
            FindingsLedger.CostApprovalReviews claims = ledger.costApprovalReviews(route);
            if (!parameters.sha256.equals(claims.parametersSha256()))
                throw new InvalidCostApproval("Ledger frozen parameters differ");
            for (ReviewRecord record : claims.records()) {
                if (record.outcome() != ReviewRecord.Outcome.COMPLETE || record.supersedes() != null)
                    continue;
                if (!record.subjectId().equals(subjects.get(record.workflow())))
                    unmatched.add(record.subjectId());
                else if (record.kind() == ReviewRecord.Kind.COST_APPROVAL
                        && record.signerRole() == ReviewRecord.SignerRole.OWNER)
                    completions.putIfAbsent(record.workflow(), record);
            }
            for (FindingsLedger.ReviewSubject subject : claims.openSubjects())
                if (subject.subjectId().equals(subjects.get(subject.workflow())))
                    open.add(subject.workflow());
            for (FindingsLedger.ResolvedOperationalConcern resolved : claims.resolvedConcerns())
                if (resolved.resolutionCode() == ReviewRecord.ResolutionCode.NOT_APPLICABLE
                        && resolved.subject().subjectId().equals(subjects.get(resolved.subject().workflow())))
                    withdrawn.add(resolved.subject().workflow());
        }
        SortedSet<String> approved = new TreeSet<>();
        List<Finding> findings = new ArrayList<>();
        for (String workflow : declaration.workflows()) {
            OperationalCostReview.Status cost = review.get(workflow).status();
            Status status;
            if (cost == OperationalCostReview.Status.OK) status = Status.NOT_NEEDED;
            else if (cost == OperationalCostReview.Status.UNDETERMINED)
                status = Status.NOT_APPROVABLE_UNDETERMINED;
            else if (withdrawn.contains(workflow)) status = Status.WITHDRAWN_BY_OWNER;
            else if (open.contains(workflow)) status = Status.WITHDRAWN_OPEN_CONCERN;
            else if (completions.containsKey(workflow)) status = Status.APPROVED;
            else status = Status.NOT_APPROVED;
            if (status == Status.APPROVED) approved.add(TRIGGERED_PREFIX + workflow);
            findings.add(new Finding(workflow, status, subjects.getOrDefault(workflow, ""),
                    status == Status.APPROVED ? completions.get(workflow).reviewId() : null));
        }
        return new Result(approved, Map.of(route, approved), findings, unmatched);
    }
}
