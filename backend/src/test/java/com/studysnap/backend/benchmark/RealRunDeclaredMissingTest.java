package com.studysnap.backend.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RealRunDeclaredMissingTest {
    @TempDir Path temp;

    @Test void noFileDeclaresNothing() {
        assertThat(RealRunDeclaredMissing.load(null)).isEqualTo(RealRunDeclaredMissing.NONE);
        assertThat(RealRunDeclaredMissing.load(" ")).isEqualTo(RealRunDeclaredMissing.NONE);
    }

    @Test void loadsBothScorerLists() throws Exception {
        assertThat(load("{\"P\":[\"blind-00001\"],\"S\":[]}"))
                .isEqualTo(new RealRunDeclaredMissing(Set.of("blind-00001"), Set.of()));
    }

    @Test void malformedListsAreRefused() {
        for (String body : new String[] {"[]", "{\"P\":[]}", "{\"P\":[],\"S\":[],\"H\":[]}",
                "{\"P\":{},\"S\":[]}", "{\"P\":[1],\"S\":[]}", "{\"P\":[\"item-1\"],\"S\":[]}",
                "{\"P\":[\"blind-1\",\"blind-1\"],\"S\":[]}", "not json"}) {
            assertThatThrownBy(() -> load(body)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test void coverageNeedsEveryIdScoredOrDeclaredAndNeverBoth() {
        Set<String> all = Set.of("blind-1", "blind-2");
        assertThat(RealRunDeclaredMissing.covers(all, Set.of("blind-1"), Set.of("blind-2"))).isTrue();
        assertThat(RealRunDeclaredMissing.covers(all, all, Set.of())).isTrue();
        assertThat(RealRunDeclaredMissing.covers(all, Set.of("blind-1"), Set.of())).isFalse();
        assertThat(RealRunDeclaredMissing.covers(all, all, Set.of("blind-2"))).isFalse();
        assertThat(RealRunDeclaredMissing.covers(all, all, Set.of("blind-9"))).isFalse();
    }

    private RealRunDeclaredMissing load(String body) throws Exception {
        Path file = temp.resolve("missing.json");
        Files.writeString(file, body);
        return RealRunDeclaredMissing.load(file.toString());
    }
}
