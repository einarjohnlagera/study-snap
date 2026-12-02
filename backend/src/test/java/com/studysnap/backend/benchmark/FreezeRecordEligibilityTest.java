package com.studysnap.backend.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FreezeRecordEligibilityTest {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static final String SCHEMA = "SCHEMA_OR_PARSE";
    private static final String SHORT = "SHORT_DELIVERY";
    private static final String UNKNOWN = "UNKNOWN";
    private static final String INPUT_COUNT = "INPUT_COUNT_MISMATCH";
    private static final String HTTP = "HTTP_ERROR";
    private static final String MESSAGE = "Freeze lists a non-recheckable failure class: ";
    private static final Set<String> ALLOWED = Set.of(SCHEMA, SHORT,
            "DUPLICATE_DELIVERY", "EMPTY_DELIVERED_OUTPUT", "ASK_COMPANION_UNAVAILABLE",
            "PROVIDER_REJECTION");
    @TempDir Path temp;

    private static FreezeRecord record(Set<String> classes) {
        FreezeRecord base = PlacementFreezeRecordTest.record(null);
        return new FreezeRecord(base.gitCommit(), base.preregistrationSha256(), base.parametersSha256(),
                base.manifests(), base.prompts(), base.arms(), base.baselineModelsByRoute(),
                base.ownerApprovalDate(), classes, base.evidenceMappingSha256(),
                base.compatibilitySuites(), base.costForecastUsdPerDeliveredCase(), base.placementCommitments());
    }

    @Test void everyPreregisteredClassAndEmptySetLoad() throws Exception {
        for (String value : ALLOWED) {
            Path file = PlacementFreezeRecordTest.write(temp, record(Set.of(value)));
            assertThat(FreezeRecord.load(file).recheckEligibleFailureClasses()).containsExactly(value);
        }
        Path file = PlacementFreezeRecordTest.write(temp, record(ALLOWED));
        assertThat(FreezeRecord.load(file).recheckEligibleFailureClasses())
                .containsExactlyInAnyOrderElementsOf(ALLOWED);
        file = PlacementFreezeRecordTest.write(temp, record(Set.of()));
        assertThat(FreezeRecord.load(file).recheckEligibleFailureClasses()).isEmpty();
    }

    @Test void everyNonRecheckableClassIsNamedByTheLoadGuard() throws Exception {
        for (String value : List.of(UNKNOWN, INPUT_COUNT, HTTP, "TIMEOUT", "INPUT_DEFECT",
                "ARM_MISMATCH", "INCONCLUSIVE", "INCONCLUSIVE_SIGNAL_MISMATCH",
                "INCONCLUSIVE_NON_QUIESCENT_BATCH", "AppException",
                "GeneratedQuizGenerationFailedException", "AskCompanionUnavailableException",
                "schema_or_parse", " SCHEMA_OR_PARSE", "SCHEMA_OR_PARSE ", "SCHEMA_OR_PARSE_X")) {
            Path file = PlacementFreezeRecordTest.write(temp, record(Set.of(value)));
            assertThatThrownBy(() -> FreezeRecord.load(file))
                    .isInstanceOf(FreezeRecord.InvalidFreeze.class).hasMessage(MESSAGE + value);
        }
        Set<String> mixed = new LinkedHashSet<>(List.of(SCHEMA, UNKNOWN));
        Path file = PlacementFreezeRecordTest.write(temp, record(mixed));
        assertThatThrownBy(() -> FreezeRecord.load(file))
                .isInstanceOf(FreezeRecord.InvalidFreeze.class).hasMessage(MESSAGE + UNKNOWN);
        Path threeMembers = PlacementFreezeRecordTest.write(temp,
                record(Set.of(SCHEMA, SHORT, UNKNOWN)));
        assertThatThrownBy(() -> FreezeRecord.load(threeMembers))
                .isInstanceOf(FreezeRecord.InvalidFreeze.class).hasMessage(MESSAGE + UNKNOWN);
    }

    @Test void duplicateArrayMemberCollapsesIntoOneSetMember() throws Exception {
        Path file = PlacementFreezeRecordTest.write(temp, record(Set.of(SCHEMA)));
        ObjectNode node = (ObjectNode) JSON.readTree(file.toFile());
        ArrayNode members = (ArrayNode) node.path("recheckEligibleFailureClasses");
        members.add(SCHEMA);
        byte[] bytes = JSON.writeValueAsBytes(node);
        Files.write(file, bytes);
        Files.writeString(file.resolveSibling("freeze.json.sha256"), FreezeRecord.sha256(bytes));
        assertThat(FreezeRecord.load(file).recheckEligibleFailureClasses())
                .containsExactly(SCHEMA).hasSize(1);
    }

    /** Release-session audit addition (AX-3): the load guard runs AFTER the completeness block, so a null, empty or
     *  blank class element is refused as an incomplete record (never an NPE or an allowlist message). */
    @Test void nullAndBlankClassElementsStayIncompleteNotAllowlistRefusals() throws Exception {
        for (String value : java.util.Arrays.asList(null, "", " ")) {
            Set<String> classes = new LinkedHashSet<>(java.util.Arrays.asList(value));
            Path file = PlacementFreezeRecordTest.write(temp, record(classes));
            assertThatThrownBy(() -> FreezeRecord.load(file))
                    .isInstanceOf(FreezeRecord.InvalidFreeze.class).hasMessage("Incomplete freeze record");
        }
    }
}
