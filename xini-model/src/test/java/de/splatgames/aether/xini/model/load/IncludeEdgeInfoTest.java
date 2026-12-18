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
package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable include-edge values and their shape constraints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeEdgeInfoTest {

    /**
     * Shared including file identity.
     */
    private static final ResourceId INCLUDER = ResourceId.parse("mem:/app.xini");
    /**
     * Shared target identity.
     */
    private static final ResourceId TARGET = ResourceId.parse("mem:/base.xini");

    @Test
    @DisplayName("accessors expose every validated component")
    void accessors() {
        final Span span = Span.of(0, 10, 21);
        final IncludeEdgeInfo edge = IncludeEdgeInfo.of(INCLUDER, span, "base.xini", "base.xini", false,
                IncludeEdgeInfo.Outcome.ENTERED, TARGET, null, null);

        assertAll(
                () -> assertThat(edge.includer()).isEqualTo(INCLUDER),
                () -> assertThat(edge.directive()).isEqualTo(span),
                () -> assertThat(edge.written()).isEqualTo("base.xini"),
                () -> assertThat(edge.request()).isEqualTo("base.xini"),
                () -> assertThat(edge.isOptional()).isFalse(),
                () -> assertThat(edge.outcome()).isEqualTo(IncludeEdgeInfo.Outcome.ENTERED),
                () -> assertThat(edge.target()).isEqualTo(TARGET),
                () -> assertThat(edge.failure()).isNull(),
                () -> assertThat(edge.detail()).isNull(),
                () -> assertThat(edge.isLoaded()).isTrue());
    }

    @Test
    @DisplayName("factory rejects inconsistent outcome components")
    void rejectsInconsistentShapes() {
        final Span span = Span.of(0, 0, 1);
        assertAll(
                () -> assertThatThrownBy(() -> IncludeEdgeInfo.of(INCLUDER, span, "x", "x", false,
                        IncludeEdgeInfo.Outcome.FAILED, null, null, null))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> IncludeEdgeInfo.of(INCLUDER, span, "x", "x", false,
                        IncludeEdgeInfo.Outcome.ENTERED, TARGET, IncludeEdgeInfo.Failure.CYCLE, null))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> IncludeEdgeInfo.of(INCLUDER, span, "x", "x", false,
                        IncludeEdgeInfo.Outcome.CACHED, null, null, null))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> IncludeEdgeInfo.of(INCLUDER, span, "x", "x", false,
                        IncludeEdgeInfo.Outcome.SKIPPED, null, null, null))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> IncludeEdgeInfo.of(INCLUDER, span, "x", "x", true,
                        IncludeEdgeInfo.Outcome.SKIPPED, TARGET, null, null))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> IncludeEdgeInfo.of(INCLUDER, span, "x", "x", false,
                        IncludeEdgeInfo.Outcome.FAILED, null, IncludeEdgeInfo.Failure.NOT_FOUND, "x".repeat(201)))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("directive positions distribute hashes across one includer")
    void hashesApartAcrossOneIncluder() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            final IncludeEdgeInfo edge = IncludeEdgeInfo.of(INCLUDER, Span.of(0, index, index + 1), "x", "x",
                    false, IncludeEdgeInfo.Outcome.FAILED, null, IncludeEdgeInfo.Failure.NOT_FOUND, null);
            hashes.add(edge.hashCode());
        }
        assertThat(hashes).hasSize(1_000);
    }

    @Test
    @DisplayName("hash uses enum names instead of JVM-local enum identities")
    void hashUsesEnumNames() {
        final Span span = Span.of(0, 10, 21);
        final IncludeEdgeInfo edge = IncludeEdgeInfo.of(INCLUDER, span, "base.xini", "base.xini", false,
                IncludeEdgeInfo.Outcome.FAILED, null, IncludeEdgeInfo.Failure.NOT_FOUND, null);
        int expected = span.hashCode();
        expected = 31 * expected + INCLUDER.hashCode();
        expected = 31 * expected + "base.xini".hashCode();
        expected = 31 * expected + "base.xini".hashCode();
        expected = 31 * expected + Boolean.hashCode(false);
        expected = 31 * expected + IncludeEdgeInfo.Outcome.FAILED.name().hashCode();
        expected *= 31;
        expected = 31 * expected + IncludeEdgeInfo.Failure.NOT_FOUND.name().hashCode();
        expected *= 31;

        assertThat(edge.hashCode()).isEqualTo(expected);
    }

    @Test
    @DisplayName("string form bounds the request and never contains detail")
    void boundedString() {
        final IncludeEdgeInfo edge = IncludeEdgeInfo.of(INCLUDER, Span.of(0, 0, 1), "x", "a".repeat(100),
                false, IncludeEdgeInfo.Outcome.FAILED, null, IncludeEdgeInfo.Failure.UNREADABLE, "private reason");

        assertThat(edge.toString()).startsWith("IncludeEdgeInfo[FAILED/UNREADABLE ")
                .endsWith("...]")
                .doesNotContain("private reason")
                .hasSizeLessThan(100);
    }
}
