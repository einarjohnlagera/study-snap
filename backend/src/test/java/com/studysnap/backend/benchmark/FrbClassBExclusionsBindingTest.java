package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Exercises the runtime binding against the existing file-backed FRB fixture. */
class FrbClassBExclusionsBindingTest {
    private static final String WORKFLOW = "STUDY_TIP";
    private static final String PRIMARY_ROLE = "primary.exclusions";
    private static final String PROVENANCE_PRIMARY_ROLE = "primary.2.exclusions";
    private static final String RESERVE_ROLE = "reserve." + WORKFLOW + ".exclusions";
    private static final String PRIMARY_EXCLUDED = "primary-excluded";
    private static final String RESERVE_EXCLUDED = "reserve-0";
    private static final String ACCESS_LOG_NAME = "assembler-access.jsonl";
    private static final String OPENED = "2026-11-16T00:02:00Z";
    private static final String HUMAN = "HUMAN_OWNER";
    private static final Map<String, ClassBScoreFiles.ScorerKind> SCORERS =
            Map.of(HUMAN, ClassBScoreFiles.ScorerKind.HUMAN);
    private static final String PRIMARY_ROW = "{\"caseId\":\"" + PRIMARY_EXCLUDED
            + "\",\"reason\":\"" + PlacementSidecar.MISSING_ARM_OUTPUT + "\",\"arms\":[\"CANDIDATE\"]}\n";
    private static final String RESERVE_ROW = "{\"caseId\":\"" + RESERVE_EXCLUDED
            + "\",\"reason\":\"" + PlacementSidecar.MISSING_ARM_OUTPUT + "\",\"arms\":[\"CANDIDATE\"]}\n";
    @TempDir Path temp;

    private record Fixture(FrbBundleAssembler.Assembled assembled, ResultsPipeline.FrbRunInput run,
                           ResultsPipeline.FrbInput frb, Path primaryArtifact, Path reserveArtifact) {}

    private Fixture fixture(boolean withExclusions) throws Exception {
        FrbBundleAssemblerTest builder = new FrbBundleAssemblerTest();
        builder.temp = temp.resolve("fixture");
        Files.createDirectories(builder.temp);
        Method setup = FrbBundleAssemblerTest.class.getDeclaredMethod("setup", boolean.class);
        setup.setAccessible(true);
        Object existing = setup.invoke(builder, true);
        FrbBundleAssembler.Assembled assembled = (FrbBundleAssembler.Assembled) component(existing, "assembled");
        ResultsPipeline.FrbRunInput run = (ResultsPipeline.FrbRunInput) component(existing, "run");
        ResultsPipeline.FrbInput frb = (ResultsPipeline.FrbInput) component(existing, "frb");
        if (!withExclusions) return new Fixture(assembled, run, frb, null, null);

        Path primary = temp.resolve("primary-exclusions.jsonl");
        Path reserve = temp.resolve("reserve-exclusions.jsonl");
        Files.writeString(primary, PRIMARY_ROW);
        Files.writeString(reserve, RESERVE_ROW);
        TreeMap<String, String> digests = new TreeMap<>(assembled.digests());
        digests.put(PRIMARY_ROLE, FreezeRecord.sha256(primary));
        digests.put(RESERVE_ROLE, FreezeRecord.sha256(reserve));
        assembled = new FrbBundleAssembler.Assembled(assembled.bundle(), assembled.expansionOutcomeByWorkflow(),
                assembled.expansionFindings(), assembled.classAAssemblies(), assembled.classB(), digests);
        frb = withArtifacts(frb, primary, FreezeRecord.sha256(primary), reserve, FreezeRecord.sha256(reserve));
        return new Fixture(assembled, run, frb, primary, reserve);
    }

    private FrbPipelineTest.Fixture provenanceFixture() throws Exception {
        FrbPipelineTest builder = new FrbPipelineTest();
        builder.temp = temp.resolve("provenance");
        Files.createDirectories(builder.temp);
        return builder.fixture(true, 0);
    }

    private Fixture assembledFromSealedExclusions() throws Exception {
        FrbBundleAssemblerTest builder = new FrbBundleAssemblerTest();
        builder.temp = temp.resolve("sealed-fixture");
        Files.createDirectories(builder.temp);
        Method setup = FrbBundleAssemblerTest.class.getDeclaredMethod("setup", boolean.class);
        setup.setAccessible(true);
        Object existing = setup.invoke(builder, true);
        ResultsPipeline.FrbRunInput run = (ResultsPipeline.FrbRunInput) component(existing, "run");
        ResultsPipeline.FrbInput original = (ResultsPipeline.FrbInput) component(existing, "frb");
        ClassASources classA = (ClassASources) component(component(existing, "a"), "sources");

        Path manifest = run.manifests().get("classB.primary");
        Files.writeString(manifest, Files.readString(manifest)
                + "{\"fixtureId\":\"" + PRIMARY_EXCLUDED + "\",\"workflow\":\"" + WORKFLOW + "\"}\n");
        ObjectNode freeze = (ObjectNode) IntegritySupport.JSON.readTree(run.freeze().toFile());
        ((ObjectNode) freeze.get("manifests")).put(manifest.toAbsolutePath().toString(),
                FreezeRecord.sha256(manifest));
        Files.writeString(run.freeze(), freeze.toString());
        Files.writeString(IntegritySupport.detached(run.freeze()), FreezeRecord.sha256(run.freeze()));

        ClassBEvidenceAssemblerExclusionsTest exporter = new ClassBEvidenceAssemblerExclusionsTest();
        exporter.temp = temp.resolve("sealed-exports");
        Files.createDirectories(exporter.temp);
        Method export = ClassBEvidenceAssemblerExclusionsTest.class.getDeclaredMethod("export",
                Path.class, boolean.class, List.class, String.class, boolean.class);
        export.setAccessible(true);
        Object primaryFiles = export.invoke(exporter, exporter.temp.resolve("primary"), false,
                List.of("tip"), PRIMARY_EXCLUDED, true);
        Object reserveFiles = export.invoke(exporter, exporter.temp.resolve("reserve"), true,
                java.util.stream.IntStream.range(1, 30).mapToObj(i -> "reserve-" + i).toList(),
                RESERVE_EXCLUDED, false);
        ClassBExport primary = (ClassBExport) component(primaryFiles, "source");
        ClassBExport reserve = (ClassBExport) component(reserveFiles, "source");
        Path primarySeal = (Path) component(primaryFiles, "seal");
        Path primaryLock = (Path) component(primaryFiles, "lock");
        Path reserveSeal = (Path) component(reserveFiles, "seal");
        Path reserveLock = (Path) component(reserveFiles, "lock");
        ClassBScoreFiles.Validated scores = ClassBScoreFiles.validate(primary.scoresFile(),
                ReserveDecisionRecord.manifestFromPackets(primary.packetDirectory()), SCORERS);
        var decisions = ReserveDecisionRecord.compute(primary.packetDirectory(), scores,
                EvidenceMapping.load(run.mapping()), Set.of(WORKFLOW));
        Path decision = temp.resolve("sealed-decision.json");
        ReserveDecisionRecord.create(decision, decisions, LockRecord.load(primaryLock), primaryLock,
                primary.scoresFile(), primary.packetDirectory(), primarySeal, OPENED);
        ClassBSources classB = new ClassBSources(run.freeze(), run.parameters(), run.mapping(),
                run.candidate().receipt(), run.manifests(), primary, Map.of(WORKFLOW, reserve),
                decision, primarySeal, primaryLock);
        FrbBundleAssembler.Assembled assembled = FrbBundleAssembler.assemble(
                new FrbBundleAssembler.Sources(List.of(classA), classB));

        ResultsPipeline.PrimaryExport primaryLog = new ResultsPipeline.PrimaryExport(
                primarySeal.getParent().resolve(ACCESS_LOG_NAME), primarySeal, primaryLock,
                primary.scoresFile().getParent(), primary.exclusionsFileOrNull(),
                primary.expectedExclusionsSha256OrNull());
        ResultsPipeline.ReserveExport originalReserve = original.provenance().reserves().get(WORKFLOW);
        ResultsPipeline.ReserveExport reserveLog = new ResultsPipeline.ReserveExport(WORKFLOW,
                reserveSeal.getParent().resolve(ACCESS_LOG_NAME), reserveSeal,
                originalReserve.lockForPrimaryOpening(), reserveLock, reserve.scoresFile().getParent(),
                reserve.packetDirectory(), reserve.scoresFile(), SCORERS,
                reserve.exclusionsFileOrNull(), reserve.expectedExclusionsSha256OrNull());
        ResultsPipeline.ReserveVerification verification = new ResultsPipeline.ReserveVerification(
                primary.packetDirectory(), primarySeal, primary.scoresFile(), SCORERS,
                Set.of(WORKFLOW), primaryLock);
        ResultsPipeline.FrbInput frb = new ResultsPipeline.FrbInput(assembled.bundle(), decision, verification,
                new ResultsPipeline.ProvenanceLogs(
                        List.of(original.provenance().primaries().getFirst(), primaryLog),
                        Map.of(WORKFLOW, reserveLog)));
        return new Fixture(assembled, run, frb, primary.exclusionsFileOrNull(), reserve.exclusionsFileOrNull());
    }

    private static Object component(Object record, String name) throws Exception {
        Method accessor = record.getClass().getDeclaredMethod(name);
        accessor.setAccessible(true);
        return accessor.invoke(record);
    }

    private static ResultsPipeline.FrbInput withArtifacts(ResultsPipeline.FrbInput frb,
            Path primaryFile, String primaryHash, Path reserveFile, String reserveHash) {
        List<ResultsPipeline.PrimaryExport> primaries = new ArrayList<>();
        for (ResultsPipeline.PrimaryExport export : frb.provenance().primaries()) {
            if (export.lockFile().equals(frb.verification().primaryLockFile()))
                primaries.add(new ResultsPipeline.PrimaryExport(export.accessLog(), export.sealFile(),
                        export.lockFile(), export.findingsDirectory(), primaryFile, primaryHash));
            else primaries.add(export);
        }
        ResultsPipeline.ReserveExport old = frb.provenance().reserves().get(WORKFLOW);
        ResultsPipeline.ReserveExport reserve = new ResultsPipeline.ReserveExport(old.workflow(),
                old.reserveKeyAccessLog(), old.sealFile(), old.lockForPrimaryOpening(),
                old.lockForReserveOpening(), old.findingsDirectory(), old.reservePacketDirectory(),
                old.scoresFile(), old.scorers(), reserveFile, reserveHash);
        return new ResultsPipeline.FrbInput(frb.bundle(), frb.reserveRecordFile(), frb.verification(),
                new ResultsPipeline.ProvenanceLogs(primaries, Map.of(WORKFLOW, reserve)));
    }

    @Test void primaryAndDrawnReserveBindWithTheirOwnExclusions() throws Exception {
        Fixture fixture = fixture(true);
        FrbBundleAssembler.requireBound(fixture.assembled(), fixture.run(), fixture.frb());
        FrbPipelineTest.Fixture provenance = provenanceFixture();
        ResultsPipeline.FrbInput bound = withArtifacts(provenance.frb(), fixture.primaryArtifact(),
                FreezeRecord.sha256(fixture.primaryArtifact()), fixture.reserveArtifact(),
                FreezeRecord.sha256(fixture.reserveArtifact()));
        assertThat(FrbProvenance.verify(provenance.run(), bound).hashes())
                .containsEntry(PROVENANCE_PRIMARY_ROLE, FreezeRecord.sha256(fixture.primaryArtifact()))
                .containsEntry(RESERVE_ROLE, FreezeRecord.sha256(fixture.reserveArtifact()));
    }

    @Test void fileBackedAssemblerDigestsBindTheSealedPrimaryAndDrawnReserve() throws Exception {
        Fixture fixture = assembledFromSealedExclusions();
        assertThat(fixture.assembled().digests())
                .containsEntry(PRIMARY_ROLE, FreezeRecord.sha256(fixture.primaryArtifact()))
                .containsEntry(RESERVE_ROLE, FreezeRecord.sha256(fixture.reserveArtifact()));
        assertThat(fixture.assembled().classB().primary().excludedCaseIds()).containsExactly(PRIMARY_EXCLUDED);
        assertThat(fixture.assembled().classB().reserveParts().getFirst().facts().excludedCaseIds())
                .containsExactly(RESERVE_EXCLUDED);
        FrbBundleAssembler.requireBound(fixture.assembled(), fixture.run(), fixture.frb());
    }

    @Test void existingNoExclusionsPathStillBinds() throws Exception {
        Fixture fixture = fixture(false);
        FrbBundleAssembler.requireBound(fixture.assembled(), fixture.run(), fixture.frb());
        FrbPipelineTest.Fixture provenance = provenanceFixture();
        assertThat(FrbProvenance.verify(provenance.run(), provenance.frb()).hashes())
                .doesNotContainKey(RESERVE_ROLE);
    }

    @Test void changedArtifactIsRefusedByBindingAndProvenance() throws Exception {
        Fixture fixture = fixture(true);
        Files.writeString(fixture.primaryArtifact(), PRIMARY_ROW + PRIMARY_ROW);
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(fixture.assembled(), fixture.run(), fixture.frb()))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageContaining(PRIMARY_ROLE);
        FrbPipelineTest.Fixture provenance = provenanceFixture();
        ResultsPipeline.FrbInput changed = withArtifacts(provenance.frb(), fixture.primaryArtifact(),
                fixture.assembled().digests().get(PRIMARY_ROLE), fixture.reserveArtifact(),
                FreezeRecord.sha256(fixture.reserveArtifact()));
        assertThatThrownBy(() -> FrbProvenance.verify(provenance.run(), changed))
                .isInstanceOf(ResultsPipeline.InvalidInput.class).hasMessageContaining("Exclusions hash differs");
    }

    @Test void independentlyHashedDifferentArtifactIsRefusedByBinding() throws Exception {
        Fixture fixture = fixture(true);
        Path other = temp.resolve("other-primary.jsonl");
        Files.writeString(other, PRIMARY_ROW + PRIMARY_ROW);
        ResultsPipeline.FrbInput wrong = withArtifacts(fixture.frb(), other, FreezeRecord.sha256(other),
                fixture.reserveArtifact(), FreezeRecord.sha256(fixture.reserveArtifact()));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(fixture.assembled(), fixture.run(), wrong))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageContaining(PRIMARY_ROLE);
        FrbPipelineTest.Fixture provenance = provenanceFixture();
        ResultsPipeline.FrbInput independentlyHashed = withArtifacts(provenance.frb(), other,
                FreezeRecord.sha256(other), fixture.reserveArtifact(),
                FreezeRecord.sha256(fixture.reserveArtifact()));
        assertThat(FrbProvenance.verify(provenance.run(), independentlyHashed).hashes())
                .containsEntry(PROVENANCE_PRIMARY_ROLE, FreezeRecord.sha256(other));
    }

    @Test void primaryArtifactCannotStandInForDrawnReserve() throws Exception {
        Fixture fixture = fixture(true);
        ResultsPipeline.FrbInput wrong = withArtifacts(fixture.frb(), fixture.primaryArtifact(),
                FreezeRecord.sha256(fixture.primaryArtifact()), fixture.primaryArtifact(),
                FreezeRecord.sha256(fixture.primaryArtifact()));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(fixture.assembled(), fixture.run(), wrong))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageContaining(RESERVE_ROLE);
    }

    @Test void unassembledReserveExclusionsAreRefused() throws Exception {
        Fixture fixture = fixture(false);
        Path extra = temp.resolve("unassembled-reserve.jsonl");
        Files.writeString(extra, RESERVE_ROW);
        ResultsPipeline.FrbInput wrong = withArtifacts(fixture.frb(), null, null,
                extra, FreezeRecord.sha256(extra));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(fixture.assembled(), fixture.run(), wrong))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageContaining("Class-B reserve exclusions differ");
    }

    @Test void assembledArtifactsCannotBeOmittedFromEitherRuntimeSlot() throws Exception {
        Fixture fixture = fixture(true);
        ResultsPipeline.FrbInput noPrimary = withArtifacts(fixture.frb(), null, null,
                fixture.reserveArtifact(), FreezeRecord.sha256(fixture.reserveArtifact()));
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(fixture.assembled(), fixture.run(), noPrimary))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageContaining(PRIMARY_ROLE);
        ResultsPipeline.FrbInput noReserve = withArtifacts(fixture.frb(), fixture.primaryArtifact(),
                FreezeRecord.sha256(fixture.primaryArtifact()), null, null);
        assertThatThrownBy(() -> FrbBundleAssembler.requireBound(fixture.assembled(), fixture.run(), noReserve))
                .isInstanceOf(InvalidFrbBundle.class).hasMessageContaining(RESERVE_ROLE);
    }

    @Test void artifactAndDigestMustBeSuppliedTogetherForBothExports() throws Exception {
        Fixture fixture = fixture(true);
        FrbPipelineTest.Fixture provenance = provenanceFixture();
        for (boolean primary : List.of(true, false)) {
            ResultsPipeline.FrbInput noHash = withArtifacts(provenance.frb(), fixture.primaryArtifact(),
                    primary ? null : FreezeRecord.sha256(fixture.primaryArtifact()),
                    fixture.reserveArtifact(), primary ? FreezeRecord.sha256(fixture.reserveArtifact()) : null);
            assertThatThrownBy(() -> FrbProvenance.verify(provenance.run(), noHash))
                    .isInstanceOf(ResultsPipeline.InvalidInput.class)
                    .hasMessageContaining("must be supplied together");
            ResultsPipeline.FrbInput noFile = withArtifacts(provenance.frb(),
                    primary ? null : fixture.primaryArtifact(), FreezeRecord.sha256(fixture.primaryArtifact()),
                    primary ? fixture.reserveArtifact() : null, FreezeRecord.sha256(fixture.reserveArtifact()));
            assertThatThrownBy(() -> FrbProvenance.verify(provenance.run(), noFile))
                    .isInstanceOf(ResultsPipeline.InvalidInput.class)
                    .hasMessageContaining("must be supplied together");
        }
    }

    @Test void wrongReserveDigestIsRefusedAndOldConstructorsRemainAvailable() throws Exception {
        Fixture fixture = fixture(true);
        FrbPipelineTest.Fixture provenance = provenanceFixture();
        ResultsPipeline.FrbInput wrong = withArtifacts(provenance.frb(), fixture.primaryArtifact(),
                FreezeRecord.sha256(fixture.primaryArtifact()), fixture.reserveArtifact(), "0".repeat(64));
        assertThatThrownBy(() -> FrbProvenance.verify(provenance.run(), wrong))
                .isInstanceOf(ResultsPipeline.InvalidInput.class).hasMessageContaining("Exclusions hash differs");

        ResultsPipeline.ReserveExport old = fixture.frb().provenance().reserves().get(WORKFLOW);
        ResultsPipeline.ReserveExport nine = new ResultsPipeline.ReserveExport(old.workflow(),
                old.reserveKeyAccessLog(), old.sealFile(), old.lockForPrimaryOpening(),
                old.lockForReserveOpening(), old.findingsDirectory(), old.reservePacketDirectory(),
                old.scoresFile(), old.scorers());
        ResultsPipeline.ReserveExport six = new ResultsPipeline.ReserveExport(old.workflow(),
                old.reserveKeyAccessLog(), old.sealFile(), old.lockForPrimaryOpening(),
                old.lockForReserveOpening(), old.findingsDirectory());
        assertThat(nine.exclusionsFileOrNull()).isNull();
        assertThat(nine.expectedExclusionsSha256OrNull()).isNull();
        assertThat(six.exclusionsFileOrNull()).isNull();
        assertThat(six.expectedExclusionsSha256OrNull()).isNull();
    }

    /** Release-session audit addition: relaxing the class-B side must keep the CLASS-A requirement. A class-A primary
     *  export with no exclusions file must still be refused at provenance (no test reached this branch before). */
    @Test void classAPrimaryWithoutExclusionsIsStillRefused() throws Exception {
        FrbPipelineTest.Fixture provenance = provenanceFixture();
        ResultsPipeline.FrbInput frb = provenance.frb();
        List<ResultsPipeline.PrimaryExport> primaries = new ArrayList<>();
        boolean stripped = false;
        for (ResultsPipeline.PrimaryExport export : frb.provenance().primaries()) {
            if (!stripped && !export.lockFile().equals(frb.verification().primaryLockFile())
                    && export.exclusionsFileOrNull() != null) {
                primaries.add(new ResultsPipeline.PrimaryExport(export.accessLog(), export.sealFile(),
                        export.lockFile(), export.findingsDirectory(), null, null));
                stripped = true;
            } else primaries.add(export);
        }
        assertThat(stripped).as("fixture has a class-A primary carrying exclusions").isTrue();
        ResultsPipeline.FrbInput withoutClassAExclusions = new ResultsPipeline.FrbInput(frb.bundle(),
                frb.reserveRecordFile(), frb.verification(),
                new ResultsPipeline.ProvenanceLogs(primaries, frb.provenance().reserves()));
        assertThatThrownBy(() -> FrbProvenance.verify(provenance.run(), withoutClassAExclusions))
                .isInstanceOf(ResultsPipeline.InvalidInput.class)
                .hasMessageContaining("Class-A exclusions required");
    }
}
