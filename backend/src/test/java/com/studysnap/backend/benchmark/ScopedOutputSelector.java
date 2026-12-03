package com.studysnap.backend.benchmark;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Selects one frozen case's usable original or first usable T1 repeat. */
final class ScopedOutputSelector {
    private static final String RECHECK_OUTPUT = "delivered-outputs.jsonl";
    private ScopedOutputSelector() {}

    static DeliveredOutputs.Line select(Stage1Receipt receipt, Path deliveredPath,
            RecheckReceipt rechecks, Path recheckDirectory, String caseId, String workflow,
            String manifestRowSha256, int required) {
        if (rechecks != null && (!Objects.equals(receipt.arm(), rechecks.arm())
                || !Objects.equals(receipt.freezeSha256(), rechecks.freezeSha256())
                || !Objects.equals(receipt.head(), rechecks.head())
                || !Objects.equals(receipt.caseSetSha256(), rechecks.caseSetSha256())
                || !Objects.equals(receipt.model(), rechecks.model())))
            throw new DeliveredOutputs.InvalidOutput("Recheck receipt identity differs from original");
        Stage1Receipt.CaseRow row = receipt.cases().stream()
                .filter(item -> caseId.equals(item.id())).findFirst().orElse(null);
        if (row == null) return null;
        if (!Objects.equals(workflow, row.workflow())
                || !Objects.equals(manifestRowSha256, row.manifestRowSha256()))
            throw new DeliveredOutputs.InvalidOutput("Receipt row differs from frozen manifest: " + caseId);
        List<DeliveredOutputs.Line> originals = DeliveredOutputs.read(deliveredPath, receipt);
        DeliveredOutputs.Line original = originals.stream()
                .filter(item -> caseId.equals(item.caseId())).findFirst().orElse(null);
        if (row.state() == CaseArmOutcome.State.COMPLETE && row.finalSuccess()
                && structurallyComplete(original, required)) return original;
        if (row.state() != CaseArmOutcome.State.FAILED || rechecks == null || recheckDirectory == null)
            return null;
        RecheckReceipt.Case item = rechecks.cases().stream()
                .filter(value -> caseId.equals(value.caseId())).findFirst().orElse(null);
        if (item == null) return null;
        if (!Objects.equals(item.originalFailureClass(), row.failureClass()))
            throw new DeliveredOutputs.InvalidOutput("Recheck original failure differs: " + caseId);
        List<DeliveredOutputs.Line> repeatLines = new ArrayList<>();
        for (RecheckReceipt.Repeat repeat : item.repeats()) {
            Path path = recheckDirectory.resolve(caseId).resolve("recheck-" + repeat.recheckIndex())
                    .resolve(RECHECK_OUTPUT);
            DeliveredOutputs.Line line = DeliveredOutputs.readRecheck(path, rechecks, item, repeat);
            if (!Objects.equals(line.manifestRowSha256(), row.manifestRowSha256())
                    || !Objects.equals(line.workflow(), row.workflow()))
                throw new DeliveredOutputs.InvalidOutput("Recheck row differs from frozen manifest: " + caseId);
            if (!Objects.equals(line.failureClass(), repeat.finalFailureClass())
                    || repeat.finalFailureClass() == null && line.state() != CaseArmOutcome.State.COMPLETE
                    || repeat.finalFailureClass() != null && line.state() == CaseArmOutcome.State.COMPLETE)
                throw new DeliveredOutputs.InvalidOutput("Recheck outcome differs from delivered evidence: " + caseId);
            repeatLines.add(line);
        }
        for (int index = 0; index < item.repeats().size(); index++) {
            RecheckReceipt.Repeat repeat = item.repeats().get(index);
            if (repeat.protocolDeviation() != null || repeat.finalFailureClass() != null
                    || repeat.evidence() != RouteVerdictCalculator.Evidence.SCORED
                    || RecheckPlan.isRejectionCase(row) && repeat.providerRejected()) continue;
            DeliveredOutputs.Line line = repeatLines.get(index);
            if (structurallyComplete(line, required)) return line;
        }
        return null;
    }

    private static boolean structurallyComplete(DeliveredOutputs.Line line, int required) {
        return line != null && line.state() == CaseArmOutcome.State.COMPLETE && line.content() != null
                && (required == 1 && !line.content().isArray()
                    || line.content().isArray() && line.content().size() >= required);
    }
}
