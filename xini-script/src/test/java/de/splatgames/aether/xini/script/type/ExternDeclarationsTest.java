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

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the value that holds what one file declares.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExternDeclarationsTest {

    @Test
    @DisplayName("the empty value declares nothing")
    void startsEmpty() {
        assertThat(ExternDeclarations.EMPTY.clock()).isNull();
        assertThat(ExternDeclarations.EMPTY.random()).isNull();
        assertThat(ExternDeclarations.EMPTY.variables()).isEmpty();
        assertThat(ExternDeclarations.EMPTY.variable("A")).isNull();
        assertThat(ExternDeclarations.EMPTY.isVolatile("f")).isFalse();
        assertThat(ExternDeclarations.EMPTY.isRejected("f")).isFalse();
    }

    @Test
    @DisplayName("collections are copied and variables are found by their exact name")
    @SuppressWarnings("removal")
    void copiesCollections() {
        final Set<String> changing = new HashSet<>(Set.of("f"));
        final Set<String> rejected = new HashSet<>(Set.of("g"));
        final List<ExternDeclarations.Variable> variables =
                new ArrayList<>(List.of(variable("B", 1), variable("A", 2)));
        final ExternDeclarations declarations =
                ExternDeclarations.create(changing, rejected, span(3), null, variables);
        changing.add("late");
        rejected.clear();
        variables.clear();

        assertThat(declarations.isVolatile("f")).isTrue();
        assertThat(declarations.isVolatile("late")).isFalse();
        assertThat(declarations.isRejected("g")).isTrue();
        assertThat(declarations.isRejected("f")).isFalse();
        assertThat(declarations.clock()).isEqualTo(span(3));
        assertThat(declarations.random()).isNull();
        assertThat(declarations.variables()).containsExactly(variable("B", 1), variable("A", 2)).isUnmodifiable();
        assertThat(declarations.variable("A")).isEqualTo(variable("A", 2));
        assertThat(declarations.variable("a")).isNull();
    }

    @Test
    @DisplayName("null and a repeated variable are refused")
    @SuppressWarnings("removal")
    void refusesInvalidArguments() {
        assertThatNullPointerException().isThrownBy(
                () -> ExternDeclarations.create(null, Set.of(), null, null, List.of()));
        assertThatNullPointerException().isThrownBy(
                () -> ExternDeclarations.create(Set.of(), null, null, null, List.of()));
        assertThatNullPointerException().isThrownBy(
                () -> ExternDeclarations.create(Set.of(), Set.of(), null, null, null));
        assertThatNullPointerException().isThrownBy(() -> ExternDeclarations.create(Set.of(), Set.of(), null, null,
                Arrays.asList(variable("A", 1), null)));
        assertThatIllegalArgumentException().isThrownBy(() -> ExternDeclarations.create(Set.of(), Set.of(), null,
                null, List.of(variable("A", 1), variable("A", 2))));
        assertThatNullPointerException().isThrownBy(() -> new ExternDeclarations.Variable(null, "\"A\"", span(1)));
        assertThatNullPointerException().isThrownBy(() -> new ExternDeclarations.Variable("A", null, span(1)));
        assertThatNullPointerException().isThrownBy(() -> new ExternDeclarations.Variable("A", "\"A\"", null));
        assertThatNullPointerException().isThrownBy(() -> ExternDeclarations.EMPTY.isVolatile(null));
        assertThatNullPointerException().isThrownBy(() -> ExternDeclarations.EMPTY.isRejected(null));
        assertThatNullPointerException().isThrownBy(() -> ExternDeclarations.EMPTY.variable(null));
    }

    @Test
    @DisplayName("equal declarations are equal and the text names no variable")
    @SuppressWarnings("removal")
    void comparesByContent() {
        final ExternDeclarations first = ExternDeclarations.create(Set.of("f", "g"), Set.of(), span(1), span(2),
                List.of(variable("SECRET_NAME", 3)));
        final ExternDeclarations second = ExternDeclarations.create(Set.of("g", "f"), Set.of(), span(1), span(2),
                List.of(variable("SECRET_NAME", 3)));

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        assertThat(first).isNotEqualTo(ExternDeclarations.EMPTY).isNotEqualTo(ExternDeclarations.create(
                Set.of("f", "g"), Set.of(), span(1), null, List.of(variable("SECRET_NAME", 3))));
        assertThat(first.toString()).isEqualTo("ExternDeclarations[clock, random, 1 variables]");
        assertThat(variable("SECRET_NAME", 3).toString()).doesNotContain("SECRET_NAME");
    }

    /**
     * Creates a variable request.
     *
     * @param name variable name
     * @param start start of its span
     * @return variable request
     */
    @NotNull
    private static ExternDeclarations.Variable variable(@NotNull final String name, final int start) {
        return new ExternDeclarations.Variable(name, "\"" + name + "\"", span(start));
    }

    /**
     * Creates a span of one character.
     *
     * @param start start offset
     * @return span in the test source
     */
    @NotNull
    private static Span span(final int start) {
        return Span.of(0, start, start + 1);
    }
}
