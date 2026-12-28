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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.xini.store.plan.CommentPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable save-option defaults, copies and enum mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniSaveOptionsTest {

    @Test
    @DisplayName("defaults and string form are literal")
    void exposesLiteralDefaults() {
        final XiniSaveOptions options = XiniSaveOptions.defaults();

        assertAll(
                () -> assertThat(options.conflict()).isEqualTo(XiniSaveOptions.Conflict.FAIL),
                () -> assertThat(options.commentRemoval()).isEqualTo(XiniSaveOptions.CommentRemoval.ATTACHED),
                () -> assertThat(options.inPlaceFallback()).isFalse(),
                () -> assertThat(options.retries()).isEqualTo(4),
                () -> assertThat(options).hasToString(
                        "XiniSaveOptions[conflict=FAIL, comments=ATTACHED, inPlaceFallback=false, retries=4]"));
    }

    @Test
    @DisplayName("copy methods return this for equal values and copies for changes")
    void copiesOnlyChanges() {
        final XiniSaveOptions defaults = XiniSaveOptions.defaults();
        final XiniSaveOptions changed = defaults
                .withConflict(XiniSaveOptions.Conflict.OVERWRITE)
                .withCommentRemoval(XiniSaveOptions.CommentRemoval.NONE)
                .withInPlaceFallback(true)
                .withRetries(16);

        assertAll(
                () -> assertThat(defaults.withConflict(XiniSaveOptions.Conflict.FAIL)).isSameAs(defaults),
                () -> assertThat(defaults.withCommentRemoval(XiniSaveOptions.CommentRemoval.ATTACHED))
                        .isSameAs(defaults),
                () -> assertThat(defaults.withInPlaceFallback(false)).isSameAs(defaults),
                () -> assertThat(defaults.withRetries(4)).isSameAs(defaults),
                () -> assertThat(changed).isNotSameAs(defaults),
                () -> assertThat(changed.withRetries(16)).isSameAs(changed),
                () -> assertThat(defaults.withRetries(0).retries()).isZero(),
                () -> assertThat(changed.retries()).isEqualTo(16));
    }

    @Test
    @DisplayName("retry and null validation is exact")
    void validatesInputs() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> XiniSaveOptions.defaults().withRetries(-1))
                        .withMessage("retries must be from 0 through 16: -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> XiniSaveOptions.defaults().withRetries(17))
                        .withMessage("retries must be from 0 through 16: 17"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> XiniSaveOptions.defaults().withConflict(null))
                        .withMessage("conflict"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> XiniSaveOptions.defaults().withCommentRemoval(null))
                        .withMessage("removal"));
    }

    @Test
    @DisplayName("structural equality and hashes include both enum selections")
    void comparesStructurally() {
        final XiniSaveOptions first = XiniSaveOptions.defaults().withRetries(8);
        final XiniSaveOptions equal = XiniSaveOptions.defaults().withRetries(8);
        final XiniSaveOptions conflict = first.withConflict(XiniSaveOptions.Conflict.MERGE);
        final XiniSaveOptions comments = first.withCommentRemoval(XiniSaveOptions.CommentRemoval.SAME_LINE);

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(conflict),
                () -> assertThat(first.hashCode()).isNotEqualTo(conflict.hashCode()),
                () -> assertThat(first.hashCode()).isNotEqualTo(comments.hashCode()),
                () -> assertThat(first).isNotEqualTo(null).isNotEqualTo("save"));
    }

    @Test
    @DisplayName("stable and document comment enums have identical names and order")
    void pinsCommentEnumMapping() {
        assertThat(Arrays.stream(XiniSaveOptions.CommentRemoval.values()).map(Enum::name))
                .containsExactlyElementsOf(Arrays.stream(CommentPolicy.values()).map(Enum::name).toList());
        // The log applier and the document editor map the policy onto this one by name, too.
        assertThat(Arrays.stream(de.splatgames.aether.xini.store.internal.CommentRemoval.values()).map(Enum::name))
                .containsExactlyElementsOf(Arrays.stream(CommentPolicy.values()).map(Enum::name).toList());
    }
}
