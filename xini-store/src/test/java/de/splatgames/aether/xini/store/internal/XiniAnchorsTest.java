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
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.anchor.AnchorId;
import de.splatgames.aether.nodes.syntax.anchor.AnchorMap;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable item ids and conditional scopes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniAnchorsTest {

    /**
     * Pins document-order id strings for root, section, group and branch scopes.
     */
    @Test
    void fixtureIdsAreLiteral() {
        final String text = "#xini 1\nr = 0\n[a.b]\n#if X\nk = 1\n#else\nk = 2\n#endif\n[a.b]\nq = 3\n";
        final AnchorMap map = XiniAnchors.map(EditSupport.parse("app.xini", text));
        assertThat(map.ids().stream().map(AnchorId::toString).toList()).containsExactly(
                "ROOT_SECTION",
                "ROOT_SECTION/ENTRY:r",
                "SECTION:a.b",
                "SECTION:a.b/CONDITIONAL_GROUP",
                "SECTION:a.b/CONDITIONAL_GROUP/IF_BRANCH",
                "SECTION:a.b/CONDITIONAL_GROUP/IF_BRANCH/ENTRY:k",
                "SECTION:a.b/CONDITIONAL_GROUP/ELSE_BRANCH",
                "SECTION:a.b/CONDITIONAL_GROUP/ELSE_BRANCH/ENTRY:k",
                "SECTION:a.b#1",
                "SECTION:a.b#1/ENTRY:q");
    }

    /**
     * Gives equal branch-local keys independent ids without disambiguators.
     */
    @Test
    void sameKeyInIfAndElseHasTwoScopedIds() {
        final String text = "#xini 1\n#if X\nk = 1\n#else\nk = 2\n#endif\n";
        final SyntaxTree tree = EditSupport.parse("app.xini", text);
        final AnchorMap map = XiniAnchors.map(tree);
        final AnchorId first = map.idOf(EditSupport.entry(tree, 0));
        final AnchorId second = map.idOf(EditSupport.entry(tree, 1));
        assertAll(
                () -> assertThat(first).isNotNull(),
                () -> assertThat(second).isNotNull(),
                () -> assertThat(first.toString()).doesNotContain("#1"),
                () -> assertThat(second.toString()).doesNotContain("#1"),
                () -> assertThat(first).isNotEqualTo(second));
        final TreeEdits edits = TreeEdits.on(tree);
        assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.NONE)).isTrue();
        final SyntaxTree newTree = EditSupport.parse("app.xini", edits.finish().text());
        final AnchorMap newMap = XiniAnchors.map(newTree);
        assertAll(
                () -> assertThat(newMap.resolve(first)).isNull(),
                () -> assertThat(newMap.resolve(second).range().start()).isEqualTo(20),
                () -> assertThat(newMap.resolve(second).range().end()).isEqualTo(25));
    }

    /**
     * Documents duplicate-key renumbering when an equal predecessor is removed.
     */
    @Test
    void duplicateIniKeysRenumber() {
        final SyntaxTree oldTree = EditSupport.parse("app.ini", "k=1\nk=2\n");
        final AnchorMap oldMap = XiniAnchors.map(oldTree);
        final AnchorId first = oldMap.idOf(EditSupport.entry(oldTree, 0));
        final AnchorId second = oldMap.idOf(EditSupport.entry(oldTree, 1));
        final TreeEdits edits = TreeEdits.on(oldTree);
        assertThat(edits.remove(EditSupport.entry(oldTree, 0), CommentRemoval.NONE)).isTrue();
        final SyntaxTree newTree = EditSupport.parse("app.ini", edits.finish().text());
        final AnchorMap newMap = XiniAnchors.map(newTree);
        assertAll(
                () -> assertThat(first.toString()).isEqualTo("ROOT_SECTION/ENTRY:k"),
                () -> assertThat(second.toString()).isEqualTo("ROOT_SECTION/ENTRY:k#1"),
                () -> assertThat(newMap.resolve(first)).isEqualTo(EditSupport.entry(newTree, 0)),
                () -> assertThat(newMap.resolve(second)).isNull());
    }

    /**
     * Uses spelled path segments and disambiguates repeated sections.
     */
    @Test
    void repeatedSectionPathNames() {
        final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\n[a.b]\n[a.b]\n[ a . b ]\n");
        final List<AnchorId> sections = XiniAnchors.map(tree).ids().stream()
                .filter(id -> id.kind().equals(XiniKind.SECTION.kind())).toList();
        assertThat(sections.stream().map(AnchorId::toString).toList()).containsExactly(
                "SECTION:a.b", "SECTION:a.b#1", "SECTION:a.b#2");
    }

    /**
     * Scopes a section nested in a branch and leaves the following entry in the outer section.
     */
    @Test
    void sectionInsideBranchAndEntryBehindGroup() {
        final String text = "#xini 1\n[a]\n#if X\n[b]\nq = 1\n#endif\nr = 2\n";
        final SyntaxTree tree = EditSupport.parse("app.xini", text);
        final List<String> ids = XiniAnchors.map(tree).ids().stream().map(AnchorId::toString).toList();
        assertAll(
                () -> assertThat(ids).contains(
                        "SECTION:a/CONDITIONAL_GROUP/IF_BRANCH/SECTION:b/ENTRY:q"),
                () -> assertThat(ids).contains("SECTION:a/ENTRY:r"));
    }

    /**
     * Uses the XINI key path rather than the INI-only key accessor.
     */
    @Test
    void xiniEntryUsesItsKeyPath() {
        final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\na.b = 1\n");
        final SyntaxNode entry = EditSupport.entry(tree, 0);
        assertAll(
                () -> assertThat(new EntryView(entry).key()).isNull(),
                () -> assertThat(XiniAnchors.nameOf(entry)).isEqualTo("a.b"));
    }

    /**
     * Resolves one old id after changing only its value spelling.
     */
    @Test
    void idSurvivesAValueEdit() {
        final SyntaxTree oldTree = EditSupport.parse("app.xini", "#xini 1\nk = 1\n");
        final AnchorId id = XiniAnchors.map(oldTree).idOf(EditSupport.entry(oldTree, 0));
        final TreeEdits edits = TreeEdits.on(oldTree);
        assertThat(edits.replaceValue(EditSupport.entry(oldTree, 0), "100")).isTrue();
        final SyntaxTree newTree = EditSupport.parse("app.xini", edits.finish().text());
        final SyntaxNode resolved = XiniAnchors.map(newTree).resolve(id);
        assertThat(resolved.range().start()).isEqualTo(8);
        assertThat(resolved.range().end()).isEqualTo(15);
    }

    /**
     * Finds branch ancestry in both syntax nodes and anchor ids.
     */
    @Test
    void enclosingBranchAndConditionalId() {
        final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\n#if X\nk = 1\n#endif\n");
        final SyntaxNode entry = EditSupport.entry(tree, 0);
        final SyntaxNode branch = XiniAnchors.enclosingBranch(entry);
        final AnchorId id = XiniAnchors.map(tree).idOf(entry);
        assertAll(
                () -> assertThat(branch).isNotNull(),
                () -> assertThat(branch.kind()).isEqualTo(XiniKind.IF_BRANCH.kind()),
                () -> assertThat(XiniAnchors.isConditional(id)).isTrue(),
                () -> assertThat(XiniAnchors.enclosingBranch(tree.root())).isNull());
    }
}
