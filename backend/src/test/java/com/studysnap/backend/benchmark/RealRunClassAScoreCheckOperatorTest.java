package com.studysnap.backend.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Opt-in, key-free validation of the role-separated class-A files. */
class RealRunClassAScoreCheckOperatorTest {
    @TempDir Path temp;

    @Test void checkWhenPropertiesArePresent() throws Exception {
        String prefix = "llm.benchmark.realrun.classa.";
        if (System.getProperty(prefix + "packets") == null) return;
        Path packets = Path.of(System.getProperty(prefix + "packets"));
        Path mapping = Path.of(System.getProperty(prefix + "mapping"));
        Path p = Path.of(System.getProperty(prefix + "p"));
        Path s = Path.of(System.getProperty(prefix + "s"));
        String hProperty = System.getProperty(prefix + "h");
        Path h = hProperty == null ? temp.resolve("H.jsonl") : Path.of(hProperty);
        if (hProperty == null) Files.writeString(h, "");
        check(packets, mapping, p, s, h, RealRunDeclaredMissing.load(System.getProperty(prefix + "missing")));
    }

    static void check(Path packets, Path mappingFile, Path p, Path s, Path h) {
        check(packets, mappingFile, p, s, h, RealRunDeclaredMissing.NONE);
    }

    static void check(Path packets, Path mappingFile, Path p, Path s, Path h, RealRunDeclaredMissing missing) {
        ClassAPacketIndex index = ClassAPacketIndex.load(packets);
        EvidenceMapping mapping = EvidenceMapping.load(mappingFile);
        Map<String, ClassAScoreFilesV2.ItemScores> scores =
                ClassAScoreFilesV2.loadBlind(index, p, s, h, mapping);
        long pCount = scores.values().stream().filter(item -> item.p().status() == ClassAScoreFilesV2.Status.OK).count();
        long sCount = scores.values().stream().filter(item -> item.s().status() == ClassAScoreFilesV2.Status.OK).count();
        long hCount = scores.values().stream().filter(item -> item.h() != null).count();
        if (scores.size() != index.size() || !missing.coversClassA(scores))
            throw new ClassAScoreFilesV2.InvalidScoreFiles("Incomplete or invalid class-A scorer coverage");
        System.out.println("real-run class-A scores PASS items=" + index.size()
                + " p=" + pCount + " s=" + sCount + " h=" + hCount
                + " missingP=" + missing.p().size() + " missingS=" + missing.s().size());
    }

    @Test void onlyADeclaredItemMayHaveNoRow() throws Exception {
        Path p = RealRunClassAFixtures.scores(temp, "P");
        Path s = RealRunClassAFixtures.scores(temp, "S");
        Path h = temp.resolve("H.jsonl");
        Files.writeString(h, "");
        Path packets = RealRunClassAFixtures.dump().resolve("packets");
        Path mapping = RealRunClassAFixtures.mapping();
        Files.writeString(s, Files.readAllLines(s).getFirst() + "\n");
        var declared = new RealRunDeclaredMissing(Set.of(), Set.of("blind-00002"));
        check(packets, mapping, p, s, h, declared);
        var wrongScorer = new RealRunDeclaredMissing(Set.of("blind-00002"), Set.of());
        assertThatThrownBy(() -> check(packets, mapping, p, s, h, wrongScorer))
                .isInstanceOf(ClassAScoreFilesV2.InvalidScoreFiles.class);
        var unknown = new RealRunDeclaredMissing(Set.of(), Set.of("blind-00002", "blind-99999"));
        assertThatThrownBy(() -> check(packets, mapping, p, s, h, unknown))
                .isInstanceOf(ClassAScoreFilesV2.InvalidScoreFiles.class);
    }

    @Test void syntheticFilesRequireEveryValidRoleRow() throws Exception {
        Path p = RealRunClassAFixtures.scores(temp, "P");
        Path s = RealRunClassAFixtures.scores(temp, "S");
        Path h = temp.resolve("H.jsonl");
        Files.writeString(h, "");
        Path packets = RealRunClassAFixtures.dump().resolve("packets");
        Path mapping = RealRunClassAFixtures.mapping();
        check(packets, mapping, p, s, h);
        Files.writeString(s, Files.readAllLines(s).getFirst() + "\n");
        assertThatThrownBy(() -> check(packets, mapping, p, s, h))
                .isInstanceOf(ClassAScoreFilesV2.InvalidScoreFiles.class);
        Files.writeString(s, RealRunClassAFixtures.clean("blind-99999", "S") + "\n");
        assertThatThrownBy(() -> check(packets, mapping, p, s, h))
                .isInstanceOf(ClassAScoreFilesV2.InvalidScoreFiles.class);
    }
}
