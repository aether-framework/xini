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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeForm;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import de.splatgames.aether.nodes.diagnostic.message.MessageStyle;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared XINI code-space allocation and policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniCodeSpaceTest {

    @Test
    @DisplayName("the code space has XINI identity and explanation policy")
    void identityAndPolicyAreSpecified() {
        final CodeSpace space = XiniCodeSpace.SPACE;
        assertAll(
                () -> assertThat(space.key()).isEqualTo("XINI"),
                () -> assertThat(space.form()).isEqualTo(CodeForm.NUMERIC),
                () -> assertThat(space.displayName()).isEqualTo("XINI"),
                () -> assertThat(space.explanationRequirement())
                        .isEqualTo(ExplanationRequirement.ERRORS_AND_WARNINGS),
                () -> assertThat(space.messageStyle()).isEqualTo(MessageStyle.LOWERCASE_NO_PERIOD),
                () -> assertThat(space.documentationBase()).isNull());
    }

    @Test
    @DisplayName("the eighteen topic ranges are allocated in order")
    void rangesAreEighteenTopicBlocks() {
        assertThat(XiniCodeSpace.SPACE.ranges()).extracting(CodeRange::first, CodeRange::last).containsExactly(
                org.assertj.core.groups.Tuple.tuple(1, 99),
                org.assertj.core.groups.Tuple.tuple(100, 199),
                org.assertj.core.groups.Tuple.tuple(200, 249),
                org.assertj.core.groups.Tuple.tuple(1_000, 1_099),
                org.assertj.core.groups.Tuple.tuple(1_100, 1_199),
                org.assertj.core.groups.Tuple.tuple(1_200, 1_299),
                org.assertj.core.groups.Tuple.tuple(1_300, 1_399),
                org.assertj.core.groups.Tuple.tuple(1_400, 1_449),
                org.assertj.core.groups.Tuple.tuple(1_500, 1_519),
                org.assertj.core.groups.Tuple.tuple(1_600, 1_619),
                org.assertj.core.groups.Tuple.tuple(1_700, 1_739),
                org.assertj.core.groups.Tuple.tuple(2_000, 2_999),
                org.assertj.core.groups.Tuple.tuple(3_000, 3_999),
                org.assertj.core.groups.Tuple.tuple(4_000, 4_999),
                org.assertj.core.groups.Tuple.tuple(5_000, 5_999),
                org.assertj.core.groups.Tuple.tuple(6_000, 6_999),
                org.assertj.core.groups.Tuple.tuple(7_000, 7_999),
                org.assertj.core.groups.Tuple.tuple(8_000, 8_999));
    }

    @Test
    @DisplayName("numbers in allocation gaps are rejected by the verifier")
    void gapsAreNotAllocated() {
        final List<Integer> gaps = List.of(
                250, 999, 1_450, 1_499, 1_520, 1_599, 1_620, 1_699, 1_740, 1_999, 9_000, 9_999);
        for (final int number : gaps) {
            final String id = "XINI%04d".formatted(number);
            final List<String> problems = CodeSpaceVerifier.verify(
                    XiniCodeSpace.SPACE,
                    List.of(XiniCodeSpace.SPACE.declare(id, Severity.INFO, "probe")),
                    List.of());
            assertThat(problems).as(id).anyMatch(problem -> problem.startsWith("V5"));
        }
    }

    @Test
    @DisplayName("boundaries of allocation blocks pass the verifier range rule")
    void blockBoundariesAreAllocated() {
        final List<Integer> boundaries = List.of(1, 99, 100, 199, 200, 249, 1_000, 1_739, 2_000, 7_999, 8_000, 8_999);
        for (final int number : boundaries) {
            final String id = "XINI%04d".formatted(number);
            final List<String> problems = CodeSpaceVerifier.verify(
                    XiniCodeSpace.SPACE,
                    List.of(XiniCodeSpace.SPACE.declare(id, Severity.INFO, "probe")),
                    List.of());
            assertThat(problems).as(id).noneMatch(problem -> problem.startsWith("V5"));
        }
    }

    @Test
    @DisplayName("only four-digit uppercase XINI identifiers in range are accepted")
    void acceptsOnlyXiniForm() {
        assertAll(
                () -> assertThat(XiniCodeSpace.SPACE.accepts("XINI0001")).isTrue(),
                () -> assertThat(XiniCodeSpace.SPACE.accepts("XINI0000")).isFalse(),
                () -> assertThat(XiniCodeSpace.SPACE.accepts("xini0001")).isFalse(),
                () -> assertThat(XiniCodeSpace.SPACE.accepts("XINI001")).isFalse(),
                () -> assertThat(XiniCodeSpace.SPACE.accepts("XI0001")).isFalse(),
                () -> assertThat(XiniCodeSpace.SPACE.accepts("AN0001")).isFalse());
    }

    @Test
    @DisplayName("a registry rejects a second code space with the XINI key")
    void rejectsSecondSpaceWithSameKey() {
        final CodeSpace duplicate = CodeSpace.numeric("XINI").build();
        assertThatThrownBy(() -> CodeRegistry.builder()
                .add(XiniSyntaxCodes.EMPTY_KEY)
                .add(duplicate.declare("XINI4000", Severity.ERROR, "probe"))
                .build()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("two distinct code spaces share the key XINI");
    }
}
