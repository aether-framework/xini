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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable classified-literal result semantics and masked descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassifiedLiteralTest {

    @Test
    @DisplayName("the result constructor rejects null required components")
    void rejectsNullRequiredComponents() {
        assertAll(
                () -> assertThatThrownBy(() -> new ClassifiedLiteral(null, null, LiteralStyle.TEXT, List.of()))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> new ClassifiedLiteral("text", null, null, List.of()))
                        .isInstanceOf(NullPointerException.class).hasMessage("style"),
                () -> assertThatThrownBy(() -> new ClassifiedLiteral("text", null, LiteralStyle.TEXT, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("findings"),
                () -> assertThatThrownBy(() -> new ClassifiedLiteral(
                        "text", null, LiteralStyle.TEXT, java.util.Collections.singletonList(null)))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("text has no typed value and typed forms report their carrier kind")
    void valueAndKind() {
        final ClassifiedLiteral text = LiteralClassifier.classify("hello");
        final ClassifiedLiteral integer = LiteralClassifier.classify("8080");

        assertAll(
                () -> assertThat(text.value()).isNull(),
                () -> assertThat(text.isText()).isTrue(),
                () -> assertThat(text.kind()).isEqualTo(XiniValueKind.TEXT),
                () -> assertThat(integer.value()).isNotNull(),
                () -> assertThat(integer.isText()).isFalse(),
                () -> assertThat(integer.kind()).isEqualTo(XiniValueKind.INTEGER));
    }

    @Test
    @DisplayName("findings are immutable and equality includes every property")
    void equalityAndFindings() {
        final ClassifiedLiteral one = LiteralClassifier.classify("1");
        final ClassifiedLiteral same = LiteralClassifier.classify("1");
        final ClassifiedLiteral two = LiteralClassifier.classify("2");

        assertAll(
                () -> assertThat(one).isEqualTo(same).hasSameHashCodeAs(same),
                () -> assertThat(one).isNotEqualTo(two),
                () -> assertThat(one.hashCode()).isNotEqualTo(two.hashCode()),
                () -> assertThatThrownBy(() -> one.findings().add(
                        new LiteralFinding(LiteralFinding.Kind.LOWERCASE_LONG_SUFFIX, null, null)))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("descriptions omit classified and suggested text")
    void descriptionsAreMasked() {
        final ClassifiedLiteral text = LiteralClassifier.classify("hunter2");
        final ClassifiedLiteral integer = LiteralClassifier.classify("8080");
        final ClassifiedLiteral finding = LiteralClassifier.classify("10mb");

        assertAll(
                () -> assertThat(text.toString()).isEqualTo("ClassifiedLiteral[kind=TEXT, form=TEXT, findings=0]")
                        .doesNotContain("hunter2"),
                () -> assertThat(integer.toString()).doesNotContain("8080"),
                () -> assertThat(finding.toString()).doesNotContain("10mb", "10MB"));
    }
}
