/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */


package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies what a host grants and what it keeps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostGrantsTest {

    @Test
    @DisplayName("nothing is granted until the host says so")
    void startsEmpty() {
        assertThat(HostGrants.NONE.functions()).isEqualTo(HostSignatures.EMPTY);
        assertThat(HostGrants.NONE.grantsClock()).isFalse();
        assertThat(HostGrants.NONE.grantsRandom()).isFalse();
        assertThat(HostGrants.NONE.variables()).isEmpty();
        assertThat(HostGrants.NONE.grantsVariable("HOME")).isFalse();
        assertThat(HostGrants.NONE.grantsVariable("")).isFalse();
    }

    @Test
    @DisplayName("each method adds one grant and leaves the others and the receiver alone")
    void addsOneGrant() {
        final HostSignatures functions = HostSignatures.of(
                List.of(HostSignature.of("load", FunctionResultType.unit())));
        final HostGrants clock = HostGrants.NONE.withClock();
        final HostGrants all = clock.withFunctions(functions).withRandom().withVariables(List.of("HOME"));

        assertThat(HostGrants.NONE.grantsClock()).isFalse();
        assertThat(clock.grantsClock()).isTrue();
        assertThat(clock.grantsRandom()).isFalse();
        assertThat(all.grantsClock()).isTrue();
        assertThat(all.grantsRandom()).isTrue();
        assertThat(all.functions()).isSameAs(functions);
        assertThat(all.withFunctions(HostSignatures.EMPTY).functions().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("variables are replaced, copied, sorted and compared exactly")
    void holdsVariables() {
        final List<String> names = new ArrayList<>(List.of("b", "a", "B", "a"));
        final HostGrants grants = HostGrants.NONE.withVariables(names);
        names.add("late");

        assertThat(grants.variables()).containsExactly("B", "a", "b").isUnmodifiable();
        assertThat(grants.grantsVariable("a")).isTrue();
        assertThat(grants.grantsVariable("A")).isFalse();
        assertThat(grants.grantsVariable("late")).isFalse();
        assertThat(grants.withVariables(List.of("c")).variables()).containsExactly("c");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "A=B", "=C:", "A\0B"})
    @DisplayName("a name that no environment can hold is refused")
    void refusesImpossibleNames(@NotNull final String name) {
        assertThatIllegalArgumentException().isThrownBy(() -> HostGrants.NONE.withVariables(List.of("A", name)));
        assertThat(HostGrants.NONE.withVariables(List.of("A")).grantsVariable(name)).isFalse();
    }

    @Test
    @DisplayName("null arguments and elements are refused")
    void refusesNull() {
        assertThatNullPointerException().isThrownBy(() -> HostGrants.NONE.withFunctions(null));
        assertThatNullPointerException().isThrownBy(() -> HostGrants.NONE.withVariables(null));
        assertThatNullPointerException().isThrownBy(
                () -> HostGrants.NONE.withVariables(Arrays.asList("A", null)));
        assertThatNullPointerException().isThrownBy(() -> HostGrants.NONE.grantsVariable(null));
    }

    @Test
    @DisplayName("equal grants are equal and the text names no variable")
    void comparesByContent() {
        final HostGrants first = HostGrants.NONE.withClock().withVariables(List.of("SECRET_NAME", "B"));
        final HostGrants second = HostGrants.NONE.withVariables(List.of("B", "SECRET_NAME")).withClock();

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        assertThat(first).isNotEqualTo(second.withRandom()).isNotEqualTo(HostGrants.NONE.withClock())
                .isNotEqualTo(HostGrants.NONE.withRandom().withVariables(List.of("SECRET_NAME", "B")));
        assertThat(first.toString()).isEqualTo("HostGrants[0 functions, clock, 2 variables]");
        assertThat(HostGrants.NONE.toString()).isEqualTo("HostGrants[0 functions, 0 variables]");
    }

    @Test
    @DisplayName("no write is granted at first; all writes cover every path; a prefix covers whole segments only")
    void grantsWrites() {
        final HostGrants below = HostGrants.NONE.withWritesBelow(List.of(XiniPath.parse("a"), XiniPath.parse("c.d")));

        assertThat(HostGrants.NONE.grantsAnyWrite()).isFalse();
        assertThat(HostGrants.NONE.grantsWrite(XiniPath.parse("a"))).isFalse();
        assertThat(HostGrants.NONE.withWrites().grantsWrite(XiniPath.parse("x.y"))).isTrue();
        assertThat(below.grantsWrite(XiniPath.parse("a"))).isTrue();
        assertThat(below.grantsWrite(XiniPath.parse("a.b"))).isTrue();
        assertThat(below.grantsWrite(XiniPath.parse("ab"))).isFalse();
        assertThat(below.grantsWrite(XiniPath.parse("c"))).isFalse();
        assertThat(below.grantsWrite(XiniPath.parse("c.d.e"))).isTrue();
        assertThat(HostGrants.NONE.withWritesBelow(List.of()).grantsAnyWrite()).isFalse();
        assertThat(HostGrants.NONE.withWritesBelow(List.of(XiniPath.root())).grantsWrite(XiniPath.parse("z")))
                .isTrue();
        assertThat(below.withWrites().withWritesBelow(List.of(XiniPath.parse("q"))).grantsWrite(XiniPath.parse("a")))
                .as("a prefix list replaces all writes").isFalse();
        assertThat(below).isEqualTo(HostGrants.NONE.withWritesBelow(List.of(XiniPath.parse("c.d"),
                XiniPath.parse("a")))).isNotEqualTo(HostGrants.NONE.withWrites()).isNotEqualTo(HostGrants.NONE);
        assertThat(below.hashCode()).isEqualTo(HostGrants.NONE.withWritesBelow(List.of(XiniPath.parse("c.d"),
                XiniPath.parse("a"))).hashCode());
        assertThat(below.toString()).isEqualTo("HostGrants[0 functions, 0 variables, 2 write prefixes]");
        assertThat(HostGrants.NONE.withWrites().toString())
                .isEqualTo("HostGrants[0 functions, 0 variables, all writes]");
        assertThatNullPointerException().isThrownBy(() -> HostGrants.NONE.withWritesBelow(null));
        assertThatNullPointerException().isThrownBy(() -> HostGrants.NONE.withWritesBelow(
                Arrays.asList(XiniPath.parse("a"), null)));
        assertThatNullPointerException().isThrownBy(() -> HostGrants.NONE.grantsWrite(null));
    }
}
