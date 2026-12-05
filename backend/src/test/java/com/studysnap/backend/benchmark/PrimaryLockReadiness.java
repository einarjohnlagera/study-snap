package com.studysnap.backend.benchmark;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Class-B primary lock checks the same human coverage required by assembly. */
final class PrimaryLockReadiness {
    private PrimaryLockReadiness() {}

    static LockRecord.FindingsValidator asValidator(Path packets, Path scores,
            Map<String, ClassBScoreFiles.ScorerKind> scorers) {
        if (packets == null || scores == null || scorers == null || scorers.isEmpty())
            throw new InvalidEvidence("Primary validator inputs required");
        return findings -> {
            if (findings == null || !findings.equals(List.of(scores)))
                throw new InvalidEvidence("Primary scores must be the only finding");
            var manifest = ReserveDecisionRecord.manifestFromPackets(packets);
            if (manifest.isEmpty() || manifest.stream().anyMatch(ClassBScoreFiles.BlindItem::reserve))
                throw new InvalidEvidence("Primary manifest required");
            ClassBScoreFiles.validate(scores, manifest, scorers).requireFullHumanCoverage();
        };
    }
}
