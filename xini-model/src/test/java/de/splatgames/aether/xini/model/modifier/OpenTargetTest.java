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

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies module and file open-target values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OpenTargetTest {

    @Test
    @DisplayName("factories retain kind text and span")
    void retainsTargetFacts() {
        final Span moduleSpan = Span.of(SourceId.of(0), 1, 9);
        final Span fileSpan = Span.of(SourceId.of(0), 10, 18);
        final OpenTarget module = OpenTarget.module("app.prod", moduleSpan);
        final OpenTarget file = OpenTarget.file("o.xini", fileSpan);

        assertAll(
                () -> assertThat(module.isModule()).isTrue(),
                () -> assertThat(module.isFile()).isFalse(),
                () -> assertThat(module.text()).isEqualTo("app.prod"),
                () -> assertThat(module.span()).isEqualTo(moduleSpan),
                () -> assertThat(module).hasToString("module app.prod"),
                () -> assertThat(file.isFile()).isTrue(),
                () -> assertThat(file).hasToString("file 'o.xini'"));
    }

    @Test
    @DisplayName("target equality distinguishes source spans")
    void equalityIncludesSpan() {
        final OpenTarget first = OpenTarget.module("a", Span.of(SourceId.of(0), 0, 1));
        final OpenTarget later = OpenTarget.module("a", Span.of(SourceId.of(0), 2, 3));

        assertAll(
                () -> assertThat(first).isNotEqualTo(later),
                () -> assertThat(first.hashCode()).isNotEqualTo(later.hashCode()));
    }

    @Test
    @DisplayName("hashing uses the stable module category")
    void hashUsesStableCategory() {
        final Span span = Span.of(SourceId.of(0), 4, 12);
        final OpenTarget target = OpenTarget.module("app.prod", span);
        final int expected = 31 * (31 * 0 + "app.prod".hashCode()) + span.hashCode();

        assertThat(target.hashCode()).isEqualTo(expected);
    }

    @Test
    @DisplayName("factories reject null and empty target text")
    void rejectsInvalidArguments() {
        final Span span = Span.of(SourceId.of(0), 0, 1);

        assertAll(
                () -> assertThatThrownBy(() -> OpenTarget.module(null, span))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> OpenTarget.file("", span))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("target text must not be empty"),
                () -> assertThatThrownBy(() -> OpenTarget.file("x", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("span"));
    }
}
