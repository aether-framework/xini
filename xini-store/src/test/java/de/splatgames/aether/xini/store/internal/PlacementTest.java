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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared root, section, and conditional placement selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PlacementTest {

    @Test
    @DisplayName("the last unconditional top-level header wins")
    void selectsLastUnconditionalHeader() {
        final XiniDocument document = XiniDocument.parse("app.xini", "#xini 1\n[a]\nx = 1\n[a]\ny = 2\n");
        final List<SyntaxNode> sections = nodes(document, XiniKind.SECTION);
        final List<Placement.Candidate> candidates = sections.stream()
                .map(section -> new Placement.Candidate(section, false)).toList();
        final Placement.Choice choice = Placement.choose(document.syntax(), null, candidates, true);

        assertAll(
                () -> assertThat(choice.container()).isEqualTo(sections.getLast()),
                () -> assertThat(choice.after()).isEqualTo(Placement.lastDirectEntry(sections.getLast())),
                () -> assertThat(choice.newSection()).isFalse(),
                () -> assertThat(choice.conditional()).isFalse(),
                () -> assertThat(choice.offset(document.syntax())).isPositive());
    }

    @Test
    @DisplayName("a conditional section is admitted only as an explicit fallback")
    void controlsConditionalFallback() {
        final XiniDocument document = XiniDocument.parse("app.xini", """
                #xini 1
                #if true
                [a]
                secret password = "placement-secret"
                #endif
                """);
        final SyntaxNode section = nodes(document, XiniKind.SECTION).getFirst();
        final Placement.Candidate candidate = new Placement.Candidate(section, true);
        final List<Placement.Candidate> candidates = List.of(candidate);
        final Placement.Choice excluded = Placement.choose(document.syntax(), null, candidates, false);
        final Placement.Choice admitted = Placement.choose(document.syntax(), null, candidates, true);

        assertAll(
                () -> assertThat(excluded.newSection()).isTrue(),
                () -> assertThat(admitted.container()).isEqualTo(section),
                () -> assertThat(admitted.conditional()).isTrue(),
                () -> assertThat(admitted.newSection()).isFalse(),
                () -> assertThat(candidate.toString()).doesNotContain("placement-secret"),
                () -> assertThat(admitted.toString()).doesNotContain("placement-secret"));
    }

    @Test
    @DisplayName("root placement uses its last direct entry or body start")
    void selectsRootPlacement() {
        final XiniDocument populated = XiniDocument.parse("app.xini", "#xini 1\ntop = 1\n[a]\nx = 2\n");
        final SyntaxNode rootSection = nodes(populated, XiniKind.ROOT_SECTION).getFirst();
        final Placement.Choice after = Placement.choose(populated.syntax(), rootSection, List.of(), false);
        final XiniDocument empty = XiniDocument.parse("app.xini", "#xini 1\n[a]\nx = 2\n");
        final Placement.Choice atStart = Placement.choose(empty.syntax(),
                empty.syntax().root(), List.of(), false);

        assertAll(
                () -> assertThat(after.after()).isEqualTo(Placement.lastDirectEntry(rootSection)),
                () -> assertThat(after.newSection()).isFalse(),
                () -> assertThat(atStart.after()).isNull(),
                () -> assertThat(atStart.newSection()).isFalse(),
                () -> assertThat(atStart.offset(empty.syntax())).isEqualTo(TreeEdits.startOfBody(empty.syntax())));
    }

    @Test
    @DisplayName("a missing non-root section appends at tree length")
    void appendsNewSection() {
        final XiniDocument document = XiniDocument.parse("app.xini", "#xini 1\ntop = 1\n");
        final Placement.Choice choice = Placement.choose(document.syntax(), null, List.of(), true);

        assertAll(
                () -> assertThat(choice.container()).isEqualTo(document.syntax().root()),
                () -> assertThat(choice.after()).isNull(),
                () -> assertThat(choice.newSection()).isTrue(),
                () -> assertThat(choice.offset(document.syntax())).isEqualTo(document.syntax().textLength()));
    }

    @Test
    @DisplayName("placement observes cancellation before scanning candidates")
    void observesCancellation() {
        final XiniDocument document = XiniDocument.parse("app.xini", "#xini 1\n[a]\nx = 1\n");
        final SyntaxNode section = nodes(document, XiniKind.SECTION).getFirst();
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        assertThatThrownBy(() -> Placement.choose(document.syntax(), null,
                List.of(new Placement.Candidate(section, false)), true, source.token()))
                .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class);
    }

    /**
     * Collects nodes of one kind in document order with an explicit stack.
     *
     * @param document parsed document
     * @param kind requested kind
     * @return matching nodes in preorder
     */
    @NotNull
    private static List<SyntaxNode> nodes(@NotNull final XiniDocument document, @NotNull final XiniKind kind) {
        final List<SyntaxNode> result = new ArrayList<>();
        final Deque<SyntaxNode> pending = new ArrayDeque<>();
        pending.push(document.syntax().root());
        while (!pending.isEmpty()) {
            final SyntaxNode node = pending.pop();
            if (XiniKind.of(node.kind()) == kind) {
                result.add(node);
            }
            final List<SyntaxNode> children = node.children();
            for (int index = children.size() - 1; index >= 0; index--) {
                pending.push(children.get(index));
            }
        }
        return List.copyOf(result);
    }
}
