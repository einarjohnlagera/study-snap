package com.studysnap.backend.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Key-free reserve evidence. D = S_r disjoint-union Z_r: receipts, bundle parts and verdicts use D;
 * provenance reserves, locks, anchors, ledgers, opens, R28 and audits use S_r. Z_r requires a sealed
 * CLASS_B_PRIMARY; a zero-pair primary refuses every reserve declaration.
 */
final class ZeroPairReserveFixtures {
    static final String WORKFLOW = ScopedClassBReserveFixtures.TIP;
    static final String ID = "CLASS_B_RESERVE:" + WORKFLOW;
    private static final String MINI = ScopedClassBReserveFixtures.MINI;
    private static final String PAID = ScopedClassBReserveFixtures.PAID;
    private static final String LUNA = ScopedClassBReserveFixtures.LUNA;
    private ZeroPairReserveFixtures() {}

    record Ready(ScopedClassBReserveFixtures.Fixture fixture, ResultsPipeline.FrbRunInput run,
                 ZeroPairExports.Declaration declaration, FrbEvidenceBundle bundle,
                 ClassBBlindPacketExport.Selection selection) {
        ZeroPairExports.Verified verifyKeyFree() {
            return ZeroPairExports.verifyReserveKeyFree(run, declaration, Map.of(WORKFLOW, true), Set.of());
        }
    }

    static Ready ready(Path root, boolean paired) throws Exception {
        return ready(root, paired, false);
    }

    static Ready ready(Path root, boolean paired, boolean extraClassAReserveCase) throws Exception {
        return ready(root, paired, extraClassAReserveCase, 3);
    }

    static Ready ready(Path root, boolean paired, boolean extraClassAReserveCase,
            int tipReserveSize) throws Exception {
        Map<String, ScopedClassBReserveFixtures.Spec> failed = new LinkedHashMap<>();
        failed.put(ScopedClassBReserveFixtures.TIP_A, ScopedClassBReserveFixtures.Spec.failed());
        failed.put(ScopedClassBReserveFixtures.TIP_B, ScopedClassBReserveFixtures.Spec.failed());
        if (!paired) failed.put(ScopedClassBReserveFixtures.TIP_C, ScopedClassBReserveFixtures.Spec.failed());
        ScopedClassBReserveFixtures.Fixture f = ScopedClassBReserveFixtures.build(root.resolve("evidence"),
                Map.of(LUNA, failed), tipReserveSize);
        FreezeRecord freeze = FreezeRecord.load(f.freeze());
        var selection = ClassBBlindPacketExport.selectReserve(
                ClassBBlindPacketExport.indexSources(f.arms(WORKFLOW, false)), f.labels(WORKFLOW),
                freeze, f.reserveManifest(), WORKFLOW);
        Path classAReserve = root.resolve("classA.reserve.jsonl");
        Files.writeString(classAReserve, extraClassAReserveCase
                ? "{\"caseId\":\"extra-class-a\",\"workflow\":\"STUDY_TIP\",\"requestedQuestionCount\":1}\n"
                : "");
        Map<String, String> pins = new LinkedHashMap<>(freeze.manifests());
        pins.put(classAReserve.toAbsolutePath().toString(), FreezeRecord.sha256(classAReserve));
        FreezeRecord completeFreeze = new FreezeRecord(freeze.gitCommit(), freeze.preregistrationSha256(),
                freeze.parametersSha256(), pins, freeze.prompts(), freeze.arms(),
                freeze.baselineModelsByRoute(), freeze.ownerApprovalDate(),
                freeze.recheckEligibleFailureClasses(), freeze.evidenceMappingSha256(),
                freeze.compatibilitySuites(), freeze.costForecastUsdPerDeliveredCase(),
                freeze.placementCommitments());
        PlacementFreezeRecordTest.write(f.freeze().getParent(), completeFreeze);
        FreezeRecord.load(f.freeze());
        String newFreezeSha = FreezeRecord.sha256(f.freeze());
        for (Map<String, ScopedClassBReserveFixtures.Source> byArm : f.sources().values())
            for (ScopedClassBReserveFixtures.Source source : byArm.values()) {
                Stage1Receipt old = source.receipt();
                new Stage1Receipt(old.head(), newFreezeSha, old.arm(), old.model(), old.stage(),
                        old.startedAt(), old.endedAt(), old.ledgerRecordCount(), old.unreconciled(),
                        old.caseSetSha256(), old.cases(), old.triggers(), old.deliveredOutputsFileSha256())
                        .write(source.receiptFile());
            }
        Path exclusions = root.resolve("reserve-key.jsonl.exclusions.jsonl");
        Files.writeString(exclusions, ClassBBlindPacketExport.exclusionsBody(selection.excludedArms()));
        ZeroPairExports.Declaration declaration = new ZeroPairExports.Declaration(ID, exclusions,
                FreezeRecord.sha256(exclusions));
        var primary = f.sources().get("PRIMARY");
        var reserve = f.sources().get(WORKFLOW);
        ResultsPipeline.FrbRunInput run = new ResultsPipeline.FrbRunInput(
                StageRunner.findRepo(Path.of("").toAbsolutePath().normalize()), f.freeze(), f.parameters(),
                f.mapping(), Map.of("classB.primary", f.primaryManifest(), "classB.reserve", f.reserveManifest(),
                        "classA.reserve", classAReserve),
                files(primary.get(MINI)), files(primary.get(PAID)), files(primary.get(LUNA)),
                Map.of(WORKFLOW, new ResultsPipeline.ReserveArms(files(reserve.get(MINI)), files(reserve.get(LUNA)))),
                root.resolve("compatibility.json"), Instant.EPOCH, root.resolve("dispositions.json"),
                root.resolve("report.json"), true);
        SortedMap<String, Integer> widths = new TreeMap<>();
        SortedMap<String, String> reasons = new TreeMap<>();
        Set<String> scope = new TreeSet<>(List.of(ScopedClassBReserveFixtures.TIP_A,
                ScopedClassBReserveFixtures.TIP_B, ScopedClassBReserveFixtures.TIP_C));
        for (String caseId : scope) {
            widths.put(caseId, 1);
            reasons.put(caseId, PlacementSidecar.MISSING_ARM_OUTPUT);
        }
        AdjudicatedLoaded evidence = new AdjudicatedLoaded(Map.of(), scope, widths, reasons);
        FrbEvidenceBundle bundle = new FrbEvidenceBundle(evidence, widths, Map.of(WORKFLOW, true), Set.of());
        return new Ready(f, run, declaration, bundle, selection);
    }

    private static ResultsPipeline.ArmFiles files(ScopedClassBReserveFixtures.Source source) {
        return new ResultsPipeline.ArmFiles(source.receiptFile(), source.delivered(), source.recheckFile(),
                source.recheckDirectory());
    }
}
