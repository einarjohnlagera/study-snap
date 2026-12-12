package com.studysnap.backend.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.ParserConfigurationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Driver checks for D = S_r disjoint-union Z_r. Receipts, bundle reserve parts and verdicts use D;
 * provenance reserves, locks, anchors, ledgers, opens, R28 and audits use S_r. Z_r requires a sealed
 * CLASS_B_PRIMARY; a zero-pair primary refuses every reserve declaration.
 */
class FrbRunOperatorReserveZeroPairKeyedTest {
    private static final String WORKFLOW = "STUDY_TIP";
    private static final String SECOND_WORKFLOW = "ASK_COMPANION";
    private static final String FIRST_WORKFLOW = ScopedClassBReserveFixtures.COLLECTION;
    private static final String FIRST_ID = "CLASS_B_RESERVE:" + FIRST_WORKFLOW;
    private static final String ID = FrbRunFixtures.RESERVE_ID;
    private static final String SECOND_ID = "CLASS_B_RESERVE:" + SECOND_WORKFLOW;
    private static final String PRIMARY = FrbRunManifest.CLASS_B_PRIMARY;
    private static final String HASH = "a".repeat(64);
    private static final String RESERVE_MANIFEST = "classB.reserve";
    private static final String EXPORT_SET_PASS = "STEP export-set PASS";
    private static final String RESERVE_ZERO_PAIR_PASS = "STEP reserve-zero-pair PASS";
    private static final String MANIFEST_INCONSISTENT = "The run manifest content is inconsistent";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T00:00:00Z"), ZoneOffset.UTC);
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    @TempDir Path temp;
    private Path repoRoot;
    private Path root() throws Exception { return temp.toRealPath(); }

    private FrbRunManifest.Manifest base() throws Exception {
        FrbRunFixtures.Whole whole = FrbRunFixtures.whole(temp);
        repoRoot = whole.built().run.repoRoot();
        return FrbRunFixtures.manifest(whole, null, null);
    }

    private Path record(boolean drawn) throws Exception { return record(drawn, false); }

    private Path record(boolean drawn, boolean two) throws Exception {
        Path file = root().resolve("drawn-record.json");
        var decision = new ReserveDecisionRecord.WorkflowDecision(WORKFLOW, 1, drawn, false, HASH);
        List<ReserveDecisionRecord.WorkflowDecision> decisions = two
                ? List.of(new ReserveDecisionRecord.WorkflowDecision(FIRST_WORKFLOW, 1, true, false, HASH),
                        decision) : List.of(decision);
        var value = new ReserveDecisionRecord(1, decisions, HASH, HASH, "2026-11-16T00:03:00Z");
        Files.write(file, IntegritySupport.JSON.writeValueAsBytes(value));
        Files.writeString(IntegritySupport.detached(file), FreezeRecord.sha256(file));
        return file;
    }

    private FrbRunManifest.ZeroPair reserveDeclaration(FrbRunManifest.Manifest m) {
        FrbRunManifest.ZeroPair source = m.zeroPairs().getFirst();
        return new FrbRunManifest.ZeroPair(ID, source.exclusionsFile(), source.expectedExclusionsSha256());
    }

    private FrbRunManifest.Manifest withReserveDeclaration(FrbRunManifest.Manifest m) throws Exception {
        List<FrbRunManifest.ZeroPair> zero = new ArrayList<>(m.zeroPairs());
        zero.add(reserveDeclaration(m));
        zero.sort(Comparator.comparing(FrbRunManifest.ZeroPair::exportId));
        m = FrbRunFixtures.with(m, "zeroPairs", zero);
        return FrbRunFixtures.with(m, "reserves", Map.of(WORKFLOW,
                new FrbRunManifest.ReserveArms(m.baselineMini(), m.candidate())));
    }

    private FrbRunManifest.Manifest sealedPrimary(FrbRunManifest.Manifest m, boolean drawn) throws Exception {
        List<FrbRunManifest.ZeroPair> zero = m.zeroPairs().stream()
                .filter(item -> !PRIMARY.equals(item.exportId())).toList();
        Path root = root();
        Path lock = root.resolve("primary.lock");
        Path seal = root.resolve("primary.seal");
        FrbRunManifest.Stores stores = new FrbRunManifest.Stores(root.resolve("safety"),
                root.resolve("disputes"), root.resolve("reviews"));
        FrbRunManifest.Primary primary = new FrbRunManifest.Primary(PRIMARY, root.resolve("primary.log"),
                root.resolve("primary.note"), root.resolve("primary.key"), seal, lock, root.resolve("findings"),
                root.resolve("packets"), null, null, null,
                new FrbRunManifest.ClassBFiles(root.resolve("scores"), Map.of()), stores);
        FrbRunManifest.Verification verification = new FrbRunManifest.Verification(primary.packetDirectory(),
                seal, primary.classB().scores(), Map.of(), List.of(WORKFLOW), lock);
        m = FrbRunFixtures.with(m, "zeroPairs", zero);
        m = FrbRunFixtures.with(m, "primaries", List.of(primary));
        m = FrbRunFixtures.with(m, "verification", verification);
        return FrbRunFixtures.with(m, "reserveRecord", record(drawn));
    }

    private FreezeInventory.Verified inventory(FrbRunManifest.Manifest m) {
        return FreezeInventory.verify(m.inventory(), m.inventorySha256(), m.freeze(), m.parameters(),
                m.manifests(), repoRoot);
    }

    @Test void aDrawnZeroPairReserveIsAcceptedAsTheOnlyReserveWithoutASealedReserve() throws Exception {
        FrbRunManifest.Manifest m = withReserveDeclaration(sealedPrimary(base(), true));
        FrbRunOperator.ExportSet set = FrbRunOperator.exportSet(m, inventory(m), seal -> PRIMARY);
        assertThat(set.sealedIds()).containsExactly(PRIMARY);
        assertThat(set.drawn()).containsExactly(WORKFLOW);
        assertThat(set.sealedDrawn()).isEmpty();
    }

    @Test void anUndrawnDeclaredReserveFailsTheExportSet() throws Exception {
        FrbRunManifest.Manifest m = withReserveDeclaration(sealedPrimary(base(), false));
        FreezeInventory.Verified inventory = inventory(m);
        assertThatThrownBy(() -> FrbRunOperator.exportSet(m, inventory, seal -> PRIMARY))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.DRAWN_SET.text());
    }

    @Test void drawnReserveMustBeSealedOrDeclaredAndMatchReceiptKeys() throws Exception {
        FrbRunManifest.Manifest m = sealedPrimary(base(), true);
        m = FrbRunFixtures.with(m, "reserves", Map.of(WORKFLOW,
                new FrbRunManifest.ReserveArms(m.baselineMini(), m.candidate())));
        FreezeInventory.Verified inventory = inventory(m);
        FrbRunManifest.Manifest missingExport = m;
        assertThatThrownBy(() -> FrbRunOperator.exportSet(missingExport, inventory, seal -> PRIMARY))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.DRAWN_SET.text());
        FrbRunManifest.Manifest missingReceipts = FrbRunFixtures.with(withReserveDeclaration(m),
                "reserves", Map.of());
        assertThatThrownBy(() -> FrbRunOperator.exportSet(missingReceipts, inventory, seal -> PRIMARY))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.DRAWN_SET.text());
    }

    private FrbRunManifest.Reserve sealedReserve() throws Exception {
        Path root = root();
        FrbRunManifest.Stores stores = new FrbRunManifest.Stores(root.resolve("reserve-safety"),
                root.resolve("reserve-disputes"), root.resolve("reserve-reviews"));
        return new FrbRunManifest.Reserve(WORKFLOW, root.resolve("reserve.log"), root.resolve("reserve.note"),
                root.resolve("reserve.key"), root.resolve("reserve.seal"), root.resolve("reserve-primary.lock"),
                root.resolve("reserve-open.lock"), root.resolve("reserve-findings"), root.resolve("reserve-packets"),
                root.resolve("reserve-scores"), Map.of(), null, null, stores, stores);
    }

    @Test void aWorkflowCannotBeBothSealedAndDeclared() throws Exception {
        FrbRunManifest.Manifest m = withReserveDeclaration(sealedPrimary(base(), true));
        m = FrbRunFixtures.with(m, "reserveExports", List.of(sealedReserve()));
        FrbRunManifest.Manifest overlap = m;
        assertThatThrownBy(() -> FrbRunManifest.validate(overlap, repoRoot))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class)
                .hasMessage(MANIFEST_INCONSISTENT);
        FreezeInventory.Verified inventory = inventory(m);
        Path primarySeal = overlap.primaries().getFirst().seal();
        java.util.function.Function<Path, String> ids = seal -> seal.equals(primarySeal) ? PRIMARY : ID;
        assertThatThrownBy(() -> FrbRunOperator.exportSet(overlap, inventory, ids))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.EXPORT_SET.text());
    }

    @Test void aReserveDeclarationBesideAZeroPairPrimaryFailsAtExportSet() throws Exception {
        FrbRunManifest.Manifest m = withReserveDeclaration(base());
        FreezeInventory.Verified inventory = inventory(m);
        assertThatThrownBy(() -> FrbRunOperator.exportSet(m, inventory, seal -> null))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.EXPORT_SET.text());
    }

    @Test void theManifestTieAcceptsTheZeroReserveAndRejectsEachMissingSide() throws Exception {
        FrbRunManifest.Manifest m = withReserveDeclaration(base());
        FrbRunManifest.validate(m, repoRoot);
        FrbRunManifest.Manifest missingReceipt = FrbRunFixtures.with(m, "reserves", Map.of());
        assertThatThrownBy(() -> FrbRunManifest.validate(missingReceipt, repoRoot))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class)
                .hasMessage(MANIFEST_INCONSISTENT);
        FrbRunManifest.Manifest missingDeclaration = FrbRunFixtures.with(m, "zeroPairs",
                m.zeroPairs().stream().filter(item -> !ID.equals(item.exportId())).toList());
        assertThatThrownBy(() -> FrbRunManifest.validate(missingDeclaration, repoRoot))
                .isInstanceOf(FrbRunManifest.InvalidFrbRunManifest.class)
                .hasMessage(MANIFEST_INCONSISTENT);
    }

    private FrbRunOperator.AuditFacts auditFacts() {
        Map<String, String> manifests = new TreeMap<>();
        FrbRunManifest.ROLES.forEach(role -> manifests.put(role, HASH));
        return new FrbRunOperator.AuditFacts(List.of(PRIMARY), Map.of(PRIMARY, HASH), Map.of(ID, HASH), HASH,
                List.of(WORKFLOW), HASH, HASH, HASH, manifests);
    }

    private FrbRunOperator.ProvenanceFacts provenanceFacts() {
        Map<String, String> manifests = new TreeMap<>();
        FrbRunManifest.ROLES.forEach(role -> manifests.put(role, HASH));
        return new FrbRunOperator.ProvenanceFacts(Map.of(PRIMARY, HASH), Set.of(ID), Map.of(ID, HASH), HASH,
                false, false, false, List.of(WORKFLOW), Set.of(), Set.of(WORKFLOW), HASH, HASH, HASH, HASH,
                HASH, manifests);
    }

    @Test void crossCheckAcceptsZeroReserveWithoutAProvenanceReserve() {
        FrbRunOperator.crossCheck(auditFacts(), provenanceFacts());
    }

    @Test void crossCheckRequiresTheDrawnUnionInBothDirectionsAndDisjointness() throws Exception {
        FrbRunOperator.AuditFacts a = auditFacts();
        FrbRunOperator.ProvenanceFacts p = provenanceFacts();
        FrbRunOperator.ProvenanceFacts noZero = FrbRunFixtures.with(p, "zeroPairIds", Set.of());
        assertThatThrownBy(() -> FrbRunOperator.crossCheck(a, noZero))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.CROSS_ZERO_PAIR_SUMMARY.text());
        FrbRunOperator.ProvenanceFacts overlap = FrbRunFixtures.with(p, "provenanceReserveWorkflows",
                Set.of(WORKFLOW));
        assertThatThrownBy(() -> FrbRunOperator.crossCheck(a, overlap))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.CROSS_DRAWN.text());
        FrbRunOperator.ProvenanceFacts missingRun = FrbRunFixtures.with(p, "runReserveWorkflows", Set.of());
        assertThatThrownBy(() -> FrbRunOperator.crossCheck(a, missingRun))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.CROSS_DRAWN.text());
        FrbRunOperator.AuditFacts missingDrawn = FrbRunFixtures.with(a, "drawn", List.of());
        FrbRunOperator.ProvenanceFacts matchingDecision = FrbRunFixtures.with(p, "drawnFromDecisions", List.of());
        FrbRunOperator.ProvenanceFacts matchingRun = FrbRunFixtures.with(matchingDecision,
                "runReserveWorkflows", Set.of());
        assertThatThrownBy(() -> FrbRunOperator.crossCheck(missingDrawn, matchingRun))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.CROSS_DRAWN.text());
        String second = SECOND_ID;
        Map<String, String> extra = new TreeMap<>(a.zeroPair());
        extra.put(second, HASH);
        FrbRunOperator.AuditFacts extraAudit = FrbRunFixtures.with(a, "zeroPair", extra);
        FrbRunOperator.ProvenanceFacts extraFacts = FrbRunFixtures.with(p, "zeroPairIds", extra.keySet());
        extraFacts = FrbRunFixtures.with(extraFacts, "zeroPairHashes", extra);
        FrbRunOperator.ProvenanceFacts finalExtraFacts = extraFacts;
        assertThatThrownBy(() -> FrbRunOperator.crossCheck(extraAudit, finalExtraFacts))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.CROSS_DRAWN.text());
    }

    @Test void sealedDrawnIsTheSetUsedByProvenanceAndOpenPlan() throws Exception {
        FrbRunManifest.Manifest m = withReserveDeclaration(sealedPrimary(base(), true));
        FrbRunOperator.ExportSet set = FrbRunOperator.exportSet(m, inventory(m), seal -> PRIMARY);
        ResultsPipeline.ProvenanceLogs logs = FrbRunOperator.provenance(m);
        Set<String> sealedDrawn = set.sealedDrawn();
        Set<String> drawn = set.drawn();
        FrbRunOperator.requireProvenancePreconditions(m, logs, sealedDrawn);
        assertThatThrownBy(() -> FrbRunOperator.requireProvenancePreconditions(m, logs, drawn))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.DRAWN_SET.text());
        Path key = m.primaries().getFirst().key();
        Files.writeString(key, "synthetic-key\n");
        Map<Path, Path> keys = Map.of(m.primaries().getFirst().accessLog(), key);
        Instant instant = CLOCK.instant();
        FrbRunOperator.OpenPlan plan = FrbRunOperator.openPlan(logs, keys, instant, sealedDrawn);
        assertThat(plan.requests()).hasSize(1);
        assertThat(plan.requests().getFirst().kinds()).containsExactly(LockRecord.Kind.PRIMARY);
        assertThat(plan.requests().getFirst().bindings()).hasSize(1);
        assertThatThrownBy(() -> FrbRunOperator.openPlan(logs, keys, instant, drawn))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.DRAWN_SET.text());
    }

    @Test void sealedDrawnIsTheSetUsedByAnchorsBeforeAnyNoteRead() throws Exception {
        FrbRunManifest.Manifest m = withReserveDeclaration(sealedPrimary(base(), true));
        FrbRunOperator.ExportSet set = FrbRunOperator.exportSet(m, inventory(m), seal -> PRIMARY);
        Method anchors = FrbRunOperator.class.getDeclaredMethod("requireAnchors",
                FrbRunManifest.Manifest.class, Set.class);
        anchors.setAccessible(true);
        Set<String> sealedDrawn = set.sealedDrawn();
        Set<String> drawn = set.drawn();
        assertThatThrownBy(() -> anchors.invoke(null, m, sealedDrawn))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasRootCauseMessage(FrbRunOperator.Reason.NOTE_SET.text());
        assertThatThrownBy(() -> anchors.invoke(null, m, drawn))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasRootCauseMessage(FrbRunOperator.Reason.DRAWN_SET.text());
    }

    @Test void mixedOpenPlanUsesOnlyTheSealedReserveLockAndNeverTheZeroPairReserve() throws Exception {
        Path root = root();
        Path primaryKey = Files.writeString(root.resolve("open-primary.key"), "synthetic\n");
        Path reserveKey = Files.writeString(root.resolve("open-reserve.key"), "synthetic\n");
        Path primaryLog = root.resolve("open-primary.log");
        Path reserveLog = root.resolve("open-reserve.log");
        ResultsPipeline.PrimaryExport primary = new ResultsPipeline.PrimaryExport(primaryLog,
                root.resolve("primary.seal"), root.resolve("primary.lock"), root.resolve("primary-findings"),
                null, null);
        ResultsPipeline.ReserveExport reserve = new ResultsPipeline.ReserveExport(WORKFLOW, reserveLog,
                root.resolve("reserve.seal"), root.resolve("reserve-primary.lock"),
                root.resolve("reserve-open.lock"), root.resolve("reserve-findings"),
                root.resolve("reserve-packets"), root.resolve("reserve-scores"), Map.of());
        ResultsPipeline.ProvenanceLogs logs = new ResultsPipeline.ProvenanceLogs(List.of(primary),
                Map.of(WORKFLOW, reserve), List.of(new ZeroPairExports.Declaration(
                        SECOND_ID, root.resolve("zero.exclusions.jsonl"), HASH)));
        FrbRunOperator.OpenPlan plan = FrbRunOperator.openPlan(logs,
                Map.of(primaryLog, primaryKey, reserveLog, reserveKey), CLOCK.instant(), Set.of(WORKFLOW));
        assertThat(plan.requests()).hasSize(2);
        FrbRunOperator.OpenRequest primaryRequest = plan.requests().stream()
                .filter(item -> item.accessLog().equals(primaryLog)).findFirst().orElseThrow();
        assertThat(primaryRequest.kinds()).containsExactlyInAnyOrder(LockRecord.Kind.PRIMARY,
                LockRecord.Kind.RESERVE);
        assertThat(primaryRequest.bindings()).hasSize(2);
        assertThat(primaryRequest.bindings().stream().map(item -> item.lockFile().toString()).toList())
                .containsExactly(root.resolve("primary.lock").toString(),
                        root.resolve("reserve-primary.lock").toString());
        assertThat(plan.requests().stream().map(item -> item.accessLog()).toList())
                .containsExactlyInAnyOrder(primaryLog, reserveLog);
    }

    @Test void mixedCrossCheckRequiresSealedPlusZeroReserveAsTheFullDrawnSet() throws Exception {
        String second = SECOND_WORKFLOW;
        String secondId = SECOND_ID;
        Map<String, String> seals = Map.of(PRIMARY, HASH, ID, HASH);
        Map<String, String> zeros = Map.of(secondId, HASH);
        Map<String, String> manifests = new TreeMap<>();
        FrbRunManifest.ROLES.forEach(role -> manifests.put(role, HASH));
        FrbRunOperator.AuditFacts audit = new FrbRunOperator.AuditFacts(List.of(PRIMARY, ID), seals,
                zeros, HASH, List.of(second, WORKFLOW), HASH, HASH, HASH, manifests);
        FrbRunOperator.ProvenanceFacts facts = new FrbRunOperator.ProvenanceFacts(seals, Set.of(secondId),
                zeros, HASH, false, false, false, List.of(second, WORKFLOW), Set.of(WORKFLOW),
                Set.of(second, WORKFLOW), HASH, HASH, HASH, HASH, HASH, manifests);
        FrbRunOperator.crossCheck(audit, facts);
        FrbRunOperator.ProvenanceFacts missingSealed = FrbRunFixtures.with(facts,
                "provenanceReserveWorkflows", Set.of());
        assertThatThrownBy(() -> FrbRunOperator.crossCheck(audit, missingSealed))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.CROSS_DRAWN.text());
        FrbRunOperator.ProvenanceFacts missingZeroReceipt = FrbRunFixtures.with(facts,
                "runReserveWorkflows", Set.of(WORKFLOW));
        assertThatThrownBy(() -> FrbRunOperator.crossCheck(audit, missingZeroReceipt))
                .isInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasMessage(FrbRunOperator.Reason.CROSS_DRAWN.text());
    }

    @Test void mixedAnchorSetRequiresOnlyTheSealedWorkflow() throws Exception {
        FrbRunManifest.Manifest m = sealedPrimary(base(), true);
        m = FrbRunFixtures.with(m, "reserveExports", List.of(sealedReserve()));
        Method anchors = FrbRunOperator.class.getDeclaredMethod("requireAnchors",
                FrbRunManifest.Manifest.class, Set.class);
        anchors.setAccessible(true);
        FrbRunManifest.Manifest mixed = m;
        Set<String> sealedDrawn = Set.of(WORKFLOW);
        Set<String> drawn = Set.of(WORKFLOW, SECOND_WORKFLOW);
        assertThatThrownBy(() -> anchors.invoke(null, mixed, sealedDrawn))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasRootCauseMessage(FrbRunOperator.Reason.NOTE_SET.text());
        assertThatThrownBy(() -> anchors.invoke(null, mixed, drawn))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(FrbRunOperator.InvalidFrbRun.class)
                .hasRootCauseMessage(FrbRunOperator.Reason.DRAWN_SET.text());
    }

    @Test void keyedBundleSourcesRouteAReserveDeclarationToZeroPairs() throws Exception {
        FrbRunManifest.Manifest m = withReserveDeclaration(sealedPrimary(base(), true));
        FrbRunOperator.Prepared prepared = new FrbRunOperator.Prepared(m, null, m.manifests(), null, null,
                null, m.reserveRecord(), FrbRunOperator.declarations(m), Set.of(), Set.of(WORKFLOW), false,
                null, null, Map.of(), null, List.of(), null, Map.of(), CLOCK.instant());
        Method builder = FrbRunOperator.class.getDeclaredMethod("keyedBundleSources",
                FrbRunOperator.Prepared.class, Map.class);
        builder.setAccessible(true);
        FrbBundleAssembler.Sources sources = (FrbBundleAssembler.Sources) builder.invoke(null, prepared, Map.of());
        assertThat(sources.zeroPairs().stream().map(item -> item.declaration().exportId()).toList())
                .containsExactlyInAnyOrderElementsOf(m.zeroPairs().stream()
                        .map(FrbRunManifest.ZeroPair::exportId).toList());
        assertThat(sources.classB().zeroPairOrNull()).isNull();
        assertThat(sources.classB().reservesByWorkflow()).isEmpty();
    }

    private static FrbRunManifest.Arm arm(ResultsPipeline.ArmFiles files) {
        return new FrbRunManifest.Arm(files.receipt(), files.delivered(), files.recheckReceipt(),
                files.recheckDirectory());
    }

    private static ResultsPipeline.ArmFiles files(ScopedClassBReserveFixtures.Source source) {
        return new ResultsPipeline.ArmFiles(source.receiptFile(), source.delivered(), source.recheckFile(),
                source.recheckDirectory());
    }

    private static void restamp(ResultsPipeline.ArmFiles files, String freezeSha, String caseSetSha)
            throws Exception {
        Stage1Receipt old = Stage1Receipt.read(files.receipt());
        new Stage1Receipt(old.head(), freezeSha, old.arm(), old.model(), old.stage(), old.startedAt(),
                old.endedAt(), old.ledgerRecordCount(), old.unreconciled(), caseSetSha, old.cases(),
                old.triggers(), old.deliveredOutputsFileSha256()).write(files.receipt());
    }

    private static void adaptReserveArm(ResultsPipeline.ArmFiles files, String arm, String freezeSha,
            String caseSetSha) throws Exception {
        Stage1Receipt old = Stage1Receipt.read(files.receipt());
        List<String> lines = new ArrayList<>();
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        for (DeliveredOutputs.Line line : DeliveredOutputs.read(files.delivered(), old)) {
            DeliveredOutputs.Line adapted = new DeliveredOutputs.Line(line.caseId(), line.workflow(), arm,
                    line.manifestRowSha256(), line.recheckIndex(), line.state(), line.failureClass(),
                    line.content());
            String rendered = JSON.writeValueAsString(adapted);
            lines.add(rendered);
            Stage1Receipt.CaseRow row = old.cases().get(rows.size());
            rows.add(new Stage1Receipt.CaseRow(row.id(), row.workflow(), row.manifestRowSha256(), row.state(),
                    row.firstAttemptClean(), row.finalSuccess(), row.failureClass(), row.conservativeUsd(),
                    row.billedUsd(), row.llmCalls(), row.attempt1BodyHashes(),
                    FreezeRecord.sha256(rendered.getBytes(StandardCharsets.UTF_8)),
                    row.deliveredQuestionCount(), row.failureEvidence(), row.eventCounts()));
        }
        Files.writeString(files.delivered(), String.join("\n", lines) + "\n");
        new Stage1Receipt(old.head(), freezeSha, arm, old.model(), old.stage(), old.startedAt(),
                old.endedAt(), old.ledgerRecordCount(), old.unreconciled(), caseSetSha, rows,
                old.triggers(), FreezeRecord.sha256(files.delivered())).write(files.receipt());
    }

    private static ClassABlindPacketExport.ArmSource source(ResultsPipeline.ArmFiles files) {
        return new ClassABlindPacketExport.ArmSource(Stage1Receipt.read(files.receipt()), files.delivered(),
                null, null);
    }

    /** Give the frozen primary TIP rows a genuine pair while preserving the class-A zero-pair rows. */
    private static void completePrimaryTip(ResultsPipeline.ArmFiles candidate) throws Exception {
        Stage1Receipt old = Stage1Receipt.read(candidate.receipt());
        List<String> lines = new ArrayList<>();
        List<Stage1Receipt.CaseRow> rows = new ArrayList<>();
        for (DeliveredOutputs.Line line : DeliveredOutputs.read(candidate.delivered(), old)) {
            Stage1Receipt.CaseRow row = old.cases().get(rows.size());
            if (!WORKFLOW.equals(line.workflow())) {
                lines.add(JSON.writeValueAsString(line));
                rows.add(row);
                continue;
            }
            DeliveredOutputs.Line complete = new DeliveredOutputs.Line(line.caseId(), line.workflow(),
                    line.arm(), line.manifestRowSha256(), 0, CaseArmOutcome.State.COMPLETE, null,
                    JSON.getNodeFactory().textNode("Synthetic useful study tip."));
            String rendered = JSON.writeValueAsString(complete);
            lines.add(rendered);
            rows.add(new Stage1Receipt.CaseRow(row.id(), row.workflow(), row.manifestRowSha256(),
                    CaseArmOutcome.State.COMPLETE, true, true, null, row.conservativeUsd(), row.billedUsd(),
                    List.of(new Stage1Receipt.Signal("SUCCESS", 1, 1, 200)), row.attempt1BodyHashes(),
                    FreezeRecord.sha256(rendered.getBytes(StandardCharsets.UTF_8)), row.deliveredQuestionCount(),
                    null));
        }
        Files.writeString(candidate.delivered(), String.join("\n", lines) + "\n");
        new Stage1Receipt(old.head(), old.freezeSha256(), old.arm(), old.model(), old.stage(), old.startedAt(),
                old.endedAt(), old.ledgerRecordCount(), old.unreconciled(), old.caseSetSha256(), rows,
                old.triggers(), FreezeRecord.sha256(candidate.delivered())).write(candidate.receipt());
    }

    private FrbRunManifest.Manifest reserveDriverManifest(boolean paired) throws Exception {
        return reserveDriverManifest(paired, false, 3);
    }

    private FrbRunManifest.Manifest reserveDriverManifest(boolean paired, boolean two) throws Exception {
        return reserveDriverManifest(paired, two, 3);
    }

    private FrbRunManifest.Manifest reserveDriverManifest(boolean paired, boolean two, int reserveSize) throws Exception {
        if (two) assertThat(paired).isTrue();
        FrbRunFixtures.Whole whole = FrbRunFixtures.whole(Files.createDirectories(root().resolve("driver")));
        ResultsPipeline.FrbRunInput reserveRun;
        ZeroPairExports.Declaration reserveDeclaration;
        if (paired) {
            ZeroPairReserveFixtures.Ready source = ZeroPairReserveFixtures.ready(
                    Files.createDirectories(root().resolve("reserve")), true, false, reserveSize);
            reserveRun = source.run();
            reserveDeclaration = source.declaration();
        } else {
            ZeroPairReserveSealedRunFixtures.Run source = ZeroPairReserveSealedRunFixtures.build(
                    Files.createDirectories(root().resolve("reserve")));
            reserveRun = source.run();
            reserveDeclaration = source.declaration();
        }
        ScopedClassBReserveFixtures.Fixture secondFixture = null;
        ResultsPipeline.ReserveArms secondArms = null;
        if (two) {
            secondFixture = ScopedClassBReserveFixtures.build(
                    Files.createDirectories(root().resolve("second-reserve")),
                    Map.of(ScopedClassBReserveFixtures.LUNA, Map.of(
                            ScopedClassBReserveFixtures.COLLECTION_A,
                            ScopedClassBReserveFixtures.Spec.failed())));
            Map<String, ScopedClassBReserveFixtures.Source> sources = secondFixture.sources().get(FIRST_WORKFLOW);
            secondArms = new ResultsPipeline.ReserveArms(files(sources.get(ScopedClassBReserveFixtures.PAID)),
                    files(sources.get(ScopedClassBReserveFixtures.LUNA)));
        }
        ResultsPipeline.FrbRunInput oldRun = whole.built().run;
        repoRoot = oldRun.repoRoot();
        if (two) {
            var parameters = (com.fasterxml.jackson.databind.node.ObjectNode)
                    JSON.readTree(oldRun.parameters().toFile());
            com.fasterxml.jackson.databind.node.ArrayNode names =
                    (com.fasterxml.jackson.databind.node.ArrayNode) parameters.path("frb")
                            .path("classBWorkflows");
            if (!java.util.stream.StreamSupport.stream(names.spliterator(), false)
                    .anyMatch(name -> FIRST_WORKFLOW.equals(name.asText()))) names.add(FIRST_WORKFLOW);
            var workflows = (com.fasterxml.jackson.databind.node.ObjectNode) parameters.path("workflows");
            if (!workflows.has(FIRST_WORKFLOW)) {
                var workflow = ((com.fasterxml.jackson.databind.node.ObjectNode) workflows.path(WORKFLOW))
                        .deepCopy();
                workflows.set(FIRST_WORKFLOW, workflow);
                ((com.fasterxml.jackson.databind.node.ArrayNode) parameters.path("routes")
                        .path(workflow.path("route").asText()).path("workflows")).add(FIRST_WORKFLOW);
            }
            Files.write(oldRun.parameters(), JSON.writeValueAsBytes(parameters));
            Files.writeString(IntegritySupport.detached(oldRun.parameters()),
                    FreezeRecord.sha256(oldRun.parameters()));
        }
        Path reserveManifest = root().resolve("tip-only-reserve.jsonl");
        List<String> tipRows = new ArrayList<>();
        for (String line : Files.readAllLines(reserveRun.manifests().get(RESERVE_MANIFEST)))
            if (WORKFLOW.equals(JSON.readTree(line).path("workflow").asText())) tipRows.add(line);
        if (two) for (String line : Files.readAllLines(secondFixture.reserveManifest()))
            if (FIRST_WORKFLOW.equals(JSON.readTree(line).path("workflow").asText())) tipRows.add(line);
        Files.writeString(reserveManifest, String.join("\n", tipRows) + "\n");
        FreezeRecord oldFreeze = FreezeRecord.load(oldRun.freeze());
        Map<String, String> pins = new HashMap<>(oldFreeze.manifests());
        pins.remove(oldRun.manifests().get(RESERVE_MANIFEST).toAbsolutePath().toString());
        pins.put(reserveManifest.toAbsolutePath().toString(), FreezeRecord.sha256(reserveManifest));
        Map<String, String> commitments = new HashMap<>(oldFreeze.placementCommitments());
        Map<String, FreezeRecord.Arm> frozenArms = new HashMap<>(oldFreeze.arms());
        Map<String, String> suites = new HashMap<>(oldFreeze.compatibilitySuites());
        Map<String, BigDecimal> forecasts = new HashMap<>(oldFreeze.costForecastUsdPerDeliveredCase());
        if (two) {
            byte[] secretBytes = new byte[32];
            java.util.Arrays.fill(secretBytes, (byte) 77);
            commitments.put(FIRST_ID, new PlacementSecret(secretBytes).commitment());
            String duplicateSuite = suites.entrySet().stream()
                    .filter(entry -> java.util.Collections.frequency(new ArrayList<>(suites.values()),
                            entry.getValue()) > 1)
                    .map(Map.Entry::getKey).findFirst().orElseThrow();
            suites.put(duplicateSuite, FIRST_WORKFLOW);
            forecasts.put(FIRST_WORKFLOW, BigDecimal.ONE);
            for (String armName : List.of(Stage1Receipt.read(oldRun.baselineMini().receipt()).arm(),
                    Stage1Receipt.read(oldRun.candidate().receipt()).arm())) {
                FreezeRecord.Arm prior = frozenArms.get(armName);
                List<String> workflows = new ArrayList<>(prior.workflows());
                if (!workflows.contains(FIRST_WORKFLOW)) workflows.add(FIRST_WORKFLOW);
                frozenArms.put(armName, new FreezeRecord.Arm(prior.model(), workflows));
            }
        }
        FreezeRecord changed = new FreezeRecord(oldFreeze.gitCommit(), oldFreeze.preregistrationSha256(),
                FreezeRecord.sha256(oldRun.parameters()), pins, oldFreeze.prompts(), frozenArms,
                oldFreeze.baselineModelsByRoute(), oldFreeze.ownerApprovalDate(),
                oldFreeze.recheckEligibleFailureClasses(), oldFreeze.evidenceMappingSha256(),
                suites, forecasts,
                commitments);
        Files.write(oldRun.freeze(), JSON.writeValueAsBytes(changed));
        Files.writeString(IntegritySupport.detached(oldRun.freeze()), FreezeRecord.sha256(oldRun.freeze()));
        String freezeSha = FreezeRecord.sha256(oldRun.freeze());
        String primaryCaseSet = Stage1Receipt.read(oldRun.candidate().receipt()).caseSetSha256();
        restamp(oldRun.baselineMini(), freezeSha,
                Stage1Receipt.read(oldRun.baselineMini().receipt()).caseSetSha256());
        restamp(oldRun.baseline41(), freezeSha,
                Stage1Receipt.read(oldRun.baseline41().receipt()).caseSetSha256());
        restamp(oldRun.candidate(), freezeSha, primaryCaseSet);
        ResultsPipeline.ReserveArms arms = reserveRun.reserves().get(WORKFLOW);
        adaptReserveArm(arms.baseline(), Stage1Receipt.read(oldRun.baselineMini().receipt()).arm(),
                freezeSha, primaryCaseSet);
        adaptReserveArm(arms.candidate(), Stage1Receipt.read(oldRun.candidate().receipt()).arm(),
                freezeSha, primaryCaseSet);
        if (two) {
            adaptReserveArm(secondArms.baseline(), Stage1Receipt.read(oldRun.baselineMini().receipt()).arm(),
                    freezeSha, primaryCaseSet);
            adaptReserveArm(secondArms.candidate(), Stage1Receipt.read(oldRun.candidate().receipt()).arm(),
                    freezeSha, primaryCaseSet);
        }
        ClassBBlindPacketExport.Selection selection = ClassBBlindPacketExport.selectReserve(
                ClassBBlindPacketExport.indexSources(List.of(source(arms.baseline()), source(arms.candidate()))),
                Map.of(Stage1Receipt.read(arms.baseline().receipt()).arm(), ClassBScoreAggregator.Arm.BASELINE,
                        Stage1Receipt.read(arms.candidate().receipt()).arm(), ClassBScoreAggregator.Arm.CANDIDATE),
                FreezeRecord.load(oldRun.freeze()), reserveManifest, WORKFLOW);
        Path exclusions = root().resolve("driver-reserve.exclusions.jsonl");
        Files.writeString(exclusions, ClassBBlindPacketExport.exclusionsBody(selection.excludedArms()));
        reserveDeclaration = new ZeroPairExports.Declaration(ID, exclusions, FreezeRecord.sha256(exclusions));
        ZeroPairExports.Declaration firstDeclaration = null;
        if (two) {
            ClassBBlindPacketExport.Selection first = ClassBBlindPacketExport.selectReserve(
                    ClassBBlindPacketExport.indexSources(List.of(source(secondArms.baseline()),
                            source(secondArms.candidate()))),
                    Map.of(Stage1Receipt.read(secondArms.baseline().receipt()).arm(),
                            ClassBScoreAggregator.Arm.BASELINE,
                            Stage1Receipt.read(secondArms.candidate().receipt()).arm(),
                            ClassBScoreAggregator.Arm.CANDIDATE),
                    FreezeRecord.load(oldRun.freeze()), reserveManifest, FIRST_WORKFLOW);
            Path firstExclusions = root().resolve("driver-first-reserve.exclusions.jsonl");
            Files.writeString(firstExclusions, ClassBBlindPacketExport.exclusionsBody(first.excludedArms()));
            firstDeclaration = new ZeroPairExports.Declaration(FIRST_ID, firstExclusions,
                    FreezeRecord.sha256(firstExclusions));
        }
        Map<String, Path> manifests = new HashMap<>(oldRun.manifests());
        manifests.put(RESERVE_MANIFEST, reserveManifest);
        Map<String, ResultsPipeline.ReserveArms> reserveArms = new HashMap<>();
        reserveArms.put(WORKFLOW, arms);
        if (two) reserveArms.put(FIRST_WORKFLOW, secondArms);
        whole.built().run = new ResultsPipeline.FrbRunInput(oldRun.repoRoot(), oldRun.freeze(),
                oldRun.parameters(), oldRun.mapping(), manifests, oldRun.baselineMini(), oldRun.baseline41(),
                oldRun.candidate(), reserveArms, oldRun.compatibilityReports(),
                oldRun.headCommitTime(), oldRun.ownerDispositions(), oldRun.report(), true);
        completePrimaryTip(whole.built().run.candidate());
        FrbRunManifest.Manifest m = FrbRunFixtures.manifest(whole, null, null);
        m = sealedPrimary(m, true);
        if (two) {
            m = FrbRunFixtures.with(m, "reserveRecord", record(true, true));
            List<String> ids = new ArrayList<>(List.of(whole.built().miniId, whole.built().paidId,
                    PRIMARY, ID, FIRST_ID));
            ids.sort(String::compareTo);
            Files.writeString(m.inventory(), FreezeInventory.render(new FreezeInventory.Inventory(1, ids)));
            m = FrbRunFixtures.with(m, "inventorySha256", FreezeRecord.sha256(m.inventory()));
        }
        List<FrbRunManifest.ZeroPair> zero = new ArrayList<>(m.zeroPairs());
        zero.add(new FrbRunManifest.ZeroPair(ID, reserveDeclaration.exclusionsFile(),
                reserveDeclaration.expectedExclusionsSha256()));
        if (two) zero.add(new FrbRunManifest.ZeroPair(FIRST_ID, firstDeclaration.exclusionsFile(),
                firstDeclaration.expectedExclusionsSha256()));
        zero.sort(Comparator.comparing(FrbRunManifest.ZeroPair::exportId));
        m = FrbRunFixtures.with(m, "zeroPairs", zero);
        Map<String, FrbRunManifest.ReserveArms> manifestArms = new HashMap<>();
        manifestArms.put(WORKFLOW, new FrbRunManifest.ReserveArms(arm(arms.baseline()), arm(arms.candidate())));
        if (two) manifestArms.put(FIRST_WORKFLOW,
                new FrbRunManifest.ReserveArms(arm(secondArms.baseline()), arm(secondArms.candidate())));
        m = FrbRunFixtures.with(m, "reserves", manifestArms);
        Path exportRoot = Files.createDirectories(root().resolve("synthetic-primary"));
        ResultsPipeline.FrbRunInput run = whole.built().run;
        ClassBBlindPacketExport.ScopedExport exported = ClassBBlindPacketExport.exportScoped(List.of(
                source(run.baselineMini()), source(run.baseline41()), source(run.candidate())),
                Map.of(whole.built().miniArm, ClassBScoreAggregator.Arm.BASELINE,
                        whole.built().paidArm, ClassBScoreAggregator.Arm.BASELINE,
                        whole.built().freshArm, ClassBScoreAggregator.Arm.CANDIDATE),
                exportRoot.resolve("packets"), exportRoot.resolve("arm-key.jsonl"), run.freeze(),
                run.manifests().get(WholeRunZeroPairFixtures.CLASS_B_MANIFEST), whole.built().classBSecret);
        assertThat(exported.export().manifest()).isNotEmpty();
        Path key = exportRoot.resolve("arm-key.jsonl");
        Path packets = exportRoot.resolve("packets");
        Path sidecar = PlacementSidecar.beside(key);
        Path seal = exportRoot.resolve("seal.json");
        ArmKeySeal.seal(key, packets, seal, ArmKeyGateFixtures.SEALED, sidecar);
        FrbRunManifest.Primary primary = m.primaries().getFirst();
        primary = FrbRunFixtures.with(primary, "key", key);
        primary = FrbRunFixtures.with(primary, "seal", seal);
        primary = FrbRunFixtures.with(primary, "packetDirectory", packets);
        primary = FrbRunFixtures.with(primary, "exclusionsFile", exported.exclusionsFile());
        primary = FrbRunFixtures.with(primary, "expectedExclusionsSha256", exported.exclusionsSha256());
        m = FrbRunFixtures.with(m, "primaries", List.of(primary));
        FrbRunManifest.Verification verification = m.verification();
        verification = FrbRunFixtures.with(verification, "seal", seal);
        verification = FrbRunFixtures.with(verification, "packetDirectory", packets);
        return FrbRunFixtures.with(m, "verification", verification);
    }

    private String runToReserveStep(FrbRunManifest.Manifest m, AtomicInteger opens) throws Exception {
        FrbRunManifest.validate(m, repoRoot);
        inventory(m);
        Path manifestFile = root().resolve("driver-manifest.json");
        FrbRunFixtures.write(manifestFile, m);
        FrbRunOperator.Environment env = new FrbRunOperator.Environment(repoRoot, CLOCK, true,
                (freeze, repo, candidateArm, pinned, manifests, workflows) -> {}, FrbOperator::run,
                FrbProvenance::verify, (request, instant) -> {
                    opens.incrementAndGet();
                    return FrbRunOperatorTest.realOpen(request, instant);
                });
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int code = FrbRunOperator.execute(Map.of("mode", "run", "manifest", manifestFile.toString(),
                "manifestSha256", FreezeRecord.sha256(manifestFile)),
                new PrintStream(bytes, true, StandardCharsets.UTF_8), env);
        assertThat(code).isEqualTo(1);
        return bytes.toString(StandardCharsets.UTF_8);
    }

    @Test void aMatchingDigestWithAUsableReservePairFailsBeforeAnyKeyOpen() throws Exception {
        FrbRunManifest.Manifest m = reserveDriverManifest(true);
        AtomicInteger opens = new AtomicInteger();
        Path log = m.primaries().getFirst().accessLog();
        byte[] before = "previous access-log head\n".getBytes(StandardCharsets.UTF_8);
        Files.write(log, before);
        String result = runToReserveStep(m, opens);
        assertThat(result).contains(EXPORT_SET_PASS,
                "STEP reserve-zero-pair FAIL InvalidZeroPair "
                        + "Zero-pair reserve has a fixture with a usable output on both arms")
                .doesNotContain("STEP locks ", "STEP open ");
        assertThat(opens.get()).isZero();
        assertThat(Files.readAllBytes(log)).isEqualTo(before);
    }

    @Test void theSecondReserveDeclarationIsCheckedAfterTheGenuineFirstDeclaration() throws Exception {
        FrbRunManifest.Manifest m = reserveDriverManifest(true, true);
        List<String> order = FrbRunOperator.declarations(m).stream()
                .map(ZeroPairExports.Declaration::exportId)
                .filter(id -> id.startsWith("CLASS_B_RESERVE:"))
                .toList();
        assertThat(order).containsExactly(FIRST_ID, ID);
        Path firstFile = m.zeroPairs().stream().filter(item -> FIRST_ID.equals(item.exportId()))
                .findFirst().orElseThrow().exclusionsFile();
        ZeroPairExports.Declaration first = new ZeroPairExports.Declaration(FIRST_ID, firstFile,
                FreezeRecord.sha256(firstFile));
        ResultsPipeline.FrbRunInput run = FrbRunOperator.runInput(m,
                new FrbRunOperator.Environment(repoRoot, CLOCK, true,
                        (freeze, repo, arm, pinned, manifests, workflows) -> {}, FrbOperator::run));
        assertThat(ZeroPairExports.verifyReserveKeyFree(run, first,
                Map.of(FIRST_WORKFLOW, true, WORKFLOW, true), Set.of(PRIMARY))).isNotNull();
        AtomicInteger opens = new AtomicInteger();
        Path log = m.primaries().getFirst().accessLog();
        byte[] before = "unchanged access-log head\n".getBytes(StandardCharsets.UTF_8);
        Files.write(log, before);
        String result = runToReserveStep(m, opens);
        assertThat(result).contains(EXPORT_SET_PASS,
                "STEP reserve-zero-pair FAIL InvalidZeroPair "
                        + "Zero-pair reserve has a fixture with a usable output on both arms")
                .doesNotContain("STEP locks ", "STEP open ");
        assertThat(opens.get()).isZero();
        assertThat(Files.readAllBytes(log)).isEqualTo(before);
    }

    @Test void aGenuineZeroPairReservePassesThePreOpenStep() throws Exception {
        FrbRunManifest.Manifest m = reserveDriverManifest(false);
        AtomicInteger opens = new AtomicInteger();
        String result = runToReserveStep(m, opens);
        assertThat(result).contains(EXPORT_SET_PASS, RESERVE_ZERO_PAIR_PASS,
                "STEP locks FAIL").doesNotContain("STEP open ");
        assertThat(opens.get()).isZero();
    }

    private record DriverResult(int code, String text) {}

    /** JAXP provider seam: count actual compatibility XML parser creation before the key opener. */
    public static final class CompatibilityProbeFactory extends DocumentBuilderFactory {
        static final AtomicInteger READS = new AtomicInteger();
        private final DocumentBuilderFactory delegate = DocumentBuilderFactory.newDefaultInstance();

        @Override public DocumentBuilder newDocumentBuilder() throws ParserConfigurationException {
            READS.incrementAndGet();
            DocumentBuilder builder = delegate.newDocumentBuilder();
            builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler() {
                @Override public void fatalError(org.xml.sax.SAXParseException error)
                        throws org.xml.sax.SAXException { throw error; }
            });
            return builder;
        }
        @Override public void setAttribute(String name, Object value) { delegate.setAttribute(name, value); }
        @Override public Object getAttribute(String name) { return delegate.getAttribute(name); }
        @Override public void setFeature(String name, boolean value) throws ParserConfigurationException {
            delegate.setFeature(name, value);
        }
        @Override public boolean getFeature(String name) throws ParserConfigurationException {
            return delegate.getFeature(name);
        }
    }

    private DriverResult execute(FrbRunManifest.Manifest m, String mode, FrbRunOperator.Environment env,
            Path file) throws Exception {
        FrbRunFixtures.write(file, m);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int code = FrbRunOperator.execute(Map.of("mode", mode, "manifest", file.toString(),
                "manifestSha256", FreezeRecord.sha256(file)),
                new PrintStream(bytes, true, StandardCharsets.UTF_8), env);
        return new DriverResult(code, bytes.toString(StandardCharsets.UTF_8));
    }

    private FrbRunManifest.Manifest prepareComplete(FrbRunManifest.Manifest m) throws Exception {
        FrbRunManifest.Primary primary = m.primaries().getFirst();
        Path root = primary.seal().getParent();
        Path findings = Files.createDirectories(root.resolve("findings"));
        List<ClassBScoreFiles.BlindItem> items = ReserveDecisionRecord.manifestFromPackets(
                primary.packetDirectory());
        List<String> scoresRows = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            var row = JSON.createObjectNode();
            row.put("itemId", items.get(index).itemId()).put("workflow", items.get(index).workflow().name())
                    .put("round", 1).put("scorerId", "HUMAN_OWNER").put("scorerKind", "HUMAN")
                    .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                    .put("noCriticalMisleading", index != 0).put("critical", index == 0)
                    .put("borderline", false).put("adjudication", false);
            if (index == 0) row.put("reasonCode", "CRITICAL_MISLEADING");
            else row.putNull("reasonCode");
            scoresRows.add(row.toString());
        }
        Path scores = Files.writeString(findings.resolve("scores.jsonl"), String.join("\n", scoresRows) + "\n");
        Path lock = root.resolve("primary.lock");
        ArmKeySeal.Seal seal = ArmKeySeal.load(primary.seal());
        LockRecord locked = LockRecord.create(lock, LockRecord.Kind.PRIMARY, seal.workflowStems(), List.of(scores), seal,
                primary.seal(), files -> {}, ArmKeyGateFixtures.LOCKED);
        Map<String, String> scorerNames = Map.of("HUMAN_OWNER", "HUMAN");
        ClassBScoreFiles.Validated validated = ClassBScoreFiles.validate(scores, items,
                Map.of("HUMAN_OWNER", ClassBScoreFiles.ScorerKind.HUMAN));
        List<ReserveDecisionRecord.WorkflowDecision> decisions = ReserveDecisionRecord.compute(
                primary.packetDirectory(), validated, ClassAScoreSchemaV2Test.MAPPING, Set.of(WORKFLOW));
        assertThat(decisions).singleElement().extracting(ReserveDecisionRecord.WorkflowDecision::reserveDrawn)
                .isEqualTo(true);
        Files.deleteIfExists(m.reserveRecord());
        Files.deleteIfExists(IntegritySupport.detached(m.reserveRecord()));
        ReserveDecisionRecord.create(m.reserveRecord(), decisions, locked, lock, scores,
                primary.packetDirectory(), primary.seal(), "2026-11-16T00:03:00Z");
        FrbRunManifest.ClassBFiles classB = FrbRunFixtures.with(primary.classB(), "scores", scores);
        classB = FrbRunFixtures.with(classB, "scorers", scorerNames);
        primary = FrbRunFixtures.with(primary, "classB", classB);
        primary = FrbRunFixtures.with(primary, "findingsDirectory", findings);
        primary = FrbRunFixtures.with(primary, "lock", lock);
        m = FrbRunFixtures.with(m, "primaries", List.of(primary));
        FrbRunManifest.Verification verification = FrbRunFixtures.with(m.verification(), "scores", scores);
        verification = FrbRunFixtures.with(verification, "scorers", scorerNames);
        verification = FrbRunFixtures.with(verification, "primaryLock", lock);
        m = FrbRunFixtures.with(m, "verification", verification);
        PostLockContext context = new PostLockContext(lock, findings, primary.packetDirectory(),
                primary.seal(), m.parameters());
        SafetyFindingStore.init(primary.stores().safety(), context, ArmKeyGateFixtures.OPENED);
        EvidenceDisputeStore.init(primary.stores().disputes(), context, ArmKeyGateFixtures.OPENED);
        ReviewRecordStore.init(primary.stores().reviews(), context, ArmKeyGateFixtures.OPENED);
        Files.writeString(primary.anchorNote(), LockAnchors.render(new LockAnchors.Noted(
                List.of(LockAnchors.anchorOf(lock, primary.seal())),
                LockAnchors.headOf(primary.accessLog()))));
        return m;
    }

    private FrbRunManifest.Manifest sealedDrawnReserve() throws Exception {
        return sealedDrawnReserve(null);
    }

    private FrbRunManifest.Manifest sealedDrawnReserve(String defect) throws Exception {
        FrbRunManifest.Manifest m = prepareComplete(reserveDriverManifest(true, false, 30));
        m = FrbRunFixtures.with(m, "zeroPairs", m.zeroPairs().stream()
                .filter(item -> !ID.equals(item.exportId())).toList());
        FrbRunManifest.ReserveArms arms = m.reserves().get(WORKFLOW);
        ResultsPipeline.ArmFiles baseline = new ResultsPipeline.ArmFiles(arms.baseline().receipt(),
                arms.baseline().delivered(), arms.baseline().recheckReceipt(), arms.baseline().recheckDirectory());
        ResultsPipeline.ArmFiles candidate = new ResultsPipeline.ArmFiles(arms.candidate().receipt(),
                arms.candidate().delivered(), arms.candidate().recheckReceipt(), arms.candidate().recheckDirectory());
        Path directory = Files.createDirectories(root().resolve("sealed-drawn-reserve"));
        Path packets = directory.resolve("packets");
        Path key = directory.resolve("key.jsonl");
        var export = ClassBBlindPacketExport.exportScopedReserve(List.of(source(baseline), source(candidate)),
                Map.of(Stage1Receipt.read(baseline.receipt()).arm(), ClassBScoreAggregator.Arm.BASELINE,
                        Stage1Receipt.read(candidate.receipt()).arm(), ClassBScoreAggregator.Arm.CANDIDATE),
                packets, key, m.freeze(), m.manifests().get(RESERVE_MANIFEST),
                new PlacementSecret(new byte[32]), WORKFLOW, m.reserveRecord());
        assertThat(export.export().manifest()).isNotEmpty();
        Path seal = Files.createDirectories(directory.resolve("seals")).resolve("seal.json");
        ArmKeySeal.Seal sealed = ArmKeySeal.seal(key, packets, seal, "2026-11-16T00:04:00Z",
                PlacementSidecar.beside(key));
        Path findings = Files.createDirectories(directory.resolve("findings"));
        Path scores = findings.resolve("scores.jsonl");
        List<String> rows = new ArrayList<>();
        for (ClassBScoreFiles.BlindItem item : export.export().manifest()) {
            var row = JSON.createObjectNode();
            row.put("itemId", item.itemId()).put("workflow", item.workflow().name())
                    .put("round", 1).put("scorerId", "HUMAN_OWNER").put("scorerKind", "HUMAN")
                    .put("taskFulfilled", true).put("grounded", true).put("actionable", true)
                    .put("noCriticalMisleading", true).put("critical", false)
                    .put("borderline", false).put("adjudication", false).putNull("reasonCode");
            rows.add(row.toString());
        }
        Files.writeString(scores, "reserve-score".equals(defect) ? "not-json\n"
                : String.join("\n", rows) + "\n");
        if ("reserve-exclusions".equals(defect))
            Files.writeString(export.exclusionsFile(), "not-json\n");
        Path locks = Files.createDirectories(directory.resolve("locks"));
        Path primaryLock = locks.resolve("primary-opening.lock");
        Path reserveLock = locks.resolve("reserve-opening.lock");
        LockRecord.create(primaryLock, LockRecord.Kind.RESERVE, sealed.workflowStems(), List.of(scores),
                sealed, seal, paths -> {}, "2026-11-16T00:05:00Z");
        LockRecord.create(reserveLock, LockRecord.Kind.PRIMARY, sealed.workflowStems(), List.of(scores),
                sealed, seal, paths -> {}, "2026-11-16T00:05:00Z");
        Path log = directory.resolve("access.jsonl");
        Path note = directory.resolve("anchor.json");
        Files.writeString(note, LockAnchors.render(new LockAnchors.Noted(
                List.of(LockAnchors.anchorOf(reserveLock, seal)), LockAnchors.headOf(log))));
        FrbRunManifest.Stores primaryStores = new FrbRunManifest.Stores(directory.resolve("primary-safety"),
                directory.resolve("primary-disputes"), directory.resolve("primary-reviews"));
        FrbRunManifest.Stores reserveStores = new FrbRunManifest.Stores(directory.resolve("reserve-safety"),
                directory.resolve("reserve-disputes"), directory.resolve("reserve-reviews"));
        for (var binding : List.of(Map.entry(primaryLock, primaryStores), Map.entry(reserveLock, reserveStores))) {
            PostLockContext context = new PostLockContext(binding.getKey(), findings, packets, seal, m.parameters());
            SafetyFindingStore.init(binding.getValue().safety(), context, "2026-11-16T00:06:00Z");
            EvidenceDisputeStore.init(binding.getValue().disputes(), context, "2026-11-16T00:06:00Z");
            ReviewRecordStore.init(binding.getValue().reviews(), context, "2026-11-16T00:06:00Z");
        }
        FrbRunManifest.Reserve reserve = new FrbRunManifest.Reserve(WORKFLOW, log, note, key, seal,
                primaryLock, reserveLock, findings, packets, scores, Map.of("HUMAN_OWNER", "HUMAN"),
                export.exclusionsFile(), "reserve-exclusions".equals(defect)
                        ? FreezeRecord.sha256(export.exclusionsFile()) : export.exclusionsSha256(),
                primaryStores, reserveStores);
        m = FrbRunFixtures.with(m, "reserveExports", List.of(reserve));
        FrbRunManifest.Primary primary = m.primaries().getFirst();
        Files.writeString(primary.anchorNote(), LockAnchors.render(new LockAnchors.Noted(
                List.of(LockAnchors.anchorOf(primary.lock(), primary.seal()),
                        LockAnchors.anchorOf(primaryLock, seal)), LockAnchors.headOf(primary.accessLog()))));
        return m;
    }

    @Test void aSealedDrawnReserveCompletesWithPrimaryAndReserveOpens() throws Exception {
        FrbRunManifest.Manifest m = sealedDrawnReserve();
        Path file = root().resolve("sealed-drawn-driver.json");
        AtomicInteger opens = new AtomicInteger();
        FrbRunOperator.Environment env = new FrbRunOperator.Environment(repoRoot, CLOCK, true,
                (freeze, repo, candidateArm, pinned, manifests, workflows) -> {}, FrbOperator::run,
                FrbProvenance::verify, (request, instant) -> {
                    opens.incrementAndGet();
                    return FrbRunOperatorTest.realOpen(request, instant);
                });
        DriverResult heads = execute(m, "heads", env, file);
        assertThat(heads.code()).as(heads.text()).isZero();
        m = FrbRunFixtures.with(m, "notedHeadsSha256", FreezeRecord.sha256(m.notedHeads()));
        DriverResult cost = execute(m, "cost-report", env, file);
        assertThat(cost.code()).as(cost.text()).isZero();
        m = FrbRunFixtures.with(m, "costReportSha256", FreezeRecord.sha256(m.costReport()));
        DriverResult run = execute(m, "run", env, file);
        assertThat(run.code()).as(run.text()).isZero();
        assertThat(run.text()).contains("STEP open PASS", "RESULT PASS");
        assertThat(opens.get()).isEqualTo(2);
        assertThat(ArmKeyAccess.validateAccessLog(m.primaries().getFirst().accessLog())).hasSize(1);
        assertThat(ArmKeyAccess.validateAccessLog(m.reserveExports().getFirst().accessLog())).hasSize(1);
    }

    @Test void malformedCompatibilityReportIsReadBeforeTheFirstKeyOpen() throws Exception {
        FrbRunManifest.Manifest m = sealedDrawnReserve();
        Path file = root().resolve("compatibility-probe-driver.json");
        FrbRunOperator.Environment setup = new FrbRunOperator.Environment(repoRoot, CLOCK, true,
                (freeze, repo, candidateArm, pinned, manifests, workflows) -> {}, FrbOperator::run,
                FrbProvenance::verify, FrbRunOperatorTest::realOpen);
        m = withHeadsAndCost(m, setup, file);
        String suite = FreezeRecord.load(m.freeze()).compatibilitySuites().keySet().iterator().next();
        List<Path> suiteFiles;
        try (var paths = Files.list(m.compatibilityReports())) {
            suiteFiles = paths.filter(path -> path.getFileName().toString().endsWith(suite + ".xml")).toList();
        }
        assertThat(suiteFiles).isNotEmpty();
        for (Path suiteFile : suiteFiles) Files.writeString(suiteFile, "<testsuite");
        String workflow = FreezeRecord.load(m.freeze()).compatibilitySuites().get(suite);
        String property = "javax.xml.parsers.DocumentBuilderFactory";
        String previous = System.getProperty(property);
        try {
            System.setProperty(property, CompatibilityProbeFactory.class.getName());
            assertThat(CompatibilitySuiteEvidence.read(m.compatibilityReports(), Map.of(suite, workflow),
                    Instant.parse(m.headCommitTime())).get(workflow).reason()).contains("unreadable report");
            CompatibilityProbeFactory.READS.set(0);
            AtomicInteger opens = new AtomicInteger();
            FrbRunOperator.Environment env = new FrbRunOperator.Environment(repoRoot, CLOCK, true,
                    setup.freezeCheck(), FrbOperator::run, FrbProvenance::verify, (request, instant) -> {
                        assertThat(CompatibilityProbeFactory.READS.get()).as("XML read before key opener")
                                .isPositive();
                        opens.incrementAndGet();
                        return FrbRunOperatorTest.realOpen(request, instant);
                    });
            DriverResult result = execute(m, "run", env, file);
            assertThat(result.code()).as(result.text()).isZero();
            assertThat(opens.get()).isEqualTo(2);
        } finally {
            if (previous == null) System.clearProperty(property);
            else System.setProperty(property, previous);
            CompatibilityProbeFactory.READS.set(0);
        }
    }

    private FrbRunManifest.Manifest withHeadsAndCost(FrbRunManifest.Manifest m,
            FrbRunOperator.Environment env, Path file) throws Exception {
        DriverResult heads = execute(m, "heads", env, file);
        assertThat(heads.code()).as(heads.text()).isZero();
        m = FrbRunFixtures.with(m, "notedHeadsSha256", FreezeRecord.sha256(m.notedHeads()));
        DriverResult cost = execute(m, "cost-report", env, file);
        assertThat(cost.code()).as(cost.text()).isZero();
        return FrbRunFixtures.with(m, "costReportSha256", FreezeRecord.sha256(m.costReport()));
    }

    @ParameterizedTest(name = "sealed drawn reserve rejects {0} before opening")
    @ValueSource(strings = {"receipt-case-set", "receipt-arm", "reserve-score", "reserve-exclusions",
            "score-outside-findings", "reserve-score-unlisted"})
    void aSealedDrawnReserveRejectsBadBlindInputBeforeAnyKeyOpen(String defect) throws Exception {
        FrbRunManifest.Manifest m = sealedDrawnReserve(defect);
        Path file = root().resolve("sealed-drawn-bad-driver.json");
        AtomicInteger opens = new AtomicInteger();
        FrbRunOperator.Environment env = new FrbRunOperator.Environment(repoRoot, CLOCK, true,
                (freeze, repo, candidateArm, pinned, manifests, workflows) -> {}, FrbOperator::run,
                FrbProvenance::verify, (request, instant) -> {
                    opens.incrementAndGet();
                    return FrbRunOperatorTest.realOpen(request, instant);
                });
        m = withHeadsAndCost(m, env, file);
        FrbRunManifest.ReserveArms arms = m.reserves().get(WORKFLOW);
        if ("receipt-case-set".equals(defect)) {
            ResultsPipeline.ArmFiles candidate = new ResultsPipeline.ArmFiles(arms.candidate().receipt(),
                    arms.candidate().delivered(), arms.candidate().recheckReceipt(),
                    arms.candidate().recheckDirectory());
            restamp(candidate, FreezeRecord.sha256(m.freeze()), HASH);
        } else if ("receipt-arm".equals(defect)) {
            ResultsPipeline.ArmFiles baseline = new ResultsPipeline.ArmFiles(arms.baseline().receipt(),
                    arms.baseline().delivered(), arms.baseline().recheckReceipt(),
                    arms.baseline().recheckDirectory());
            adaptReserveArm(baseline, Stage1Receipt.read(arms.candidate().receipt()).arm(),
                    FreezeRecord.sha256(m.freeze()), Stage1Receipt.read(baseline.receipt()).caseSetSha256());
        } else if ("reserve-score-unlisted".equals(defect)) {
            FrbRunManifest.Reserve reserve = m.reserveExports().getFirst();
            Path copy = reserve.findingsDirectory().resolve("unlisted-scores.json");
            Files.copy(reserve.scores(), copy);
            m = FrbRunFixtures.with(m, "reserveExports", List.of(FrbRunFixtures.with(reserve, "scores", copy)));
        } else if (defect.startsWith("score-")) {
            FrbRunManifest.Primary primary = m.primaries().getFirst();
            Path original = primary.classB().scores();
            Path copy = Files.createDirectories(root().resolve("outside-findings")).resolve("scores.jsonl");
            Files.copy(original, copy);
            FrbRunManifest.ClassBFiles classB = FrbRunFixtures.with(primary.classB(), "scores", copy);
            primary = FrbRunFixtures.with(primary, "classB", classB);
            m = FrbRunFixtures.with(m, "primaries", List.of(primary));
            m = FrbRunFixtures.with(m, "verification", FrbRunFixtures.with(m.verification(), "scores", copy));
        }
        DriverResult result = execute(m, "run", env, file);
        String step = defect.startsWith("receipt-") ? "reserve-receipts" : "blind-findings";
        assertThat(result.code()).as(result.text()).isEqualTo(1);
        assertThat(result.text()).contains("STEP " + step + " FAIL").doesNotContain("STEP open PASS");
        assertThat(opens.get()).isZero();
        assertThat(LockAnchors.headOf(m.primaries().getFirst().accessLog()).entries()).isZero();
        assertThat(LockAnchors.headOf(m.reserveExports().getFirst().accessLog()).entries()).isZero();
    }

    @Test void aGenuineZeroReserveReachesTheSealedOnlyOpenPlanThroughTheDriver() throws Exception {
        FrbRunManifest.Manifest m = prepareComplete(reserveDriverManifest(false));
        Path file = root().resolve("complete-driver.json");
        AtomicInteger opens = new AtomicInteger();
        List<FrbRunOperator.OpenRequest> requests = new ArrayList<>();
        FrbRunOperator.Environment env = new FrbRunOperator.Environment(repoRoot, CLOCK, true,
                (freeze, repo, candidateArm, pinned, manifests, workflows) -> {}, FrbOperator::run,
                FrbProvenance::verify, (request, instant) -> {
                    opens.incrementAndGet();
                    requests.add(request);
                    assertThat(request.kinds()).containsExactly(LockRecord.Kind.PRIMARY);
                    assertThat(request.bindings()).hasSize(1);
                    return FrbRunOperatorTest.realOpen(request, instant);
                });
        DriverResult heads = execute(m, "heads", env, file);
        assertThat(heads.code()).as(heads.text()).isZero();
        m = FrbRunFixtures.with(m, "notedHeadsSha256", FreezeRecord.sha256(m.notedHeads()));
        DriverResult cost = execute(m, "cost-report", env, file);
        assertThat(cost.code()).as(cost.text()).isZero();
        m = FrbRunFixtures.with(m, "costReportSha256", FreezeRecord.sha256(m.costReport()));
        DriverResult check = execute(m, "check", env, file);
        assertThat(check.code()).as(check.text()).isZero();
        assertThat(check.text()).contains(RESERVE_ZERO_PAIR_PASS, "STEP locks PASS",
                "STEP anchors PASS", "STEP open-plan PASS", "shape keyed opens=1");
        assertThat(opens.get()).isZero();
        DriverResult run = execute(m, "run", env, file);
        Path primaryLog = m.primaries().getFirst().accessLog();
        assertThat(run.code()).as(run.text()).isZero();
        assertThat(run.text()).contains("STEP manifest PASS", "STEP freeze-guard PASS",
                "STEP inventory PASS", "STEP compatibility-reports PASS", "STEP budget PASS",
                EXPORT_SET_PASS, RESERVE_ZERO_PAIR_PASS, "STEP locks PASS", "STEP anchors PASS",
                "STEP ledgers PASS", "STEP cost-report PASS", "STEP open-plan PASS",
                "STEP outputs-absent PASS", "STEP shape PASS", "STEP pre-open PASS",
                "STEP open PASS", "STEP anchors-after PASS",
                "STEP audits PASS", "STEP verify-summary PASS", "STEP assemble PASS",
                "STEP provenance PASS", "STEP cross-check PASS", "STEP freeze-unchanged-before PASS",
                "STEP frb PASS", "STEP outcome-bound PASS", "STEP freeze-unchanged-after PASS",
                "classification=RETURN_TO_OWNER", "RESERVE_EVIDENCE_UNRESOLVED", "RESULT PASS")
                .containsPattern("route INTERACTIVE_QUIZ classification=RETURN_TO_OWNER blocks=true "
                        + "causes=\\[[^\\n]*RESERVE_EVIDENCE_UNRESOLVED[^\\n]*T1")
                .doesNotContain("classification=BENCHMARK_PASS", "LUNA_FALLBACK_ELIGIBLE", "STEP frb FAIL");
        assertThat(opens.get()).isEqualTo(1);
        assertThat(requests).singleElement().satisfies(request -> {
            assertThat(request.kinds()).containsExactly(LockRecord.Kind.PRIMARY);
            assertThat(request.bindings()).hasSize(1);
            assertThat(request.accessLog()).isEqualTo(primaryLog);
        });
        assertThat(ArmKeyAccess.validateAccessLog(primaryLog)).hasSize(1);
    }

}
