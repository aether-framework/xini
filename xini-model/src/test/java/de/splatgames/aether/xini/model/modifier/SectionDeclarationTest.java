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
package de.splatgames.aether.xini.model.modifier;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies section-declaration validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionDeclarationTest {

    /**
     * Shared source identity for structural fixtures.
     */
    private static final ResourceId RESOURCE = ResourceId.parse("mem:/app.xini");
    /**
     * Shared complete header span.
     */
    private static final Span HEADER = Span.of(SourceId.of(0), 4, 10);
    /**
     * Shared path span.
     */
    private static final Span PATH = Span.of(SourceId.of(0), 5, 8);

    @Test
    @DisplayName("a declaration exposes all validated source facts")
    void components() {
        final SectionDeclaration declaration = SectionDeclaration.of(
                XiniPath.of("a", "b"), RESOURCE, 1, HEADER, PATH, 3, 2);

        assertAll(
                () -> assertThat(declaration.path()).isEqualTo(XiniPath.of("a", "b")),
                () -> assertThat(declaration.resource()).isEqualTo(RESOURCE),
                () -> assertThat(declaration.ordinal()).isEqualTo(1),
                () -> assertThat(declaration.span()).isEqualTo(HEADER),
                () -> assertThat(declaration.pathSpan()).isEqualTo(PATH),
                () -> assertThat(declaration.line()).isEqualTo(3),
                () -> assertThat(declaration.column()).isEqualTo(2),
                () -> assertThat(declaration).hasToString("SectionDeclaration[a.b @3:2 #1]"));
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void rejectsNullArguments() {
        final XiniPath path = XiniPath.of("a");
        assertAll(
                () -> assertThatThrownBy(() -> SectionDeclaration.of(null, RESOURCE, 0, HEADER, PATH, 1, 1))
                        .isInstanceOf(NullPointerException.class).hasMessage("path"),
                () -> assertThatThrownBy(() -> SectionDeclaration.of(path, null, 0, HEADER, PATH, 1, 1))
                        .isInstanceOf(NullPointerException.class).hasMessage("resource"),
                () -> assertThatThrownBy(() -> SectionDeclaration.of(path, RESOURCE, 0, null, PATH, 1, 1))
                        .isInstanceOf(NullPointerException.class).hasMessage("span"),
                () -> assertThatThrownBy(() -> SectionDeclaration.of(path, RESOURCE, 0, HEADER, null, 1, 1))
                        .isInstanceOf(NullPointerException.class).hasMessage("pathSpan"));
    }

    @Test
    @DisplayName("root paths and invalid positions are rejected")
    void rejectsInvalidScalars() {
        assertAll(
                () -> assertThatThrownBy(() -> SectionDeclaration.of(
                        XiniPath.root(), RESOURCE, 0, HEADER, PATH, 1, 1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> SectionDeclaration.of(
                        XiniPath.of("a"), RESOURCE, -1, HEADER, PATH, 1, 1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> SectionDeclaration.of(
                        XiniPath.of("a"), RESOURCE, 0, HEADER, PATH, 0, 1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> SectionDeclaration.of(
                        XiniPath.of("a"), RESOURCE, 0, HEADER, PATH, 1, 0))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("equality includes every declaration component")
    void equalityIncludesEveryComponent() {
        final SectionDeclaration base = SectionDeclaration.of(XiniPath.of("a"), RESOURCE, 1, HEADER, PATH, 3, 2);

        assertAll(
                () -> assertThat(base).isEqualTo(
                        SectionDeclaration.of(XiniPath.of("a"), RESOURCE, 1, HEADER, PATH, 3, 2)),
                () -> assertThat(base).isNotEqualTo(
                        SectionDeclaration.of(XiniPath.of("b"), RESOURCE, 1, HEADER, PATH, 3, 2)),
                () -> assertThat(base).isNotEqualTo(
                        SectionDeclaration.of(XiniPath.of("a"), ResourceId.parse("mem:/other.xini"), 1, HEADER,
                                PATH, 3, 2)),
                () -> assertThat(base).isNotEqualTo(
                        SectionDeclaration.of(XiniPath.of("a"), RESOURCE, 2, HEADER, PATH, 3, 2)),
                () -> assertThat(base).isNotEqualTo(
                        SectionDeclaration.of(XiniPath.of("a"), RESOURCE, 1, Span.of(SourceId.of(0), 3, 10), PATH,
                                3, 2)),
                () -> assertThat(base).isNotEqualTo(
                        SectionDeclaration.of(XiniPath.of("a"), RESOURCE, 1, HEADER, Span.of(SourceId.of(0), 4, 8),
                                3, 2)),
                () -> assertThat(base).isNotEqualTo(
                        SectionDeclaration.of(XiniPath.of("a"), RESOURCE, 1, HEADER, PATH, 4, 2)),
                () -> assertThat(base).isNotEqualTo(
                        SectionDeclaration.of(XiniPath.of("a"), RESOURCE, 1, HEADER, PATH, 3, 3)));
    }

    @Test
    @DisplayName("reopened-section ordinals produce distinct hashes")
    void hashesOrdinalsApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int ordinal = 0; ordinal < 1_000; ordinal++) {
            hashes.add(SectionDeclaration.of(
                    XiniPath.of("a"), RESOURCE, ordinal, HEADER, PATH, 1, 1).hashCode());
        }
        assertThat(hashes).hasSize(1_000);
    }
}
