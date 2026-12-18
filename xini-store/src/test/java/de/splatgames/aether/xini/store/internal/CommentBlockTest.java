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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies local comment-prefix and indentation rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentBlockTest {

    @Test
    @DisplayName("attached hash comments select hash rendering")
    void followsAttachedHashStyle() {
        final SyntaxNode entry = entry("# old\n  k=1\n");

        assertThat(CommentBlock.render(List.of("new", ""), "  ", entry))
                .containsExactly("  # new", "  #");
    }

    @Test
    @DisplayName("entries without attached comments use semicolon rendering")
    void defaultsToSemicolonStyle() {
        final SyntaxNode entry = entry("k=1\n");

        assertThat(CommentBlock.render(List.of("new"), "", entry)).containsExactly("; new");
    }

    @Test
    @DisplayName("comment content rejects nulls and line terminators by index")
    void validatesCommentContents() {
        final SyntaxNode entry = entry("k=1\n");
        final List<String> withNull = new ArrayList<>();
        withNull.add("ok");
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentBlock.render(withNull, "", entry))
                        .withMessageContaining("index 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CommentBlock.render(List.of("private\ntext"), "", entry))
                        .withMessage("comment text at index 0 contains a line terminator")
                        .withMessageNotContaining("private"));
    }

    /**
     * Returns the sole root entry of an INI fixture.
     *
     * @param text fixture text
     * @return entry node
     */
    @NotNull
    private static SyntaxNode entry(@NotNull final String text) {
        final XiniDocument document = XiniDocument.parse("comments.ini", text);
        return Objects.requireNonNull(document.view().rootSection(), "rootSection")
                .entries().getFirst().syntax();
    }
}
